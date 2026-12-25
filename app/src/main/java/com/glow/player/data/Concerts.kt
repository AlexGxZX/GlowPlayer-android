package com.glow.player.data

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.glow.player.playback.VideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Концерт: видео, разложенное по главам на песни. */
data class Concert(
    val videoId: Long,
    val uri: String,
    val artist: String,
    val album: String,
    val fileName: String,
    val durationMs: Long,
    val addedAt: Long,
    val chapters: List<Chapter>,
)

/**
 * 2.4: концерт по главам → альбом медиатеки. Файл не копируется и не режется: каждая песня —
 * отрезок звука того же видео (как треки из .cue), поэтому играет в обычной очереди без картинки.
 */
object Concerts {
    /** Свои id: ниже диапазонов .cue из медиатеки и из папки (см. [Cue.expand]). */
    private const val BASE = 4_000_000_000_000_000L

    private val _list = MutableStateFlow<List<Concert>>(emptyList())
    val list: StateFlow<List<Concert>> = _list
    @Volatile private var loaded = false

    private fun file(context: Context) = File(context.filesDir, "concerts.json")

    @Synchronized
    fun load(context: Context): List<Concert> {
        if (!loaded) {
            _list.value = runCatching { parse(file(context).readText()) }.getOrDefault(emptyList())
            loaded = true
        }
        return _list.value
    }

    /** Песни всех концертов. Видео удалили — его песен в медиатеке тоже нет. */
    fun tracks(context: Context): List<Track> = load(context).filter { exists(context, it) }.flatMap(::tracksOf)

    /** Имя сверяем, потому что копию могли восстановить на другом телефоне: там под тем же номером чужое видео. */
    private fun exists(context: Context, c: Concert): Boolean = runCatching {
        context.contentResolver.query(Uri.parse(c.uri), arrayOf(MediaStore.Video.Media.DISPLAY_NAME), null, null, null)
            ?.use { it.moveToFirst() && it.getString(0) == c.fileName }
    }.getOrNull() == true

    fun of(v: VideoItem, chapters: List<Chapter>): Concert {
        // «Исполнитель - Концерт» в имени файла, как в setlistCue на ПК.
        val parts = v.title.split(Regex("\\s+[-–—]\\s+"))
        return Concert(
            videoId = v.id,
            uri = v.uri.toString(),
            artist = (if (parts.size > 1) parts[0] else v.title).trim(),
            album = (if (parts.size > 1) parts.drop(1).joinToString(" - ") else v.title).trim(),
            fileName = v.name.ifBlank { v.title },
            durationMs = v.durationMs,
            addedAt = System.currentTimeMillis() / 1000,
            chapters = chapters,
        )
    }

    fun tracksOf(c: Concert): List<Track> = c.chapters.mapIndexed { i, ch ->
        val start = if (i == 0) 0L else ch.startMs
        val end = c.chapters.getOrNull(i + 1)?.startMs ?: c.durationMs
        Track(
            id = trackId(c.videoId, i),
            uri = Uri.parse(c.uri),
            title = ch.title.ifBlank { "Песня ${i + 1}" },
            artist = c.artist,
            album = c.album,
            albumId = 0L,
            durationMs = (end - start).coerceAtLeast(0L),
            dateAdded = c.addedAt,
            folder = "Концерты",
            folderPath = "Glow/Концерты/${c.album}",
            trackNumber = i + 1,
            fileName = c.fileName,
            albumArtist = c.artist,
            clipStartMs = start,
            clipEndMs = if (i == c.chapters.lastIndex) 0L else end,
        )
    }

    fun trackId(videoId: Long, index: Int): Long = -(BASE + videoId * 1000 + index)

    @Synchronized
    fun put(context: Context, c: Concert) {
        load(context)
        save(context, _list.value.filterNot { it.videoId == c.videoId } + c)
    }

    @Synchronized
    fun remove(context: Context, videoId: Long) {
        load(context)
        save(context, _list.value.filterNot { it.videoId == videoId })
    }

    private fun save(context: Context, list: List<Concert>) {
        _list.value = list
        runCatching { file(context).writeText(encode(list)) }.onFailure { Diag.log("видео", "концерты: ${it.message}") }
    }

    fun encode(list: List<Concert>): String = JSONArray().apply {
        list.forEach { c ->
            put(
                JSONObject().put("video", c.videoId).put("uri", c.uri).put("artist", c.artist).put("album", c.album)
                    .put("file", c.fileName).put("dur", c.durationMs).put("added", c.addedAt)
                    .put("chapters", JSONArray().apply { c.chapters.forEach { put(JSONObject().put("t", it.startMs).put("n", it.title)) } }),
            )
        }
    }.toString()

    fun parse(text: String): List<Concert> {
        val a = JSONArray(text)
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val ch = o.optJSONArray("chapters") ?: return@mapNotNull null
            Concert(
                videoId = o.optLong("video"), uri = o.optString("uri"), artist = o.optString("artist"), album = o.optString("album"),
                fileName = o.optString("file"), durationMs = o.optLong("dur"), addedAt = o.optLong("added"),
                chapters = (0 until ch.length()).mapNotNull { k -> ch.optJSONObject(k)?.let { Chapter(it.optLong("t"), it.optString("n")) } },
            )
        }
    }
}
