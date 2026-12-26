package com.glow.player.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * Glow X, «Рука»: считает звук под пальцем из [HandTape]. Место и скорость задаёт интерфейс, звуковой поток зовёт [render].
 * Высота звука меняется вместе со скоростью, как у пластинки.
 *
 * Время — секунды файла.
 */
class HandMixer(private val tape: HandTape, private val outRate: Int) {
    enum class Drive {
        /** Идём за пальцем. */
        FOLLOW,
        /** Играем со скоростью [speed]. */
        RUN,
    }

    // ---------- Что просит палец (пишет интерфейс) ----------

    @Volatile var drive = Drive.RUN
        private set
    @Volatile var speed = 1.0
    /** Менять только темп: голос остаётся прежним, а не едет вверх или вниз вместе со скоростью. */
    @Volatile var keepVoice = false
    @Volatile private var target = 0.0
    @Volatile private var targetSpeed = 0.0
    /** Растёт с каждым движением пальца: по нему звук понимает, что данные свежие. */
    @Volatile private var moves = 0
    @Volatile private var loop: LoopSec? = null
    @Volatile private var gain = 0f
    @Volatile private var gainStep = 1f
    @Volatile private var jump = Double.NaN

    private class LoopSec(val from: Double, val to: Double)

    @Volatile private var played = 0.0
    /** Где сейчас звук, сек. Сразу после [place] — новое место, хотя звуковой поток до него ещё не дошёл. */
    val position: Double get() = jump.let { if (it.isNaN()) played else it }
    /** Во сколько раз быстрее обычного идёт звук сейчас (назад — меньше нуля). */
    @Volatile var velocity = 1.0
        private set
    /** Сколько раз звук был нужен раньше, чем распаковался. */
    @Volatile var gaps = 0
        private set
    val silent: Boolean get() = level < 0.001f && gain == 0f

    /** Встать на место без звука. */
    fun place(sec: Double, atSpeed: Double) {
        jump = sec
        speed = atSpeed
        loop = null
        drive = Drive.RUN
    }

    /** Палец держит пластинку: [sec] — место под пальцем, [v] — как быстро оно едет. */
    fun follow(sec: Double, v: Double) {
        target = sec
        targetSpeed = v.coerceIn(-MAX_SPEED, MAX_SPEED)
        moves++
        drive = Drive.FOLLOW
    }

    fun run(atSpeed: Double) {
        speed = atSpeed.coerceIn(0.0, MAX_SPEED)
        drive = Drive.RUN
    }

    fun loop(fromSec: Double, toSec: Double) {
        loop = if (toSec - fromSec >= MIN_LOOP) LoopSec(fromSec, toSec) else null
    }

    fun unloop() {
        loop = null
    }

    /** Плавно проявить (1) или убрать (0) звук. */
    fun fade(to: Float, ms: Int) {
        gainStep = 1f / max(1f, ms * outRate / 1000f)
        gain = to
    }

    // ---------- Звуковой поток ----------

    private var pos = 0.0
    private var vel = 1.0
    private var tgt = 0.0
    private var seen = 0
    private var stale = 0
    private var level = 0f
    /** Есть ли звук под пальцем: дырка гаснет и проявляется мягко, без щелчков. */
    private var here = 0f
    private var l = 0f
    private var r = 0f
    /** Темп без высоты: откуда читаем сейчас, что доигрываем из прошлого куска и сколько осталось до нового (кадры вывода). */
    private var grain = Double.NaN
    private var tail = 0.0
    private var fadeLeft = 0
    private var grainLeft = 0
    private val overlap = max(64, outRate / 90)

