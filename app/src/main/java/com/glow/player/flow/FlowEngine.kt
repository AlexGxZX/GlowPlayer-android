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
    /** 2.0: схемы из узлов и их запуск с конкретного узла «Когда». */
    private val graphs: () -> List<FlowGraph> = { emptyList() },
    private val runGraph: (FlowGraph, FlowNode, String) -> Unit = { _, _, _ -> },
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
        alive = true
        // При регистрации система сразу присылает уже подключённые устройства — их отсекаем по времени.
        audio.registerAudioDeviceCallback(deviceCallback, main)
        ContextCompat.registerReceiver(
            context, power,
            IntentFilter().apply { addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        checkTime = { main.post { if (startedAt != 0L) minuteTick() } }
        timeJob = scope.launch {
            lastMinute = -1
            while (isActive) {
                minuteTick()
                delay(20_000)
            }
        }
    }

    private var lastMinute = -1

    private fun minuteTick() {
        val c = Calendar.getInstance()
        val minute = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        if (minute == lastMinute) return
        if (lastMinute >= 0) fireTime(c, minute)
        lastMinute = minute
    }

    fun stop() {
        if (startedAt == 0L) return
        startedAt = 0L
        alive = false
        checkTime = null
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
        graphs().filter { it.runnable }.forEach { g ->
            g.starts.filter { it.type == FlowTrigger.TIME.name && timeOf(it.arg) == minute }.forEach { launchGraph(g, it, "время ${it.arg}") }
        }
    }

    /** 2.0: события самого Glow (открыли, началась музыка, сменился трек). */
    fun event(kind: FlowTrigger) {
        if (startedAt == 0L) return
        fire(kind, "")
    }

    private fun fire(kind: FlowTrigger, device: String) {
        val why = if (device.isBlank()) kind.title else "${kind.title}: $device"
        rules().filter { r -> r.runnable && r.triggerKind == kind && matches(kind, r.arg, device) }.forEach { launch(it, why) }
        graphs().filter { it.runnable }.forEach { g ->
            g.starts.filter { it.type == kind.name && matches(kind, it.arg, device) }.forEach { launchGraph(g, it, why) }
        }
    }

    private fun matches(kind: FlowTrigger, arg: String, device: String) =
        arg.isBlank() || kind !in setOf(FlowTrigger.BT_ON, FlowTrigger.BT_OFF) || device.contains(arg.trim(), ignoreCase = true)

    private fun launchGraph(g: FlowGraph, start: FlowNode, why: String) {
        val key = "g:${g.id}:${start.id}"
        val now = SystemClock.elapsedRealtime()
        if (now - (lastFired[key] ?: -10_000L) < 5_000) return
        lastFired[key] = now
        Diag.log("flow", "схема «${g.name}» ← $why")
        runGraph(g, start, why)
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
        /** Движок жив в этом процессе — фоновый приёмник тогда ничего не делает (иначе сработает дважды). */
        @Volatile var alive = false

        /** 2.3.2: телефон спал и проверка раз в 20 секунд стояла — системный будильник просит посмотреть на часы сейчас. */
        @Volatile var checkTime: (() -> Unit)? = null

        /** «ЧЧ:ММ» → минута суток или -1. */
        fun timeOf(s: String): Int {
            val p = s.trim().split(':')
            val h = p.getOrNull(0)?.toIntOrNull() ?: return -1
            val m = p.getOrNull(1)?.toIntOrNull() ?: return -1
            return if (h in 0..23 && m in 0..59) h * 60 + m else -1
        }
    }
}
