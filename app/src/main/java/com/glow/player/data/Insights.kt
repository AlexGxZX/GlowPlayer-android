package com.glow.player.data

import java.util.Calendar

/**
 * Аналитика прослушиваний: профиль, отчёты, серии, тепловая карта, «забытые сокровища»,
 * миксы по времени суток. Всё считается локально из истории, ничего не уходит в сеть.
 */
enum class TimeSlot(val title: String, val subtitle: String) {
    MORNING("Утро", "То, что ты слушаешь по утрам"),
    DAY("День", "Твой дневной фон"),
    EVENING("Вечер", "Под вечер"),
    NIGHT("Ночь", "Ночные треки");

    companion object {
        fun of(hour: Int): TimeSlot = when (hour) {
            in 5..10 -> MORNING
            in 11..16 -> DAY
            in 17..22 -> EVENING
            else -> NIGHT
        }

        fun now(): TimeSlot = of(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
    }
}

enum class Period(val title: String, val days: Int) {
    WEEK("Неделя", 7),
    MONTH("Месяц", 30),
    YEAR("Год", 365),
}

data class Report(
    val plays: Int,
    val listenMs: Long,
    val topTracks: List<Pair<Track, Int>>,
    val topArtists: List<Pair<String, Int>>,
    /** Неожиданные взлёты: треки, которые в этот период слушал сильно чаще, чем в прошлый. */
    val risers: List<Pair<Track, Int>>,
)

data class Streak(val current: Int, val best: Int)

data class MusicProfile(
    val genres: List<Pair<String, Float>>,
    val artists: List<Pair<String, Int>>,
    /** Средний темп того, что ты слушаешь (с учётом прослушиваний). */
    val avgBpm: Int?,
    /** Энергия 0…1 относительно всей твоей медиатеки. */
    val energy: Float?,
    val brightness: Float?,
    val moods: List<Pair<Mood, Float>>,
    val peakHour: Int?,
    val peakSlot: TimeSlot?,
    val totalHours: Double,
    val distinctTracks: Int,
)

object Insights {
    private const val DAY = 24L * 3600 * 1000

    fun recent(history: List<PlayEvent>, byId: Map<Long, Track>, n: Int): List<Track> {
        val seen = HashSet<Long>()
        val out = ArrayList<Track>()
        for (e in history.asReversed()) {
            if (!seen.add(e.trackId)) continue
            byId[e.trackId]?.let { out += it }
            if (out.size >= n) break
        }
        return out
    }

    /** Треки, которые ты чаще всего слушаешь в это время суток. */
    fun timeMix(history: List<PlayEvent>, byId: Map<Long, Track>, slot: TimeSlot, limit: Int = 40): List<Track> {
        val cal = Calendar.getInstance()
        val counts = HashMap<Long, Int>()
        for (e in history) {
            cal.timeInMillis = e.at
            if (TimeSlot.of(cal.get(Calendar.HOUR_OF_DAY)) == slot) counts[e.trackId] = (counts[e.trackId] ?: 0) + 1
        }
        return counts.entries.sortedByDescending { it.value }.mapNotNull { byId[it.key] }.take(limit)
    }

    /** Забытые сокровища: слушал часто, почти не пропускал, а потом больше месяца не включал. */
    fun treasures(history: List<PlayEvent>, byId: Map<Long, Track>, skips: Map<Long, Int>, limit: Int = 30): List<Track> {
        val now = System.currentTimeMillis()
        val counts = HashMap<Long, Int>()
        val last = HashMap<Long, Long>()
        for (e in history) {
            counts[e.trackId] = (counts[e.trackId] ?: 0) + 1
            if ((last[e.trackId] ?: 0L) < e.at) last[e.trackId] = e.at
        }
        return counts.entries
            .filter { (id, c) ->
                val l = last[id] ?: return@filter false
                c >= 3 && now - l > 30 * DAY && (skips[id] ?: 0) <= c / 4
            }
            .sortedByDescending { it.value }
            .mapNotNull { byId[it.key] }
            .take(limit)
    }

    fun report(history: List<PlayEvent>, listening: Map<String, Long>, byId: Map<Long, Track>, period: Period, dayKey: (Long) -> String): Report {
        val now = System.currentTimeMillis()
        val from = now - period.days * DAY
        val prevFrom = from - period.days * DAY
        val cur = HashMap<Long, Int>()
        val prev = HashMap<Long, Int>()
        for (e in history) {
            when {
                e.at >= from -> cur[e.trackId] = (cur[e.trackId] ?: 0) + 1
                e.at >= prevFrom -> prev[e.trackId] = (prev[e.trackId] ?: 0) + 1
            }
        }
        var ms = 0L
        for (d in 0 until period.days) ms += listening[dayKey(now - d * DAY)] ?: 0L
        val top = cur.entries.sortedByDescending { it.value }.mapNotNull { e -> byId[e.key]?.let { it to e.value } }.take(5)
        val artists = HashMap<String, Int>()
        cur.forEach { (id, c) -> byId[id]?.artist?.let { artists[it] = (artists[it] ?: 0) + c } }
        val risers = cur.entries
            .filter { (id, c) -> c >= 3 && (prev[id] ?: 0) * 3 <= c }
            .sortedByDescending { (id, c) -> c.toFloat() / (1 + (prev[id] ?: 0)) }
            .mapNotNull { e -> byId[e.key]?.let { it to e.value } }
            .filter { r -> top.none { it.first.id == r.first.id } || cur.size < 8 }
            .take(3)
        return Report(
            plays = cur.values.sum(),
            listenMs = ms,
            topTracks = top,
            topArtists = artists.entries.sortedByDescending { it.value }.take(5).map { it.key to it.value },
            risers = risers,
        )
    }

