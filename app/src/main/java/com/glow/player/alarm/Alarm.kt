package com.glow.player.alarm

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.glow.player.MainActivity
import com.glow.player.R
import com.glow.player.data.AppSettings
import com.glow.player.data.Diag
import com.glow.player.data.SettingsRepository
import com.glow.player.playback.AlarmState
import com.glow.player.playback.PlaybackService
import com.glow.player.ui.I18n
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar

/**
 * Будильник с музыкой. Через системный AlarmClock — срабатывает точно, виден в шторке
 * и на экране блокировки.
 *
 * 2.3.2: раньше будильник открывал окно Glow, а музыку включало уже оно. Android 14+ не даёт
 * будильникам открывать окна из фона — закрытый Glow молчал. Теперь сигнал приходит в [AlarmReceiver]:
 * музыку сразу включает служба, а окно «Доброе утро» показывает полноэкранное уведомление.
 */
object AlarmScheduler {
    const val EXTRA_ALARM = "glow_alarm"
    private const val REQ = 4711
    private const val REQ_SNOOZE = 4712

    /** Дни: 1 = Пн … 7 = Вс. Пустой набор — один раз. */
    fun nextTrigger(s: AppSettings, now: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, s.alarmHour)
            set(Calendar.MINUTE, s.alarmMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        repeat(8) {
            val dow = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
            if (cal.timeInMillis > now && (s.alarmDays.isEmpty() || dow in s.alarmDays)) return cal.timeInMillis
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    /** Открыть Glow с окном «Доброе утро». */
    internal fun openIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
        .putExtra(EXTRA_ALARM, true)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private fun operation(context: Context, req: Int): PendingIntent = PendingIntent.getBroadcast(
        context,
        req,
        Intent(context, AlarmReceiver::class.java)
            .setAction(if (req == REQ) AlarmReceiver.ACTION_RING else AlarmReceiver.ACTION_RING_AGAIN),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Будильники версий до 2.3.2 открывали окно напрямую — снимаем, иначе прозвонят дважды. */
    private fun cancelLegacy(context: Context, am: AlarmManager) {
        for (req in intArrayOf(REQ, REQ_SNOOZE)) {
            PendingIntent.getActivity(context, req, openIntent(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)?.let {
                am.cancel(it)
                it.cancel()
            }
        }
    }

    /** Переставляет будильник по настройкам (или снимает, если выключен). */
    fun schedule(context: Context, s: AppSettings) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancelLegacy(context, am)
        val op = operation(context, REQ)
        am.cancel(op)
        if (!s.alarmEnabled) return
        set(context, am, nextTrigger(s), op)
    }

    fun snooze(context: Context, minutes: Int = 10) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        set(context, am, System.currentTimeMillis() + minutes * 60_000L, operation(context, REQ_SNOOZE))
    }

    private fun set(context: Context, am: AlarmManager, at: Long, op: PendingIntent) {
        val show = PendingIntent.getActivity(
            context, REQ + 10, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val exactAllowed = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exactAllowed) {
            runCatching { am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), op) }
                .onFailure { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op) }
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op)
        }
    }

    fun canExact(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    }
}

/** Уведомление звонящего будильника: на заблокированном телефоне разворачивается в окно Glow, иначе — кнопки сверху экрана. */
object AlarmNotice {
    private const val CHANNEL = "alarm"
    private const val ID = 4713

    fun show(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            // Звук — сама музыка, поэтому у канала его нет.
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, I18n.tr("Будильник"), NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) },
            )
        }
        val open = PendingIntent.getActivity(
            context, ID, AlarmScheduler.openIntent(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(name: String) = PendingIntent.getBroadcast(
            context, ID, Intent(context, AlarmReceiver::class.java).setAction(name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle(I18n.tr("Доброе утро"))
            .setContentText(I18n.tr("Будильник Glow"))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .addAction(0, I18n.tr("Ещё 10 минут"), action(AlarmReceiver.ACTION_SNOOZE))
            .addAction(0, I18n.tr("Выключить"), action(AlarmReceiver.ACTION_STOP))
            .build()
        runCatching { nm.notify(ID, n) }
    }

    fun cancel(context: Context) {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(ID)
    }
}

/** Будильник сработал или нажали кнопку в его уведомлении. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val action = intent.action ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                when (action) {
                    ACTION_RING, ACTION_RING_AGAIN -> ring(app, repeat = action == ACTION_RING_AGAIN)
                    ACTION_STOP, ACTION_SNOOZE -> {
                        AlarmNotice.cancel(app)
                        AlarmState.stop?.invoke()
                        if (action == ACTION_SNOOZE) AlarmScheduler.snooze(app)
                    }
                }
            } catch (e: Exception) {
                Diag.log("будильник", e.message ?: e.javaClass.simpleName)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun ring(app: Context, repeat: Boolean) {
        Diag.init(app)
        val repo = SettingsRepository(app)
        var st = repo.settings.first()
        I18n.lang = st.language
        if (!repeat) {
            // Без выбранных дней будильник одноразовый: сработал — выключился.
            if (st.alarmDays.isEmpty()) {
                repo.update { it.copy(alarmEnabled = false) }
                st = st.copy(alarmEnabled = false)
            }
            AlarmScheduler.schedule(app, st)
        }
        AlarmNotice.show(app)
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val controller = MediaController.Builder(app, token).buildAsync().await()
        try {
            val ok = withTimeoutOrNull(25_000) { AlarmState.start?.invoke() }
            Diag.log("будильник", "сработал, музыка: ${ok == true}")
            // Отпускаем службу, только когда она уже играет сама, — иначе закроется вместе с нами.
            if (ok == true) withTimeoutOrNull(8_000) {
                while (!controller.isPlaying) delay(100)
                delay(1_000)
            }
        } finally {
            controller.release()
        }
    }

    companion object {
        const val ACTION_RING = "com.glow.player.ALARM_RING"
        const val ACTION_RING_AGAIN = "com.glow.player.ALARM_RING_AGAIN"
        const val ACTION_STOP = "com.glow.player.ALARM_STOP"
        const val ACTION_SNOOZE = "com.glow.player.ALARM_SNOOZE"
    }
}

/** После перезагрузки телефона будильник нужно поставить заново. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AlarmScheduler.schedule(context, SettingsRepository(context).settings.first())
            } finally {
                pending.finish()
            }
        }
    }
}