    /** Заполнить [frames] кадров стерео. */
    fun render(out: ShortArray, frames: Int) {
        val dt = 1.0 / outRate
        val rate = tape.rate
        jump.let { if (!it.isNaN()) { pos = it; tgt = it; vel = speed; played = it; jump = Double.NaN; grain = Double.NaN } }
        val end = if (tape.length > 0 && rate > 0) tape.length.toDouble() / rate else Double.MAX_VALUE
        var missed = false
        for (i in 0 until frames) {
            if (drive == Drive.FOLLOW) {
                if (moves != seen) {
                    seen = moves
                    // Сообщения приходят неровно: поправляемся не рывком, а частями, иначе звук дрожит.
                    tgt += (target - tgt) * 0.4
                    stale = 0
                }
                // Экран сообщает о пальце 60–120 раз в секунду: между сообщениями ведём его сами, но недолго —
                // замерший палец молчит, и пластинка должна встать.
                val fresh = ++stale < outRate * HOLD
                val tv = if (fresh) targetSpeed else 0.0
                if (!fresh) tgt = target
                tgt += tv * dt
                vel += (STIFF * STIFF * (tgt - pos) + 2 * STIFF * (tv - vel)) * dt
                vel = vel.coerceIn(-MAX_SPEED, MAX_SPEED)
            } else {
                vel += (speed - vel) * GLIDE * dt
                // Палец возьмёт пластинку отсюда, а не с прошлого места.
                tgt = pos
            }
            pos += vel * dt
            if (pos < 0.0) { pos = 0.0; if (vel < 0) vel = 0.0 } else if (pos > end) { pos = end; if (vel > 0) vel = 0.0 }
            val lp = loop
            val voice = keepVoice && drive == Drive.RUN && lp == null
            if (!voice && !grain.isNaN()) {
                // Дальше звук снова идёт как у пластинки — с того места, которое сейчас слышно.
                pos = grain
                tgt = grain
                grain = Double.NaN
            }
            if (lp != null && pos >= lp.to) pos = lp.from + (pos - lp.from) % (lp.to - lp.from)

            level += (gain - level).coerceIn(-gainStep, gainStep)
            val ok = rate > 0 && if (voice) stretched(rate, dt) else sample(pos * rate, vel)
            if (!ok && level > 0f) missed = true
            here += ((if (ok) 1f else 0f) - here).coerceIn(-0.005f, 0.005f)
            var a = l
            var b = r
            if (ok && lp != null && lp.to - pos < SEAM) {
                // Стык петли: последние миллисекунды перетекают в то, что звучит перед её началом.
                val k = ((SEAM - (lp.to - pos)) / SEAM).toFloat()
                if (sample((pos - (lp.to - lp.from)) * rate, vel)) {
                    a = a * (1f - k) + l * k
                    b = b * (1f - k) + r * k
                }
            }
            // Стоящая пластинка молчит.
            val moving = min(1.0, abs(vel) * 12.0).toFloat()
            val g = curve(level) * here * moving
            out[i * 2] = clip(a * g)
            out[i * 2 + 1] = clip(b * g)
        }
        if (missed) gaps++
        played = if (grain.isNaN()) pos else grain
        velocity = vel
    }

    /**
     * Темп без высоты (WSOLA): песня нарезана кусками по 25–90 мс, каждый звучит с обычной скоростью, а начала кусков
     * едут быстрее или медленнее. Новый кусок сдвигаем туда, где волна совпадает с прежней, — стык не слышен.
     */
    private fun stretched(rate: Int, dt: Double): Boolean {
        if (grain.isNaN()) {
            grain = pos
            fadeLeft = 0
            grainLeft = grainFrames()
        } else {
            grain += dt
            tail += dt
            if (--grainLeft <= 0) {
                tail = grain
                grain = match(tail, pos, rate)
                fadeLeft = overlap
                grainLeft = grainFrames()
            }
        }
        val step = max(1.0, rate.toDouble() / outRate)
        if (!read(grain * rate, step)) return false
        if (fadeLeft > 0) {
            val k = 1f - fadeLeft-- / overlap.toFloat()
            val a = l
            val b = r
            if (read(tail * rate, step)) {
                l = l * (1f - k) + a * k
                r = r * (1f - k) + b * k
            } else {
                l = a
                r = b
            }
        }
        return true
    }

    /** Чем дальше скорость от обычной, тем короче куски: за один стык пропускаем или повторяем не больше [SKIP] секунд. */
    private fun grainFrames(): Int = (outRate * (SKIP / max(0.01, abs(vel - 1.0))).coerceIn(0.025, 0.09)).toInt()

    /** Место рядом с [want], где песня продолжает то, что звучит у [from]. Сначала грубо, потом точно. */
    private fun match(from: Double, want: Double, rate: Int): Double {
        // Почти обычная скорость: продолжение и есть лучшее место.
        if (abs(want - from) < 0.012 && abs(vel - 1.0) < 0.01) return from
        val base = (from * rate).toLong()
        val at = (want * rate).toLong()
        val len = (rate * 0.020).toInt()
        val reach = (rate * 0.011).toInt()
        var best = 0
        var top = -2f
        var k = -reach
        while (k <= reach) {
            val s = alike(base, at + k, len, 8)
            if (s > top) { top = s; best = k }
            k += 6
        }
        val mid = best
        for (j in mid - 5..mid + 5) {
            val s = alike(base, at + j, len, 3)
            if (s > top) { top = s; best = j }
        }
        // Доля кадра остаётся прежней, иначе на каждом стыке терялись бы верхние частоты.
        return max(0.0, (at + best + (from * rate - base)) / rate)
    }

