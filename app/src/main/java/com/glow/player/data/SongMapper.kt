package com.glow.player.data

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Слушает трек один раз и строит [SongMap]. Перенос `audio/structure.rs` с ПК: менять вместе, числа одинаковые.
 *
 * Спектр 1024 точки при 22 050 Гц, 86 кадров/с. Доли: огибающая атак → темп (автокорреляция) → динамическое
 * программирование (Ellis, 2007) → сглаживание по соседним долям. Части: признаки по тактам (10 полос, 12 нот) →
 * новизна «шахматным» ядром → границы. Дроп — граница, на которой сразу прибавились бас и громкость.
 */
class SongMapper(rate: Int) {
    private val down = Downsampler(rate)
    private val buf = FloatArray(N)
    private var have = 0
    private var total = 0L
    private val fft = RealFft(N)
    private val win = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / N)).toFloat() }
    private val mag = FloatArray(N / 2 + 1)
    private val prev = FloatArray(N / 2 + 1)
    private val band = IntArray(N / 2 + 1) { k ->
        val x = log2(hz(k).coerceAtLeast(1f) / 40f) / log2(10500f / 40f)
        if (x >= 0f && x < 1f) (x * NB).toInt() else -1
    }
    private val note = IntArray(N / 2 + 1) { k ->
        if (hz(k) in 300f..2600f) Math.floorMod((69.0 + 12.0 * log2(hz(k) / 440.0)).roundToInt(), 12) else -1
    }

    // Признаки по кадрам.
    private val flux = Floats()
    private val lflux = Floats()
    /** Мощность низа, середины и верха — по три подряд. */
    private val pow = Floats()
    /** Мощность на полоску спектра: 260–1000 Гц и 2,5–6 кГц. */
    private val edge = Floats()
    /** Тембр (10) и ноты (12) первых 40 минут — по 22 подряд. */
    private val tone = Floats()
    private val tb = FloatArray(NB)
    private val ch = FloatArray(12)

    private fun hz(k: Int) = k.toFloat() * SR / N

    /** Очередной кусок моно-звука с частотой, заданной при создании. */
    fun feed(x: FloatArray, count: Int) {
        for (i in 0 until count) down.push(x[i], ::sample)
    }

    private fun sample(v: Float) {
        total++
        buf[have++] = v
        if (have == N) {
            fft.magnitudes(buf, win, mag)
            frame()
            System.arraycopy(buf, HOP, buf, 0, N - HOP)
            have = N - HOP
        }
    }

    private fun frame() {
        var fl = 0f; var lf = 0f
        var p0 = 0f; var p1 = 0f; var p2 = 0f
        var e0 = 0f; var e1 = 0f
        tb.fill(1e-9f)
        ch.fill(0f)
        for (k in 1..N / 2) {
            val m = mag[k] * (2f / N)
            val l = ln(1f + 400f * m)
            val d = max(0f, l - prev[k])
            prev[k] = l
            fl += d
            if (k <= 7) lf += d
            val p = m * m
            when (k) { in 2..7 -> p0 += p; in 8..116 -> p1 += p; in 186..488 -> p2 += p }
            when (k) { in 12..46 -> e0 += p / 35f; in 116..279 -> e1 += p / 164f }
            if (band[k] >= 0) tb[band[k]] += p
            if (note[k] >= 0) ch[note[k]] += m
        }
        val first = flux.size == 0
        flux.add(if (first) 0f else fl)
        lflux.add(if (first) 0f else lf)
        pow.add(p0); pow.add(p1); pow.add(p2)
        edge.add(e0); edge.add(e1)
        if (flux.size <= LONG) { tb.forEach(tone::add); ch.forEach(tone::add) }
    }

    fun finish(): SongMap {
        val dur = total.toFloat() / SR
        var beats = FloatArray(0)
        var steady = 0f
        var bar = 0
        var parts = emptyList<SongPart>()
        var drops = emptyList<SongDrop>()
        val n = flux.size
        if (n <= LONG && dur >= 8f) {
            // Бочка узкая, тарелки широкие: без прибавки баса доли садились бы на тарелки между ударами.
            val a = max(1e-6f, mean(n) { flux[it] })
            val b = max(1e-6f, mean(n) { lflux[it] })
            val (bt, st) = track(FloatArray(n) { flux[it] / a + 1.5f * lflux[it] / b })
            val r = structure(bt, st, dur)
            parts = r.parts
            drops = r.drops
            if (bt.size >= 16) {
                beats = bt
                steady = st
                bar = r.bar
            }
        }
        return SongMap(dur, if (beats.isEmpty()) 0f else localBpm(beats), steady, beats, bar, parts, drops, energy(), harshness(), print())
    }

    // ---------------- Почерк и громкость ----------------

    private fun print(): ByteArray {
        val n = flux.size
        val out = ByteArray(PRINT * 3)
        for (b in 0..2) {
            val col = FloatArray(PRINT) { i ->
                if (n == 0) return@FloatArray 0f
                val a = min(i * n / PRINT, n - 1)
                val e = min(max((i + 1) * n / PRINT, a + 1), n)
                sqrt(mean(e - a) { pow[(a + it) * 3 + b] })
            }
            val top = max(1e-6f, pct(col, 0.97f))
            for (i in col.indices) out[b * PRINT + i] = ((col[i] / top).coerceAtMost(1f).pow(0.8f) * 255f).roundToInt().toByte()
        }
        return out
    }

    /** Громкость кадра: бас слышен тише, чем весит. */
    private fun loud(i: Int) = pow[i * 3] * 0.35f + pow[i * 3 + 1] + pow[i * 3 + 2] * 2f

    private inline fun halves(value: (Int, Int) -> Float): FloatArray {
        val n = flux.size
        val step = FPS * 0.5f
        return FloatArray(ceil(n / step).toInt()) { i -> value(min((i * step).toInt(), n), min(((i + 1) * step).toInt(), n)) }
    }

    private fun energy(): ByteArray {
        val v = halves { a, e -> db(mean(e - a) { loud(a + it) }) }
        val top = pct(v, 0.9f)
        return ByteArray(v.size) { ((1f + (v[it] - top) / 18f).coerceIn(0f, 1f) * 255f).toInt().toByte() }
    }

    /** Берём нижнюю треть кадров, поэтому короткие удары не считаются. */
    private fun harshness(): ByteArray {
        val v = halves { a, e ->
            val hi = FloatArray(e - a) { db(edge[(a + it) * 2 + 1] + 1e-10f) }
            val lo = db(mean(e - a) { edge[(a + it) * 2] } + 1e-10f)
            ((pct(hi, 0.35f) - lo + 60f) / 60f).coerceIn(0f, 1f)
        }
        return ByteArray(v.size) { (v[it] * 255f).toInt().toByte() }
    }

    // ---------------- Части и дропы ----------------

    private class Structure(val parts: List<SongPart>, val drops: List<SongDrop>, val bar: Int)

    /** Признаки отрезка [a, b): тембр и ноты; ещё громкость и бас в дБ. */
    private class Cut(val v: FloatArray, val loud: Float, val low: Float)

    private fun cut(a0: Int, b0: Int): Cut {
        val b = min(max(b0, a0 + 1), flux.size)
        val a = min(a0, b - 1)
        val v = FloatArray(NB + 12)
        for (k in 0 until NB) v[k] = db(mean(b - a) { tone[(a + it) * TONE + k] }) / 9f
        var l = 0f
        for (k in 0..11) {
            var s = 0f
            for (i in a until b) s += tone[i * TONE + NB + k]
            v[NB + k] = s
            l += s * s
        }
        l = max(1e-6f, sqrt(l))
        for (k in 0..11) v[NB + k] = v[NB + k] / l * 1.6f
        return Cut(v, db(mean(b - a) { loud(a + it) }), db(mean(b - a) { pow[(a + it) * 3] }))
    }

    /** Первая доля такта: на неё чаще приходятся бас, смена аккорда и начало частей. */
    private fun downbeat(beats: FloatArray): Int {
        val n = beats.size
        if (n < 16) return 0
        val len = flux.size
        val fr = IntArray(n) { frameOf(beats[it], len) }
        val kick = FloatArray(n) { i -> (max(0, fr[i] - 3) until min(len, fr[i] + 4)).maxOfOrNull { lflux[it] } ?: 0f }
        val seg = Array(n) { cut(fr[it], if (it + 1 < n) fr[it + 1] else len).v }
        val chord = FloatArray(n) { if (it == 0) 0f else dist(seg[it - 1], seg[it], NB) }
        val k = zscore(kick)
        val c = zscore(chord)
        val nv = zscore(novelty(seg, 16))
        return (0..3).maxBy { p ->
            var s = 0f
            var m = 0
            for (i in p until n step 4) { s += k[i] * 0.7f + c[i] + nv[i] * 1.2f; m++ }
            s / m
        }
    }

    private class Raw(val a: Int, val b: Int, val e: Float, val low: Float) { var kind = PartKind.VERSE }

    private fun structure(beats: FloatArray, steady: Float, dur: Float): Structure {
        val len = flux.size
        val down = downbeat(beats)
        // Границы тактов; без ритма — ровные куски по 2 с.
        val ts = ArrayList<Float>()
        if (steady > 0.12f && beats.size >= 32) for (i in down until beats.size step 4) ts += beats[i]
        else for (i in 0 until (dur / 2f).toInt()) ts += i * 2f
        if (ts.isEmpty() || ts[0] > 0.3f) ts.add(0, 0f)
        ts.removeAll { it >= dur - 0.4f }
        val nb = ts.size
        if (nb < 8) return Structure(emptyList(), emptyList(), down)
        val bars = Array(nb) { cut(frameOf(ts[it], len), frameOf(if (it + 1 < nb) ts[it + 1] else dur, len)) }
        val vs = Array(nb) { bars[it].v }
        val n8 = zscore(novelty(vs, 8))
        val n4 = zscore(novelty(vs, 4))
        val nov = FloatArray(nb) { n8[it] + n4[it] * 0.6f }
        val cuts = (3 until nb - 2).filter { i ->
            nov[i] > 0.7f && (max(0, i - 3) until min(nb, i + 4)).all { nov[it] < nov[i] || it == i }
        }.toMutableList()

        // Дропы: насколько после такта громче и басистее, чем до него.
        val louds = FloatArray(nb) { bars[it].loud }
        val lows = FloatArray(nb) { max(-70f, bars[it].low) }
        val top = pct(louds, 0.9f)
        val ltop = pct(lows, 0.85f)
        fun avg(v: FloatArray, a: Int, b: Int): Float { val x = min(a, v.size); val y = min(b, v.size); return mean(y - x) { v[x + it] } }
        fun power(i: Int): Float {
            if (i < 2 || i + 2 > nb || ts[i] < 7f) return 0f
            if (avg(louds, i, i + 4) < top - 4f) return 0f
            fun jump(v: FloatArray, cap: Float, w: Int) = (avg(v, i, i + 4) - avg(v, max(0, i - w), i)).coerceIn(-6f, cap)
            val long = jump(louds, 14f, 4) + jump(lows, 16f, 4) * 0.6f
            // Короткая пауза перед дропом после громкого нарастания.
            val short = jump(louds, 14f, 1) + jump(lows, 16f, 1) * 0.6f
            return ((max(long, short * 0.75f) - 3.5f) / 13f).coerceIn(0f, 1f)
        }
        val pw = FloatArray(nb, ::power)
        val found = ArrayList<Pair<Int, Float>>()
        for (i in 2 until nb - 1) {
            if (pw[i] < 0.16f || !(max(0, i - 4) until min(nb, i + 5)).all { pw[it] < pw[i] || it >= i }) continue
            // Слабые скачки считаем, только если там и так граница частей.
            if (pw[i] >= 0.4f || cuts.any { abs(it - i) <= 1 }) found += i to pw[i]
        }
        // Граница части переезжает на дроп.
        for ((i, _) in found) {
            cuts.removeAll { abs(it - i) <= 2 }
            cuts += i
        }
        val edges = listOf(0) + cuts.sorted().distinct() + nb
        val sec = edges.zipWithNext { a, b -> Raw(a, b, (1f + (avg(louds, a, b) - top) / 16f).coerceIn(0f, 1f), avg(lows, a, b) - ltop) }
        val m = sec.size
        val best = sec.maxOf { it.e }
        sec.forEachIndexed { k, s ->
            val before = if (k > 0) sec[k - 1].e else 0f
            val edgePart = m > 1 && (s.b - s.a).toFloat() / nb < 0.3f && (s.e < best - 0.08f || s.low < -6f)
            s.kind = when {
                k == 0 && edgePart -> PartKind.INTRO
                k == m - 1 && edgePart -> PartKind.OUTRO
                k > 0 && ((s.e < 0.66f && before - s.e > 0.12f) || (s.low < -9f && s.e < best - 0.05f)) -> PartKind.BREAK
                s.e >= best - 0.09f && (found.any { it.first == s.a } || s.low > -5f) -> PartKind.CHORUS
                else -> PartKind.VERSE
            }
        }
        val out = ArrayList<SongPart>()
        fun time(i: Int) = if (i >= nb) dur else ts[i]
        fun push(a: Int, b: Int, kind: PartKind) {
            if (b > a) out += SongPart(if (a == 0) 0f else time(a), time(b), kind, (1f + (avg(louds, a, b) - top) / 16f).coerceIn(0f, 1f))
        }
        sec.forEachIndexed { k, s ->
            // Последние такты перед дропом — нарастание.
            val up = k + 1 < m && found.any { it.first == s.b && it.second >= 0.3f }
            val n = min(8, s.b - s.a)
            if (up && n >= 2 && s.kind != PartKind.CHORUS && (k > 0 || s.b - n > 0)) {
                push(s.a, s.b - n, s.kind)
                push(s.b - n, s.b, PartKind.BUILD)
            } else push(s.a, s.b, s.kind)
        }
        val drops = found.map { (i, p) -> SongDrop(exact(beats, ts[i], if (i + 1 < nb) ts[i + 1] - ts[i] else 2f), p) }
        // Часть начинается ровно с дропа.
        for (d in drops) for (k in 1 until out.size) {
            if (abs(out[k].from - d.at) < 3f && d.at > out[k - 1].from && d.at < out[k].to) {
                out[k] = out[k].copy(from = d.at)
                out[k - 1] = out[k - 1].copy(to = d.at)
            }
        }
        return Structure(out, drops, down)
    }

    /** Точное время дропа: рядом с границей такта ищем самый резкий скачок громкости и баса. */
    private fun exact(beats: FloatArray, t: Float, bar: Float): Float {
        val len = flux.size
        val w = (FPS * 0.3f).toInt()
        val a = max(w, frameOf(t - bar * 1.1f, len))
        val b = min(frameOf(t + bar * 1.1f, len), len - w)
        fun side(from: Int) = db(mean(w) { loud(from + it) }) + 0.6f * max(-60f, db(mean(w) { pow[(from + it) * 3] }))
        var best = -Float.MAX_VALUE
        var at = frameOf(t, len)
        for (i in a until b) {
            // Чем дальше от границы такта, тем скачок должен быть резче.
            val v = side(i) - side(i - w) - abs((timeOf(i.toFloat()) - t) / bar) * 4f
            if (v > best) { best = v; at = i }
        }
        val x = timeOf(at.toFloat())
        return beats.filter { abs(it - x) < 0.09f }.minByOrNull { abs(it - x) } ?: x
    }

    companion object {
        const val SR = 22050
        private const val N = 1024
        private const val HOP = 256
        private const val FPS = SR.toFloat() / HOP
        /** Столбцов в почерке. */
        const val PRINT = 200
        private const val NB = 10
        private const val TONE = NB + 12
        /** Дольше 40 минут (миксы, записи концертов) — только почерк и громкость. */
        private const val LONG = (40f * 60f * FPS).toInt()

        private fun db(p: Float) = 10f * log10(max(p, 1e-10f))

        /** Середина кадра, с. */
        private fun timeOf(frame: Float) = (frame * HOP + N / 2f) / SR
        private fun frameOf(t: Float, len: Int) = ((t * SR - N / 2f) / HOP).roundToInt().coerceIn(0, max(0, len - 1))

        private inline fun mean(n: Int, v: (Int) -> Float): Float {
            if (n <= 0) return 0f
            var s = 0.0
            for (i in 0 until n) s += v(i)
            return (s / n).toFloat()
        }

        private fun pct(v: FloatArray, q: Float): Float {
            if (v.isEmpty()) return 0f
            val s = v.copyOf().also { it.sort() }
            return s[((s.size - 1) * q).toInt()]
        }

        private fun dist(a: FloatArray, b: FloatArray, from: Int = 0): Float {
            var s = 0f
            for (i in from until a.size) { val d = a[i] - b[i]; s += d * d }
            return sqrt(s)
        }

        /** Новизна: насколько `w` соседей слева похожи между собой и не похожи на соседей справа. */
        private fun novelty(v: Array<FloatArray>, wide: Int): FloatArray {
            val n = v.size
            val out = FloatArray(n)
            // Соседи пересекаются между собой: расстояния до 2w считаем один раз.
            val reach = 2 * wide
            val near = Array(n) { i -> FloatArray(min(reach, n - i)) { d -> if (d == 0) 0f else dist(v[i], v[i + d]) } }
            fun d(a: Int, b: Int) = if (a < b) near[a][b - a] else near[b][a - b]
            for (i in 2 until n - 1) {
                val w = min(wide, min(i, n - i))
                var same = 0f; var diff = 0f; var ws = 0f; var wd = 0f
                for (a in 0 until w) for (b in 0 until w) {
                    val g = exp(-((a * a + b * b).toFloat() / (w * w)) * 1.5f)
                    diff += g * d(i - 1 - a, i + b)
                    wd += g
                    if (a != b) {
                        same += g * (d(i - 1 - a, i - 1 - b) + d(i + a, i + b)) * 0.5f
                        ws += g
                    }
                }
                out[i] = max(0f, diff / wd - if (ws > 0f) same / ws else 0f)
            }
            return out
        }

        private fun zscore(v: FloatArray): FloatArray {
            val m = mean(v.size) { v[it] }
            val s = max(1e-6f, sqrt(mean(v.size) { (v[it] - m) * (v[it] - m) }))
            return FloatArray(v.size) { (v[it] - m) / s }
        }

        // ---------------- Темп и доли ----------------

        /** Темп по огибающей атак, 70…180 ударов в минуту; 0 — ритма не слышно. */
        private fun tempo(env: FloatArray): Float {
            if (env.size < (FPS * 8f).toInt()) return 0f
            val o = detrend(env)
            // Автокорреляция для периодов 50…220 BPM и вчетверо длиннее (для проверки).
            val lagMin = floor(60f * FPS / 220f).toInt()
            val lagMax = ceil(60f * FPS / 50f).toInt()
            val acs = FloatArray(4 * lagMax + 9) { l ->
                if (l >= o.size) 0f else {
                    var s = 0f
                    val n = o.size - l
                    for (i in 0 until n) s += o[i] * o[i + l]
                    s / n
                }
            }
            // Предпочтение темпов около 120 BPM (ширина — около октавы).
            fun score(l: Int): Float {
                val oct = log2(60f * FPS / l / 120f)
                return exp(-0.5f * (oct / 0.9f) * (oct / 0.9f)) * (acs[l] + 0.5f * acs[2 * l])
            }
            val best = (lagMin..lagMax).maxBy(::score)
            if (acs[best] <= 0f) return 0f
            // Уточнение: дробный период, при котором сумма автокорреляции на 1–4 периодах наибольшая.
            fun interp(l: Float): Float {
                val i = l.toInt()
                return if (i + 1 >= acs.size) 0f else acs[i] + (acs[i + 1] - acs[i]) * (l - i)
            }
            var lag = best.toFloat()
            var top = -Float.MAX_VALUE
            for (k in 0..100) {
                val l = best - 1f + k * 0.02f
                val v = interp(l) + interp(2 * l) + interp(3 * l) + interp(4 * l)
                if (v > top) { top = v; lag = l }
            }
            var bpm = 60f * FPS / lag
            while (bpm < 70f) bpm *= 2f
            while (bpm > 180f) bpm /= 2f
            return (bpm * 10f).roundToInt() / 10f
        }

        /** Огибающая без медленного уровня: минус среднее за ~0,5 с, только вверх. */
        private fun detrend(env: FloatArray): FloatArray {
            val w = (FPS * 0.25f).toInt()
            val pre = DoubleArray(env.size + 1)
            for (i in env.indices) pre[i + 1] = pre[i] + env[i]
            return FloatArray(env.size) { i ->
                val a = max(0, i - w)
                val b = min(env.size, i + w + 1)
                max(0.0, env[i] - (pre[b] - pre[a]) / (b - a)).toFloat()
            }
        }

        private val RATIOS = floatArrayOf(1f, 2f / 3f, 0.75f, 0.8f, 1.25f, 4f / 3f, 1.5f, 0.5f, 2f, 0.6f, 5f / 3f)

        /**
         * Доли в секундах и ровность ритма, 0…1. Автокорреляция часто принимает за долю 5/4 или 3/2 от неё (шестнадцатые),
         * поэтому проверяем несколько темпов и берём тот, чья сетка ложится на удары ровнее.
         */
        private fun track(flux: FloatArray): Pair<FloatArray, Float> {
            val main = tempo(flux)
            if (main <= 0f) return FloatArray(0) to 0f
            val norm = blur(level(detrend(flux)))
            val cand = ArrayList<Float>()
            for (r in RATIOS) {
                val b = main * r
                if (b in 68f..185f && cand.all { abs(it / b - 1f) > 0.03f }) cand += b
            }
            var best = -Float.MAX_VALUE
            var beats = FloatArray(0)
            var steady = 0f
            for (bpm in cand) {
                val f = follow(norm, 60f * FPS / bpm) ?: continue
                if (f.beats.size < 8) continue
                val oct = log2(bpm / 112f)
                val v = (0.25f + f.grid) * (f.hit - 0.8f).coerceIn(0.1f, 6f) * exp(-0.5f * (oct / 0.5f) * (oct / 0.5f))
                if (v > best) {
                    best = v
                    beats = f.beats
                    steady = f.grid * ((f.hit - 1.2f) / 1.6f).coerceIn(0f, 1f)
                }
            }
            return FloatArray(beats.size) { max(0f, timeOf(beats[it])) } to steady
        }

        /** Громкие места не должны перевешивать тихие: делим на средний уровень за 8 с. */
        private fun level(env: FloatArray): FloatArray {
            val n = env.size
            val w = (FPS * 4f).toInt()
            val pre = DoubleArray(n + 1)
            for (i in 0 until n) pre[i + 1] = pre[i] + env[i].toDouble() * env[i]
            val all = max(1e-6, sqrt(pre[n] / max(1, n)))
            return FloatArray(n) { i ->
                val a = max(0, i - w)
                val b = min(n, i + w)
                (env[i] / max(all * 0.1, sqrt((pre[b] - pre[a]) / max(1, b - a)))).toFloat()
            }
        }

        /** Чуть размыть: удар редко попадает ровно в кадр. */
        private fun blur(v: FloatArray): FloatArray {
            val ker = FloatArray(9) { exp(-0.5f * ((it - 4) / 1.4f).pow(2)) }
            return FloatArray(v.size) { i ->
                var s = 0f
                for (j in 0..8) { val x = i + j - 4; if (x in v.indices) s += v[x] * ker[j] }
                s
            }
        }

        /** Доли в кадрах; [grid] — насколько ровно стоят (0…1); [hit] — во сколько раз удары на сетке сильнее среднего. */
        private class Follow(val beats: FloatArray, val grid: Float, val hit: Float)

        /** Доли при заданном периоде: динамическое программирование (Ellis). */
        private fun follow(ls: FloatArray, per: Float): Follow? {
            val n = ls.size
            val lo = max(1, (per * 0.5f).toInt())
            val hi = (per * 2f).toInt()
            val cost = FloatArray(hi + 1) { d -> val l = ln(max(1, d) / per); -400f * l * l }
            val sc = FloatArray(n)
            val from = IntArray(n)
            for (i in 0 until n) {
                var best = 0f
                var at = -1
                for (d in lo..min(hi, i)) {
                    val v = sc[i - d] + cost[d]
                    if (v > best) { best = v; at = i - d }
                }
                sc[i] = ls[i] + best
                from[i] = at
            }
            var i = (max(0, n - (per * 2f).toInt()) until n).maxByOrNull { sc[it] } ?: return null
            val fr = ArrayList<Int>()
            while (i >= 0) { fr += i; i = from[i] }
            fr.reverse()
            // Вершина между кадрами: парабола по трём точкам.
            val raw = FloatArray(fr.size) { j ->
                val k = fr[j]
                if (k == 0 || k + 1 >= n) return@FloatArray k.toFloat()
                val q = ls[k - 1] - 2f * ls[k] + ls[k + 1]
                if (abs(q) < 1e-6f) k.toFloat() else k + (0.5f * (ls[k - 1] - ls[k + 1]) / q).coerceIn(-0.5f, 0.5f)
            }
            val off = FloatArray(raw.size)
            val bt = smooth(raw, off)
            val grid = 1f - min(1f, pct(off, 0.7f) / (0.05f * FPS))
            val on = mean(bt.size) { ls[bt[it].roundToInt().coerceIn(0, n - 1)] }
            return Follow(bt, grid, on / max(1e-6f, mean(n) { ls[it] }))
        }

        /**
         * Прямая по 12 соседям с каждой стороны: убирает дрожание кадра. Живой, плавающий темп не трогает.
         * В [off] — отклонения исходных долей от прямой, в кадрах.
         */
        private fun smooth(b: FloatArray, off: FloatArray): FloatArray = FloatArray(b.size) { i ->
            val a = max(0, i - 12)
            val e = min(b.size, i + 13)
            val m = e - a
            if (m < 6) return@FloatArray b[i]
            val mx = (a + e - 1) / 2f
            val my = mean(m) { b[a + it] }
            var sxy = 0f
            var sxx = 0f
            for (j in a until e) { sxy += (j - mx) * (b[j] - my); sxx += (j - mx) * (j - mx) }
            val y = my + sxy / sxx * (i - mx)
            off[i] = abs(y - b[i])
            if (off[i] < 0.03f * FPS) y else b[i]
        }

        private fun localBpm(b: FloatArray): Float {
            val d = FloatArray(b.size - 1) { b[it + 1] - b[it] }
            val m = pct(d, 0.5f)
            // Среднее по обычным промежуткам точнее середины.
            val usual = d.filter { abs(it / m - 1f) < 0.08f }
            return if (usual.isEmpty()) 0f else (6000f / usual.average().toFloat()).roundToInt() / 100f
        }
    }
}

