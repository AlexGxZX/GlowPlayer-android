package com.glow.player.data

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Immutable
data class Playlist(
    val id: String,
    val name: String,
    val trackIds: List<Long>,
    val createdAt: Long,
)

@Immutable
data class PlayEvent(val trackId: Long, val at: Long)

/** Свои значения тегов. null — оставить как в файле. */
@Immutable
data class TagEdit(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val genre: String? = null,
) {
    fun applyTo(t: Track): Track = t.copy(
        title = title ?: t.title,
        artist = artist ?: t.artist,
        album = album ?: t.album,
        genre = genre ?: t.genre,
    )
}

/**
 * Плейлисты, история прослушиваний и время прослушивания по дням.
 * Хранится в обычных JSON-файлах во внутренней памяти приложения.
 */
class LibraryStore(context: Context) {

    private val dir = context.filesDir
    private val playlistsFile = File(dir, "playlists.json")
    private val historyFile = File(dir, "history.json")
    private val listeningFile = File(dir, "listening.json")
    private val tagsFile = File(dir, "tags.json")
    private val skipsFile = File(dir, "skips.json")

    private val olderFile = File(dir, "plays_old.json")

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists

    private val _history = MutableStateFlow<List<PlayEvent>>(emptyList())
    val history: StateFlow<List<PlayEvent>> = _history

    /**
     * 2.5: в истории хранятся последние [MAX_HISTORY] прослушиваний. Более старые остаются здесь числом,
     * чтобы счётчики давних песен не уменьшались. before — до какого времени прослушивания уже сосчитаны.
     */
    @Immutable
    data class Older(val before: Long = 0L, val counts: Map<Long, Int> = emptyMap())

    private val _older = MutableStateFlow(Older())
    val older: StateFlow<Older> = _older
    private val historyLock = Any()

    /** День ("2026-11-11") → миллисекунды прослушивания. */
    private val _listening = MutableStateFlow<Map<String, Long>>(emptyMap())
    val listening: StateFlow<Map<String, Long>> = _listening

    private val _tags = MutableStateFlow<Map<Long, TagEdit>>(emptyMap())
    val tags: StateFlow<Map<Long, TagEdit>> = _tags

    /** Сколько раз трек пропускали в первые 30 секунд. */
    private val _skips = MutableStateFlow<Map<Long, Int>>(emptyMap())
    val skips: StateFlow<Map<Long, Int>> = _skips

    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private val savers get() = listOf(playlistsSaver, historySaver, olderSaver, listeningSaver, tagsSaver, skipsSaver)

    suspend fun load() = withContext(Dispatchers.IO) {
        _playlists.value = SafeFile.read(playlistsFile, ::readPlaylists) ?: emptyList()
        synchronized(historyLock) {
            _older.value = SafeFile.read(olderFile, ::readOlder) ?: Older()
            _history.value = SafeFile.read(historyFile, ::readHistory) ?: emptyList()
        }
        _listening.value = SafeFile.read(listeningFile, ::readListening) ?: emptyMap()
        _tags.value = SafeFile.read(tagsFile, ::readTags) ?: emptyMap()
        _skips.value = SafeFile.read(skipsFile, ::readCounts) ?: emptyMap()
        savers.forEach { it.ready.complete(Unit) }
    }

    /** Ждём, пока прочитается сохранённое: слияние раньше этого пропало бы. */
    suspend fun ready() = playlistsSaver.ready.await()

    fun recordSkip(trackId: Long) {
        _skips.update { it + (trackId to ((it[trackId] ?: 0) + 1)) }
        skipsSaver.request()
    }

    /** Сколько раз играл каждый трек за всё время. */
    fun playCounts(history: List<PlayEvent> = _history.value, older: Older = _older.value): Map<Long, Int> {
        val out = HashMap(older.counts)
        history.forEach { e -> out[e.trackId] = (out[e.trackId] ?: 0) + 1 }
        return out
    }

    // ---------- Безопасное обновление библиотеки ----------

    /** Трек переехал (новый id в медиатеке) — переносим плейлисты, историю, теги и пропуски. */
    fun remap(old: Long, new: Long) {
        _playlists.update { list -> list.map { p -> if (old in p.trackIds) p.copy(trackIds = p.trackIds.map { if (it == old) new else it }.distinct()) else p } }
        synchronized(historyLock) {
            _history.value = _history.value.map { if (it.trackId == old) it.copy(trackId = new) else it }
            _older.value.let { o -> o.counts[old]?.let { n -> _older.value = o.copy(counts = (o.counts - old) + (new to (o.counts[new] ?: 0) + n)) } }
        }
        _tags.value[old]?.let { e -> if (new !in _tags.value) setTags(new, e); setTags(old, null) }
        _skips.value[old]?.let { v -> _skips.update { (it - old) + (new to (it[new] ?: 0) + v) } }
        savePlaylists()
        saveHistory()
        skipsSaver.request()
    }

