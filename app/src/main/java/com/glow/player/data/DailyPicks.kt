package com.glow.player.data

import java.util.Calendar
import kotlin.random.Random

/**
 * 2.5: «Давно не слушал» — своя подборка на каждый день. Весь день одна и та же, завтра другая.
 * Сначала то, что нравилось и давно не играло; если такого мало (история ещё короткая) —
 * добавляем треки, которые ни разу не включались, прежде всего любимых исполнителей.
 */
object DailyPicks {
    private const val DAY = 86_400_000L

    /** [days] — сколько дней не играло; −1 — не играло ни разу. */
    data class Pick(val track: Track, val days: Int)

    fun of(
        tracks: List<Track>,
        history: List<PlayEvent>,
        skips: Map<Long, Int>,
        favorites: Set<String>,
        ratings: Map<Long, Int>,
        now: Long = System.currentTimeMillis(),
        count: Int = 30,
        gapDays: Int = 30,
    ): List<Pick> {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val today = cal.timeInMillis
        val seed = cal.get(Calendar.YEAR) * 1000L + cal.get(Calendar.DAY_OF_YEAR)

        // Сегодняшние прослушивания не считаем: иначе подборка таяла бы, пока её слушаешь.
        val plays = HashMap<Long, Int>()
        val last = HashMap<Long, Long>()
        for (e in history) {
            if (e.at >= today) continue
            plays[e.trackId] = (plays[e.trackId] ?: 0) + 1
            if ((last[e.trackId] ?: 0L) < e.at) last[e.trackId] = e.at
        }
        val love = HashMap<String, Int>()
        for (t in tracks) {
            val v = (plays[t.id] ?: 0) + (ratings[t.id] ?: 0) * 2 + if (t.id.toString() in favorites) 4 else 0
            if (v > 0) love[t.artist] = (love[t.artist] ?: 0) + v
        }
        val top = (love.values.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()

        val forgotten = ArrayList<Pair<Pick, Float>>()
        val never = ArrayList<Pair<Pick, Float>>()
        // Порядок по id, а не как в списке: сортировка медиатеки не должна менять подборку.
        for (t in tracks.sortedBy { it.id }) {
            val n = plays[t.id] ?: 0
            val stars = ratings[t.id] ?: 0
            if (stars in 1..2) continue
            val aff = (love[t.artist] ?: 0) / top
            if (n > 0) {
                val days = ((today - last.getValue(t.id)) / DAY).toInt()
                // Чаще пропускал, чем слушал, — значит, не забыл, а не хочет.
                if (days < gapDays || (skips[t.id] ?: 0) > n) continue
                val w = 0.7f + stars / 4f + (if (t.id.toString() in favorites) 0.6f else 0f) + aff + minOf(n, 10) * 0.08f
                forgotten += Pick(t, days) to w
            } else {
                // Только что добавленное — новое, а не забытое.
                if (today - t.dateAdded * 1000 < 7 * DAY || (skips[t.id] ?: 0) > 0) continue
                never += Pick(t, -1) to 1f + aff * 2f
            }
        }
        val random = Random(seed)
        val out = ArrayList<Pick>()
        val perArtist = HashMap<String, Int>()
        fun draw(pool: MutableList<Pair<Pick, Float>>, artistMax: Int) {
            var total = pool.sumOf { it.second.toDouble() }
            while (out.size < count && pool.isNotEmpty()) {
                var r = random.nextDouble() * total
                var k = 0
                while (k < pool.lastIndex) { r -= pool[k].second; if (r <= 0) break; k++ }
                val (p, w) = pool.removeAt(k)
                total -= w
                val a = p.track.artist
                if ((perArtist[a] ?: 0) >= artistMax) continue
                perArtist[a] = (perArtist[a] ?: 0) + 1
                out += p
            }
        }
        draw(forgotten, 4)
        if (out.size < count) draw(never, 4)
        return out
    }
}
