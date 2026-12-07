package com.glow.player.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.glow.player.MainActivity
import com.glow.player.data.AppSettings
import com.glow.player.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Будильник с музыкой. Через системный AlarmClock — срабатывает точно, виден в шторке
 * и на экране блокировки, открывает Glow, который включает музыку с плавным нарастанием.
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

    private fun operation(context: Context, req: Int): PendingIntent = PendingIntent.getActivity(
        context,
        req,
        Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_ALARM, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Переставляет будильник по настройкам (или снимает, если выключен). */
    fun schedule(context: Context, s: AppSettings) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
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