/** Растущий список чисел без упаковки. */
private class Floats {
    private var a = FloatArray(4096)
    var size = 0
        private set

    fun add(v: Float) {
        if (size == a.size) a = a.copyOf(size * 2)
        a[size++] = v
    }

    operator fun get(i: Int) = a[i]
}

/** Моно любой частоты → 22 050 Гц: срез верха (Баттерворт 4-го порядка), затем линейная интерполяция. */
private class Downsampler(rate: Int) {
    private val step = rate.toDouble() / SongMapper.SR
    private val lp = if (rate <= SongMapper.SR) emptyArray() else arrayOf(Low(rate, 0.5412), Low(rate, 1.3066))
    private var last = 0f
    /** Сколько входных отсчётов осталось до следующего выходного. */
    private var wait = 0.0

    inline fun push(x: Float, out: (Float) -> Unit) {
        var v = x
        for (f in lp) v = f.run(v)
        while (wait < 1.0) {
            out((last + (v - last) * wait).toFloat())
            wait += step
        }
        wait -= 1.0
        last = v
    }

    class Low(rate: Int, q: Double) {
        private val k = tan(PI * 9500.0 / rate)
        private val n = 1.0 / (1.0 + k / q + k * k)
        private val b = k * k * n
        private val a1 = 2.0 * (k * k - 1.0) * n
        private val a2 = (1.0 - k / q + k * k) * n
        private var z1 = 0.0
        private var z2 = 0.0

