package com.glow.player.data

import android.content.ContentValues
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/*
 * 1.13 — аудиоредактор. Неразрушающе: правки — это список операций (EditState),
 * исходный файл не меняется никогда. Результат сохраняется копией в Music/Glow/Правки.
 * Звук декодируется один раз во временный PCM (кэш), из него же идут предпросмотр и экспорт.
 */

/** Отрезок исходного файла, мс. */
@Immutable
data class Seg(val start: Long, val end: Long) {
    val len: Long get() = end - start
}

/** Все правки. Время выделения и операций — по шкале результата (после вырезов). */
@Immutable
data class EditState(
    val segments: List<Seg>,
    val gainDb: Float = 0f,
    val normalize: Boolean = false,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
) {
    val lengthMs: Long get() = segments.sumOf { it.len }

    /** Только вырезы и обрезка — MP3 можно сохранить без перекодирования. */
    val onlyCuts: Boolean get() = gainDb == 0f && !normalize && fadeInMs == 0L && fadeOutMs == 0L

    /** Оставить только [a, b) результата. */
    fun keep(a: Long, b: Long): EditState = copy(segments = slice(a, b)).fit()

    /** Убрать [a, b) результата. */
    fun cut(a: Long, b: Long): EditState = copy(segments = join(slice(0, a) + slice(b, lengthMs))).fit()

    /** Время результата → время исходного файла. */
    fun toSource(ms: Long): Long {
        var rest = ms.coerceAtLeast(0)
        for (s in segments) {
            if (rest < s.len) return s.start + rest
            rest -= s.len
        }
        return segments.lastOrNull()?.end ?: 0L
    }

    /** Границы вырезов на шкале результата (для отметок на волне). */
    val joints: List<Long>
        get() {
            var pos = 0L
            return segments.dropLast(1).map { pos += it.len; pos }
        }

    private fun slice(a: Long, b: Long): List<Seg> {
        val out = ArrayList<Seg>()
        var pos = 0L
        for (s in segments) {
            val s0 = pos
            val s1 = pos + s.len
            val x = max(a, s0)
            val y = min(b, s1)
            if (y > x) out += Seg(s.start + (x - s0), s.start + (y - s0))
            pos = s1
        }
        return out
    }

    private fun join(list: List<Seg>): List<Seg> {
        val out = ArrayList<Seg>()
        list.forEach { s -> if (out.isNotEmpty() && out.last().end == s.start) out[out.lastIndex] = Seg(out.last().start, s.end) else out += s }
        return out
    }

    /** Плавности не длиннее половины результата. */
    private fun fit(): EditState {
        val half = lengthMs / 2
        return copy(fadeInMs = min(fadeInMs, half), fadeOutMs = min(fadeOutMs, half))
    }
}

/** Форматы сохранения. */
enum class EditFormat(val title: String, val ext: String, val mime: String, val lossy: Boolean) {
    MP3_COPY("MP3 без перекодирования", "mp3", "audio/mpeg", false),
    FLAC("FLAC", "flac", "audio/flac", false),
    WAV("WAV", "wav", "audio/x-wav", false),
    AAC("M4A · AAC 256", "m4a", "audio/mp4", true),
}

/** Расшифрованный звук во временном файле: 16 бит, 1–2 канала, little-endian. */
class PcmCache(
    val file: File,
    val sampleRate: Int,
    val channels: Int,
    val frames: Long,
    /** Пики блоков по 10 мс (0..1). */
    val blocks: FloatArray,
) {
    val durationMs: Long get() = frames * 1000 / sampleRate
}

/** Отрисовка результата из кэша: громкость, нормализация, плавности, мягкие стыки вырезов. */
class EditRenderer(private val c: PcmCache, private val st: EditState, peak: Float) {
    private val rate = c.sampleRate
    private val ch = c.channels
    private val segs: List<Pair<Long, Long>> = st.segments.map { msToFrame(it.start) to (msToFrame(it.end) - msToFrame(it.start)).coerceAtLeast(0) }
    val total: Long = segs.sumOf { it.second }
    private val gain: Float = if (st.normalize && peak > 0.0001f) 0.891f / peak else 10f.pow(st.gainDb / 20f)
    private val fadeIn = msToFrame(st.fadeInMs)
    private val fadeOut = msToFrame(st.fadeOutMs)
    private val joint = (rate * 0.004).toLong().coerceAtLeast(1)
    private var bytes = ByteArray(0)

