package com.glow.player.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Весь звук проходит через этот обработчик:
 * усиление/ReplayGain/R128 → эквалайзер (double, 2.1) → кроссфид → моно → баланс →
 * ночной режим + лимитер → мягкий лимитер → 16 бит с TPDF-дизером.
 * Заодно меряет бас и громкость и ловит удары для партиклов.
 */
@UnstableApi
class GlowAudioProcessor(
    private val analysis: Boolean = true,
    /** 2.4: звук видео — только он слушается «Чётких диалогов». */
    private val video: Boolean = false,
) : BaseAudioProcessor() {

    private var channels = 2
    private var sampleRate = 44100
    private var filters: Array<Array<Biquad>> = emptyArray()
    private var seenVersion = -1

    // ---- анализ ----
    private var lowpass = 0f
    private var lowpassAlpha = 0f
    private var bassAcc = 0.0
    private var rmsAcc = 0.0
    private var accFrames = 0
    private val chunk = 1024
    private val history = FloatArray(43) // ≈1 секунда истории энергии баса
    private var historyIndex = 0
    private var historyCount = 0
    private var lastBeatNanos = 0L
    private var anchorNanos = 0L
    private var framesSinceAnchor = 0L

    // ---- спектр ----
    private val fftRe = FloatArray(chunk)
    private val fftIm = FloatArray(chunk)
    private val window = FloatArray(chunk) { i -> (0.5 - 0.5 * cos(2.0 * PI * i / (chunk - 1))).toFloat() }
    private val bands = FloatArray(BeatBus.BANDS)
    private val bandPeak = FloatArray(BeatBus.BANDS) { 0.05f }
    private var bandEdges = IntArray(BeatBus.BANDS + 1)

    // ---- 2.1: эффекты ----
    private var frame = DoubleArray(2)
    private val crossfeed = Crossfeed()
    private val nightComp = NightCompressor()
    private val limiter = PeakLimiter()
    private val dither = Dither()
    private var nightWas = false
    /** Усиление меняется плавно (≈0,15 с) — без щелчков, когда R128 посчитался посреди трека. */
    private var curGain = 1f
    private var gainStep = 0.001f
    private var gainPrimed = false

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        channels = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        lowpassAlpha = (1.0 - exp(-2.0 * PI * 150.0 / sampleRate)).toFloat()
        seenVersion = -1
        frame = DoubleArray(maxOf(2, channels))
        nightComp.setRate(sampleRate)
        limiter.setRate(sampleRate)
        gainStep = (1.0 - exp(-1.0 / (0.15 * sampleRate))).toFloat()
        gainPrimed = false
        // Границы полос в бинах FFT: логарифмически от 40 Гц до 16 кГц.
        val binHz = sampleRate.toDouble() / chunk
        bandEdges = IntArray(BeatBus.BANDS + 1) { b ->
            val f = 40.0 * (16000.0 / 40.0).pow(b.toDouble() / BeatBus.BANDS)
            (f / binHz).toInt().coerceIn(1, chunk / 2 - 1)
        }
        for (b in 1..BeatBus.BANDS) if (bandEdges[b] <= bandEdges[b - 1]) bandEdges[b] = (bandEdges[b - 1] + 1).coerceAtMost(chunk / 2)
        return inputAudioFormat
    }

    private fun rebuildFilters() {
        val gains = AudioFx.bands
        val peq = AudioFx.peq.filter { it.on }
        filters = if (AudioFx.parametric) {
            // Параметрический режим: произвольные пики и полки (например, профиль AutoEQ).
            Array(channels) {
                Array(peq.size) { i ->
                    val f = peq[i]
                    Biquad().apply {
                        when (f.type) {
                            1 -> setShelf(true, f.freq, f.gain, f.q, sampleRate)
                            2 -> setShelf(false, f.freq, f.gain, f.q, sampleRate)
                            else -> setPeaking(f.freq, f.gain, f.q.coerceAtLeast(0.1f), sampleRate)
                        }
                    }
                }
            }
        } else {
            Array(channels) {
                Array(AudioFx.FREQUENCIES.size) { b ->
                    Biquad().apply { setPeaking(AudioFx.FREQUENCIES[b], gains.getOrElse(b) { 0f }, 1.1f, sampleRate) }
                }
            }
        }
        seenVersion = AudioFx.version
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val dialog = video && AudioFx.videoDialog
        if (AudioFx.bitPerfect && !dialog) {
            // Bit-perfect: отдаём звук как есть, байт в байт.
            val pass = replaceOutputBuffer(size)
            pass.put(inputBuffer)
            pass.flip()
            return
        }
        inputBuffer.order(ByteOrder.nativeOrder())
        val out = replaceOutputBuffer(size)

        if (seenVersion != AudioFx.version || filters.size != channels) rebuildFilters()
        val eqOn = AudioFx.eqEnabled
        val gainDb = AudioFx.preampDb + (if (AudioFx.replayGainEnabled) AudioFx.replayGainDb else 0f) + AudioFx.autoGainDb
        val target = 10f.pow(gainDb / 20f)
        if (!gainPrimed) {
            curGain = target
            gainPrimed = true
        }
        val bal = AudioFx.balance
        val gainL = min(1f, 1f - bal)
        val gainR = min(1f, 1f + bal)
        val stereo = channels == 2
        val monoOn = AudioFx.mono && channels >= 2
        crossfeed.set(if (stereo && !monoOn) AudioFx.crossfeed else 0, sampleRate)
        val night = AudioFx.night || dialog
        if (night && !nightWas) {
            nightComp.reset()
            limiter.reset()
        }
        nightWas = night
        // Звук не трогали — дизер не нужен, отдаём те же сэмплы.
        val touched = eqOn || monoOn || crossfeed.on || night || (stereo && bal != 0f) ||
            abs(target - 1f) > 1e-4f || abs(curGain - 1f) > 1e-4f
        val analyze = analysis && AudioFx.analysisEnabled
        val frames = size / (2 * channels)

        if (analyze && (anchorNanos == 0L || isBehind())) {
            anchorNanos = System.nanoTime()
            framesSinceAnchor = 0
        }

        val fr = frame
        for (f in 0 until frames) {
            curGain += (target - curGain) * gainStep
            val g = curGain.toDouble()
            for (ch in 0 until channels) {
                var x = inputBuffer.getShort() / 32768.0 * g
                if (eqOn) {
                    val bank = filters[ch]
                    for (b in bank.indices) x = bank[b].process(x)
                }
                fr[ch] = x
            }
            if (dialog) clearDialog(fr, channels)
            if (crossfeed.on) crossfeed.run(fr)
            if (monoOn) {
                var m = 0.0
                for (ch in 0 until channels) m += fr[ch]
                m /= channels
                for (ch in 0 until channels) fr[ch] = m
            }
            if (stereo && bal != 0f) {
                fr[0] *= gainL.toDouble()
                fr[1] *= gainR.toDouble()
            }
            if (night) {
                val ng = nightComp.run(peakOf(fr, channels)).toDouble()
                for (ch in 0 until channels) fr[ch] *= ng
                val lg = limiter.run(peakOf(fr, channels)).toDouble()
                if (lg < 1.0) for (ch in 0 until channels) fr[ch] *= lg
            }
            var mono = 0f
            for (ch in 0 until channels) {
                val y = softClip(fr[ch].toFloat())
                out.putShort(if (touched) dither.toShort(y) else (y * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                mono += y
            }
            if (analyze) {
                mono /= channels
                lowpass += lowpassAlpha * (mono - lowpass)
                bassAcc += (lowpass * lowpass).toDouble()
                rmsAcc += (mono * mono).toDouble()
                if (accFrames < chunk) fftRe[accFrames] = mono
                accFrames++
                framesSinceAnchor++
                if (accFrames >= chunk) analyzeChunk()
            }
        }
        // Остаток байт (неполный кадр) просто переносим.
        while (inputBuffer.hasRemaining()) out.put(inputBuffer.get())
        out.flip()
    }

    /** Обработка отстала от реального времени (пауза, перемотка) — заново привязываемся к часам. */
    private fun isBehind(): Boolean {
        val expected = anchorNanos + framesSinceAnchor * 1_000_000_000L / sampleRate
        return expected < System.nanoTime() - 80_000_000L
    }

    private fun analyzeChunk() {
        val bass = sqrt(bassAcc / accFrames).toFloat()
        val rms = sqrt(rmsAcc / accFrames).toFloat()
        bassAcc = 0.0
        rmsAcc = 0.0
        accFrames = 0

        var avg = 0f
        for (i in 0 until historyCount) avg += history[i]
        avg = if (historyCount > 0) avg / historyCount else bass

        // Момент, когда этот кусок реально прозвучит без учёта задержки устройства.
        val time = anchorNanos + framesSinceAnchor * 1_000_000_000L / sampleRate
        var beatStrength = 0f
        if (historyCount > 8 && bass > 0.015f && bass > avg * 1.35f && time - lastBeatNanos > 180_000_000L) {
            beatStrength = ((bass / (avg + 1e-4f)) - 1f).coerceIn(0f, 1.5f) / 1.5f
            beatStrength = 0.35f + 0.65f * beatStrength
            lastBeatNanos = time
        }
        history[historyIndex] = bass
        historyIndex = (historyIndex + 1) % history.size
        if (historyCount < history.size) historyCount++

        computeSpectrum()
        BeatBus.push(time, (rms * 3.2f).coerceIn(0f, 1f), (bass * 5f).coerceIn(0f, 1f), beatStrength, bands)
    }

    /** FFT 1024 точек → 32 полосы 0…1 с плавающей нормализацией по пику каждой полосы. */
    private fun computeSpectrum() {
        for (i in 0 until chunk) {
            fftRe[i] *= window[i]
            fftIm[i] = 0f
        }
        fft(fftRe, fftIm)
        for (b in 0 until BeatBus.BANDS) {
            var sum = 0f
            val from = bandEdges[b]
            val to = maxOf(bandEdges[b + 1], from + 1)
            for (k in from until to) {
                val re = fftRe[k]
                val im = fftIm[k]
                sum += sqrt(re * re + im * im)
            }
            val mag = sum / (to - from)
            bandPeak[b] = maxOf(mag, bandPeak[b] * 0.997f, 0.02f)
            bands[b] = (mag / bandPeak[b]).coerceIn(0f, 1f)
        }
        java.util.Arrays.fill(fftRe, 0f)
    }

    /** Классическое итеративное БПФ (Кули — Тьюки), на месте. */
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

    private fun softClip(x: Float): Float {
        val a = abs(x)
        if (a <= 0.9f) return x
        val y = 0.9f + 0.1f * tanh((a - 0.9f) / 0.1f)
        return if (x < 0) -y else y
    }

    override fun onFlush() {
        filters.forEach { bank -> bank.forEach { it.reset() } }
        crossfeed.reset()
        nightComp.reset()
        limiter.reset()
        gainPrimed = false
        lowpass = 0f
        anchorNanos = 0L
    }

    override fun onReset() {
        filters = emptyArray()
        seenVersion = -1
        historyCount = 0
        anchorNanos = 0L
    }

    /** Пиковый фильтр по формулам RBJ Audio EQ Cookbook. 2.1: считается в double — точнее на низах и высокой частоте. */
    private class Biquad {
        private var b0 = 1.0
        private var b1 = 0.0
        private var b2 = 0.0
        private var a1 = 0.0
        private var a2 = 0.0
        private var x1 = 0.0
        private var x2 = 0.0
        private var y1 = 0.0
        private var y2 = 0.0
        private var bypass = true

        fun setPeaking(freq: Float, gainDb: Float, q: Float, rate: Int) {
            if (abs(gainDb) < 0.05f || freq >= rate * 0.45f) {
                bypass = true
                return
            }
            bypass = false
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freq / rate
            val alpha = sin(w0) / (2.0 * q)
            val cw = cos(w0)
            val a0 = 1.0 + alpha / a
            b0 = (1.0 + alpha * a) / a0
            b1 = (-2.0 * cw) / a0
            b2 = (1.0 - alpha * a) / a0
            a1 = (-2.0 * cw) / a0
            a2 = (1.0 - alpha / a) / a0
        }

        /** Полка (low/high shelf) по RBJ Audio EQ Cookbook. */
        fun setShelf(low: Boolean, freq: Float, gainDb: Float, q: Float, rate: Int) {
            if (abs(gainDb) < 0.05f || freq >= rate * 0.45f) {
                bypass = true
                return
            }
            bypass = false
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freq / rate
            val cw = cos(w0)
            val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.1f))
            val sq = 2.0 * sqrt(a) * alpha
            val a0: Double
            if (low) {
                a0 = (a + 1) + (a - 1) * cw + sq
                b0 = a * ((a + 1) - (a - 1) * cw + sq) / a0
                b1 = 2 * a * ((a - 1) - (a + 1) * cw) / a0
                b2 = a * ((a + 1) - (a - 1) * cw - sq) / a0
                a1 = -2 * ((a - 1) + (a + 1) * cw) / a0
                a2 = ((a + 1) + (a - 1) * cw - sq) / a0
            } else {
                a0 = (a + 1) - (a - 1) * cw + sq
                b0 = a * ((a + 1) + (a - 1) * cw + sq) / a0
                b1 = -2 * a * ((a - 1) + (a + 1) * cw) / a0
                b2 = a * ((a + 1) + (a - 1) * cw - sq) / a0
                a1 = 2 * ((a - 1) - (a + 1) * cw) / a0
                a2 = ((a + 1) - (a - 1) * cw - sq) / a0
            }
        }

        fun process(x: Double): Double {
            if (bypass) return x
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = x
            y2 = y1
            y1 = y
            return y
        }

        fun reset() {
            x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0
        }
    }
}
