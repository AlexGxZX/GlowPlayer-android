package com.glow.player.data

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.MediaExtractorCompat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Кусок звука: стерео 16 бит подряд (л, п, л, п…), [frames] кадров, первый стоит в файле на месте [at]. */
class PcmBlock(val data: ShortArray, val frames: Int, val at: Long)

/** Откуда берётся звук кусками. Перемотка попадает чуть раньше просимого места, метка [PcmBlock.at] говорит, куда именно. */
interface PcmSource : java.io.Closeable {
    val rate: Int
    val durationUs: Long
    /** После перемотки метка времени может ошибаться (MP3 с переменным битрейтом): куски надо стыковать по звуку. */
    val roughSeek: Boolean
    fun seek(us: Long)
    fun next(): PcmBlock?
}

/**
 * Glow X: файл → звук в память, с любого места. Разбирает файл тем же кодом, что и плеер (Media3), поэтому время здесь
 * и в плеере совпадает и на MP3 с переменным битрейтом. Один объект — один поток, после работы [close].
 *
 * Хай-рез (выше 48 кГц) сразу прореживается вдвое или вчетверо: для пальца и анализа этого хватает, а памяти нужно меньше.
 */
@OptIn(UnstableApi::class)
class PcmReader(context: Context, uri: Uri) : PcmSource {
    private val extractor = MediaExtractorCompat(com.glow.player.playback.GlowExtractors(context), DefaultDataSource.Factory(context))
    private val codec: MediaCodec
    private val info = MediaCodec.BufferInfo()
    private var srcRate = 44100
    private var channels = 2
    private var float = false
    private var thin = 1
    private var inputDone = false
    private var outputDone = false
    /** Место первого кадра после перемотки; дальше считаем сами: метки времени округлены до микросекунд. */
    private var cursor = -1L

    private val mime: String
    override val durationUs: Long
    /** Частота того, что отдаёт [next]. */
    override val rate: Int get() = srcRate / thin
    override val roughSeek: Boolean get() = mime == "audio/mpeg" || mime == "audio/mpeg-L2"

    init {
        var c: MediaCodec? = null
        try {
            extractor.setDataSource(uri, 0L)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw java.io.IOException("в файле нет звука")
            val f = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            mime = f.getString(MediaFormat.KEY_MIME)!!
            durationUs = if (f.containsKey(MediaFormat.KEY_DURATION)) f.getLong(MediaFormat.KEY_DURATION) else 0L
            // Обрезку начала декодером выключаем: после перемотки она не работает, и время бы разъехалось.
            if (f.containsKey(ENCODER_DELAY)) f.setInteger(ENCODER_DELAY, 0)
            if (f.containsKey(ENCODER_PADDING)) f.setInteger(ENCODER_PADDING, 0)
            setFormat(f)
            c = MediaCodec.createDecoderByType(mime)
            c.configure(f, null, null, 0)
            c.start()
            codec = c
        } catch (e: Exception) {
            runCatching { c?.release() }
            runCatching { extractor.release() }
            throw e
        }
    }

    private fun setFormat(f: MediaFormat) {
        srcRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
        thin = when { srcRate > 96_000 -> 4; srcRate > 48_000 -> 2; else -> 1 }
        if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) float = f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
    }

    /** Следующий [next] начнётся с этого места или чуть раньше. */
    override fun seek(us: Long) {
        extractor.seekTo(us.coerceAtLeast(0L), MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
        codec.flush()
        inputDone = false
        outputDone = false
        cursor = -1L
    }

    /** Следующий кусок или null — файл кончился. */
    override fun next(): PcmBlock? {
        var idle = 0
        while (!outputDone) {
            feed()
            val i = codec.dequeueOutputBuffer(info, 5_000)
            if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                setFormat(codec.outputFormat)
                cursor = -1L
            } else if (i >= 0) {
                idle = 0
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                val block = if (info.size > 0) read(codec.getOutputBuffer(i)!!) else null
                codec.releaseOutputBuffer(i, false)
                if (block != null) return block
            } else if (++idle > 400) {
                // Декодер молчит больше двух секунд — не ждём вечно.
                throw java.io.IOException("декодер не отвечает")
            }
        }
        return null
    }

    private fun feed() {
        while (!inputDone) {
            val i = codec.dequeueInputBuffer(0)
            if (i < 0) return
            val buf = codec.getInputBuffer(i)!!
            val size = extractor.readSampleData(buf, 0)
            if (size < 0) {
                codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                inputDone = true
            } else {
                codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                extractor.advance()
            }
        }
    }

    private fun read(b: ByteBuffer): PcmBlock? {
        b.position(info.offset)
        b.limit(info.offset + info.size)
        b.order(ByteOrder.nativeOrder())
        if (cursor < 0) cursor = Math.round(info.presentationTimeUs * rate / 1e6)
        val n = info.size / ((if (float) 4 else 2) * channels) / thin
        if (n == 0) return null
        val out = ShortArray(n * 2)
        val fb = if (float) b.asFloatBuffer() else null
        val sb = if (float) null else b.asShortBuffer()
        val ch = channels
        for (i in 0 until n) {
            var l = 0f
            var r = 0f
            for (t in 0 until thin) {
                val at = (i * thin + t) * ch
                fun s(c: Int): Float = if (fb != null) fb.get(at + c) * 32768f else sb!!.get(at + c).toFloat()
                val a = s(0)
                val z = if (ch > 1) s(1) else a
                // Из объёмного звука берём перёд и центр.
                val mid = if (ch == 3 || ch >= 5) s(2) * 0.7f else 0f
                l += a + mid
                r += z + mid
            }
            out[i * 2] = (l / thin).roundToInt().coerceIn(-32768, 32767).toShort()
            out[i * 2 + 1] = (r / thin).roundToInt().coerceIn(-32768, 32767).toShort()
        }
        return PcmBlock(out, n, cursor).also { cursor += n }
    }

    override fun close() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { extractor.release() }
    }

    private companion object {
        // Константы MediaFormat с API 30, сами ключи понимают и старые версии.
        const val ENCODER_DELAY = "encoder-delay"
        const val ENCODER_PADDING = "encoder-padding"
    }
}
