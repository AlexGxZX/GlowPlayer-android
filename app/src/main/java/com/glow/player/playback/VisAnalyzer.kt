package com.glow.player.playback

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Один кадр анализа для визуализатора. */
class VisFrame {
    val bands = FloatArray(VisAnalyzer.BANDS)
    val peaks = FloatArray(VisAnalyzer.BANDS)
    val waveL = FloatArray(VisAnalyzer.WAVE)
    val waveR = FloatArray(VisAnalyzer.WAVE)
    var level = 0f
    var bass = 0f
    var beat = 0f
}

/**
 * Glow 1.11 — анализ для визуализатора. Работает в своём фоновом потоке и только пока визуализатор открыт.
 * Берёт сэмплы из VisTap (до эквалайзера), со сдвигом на «время звучания», и считает:
 * 64 полосы спектра (логарифмически, в дБ), пики, осциллограмму L/R, уровень, бас и удары.
 */
object VisAnalyzer {
    const val BANDS = 64
    const val WAVE = 512
    private const val N = 2048

    enum class Status { OK, IDLE, BIT_PERFECT, NO_PCM }

    /** Чувствительность 0.5–2. */
    @Volatile var sensitivity = 1f
    /** Плавность 0–1: чем больше, тем медленнее спадают полосы. */
    @Volatile var smoothness = 0.6f
    /** Сдвиг по времени, мс (та же настройка, что у частиц). */
    @Volatile var syncMs = 0
    /** Играет ли музыка сейчас (из интерфейса). */
    @Volatile var playing = false

    @Volatile var status = Status.IDLE
        private set
    /** Последний готовый кадр. Читать только на чтение. */
    @Volatile var frame = VisFrame()
        private set
    private var back = VisFrame()

    private val l = FloatArray(N)
    private val r = FloatArray(N)
    private val re = FloatArray(N)
    private val im = FloatArray(N)
    private val window = FloatArray(N) { i -> (0.5 - 0.5 * cos(2.0 * PI * i / (N - 1))).toFloat() }
    private val bassHistory = FloatArray(40)
    private var bassIdx = 0
    private var lastBeat = 0L
    private var edgesRate = 0
    private var edges = IntArray(BANDS + 1)
    private var centers = FloatArray(BANDS)

    private var thread: Thread? = null
    private val lock = Any()

    fun start() {
        synchronized(lock) {
            VisTap.watchers++
            if (thread?.isAlive == true) return
            thread = Thread({ loop() }, "glow-visualizer").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1; start() }
        }
    }

    fun stop() {
        synchronized(lock) { VisTap.watchers = (VisTap.watchers - 1).coerceAtLeast(0) }
    }

    private fun loop() {
        while (VisTap.watchers > 0) {
            val t0 = System.nanoTime()
            runCatching { step(t0) }
            val spent = (System.nanoTime() - t0) / 1_000_000L
            Thread.sleep((16L - spent).coerceIn(4L, 16L))
        }
        synchronized(lock) { thread = null }
    }

    private fun step(now: Long) {
        val f = back
        val prev = frame
        val st = when {
            AudioFx.bitPerfect -> Status.BIT_PERFECT
            !playing -> Status.IDLE
            now - VisTap.lastWriteNanos > 1_500_000_000L -> Status.NO_PCM
            else -> Status.OK
        }
        status = st
        val end = VisTap.frameAt(now - syncMs * 1_000_000L)
        val ok = st == Status.OK && VisTap.read(end, N, l, r)
        val decay = 0.55f + 0.4f * smoothness.coerceIn(0f, 1f)
        if (!ok) {
            // Тишина: всё плавно опускается.
            for (b in 0 until BANDS) {
                f.bands[b] = prev.bands[b] * decay
                f.peaks[b] = max(f.bands[b], prev.peaks[b] - 0.012f)
            }
            for (i in 0 until WAVE) { f.waveL[i] = prev.waveL[i] * 0.8f; f.waveR[i] = prev.waveR[i] * 0.8f }
            f.level = prev.level * decay; f.bass = prev.bass * decay; f.beat = prev.beat * 0.85f
            publish(f)
            return
        }
        val rate = VisTap.sampleRate
        if (rate != edgesRate) buildEdges(rate)

        var sum = 0.0
        for (i in 0 until N) {
            val m = (l[i] + r[i]) * 0.5f
            sum += (m * m).toDouble()
            re[i] = m * window[i]
            im[i] = 0f
        }
        fft(re, im)
        val sens = sensitivity.coerceIn(0.5f, 2f)
        val floorDb = -62f - 14f * (sens - 1f)
        for (b in 0 until BANDS) {
            val from = edges[b]
            val to = max(edges[b + 1], from + 1)
            var mag = 0f
            for (k in from until to) {
                val m = sqrt(re[k] * re[k] + im[k] * im[k])
                if (m > mag) mag = m
            }
            // Нормировка на окно и размер, наклон +3 дБ/октава — чтобы верха не тонули.
            var db = 20f * log10(mag / (N / 4f) + 1e-9f)
            db += 3f * (ln(centers[b] / 1000f) / ln(2f))
            val v = ((db - floorDb) / -floorDb).coerceIn(0f, 1f)
            val old = prev.bands[b]
            f.bands[b] = if (v > old) old + (v - old) * 0.7f else max(v, old * decay)
            f.peaks[b] = max(f.bands[b], prev.peaks[b] - 0.008f)
        }
        // Осциллограмма — последние 1024 кадра через один.
        val start = N - WAVE * 2
        for (i in 0 until WAVE) { f.waveL[i] = l[start + i * 2]; f.waveR[i] = r[start + i * 2] }

        val level = (sqrt(sum / N).toFloat() * 3f * sens).coerceIn(0f, 1f)
        var bass = 0f
        for (b in 0 until 8) bass += f.bands[b]
        bass /= 8f
        var avg = 0f
        for (x in bassHistory) avg += x
        avg /= bassHistory.size
        bassHistory[bassIdx] = bass
        bassIdx = (bassIdx + 1) % bassHistory.size
        f.beat = if (bass > 0.25f && bass > avg * 1.25f && now - lastBeat > 200_000_000L) { lastBeat = now; 1f } else prev.beat * 0.86f
        f.level = level
        f.bass = bass
        publish(f)
    }

    private fun publish(f: VisFrame) {
        back = frame
        frame = f
    }

    private fun buildEdges(rate: Int) {
        edgesRate = rate
        val binHz = rate.toFloat() / N
        val top = minOf(18000f, rate * 0.47f)
        val lo = 30f
        edges = IntArray(BANDS + 1) { b -> (lo * (top / lo).pow(b.toFloat() / BANDS) / binHz).toInt().coerceIn(1, N / 2 - 1) }
        for (b in 1..BANDS) if (edges[b] <= edges[b - 1]) edges[b] = (edges[b - 1] + 1).coerceAtMost(N / 2 - 1)
        centers = FloatArray(BANDS) { b -> lo * (top / lo).pow((b + 0.5f) / BANDS) }
    }

    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wr = cos(ang).toFloat()
            val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f
                var ci = 0f
                for (k in 0 until len / 2) {
                    val a = i + k
                    val b = a + len / 2
                    val xr = re[b] * cr - im[b] * ci
                    val xi = re[b] * ci + im[b] * cr
                    re[b] = re[a] - xr; im[b] = im[a] - xi
                    re[a] += xr; im[a] += xi
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
