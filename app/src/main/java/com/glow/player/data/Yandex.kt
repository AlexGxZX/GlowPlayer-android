package com.glow.player.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 2.2: Яндекс Музыка — онлайн-дополнение, включается кнопкой (перенос с ПК 1.29, yandex.rs).
 *
 * API неофициальный (тот же, что у приложений Яндекса) и может измениться без предупреждения.
 * Вход — OAuth Device Flow: Glow показывает код, пользователь подтверждает его на ya.ru/device.
 * Токен лежит только в личной папке приложения (yandex.json). Музыка на диск не сохраняется:
 * ExoPlayer играет её потоком по ссылке (адрес `ym://track/<id>` подменяется при открытии,
 * см. [streamUrl]). Берём только незашифрованные файлы (transport raw).
 */
object Yandex {
    private const val API = "https://api.music.yandex.net"
    private const val OAUTH = "https://oauth.yandex.ru"
    // Публичные данные OAuth-клиента приложения Яндекс Музыки для Android (Device Flow).
    private const val CLIENT_ID = "23cabbbdc6cd418abb4b39c32c41195d"
    private const val CLIENT_SECRET = "53bc75238f0c4d08a118e51fe9203300"
    private const val APP_CLIENT = "YandexMusicAndroid/24023621"
    // Подпись get-file-info: ключ привязан к заголовку настольного клиента.
    private const val FILE_SIGN_KEY = "kzqU4XhfCaY6B6JTHODeq5"
    private const val FILE_CLIENT = "YandexMusicDesktopAppWindows/5.95.0"
    private const val MP3_SALT = "XGRlBW9FXlekgbPrRHuSiA"

    /** Треки Яндекса в Glow: id = YM_BASE + id трека в Яндексе (не пересекается с MediaStore и CUE). */
    const val YM_BASE = 1L shl 52
    const val SCHEME = "ym"
    const val FOLDER = "Яндекс Музыка"
    private const val STORE_MAX = 3000

    fun isYm(id: Long) = id >= YM_BASE
    fun isYmId(id: String) = id.toLongOrNull()?.let(::isYm) == true
    fun isYm(t: Track) = isYm(t.id)

    data class Status(val on: Boolean, val login: String = "", val name: String = "", val plus: Boolean = false)
    data class DeviceCode(val deviceCode: String, val userCode: String, val url: String, val expiresIn: Int, val interval: Int)
    data class Playlist(val uid: Long, val kind: Long, val title: String, val count: Int, val cover: String?) {
        val key get() = "$uid:$kind"
    }
    data class WaveBatch(val session: String, val batch: String, val tracks: List<Track>)

    private data class Auth(val token: String, val uid: Long = 0, val login: String = "", val name: String = "", val plus: Boolean = false)

    private var dir: File? = null
    @Volatile private var auth: Auth? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _status = MutableStateFlow<Status?>(null)
    val status: StateFlow<Status?> = _status
    val signedIn get() = auth != null

    /** Качество: lossless, hq или nq. */
    @Volatile var quality: String = "hq"

    /** Известные треки Яндекса (из лайков, плейлистов, волны): по ним очередь и история находят трек после перезапуска. */
    private val known = java.util.Collections.synchronizedMap(LinkedHashMap<String, Track>())
    private val _version = MutableStateFlow(0)
    /** Меняется, когда добавились треки — ViewModel заново склеивает свой byId. */
    val version: StateFlow<Int> = _version

    /** Лайки, которые Glow знает в Яндексе (id в Glow): от них считается, что лайкнули/убрали в Glow. */
    @Volatile var likedBase: Set<String> = emptySet()
        private set

    @Synchronized
    fun init(context: Context) {
        if (dir != null) return
        val d = context.applicationContext.filesDir
        dir = d
        auth = runCatching {
            val o = JSONObject(File(d, "yandex.json").readText())
            Auth(o.getString("token"), o.optLong("uid"), o.optString("login"), o.optString("name"), o.optBoolean("plus"))
        }.getOrNull()?.takeIf { it.token.isNotBlank() }
        _status.value = statusOf(auth)
        runCatching {
            val o = JSONObject(File(d, "yandex_tracks.json").readText())
            val arr = o.optJSONArray("tracks") ?: JSONArray()
            for (i in 0 until arr.length()) trackFromJson(arr.getJSONObject(i))?.let { known[it.id.toString()] = it }
            val l = o.optJSONArray("liked") ?: JSONArray()
            likedBase = (0 until l.length()).map { l.getString(it) }.toSet()
        }
    }

