package com.glow.player.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Разовые онлайн-загрузки по просьбе пользователя: текст с LRCLIB и обложка
 * из Cover Art Archive. Результат сохраняется на устройстве — потом интернет не нужен.
 */
object Online {
    private const val UA = "Glow/1.3 (Android music player; https://lrclib.net)"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Accept", "application/json")
        }

    private fun getText(url: String): String? {
        val c = open(url)
        return try {
            if (c.responseCode !in 200..299) null else c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    /** Синхронизированный текст, если есть, иначе обычный. null — не нашлось. */
    suspend fun lyrics(track: Track): String? = withContext(Dispatchers.IO) {
        val secs = track.durationMs / 1000
        fun pick(o: JSONObject): String? =
            o.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                ?: o.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
        // 1. Точный запрос по названию, исполнителю, альбому и длительности.
        val exact = runCatching {
            getText(
                "https://lrclib.net/api/get?artist_name=${enc(track.artist)}&track_name=${enc(track.title)}" +
                    "&album_name=${enc(track.album)}&duration=$secs",
            )?.let { pick(JSONObject(it)) }
        }.getOrNull()
        if (exact != null) return@withContext exact
        // 2. Поиск — берём вариант с ближайшей длительностью.
        runCatching {
            val arr = JSONArray(getText("https://lrclib.net/api/search?track_name=${enc(track.title)}&artist_name=${enc(track.artist)}") ?: return@runCatching null)
            (0 until arr.length()).map { arr.getJSONObject(it) }
                .filter { secs <= 0 || kotlin.math.abs(it.optDouble("duration", 0.0) - secs) < 4 }
                .sortedByDescending { it.optString("syncedLyrics").isNotBlank() && it.optString("syncedLyrics") != "null" }
                .firstNotNullOfOrNull(::pick)
        }.getOrNull()
    }

    /** Обложка альбома: MusicBrainz → Cover Art Archive. Возвращает файл во временной папке. */
    suspend fun cover(cacheDir: File, track: Track): File? = withContext(Dispatchers.IO) {
        runCatching {
            val artist = track.albumArtist.ifBlank { track.artist }
            val album = track.album.ifBlank { track.title }
            val q = "release:\"${album.replace("\"", "")}\" AND artist:\"${artist.replace("\"", "")}\""
            val json = JSONObject(getText("https://musicbrainz.org/ws/2/release/?query=${enc(q)}&fmt=json&limit=6") ?: return@runCatching null)
            val releases = json.optJSONArray("releases") ?: return@runCatching null
            for (i in 0 until releases.length()) {
                val id = releases.getJSONObject(i).optString("id")
                if (id.isBlank()) continue
                val c = open("https://coverartarchive.org/release/$id/front-500").apply { setRequestProperty("Accept", "image/*") }
                try {
                    if (c.responseCode in 200..299) {
                        val out = File(cacheDir, "online-cover.jpg")
                        c.inputStream.use { input -> out.outputStream().use { input.copyTo(it) } }
                        if (out.length() > 1000) return@runCatching out
                    }
                } finally { c.disconnect() }
            }
            null
        }.getOrNull()
    }
}
