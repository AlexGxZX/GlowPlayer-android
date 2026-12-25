package com.glow.player.data

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.random.Random

/**
 * 2.5: «Умный микс» — как на ПК (smartOrder в pure.js), только без тональности: телефон её не считает.
 * Каждый следующий трек ближе всего к предыдущему по темпу (половинный и двойной темп — тоже «тот же»)
 * и по напору. Один исполнитель подряд не идёт, если есть из чего выбрать.
 */
object SmartMix {
    /** Что известно о треке. [bpm] ≤ 0 — темп ещё не измерен. */
    class Song(val bpm: Float, val energy: Float, val artist: String)

    /** Столько треков подбираем по темпу, остальные идут следом вперемешку: дальше всё равно редко доходят. */
    const val LIMIT = 300

    /** Темп в «октавах»: дробная часть одинакова у темпа, вдвое большего и вдвое меньшего. */
    private fun octave(bpm: Float): Float = (ln(bpm.toDouble()) / ln(2.0)).toFloat()

    /**
     * Порядок номеров 0 until [n]. [first] — играющий трек (станет первым) или −1: тогда начинаем со случайного.
     * [late] — что поставить в конец (недавно звучало).
     */
    fun order(n: Int, first: Int, song: (Int) -> Song, late: (Int) -> Boolean = { false }, random: Random = Random.Default, limit: Int = LIMIT): IntArray {
        if (n == 0) return IntArray(0)
        val songs = Array(n, song)
        val pos = FloatArray(n) { i -> if (songs[i].bpm > 0f) octave(songs[i].bpm).let { it - floor(it) } else -1f }
        val power = rank(songs)
        // Номера вместо имён: сравнений бывает миллион, строки тут слишком дороги.
        val names = HashMap<String, Int>()
        val artist = IntArray(n) { i -> songs[i].artist.trim().lowercase().let { a -> if (a.isEmpty()) -1 - i else names.getOrPut(a) { names.size } } }
        val out = ArrayList<Int>(n)
        val fresh = ArrayList<Int>(n)
        val stale = ArrayList<Int>()
        for (i in 0 until n) if (i != first) (if (late(i)) stale else fresh) += i
        if (first in 0 until n) out += first
        else out += (if (fresh.isNotEmpty()) fresh else stale).let { it.removeAt(random.nextInt(it.size)) }

        fun cost(a: Int, b: Int): Float {
            val tempo = if (pos[a] < 0f || pos[b] < 0f) 0.25f else abs(pos[a] - pos[b]).let { minOf(it, 1f - it) }
            var c = tempo * 2f + abs(power[a] - power[b]) * 0.35f
            if (artist[a] == artist[b]) c += 0.6f
            return c
        }

        for (pool in listOf(fresh, stale)) {
            while (pool.isNotEmpty() && out.size < limit) {
                val cur = out.last()
                // Три лучших, из них случайный: порядок каждый раз немного другой.
                val best = IntArray(3) { -1 }
                val costs = FloatArray(3) { Float.MAX_VALUE }
                for (k in pool.indices) {
                    val c = cost(cur, pool[k])
                    if (c >= costs[2]) continue
                    var at = 2
                    while (at > 0 && costs[at - 1] > c) { costs[at] = costs[at - 1]; best[at] = best[at - 1]; at-- }
                    costs[at] = c; best[at] = k
                }
                val found = best.count { it >= 0 }
                // Второй и третий годятся, только если они почти так же хороши, как первый.
                val good = (0 until found).count { costs[it] <= costs[0] + 0.06f }
                val k = best[random.nextInt(good)]
                out += pool[k]
                pool[k] = pool[pool.size - 1]
                pool.removeAt(pool.size - 1)
            }
            pool.shuffle(random)
            out += pool
            pool.clear()
        }
        return out.toIntArray()
    }

    /** Напор 0…1 относительно остальных треков списка: абсолютная громкость зависит от мастеринга. */
    private fun rank(songs: Array<Song>): FloatArray {
        val known = songs.indices.filter { songs[it].energy > 0f }.sortedBy { songs[it].energy }
        val out = FloatArray(songs.size) { 0.5f }
        known.forEachIndexed { at, i -> out[i] = if (known.size > 1) at.toFloat() / (known.size - 1) else 0.5f }
        return out
    }
}
