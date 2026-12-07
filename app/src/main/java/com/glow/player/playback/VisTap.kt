package com.glow.player.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/*
 * Glow 1.11 — отвод звука для визуализатора.
 *
 * PcmTapProcessor стоит первым в цепочке, сразу после декодера (до эквалайзера и вывода).
 * Звук проходит через него байт в байт; он только копирует сэмплы в кольцевой буфер VisTap.
 * Никакой обработки в аудиопотоке: БПФ считает VisAnalyzer в фоновом потоке и только пока визуализатор на экране.
 */

/** Кольцевой буфер последних сэмплов (левый и правый канал) со «временем звучания» каждого кадра. */
object VisTap {
    const val SIZE = 1 shl 15 // ≈0.7 с при 44.1 кГц
    private const val MASK = SIZE - 1
    private val left = FloatArray(SIZE)
    private val right = FloatArray(SIZE)

    /** Сколько кадров записано всего. */
    @Volatile var written = 0L
        private set
    @Volatile var sampleRate = 44100
        private set
    @Volatile private var anchorNanos = 0L
    @Volatile private var anchorFrame = 0L
    /** Когда последний раз пришли данные (для статуса «нет PCM»). */
    @Volatile var lastWriteNanos = 0L
        private set

    /** Сколько экранов сейчас смотрят визуализатор. Без них отвод ничего не копирует. */
    @Volatile var watchers = 0

    val active: Boolean get() = watchers > 0

    internal fun configure(rate: Int) {
        sampleRate = rate
        anchorNanos = 0L
    }

    internal fun flush() {
        anchorNanos = 0L
    }

    /** Время звучания кадра frame: относительно часов, к которым привязались при записи. */
    fun frameAt(nanos: Long): Long {
        val a = anchorNanos
        if (a == 0L) return written
        return anchorFrame + (nanos - a) * sampleRate / 1_000_000_000L
    }

    internal fun write16(buf: ByteBuffer, channels: Int) {
        val now = System.nanoTime()
        lastWriteNanos = now
        val frames = buf.remaining() / (2 * channels)
        val w = written
        // Обработка идёт с запасом по времени; если отстали (пауза, перемотка) — привязываемся к часам заново.
        val expected = if (anchorNanos == 0L) Long.MIN_VALUE else anchorNanos + (w - anchorFrame) * 1_000_000_000L / sampleRate
        if (expected < now - 80_000_000L) { anchorNanos = now; anchorFrame = w }
        var p = buf.position()
        for (f in 0 until frames) {
            val i = ((w + f) and MASK.toLong()).toInt()
            val l = buf.getShort(p) / 32768f
            val r = if (channels > 1) buf.getShort(p + 2) / 32768f else l
            left[i] = l; right[i] = r
            p += 2 * channels
        }
        written = w + frames
    }

    internal fun writeFloat(buf: ByteBuffer, channels: Int) {
        val now = System.nanoTime()
        lastWriteNanos = now
        val frames = buf.remaining() / (4 * channels)
        val w = written
        val expected = if (anchorNanos == 0L) Long.MIN_VALUE else anchorNanos + (w - anchorFrame) * 1_000_000_000L / sampleRate
        if (expected < now - 80_000_000L) { anchorNanos = now; anchorFrame = w }
        var p = buf.position()
        for (f in 0 until frames) {
            val i = ((w + f) and MASK.toLong()).toInt()
            val l = buf.getFloat(p)
            val r = if (channels > 1) buf.getFloat(p + 4) else l
            left[i] = l; right[i] = r
            p += 4 * channels
        }
        written = w + frames
    }

    /** Скопировать n кадров, заканчивающихся на end (не включая). false — данных ещё нет. */
    fun read(end: Long, n: Int, outL: FloatArray, outR: FloatArray): Boolean {
        val w = written
        val e = end.coerceAtMost(w)
        val s = e - n
        if (s < 0 || s < w - SIZE + 2048) return false
        for (k in 0 until n) {
            val i = ((s + k) and MASK.toLong()).toInt()
            outL[k] = left[i]; outR[k] = right[i]
        }
        return true
    }
}

/** Отвод PCM. Поддерживает 16-бит и float; другие форматы пропускает, не трогая (визуализатор тогда недоступен). */
@UnstableApi
class PcmTapProcessor : BaseAudioProcessor() {
    private var channels = 2
    private var encoding = C.ENCODING_PCM_16BIT

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            return AudioProcessor.AudioFormat.NOT_SET // неактивен: звук идёт мимо
        }
        channels = inputAudioFormat.channelCount
        encoding = inputAudioFormat.encoding
        VisTap.configure(inputAudioFormat.sampleRate)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        // В bit-perfect визуализатор выключен: даже не читаем звук.
        if (VisTap.active && !AudioFx.bitPerfect) {
            val view = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
            runCatching { if (encoding == C.ENCODING_PCM_FLOAT) VisTap.writeFloat(view, channels) else VisTap.write16(view, channels) }
        }
        val out = replaceOutputBuffer(size)
        out.put(inputBuffer)
        out.flip()
    }

    override fun onFlush() = VisTap.flush()
}
