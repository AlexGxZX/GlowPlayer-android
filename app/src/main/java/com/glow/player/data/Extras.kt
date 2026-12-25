package com.glow.player.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Позиции и закладки для длинных треков (подкасты, аудиокниги, миксы):
 * трек длиннее 20 минут продолжается с того места, где остановился.
 */
class PositionStore(context: Context) {
    private val resumeFile = File(context.filesDir, "positions.json")
    private val bookmarksFile = File(context.filesDir, "bookmarks.json")

    private val _resume = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val resume: StateFlow<Map<Long, Long>> = _resume

    private val _bookmarks = MutableStateFlow<Map<Long, List<Long>>>(emptyMap())
    val bookmarks: StateFlow<Map<Long, List<Long>>> = _bookmarks

    suspend fun load() = withContext(Dispatchers.IO) {
        _resume.value = SafeFile.read(resumeFile) { text ->
            val o = JSONObject(text)
            o.keys().asSequence().mapNotNull { k -> k.toLongOrNull()?.let { it to o.getLong(k) } }.toMap()
        } ?: emptyMap()
        _bookmarks.value = SafeFile.read(bookmarksFile) { text ->
            val o = JSONObject(text)
            o.keys().asSequence().mapNotNull { k ->
                val id = k.toLongOrNull() ?: return@mapNotNull null
                val a = o.getJSONArray(k)
                id to (0 until a.length()).map { a.getLong(it) }
            }.toMap()
        } ?: emptyMap()
    }

    fun setResume(trackId: Long, ms: Long?) {
        val next = _resume.value.toMutableMap()
        if (ms == null) next.remove(trackId) else next[trackId] = ms
        // Храним последние 200 длинных треков.
        if (next.size > 200) next.keys.take(next.size - 200).forEach { next.remove(it) }
        _resume.value = next
    }

    suspend fun flushResume() = withContext(Dispatchers.IO) {
        val o = JSONObject()
        _resume.value.forEach { (k, v) -> o.put(k.toString(), v) }
        runCatching { SafeFile.write(resumeFile, o.toString()) }
    }

    suspend fun addBookmark(trackId: Long, ms: Long) {
        val list = (_bookmarks.value[trackId].orEmpty() + ms).distinct().sorted()
        _bookmarks.value = _bookmarks.value + (trackId to list)
        saveBookmarks()
    }

    suspend fun removeBookmark(trackId: Long, ms: Long) {
        val list = _bookmarks.value[trackId].orEmpty() - ms
        _bookmarks.value = if (list.isEmpty()) _bookmarks.value - trackId else _bookmarks.value + (trackId to list)
        saveBookmarks()
    }

    private suspend fun saveBookmarks() = withContext(Dispatchers.IO) {
        val o = JSONObject()
        _bookmarks.value.forEach { (k, v) -> o.put(k.toString(), JSONArray(v)) }
        runCatching { SafeFile.write(bookmarksFile, o.toString()) }
    }
}

/** Профили оформления: сохранить текущий вид под именем и вернуть одним нажатием. */
class AppearanceProfiles(context: Context) {
    private val file = File(context.filesDir, "appearance_profiles.json")
    private val _names = MutableStateFlow<List<String>>(emptyList())
    val names: StateFlow<List<String>> = _names
    private var data = JSONObject()

    suspend fun load() = withContext(Dispatchers.IO) {
        data = SafeFile.read(file) { JSONObject(it) } ?: JSONObject()
        _names.value = data.keys().asSequence().toList()
    }

    suspend fun save(name: String, s: AppSettings) = withContext(Dispatchers.IO) {
        data.put(name, encode(s))
        SafeFile.write(file, data.toString())
        _names.value = data.keys().asSequence().toList()
    }

    suspend fun delete(name: String) = withContext(Dispatchers.IO) {
        data.remove(name)
        SafeFile.write(file, data.toString())
        _names.value = data.keys().asSequence().toList()
    }

    fun applyTo(name: String, s: AppSettings): AppSettings {
        val o = data.optJSONObject(name) ?: return s
        return decode(o, s)
    }

