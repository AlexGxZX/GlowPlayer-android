package com.glow.player.data

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import com.glow.player.playback.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.sqrt

/** 2.4: кадры видео без плеера — для яркой миниатюры. */
object VideoFrames {
    /** Средняя яркость 0..255, ниже которой миниатюра считается чёрной. */
    const val DARK = 26

    fun brightness(b: Bitmap): Int {
        val s = Bitmap.createScaledBitmap(if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b, 16, 9, true)
        val px = IntArray(16 * 9)
        s.getPixels(px, 0, 16, 0, 0, 16, 9)
        return px.sumOf { c -> ((c shr 16 and 0xFF) * 3 + (c shr 8 and 0xFF) * 6 + (c and 0xFF)) / 10 } / px.size
    }

    fun brightFrame(context: Context, v: VideoItem): Bitmap? {
        if (v.durationMs < 2_000) return null
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, v.uri)
            var best: Bitmap? = null
            var light = -1
            for (part in listOf(0.12f, 0.3f, 0.5f)) {
                val f = r.frame((v.durationMs * part).toLong(), 320, 180) ?: continue
                val b = brightness(f)
                if (b > light) { best = f; light = b }
                if (b >= DARK * 2) break
            }
            best
        } catch (e: Exception) {
            null
        } finally {
            runCatching { r.release() }
        }
    }
}

/** Ближайший ключевой кадр, вписанный в [w]×[h]. */
private fun MediaMetadataRetriever.frame(ms: Long, w: Int, h: Int): Bitmap? = runCatching {
    if (Build.VERSION.SDK_INT >= 27) getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w, h)
    else getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { f ->
        val k = minOf(w.toFloat() / f.width, h.toFloat() / f.height)
        Bitmap.createScaledBitmap(f, (f.width * k).toInt().coerceAtLeast(1), (f.height * k).toInt().coerceAtLeast(1), true)
    }
}.getOrNull()

/** 2.4: превью кадров при перемотке. Живёт, пока открыто одно видео. */
class VideoPreview(private val context: Context, private val uri: Uri, durationMs: Long) {
    private val lock = Mutex()
    private var retriever: MediaMetadataRetriever? = null
    private var closed = false
    /** Кадры с шагом по длине фильма: рядом стоящие места показывают один и тот же кадр. */
    private val step = (durationMs / 150).coerceIn(1_000L, 30_000L)
    private val cache = LruCache<Long, Bitmap>(60)

    fun slot(ms: Long): Long = ms / step * step

    fun cached(ms: Long): Bitmap? = cache.get(slot(ms))

    suspend fun at(ms: Long): Bitmap? = lock.withLock {
        val key = slot(ms)
        cache.get(key)?.let { return it }
        if (closed) return null
        withContext(Dispatchers.IO) {
            val r = retriever ?: MediaMetadataRetriever().also {
                retriever = it
                runCatching { it.setDataSource(context, uri) }
            }
            r.frame(key, 256, 144)
        }?.also { cache.put(key, it) }
    }

    suspend fun close() = lock.withLock {
        closed = true
        withContext(Dispatchers.IO) { runCatching { retriever?.release() } }
        retriever = null
    }
}

/**
 * 2.4: громкость по длине видео для полосы перемотки. Фильм целиком не распаковываем:
 * в [POINTS] местах берём короткий кусок звука. Готовое хранится в кэше.
 */
object VideoWave {
    const val POINTS = 120
    private const val BUDGET_MS = 25_000L

    private fun file(context: Context, v: VideoItem) = File(File(context.cacheDir, "video_wave"), "${v.id}_${v.sizeBytes}.bin")

    suspend fun load(context: Context, v: VideoItem): FloatArray? = withContext(Dispatchers.IO) {
        val f = file(context, v)
        if (f.exists()) {
            val b = runCatching { f.readBytes() }.getOrNull()
            if (b != null && b.size == POINTS) return@withContext FloatArray(POINTS) { (b[it].toInt() and 0xFF) / 255f }
        }
        if (v.durationMs < 5_000) return@withContext null
        val w = measure(context, v) ?: return@withContext null
        runCatching {
            f.parentFile?.mkdirs()
            f.writeBytes(ByteArray(POINTS) { (w[it] * 255).toInt().coerceIn(0, 255).toByte() })
        }
        w
    }

    private suspend fun measure(context: Context, v: VideoItem): FloatArray? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(context, v.uri, null)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            val format = ex.getTrackFormat(track)
            ex.selectTrack(track)
            // Нет декодера (DTS, иногда AC3) — полоса останется обычной.
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME) ?: return null)
            codec = c
            c.configure(format, null, null, 0)
            c.start()
            val out = FloatArray(POINTS)
            val until = System.currentTimeMillis() + BUDGET_MS
            for (i in 0 until POINTS) {
                coroutineContext.ensureActive()
                if (System.currentTimeMillis() > until) return null
                ex.seekTo(v.durationMs * 1000L * i / POINTS, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                out[i] = piece(ex, c)
                c.flush()
            }
            val max = out.max()
            if (max <= 0.0001f) return null
            // Корень — чтобы тихие разговоры тоже было видно рядом со взрывами.
            return FloatArray(POINTS) { sqrt(out[it] / max) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Diag.log("видео", "волна: ${e.message}")
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { ex.release() }
        }
    }

    /** Средняя громкость нескольких кадров звука с текущего места. */
    private fun piece(ex: MediaExtractor, c: MediaCodec): Float {
        val info = MediaCodec.BufferInfo()
        var fed = 0
        var got = 0
        var sum = 0.0
        var n = 0L
        var idle = 0
        while (got < 4 && idle < 25) {
            if (fed < 12) {
                val i = c.dequeueInputBuffer(0)
                if (i >= 0) {
                    val size = c.getInputBuffer(i)?.let { ex.readSampleData(it, 0) } ?: -1
                    if (size < 0) fed = 12.also { c.queueInputBuffer(i, 0, 0, 0, 0) }
                    else {
                        c.queueInputBuffer(i, 0, size, ex.sampleTime, 0)
                        ex.advance()
                        fed++
                    }
                }
            }
            val o = c.dequeueOutputBuffer(info, 4_000)
            if (o < 0) { idle++; continue }
            idle = 0
            val buf = c.getOutputBuffer(o)
            if (buf != null && info.size > 0) {
                buf.position(info.offset).limit(info.offset + info.size)
                val of = c.getOutputFormat(o)
                val float = of.containsKey(MediaFormat.KEY_PCM_ENCODING) && of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                buf.order(ByteOrder.nativeOrder())
                if (float) {
                    val s = buf.asFloatBuffer()
                    while (s.hasRemaining()) { sum += abs(s.get()); n++ }
                } else {
                    val s = buf.asShortBuffer()
                    while (s.hasRemaining()) { sum += abs(s.get().toInt()) / 32768.0; n++ }
                }
                got++
            }
            c.releaseOutputBuffer(o, false)
        }
        return if (n == 0L) 0f else (sum / n).toFloat()
    }
}