    /** Насколько похожи два места песни, −1…1. */
    private fun alike(a: Long, b: Long, len: Int, step: Int): Float {
        var ab = 0f
        var aa = 1f
        var bb = 1f
        var i = 0
        while (i < len) {
            val x = mono(a + i)
            val y = mono(b + i)
            ab += x * y
            aa += x * x
            bb += y * y
            i += step
        }
        return ab / kotlin.math.sqrt(aa * bb)
    }

    private fun mono(f: Long): Float {
        if (f < 0) return 0f
        val size = tape.partFrames
        val d = tape.part((f / size).toInt()) ?: return 0f
        val j = (f % size).toInt() * 2
        return (d[j] + d[j + 1]) / 65536f
    }

    private fun curve(x: Float): Float = if (x <= 0f) 0f else if (x >= 1f) 1f else (0.5 - 0.5 * cos(PI * x)).toFloat()
    private fun clip(x: Float): Short = x.toInt().coerceIn(-32768, 32767).toShort()

    /** Звук в дробном кадре [f] → [l], [r]. false — кусок ещё не распакован. */
    private fun sample(f: Double, v: Double): Boolean {
        val step = abs(v) * tape.rate / outRate
        if (step <= WIDE) return read(f, max(1.0, step))
        // Диск крутят быстро: точность не слышна, важна скорость счёта.
        val n = min(12, ceil(step).toInt())
        var a = 0f
        var b = 0f
        for (k in 0 until n) {
            if (!read(f + (k - (n - 1) / 2.0) * step / n, WIDE)) return false
            a += l
            b += r
        }
        l = a / n
        r = b / n
        return true
    }

    /**
     * Точка между кадрами, посчитанная по [TAPS] соседям с каждой стороны. [step] — во сколько раз звук ужат: всё, что
     * после ужимания не помещается в частоту вывода, срезаем, иначе шипящие и голос возвращаются хрипом.
     */
    private fun read(f: Double, step: Double): Boolean {
        val i = Math.floor(f).toLong()
        val size = tape.partFrames
        val half = ceil(TAPS * step).toInt()
        val p = Math.floorDiv(i, size.toLong()).toInt()
        val mid = tape.part(max(p, 0)) ?: return false
        val at = (i - p.toLong() * size).toInt()
        val scale = FINE / step
        var a = 0f
        var b = 0f
        var sum = 0f
        val whole = p >= 0 && at - half >= 0 && at + half + 1 < size
        for (k in 1 - half..half) {
            val x = abs(k - (f - i)) * scale
            val j = x.toInt()
            if (j >= TABLE.size - 1) continue
            val w = TABLE[j] + (TABLE[j + 1] - TABLE[j]) * (x - j).toFloat()
            sum += w
            if (whole) {
                val q = (at + k) * 2
                a += mid[q] * w
                b += mid[q + 1] * w
            } else {
                val g = i + k
                if (g < 0) continue
                val d = tape.part((g / size).toInt()) ?: continue
                val q = (g % size).toInt() * 2
                a += d[q] * w
                b += d[q + 1] * w
            }
        }
        if (sum == 0f) return false
        l = a / sum
        r = b / sum
        return true
    }

    companion object {
        const val MAX_SPEED = 12.0
        /** Насколько туго звук держится за палец, 1/с. */
        private const val STIFF = 70.0
        /** Как быстро скорость приходит к новой, 1/с. */
        private const val GLIDE = 14.0
        /** Сколько секунд ведём палец без новых сообщений. */
        private const val HOLD = 0.03
        private const val SEAM = 0.006
        private const val SKIP = 0.018
        /** Соседей с каждой стороны при обычной скорости. */
        private const val TAPS = 12
        /** До этого ужимания считаем точно. */
        private const val WIDE = 2.0
        private const val FINE = 256
        /** Половина окна sin(x)/x с плавными краями. */
        private val TABLE = FloatArray(TAPS * FINE + 2) { i ->
            val x = i / FINE.toDouble()
            val s = if (i == 0) 1.0 else kotlin.math.sin(PI * x * CUT) / (PI * x * CUT)
            val w = if (x >= TAPS) 0.0 else 0.42 + 0.5 * cos(PI * x / TAPS) + 0.08 * cos(2 * PI * x / TAPS)
            (s * w).toFloat()
        }
        /** Чуть ниже края, чтобы срез успел закончиться. */
        private const val CUT = 0.92
        const val MIN_LOOP = 0.05
    }
}