    fun knownTracks(): Map<String, Track> = synchronized(known) { HashMap(known) }

    private fun statusOf(a: Auth?) = if (a == null) Status(false) else Status(true, a.login, a.name, a.plus)

    private fun saveAuth(a: Auth?) {
        val f = File(dir ?: return, "yandex.json")
        if (a == null) f.delete()
        else f.writeText(JSONObject().put("token", a.token).put("uid", a.uid).put("login", a.login).put("name", a.name).put("plus", a.plus).toString())
    }

    private var saveJob: Job? = null
    private fun saveStore() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(1500)
            val d = dir ?: return@launch
            val arr = JSONArray()
            synchronized(known) { known.values.forEach { arr.put(trackToJson(it)) } }
            val o = JSONObject().put("tracks", arr).put("liked", JSONArray(likedBase.toList()))
            runCatching {
                val tmp = File(d, "yandex_tracks.tmp")
                tmp.writeText(o.toString())
                tmp.renameTo(File(d, "yandex_tracks.json"))
            }
        }
    }

    fun setLikedBase(ids: Set<String>) {
        likedBase = ids
        saveStore()
    }

    private fun register(list: List<Track>): List<Track> {
        if (list.isEmpty()) return list
        synchronized(known) {
            list.forEach { known.remove(it.id.toString()); known[it.id.toString()] = it }
            val extra = known.size - STORE_MAX
            if (extra > 0) known.keys.take(extra).forEach { known.remove(it) }
        }
        _version.value = _version.value + 1
        saveStore()
        return list
    }

    // ---------- HTTP ----------

    private class Http(val code: Int, val body: String)

    private fun open(url: String, method: String = "GET", headers: Map<String, String> = emptyMap(), body: String? = null, json: Boolean = false): Http {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 20000
        c.requestMethod = method
        c.setRequestProperty("User-Agent", "Glow")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        try {
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", if (json) "application/json" else "application/x-www-form-urlencoded")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return Http(code, text)
        } finally {
            c.disconnect()
        }
    }

    private fun form(vararg p: Pair<String, String>) = p.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Запрос к API: ответ — поле `result`. */
    private fun call(path: String, method: String = "GET", body: String? = null, json: Boolean = false, client: String = APP_CLIENT): Any {
        val a = auth ?: throw IOException("Войди в Яндекс Музыку")
        val r = try {
            open(
                if (path.startsWith("http")) path else API + path, method,
                mapOf("Authorization" to "OAuth ${a.token}", "Accept-Language" to "ru", "X-Yandex-Music-Client" to client),
                body, json,
            )
        } catch (e: IOException) {
            throw IOException("Нет связи с Яндекс Музыкой: ${e.message}")
        }
        if (r.code == 401 || r.code == 403) throw IOException("Яндекс не принял вход — войди заново")
        if (r.code !in 200..299) throw IOException("Яндекс Музыка: ошибка ${r.code} ${r.body.take(160)}")
        val v = JSONObject(r.body)
        return v.opt("result") ?: v
    }

    private fun obj(v: Any) = v as? JSONObject ?: JSONObject()
    private fun arr(v: Any?) = v as? JSONArray ?: JSONArray()

    // ---------- Вход ----------

    fun loginStart(): DeviceCode {
        val dev = "glow" + md5(System.nanoTime().toString()).take(12)
        val r = try {
            open("$OAUTH/device/code", "POST", body = form("client_id" to CLIENT_ID, "device_id" to dev, "device_name" to "Glow Android"))
        } catch (e: IOException) {
            throw IOException("Не удалось начать вход: ${e.message}")
        }
        val v = runCatching { JSONObject(r.body) }.getOrElse { JSONObject() }
        val code = v.optString("user_code")
        if (code.isBlank()) throw IOException("Яндекс не выдал код входа (${r.code})")
        return DeviceCode(
            v.optString("device_code"), code,
            v.optString("verification_url").ifBlank { "https://ya.ru/device" },
            v.optInt("expires_in", 300), v.optInt("interval", 5).coerceAtLeast(2),
        )
    }

    /** null — пользователь ещё не подтвердил код. */
    fun loginPoll(deviceCode: String): Status? {
        val r = try {
            open(
                "$OAUTH/token", "POST",
                body = form("grant_type" to "device_code", "code" to deviceCode, "client_id" to CLIENT_ID, "client_secret" to CLIENT_SECRET),
            )
        } catch (e: IOException) {
            throw IOException("Нет связи с Яндексом: ${e.message}")
        }
        val v = runCatching { JSONObject(r.body) }.getOrElse { JSONObject() }
        if (r.code !in 200..299) {
            return when (val err = v.optString("error")) {
                "authorization_pending", "slow_down" -> null
                "expired_token" -> throw IOException("Код устарел — начни вход заново")
                "access_denied" -> throw IOException("Вход отменён")
                else -> throw IOException("Вход не удался: $err")
            }
        }
        val token = v.optString("access_token")
        if (token.isBlank()) return null
        auth = Auth(token)
        return try {
            statusOf(refreshAccount()).also { _status.value = it }
        } catch (e: IOException) {
            auth = null
            throw e
        }
    }

    private fun refreshAccount(): Auth {
        val v = obj(call("/account/status"))
        val acc = v.optJSONObject("account") ?: JSONObject()
        val a = (auth ?: throw IOException("Войди в Яндекс Музыку")).copy(
            uid = acc.optLong("uid"),
            login = acc.optString("login"),
            name = acc.optString("displayName").ifBlank { acc.optString("fullName") },
            plus = v.optJSONObject("plus")?.optBoolean("hasPlus") == true,
        )
        if (a.uid == 0L) throw IOException("Яндекс не прислал данные аккаунта")
        auth = a
        saveAuth(a)
        return a
    }

    fun logout() {
        auth = null
        saveAuth(null)
        likedBase = emptySet()
        saveStore()
        urls.clear()
        _status.value = Status(false)
    }

    // ---------- Треки, лайки, плейлисты ----------

    private fun idStr(v: Any?): String? = when (v) {
        is Number -> v.toLong().toString()
        is String -> v.takeIf { it.isNotBlank() }
        else -> null
    }

    private fun toTrack(t: JSONObject?): Track? {
        t ?: return null
        val id = idStr(t.opt("id"))?.toLongOrNull() ?: return null
        if (t.has("available") && !t.optBoolean("available", true)) return null
        val album = t.optJSONArray("albums")?.optJSONObject(0) ?: JSONObject()
        val albumId = idStr(album.opt("id")).orEmpty()
        val artists = names(t.optJSONArray("artists"))
        var title = t.optString("title")
        t.optString("version").takeIf { it.isNotBlank() && it != "null" }?.let { title = "$title ($it)" }
        val cover = t.optString("coverUri").ifBlank { album.optString("coverUri") }
        val pos = album.optJSONObject("trackPosition")
        val uri = Uri.Builder().scheme(SCHEME).authority("track").appendPath(id.toString())
            .appendQueryParameter("a", albumId).appendQueryParameter("c", cover).build()
        return Track(
            id = YM_BASE + id,
            uri = uri,
            title = title,
            artist = artists,
            album = album.optString("title"),
            albumId = 0L,
            durationMs = t.optLong("durationMs"),
            dateAdded = 0L,
            folder = FOLDER,
            folderPath = FOLDER,
            genre = album.optString("genre"),
            mime = "yandex",
            trackNumber = (pos?.optInt("volume") ?: 0).coerceAtLeast(0) * 1000 + (pos?.optInt("index") ?: 0),
            year = album.optInt("year"),
            albumArtist = names(album.optJSONArray("artists")),
        )
    }

    private fun names(a: JSONArray?): String =
        if (a == null) "" else (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name")?.takeIf { s -> s.isNotBlank() } }.joinToString(", ")

    private fun trackToJson(t: Track) = JSONObject()
        .put("id", t.id).put("u", t.uri.toString()).put("t", t.title).put("ar", t.artist).put("al", t.album)
        .put("d", t.durationMs).put("g", t.genre).put("n", t.trackNumber).put("y", t.year).put("aa", t.albumArtist)

    private fun trackFromJson(o: JSONObject): Track? {
        val id = o.optLong("id").takeIf { isYm(it) } ?: return null
        return Track(
            id = id, uri = Uri.parse(o.optString("u")), title = o.optString("t"), artist = o.optString("ar"),
            album = o.optString("al"), albumId = 0L, durationMs = o.optLong("d"), dateAdded = 0L,
            folder = FOLDER, folderPath = FOLDER, genre = o.optString("g"), mime = "yandex",
            trackNumber = o.optInt("n"), year = o.optInt("y"), albumArtist = o.optString("aa"),
        )
    }

    /** id трека в Яндексе и «id:альбом» (так Яндекс называет трек в лайках и волне). */
    fun ymId(t: Track): String = (t.id - YM_BASE).toString()
    fun ymFullId(t: Track): String {
        val a = t.uri.getQueryParameter("a").orEmpty()
        return if (a.isBlank()) ymId(t) else "${ymId(t)}:$a"
    }

    /** Адрес обложки нужного размера. */
    fun coverUrl(t: Track, size: Int = 400): String? {
        val c = t.uri.getQueryParameter("c").orEmpty()
        if (c.isBlank()) return null
        val s = when {
            size <= 100 -> 100
            size <= 200 -> 200
            size <= 400 -> 400
            else -> 800
        }
        return "https://" + c.replace("%%", "${s}x$s")
    }

    private fun tracksByIds(ids: List<String>): List<Track> {
        val out = ArrayList<Track>()
        ids.chunked(200).forEach { part ->
            val v = arr(call("/tracks", "POST", form("track-ids" to part.joinToString(","), "with-positions" to "true")))
            for (i in 0 until v.length()) toTrack(v.optJSONObject(i))?.let(out::add)
        }
        return out
    }

    private fun idOf(o: JSONObject?): String? {
        o ?: return null
        val id = idStr(o.opt("id")) ?: return null
        val a = idStr(o.opt("albumId"))
        return if (a != null) "$id:$a" else id
    }

    fun likes(): List<Track> {
        val uid = auth?.uid ?: throw IOException("Войди в Яндекс Музыку")
        val v = obj(call("/users/$uid/likes/tracks"))
        val a = v.optJSONObject("library")?.optJSONArray("tracks") ?: JSONArray()
        val ids = (0 until a.length()).mapNotNull { idOf(a.optJSONObject(it)) }
        return register(tracksByIds(ids))
    }

    fun playlists(): List<Playlist> {
        val uid = auth?.uid ?: throw IOException("Войди в Яндекс Музыку")
        val v = arr(call("/users/$uid/playlists/list"))
        return (0 until v.length()).mapNotNull { i ->
            val p = v.optJSONObject(i) ?: return@mapNotNull null
            val c = p.optJSONObject("cover")
            val cover = c?.optString("uri")?.takeIf { it.isNotBlank() }
                ?: c?.optJSONArray("itemsUri")?.optString(0)?.takeIf { it.isNotBlank() }
                ?: p.optString("ogImage").takeIf { it.isNotBlank() }
            Playlist(
                uid = p.optJSONObject("owner")?.optLong("uid")?.takeIf { it > 0 } ?: uid,
                kind = p.optLong("kind"),
                title = p.optString("title"),
                count = p.optInt("trackCount"),
                cover = cover?.let { "https://" + it.replace("%%", "400x400") },
            )
        }
    }

    fun playlist(uid: Long, kind: Long): List<Track> {
        val v = obj(call("/users/$uid/playlists/$kind?rich-tracks=true"))
        val items = v.optJSONArray("tracks") ?: JSONArray()
        val out = ArrayList<Track>()
        val missing = ArrayList<String>()
        for (i in 0 until items.length()) {
            val it = items.optJSONObject(i) ?: continue
            val tr = it.optJSONObject("track")
            if (tr != null) toTrack(tr)?.let(out::add) else idOf(it)?.let(missing::add)
        }
        if (missing.isNotEmpty()) out += tracksByIds(missing)
        return register(out)
    }

    /** Лайк в аккаунте Яндекса. `ids` — id треков в Glow. */
    fun like(ids: Collection<String>, on: Boolean) {
        if (ids.isEmpty()) return
        val uid = auth?.uid ?: throw IOException("Войди в Яндекс Музыку")
        val ym = ids.mapNotNull { it.toLongOrNull()?.takeIf(::isYm)?.minus(YM_BASE)?.toString() }
        if (on) call("/users/$uid/likes/tracks/add-multiple", "POST", form("track-ids" to ym.joinToString(",")))
        else call("/users/$uid/likes/tracks/remove", "POST", form("track-ids" to ym.joinToString(",")))
    }

    // ---------- «Моя волна» ----------

    private fun waveBatch(v: JSONObject, session: String?): WaveBatch {
        val seq = v.optJSONArray("sequence") ?: JSONArray()
        val tracks = (0 until seq.length()).mapNotNull { toTrack(seq.optJSONObject(it)?.optJSONObject("track")) }
        return WaveBatch(
            v.optString("radioSessionId").ifBlank { session.orEmpty() },
            v.optString("batchId"),
            register(tracks),
        )
    }

    /** Новая волна. seed по умолчанию — «Моя волна»; «track:<id>» — волна по треку. */
    fun waveStart(seed: String = "user:onyourwave"): WaveBatch {
        val body = JSONObject().put("seeds", JSONArray().put(seed)).put("includeTracksInResponse", true)
        return waveBatch(obj(call("/rotor/session/new", "POST", body.toString(), json = true)), null)
    }

    fun waveMore(session: String, queue: List<String>): WaveBatch {
        val body = JSONObject().put("queue", JSONArray(queue))
        return waveBatch(obj(call("/rotor/session/$session/tracks", "POST", body.toString(), json = true)), session)
    }

    /** Отзыв волне: radioStarted, trackStarted, trackFinished, skip, like, unlike. */
    fun waveFeedback(session: String, batch: String, kind: String, track: String? = null, playedSec: Double? = null) {
        val ev = JSONObject().put("type", kind).put("timestamp", nowIso())
        if (track != null) ev.put("trackId", track)
        if (playedSec != null) ev.put("totalPlayedSeconds", playedSec)
        val body = JSONObject().put("event", ev)
        if (batch.isNotBlank()) body.put("batchId", batch)
        call("/rotor/session/$session/feedback", "POST", body.toString(), json = true)
    }

    private fun nowIso(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(java.util.Date())

    // ---------- Обложки ----------

    /** Обложка трека Яндекса: качаем картинку (только avatars.yandex.net) в кэш приложения. */
    fun cover(context: Context, t: Track, size: Int): Bitmap? {
        val url = coverUrl(t, size) ?: return null
        return image(context, url)
    }

    /** Картинка Яндекса по адресу (обложки треков и плейлистов). */
    fun image(context: Context, url: String): Bitmap? {
        if (!url.startsWith("https://avatars.yandex.net/")) return null
        val dir = File(context.cacheDir, "ym-covers").apply { mkdirs() }
        val f = File(dir, md5(url) + ".jpg")
        if (!f.exists()) {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 15000
            try {
                if (c.responseCode !in 200..299) return null
                val bytes = c.inputStream.use { it.readBytes() }
                if ((dir.list()?.size ?: 0) > 500) dir.listFiles()?.forEach { it.delete() }
                f.writeBytes(bytes)
            } finally {
                c.disconnect()
            }
        }
        return BitmapFactory.decodeFile(f.path)
    }

    // ---------- Тексты песен (2.4.1) ----------

    /** Ключ подписи запроса текста (как у приложений Яндекса). */
    private const val LYRICS_SIGN_KEY = "p93jhgh689SBReK6ghtw62"

    /** Трек с текстом; [duration] в секундах. */
    data class LyricTrack(val id: String, val artist: String, val title: String, val duration: Double, val synced: Boolean)

    /** Тексты Яндекс отдаёт только с подпиской Плюс: без неё вместо текста приходит реклама подписки. */
    val hasLyrics get() = auth?.plus == true

    fun lyricTracks(query: String): List<LyricTrack> {
        val found = obj(call("/search?text=${enc(query)}&type=track&page=0&nocorrect=false")).optJSONObject("tracks")?.optJSONArray("results") ?: return emptyList()
        return (0 until found.length()).mapNotNull { found.optJSONObject(it) }.mapNotNull { t ->
            val info = t.optJSONObject("lyricsInfo") ?: return@mapNotNull null
            val sync = info.optBoolean("hasAvailableSyncLyrics")
            if (!sync && !info.optBoolean("hasAvailableTextLyrics")) return@mapNotNull null
            LyricTrack(idStr(t.opt("id")) ?: return@mapNotNull null, names(t.optJSONArray("artists")), t.optString("title"), t.optDouble("durationMs", 0.0) / 1000, sync)
        }
    }

    /** Текст трека: сначала с таймингом (true), иначе обычный. */
    fun lyrics(id: String): Pair<String, Boolean>? {
        for ((format, synced) in listOf("LRC" to true, "TEXT" to false)) {
            val ts = (System.currentTimeMillis() / 1000).toString()
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(LYRICS_SIGN_KEY.toByteArray(), "HmacSHA256"))
            val sign = Base64.encodeToString(mac.doFinal("$id$ts".toByteArray()), Base64.NO_WRAP)
            val url = runCatching { obj(call("/tracks/$id/lyrics?format=$format&timeStamp=$ts&sign=${enc(sign)}")).optString("downloadUrl") }.getOrNull()
            if (url.isNullOrBlank()) continue
            val r = open(url)
            if (r.code in 200..299 && r.body.isNotBlank()) return r.body to synced
        }
        return null
    }

    // ---------- Поток ----------

    /** Ссылки живут недолго: держим их несколько минут (перемотка открывает файл заново). */
    private data class Resolved(val url: String, val at: Long)
    private val urls = ConcurrentHashMap<String, Resolved>()

    private fun sign(ts: String, id: String, q: String, codecs: String, transport: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(FILE_SIGN_KEY.toByteArray(), "HmacSHA256"))
        val s = Base64.encodeToString(mac.doFinal("$ts$id$q${codecs.replace(",", "")}$transport".toByteArray()), Base64.NO_WRAP)
        return s.dropLast(1) // Яндекс ждёт подпись без последнего «=».
    }

    /** Адрес `ym://track/<id>` → прямая ссылка на незашифрованный файл. Вызывается из потока загрузки ExoPlayer. */
    fun streamUrl(uri: Uri): String {
        val id = uri.pathSegments.firstOrNull()?.takeIf { s -> s.isNotEmpty() && s.all { it.isDigit() } }
            ?: throw IOException("Неверный адрес трека Яндекса")
        urls[id]?.takeIf { System.currentTimeMillis() - it.at < 4 * 60_000L }?.let { return it.url }
        val url = resolve(id)
        urls[id] = Resolved(url, System.currentTimeMillis())
        if (urls.size > 50) urls.entries.sortedBy { it.value.at }.take(25).forEach { urls.remove(it.key) }
        return url
    }

    private fun resolve(id: String): String {
        val q = quality.ifBlank { "hq" }
        val codecs = "flac,flac-mp4,aac-mp4,aac,mp3"
        val ts = (System.currentTimeMillis() / 1000).toString()
        val s = sign(ts, id, q, codecs, "raw")
        runCatching {
            val v = obj(
                call(
                    "/get-file-info?ts=$ts&trackId=$id&quality=$q&codecs=${enc(codecs)}&transports=raw&sign=${enc(s)}",
                    client = FILE_CLIENT,
                ),
            )
            val d = v.optJSONObject("downloadInfo") ?: JSONObject()
            val url = d.optString("url").ifBlank { d.optJSONArray("urls")?.optString(0).orEmpty() }
            val raw = d.optString("transport", "raw") == "raw" && d.optString("key").isBlank()
            if (raw && url.startsWith("http")) return url
        }
        // Запасной путь: MP3 через download-info.
        val list = arr(call("/tracks/$id/download-info"))
        val best = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .filter { it.optString("codec") == "mp3" }
            .maxByOrNull { it.optInt("bitrateInKbps") } ?: throw IOException("У этого трека нет файла для прослушивания")
        val info = best.optString("downloadInfoUrl").ifBlank { throw IOException("Нет ссылки на файл") }
        val token = auth?.token ?: throw IOException("Войди в Яндекс Музыку")
        val xml = open(info, headers = mapOf("Authorization" to "OAuth $token")).body
        fun tag(n: String): String {
            val a = xml.indexOf("<$n>").takeIf { it >= 0 } ?: throw IOException("bad xml")
            val b = xml.indexOf("</$n>", a)
            if (b < 0) throw IOException("bad xml")
            return xml.substring(a + n.length + 2, b)
        }
        val host = tag("host")
        val path = tag("path")
        val sg = md5(MP3_SALT + path.drop(1) + tag("s"))
        return "https://$host/get-mp3/$sg/${tag("ts")}$path"
    }

    private fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