    fun msToFrame(ms: Long): Long = ms * rate / 1000
    fun frameToMs(f: Long): Long = f * 1000 / rate

    /** Прочитать до [want] кадров результата, начиная с [pos]. Возвращает число кадров. */
    fun read(pos: Long, dst: ShortArray, want: Int, raf: RandomAccessFile): Int {
        var done = 0
        var segStart = 0L
        for ((i, s) in segs.withIndex()) {
            val (src, len) = s
            val segEnd = segStart + len
            val at = pos + done
            if (at >= segEnd) { segStart = segEnd; continue }
            if (done >= want) break
            val off = at - segStart
            val n = min((want - done).toLong(), len - off).toInt()
            val need = n * ch * 2
            if (bytes.size < need) bytes = ByteArray(need)
            raf.seek((src + off) * ch * 2)
            raf.readFully(bytes, 0, need)
            val bb = ByteBuffer.wrap(bytes, 0, need).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            for (k in 0 until n) {
                val outF = at + k
                val inSeg = off + k
                var g = gain
                if (fadeIn > 0 && outF < fadeIn) g *= smooth(outF.toFloat() / fadeIn)
                if (fadeOut > 0 && outF > total - fadeOut) g *= smooth((total - outF).toFloat() / fadeOut)
                if (i > 0 && inSeg < joint) g *= inSeg.toFloat() / joint
                if (i < segs.lastIndex && len - inSeg <= joint) g *= (len - inSeg).toFloat() / joint
                for (chn in 0 until ch) {
                    val v = bb.get() * g
                    dst[(done + k) * ch + chn] = v.coerceIn(-32768f, 32767f).toInt().toShort()
                }
            }
            done += n
            segStart = segEnd
        }
        return done
    }

    private fun smooth(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }
}

object AudioEditor {
    class Unsupported(msg: String) : IOException(msg)

    private fun dir(context: Context) = File(context.cacheDir, "editor").apply { mkdirs() }

