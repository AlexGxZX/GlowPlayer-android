package com.glow.player.data

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Время кадров одного экрана: сколько нарисовано и как долго. Считает только нарисованное: стоящий экран кадров не просит. */
internal class FrameStats {
    /** Столбики по 1 мс, последний — всё, что дольше. */
    private val hist = IntArray(MAX_MS + 1)
    var count = 0; private set
    var slow = 0; private set
    var worst = 0f; private set

    fun add(ms: Float, budget: Float) {
        hist[ms.toInt().coerceIn(0, MAX_MS)]++
        count++
        if (ms > budget) slow++
        if (ms > worst) worst = ms
    }

    /** Время, быстрее которого нарисована доля [q] кадров. */
    fun quantile(q: Float): Int {
        if (count == 0) return 0
        val need = kotlin.math.ceil(count * q.toDouble()).toInt().coerceIn(1, count)
        var sum = 0
        for (i in hist.indices) { sum += hist[i]; if (sum >= need) return i + 1 }
        return MAX_MS
    }

    fun line(name: String): String = String.format(
        Locale.US, "%s: кадров %d, медленных %.1f%%, 50%% ≤ %d, 90%% ≤ %d, 99%% ≤ %d, худший %.0f мс",
        name, count, if (count == 0) 0f else slow * 100f / count, quantile(0.5f), quantile(0.9f), quantile(0.99f), worst,
    )

    private companion object { const val MAX_MS = 200 }
}

/**
 * 2.4: журнал скорости — точка отсчёта для Glow X. Запуск (от старта процесса до первого кадра и до медиатеки)
 * и время кадров по экранам. Хранится на телефоне в logs/speed.txt и уходит вместе с журналом, когда его отправляют.
 */
object SpeedLog {
    private const val SESSIONS = 20
    private const val FILE = "speed.txt"
    private val stats = LinkedHashMap<String, FrameStats>()
    private val thread by lazy { HandlerThread("glow-speed").apply { start() } }
    private val handler by lazy { Handler(thread.looper) }
    private var firstActivity = true
    @Volatile private var cold = false
    @Volatile private var firstFrame = -1L
    @Volatile private var library = -1L
    private var budget = 16.7f
    private val time = SimpleDateFormat("MM-dd HH:mm", Locale.US)

    private fun sinceStart(): Long = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()

    fun attach(activity: Activity) {
        // Процесс мог жить давно ради музыки или виджета — тогда это не запуск с нуля.
        if (firstActivity) cold = sinceStart() < 3_000
        firstActivity = false
        @Suppress("DEPRECATION")
        val hz = activity.windowManager.defaultDisplay?.refreshRate?.takeIf { it > 20f } ?: 60f
        budget = 1000f / hz
        runCatching { activity.window.addOnFrameMetricsAvailableListener(listener, handler) }
            .onFailure { Diag.log("скорость", "кадры не измеряются: ${it.message}") }
    }

    fun detach(activity: Activity) {
        runCatching { activity.window.removeOnFrameMetricsAvailableListener(listener) }
    }

    private val listener = Window.OnFrameMetricsAvailableListener { _, m, _ ->
        val first = m.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L
        if (first) {
            if (cold && firstFrame < 0) firstFrame = sinceStart()
            // Первый кадр окна всегда долгий: он уже учтён в запуске.
            return@OnFrameMetricsAvailableListener
        }
        val ms = m.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000f
        // Android 12+ сам знает, к какому сроку кадр был нужен.
        val limit = if (Build.VERSION.SDK_INT >= 31) (m.getMetric(FrameMetrics.DEADLINE) / 1_000_000f).takeIf { it > 1f } ?: budget else budget
        add(Diag.screen, ms, limit)
    }

    internal fun add(screen: String, ms: Float, limit: Float) = synchronized(stats) { stats.getOrPut(screen) { FrameStats() }.add(ms, limit) }

    /** Медиатека впервые показана — с этого места приложением можно пользоваться. */
    fun libraryShown(tracks: Int) {
        if (library >= 0) return
        library = sinceStart()
        if (cold) Diag.log("скорость", "медиатека через $library мс, треков $tracks")
    }

    fun summary(): String = buildString {
        if (cold && firstFrame >= 0) append("запуск: первый кадр $firstFrame мс, медиатека ${if (library >= 0) "$library мс" else "не открыта"}\n")
        append("экран ${(1000f / budget).roundToInt()} Гц, кадр не дольше ${String.format(Locale.US, "%.1f", budget)} мс\n")
        synchronized(stats) { stats.entries.filter { it.value.count >= 30 }.sortedByDescending { it.value.count }.forEach { append(it.value.line(it.key)).append('\n') } }
    }

    /** Свернули Glow — запись этого запуска в файл (последние [SESSIONS]). */
    fun save(context: Context) {
        val head = "== ${time.format(Date(System.currentTimeMillis() - sinceStart()))} pid ${Process.myPid()}"
        val body = "$head · ${Diag.deviceInfo(context)}\n${summary()}"
        val dir = File(context.filesDir, "logs")
        handler.post {
            runCatching {
                val f = File(dir.apply { mkdirs() }, FILE)
                f.writeText(merge(if (f.exists()) f.readText() else "", head, body))
            }
        }
    }

    /** Заменяет запись этого же запуска и держит последние [SESSIONS]. */
    internal fun merge(old: String, head: String, body: String): String =
        (old.split(Regex("(?m)^(?=== )")).filter { it.isNotBlank() && !it.startsWith("$head ") } + body).takeLast(SESSIONS).joinToString("")

    fun reset() = synchronized(stats) { stats.clear() }
}