    /** Серия дней подряд, когда ты слушал музыку (сегодня ещё не слушал — серия не обнуляется). */
    fun streak(listening: Map<String, Long>, dayKey: (Long) -> String): Streak {
        val now = System.currentTimeMillis()
        fun on(back: Int) = (listening[dayKey(now - back * DAY)] ?: 0L) > 60_000L
        var current = 0
        var start = if (on(0)) 0 else 1
        while (start + current < 400 && on(start + current)) current++
        var best = 0
        var run = 0
        for (back in 0 until 400) {
            if (on(back)) {
                run++
                if (run > best) best = run
            } else {
                run = 0
            }
        }
        return Streak(current, maxOf(best, current))
    }

    /** Тепловая карта: 7 дней недели (Пн…Вс) × 24 часа, за последние [days] дней. */
    fun heatmap(history: List<PlayEvent>, days: Int = 90): IntArray {
        val grid = IntArray(7 * 24)
        val from = System.currentTimeMillis() - days * DAY
        val cal = Calendar.getInstance()
        for (e in history) {
            if (e.at < from) continue
            cal.timeInMillis = e.at
            val dow = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Пн = 0
            grid[dow * 24 + cal.get(Calendar.HOUR_OF_DAY)]++
        }
        return grid
    }

    fun profile(
        history: List<PlayEvent>,
        listening: Map<String, Long>,
        byId: Map<Long, Track>,
        features: Map<Long, TrackFeatures>,
        moods: Map<Long, Mood>,
    ): MusicProfile {
        val counts = history.groupingBy { it.trackId }.eachCount()
        val total = counts.values.sum().coerceAtLeast(1)

        val genres = HashMap<String, Int>()
        val artists = HashMap<String, Int>()
        counts.forEach { (id, c) ->
            val t = byId[id] ?: return@forEach
            if (t.genre.isNotBlank()) genres[t.genre] = (genres[t.genre] ?: 0) + c
            artists[t.artist] = (artists[t.artist] ?: 0) + c
        }
        val genreTotal = genres.values.sum().coerceAtLeast(1)

        // Средние признаки звука, взвешенные числом прослушиваний.
        var w = 0f
        var bpm = 0f
        var energy = 0f
        var bright = 0f
        counts.forEach { (id, c) ->
            val f = features[id] ?: return@forEach
            w += c; bpm += f.bpm * c; energy += f.energy * c; bright += f.brightness * c
        }
        fun percentile(value: Float, all: List<Float>): Float =
            if (all.isEmpty()) 0.5f else all.count { it <= value }.toFloat() / all.size
        val allEnergy = features.values.map { it.energy }
        val allBright = features.values.map { it.brightness }

        val moodCounts = HashMap<Mood, Int>()
        counts.forEach { (id, c) -> moods[id]?.let { moodCounts[it] = (moodCounts[it] ?: 0) + c } }
        val moodTotal = moodCounts.values.sum().coerceAtLeast(1)

        val hours = IntArray(24)
        val cal = Calendar.getInstance()
        history.forEach { cal.timeInMillis = it.at; hours[cal.get(Calendar.HOUR_OF_DAY)]++ }
        val peak = if (history.isEmpty()) null else hours.indices.maxBy { hours[it] }

        return MusicProfile(
            genres = genres.entries.sortedByDescending { it.value }.take(5).map { it.key to it.value.toFloat() / genreTotal },
            artists = artists.entries.sortedByDescending { it.value }.take(5).map { it.key to it.value },
            avgBpm = if (w > 0f) (bpm / w).toInt() else null,
            energy = if (w > 0f) percentile(energy / w, allEnergy) else null,
            brightness = if (w > 0f) percentile(bright / w, allBright) else null,
            moods = moodCounts.entries.sortedByDescending { it.value }.map { it.key to it.value.toFloat() / moodTotal },
            peakHour = peak,
            peakSlot = peak?.let(TimeSlot::of),
            totalHours = listening.values.sum() / 3_600_000.0,
            distinctTracks = counts.size.takeIf { total > 0 } ?: 0,
        )
    }
}
