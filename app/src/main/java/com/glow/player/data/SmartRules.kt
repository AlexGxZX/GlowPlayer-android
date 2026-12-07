package com.glow.player.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Поле для правила умного плейлиста. numeric = сравнение числом, иначе «содержит». */
enum class RuleField(val title: String, val numeric: Boolean, val unit: String = "") {
    TITLE("Название", false), ARTIST("Исполнитель", false), ALBUM("Альбом", false),
    GENRE("Жанр", false), FOLDER("Папка", false),
    YEAR("Год", true), RATING("Оценка", true, "★"), PLAYS("Прослушиваний", true),
    SKIPS("Пропусков", true), DURATION("Длительность", true, "мин"),
    ADDED_DAYS("Добавлен дней назад", true, "дн"), LAST_PLAYED_DAYS("Не слушал дней", true, "дн"),
    FAVORITE("В избранном", false),
}

enum class RuleOp(val title: String) { CONTAINS("содержит"), NOT_CONTAINS("не содержит"), AT_LEAST("не меньше"), AT_MOST("не больше"), IS("да"), IS_NOT("нет") }

enum class SmartSort(val title: String) { RANDOM("Случайно"), ADDED("Новые"), PLAYS("Частые"), RATING("По оценке"), TITLE("По названию"), YEAR("По году") }

data class SmartRule(val field: RuleField, val op: RuleOp, val value: String) {
    companion object {
        fun default(field: RuleField) = SmartRule(
            field,
            when { field == RuleField.FAVORITE -> RuleOp.IS; field.numeric -> RuleOp.AT_LEAST; else -> RuleOp.CONTAINS },
            when (field) { RuleField.RATING -> "4"; RuleField.YEAR -> "2000"; RuleField.PLAYS -> "5"; RuleField.ADDED_DAYS, RuleField.LAST_PLAYED_DAYS -> "30"; RuleField.DURATION -> "3"; else -> "" },
        )
    }
}

data class CustomSmart(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Мой умный плейлист",
    val rules: List<SmartRule> = listOf(SmartRule.default(RuleField.RATING)),
    val matchAll: Boolean = true,
    val sort: SmartSort = SmartSort.RANDOM,
    val limit: Int = 0,
)

/** Всё, что нужно для проверки правил. */
class SmartContext(
    val plays: Map<Long, Int>,
    val ratings: Map<Long, Int>,
    val skips: Map<Long, Int>,
    val favorites: Set<String>,
    val lastPlayed: Map<Long, Long>,
)

object SmartEngine {
    private fun matches(t: Track, r: SmartRule, c: SmartContext, now: Long): Boolean {
        if (r.field == RuleField.FAVORITE) return (t.id.toString() in c.favorites) == (r.op != RuleOp.IS_NOT)
        if (!r.field.numeric) {
            val text = when (r.field) {
                RuleField.TITLE -> t.title; RuleField.ARTIST -> t.artist + " " + t.albumArtist
                RuleField.ALBUM -> t.album; RuleField.GENRE -> t.genre; else -> t.folderPath
            }
            val hit = r.value.split(',').map { it.trim() }.filter { it.isNotEmpty() }.any { text.contains(it, true) }
            return if (r.op == RuleOp.NOT_CONTAINS) !hit else hit || r.value.isBlank()
        }
        val target = r.value.replace(',', '.').toDoubleOrNull() ?: return true
        val v: Double = when (r.field) {
            RuleField.YEAR -> t.year.toDouble().takeIf { it > 0 } ?: return false
            RuleField.RATING -> (c.ratings[t.id] ?: 0).toDouble()
            RuleField.PLAYS -> (c.plays[t.id] ?: 0).toDouble()
            RuleField.SKIPS -> (c.skips[t.id] ?: 0).toDouble()
            RuleField.DURATION -> t.durationMs / 60_000.0
            // dateAdded в MediaStore — секунды.
            RuleField.ADDED_DAYS -> (now / 1000 - t.dateAdded) / 86_400.0
            RuleField.LAST_PLAYED_DAYS -> c.lastPlayed[t.id]?.let { (now - it) / 86_400_000.0 } ?: 100_000.0
            else -> 0.0
        }
        return if (r.op == RuleOp.AT_MOST) v <= target else v >= target
    }

    fun run(s: CustomSmart, tracks: List<Track>, c: SmartContext): List<Track> {
        val now = System.currentTimeMillis()
        val hits = tracks.filter { t ->
            if (s.rules.isEmpty()) true
            else if (s.matchAll) s.rules.all { matches(t, it, c, now) } else s.rules.any { matches(t, it, c, now) }
        }
        val sorted = when (s.sort) {
            SmartSort.RANDOM -> hits.shuffled(java.util.Random(s.id.hashCode().toLong() + now / 3_600_000))
            SmartSort.ADDED -> hits.sortedByDescending { it.dateAdded }
            SmartSort.PLAYS -> hits.sortedByDescending { c.plays[it.id] ?: 0 }
            SmartSort.RATING -> hits.sortedWith(compareByDescending<Track> { c.ratings[it.id] ?: 0 }.thenByDescending { c.plays[it.id] ?: 0 })
            SmartSort.TITLE -> hits.sortedBy { it.title.lowercase() }
            SmartSort.YEAR -> hits.sortedWith(compareBy({ it.year }, { it.album }, { it.trackNumber }))
        }
        return if (s.limit > 0) sorted.take(s.limit) else sorted
    }
}

class SmartStore(context: Context) {
    private val file = File(context.filesDir, "smart_rules.json")
    private val _lists = MutableStateFlow<List<CustomSmart>>(emptyList())
    val lists: StateFlow<List<CustomSmart>> = _lists

    suspend fun load() = withContext(Dispatchers.IO) {
        _lists.value = runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val ra = o.optJSONArray("rules") ?: JSONArray()
                CustomSmart(
                    id = o.getString("id"), name = o.optString("name"),
                    rules = (0 until ra.length()).mapNotNull { j ->
                        val r = ra.getJSONObject(j)
                        runCatching { SmartRule(RuleField.valueOf(r.getString("f")), RuleOp.valueOf(r.getString("o")), r.optString("v")) }.getOrNull()
                    },
                    matchAll = o.optBoolean("all", true),
                    sort = runCatching { SmartSort.valueOf(o.optString("sort")) }.getOrDefault(SmartSort.RANDOM),
                    limit = o.optInt("limit"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun save() = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        _lists.value.forEach { s ->
            arr.put(
                JSONObject().put("id", s.id).put("name", s.name).put("all", s.matchAll).put("sort", s.sort.name).put("limit", s.limit)
                    .put("rules", JSONArray().apply { s.rules.forEach { put(JSONObject().put("f", it.field.name).put("o", it.op.name).put("v", it.value)) } }),
            )
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
    }

    suspend fun put(s: CustomSmart) {
        _lists.value = if (_lists.value.any { it.id == s.id }) _lists.value.map { if (it.id == s.id) s else it } else _lists.value + s
        save()
    }

    suspend fun delete(id: String) {
        _lists.value = _lists.value.filterNot { it.id == id }
        save()
    }
}
