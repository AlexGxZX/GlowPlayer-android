package com.glow.player.flow

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.glow.player.data.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * 1.14: следит за событиями телефона и запускает подходящие правила Glow Flow.
 * Bluetooth и наушники — через AudioDeviceCallback (без разрешений, имя устройства — productName),
 * зарядка — системные события, время — проверка раз в 20 секунд.
 * Работает, пока жив процесс Glow (открыт или свёрнут, играет музыка).
 */
class FlowEngine(
    private val context: Context,
    private val scope: CoroutineScope,
    private val rules: () -> List<FlowRule>,
    private val run: (FlowRule, String) -> Unit,
) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    private var startedAt = 0L
    private var timeJob: Job? = null
    private val lastFired = HashMap<String, Long>()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = devices(added, true)
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = devices(removed, false)
    }

    private val power = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> fire(FlowTrigger.CHARGE_ON, "")
                Intent.ACTION_POWER_DISCONNECTED -> fire(FlowTrigger.CHARGE_OFF, "")
            }
        }
    }

    fun start() {
        if (startedAt != 0L) return
        startedAt = SystemClock.elapsedRealtime()
        // При регистрации система сразу присылает уже подключённые устройства — их отсекаем по времени.
        audio.registerAudioDeviceCallback(deviceCallback, main)
        ContextCompat.registerReceiver(
            context, power,
            IntentFilter().apply { addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        timeJob = scope.launch {
            var lastMinute = -1
            while (isActive) {
                val c = Calendar.getInstance()
                val minute = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
                if (minute != lastMinute) {
                    if (lastMinute >= 0) fireTime(c, minute)
                    lastMinute = minute
                }
                delay(20_000)
            }
        }
    }

    fun stop() {
        if (startedAt == 0L) return
        startedAt = 0L
        runCatching { audio.unregisterAudioDeviceCallback(deviceCallback) }
        runCatching { context.unregisterReceiver(power) }
        timeJob?.cancel()
    }

    private fun devices(list: Array<out AudioDeviceInfo>, added: Boolean) {
        if (SystemClock.elapsedRealtime() - startedAt < 2000) return
        for (d in list) {
            if (!d.isSink) continue
            val kind = when (d.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 26 /* BLE_HEADSET */, 27 /* BLE_SPEAKER */ ->
                    if (added) FlowTrigger.BT_ON else FlowTrigger.BT_OFF
                AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET ->
                    if (added) FlowTrigger.WIRED_ON else FlowTrigger.WIRED_OFF
                else -> null
            } ?: continue
            fire(kind, d.productName?.toString().orEmpty())
        }
    }

    private fun fireTime(c: Calendar, minute: Int) {
        // Calendar: вс = 1 … сб = 7 → пн = 0 … вс = 6.
        val day = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
        rules().filter { it.runnable && it.triggerKind == FlowTrigger.TIME && it.dayOn(day) && timeOf(it.arg) == minute }
            .forEach { launch(it, "время ${it.arg}") }
    }

    private fun fire(kind: FlowTrigger, device: String) {
        rules().filter { r ->
            r.runnable && r.triggerKind == kind &&
                (r.arg.isBlank() || kind !in setOf(FlowTrigger.BT_ON, FlowTrigger.BT_OFF) || device.contains(r.arg.trim(), ignoreCase = true))
        }.forEach { launch(it, if (device.isBlank()) kind.title else "${kind.title}: $device") }
    }

    private fun launch(rule: FlowRule, why: String) {
        // Одно устройство часто приходит несколькими записями — правило не чаще раза в 5 секунд.
        val now = SystemClock.elapsedRealtime()
        if (now - (lastFired[rule.id] ?: -10_000L) < 5_000) return
        lastFired[rule.id] = now
        Diag.log("flow", "«${rule.name}» ← $why")
        run(rule, why)
    }

    companion object {
        /** «ЧЧ:ММ» → минута суток или -1. */
        fun timeOf(s: String): Int {
            val p = s.trim().split(':')
            val h = p.getOrNull(0)?.toIntOrNull() ?: return -1
            val m = p.getOrNull(1)?.toIntOrNull() ?: return -1
            return if (h in 0..23 && m in 0..59) h * 60 + m else -1
        }
    }
}
