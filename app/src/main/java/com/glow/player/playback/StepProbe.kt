package com.glow.player.playback

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import com.glow.player.data.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Glow X: слышит ли телефон шаги с погашенным экраном, пока играет музыка. От ответа зависит, хватит ли бегу под шаг
 * обычной музыкальной службы. Проба идёт полторы минуты и выключается сама.
 */
object StepProbe {
    data class Result(
        val running: Boolean = false,
        val seconds: Int = 0,
        /** Сколько секунд из них экран был погашен. */
        val darkSeconds: Int = 0,
        /** Самое долгое молчание датчика движения при погашенном экране, мс. */
        val silenceMs: Int = 0,
        /** Шаги по датчику движения (считает Glow) и по датчику шагов телефона (−1 — нет датчика или разрешения). */
        val motionSteps: Int = 0,
        val phoneSteps: Int = -1,
        val hasSensor: Boolean = true,
    )

    const val LENGTH_SEC = 90
    private val _state = MutableStateFlow<Result?>(null)
    val state: StateFlow<Result?> = _state
    private var stop: (() -> Unit)? = null

    fun allowed(context: Context) = Build.VERSION.SDK_INT < 29 ||
        context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    fun start(context: Context) {
        if (stop != null) return
        val app = context.applicationContext
        val sm = app.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val motion = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (motion == null) {
            _state.value = Result(hasSensor = false)
            return
        }
        val steps = if (allowed(app)) sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) else null
        val thread = HandlerThread("glow-steps").apply { start() }
        val handler = Handler(thread.looper)
        val from = SystemClock.elapsedRealtime()
        val counter = StepCounter()
        var phone = 0
        var dark = 0
        var silence = 0L
        var last = from
        var wasDark = false

        fun result(running: Boolean) = Result(
            running, ((SystemClock.elapsedRealtime() - from) / 1000).toInt(), dark, silence.toInt(), counter.steps, if (steps == null) -1 else phone,
        )

        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(e: SensorEvent) {
                if (e.sensor.type == Sensor.TYPE_STEP_DETECTOR) { phone++; return }
                val now = SystemClock.elapsedRealtime()
                if (wasDark) silence = max(silence, now - last)
                last = now
                counter.add(e.timestamp, e.values[0], e.values[1], e.values[2])
            }
        }
        val tick = object : Runnable {
            override fun run() {
                val now = !power.isInteractive
                if (now) dark++
                // Молчание считаем, только если экран погашен уже не первую секунду.
                if (now && wasDark) silence = max(silence, SystemClock.elapsedRealtime() - last)
                wasDark = now
                if (SystemClock.elapsedRealtime() - from >= LENGTH_SEC * 1000L) { stop?.invoke(); return }
                _state.value = result(true)
                handler.postDelayed(this, 1000L)
            }
        }
        stop = {
            stop = null
            sm.unregisterListener(listener)
            handler.removeCallbacks(tick)
            val r = result(false)
            _state.value = r
            thread.quitSafely()
            Diag.log("шаги", "экран погашен ${r.darkSeconds} с, молчание ${r.silenceMs} мс, шагов: Glow ${r.motionSteps}, телефон ${r.phoneSteps}")
        }
        sm.registerListener(listener, motion, SensorManager.SENSOR_DELAY_GAME, handler)
        steps?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_FASTEST, handler) }
        handler.post(tick)
    }

    fun finish() {
        stop?.invoke()
    }
}

/** Шаги по датчику движения: удар ноги — всплеск ускорения. Телефон может лежать как угодно, поэтому берём длину вектора. */
class StepCounter {
    var steps = 0
        private set
    private var slow = 0f
    private var fast = 0f
    private var swing = 0f
    private var up = false
    private var lastStep = 0L
    private var lastTime = 0L

    fun add(nanos: Long, x: Float, y: Float, z: Float) {
        val m = sqrt(x * x + y * y + z * z)
        if (lastTime == 0L) { slow = m; fast = m }
        val dt = ((nanos - lastTime) / 1e9f).coerceIn(0.001f, 0.1f)
        lastTime = nanos
        // Тяжесть и медленные повороты — в slow, дрожь руки гасится в fast.
        slow += (m - slow) * (dt / (0.8f + dt))
        fast += (m - fast) * (dt / (0.05f + dt))
        val v = fast - slow
        // Порог идёт за силой шага: на бегу удары в разы сильнее, чем при ходьбе.
        swing += (kotlin.math.abs(v) - swing) * (dt / (1.5f + dt))
        val bar = max(0.55f, swing * 0.9f)
        if (!up && v > bar && nanos - lastStep > 250_000_000L) {
            up = true
            lastStep = nanos
            steps++
        } else if (up && v < bar * 0.3f) up = false
    }
}
