package com.glow.player.flow

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.glow.player.MainActivity
import com.glow.player.R
import java.io.File
import java.util.Calendar

/**
 * 2.0: Glow Flow, когда Glow закрыт.
 * Bluetooth — системное событие подключения устройства (нужно разрешение «Устройства поблизости»),
 * время — будильник AlarmManager. Наушники по проводу и зарядку Android закрытому приложению не сообщает.
 * Сработавшее правило показывается уведомлением: нажатие открывает Glow и выполняет его
 * (Android не даёт включать музыку из фона без участия пользователя).
 */
object FlowBackground {
    const val EXTRA_FLOW = "glow_flow"
    private const val ACTION_TIME = "com.glow.player.FLOW_TIME"
    private const val CHANNEL = "flow"
    private const val REQ = 4721

    private fun marker(context: Context) = File(context.filesDir, "flow_bg")

    fun enabled(context: Context) = marker(context).exists()

    /** Включить/выключить и переставить будильник. Вызывается из настроек Flow и после каждой правки правил. */
    fun setEnabled(context: Context, on: Boolean) {
        runCatching { if (on) marker(context).writeText("1") else marker(context).delete() }
        schedule(context)
    }

    fun btAllowed(context: Context) = Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun timePending(context: Context) = PendingIntent.getBroadcast(
        context, REQ, Intent(context, FlowReceiver::class.java).setAction(ACTION_TIME),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Ставит будильник на ближайшее правило «Наступило время» (или снимает). */
    fun schedule(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val op = timePending(context)
        am.cancel(op)
        if (!enabled(context)) return
        val (rules, graphs) = FlowStore.readFile(context)
        val times = rules.filter { it.runnable && it.triggerKind == FlowTrigger.TIME }.map { FlowEngine.timeOf(it.arg) to it.days } +
            graphs.filter { it.runnable }.flatMap { g -> g.starts.filter { it.type == FlowTrigger.TIME.name }.map { FlowEngine.timeOf(it.arg) to 127 } }
        val now = Calendar.getInstance()
        var best = Long.MAX_VALUE
        for ((minute, days) in times) {
            if (minute < 0) continue
            for (add in 0..7) {
                val c = (now.clone() as Calendar).apply {
                    add(Calendar.DAY_OF_YEAR, add)
                    set(Calendar.HOUR_OF_DAY, minute / 60); set(Calendar.MINUTE, minute % 60); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }
                val day = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
                if (c.timeInMillis > now.timeInMillis + 30_000 && days and (1 shl day) != 0) { best = minOf(best, c.timeInMillis); break }
            }
        }
        if (best == Long.MAX_VALUE) return
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        runCatching {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, best, op) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, best, op)
        }
    }

    /** Что сработало сейчас: правила и схемы под это событие. */
    internal fun handle(context: Context, kind: FlowTrigger, device: String) {
        if (!enabled(context)) return
        if (FlowEngine.alive) {
            if (kind == FlowTrigger.TIME) FlowEngine.checkTime?.invoke()
            return
        }
        val (rules, graphs) = FlowStore.readFile(context)
        val c = Calendar.getInstance()
        val minute = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        val day = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
        fun ok(arg: String) = when (kind) {
            FlowTrigger.TIME -> kotlin.math.abs(FlowEngine.timeOf(arg) - minute) <= 1
            FlowTrigger.BT_ON, FlowTrigger.BT_OFF -> arg.isBlank() || device.contains(arg.trim(), ignoreCase = true)
            else -> true
        }
        rules.filter { it.runnable && it.triggerKind == kind && ok(it.arg) && (kind != FlowTrigger.TIME || it.dayOn(day)) }
            .forEach { notify(context, it.name.ifBlank { kind.title }, "r:${it.id}") }
        graphs.filter { it.runnable }.forEach { g ->
            g.starts.filter { it.type == kind.name && ok(it.arg) }.forEach { notify(context, g.name.ifBlank { kind.title }, "g:${g.id}:${it.id}") }
        }
    }

    private fun notify(context: Context, name: String, ref: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Glow Flow", NotificationManager.IMPORTANCE_HIGH))
        }
        val open = PendingIntent.getActivity(
            context, ref.hashCode(),
            Intent(context, MainActivity::class.java).putExtra(EXTRA_FLOW, ref).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle("Glow Flow · $name")
            .setContentText("Нажми, чтобы выполнить")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setTimeoutAfter(10 * 60_000L)
            .build()
        runCatching { nm.notify(ref.hashCode(), n) }
    }
}

/** Приёмник: будильник Flow, подключение Bluetooth, перезагрузка. */
class FlowReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            "com.glow.player.FLOW_TIME" -> {
                FlowBackground.handle(context, FlowTrigger.TIME, "")
                FlowBackground.schedule(context)
            }
            BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                val dev: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    else @Suppress("DEPRECATION") intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                val name = if (FlowBackground.btAllowed(context)) runCatching { dev?.name }.getOrNull().orEmpty() else ""
                FlowBackground.handle(context, if (intent.action == BluetoothDevice.ACTION_ACL_CONNECTED) FlowTrigger.BT_ON else FlowTrigger.BT_OFF, name)
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> FlowBackground.schedule(context)
        }
    }
}