        fun run(x: Float): Float {
            val y = b * x + z1
            z1 = 2.0 * b * x - a1 * y + z2
            z2 = b * x - a2 * y
            return y.toFloat()
        }
    }
}

/** Спектр вещественного сигнала через комплексное БПФ половинной длины: вдвое быстрее обычного. */
internal class RealFft(private val n: Int) {
    private val h = n / 2
    private val re = FloatArray(h)
    private val im = FloatArray(h)
    private val cs = FloatArray(h) { cos(2 * PI * it / n).toFloat() }
    private val sn = FloatArray(h) { -sin(2 * PI * it / n).toFloat() }
    private val rev = IntArray(h).also { r ->
        val bits = Integer.numberOfTrailingZeros(h)
        for (i in 0 until h) r[i] = Integer.reverse(i) ushr (32 - bits)
    }

    /** Модули полос 0…n/2 для [x], умноженного на окно [w]. */
    fun magnitudes(x: FloatArray, w: FloatArray, out: FloatArray) {
        for (i in 0 until h) {
            val j = rev[i]
            re[j] = x[2 * i] * w[2 * i]
            im[j] = x[2 * i + 1] * w[2 * i + 1]
        }
        var len = 2
        while (len <= h) {
            val half = len / 2
            val stride = n / len
            var i = 0
            while (i < h) {
                for (k in 0 until half) {
                    val wr = cs[k * stride]
                    val wi = sn[k * stride]
                    val a = i + k
                    val b = a + half
                    val xr = re[b] * wr - im[b] * wi
                    val xi = re[b] * wi + im[b] * wr
                    re[b] = re[a] - xr
                    im[b] = im[a] - xi
                    re[a] += xr
                    im[a] += xi
                }
                i += len
            }
            len *= 2
        }
        out[0] = abs(re[0] + im[0])
        out[h] = abs(re[0] - im[0])
        for (k in 1 until h) {
            val ar = (re[k] + re[h - k]) * 0.5f
            val ai = (im[k] - im[h - k]) * 0.5f
            val br = (im[k] + im[h - k]) * 0.5f
            val bi = (re[h - k] - re[k]) * 0.5f
            val r = ar + br * cs[k] - bi * sn[k]
            val i = ai + br * sn[k] + bi * cs[k]
            out[k] = sqrt(r * r + i * i)
        }
    }
}
