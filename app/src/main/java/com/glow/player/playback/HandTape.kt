package com.glow.player.playback

import com.glow.player.data.Diag
import com.glow.player.data.PcmSource
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Glow X, «Рука»: кусок песни вокруг пальца, распакованный в память. Лежит долями по полсекунды; отдельный поток
 * сначала готовит место касания, потом расширяется назад и вперёд и убирает далёкое. Не больше ≈12 МБ.
 *
 * Все места — в кадрах от начала файла.
 */
class HandTape(private val open: () -> PcmSource) {
    /** 0, пока файл не открыт. */
    @Volatile var rate = 0
        private set
    /** Длина файла в кадрах (0 — неизвестна). */
    @Volatile var length = 0L
        private set
    /** Файл не открылся или не распаковывается: «Рука» с ним не работает. */
    @Volatile var broken = false
        private set
    @Volatile private var head = 0.0
    @Volatile private var armed = true
    @Volatile private var closed = false
    @Volatile private var parts: AtomicReferenceArray<ShortArray?>? = null
    private var size = 0

    private val lock = Object()
    private val loader = thread(name = "glow-hand-tape", priority = Thread.MAX_PRIORITY) { run() }

    /** Где палец, в секундах файла: вокруг этого места держим звук. */
    fun aim(sec: Double) {
        head = sec
        armed = true
        synchronized(lock) { lock.notifyAll() }
    }

    /** Палец убран: распакованное остаётся, но дальше не работаем. */
    fun rest() {
        armed = false
    }

    fun close() {
        closed = true
        synchronized(lock) { lock.notifyAll() }
    }

    /** Есть ли звук на всём отрезке, сек. */
    fun has(from: Double, to: Double): Boolean {
        val p = parts ?: return false
        val end = if (length > 0) (length - 1).toDouble() / rate else to
        val a = (from.coerceIn(0.0, end) * rate / size).toInt()
        val b = min((min(to, end) * rate / size).toInt(), p.length() - 1)
        return a <= b && (a..b).all { p.get(it) != null }
    }

    /** Кусок с кадром [frame] или null. Для звукового потока: без блокировок. */
    fun part(index: Int): ShortArray? {
        val p = parts ?: return null
        return if (index in 0 until p.length()) p.get(index) else null
    }

    val partFrames: Int get() = size

    // ---------- Поток распаковки ----------

    /** Готовы куски [lo, hi). */
    private var lo = 0
    private var hi = 0
    private var ahead: Feed? = null
    private var behind: Feed? = null

    private fun run() {
        try {
            val src = open()
            // Точная частота известна после первого куска: у AAC-HE заголовок врёт вдвое.
            val first = src.next()
            val r = src.rate
            size = r / 2
            val total = if (src.durationUs > 0) src.durationUs / 1_000_000.0 else LONGEST
            length = (src.durationUs / 1_000_000.0 * r).toLong()
            parts = AtomicReferenceArray(((total + 1) * 2).toInt().coerceIn(2, (LONGEST * 2).toInt()))
            rate = r
            ahead = Feed(src)
            if (first == null) throw java.io.IOException("пустой файл")
            while (!closed) if (!armed || !step()) synchronized(lock) { if (!closed) lock.wait(40L) }
        } catch (e: Exception) {
            Diag.log("рука", "лента: ${e.message ?: e.javaClass.simpleName}")
            broken = true
        } finally {
            runCatching { ahead?.src?.close() }
            runCatching { behind?.src?.close() }
            parts = null
        }
    }

    /** Один шаг работы: сначала срочное. false — всё готово. */
    private fun step(): Boolean {
        val p = parts!!
        val at = (head * 2).toInt().coerceIn(0, p.length() - 1)
        if (at < lo - NEAR || at > hi + NEAR || lo == hi) {
            // Палец далеко от готового — начинаем заново вокруг него.
            for (i in lo until hi) p.set(i, null)
            lo = max(0, at - 1)
            hi = lo
            ahead!!.start(lo.toLong() * size, null)
            return grow()
        }
        val end = p.length()
        return when {
            hi < min(end, at + URGENT) && !ahead!!.over -> grow()
            lo > max(0, at - URGENT) -> back(min(URGENT, lo))
            hi < min(end, at + AHEAD) && !ahead!!.over -> grow()
            lo > max(0, at - BEHIND) -> back(min(BEHIND / 2, lo))
            lo < at - BEHIND - SPARE -> { p.set(lo, null); lo++; true }
            hi > at + AHEAD + SPARE -> { hi--; p.set(hi, null); ahead!!.lost = true; true }
            else -> false
        }
    }

    private fun grow(): Boolean {
        val f = ahead!!
        // Хвост выбросили — продолжаем с другого места и стыкуем по звуку.
        if (f.lost) f.start(hi.toLong() * size, hi)
        if (hi >= parts!!.length()) { f.over = true; return false }
        val out = ShortArray(size * 2)
        if (f.fill(out, size) == 0) return false
        parts!!.set(hi, out)
        hi++
        return true
    }

