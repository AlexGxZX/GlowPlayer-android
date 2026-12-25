package com.glow.player.data

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/** Характер звука трека. Значения «сырые» — сравниваются между собой по всей медиатеке. */
@Immutable
data class TrackFeatures(
    /** Средняя громкость (RMS). */
    val energy: Float,
    /** Доля баса в общей энергии. */
    val bass: Float,
    /** Спектральный центроид, Гц: чем выше, тем «светлее» звучание. */
    val brightness: Float,
    /** Удары в минуту. */
    val bpm: Float,
    /** Разброс громкости: 0 — ровно, больше — резкие перепады. */
    val dynamics: Float,
)

enum class Mood(val title: String, val subtitle: String) {
    ENERGETIC("Энергичное", "Громко, быстро и ярко"),
    AGGRESSIVE("Агрессивное", "Плотно, тяжело, много баса"),
    BRIGHT("Светлое", "Звонкое и лёгкое"),
    RELAXED("Расслабленное", "Мягкое, неспешное"),
    CALM("Спокойное", "Тихое и светлое"),
    DARK("Мрачное", "Тихое, глухое, тёмное"),
}

/**
 * Хранилище признаков. Один на процесс: им пользуются и интерфейс, и фоновая задача.
 */
object FeatureStore {
    private val _features = MutableStateFlow<Map<Long, TrackFeatures>>(emptyMap())
    val features: StateFlow<Map<Long, TrackFeatures>> = _features
    private val lock = Mutex()
    @Volatile private var loaded = false

    private fun file(context: Context) = File(context.filesDir, "features.json")

    suspend fun ensureLoaded(context: Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (loaded) return@withLock
            val f = file(context)
            if (f.exists()) {
                runCatching {
                    val obj = JSONObject(f.readText())
                    val map = HashMap<Long, TrackFeatures>()
                    obj.keys().forEach { k ->
                        val a = obj.getJSONArray(k)
                        map[k.toLong()] = TrackFeatures(
                            a.getDouble(0).toFloat(), a.getDouble(1).toFloat(), a.getDouble(2).toFloat(),
                            a.getDouble(3).toFloat(), a.getDouble(4).toFloat(),
                        )
                    }
                    _features.value = map
                }
            }
            loaded = true
        }
    }

    fun put(id: Long, f: TrackFeatures) {
        _features.update { it + (id to f) }
    }

    suspend fun save(context: Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            val obj = JSONObject()
            _features.value.forEach { (id, f) ->
                obj.put(id.toString(), org.json.JSONArray().apply {
                    put(f.energy.toDouble()); put(f.bass.toDouble()); put(f.brightness.toDouble())
                    put(f.bpm.toDouble()); put(f.dynamics.toDouble())
                })
            }
            val tmp = File(context.filesDir, "features.json.tmp")
            tmp.writeText(obj.toString())
            if (!tmp.renameTo(file(context))) {
                file(context).writeText(obj.toString())
                tmp.delete()
            }
        }
    }

    suspend fun clear(context: Context) = withContext(Dispatchers.IO) {
        _features.value = emptyMap()
        file(context).delete()
    }
}

/** Настроение по признакам. Нормализуем по всей медиатеке (перцентили), так что громкость мастеринга не мешает. */
class MoodModel(all: Map<Long, TrackFeatures>) {
    private val energies = all.values.map { it.energy }.sorted()
    private val brights = all.values.map { it.brightness }.sorted()
    private val tempos = all.values.map { it.bpm }.sorted()
    private val basses = all.values.map { it.bass }.sorted()

    private fun pct(sorted: List<Float>, v: Float): Float {
        if (sorted.isEmpty()) return 0.5f
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (sorted[mid] < v) lo = mid + 1 else hi = mid
        }
        return lo.toFloat() / sorted.size
    }

    /** Положение трека: энергия, яркость, темп, бас — каждое 0…1 относительно медиатеки. */
    fun position(f: TrackFeatures): FloatArray = floatArrayOf(
        pct(energies, f.energy) * 0.7f + pct(tempos, f.bpm) * 0.3f,
        pct(brights, f.brightness),
        pct(tempos, f.bpm),
        pct(basses, f.bass),
    )

    fun mood(f: TrackFeatures): Mood {
        val p = position(f)
        val e = p[0]
        val b = p[1]
        val bass = p[3]
        return when {
            e >= 0.66f -> if (b >= 0.5f && bass < 0.75f) Mood.ENERGETIC else Mood.AGGRESSIVE
            e <= 0.33f -> if (b >= 0.45f) Mood.CALM else Mood.DARK
            else -> if (b >= 0.5f) Mood.BRIGHT else Mood.RELAXED
        }
    }

    /** 0…1, насколько два трека похожи по характеру звука. */
    fun similarity(a: TrackFeatures, b: TrackFeatures): Float {
        val pa = position(a)
        val pb = position(b)
        var d = 0f
        val w = floatArrayOf(1.4f, 1f, 0.8f, 0.6f)
        for (i in pa.indices) d += w[i] * kotlin.math.abs(pa[i] - pb[i])
        return (1f - d / w.sum()).coerceIn(0f, 1f)
    }
}

/**
 * «Слушает» фрагмент файла без звука: декодирует до 40 секунд из середины трека
 * и считает энергию, долю баса, яркость, темп и динамику.
 */
object FeatureExtractor {
    private const val N = 1024
    private const val MAX_SECONDS = 40