    /** Есть ли на телефоне кодировщик FLAC. */
    fun canFlac(rate: Int, ch: Int): Boolean = runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_FLAC, rate, ch)) != null
    }.getOrDefault(false)

    fun isMp3(t: Track) = t.fileName.endsWith(".mp3", true) || t.mime == "audio/mpeg"
    fun isLossless(t: Track): Boolean {
        val e = t.fileName.substringAfterLast('.', "").lowercase()
        return e in setOf("flac", "wav", "aiff", "aif", "alac", "ape", "wv") || t.mime.contains("flac") || t.mime.contains("wav")
    }

    /** Декодировать трек во временный PCM. */
    suspend fun decode(context: Context, track: Track, onProgress: (Float) -> Unit): PcmCache = withContext(Dispatchers.IO) {
        dir(context).listFiles()?.forEach { it.delete() }
        val ex = MediaExtractor()
        try {
            runCatching { ex.setDataSource(context, track.uri, null) }.onFailure { throw Unsupported("Не получилось открыть файл") }
            val ti = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: throw Unsupported("В файле нет звука")
            ex.selectTrack(ti)
            val fmt = ex.getTrackFormat(ti)
            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var inCh = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else track.durationMs * 1000
            // Нужно место: 16 бит × каналы × длительность, с запасом.
            val need = durUs / 1_000_000 * rate * min(inCh, 2) * 2 + 50L * 1024 * 1024
            val free = runCatching { StatFs(context.cacheDir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
            if (free < need) throw IOException("Мало места: нужно ${need / 1024 / 1024} МБ")
            val codec = runCatching { MediaCodec.createDecoderByType(mime).also { it.configure(fmt, null, null, 0) } }
                .getOrElse { throw Unsupported("Этот формат редактор пока не открывает") }
            codec.start()
            val outFile = File(dir(context), "source.pcm")
            var float = false
            var outCh = min(inCh, 2)
            var frames = 0L
            var blockFrames = max(1, rate / 100)
            var blockFill = 0
            var blockMax = 0f
            val blocks = FloatList()
            var buf = ByteArray(0)
            BufferedOutputStream(FileOutputStream(outFile), 1 shl 16).use { out ->
                val info = MediaCodec.BufferInfo()
                var inEos = false
                var outEos = false
                var formatKnown = false
                while (!outEos) {
                    coroutineContext.ensureActive()
                    if (!inEos) {
                        val ii = codec.dequeueInputBuffer(10_000)
                        if (ii >= 0) {
                            val ib = codec.getInputBuffer(ii)!!
                            val n = ex.readSampleData(ib, 0)
                            if (n < 0) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEos = true }
                            else { codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() }
                        }
                    }
                    val oi = codec.dequeueOutputBuffer(info, 10_000)
                    if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!formatKnown) {
                            val of = codec.outputFormat
                            rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            inCh = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            outCh = min(inCh, 2)
                            float = of.containsKey(MediaFormat.KEY_PCM_ENCODING) && of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                            blockFrames = max(1, rate / 100)
                            formatKnown = true
                        }
                    } else if (oi >= 0) {
                        val ob = codec.getOutputBuffer(oi)!!
                        ob.position(info.offset); ob.limit(info.offset + info.size)
                        ob.order(ByteOrder.LITTLE_ENDIAN)
                        val n = if (float) info.size / 4 / inCh else info.size / 2 / inCh
                        if (buf.size < n * outCh * 2) buf = ByteArray(n * outCh * 2)
                        var w = 0
                        val fb = if (float) ob.asFloatBuffer() else null
                        val sb = if (!float) ob.asShortBuffer() else null
                        for (f in 0 until n) {
                            var peak = 0f
                            for (cc in 0 until inCh) {
                                val s: Int = if (fb != null) (fb.get() * 32767f).coerceIn(-32768f, 32767f).toInt() else sb!!.get().toInt()
                                if (cc < outCh) {
                                    buf[w++] = (s and 0xFF).toByte(); buf[w++] = ((s shr 8) and 0xFF).toByte()
                                    val a = abs(s) / 32768f
                                    if (a > peak) peak = a
                                }
                            }
                            if (peak > blockMax) blockMax = peak
                            if (++blockFill >= blockFrames) { blocks.add(blockMax); blockMax = 0f; blockFill = 0 }
                        }
                        out.write(buf, 0, w)
                        frames += n
                        codec.releaseOutputBuffer(oi, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outEos = true
                        if (durUs > 0) onProgress((info.presentationTimeUs.toFloat() / durUs).coerceIn(0f, 1f))
                    }
                }
                if (blockFill > 0) blocks.add(blockMax)
            }
            runCatching { codec.stop() }; runCatching { codec.release() }
            if (frames == 0L) throw Unsupported("Не получилось прочитать звук")
            PcmCache(outFile, rate, outCh, frames, blocks.toArray())
        } finally {
            ex.release()
        }
    }

    /** Пик результата (для нормализации), 0..1. */
    fun peakOf(c: PcmCache, st: EditState): Float {
        val r = EditRenderer(c, st.copy(gainDb = 0f, normalize = false, fadeInMs = 0, fadeOutMs = 0), 1f)
        val buf = ShortArray(8192 * c.channels)
        var pos = 0L
        var peak = 0
        RandomAccessFile(c.file, "r").use { raf ->
            while (pos < r.total) {
                val n = r.read(pos, buf, min(8192L, r.total - pos).toInt(), raf)
                if (n <= 0) break
                for (i in 0 until n * c.channels) { val a = abs(buf[i].toInt()); if (a > peak) peak = a }
                pos += n
            }
        }
        return peak / 32768f
    }

    /**
     * Сохранить копию. Возвращает путь для показа («Music/Glow/Правки/…»).
     * MP3_COPY — только вырезы, кадры MP3 копируются как есть, без перекодирования.
     */
    suspend fun export(
        context: Context, track: Track, c: PcmCache, st: EditState, format: EditFormat, name: String, onProgress: (Float) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val d = dir(context)
        val out = File(d, "out.${format.ext}").apply { delete() }
        val srcExt = track.fileName.substringAfterLast('.', "mp3").lowercase().ifBlank { "mp3" }
        val src = File(d, "src.$srcExt")
        // Копия исходника нужна для MP3 без перекодирования и для переноса тегов.
        if (!src.exists()) context.contentResolver.openInputStream(track.uri)?.use { i -> src.outputStream().use { i.copyTo(it) } }
        if (format == EditFormat.MP3_COPY) {
            if (!Mp3Cut.cut(src, out, st.segments)) throw IOException("Не нашлось кадров MP3")
            onProgress(1f)
        } else {
            val peak = if (st.normalize) peakOf(c, st) else 1f
            val r = EditRenderer(c, st, peak)
            RandomAccessFile(c.file, "r").use { raf ->
                when (format) {
                    EditFormat.WAV -> writeWav(c, r, raf, out, onProgress)
                    EditFormat.AAC -> encodeAac(c, r, raf, out, onProgress)
                    EditFormat.FLAC -> encodeFlac(c, r, raf, out, onProgress)
                    EditFormat.MP3_COPY -> Unit
                }
            }
        }
        retag(src, out, track)
        val path = saveToMusic(context, out, safeName(name) + "." + format.ext, format.mime)
        out.delete()
        path
    }

    // ------------------------------------------------------------------ кодировщики

    private fun writeWav(c: PcmCache, r: EditRenderer, raf: RandomAccessFile, out: File, onProgress: (Float) -> Unit) {
        val buf = ShortArray(8192 * c.channels)
        val bytes = ByteArray(buf.size * 2)
        RandomAccessFile(out, "rw").use { f ->
            f.setLength(0)
            f.write(ByteArray(44))
            var pos = 0L
            var data = 0L
            while (pos < r.total) {
                val n = r.read(pos, buf, min(8192L, r.total - pos).toInt(), raf)
                if (n <= 0) break
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(buf, 0, n * c.channels)
                f.write(bytes, 0, n * c.channels * 2)
                data += n * c.channels * 2
                pos += n
                onProgress(pos.toFloat() / r.total)
            }
            val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()).putInt((36 + data).toInt()).put("WAVE".toByteArray())
            h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(c.channels.toShort()).putInt(c.sampleRate)
                .putInt(c.sampleRate * c.channels * 2).putShort((c.channels * 2).toShort()).putShort(16)
            h.put("data".toByteArray()).putInt(data.toInt())
            f.seek(0)
            f.write(h.array())
        }
    }

    private fun encodeAac(c: PcmCache, r: EditRenderer, raf: RandomAccessFile, out: File, onProgress: (Float) -> Unit) {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, c.sampleRate, c.channels).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, 256_000)
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384 * c.channels)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val mux = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        try {
            enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            encodeLoop(enc, c, r, raf, onProgress,
                onFormat = { f -> track = mux.addTrack(f); mux.start() },
                onData = { b, info -> if (track >= 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) mux.writeSampleData(track, b, info) },
            )
        } finally {
            runCatching { enc.stop() }; runCatching { enc.release() }
            runCatching { if (track >= 0) mux.stop() }; runCatching { mux.release() }
        }
    }

    /** FLAC через кодировщик Android: заголовок (fLaC + STREAMINFO) и кадры подряд. Сжатие без потерь. */
    private fun encodeFlac(c: PcmCache, r: EditRenderer, raf: RandomAccessFile, out: File, onProgress: (Float) -> Unit) {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_FLAC, c.sampleRate, c.channels).apply {
            setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384 * c.channels)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_FLAC)
        var first = true
        try {
            enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            BufferedOutputStream(FileOutputStream(out), 1 shl 16).use { o ->
                encodeLoop(enc, c, r, raf, onProgress, onFormat = {}, onData = { b, info ->
                    val bytes = ByteArray(info.size)
                    b.get(bytes)
                    // Заголовок только с STREAMINFO: помечаем блок последним, иначе плееры ищут следующий.
                    if (first && bytes.size == 42 && bytes[0] == 'f'.code.toByte() && bytes[4].toInt() and 0x80 == 0) bytes[4] = (bytes[4].toInt() or 0x80).toByte()
                    first = false
                    o.write(bytes)
                })
            }
        } finally {
            runCatching { enc.stop() }; runCatching { enc.release() }
        }
        // Проверка: файл должен открываться.
        val head = ByteArray(4)
        out.inputStream().use { it.read(head) }
        val ok = String(head) == "fLaC" && runCatching { MediaExtractor().run { setDataSource(out.path); val n = trackCount; release(); n > 0 } }.getOrDefault(false)
        if (!ok) throw IOException("FLAC на этом телефоне не получился — сохрани в WAV")
    }

    private fun encodeLoop(
        enc: MediaCodec, c: PcmCache, r: EditRenderer, raf: RandomAccessFile, onProgress: (Float) -> Unit,
        onFormat: (MediaFormat) -> Unit, onData: (ByteBuffer, MediaCodec.BufferInfo) -> Unit,
    ) {
        val info = MediaCodec.BufferInfo()
        val frameBytes = c.channels * 2
        val tmp = ShortArray(4096 * c.channels)
        var pos = 0L
        var inEos = false
        var outEos = false
        while (!outEos) {
            if (!inEos) {
                val ii = enc.dequeueInputBuffer(10_000)
                if (ii >= 0) {
                    val ib = enc.getInputBuffer(ii)!!
                    ib.clear()
                    val maxFrames = min(ib.capacity() / frameBytes, 4096)
                    val n = if (pos < r.total) r.read(pos, tmp, min(maxFrames.toLong(), r.total - pos).toInt(), raf) else 0
                    val pts = pos * 1_000_000L / c.sampleRate
                    if (n <= 0) {
                        enc.queueInputBuffer(ii, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inEos = true
                    } else {
                        ib.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(tmp, 0, n * c.channels)
                        enc.queueInputBuffer(ii, 0, n * frameBytes, pts, 0)
                        pos += n
                        onProgress(pos.toFloat() / r.total.coerceAtLeast(1))
                    }
                }
            }
            val oi = enc.dequeueOutputBuffer(info, 10_000)
            if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) onFormat(enc.outputFormat)
            else if (oi >= 0) {
                val ob = enc.getOutputBuffer(oi)!!
                ob.position(info.offset); ob.limit(info.offset + info.size)
                if (info.size > 0) onData(ob, info)
                enc.releaseOutputBuffer(oi, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outEos = true
            }
        }
    }

    // ------------------------------------------------------------------ теги и сохранение

    /** Теги и обложка исходника → копия. Название с пометкой «(правка)». */
    private fun retag(src: File, out: File, track: Track) {
        runCatching {
            val from = runCatching { AudioFileIO.read(src).tag }.getOrNull()
            val audio = AudioFileIO.read(out)
            val tag = audio.tagOrCreateAndSetDefault
            fun copy(k: FieldKey, fallback: String = "") {
                val v = from?.getFirst(k).orEmpty().ifBlank { fallback }
                if (v.isNotBlank()) runCatching { tag.setField(k, v) }
            }
            runCatching { tag.setField(FieldKey.TITLE, (from?.getFirst(FieldKey.TITLE).orEmpty().ifBlank { track.title }) + " (правка)") }
            copy(FieldKey.ARTIST, track.artist)
            copy(FieldKey.ALBUM, track.album)
            copy(FieldKey.ALBUM_ARTIST)
            copy(FieldKey.YEAR)
            copy(FieldKey.GENRE)
            copy(FieldKey.TRACK)
            from?.firstArtwork?.let { art -> runCatching { tag.deleteArtworkField(); tag.setField(art) } }
            audio.commit()
        }
    }

    private fun safeName(s: String): String =
        s.map { if (it.isISOControl() || it in "<>:\"/\\|?*") '_' else it }.joinToString("").trim().trim('.').take(100).ifBlank { "Правка" }

    private fun saveToMusic(context: Context, file: File, name: String, mime: String): String {
        val rel = "Music/Glow/Правки"
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "$rel/")
                put(MediaStore.Audio.Media.MIME_TYPE, mime)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: throw IOException("Android не дал создать файл")
            try {
                (resolver.openOutputStream(uri, "w") ?: throw IOException("Android не дал создать файл")).use { o -> file.inputStream().use { it.copyTo(o) } }
                resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Glow/Правки").apply { mkdirs() }
            var f = File(folder, name)
            var i = 2
            while (f.exists()) { f = File(folder, name.substringBeforeLast('.') + " ($i)." + name.substringAfterLast('.')); i++ }
            file.copyTo(f)
            MediaScannerConnection.scanFile(context, arrayOf(f.path), arrayOf(mime), null)
        }
        return "$rel/$name"
    }

    fun clear(context: Context) {
        runCatching { dir(context).listFiles()?.forEach { it.delete() } }
    }
}