    /** Трек удалён насовсем — убираем его из плейлистов, истории, тегов и пропусков. */
    fun forget(id: Long) {
        _playlists.update { list -> list.map { p -> if (id in p.trackIds) p.copy(trackIds = p.trackIds.filter { it != id }) else p } }
        synchronized(historyLock) {
            _history.value = _history.value.filter { it.trackId != id }
            _older.value.let { o -> if (id in o.counts) _older.value = o.copy(counts = o.counts - id) }
        }
        if (id in _tags.value) setTags(id, null)
        if (id in _skips.value) _skips.update { it - id }
        savePlaylists()
        saveHistory()
        skipsSaver.request()
    }

    // ---------- Свои теги ----------

    fun setTags(trackId: Long, edit: TagEdit?) {
        _tags.update { m -> if (edit == null) m - trackId else m + (trackId to edit) }
        tagsSaver.request()
    }

    private fun readTags(text: String): Map<Long, TagEdit> {
        val obj = JSONObject(text)
        return obj.keys().asSequence().mapNotNull { k ->
            val id = k.toLongOrNull() ?: return@mapNotNull null
            val o = obj.getJSONObject(k)
            fun opt(n: String): String? = if (o.has(n)) o.getString(n) else null
            id to TagEdit(opt("title"), opt("artist"), opt("album"), opt("genre"))
        }.toMap()
    }

    // ---------- Плейлисты ----------

    fun create(name: String, trackIds: List<Long> = emptyList()): Playlist {
        val p = Playlist(UUID.randomUUID().toString(), name.trim().ifEmpty { "Новый плейлист" }, trackIds.distinct(), System.currentTimeMillis())
        _playlists.update { it + p }
        savePlaylists()
        return p
    }

    fun rename(id: String, name: String) = edit(id) { it.copy(name = name.trim().ifEmpty { it.name }) }

    fun delete(id: String) {
        _playlists.update { list -> list.filterNot { it.id == id } }
        savePlaylists()
    }

    fun addTracks(id: String, ids: List<Long>) = edit(id) { p ->
        val existing = p.trackIds.toHashSet()
        p.copy(trackIds = p.trackIds + ids.filter { it !in existing }.distinct())
    }

    fun removeAt(id: String, position: Int) = edit(id) { p ->
        if (position !in p.trackIds.indices) p
        else p.copy(trackIds = p.trackIds.toMutableList().apply { removeAt(position) })
    }

    fun move(id: String, from: Int, to: Int) = edit(id) { p ->
        if (from !in p.trackIds.indices || to !in p.trackIds.indices) p
        else p.copy(trackIds = p.trackIds.toMutableList().apply { add(to, removeAt(from)) })
    }

    private fun edit(id: String, transform: (Playlist) -> Playlist) {
        _playlists.update { list -> list.map { if (it.id == id) transform(it) else it } }
        savePlaylists()
    }

    // ---------- История ----------

    fun recordPlay(trackId: Long) {
        synchronized(historyLock) { _history.value = trim(_history.value + PlayEvent(trackId, System.currentTimeMillis())) }
        saveHistory()
    }

    /** Слить историю из файла синхронизации (без дублей). */
    fun mergeHistory(events: List<PlayEvent>) {
        if (events.isEmpty()) return
        synchronized(historyLock) {
            val cur = _history.value
            val before = _older.value.before
            val seen = cur.asSequence().map { it.trackId to it.at / 1000 }.toHashSet()
            // Всё, что старше границы, уже сосчитано: второй раз не берём.
            val fresh = events.filter { it.at > before && (it.trackId to it.at / 1000) !in seen }
            _history.value = trim((cur + fresh).sortedBy { it.at })
        }
        saveHistory()
    }

    /** Лишнее сверх [MAX_HISTORY] переходит из истории в счётчики. Вызывать под [historyLock]. */
    private fun trim(all: List<PlayEvent>): List<PlayEvent> {
        val extra = all.size - MAX_HISTORY
        if (extra <= 0) return all
        val gone = all.subList(0, extra)
        val kept = all.subList(extra, all.size).toList()
        val counts = HashMap(_older.value.counts)
        gone.forEach { counts[it.trackId] = (counts[it.trackId] ?: 0) + 1 }
        // Не дальше самого старого из оставшихся: запись со сбитыми часами не должна отрезать всю историю.
        val before = minOf(gone.maxOf { it.at }, kept.minOf { it.at } - 1)
        _older.value = Older(maxOf(_older.value.before, before), counts)
        return kept
    }