    /** Дочитать [n] кусков перед готовым вторым разборщиком: у основного не сбивается место. */
    private fun back(n: Int): Boolean {
        run {
            // Второй разборщик держим открытым: он помнит, где в файле какое время.
            val f = behind ?: Feed(open()).also { behind = it }
            val src = f.src
            val from = lo - n
            val sound = ShortArray(n * size * 2)
            // Стык: читаем чуть дальше границы и ищем, где новое совпадает с уже готовым.
            val room = if (src.roughSeek) (ROUGH * rate).toInt() else 0
            val lead = min(room.toLong(), from.toLong() * size).toInt()
            val wide = ShortArray((lead + n * size + room + JOIN * 2) * 2)
            f.start(from.toLong() * size - lead, null)
            f.fill(wide, wide.size / 2)
            val shift = if (room == 0) 0 else joinShift(wide, lead + n * size, lead, room, parts!!.get(lo)!!)
            System.arraycopy(wide, (lead + shift) * 2, sound, 0, sound.size)
            for (i in n - 1 downTo 0) parts!!.set(from + i, sound.copyOfRange(i * size * 2, (i + 1) * size * 2))
            lo = from
        }
        return true
    }

    /** Чтение подряд с нужного кадра: лишнее в начале отбрасывает, недостающее в конце — тишина. */
    private inner class Feed(val src: PcmSource) {
        var over = false
        /** Место чтения больше не совпадает с концом готового. */
        var lost = false
        private var rest: ShortArray? = null
        private var restAt = 0

        /** [join] — номер куска, перед которым стоит готовый звук: подгоняем стык по нему. */
        fun start(frame: Long, join: Int?) {
            over = false
            lost = false
            rest = null
            val before = parts!!.let { if (join != null && join > 0) it.get(join - 1) else null }
            if (before == null || !src.roughSeek) return go(frame)
            val room = (ROUGH * rate).toInt()
            val tail = JOIN
            val from = max(0L, frame - tail - room)
            go(from)
            val probe = ShortArray((room * 2 + tail * 3) * 2)
            val n = fill(probe, probe.size / 2)
            val want = (frame - tail - from).toInt()
            val known = before.copyOfRange((size - tail) * 2, size * 2)
            val shift = joinShift(probe, want, min(want, room), room, known)
            val at = (want + shift + tail).coerceAtMost(n)
            // Прочитанное с запасом не теряем.
            val left = rest?.copyOfRange(restAt * 2, rest!!.size) ?: ShortArray(0)
            rest = probe.copyOfRange(at * 2, n * 2) + left
            restAt = 0
        }

        private fun go(frame: Long) {
            // Разбег: первые кадры MP3 и AAC после перемотки ещё с мусором.
            src.seek((max(0L, frame - rate / 8) * 1_000_000.0 / rate).toLong())
            while (true) {
                val b = src.next() ?: run { over = true; return }
                if (b.at + b.frames <= frame) continue
                rest = b.data.copyOf(b.frames * 2)
                restAt = max(0L, frame - b.at).toInt()
                return
            }
        }

        /** Сколько кадров вышло по-настоящему. */
        fun fill(out: ShortArray, frames: Int): Int {
            var n = 0
            while (n < frames) {
                val r = rest
                if (r == null || restAt * 2 >= r.size) {
                    val b = if (over || closed) null else src.next()
                    if (b == null) { over = true; break }
                    rest = b.data
                    restAt = 0
                    continue
                }
                val k = min(frames - n, r.size / 2 - restAt)
                System.arraycopy(r, restAt * 2, out, n * 2, k * 2)
                n += k
                restAt += k
            }
            return n
        }
    }

    companion object {
        // Всё — в кусках по полсекунды.
        private const val URGENT = 6
        private const val AHEAD = 50
        private const val BEHIND = 50
        private const val SPARE = 12
        private const val NEAR = 2
        private const val LONGEST = 4 * 3600.0
        /** На сколько секунд может врать перемотка MP3. */
        private const val ROUGH = 0.35
        /** Отрезок, по которому стыкуем, кадров. */
        private const val JOIN = 4096

        /**
         * Насколько сдвинуть [sound], чтобы его место [at] совпало с началом [known]: ищем в пределах −[left]…+[right].
         * Сначала каждый сдвиг, но по каждому восьмому кадру, потом рядом с лучшим — по всем: в звонкой музыке
         * соседние сдвиги непохожи, и перескочить нужный легко.
         */
        fun joinShift(sound: ShortArray, at: Int, left: Int, right: Int, known: ShortArray): Int {
            val n = min(JOIN, known.size / 2)
            fun off(s: Int, step: Int, enough: Double): Double {
                val far = abs(s) * 1e-4
                val stop = (enough - far) * (n / step)
                var e = 0.0
                var i = 0
                while (i < n) {
                    val j = (at + s + i) * 2
                    if (j < 0 || j + 1 >= sound.size) return Double.MAX_VALUE
                    e += abs(sound[j] + sound[j + 1] - known[i * 2] - known[i * 2 + 1])
                    i += step
                    if (e > stop) return Double.MAX_VALUE
                }
                // В тишине подходит всё — берём ближайшее.
                return e / (n / step) + far
            }
            var best = 0
            var bad = off(0, 8, Double.MAX_VALUE)
            for (s in -left..right) {
                val e = off(s, 8, bad)
                if (e < bad) { bad = e; best = s }
            }
            val near = best
            bad = off(near, 1, Double.MAX_VALUE)
            for (d in -4..4) {
                val e = off(near + d, 1, bad)
                if (e < bad) { bad = e; best = near + d }
            }
            return best
        }
    }
}
