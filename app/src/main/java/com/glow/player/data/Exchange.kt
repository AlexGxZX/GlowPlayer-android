package com.glow.player.data

import org.json.JSONArray
import org.json.JSONObject

/** Сопоставление треков из чужих файлов с медиатекой: по имени файла, затем по названию+исполнителю+длительности. */
class TrackMatcher(library: List<Track>) {
    private val byFile = library.filter { it.fileName.isNotBlank() }.groupBy { it.fileName.lowercase() }
    private val byKey = library.groupBy { key(it.title, it.artist) }
    private val byTitle = library.groupBy { Fuzzy.norm(it.title) }

    fun find(title: String?, artist: String?, durationMs: Long = 0, file: String? = null): Track? {
        file?.substringAfterLast('/')?.substringAfterLast('\\')?.lowercase()?.takeIf { it.isNotBlank() }?.let { f ->
            byFile[f]?.let { return closest(it, durationMs) }
        }
        if (title.isNullOrBlank()) return null
        byKey[key(title, artist.orEmpty())]?.let { return closest(it, durationMs) }
        // Исполнитель мог быть записан иначе — берём совпадение по названию, если длительность близка.
        val cands = byTitle[Fuzzy.norm(title)] ?: return null
        if (durationMs <= 0) return cands.singleOrNull()
        return cands.filter { kotlin.math.abs(it.durationMs - durationMs) < 3000 }.minByOrNull { kotlin.math.abs(it.durationMs - durationMs) }
    }

    private fun closest(list: List<Track>, d: Long) =
        if (d <= 0 || list.size == 1) list.first() else list.minBy { kotlin.math.abs(it.durationMs - d) }

    companion object {
        fun key(title: String, artist: String) = Fuzzy.norm(title) + "|" + Fuzzy.norm(artist)
    }
}

object M3u {
    fun export(tracks: List<Track>, name: String): String = buildString {
        append("#EXTM3U\n")
        append("#PLAYLIST:").append(name).append('\n')
        tracks.forEach { t ->
            append("#EXTINF:").append(t.durationMs / 1000).append(',')
            append(t.artist).append(" - ").append(t.title).append('\n')
            // Относительный путь: так плейлист открывается и на ПК, если папка с музыкой та же.
            val path = listOf(t.folderPath.takeIf { it != "Память" }.orEmpty().trim('/'), t.fileName).filter { it.isNotBlank() }.joinToString("/")
            append(path.ifBlank { t.uri.toString() }).append('\n')
        }
    }

    data class Entry(val path: String, val title: String?, val artist: String?, val durationMs: Long)

    fun parse(text: String): Pair<String?, List<Entry>> {
        var name: String? = null
        var pending: Triple<String?, String?, Long>? = null
        val out = mutableListOf<Entry>()
        text.removePrefix("﻿").lineSequence().map { it.trim() }.forEach { line ->
            when {
                line.isEmpty() -> Unit
                line.startsWith("#PLAYLIST:", true) -> name = line.substringAfter(':').trim()
                line.startsWith("#EXTINF:", true) -> {
                    val body = line.substringAfter(':')
                    val secs = body.substringBefore(',').trim().substringBefore(' ').toLongOrNull() ?: 0
                    val info = body.substringAfter(',', "")
                    val artist = info.substringBefore(" - ", "").trim().ifBlank { null }
                    val title = (if (artist != null) info.substringAfter(" - ") else info).trim().ifBlank { null }
                    pending = Triple(title, artist, secs * 1000)
                }
                line.startsWith("#") -> Unit
                else -> {
                    val p = pending
                    val fileTitle = line.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
                    out += Entry(line, p?.first ?: fileTitle, p?.second, p?.third ?: 0)
                    pending = null
                }
            }
        }
        return name to out
    }
}

/**
 * Файл синхронизации с Glow для ПК (glow-sync.json). Пользователь сам экспортирует его
 * на одном устройстве и импортирует на другом; данные сливаются, ничего не удаляется.
 */
object SyncFile {
    const val FORMAT = 1

    private fun ref(t: Track) = JSONObject().put("t", t.title).put("a", t.artist).put("al", t.album)
        .put("d", t.durationMs).put("f", t.fileName)

    fun export(
        tracks: List<Track>,
        playlists: List<Playlist>,
        favorites: Set<String>,
        ratings: Map<Long, Int>,
        history: List<PlayEvent>,
    ): String {
        val byId = tracks.associateBy { it.id }
        val root = JSONObject()
        root.put("format", FORMAT).put("app", "glow-android").put("exportedAt", System.currentTimeMillis())
        root.put("playlists", JSONArray().apply {
            playlists.forEach { p ->
                put(JSONObject().put("name", p.name).put("createdAt", p.createdAt)
                    .put("tracks", JSONArray().apply { p.trackIds.mapNotNull { byId[it] }.forEach { put(ref(it)) } }))
            }
        })
        root.put("favorites", JSONArray().apply { favorites.mapNotNull { it.toLongOrNull()?.let(byId::get) }.forEach { put(ref(it)) } })
        root.put("ratings", JSONArray().apply { ratings.forEach { (id, r) -> byId[id]?.let { put(ref(it).put("r", r)) } } })
        root.put("plays", JSONArray().apply { history.forEach { e -> byId[e.trackId]?.let { put(ref(it).put("at", e.at)) } } })
        return root.toString(1)
    }

    data class Result(
        val playlists: List<Pair<String, List<Long>>>,
        val favorites: List<Long>,
        val ratings: Map<Long, Int>,
        val plays: List<PlayEvent>,
        val unmatched: Int,
    )

    fun parse(text: String, library: List<Track>): Result {
        val root = JSONObject(text.removePrefix("﻿"))
        val m = TrackMatcher(library)
        var miss = 0
        fun resolve(o: JSONObject): Track? =
            m.find(o.optString("t"), o.optString("a"), o.optLong("d"), o.optString("f")).also { if (it == null) miss++ }
        fun arr(n: String): List<JSONObject> = root.optJSONArray(n)?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList()
        val pls = arr("playlists").map { p ->
            val ta = p.optJSONArray("tracks") ?: JSONArray()
            p.optString("name", "Плейлист") to (0 until ta.length()).mapNotNull { resolve(ta.getJSONObject(it))?.id }
        }
        val favs = arr("favorites").mapNotNull { resolve(it)?.id }
        val rates = arr("ratings").mapNotNull { o -> resolve(o)?.let { it.id to o.optInt("r").coerceIn(0, 5) } }.toMap()
        val plays = arr("plays").mapNotNull { o -> resolve(o)?.let { PlayEvent(it.id, o.optLong("at")) } }
        return Result(pls, favs, rates, plays, miss)
    }
}