    suspend fun analyze(context: Context, uri: Uri): TrackFeatures? = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) return@withContext null
            extractor.selectTrack(trackIndex)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            if (durationUs > 70_000_000L) extractor.seekTo((durationUs * 0.3).toLong(), MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var isFloat = false
            val acc = Accumulator()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var collected = 0L

            while (!outputDone) {
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buf = codec.getInputBuffer(inIndex)!!
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = codec.outputFormat
                        sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (Build.VERSION.SDK_INT >= 24 && of.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            isFloat = of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        }
                    }
                    outIndex >= 0 -> {
                        val out = codec.getOutputBuffer(outIndex)!!
                        out.position(info.offset)
                        out.limit(info.offset + info.size)
                        out.order(ByteOrder.nativeOrder())
                        if (isFloat) {
                            val fb = out.asFloatBuffer()
                            while (fb.remaining() >= channels) {
                                var m = 0f
                                repeat(channels) { m += fb.get() }
                                acc.add(m / channels, sampleRate)
                                collected++
                            }
                        } else {
                            val sb = out.asShortBuffer()
                            while (sb.remaining() >= channels) {
                                var m = 0f
                                repeat(channels) { m += sb.get() / 32768f }
                                acc.add(m / channels, sampleRate)
                                collected++
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                        if (collected >= sampleRate.toLong() * MAX_SECONDS) outputDone = true
                    }
                }
            }
            acc.result(sampleRate)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /** Накопитель: окна по 1024 сэмпла → RMS, бас, центроид, огибающая ударов. */
    private class Accumulator {
        private val frame = FloatArray(N)
        private var pos = 0
        private val re = FloatArray(N)
        private val im = FloatArray(N)
        private val window = FloatArray(N) { i -> (0.5 - 0.5 * cos(2.0 * PI * i / (N - 1))).toFloat() }
        val rms = ArrayList<Float>()
        val bass = ArrayList<Float>()
        val centroid = ArrayList<Float>()
        val onset = ArrayList<Float>()
        private var prevBass = 0f

        fun add(x: Float, rate: Int) {
            frame[pos++] = x
            if (pos == N) {
                process(rate)
                pos = 0
            }
        }

        private fun process(rate: Int) {
            var sum = 0.0
            for (i in 0 until N) {
                sum += frame[i] * frame[i]
                re[i] = frame[i] * window[i]
                im[i] = 0f
            }
            rms += sqrt(sum / N).toFloat()
            fft(re, im)
            val binHz = rate.toFloat() / N
            var total = 0f
            var weighted = 0f
            var low = 0f
            for (k in 1 until N / 2) {
                val mag = sqrt(re[k] * re[k] + im[k] * im[k])
                total += mag
                weighted += mag * k * binHz
                if (k * binHz < 160f) low += mag
            }
            centroid += if (total > 1e-6f) weighted / total else 0f
            val bassShare = if (total > 1e-6f) low / total else 0f
            bass += bassShare
            onset += (low - prevBass).coerceAtLeast(0f)
            prevBass = low
        }

        fun result(rate: Int): TrackFeatures? {
            if (rms.size < 40) return null
            val meanRms = rms.average().toFloat()
            val sd = sqrt(rms.map { (it - meanRms) * (it - meanRms) }.average()).toFloat()
            return TrackFeatures(
                energy = meanRms,
                bass = bass.average().toFloat(),
                brightness = centroid.average().toFloat(),
                bpm = tempo(rate),
                dynamics = if (meanRms > 1e-5f) sd / meanRms else 0f,
            )
        }

        /** Темп по автокорреляции огибающей ударов, сводим в диапазон 70–180 BPM. */
        private fun tempo(rate: Int): Float {
            val env = onset
            if (env.size < 64) return 0f
            val hopSec = N.toFloat() / rate
            val mean = env.average().toFloat()
            val x = FloatArray(env.size) { env[it] - mean }
            val minLag = (60f / 200f / hopSec).toInt().coerceAtLeast(1)
            val maxLag = (60f / 60f / hopSec).toInt().coerceAtMost(x.size - 1)
            var bestLag = 0
            var best = 0f
            for (lag in minLag..maxLag) {
                var s = 0f
                for (i in lag until x.size) s += x[i] * x[i - lag]
                // Лёгкий приоритет «человеческим» темпам около 120.
                val bpm = 60f / (lag * hopSec)
                val prior = 1f - 0.15f * kotlin.math.abs(ln(bpm / 120f))
                s *= prior
                if (s > best) {
                    best = s
                    bestLag = lag
                }
            }
            if (bestLag == 0) return 0f
            var bpm = 60f / (refine(x, bestLag) * hopSec)
            while (bpm < 70f) bpm *= 2f
            while (bpm > 180f) bpm /= 2f
            return bpm
        }

        /**
         * 2.5: шаг огибающей — 23 мс, поэтому один сдвиг давал ошибку до 4 % (120 читалось как 117 или 123).
         * Ищем тот же пик на 2, 4 и 8 периодах: ошибка делится на их число.
         */
        private fun refine(x: FloatArray, lag: Int): Float {
            var est = lag.toFloat()
            for (m in intArrayOf(2, 4, 8)) {
                val center = est * m
                val span = maxOf(1, m / 2)
                val from = (center - span).toInt()
                val to = (center + span).toInt() + 1
                // Нужен запас: на коротком хвосте автокорреляция случайна.
                if (to >= x.size / 2) break
                var at = 0
                var best = 0f
                for (l in from..to) {
                    var s = 0f
                    for (i in l until x.size) s += x[i] * x[i - l]
                    s /= (x.size - l)
                    if (s > best) { best = s; at = l }
                }
                if (at == 0) break
                est = at.toFloat() / m
            }
            return est
        }

        private fun fft(re: FloatArray, im: FloatArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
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
                        re[b] = re[a] - xr
                        im[b] = im[a] - xi
                        re[a] += xr
                        im[a] += xi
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
}
