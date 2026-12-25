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

    /** Заполнить [frames] кадров стерео. */
    fun render(out: ShortArray, frames: Int) {
        val dt = 1.0 / outRate
        val rate = tape.rate
        jump.let { if (!it.isNaN()) { pos = it; tgt = it; vel = speed; played = it; jump = Double.NaN } }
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
            if (lp != null && pos >= lp.to) pos = lp.from + (pos - lp.from) % (lp.to - lp.from)

            level += (gain - level).coerceIn(-gainStep, gainStep)
            val ok = rate > 0 && sample(pos * rate, vel)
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
        played = pos
        velocity = vel
    }

    private fun curve(x: Float): Float = if (x <= 0f) 0f else if (x >= 1f) 1f else (0.5 - 0.5 * cos(PI * x)).toFloat()
    private fun clip(x: Float): Short = x.toInt().coerceIn(-32768, 32767).toShort()

    /** Звук в дробном кадре [f] → [l], [r]. false — кусок ещё не распакован. */
    private fun sample(f: Double, v: Double): Boolean {
        val step = abs(v) * tape.rate / outRate
        if (step <= 1.6) return cubic(f)
        // Быстро: берём среднее по пути, иначе верхние частоты превратятся в свист.
        val n = min(12, ceil(step).toInt())
        var a = 0f
        var b = 0f
        for (k in 0 until n) {
            if (!cubic(f + (k - (n - 1) / 2.0) * step / n)) return false
            a += l
            b += r
        }
        l = a / n
        r = b / n
        return true
    }

    private fun cubic(f: Double): Boolean {
        val i = Math.floor(f).toLong()
        val t = (f - i).toFloat()
        val size = tape.partFrames
        val p = Math.floorDiv(i, size.toLong()).toInt()
        val at = (i - p.toLong() * size).toInt()
        if (at in 1 until size - 2) {
            // Почти всегда все четыре соседа в одном куске.
            val d = tape.part(p) ?: return false
            val j = at * 2
            l = hermite(d[j - 2].toFloat(), d[j].toFloat(), d[j + 2].toFloat(), d[j + 4].toFloat(), t)
            r = hermite(d[j - 1].toFloat(), d[j + 1].toFloat(), d[j + 3].toFloat(), d[j + 5].toFloat(), t)
            return true
        }
        val main = tape.part(max(p, 0)) ?: return false
        fun get(k: Long, c: Int): Float {
            if (k < 0) return 0f
            val q = (k / size).toInt()
            val d = if (q == p) main else tape.part(q) ?: return 0f
            return d[(k - q.toLong() * size).toInt() * 2 + c].toFloat()
        }
        l = hermite(get(i - 1, 0), get(i, 0), get(i + 1, 0), get(i + 2, 0), t)
        r = hermite(get(i - 1, 1), get(i, 1), get(i + 1, 1), get(i + 2, 1), t)
        return true
    }

    private fun hermite(a: Float, b: Float, c: Float, d: Float, t: Float): Float {
        val m = 0.5f * (c - a)
        val n = 0.5f * (d - b)
        val e = b - c
        return ((2f * e + m + n) * t - 3f * e - 2f * m - n) * t * t + m * t + b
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
        const val MIN_LOOP = 0.05
    }
}