/** Предпросмотр результата через AudioTrack — ровно то, что будет в файле. */
class EditPreview(private val scope: CoroutineScope) {
    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing
    private val _position = MutableStateFlow(0L)
    /** Позиция на шкале результата, мс. */
    val position: StateFlow<Long> = _position
    private var job: Job? = null

    fun seek(ms: Long) { _position.value = ms.coerceAtLeast(0) }

    fun play(c: PcmCache, st: EditState, fromMs: Long, toMs: Long = Long.MAX_VALUE) {
        stop()
        job = scope.launch(Dispatchers.IO) {
            val peak = if (st.normalize) AudioEditor.peakOf(c, st) else 1f
            val r = EditRenderer(c, st, peak)
            val mask = if (c.channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
            val min = AudioTrack.getMinBufferSize(c.sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT)
            val at = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(c.sampleRate).setChannelMask(mask).build())
                .setBufferSizeInBytes(max(min, c.sampleRate * c.channels * 2 / 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            val start = r.msToFrame(fromMs).coerceIn(0, r.total)
            val end = if (toMs == Long.MAX_VALUE) r.total else r.msToFrame(toMs).coerceIn(start, r.total)
            var pos = start
            val buf = ShortArray(2048 * c.channels)
            _playing.value = true
            try {
                RandomAccessFile(c.file, "r").use { raf ->
                    at.play()
                    while (isActive && pos < end) {
                        val n = r.read(pos, buf, min(2048L, end - pos).toInt(), raf)
                        if (n <= 0) break
                        at.write(buf, 0, n * c.channels)
                        pos += n
                        _position.value = r.frameToMs(start + at.playbackHeadPosition.toLong())
                    }
                    // Доиграть буфер.
                    while (isActive && at.playbackHeadPosition < pos - start) {
                        _position.value = r.frameToMs(start + at.playbackHeadPosition.toLong())
                        delay(30)
                    }
                    if (isActive) _position.value = r.frameToMs(end)
                }
            } finally {
                runCatching { at.pause(); at.flush(); at.release() }
                _playing.value = false
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        _playing.value = false
    }
}

/** Вырезка MP3 по кадрам, без перекодирования. Теги ID3 переносятся как есть. */
object Mp3Cut {
    private val BR1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
    private val BR2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)
    private val SR = arrayOf(intArrayOf(44100, 48000, 32000), intArrayOf(22050, 24000, 16000), intArrayOf(11025, 12000, 8000))

    private class Frame(val len: Int, val samples: Int, val rate: Int, val mpeg1: Boolean, val mono: Boolean)

    private fun frame(d: ByteArray, p: Int): Frame? {
        if (p + 4 > d.size) return null
        val b0 = d[p].toInt() and 0xFF; val b1 = d[p + 1].toInt() and 0xFF; val b2 = d[p + 2].toInt() and 0xFF; val b3 = d[p + 3].toInt() and 0xFF
        if (b0 != 0xFF || b1 and 0xE0 != 0xE0) return null
        val ver = (b1 shr 3) and 3
        val layer = (b1 shr 1) and 3
        if (ver == 1 || layer != 1) return null
        val bri = (b2 shr 4) and 15
        val sri = (b2 shr 2) and 3
        if (bri == 0 || bri == 15 || sri == 3) return null
        val mpeg1 = ver == 3
        val rate = SR[when (ver) { 3 -> 0; 2 -> 1; else -> 2 }][sri]
        val br = (if (mpeg1) BR1 else BR2)[bri] * 1000
        val pad = (b2 shr 1) and 1
        val len = (if (mpeg1) 144 * br / rate else 72 * br / rate) + pad
        if (len < 24) return null
        return Frame(len, if (mpeg1) 1152 else 576, rate, mpeg1, (b3 shr 6) and 3 == 3)
    }

    private fun isInfo(d: ByteArray, p: Int, f: Frame): Boolean {
        val side = if (f.mpeg1) (if (f.mono) 17 else 32) else (if (f.mono) 9 else 17)
        fun at(o: Int, s: String) = o + 4 <= d.size && String(d, o, 4, Charsets.ISO_8859_1) == s
        val o = p + 4 + side
        return at(o, "Xing") || at(o, "Info") || at(p + 36, "VBRI")
    }

    fun cut(src: File, dst: File, segs: List<Seg>): Boolean {
        if (src.length() > 400L * 1024 * 1024) throw IOException("Файл слишком большой для MP3 без перекодирования")
        val d = src.readBytes()
        var p = 0
        var end = d.size
        var kept = 0
        BufferedOutputStream(FileOutputStream(dst), 1 shl 16).use { out ->
            if (d.size > 10 && d[0] == 'I'.code.toByte() && d[1] == 'D'.code.toByte() && d[2] == '3'.code.toByte()) {
                val size = ((d[6].toInt() and 0x7F) shl 21) or ((d[7].toInt() and 0x7F) shl 14) or ((d[8].toInt() and 0x7F) shl 7) or (d[9].toInt() and 0x7F)
                val tag = (10 + size + if (d[5].toInt() and 0x10 != 0) 10 else 0).coerceAtMost(d.size)
                out.write(d, 0, tag)
                p = tag
            }
            val v1 = d.size >= 128 && String(d, d.size - 128, 3, Charsets.ISO_8859_1) == "TAG"
            if (v1) end -= 128
            var ms = 0.0
            var first = true
            while (p + 4 <= end) {
                val f = frame(d, p)
                if (f == null || p + f.len > end) { p++; continue }
                // Защита от ложной синхронизации: за кадром должен идти следующий кадр (или конец).
                val next = p + f.len
                if (next + 2 <= end && !(d[next].toInt() and 0xFF == 0xFF && d[next + 1].toInt() and 0xE0 == 0xE0) && next < end - 128) { p++; continue }
                if (first) {
                    first = false
                    // Кадр Xing/Info описывает весь файл — после вырезов он врал бы о длине.
                    if (isInfo(d, p, f)) { p = next; continue }
                }
                if (segs.any { ms >= it.start && ms < it.end }) { out.write(d, p, f.len); kept++ }
                ms += f.samples * 1000.0 / f.rate
                p = next
            }
            if (v1) out.write(d, d.size - 128, 128)
        }
        return kept > 0
    }
}

/** Растущий массив float без упаковки. */
private class FloatList {
    private var a = FloatArray(4096)
    private var n = 0
    fun add(v: Float) { if (n == a.size) a = a.copyOf(n * 2); a[n++] = v }
    fun toArray(): FloatArray = a.copyOf(n)
}
