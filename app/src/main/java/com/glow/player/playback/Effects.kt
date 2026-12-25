package com.glow.player.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/**
 * 2.1: эффекты в аудиопотоке — те же алгоритмы, что в Rust-ядре Glow на ПК (dsp.rs).
 */

/**
 * Кроссфид для наушников по схеме Бауэра (как bs2b): в каждое ухо подмешивается
 * задержанный и приглушённый низ другого канала — звук перестаёт «сидеть в голове».
 */
internal class Crossfeed {
    var on = false
        private set
    private var level = 0
    private var rate = 0
    private var a0Lo = 0.0
    private var b1Lo = 0.0
    private var a0Hi = 0.0
    private var a1Hi = 0.0
    private var b1Hi = 0.0
    private var gain = 1.0
    private val lo = DoubleArray(2)
    private val hi = DoubleArray(2)
    private val asis = DoubleArray(2)

    /** 0 — выключен, 1 — мягкий, 2 — средний, 3 — сильный. */
    fun set(newLevel: Int, sampleRate: Int) {
        if (newLevel == level && sampleRate == rate) return
        level = newLevel
        rate = sampleRate
        val (fcut, feed) = when (newLevel) {
            1 -> 700.0 to 4.5
            2 -> 700.0 to 6.0
            3 -> 650.0 to 9.5
            else -> {
                on = false
                return
            }
        }
        val gbLo = feed * -5.0 / 6.0 - 3.0
        val gbHi = feed / 6.0 - 3.0
        val gLo = 10.0.pow(gbLo / 20.0)
        val gHi = 1.0 - 10.0.pow(gbHi / 20.0)
        val fcHi = fcut * 2.0.pow((gbLo - 20.0 * log10(gHi)) / 12.0)
        var x = exp(-2.0 * PI * fcut / sampleRate)
        b1Lo = x
        a0Lo = gLo * (1.0 - x)
        x = exp(-2.0 * PI * fcHi / sampleRate)
        b1Hi = x
        a0Hi = 1.0 - gHi * (1.0 - x)
        a1Hi = -x
        gain = 1.0 / (1.0 - gHi + gLo)
        if (!on) reset()
        on = true
    }

    fun reset() {
        lo.fill(0.0); hi.fill(0.0); asis.fill(0.0)
    }

    /** Стерео-кадр на месте: f[0] — левый, f[1] — правый. */
    fun run(f: DoubleArray) {
        for (c in 0..1) {
            val x = f[c]
            lo[c] = a0Lo * x + b1Lo * lo[c]
            hi[c] = a0Hi * x + a1Hi * asis[c] + b1Hi * hi[c]
            asis[c] = x
        }
        f[0] = (hi[0] + lo[1]) * gain
        f[1] = (hi[1] + lo[0]) * gain
    }
}

/**
 * Ночной режим: компрессор сжимает разницу между тихим и громким (порог −30 дБ, 4:1)
 * и поднимает тихое, чтобы шёпот было слышно, а громкое не будило соседей.
 */
internal class NightCompressor {
    private var env = 0f
    private var gain = 1f
    private var att = 0f
    private var rel = 0f
    private var gAtt = 0f
    private var gRel = 0f

    fun setRate(r: Int) {
        att = exp(-1.0 / (0.005 * r)).toFloat()
        rel = exp(-1.0 / (0.08 * r)).toFloat()
        gAtt = exp(-1.0 / (0.010 * r)).toFloat()
        gRel = exp(-1.0 / (0.300 * r)).toFloat()
    }

    fun reset() {
        env = 0f
        gain = 1f
    }

    /** Возвращает множитель громкости для кадра с пиком [peak]. */
    fun run(peak: Float): Float {
        val k = if (peak > env) att else rel
        env = peak + k * (env - peak)
        val db = 20f * log10(max(env, 1e-6f))
        // Совсем тихое (паузы, шум) не тянем вверх.
        val targetDb = when {
            db < -50f -> MAKEUP * ((db + 70f) / 20f).coerceIn(0f, 1f)
            db > THR -> MAKEUP - (db - THR) * (1f - 1f / RATIO)
            else -> MAKEUP
        }
        val target = 10f.pow(targetDb / 20f)
        val kg = if (target < gain) gAtt else gRel
        gain = target + kg * (gain - target)
        return gain
    }

    private companion object {
        const val THR = -30f
        const val RATIO = 4f
        const val MAKEUP = 12f
    }
}

/** Пиковый лимитер −1.5 дБFS (20:1) — нужен, когда ночной режим поднял тихое. */
internal class PeakLimiter {
    private var env = 0f
    private var att = 0f
    private var rel = 0f
    private val thr = 10f.pow(-1.5f / 20f)

    fun setRate(r: Int) {
        att = exp(-1.0 / (0.003 * r)).toFloat()
        rel = exp(-1.0 / (0.12 * r)).toFloat()
    }

    fun reset() {
        env = 0f
    }

    fun run(peak: Float): Float {
        val k = if (peak > env) att else rel
        env = peak + k * (env - peak)
        if (env <= thr) return 1f
        val over = 20f * log10(env / thr)
        return 10f.pow(-(over - over / 20f) / 20f)
    }
}

/** TPDF-дизер при переводе в 16 бит: вместо ступенек квантования — ровный неслышный шум. */
internal class Dither {
    private var seed = 0x2545F491

    private fun rnd(): Float {
        seed = seed xor (seed shl 13)
        seed = seed xor (seed ushr 17)
        seed = seed xor (seed shl 5)
        return (seed and 0xFFFF) / 65536f
    }

    fun toShort(x: Float): Short {
        val v = x * 32767f + (rnd() - rnd())
        val r = if (v >= 0f) (v + 0.5f).toInt() else (v - 0.5f).toInt()
        return r.coerceIn(-32768, 32767).toShort()
    }
}

internal fun peakOf(f: DoubleArray, n: Int): Float {
    var p = 0.0
    for (i in 0 until n) p = max(p, abs(f[i]))
    return p.toFloat()
}

/**
 * 2.4: «Чёткие диалоги» — баланс как в `to_stereo_d` на ПК. В 5.1/7.1 речь лежит в центре: он вдвое громче,
 * тылы и сабвуфер вдвое тише (в стерео сведёт сама система). В стерео вперёд выходит середина, края назад.
 * Порядок каналов Android: FL FR FC LFE BL BR SL SR.
 */
internal fun clearDialog(f: DoubleArray, channels: Int) {
    if (channels == 2) {
        val m = (f[0] + f[1]) * 0.5 * 1.15
        val d = (f[0] - f[1]) * 0.5 * 0.6
        f[0] = m + d
        f[1] = m - d
    } else if (channels >= 6) {
        f[0] *= DIALOG_NORM
        f[1] *= DIALOG_NORM
        f[2] *= 2.0 * DIALOG_NORM
        for (c in 3 until channels) f[c] *= 0.5 * DIALOG_NORM
    }
}

/** Общая громкость после сведения остаётся прежней: (1 + k + k) / (1 + 2k + k/2), k = 1/√2. */
private const val DIALOG_NORM = 0.8723
