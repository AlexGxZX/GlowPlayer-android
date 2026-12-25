package com.glow.player.data

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists

    private val _history = MutableStateFlow<List<PlayEvent>>(emptyList())
    val history: StateFlow<List<PlayEvent>> = _history

    /** День ("2026-11-11") → миллисекунды прослушивания. */
    private val _listening = MutableStateFlow<Map<String, Long>>(emptyMap())
    val listening: StateFlow<Map<String, Long>> = _listening

    private val _tags = MutableStateFlow<Map<Long, TagEdit>>(emptyMap())
    val tags: StateFlow<Map<Long, TagEdit>> = _tags

    /** Сколько раз трек пропускали в первые 30 секунд. */
    private val _skips = MutableStateFlow<Map<Long, Int>>(emptyMap())
    val skips: StateFlow<Map<Long, Int>> = _skips

    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    suspend fun load() = withContext(Dispatchers.IO) {
        _playlists.value = runCatching { readPlaylists() }.getOrDefault(emptyList())
        _history.value = runCatching { readHistory() }.getOrDefault(emptyList())
        _listening.value = runCatching { readListening() }.getOrDefault(emptyMap())
        _tags.value = runCatching { readTags() }.getOrDefault(emptyMap())
        _skips.value = runCatching {
            if (!skipsFile.exists()) emptyMap() else JSONObject(skipsFile.readText()).let { o ->
                o.keys().asSequence().associate { it.toLong() to o.getInt(it) }
            }
        }.getOrDefault(emptyMap())
    }

    fun recordSkip(trackId: Long) {
        _skips.update { it + (trackId to ((it[trackId] ?: 0) + 1)) }
        val snapshot = _skips.value
        io.launch {
            writeLock.withLock {
                val obj = JSONObject()
                snapshot.forEach { (k, v) -> obj.put(k.toString(), v) }
                writeAtomic(skipsFile, obj.toString())
            }
        }
    }

    // ---------- Безопасное обновление библиотеки ----------

    /** Трек переехал (новый id в медиатеке) — переносим плейлисты, историю, теги и пропуски. */
    fun remap(old: Long, new: Long) {
        _playlists.update { list -> list.map { p -> if (old in p.trackIds) p.copy(trackIds = p.trackIds.map { if (it == old) new else it }.distinct()) else p } }
        _history.update { h -> h.map { if (it.trackId == old) it.copy(trackId = new) else it } }
        _tags.value[old]?.let { e -> if (new !in _tags.value) setTags(new, e); setTags(old, null) }
        _skips.value[old]?.let { v -> _skips.update { (it - old) + (new to (it[new] ?: 0) + v) } }
        savePlaylists()
        saveHistory()
        saveSkipsNow()
    }

    /** Трек удалён насовсем — убираем его из плейлистов, истории, тегов и пропусков. */
    fun forget(id: Long) {
        _playlists.update { list -> list.map { p -> if (id in p.trackIds) p.copy(trackIds = p.trackIds.filter { it != id }) else p } }
        _history.update { h -> h.filter { it.trackId != id } }
        if (id in _tags.value) setTags(id, null)
        if (id in _skips.value) _skips.update { it - id }
        savePlaylists()
        saveHistory()
        saveSkipsNow()
    }

    private fun saveSkipsNow() {
        val snapshot = _skips.value
        io.launch {
            writeLock.withLock {
                val obj = JSONObject()
                snapshot.forEach { (k, v) -> obj.put(k.toString(), v) }
                writeAtomic(skipsFile, obj.toString())
            }
        }
    }

    // ---------- Свои теги ----------

    fun setTags(trackId: Long, edit: TagEdit?) {
        _tags.update { m -> if (edit == null) m - trackId else m + (trackId to edit) }
        val snapshot = _tags.value
        io.launch {
            writeLock.withLock {
                val obj = JSONObject()
                snapshot.forEach { (id, e) ->
                    obj.put(id.toString(), JSONObject().apply {
                        e.title?.let { put("title", it) }
                        e.artist?.let { put("artist", it) }
                        e.album?.let { put("album", it) }
                        e.genre?.let { put("genre", it) }
                    })
                }
                writeAtomic(tagsFile, obj.toString())
            }
        }
    }

    private fun readTags(): Map<Long, TagEdit> {
        if (!tagsFile.exists()) return emptyMap()
        val obj = JSONObject(tagsFile.readText())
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
        _history.update { (it + PlayEvent(trackId, System.currentTimeMillis())).takeLast(MAX_HISTORY) }
        saveHistory()
    }

    /** Слить историю из файла синхронизации (без дублей). */
    fun mergeHistory(events: List<PlayEvent>) {
        if (events.isEmpty()) return
        _history.update { cur ->
            val seen = cur.asSequence().map { it.trackId to it.at / 1000 }.toHashSet()
            (cur + events.filter { (it.trackId to it.at / 1000) !in seen }).sortedBy { it.at }.takeLast(MAX_HISTORY)
        }
        saveHistory()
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
        _history.value = emptyList()
        _listening.value = emptyMap()
        saveHistory()
        saveListening()
    }

    fun dayKey(time: Long): String = dayFormat.format(Date(time))

    // ---------- Файлы ----------

    private fun savePlaylists() {
        val snapshot = _playlists.value
        io.launch {
            writeLock.withLock {
                val arr = JSONArray()
                snapshot.forEach { p ->
                    arr.put(JSONObject().apply {
                        put("id", p.id)
                        put("name", p.name)
                        put("createdAt", p.createdAt)
                        put("tracks", JSONArray().apply { p.trackIds.forEach { put(it) } })
                    })
                }
                writeAtomic(playlistsFile, arr.toString())
            }
        }
    }

    private var historySave: kotlinx.coroutines.Job? = null

    /** История до 20 000 записей: пишем не на каждое прослушивание, а пачкой через 2 с тишины. */
    private fun saveHistory() {
        historySave?.cancel()
        historySave = io.launch {
            kotlinx.coroutines.delay(2000)
            val snapshot = _history.value
            writeLock.withLock {
                val arr = JSONArray()
                snapshot.forEach { e -> arr.put(JSONArray().apply { put(e.trackId); put(e.at) }) }
                writeAtomic(historyFile, arr.toString())
            }
        }
    }

    private fun saveListening() {
        val snapshot = _listening.value
        io.launch {
            writeLock.withLock {
                val obj = JSONObject()
                snapshot.forEach { (k, v) -> obj.put(k, v) }
                writeAtomic(listeningFile, obj.toString())
            }
        }
    }

    private fun writeAtomic(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.writeText(text)
            tmp.delete()
        }
    }

    private fun readPlaylists(): List<Playlist> {
        if (!playlistsFile.exists()) return emptyList()
        val arr = JSONArray(playlistsFile.readText())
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

    private fun readHistory(): List<PlayEvent> {
        if (!historyFile.exists()) return emptyList()
        val arr = JSONArray(historyFile.readText())
        return (0 until arr.length()).map { i ->
            val e = arr.getJSONArray(i)
            PlayEvent(e.getLong(0), e.getLong(1))
        }
    }

    private fun readListening(): Map<String, Long> {
        if (!listeningFile.exists()) return emptyMap()
        val obj = JSONObject(listeningFile.readText())
        return obj.keys().asSequence().associateWith { obj.getLong(it) }
    }

    private companion object {
        const val MAX_HISTORY = 20_000
    }
}