    /** 2.3.2: время прослушивания, которое насчитала служба при закрытом интерфейсе (день → мс). */
    fun mergeListening(days: Map<String, Long>) {
        if (days.isEmpty()) return
        _listening.update { m -> m + days.mapValues { (d, ms) -> (m[d] ?: 0L) + ms } }
        saveListening()
    }

    /** Плейлист с таким именем дополняется, иначе создаётся новый. */
    fun mergePlaylist(name: String, ids: List<Long>): Boolean {
        val existing = _playlists.value.firstOrNull { it.name.equals(name.trim(), true) }
        return if (existing != null) { addTracks(existing.id, ids); false } else { create(name, ids); true }
    }

    fun addListening(ms: Long) {
        if (ms <= 0) return
        val day = dayFormat.format(Date())
        _listening.update { map ->
            val next = map.toMutableMap()
            next[day] = (next[day] ?: 0L) + ms
            // Храним последний год.
            if (next.size > 400) next.keys.sorted().take(next.size - 400).forEach { next.remove(it) }
            next
        }
    }

    fun flushListening() = saveListening()

    fun clearHistory() {
        synchronized(historyLock) {
            _history.value = emptyList()
            // Границу оставляем: очищенное не должно вернуться при обмене с ПК.
            _older.update { Older(it.before) }
        }
        _listening.value = emptyMap()
        saveHistory()
        saveListening()
    }

    fun dayKey(time: Long): String = dayFormat.format(Date(time))

    // ---------- Файлы ----------

    private val playlistsSaver = Saver(playlistsFile) {
        val arr = JSONArray()
        _playlists.value.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("createdAt", p.createdAt)
                put("tracks", JSONArray().apply { p.trackIds.forEach { put(it) } })
            })
        }
        arr.toString()
    }

    /** История до 20 000 записей: пишем не на каждое прослушивание, а пачкой через 2 с. */
    private val historySaver = Saver(historyFile, 2000) {
        val arr = JSONArray()
        _history.value.forEach { e -> arr.put(JSONArray().apply { put(e.trackId); put(e.at) }) }
        arr.toString()
    }

    private val olderSaver = Saver(olderFile, 2000) {
        val o = _older.value
        JSONObject().put("before", o.before).put("counts", encodeMap(o.counts)).toString()
    }

    private val listeningSaver = Saver(listeningFile) { encodeMap(_listening.value).toString() }

    private val skipsSaver = Saver(skipsFile) { encodeMap(_skips.value).toString() }

    private val tagsSaver = Saver(tagsFile) {
        val obj = JSONObject()
        _tags.value.forEach { (id, e) ->
            obj.put(id.toString(), JSONObject().apply {
                e.title?.let { put("title", it) }
                e.artist?.let { put("artist", it) }
                e.album?.let { put("album", it) }
                e.genre?.let { put("genre", it) }
            })
        }
        obj.toString()
    }

    private fun savePlaylists() = playlistsSaver.request()

    private fun saveHistory() {
        if (_older.value.before > 0) olderSaver.request()
        historySaver.request()
    }

    private fun saveListening() = listeningSaver.request()

    private fun encodeMap(m: Map<*, *>) = JSONObject().apply { m.forEach { (k, v) -> put(k.toString(), v) } }

    private fun readCounts(text: String): Map<Long, Int> = JSONObject(text).let { o ->
        o.keys().asSequence().associate { it.toLong() to o.getInt(it) }
    }

    private fun readOlder(text: String): Older = JSONObject(text).let { Older(it.getLong("before"), readCounts(it.getJSONObject("counts").toString())) }

    private fun readPlaylists(text: String): List<Playlist> {
        val arr = JSONArray(text)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val t = o.getJSONArray("tracks")
            Playlist(
                id = o.getString("id"),
                name = o.getString("name"),
                trackIds = (0 until t.length()).map { t.getLong(it) },
                createdAt = o.optLong("createdAt"),
            )
        }
    }

    private fun readHistory(text: String): List<PlayEvent> {
        val arr = JSONArray(text)
        return (0 until arr.length()).map { i ->
            val e = arr.getJSONArray(i)
            PlayEvent(e.getLong(0), e.getLong(1))
        }
    }

    private fun readListening(text: String): Map<String, Long> {
        val obj = JSONObject(text)
        return obj.keys().asSequence().associateWith { obj.getLong(it) }
    }

    private companion object {
        const val MAX_HISTORY = 20_000
    }
}
