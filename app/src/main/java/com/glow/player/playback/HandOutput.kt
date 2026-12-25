package com.glow.player.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.glow.player.data.Diag
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/**
 * Glow X, «Рука»: свой быстрый вывод звука. У плеера буфер на четверть секунды и больше, поэтому за пальцем он не успевает;
 * здесь — самый короткий, какой даёт телефон. Эквалайзер и громкость трека те же, что у плеера.
 */
@OptIn(UnstableApi::class)
class HandOutput(context: Context, device: AudioDeviceInfo?, private val fill: (ShortArray, Int) -> Unit) {
    private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    /** Частота самого телефона: на любой другой Android включает свой пересчёт и длинный буфер. */
    val rate: Int = AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC).takeIf { it in 8000..192_000 } ?: 48_000
    private val burst = (am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull() ?: 256).coerceIn(64, 2048)
    private val track: AudioTrack
    @Volatile private var alive = true
    @Volatile private var volume = 1f

    /** От расчёта звука до динамика, мс (−1 — телефон не сказал). */
    @Volatile var latencyMs = -1
        private set
    /** Сколько раз звук не успел. */
    @Volatile var underruns = 0
        private set
    /** Телефон дал быстрый путь. */
    val fast: Boolean

    init {
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setBufferSizeInBytes(maxOf(min, burst * 4 * 4))
            .build()
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            throw IllegalStateException("вывод звука не открылся")
        }
        device?.let { track.setPreferredDevice(it) }
        track.setBufferSizeInFrames(burst * 2)
        fast = track.performanceMode == AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
        thread(name = "glow-hand-out") { run() }
    }

    fun setVolume(v: Float) {
        if (v != volume) { volume = v; runCatching { track.setVolume(v) } }
    }

    fun close() {
        alive = false
    }

    private fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val block = burst.coerceAtMost(480)
        val pcm = ShortArray(block * 2)
        val buf = ByteBuffer.allocateDirect(block * 4).order(ByteOrder.nativeOrder())
        val fx = GlowAudioProcessor(analysis = false)
        var written = 0L
        var lost = 0
        var turns = 0
        val ts = AudioTimestamp()
        try {
            fx.configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_16BIT))
            fx.flush()
            track.setVolume(volume)
            track.play()
            while (alive) {
                fill(pcm, block)
                buf.clear()
                buf.asShortBuffer().put(pcm)
                buf.limit(block * 4)
                fx.queueInput(buf)
                val out = fx.output
                while (alive && out.hasRemaining()) {
                    val n = track.write(out, out.remaining(), AudioTrack.WRITE_BLOCKING)
                    if (n < 0) throw IllegalStateException("вывод звука закрылся ($n)")
                    written += n / 4
                }
                if (++turns % 32 == 0) {
                    // Не успеваем — буфер длиннее на один шаг, но не до бесконечности.
                    val u = track.underrunCount
                    if (u > lost) {
                        lost = u
                        underruns = u
                        if (track.bufferSizeInFrames < burst * 6) track.setBufferSizeInFrames(track.bufferSizeInFrames + burst)
                    }
                    if (track.getTimestamp(ts) && ts.nanoTime > 0) {
                        val heard = ts.framePosition + (System.nanoTime() - ts.nanoTime) * rate / 1_000_000_000L
                        latencyMs = ((written - heard) * 1000 / rate).toInt().coerceIn(0, 2000)
                    }
                }
            }
        } catch (e: Exception) {
            Diag.log("рука", "вывод: ${e.message ?: e.javaClass.simpleName}")
            failed = true
        } finally {
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.release() }
        }
    }

    /** Вывод сломался по дороге (выдернули наушники): откроем новый. */
    @Volatile var failed = false
        private set
}
