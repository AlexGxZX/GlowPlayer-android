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
 * 2.0: если там не нашлось — открытые источники без ключей: тексты lyrics.ovh,
 * обложки iTunes Search и Deezer (выключаются в настройках: «Доп. источники»).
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

    /** Чистим «(Remastered 2011)», «[Live]», «feat. …» — открытые базы ищут по простому названию. */
    private fun simple(s: String) = s.replace(Regex("""\s*[\(\[][^\)\]]*[\)\]]"""), "")
        .replace(Regex("""\s+(feat\.?|ft\.?|featuring)\s.*$""", RegexOption.IGNORE_CASE), "").trim()

    private fun firstArtist(s: String) = s.split(Regex("""\s*(,|&|;| x | feat\.? | ft\.? )\s*""", RegexOption.IGNORE_CASE)).first().trim()

    /** Текст из всех источников по очереди: LRCLIB (точно → поиск → упрощённо), затем lyrics.ovh. */
    suspend fun lyrics(track: Track, more: Boolean = true): String? = withContext(Dispatchers.IO) {
        lrclib(track) ?: lrclib(track.copy(title = simple(track.title), artist = firstArtist(track.artist), album = ""))
            ?: if (more) ovh(track) else null
    }

    /** lyrics.ovh: только обычный текст (без времени), зато большая база. */
    private fun ovh(track: Track): String? = runCatching {
        val a = firstArtist(track.artist).ifBlank { return@runCatching null }
        val t = simple(track.title).ifBlank { return@runCatching null }
        val json = getText("https://api.lyrics.ovh/v1/${enc(a).replace("+", "%20")}/${enc(t).replace("+", "%20")}") ?: return@runCatching null
        JSONObject(json).optString("lyrics").replace("\r\n", "\n").trim().takeIf { it.length > 20 }
    }.getOrNull()

    /** Синхронизированный текст, если есть, иначе обычный. null — не нашлось. */
    private suspend fun lrclib(track: Track): String? = withContext(Dispatchers.IO) {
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

    /** Обложка из всех источников: Cover Art Archive, затем iTunes и Deezer. */
    suspend fun cover(cacheDir: File, track: Track, more: Boolean = true): File? = withContext(Dispatchers.IO) {
        caa(cacheDir, track) ?: if (more) (itunes(cacheDir, track) ?: deezer(cacheDir, track)) else null
    }

    private fun download(cacheDir: File, url: String): File? {
        val c = open(url).apply { setRequestProperty("Accept", "image/*") }
        try {
            if (c.responseCode !in 200..299) return null
            val out = File(cacheDir, "online-cover.jpg")
            c.inputStream.use { input -> out.outputStream().use { input.copyTo(it) } }
            return out.takeIf { it.length() > 1000 }
        } finally { c.disconnect() }
    }

    private fun same(a: String, b: String) = simple(a).lowercase().let { x -> simple(b).lowercase().let { y -> x.isNotBlank() && (x.contains(y) || y.contains(x)) } }

    /** iTunes Search API (открытый, без ключа): обложка 600×600. */
    private fun itunes(cacheDir: File, track: Track): File? = runCatching {
        val artist = firstArtist(track.albumArtist.ifBlank { track.artist })
        val album = simple(track.album)
        val term = if (album.isNotBlank()) "$artist $album" else "$artist ${simple(track.title)}"
        val entity = if (album.isNotBlank()) "album" else "song"
        val res = JSONObject(getText("https://itunes.apple.com/search?term=${enc(term)}&entity=$entity&limit=8") ?: return@runCatching null).optJSONArray("results") ?: return@runCatching null
        val items = (0 until res.length()).map { res.getJSONObject(it) }
        val best = items.firstOrNull { same(it.optString("artistName"), artist) && (album.isBlank() || same(it.optString("collectionName"), album)) }
            ?: return@runCatching null
        val url = best.optString("artworkUrl100").takeIf { it.isNotBlank() }?.replace("100x100bb", "600x600bb") ?: return@runCatching null
        download(cacheDir, url)
    }.getOrNull()

    /** Deezer API (открытый, без ключа): cover_xl 1000×1000. */
    private fun deezer(cacheDir: File, track: Track): File? = runCatching {
        val artist = firstArtist(track.albumArtist.ifBlank { track.artist })
        val album = simple(track.album)
        val q = if (album.isNotBlank()) "artist:\"$artist\" album:\"$album\"" else "artist:\"$artist\" track:\"${simple(track.title)}\""
        val path = if (album.isNotBlank()) "album" else "track"
        val data = JSONObject(getText("https://api.deezer.com/search/$path?q=${enc(q)}&limit=8") ?: return@runCatching null).optJSONArray("data") ?: return@runCatching null
        val items = (0 until data.length()).map { data.getJSONObject(it) }
        val best = items.firstOrNull { o ->
            val a = o.optJSONObject("artist")?.optString("name").orEmpty()
            val t = if (path == "album") o.optString("title") else o.optJSONObject("album")?.optString("title").orEmpty()
            same(a, artist) && (album.isBlank() || same(t, album))
        } ?: return@runCatching null
        val url = (if (path == "album") best.optString("cover_xl") else best.optJSONObject("album")?.optString("cover_xl")).orEmpty()
        if (url.isBlank()) null else download(cacheDir, url)
    }.getOrNull()

    /** Обложка альбома: MusicBrainz → Cover Art Archive. Возвращает файл во временной папке. */
    private fun caa(cacheDir: File, track: Track): File? {
        return runCatching {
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
