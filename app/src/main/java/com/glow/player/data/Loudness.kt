package com.glow.player.data

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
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
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan

/**
 * 2.1: громкость трека по EBU R128 / ITU-R BS.1770 (как ReplayGain 2 и Rust-ядро ПК: цель −18 LUFS).
 * Трек декодируется целиком в фоне один раз, результат (LUFS) хранится в r128.json.
 */
object R128Store {
    const val TARGET_LUFS = -18f

    private val _lufs = MutableStateFlow<Map<Long, Float>>(emptyMap())
    val lufs: StateFlow<Map<Long, Float>> = _lufs
    private val lock = Mutex()
    @Volatile private var loaded = false
    /** Один замер за раз: декодер не должен мешать воспроизведению. */
    private val measureLock = Mutex()
    private val failed: MutableSet<Long> = java.util.Collections.synchronizedSet(HashSet())

    private fun file(context: Context) = File(context.filesDir, "r128.json")

    /** Ещё не измерен и не падал при замере. */
    fun needs(id: Long): Boolean = id !in _lufs.value && id !in failed

    /** Усиление до цели, дБ, или null, если трек ещё не измерен. */
    fun gainDb(id: Long): Float? = _lufs.value[id]?.let { (TARGET_LUFS - it).coerceIn(-12f, 9f) }