    private fun encode(s: AppSettings) = JSONObject().apply {
        put("style", s.style.name); put("accentMode", s.accentMode.name); put("customAccent", s.customAccent)
        put("glow", s.glow.toDouble()); put("animations", s.animations)
        put("particles", s.particles); put("particleIntensity", s.particleIntensity.toDouble()); put("particleShape", s.particleShape.name)
        put("coverStyle", s.coverStyle.name); put("coverScale", s.coverScale.toDouble()); put("progressStyle", s.progressStyle.name)
        put("coverMotion", s.coverMotion.name); put("backdrop", s.backdrop.name); put("minimal", s.minimalMode)
        put("bottomNav", s.bottomNav); put("showAlbum", s.showAlbum); put("showFavorite", s.showFavorite)
        put("showShuffleRepeat", s.showShuffleRepeat); put("showQueue", s.showQueueButton)
        put("font", s.font.name); put("glassBlur", s.glassBlur); put("glassLevel", s.glassLevel.name)
        put("albumLayout", s.albumLayout.name); put("trackDensity", s.trackDensity.name); put("artistCircles", s.artistCircles)
        put("navTabs", s.navTabs.joinToString(",")); put("oneHand", s.oneHand)
    }

    private inline fun <reified E : Enum<E>> JSONObject.enum(key: String, default: E): E =
        optString(key).let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default

    private fun decode(o: JSONObject, s: AppSettings) = s.copy(
        style = o.enum("style", s.style),
        accentMode = o.enum("accentMode", s.accentMode),
        customAccent = o.optInt("customAccent", s.customAccent),
        glow = o.optDouble("glow", s.glow.toDouble()).toFloat(),
        animations = o.optBoolean("animations", s.animations),
        particles = o.optBoolean("particles", s.particles),
        particleIntensity = o.optDouble("particleIntensity", s.particleIntensity.toDouble()).toFloat(),
        particleShape = o.enum("particleShape", s.particleShape),
        coverStyle = o.enum("coverStyle", s.coverStyle),
        coverScale = o.optDouble("coverScale", s.coverScale.toDouble()).toFloat(),
        progressStyle = o.enum("progressStyle", s.progressStyle),
        coverMotion = o.enum("coverMotion", s.coverMotion),
        backdrop = o.enum("backdrop", s.backdrop),
        minimalMode = o.optBoolean("minimal", s.minimalMode),
        bottomNav = o.optBoolean("bottomNav", s.bottomNav),
        showAlbum = o.optBoolean("showAlbum", s.showAlbum),
        showFavorite = o.optBoolean("showFavorite", s.showFavorite),
        showShuffleRepeat = o.optBoolean("showShuffleRepeat", s.showShuffleRepeat),
        showQueueButton = o.optBoolean("showQueue", s.showQueueButton),
        font = o.enum("font", s.font),
        glassBlur = o.optBoolean("glassBlur", s.glassBlur),
        glassLevel = o.enum("glassLevel", s.glassLevel),
        albumLayout = o.enum("albumLayout", s.albumLayout),
        trackDensity = o.enum("trackDensity", s.trackDensity),
        artistCircles = o.optBoolean("artistCircles", s.artistCircles),
        navTabs = o.optString("navTabs").split(',').filter { it.isNotBlank() }.ifEmpty { s.navTabs },
        oneHand = o.optBoolean("oneHand", s.oneHand),
    )
}


/** Личные оценки треков: 1–5 звёзд. 0 — без оценки. */
class RatingStore(context: Context) {
    private val file = File(context.filesDir, "ratings.json")
    private val _ratings = MutableStateFlow<Map<Long, Int>>(emptyMap())
    val ratings: StateFlow<Map<Long, Int>> = _ratings

    suspend fun load() = withContext(Dispatchers.IO) {
        _ratings.value = SafeFile.read(file) { text ->
            val o = JSONObject(text)
            o.keys().asSequence().mapNotNull { k -> k.toLongOrNull()?.let { it to o.getInt(k) } }.toMap()
        } ?: emptyMap()
        saver.ready.complete(Unit)
    }

    /** Ждём, пока прочитается сохранённое: оценка раньше этого затёрла бы остальные. */
    suspend fun ready() = saver.ready.await()

    suspend fun set(trackId: Long, stars: Int) {
        ready()
        _ratings.update { if (stars <= 0) it - trackId else it + (trackId to stars.coerceIn(1, 5)) }
        saver.request()
    }

    /** Перенос оценки на новый файл (безопасное обновление библиотеки). */
    suspend fun remap(old: Long, new: Long) {
        ready()
        val v = _ratings.value[old] ?: return
        _ratings.update { (it - old) + (new to v) }
        saver.request()
    }

    suspend fun remove(id: Long) {
        ready()
        if (id !in _ratings.value) return
        _ratings.update { it - id }
        saver.request()
    }

    private val saver = Saver(file) {
        JSONObject().apply { _ratings.value.forEach { (k, v) -> put(k.toString(), v) } }.toString()
    }
}


/** Что Glow знал о треке — чтобы найти его, если файл переедет. */
data class KnownTrack(val id: Long, val title: String, val artist: String, val album: String, val durationMs: Long, val fileName: String)

/** Пропавший трек: на него ссылаются плейлисты, история или оценки, а файла больше нет. */
data class MissingTrack(val known: KnownTrack, val uses: String, val candidate: Track?)

class KnownTracks(context: Context) {
    private val file = File(context.filesDir, "known_tracks.json")
    private val ignoredFile = File(context.filesDir, "missing_ignored.json")
    private var map: Map<Long, KnownTrack> = emptyMap()
    var ignored: Set<Long> = emptySet()
        private set

    suspend fun load() = withContext(Dispatchers.IO) {
        map = SafeFile.read(file) { text ->
            val o = JSONObject(text)
            o.keys().asSequence().mapNotNull { k ->
                val id = k.toLongOrNull() ?: return@mapNotNull null
                val e = o.getJSONObject(k)
                id to KnownTrack(id, e.optString("t"), e.optString("a"), e.optString("al"), e.optLong("d"), e.optString("f"))
            }.toMap()
        } ?: emptyMap()
        ignored = SafeFile.read(ignoredFile) { text ->
            val a = JSONArray(text)
            (0 until a.length()).map { a.getLong(it) }.toSet()
        } ?: emptySet()
    }

    operator fun get(id: Long) = map[id]

    /** Запоминаем текущие треки, старые записи не стираем — по ним и ищем пропавшие. */
    suspend fun remember(tracks: List<Track>) = withContext(Dispatchers.IO) {
        val next = map.toMutableMap()
        tracks.forEach { t -> next[t.id] = KnownTrack(t.id, t.title, t.artist, t.album, t.durationMs, t.fileName) }
        map = next
        val o = JSONObject()
        next.values.forEach { k ->
            o.put(k.id.toString(), JSONObject().apply { put("t", k.title); put("a", k.artist); put("al", k.album); put("d", k.durationMs); put("f", k.fileName) })
        }
        runCatching { SafeFile.write(file, o.toString()) }
    }

    suspend fun ignore(id: Long) = withContext(Dispatchers.IO) {
        ignored = ignored + id
        runCatching { SafeFile.write(ignoredFile, JSONArray(ignored.toList()).toString()) }
    }

    suspend fun drop(id: Long) = withContext(Dispatchers.IO) {
        map = map - id
    }

    companion object {
        private fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

        /** Где трек теперь: то же название и исполнитель, длительность почти та же. */
        fun findCandidate(k: KnownTrack, current: List<Track>, taken: Set<Long>): Track? {
            val title = norm(k.title)
            val artist = norm(k.artist)
            val pool = current.filter { it.id !in taken && norm(it.title) == title }
            return pool.firstOrNull { norm(it.artist) == artist && kotlin.math.abs(it.durationMs - k.durationMs) <= 3000 }
                ?: pool.firstOrNull { kotlin.math.abs(it.durationMs - k.durationMs) <= 1500 }
                ?: current.firstOrNull { k.fileName.isNotBlank() && it.fileName == k.fileName && it.id !in taken }
        }
    }
}