    suspend fun ensureLoaded(context: Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (loaded) return@withLock
            runCatching {
                val f = file(context)
                if (f.exists()) {
                    val obj = JSONObject(f.readText())
                    val map = HashMap<Long, Float>()
                    obj.keys().forEach { k -> map[k.toLong()] = obj.getDouble(k).toFloat() }
                    _lufs.value = map
                }
            }
            loaded = true
        }
    }

    private suspend fun save(context: Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            runCatching {
                val obj = JSONObject()
                _lufs.value.forEach { (id, v) -> obj.put(id.toString(), v.toDouble()) }
                val tmp = File(context.filesDir, "r128.json.tmp")
                tmp.writeText(obj.toString())
                if (!tmp.renameTo(file(context))) {
                    file(context).writeText(obj.toString())
                    tmp.delete()
                }
            }
        }
    }

    /** Измеряет трек, если ещё не измерен. Возвращает LUFS или null. */
    suspend fun ensure(context: Context, id: Long, uri: Uri): Float? {
        ensureLoaded(context)
        _lufs.value[id]?.let { return it }
        return measureLock.withLock {
            _lufs.value[id]?.let { return@withLock it }
            if (id in failed) return@withLock null
            val v = measure(context, uri)
            if (v == null) {
                failed += id
            } else {
                _lufs.update { it + (id to v) }
                save(context)
            }
            v
        }
    }

    suspend fun clear(context: Context) = withContext(Dispatchers.IO) {
        _lufs.value = emptyMap()
        failed.clear()
        file(context).delete()
    }

    /** Декодирует файл и считает интегральную громкость (K-фильтр, блоки 400 мс, гейты −70 и −10 LU). */
    suspend fun measure(context: Context, uri: Uri): Float? = withContext(Dispatchers.IO) {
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
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var meter = Meter(format.getInteger(MediaFormat.KEY_SAMPLE_RATE), format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
            var isFloat = false
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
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
                        val rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        val ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (rate != meter.rate || ch != meter.channels) meter = Meter(rate, ch)
                        if (Build.VERSION.SDK_INT >= 24 && of.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            isFloat = of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        }
                    }
                    outIndex >= 0 -> {
                        val out = codec.getOutputBuffer(outIndex)!!
                        out.position(info.offset)
                        out.limit(info.offset + info.size)
                        out.order(ByteOrder.nativeOrder())
                        val chs = meter.channels
                        if (isFloat) {
                            val fb = out.asFloatBuffer()
                            while (fb.remaining() >= chs) {
                                for (c in 0 until chs) meter.sample(c, fb.get().toDouble())
                                meter.endFrame()
                            }
                        } else {
                            val sb = out.asShortBuffer()
                            while (sb.remaining() >= chs) {
                                for (c in 0 until chs) meter.sample(c, sb.get() / 32768.0)
                                meter.endFrame()
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                        // Очень длинные записи (миксы, аудиокниги): хватит первых 20 минут.
                        if (meter.seconds() > 20 * 60) outputDone = true
                    }
                }
            }
            meter.integrated()
        } catch (e: Exception) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /** Измеритель BS.1770: K-фильтр (полка + срез низов) и квадраты по кадрам 100 мс. */
    private class Meter(val rate: Int, val channels: Int) {
        private val pb: DoubleArray
        private val pa: DoubleArray
        private val rb = doubleArrayOf(1.0, -2.0, 1.0)
        private val ra: DoubleArray
        private val z = Array(channels) { DoubleArray(4) }
        private val weight = DoubleArray(channels) { c ->
            // 5.1: LFE (4-й канал) не считается, тыловые — с весом 1.41.
            if (channels == 6) when (c) { 3 -> 0.0; 4, 5 -> 1.41; else -> 1.0 } else 1.0
        }
        private var acc = 0.0
        private var frames = 0
        private var total = 0L
        private val step = (rate / 10).coerceAtLeast(1)
        private val sub = ArrayList<Double>()
        private val cur = DoubleArray(channels)

        init {
            // Коэффициенты для любой частоты — как в libebur128.
            var f0 = 1681.974450955533
            val g = 3.999843853973347
            var q = 0.7071752369554196
            var k = tan(PI * f0 / rate)
            val vh = 10.0.pow(g / 20.0)
            val vb = vh.pow(0.4996667741545416)
            var a0 = 1.0 + k / q + k * k
            pb = doubleArrayOf((vh + vb * k / q + k * k) / a0, 2.0 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0)
            pa = doubleArrayOf(1.0, 2.0 * (k * k - 1.0) / a0, (1.0 - k / q + k * k) / a0)
            f0 = 38.13547087602444
            q = 0.5003270373238773
            k = tan(PI * f0 / rate)
            a0 = 1.0 + k / q + k * k
            ra = doubleArrayOf(1.0, 2.0 * (k * k - 1.0) / a0, (1.0 - k / q + k * k) / a0)
        }

        fun sample(c: Int, x: Double) {
            val s = z[c]
            // Ступень 1 — полка, ступень 2 — срез низов (прямая форма I).
            val y1 = pb[0] * x + pb[1] * s[0] + pb[2] * s[1] - pa[1] * s[2] - pa[2] * s[3]
            s[1] = s[0]; s[0] = x; s[3] = s[2]; s[2] = y1
            cur[c] = y1
        }

        private val z2 = Array(channels) { DoubleArray(4) }

        fun endFrame() {
            var e = 0.0
            for (c in 0 until channels) {
                val s = z2[c]
                val x = cur[c]
                val y = rb[0] * x + rb[1] * s[0] + rb[2] * s[1] - ra[1] * s[2] - ra[2] * s[3]
                s[1] = s[0]; s[0] = x; s[3] = s[2]; s[2] = y
                e += weight[c] * y * y
            }
            acc += e
            frames++
            total++
            if (frames >= step) {
                sub += acc / frames
                acc = 0.0
                frames = 0
            }
        }

        fun seconds(): Long = total / rate

        fun integrated(): Float? {
            if (sub.size < 4) return null
            // Блоки 400 мс с перекрытием 75 %: среднее четырёх соседних кусков по 100 мс.
            val blocks = DoubleArray(sub.size - 3) { i -> (sub[i] + sub[i + 1] + sub[i + 2] + sub[i + 3]) / 4.0 }
            fun lufs(e: Double) = -0.691 + 10.0 * log10(e)
            val abs = blocks.filter { it > 0.0 && lufs(it) > -70.0 }
            if (abs.isEmpty()) return null
            val rel = lufs(abs.average()) - 10.0
            val gated = abs.filter { lufs(it) > rel }
            if (gated.isEmpty()) return null
            return lufs(gated.average()).toFloat()
        }
    }
}
