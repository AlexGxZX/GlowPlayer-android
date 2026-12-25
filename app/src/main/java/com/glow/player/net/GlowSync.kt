package com.glow.player.net

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.compose.runtime.Immutable
import com.glow.player.data.Diag
import com.glow.player.data.RTrack
import com.glow.player.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

/** ПК, с которым сопряжён телефон (из QR-ссылки glow://pair). */
@Immutable
data class SyncPeer(val host: String, val port: Int, val token: String, val name: String)

/** Состояние связи с ПК для экрана. */
@Immutable
data class SyncStatus(
    val online: Boolean? = null,
    val busy: Boolean = false,
    val pcName: String = "",
    val pcVersion: String = "",
    val free: Long? = null,
    val error: String = "",
)

/** Задание передачи: fetch — с ПК на телефон, send — с телефона на ПК. */
@Immutable
data class SyncJob(
    val id: Long = 0,
    val kind: String,
    val title: String,
    val artist: String,
    val album: String,
    val name: String,
    val size: Long,
    /** id трека на ПК (fetch). */
    val remoteId: String = "",
    /** id трека на телефоне (send). */
    val trackId: Long = 0,
    val done: Long = 0,
    /** wait, run, ok, skip, err, cancel */
    val state: String = "wait",
    val error: String = "",
)

/** 1.13: резервная копия телефона, лежащая на ПК. */
@Immutable
data class PcBackup(val id: String, val device: String, val time: Long, val size: Long, val version: String)

/** 2.4: видео на ПК. [posMs] — где остановились там, [handoff] — когда нажали «Продолжить на телефоне» (0 — нет). */
@Immutable
data class PcVideo(val id: String, val name: String, val title: String, val size: Long, val durationMs: Long, val posMs: Long, val handoff: Long)

private class Cancelled : IOException("cancel")

/**
 * Синхронизация 2.0 со стороны телефона (протокол API 1, docs/SYNC-PROTOCOL.md в репозитории ПК).
 * Сервер: те же методы, что у ПК (hello, library, file, delete), ключ — из QR-кода ПК.
 * Клиент: pair, library, скачивание и отправка файлов, удаление на ПК.
 * Ничего не копируется и не удаляется само — только по команде пользователя.
 */
class GlowSync(
    private val context: Context,
    private val scope: CoroutineScope,
    private val version: () -> String,
    private val port: () -> Int,
    private val localTracks: () -> List<Track>,
    /** Пришли новые файлы — перечитать медиатеку. */
    private val onReceived: () -> Unit,
    /** Файлы удалены без подтверждения (созданные Glow) — убрать их отовсюду. */
    private val onDeleted: (Set<Long>) -> Unit,
    /** Чужие файлы: Android спросит подтверждение на телефоне. */
    private val askDelete: (List<Track>) -> Unit,
    /** Свои история, оценки, избранное и плейлисты (документ glow-data). */
    private val dataExport: () -> String,
    /** Слить чужой документ, вернуть итог для ответа {ok, message, …}. */
    private val dataImport: (String) -> String,
    /** 2.4: ПК просит забрать новое сразу: «theme», «flow» или «video». */
    private val onPcReady: (String) -> Unit = {},
) : LocalServer.GlowHandler {

    private val prefs = context.getSharedPreferences("glow_sync", Context.MODE_PRIVATE)

    private val _peer = MutableStateFlow(loadPeer())
    val peer: StateFlow<SyncPeer?> = _peer

    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status

    private val _pcLibrary = MutableStateFlow<List<RTrack>?>(null)
    /** Медиатека ПК (null — ещё не загружена). */
    val pcLibrary: StateFlow<List<RTrack>?> = _pcLibrary

    private val _jobs = MutableStateFlow<List<SyncJob>>(emptyList())
    val jobs: StateFlow<List<SyncJob>> = _jobs

    private var nextJob = 1L
    private var worker: Job? = null
    @Volatile private var cancelAll = false
    @Volatile private var cancelRunning = false

    // ------------------------------------------------------------------ сопряжение

    private fun loadPeer(): SyncPeer? {
        val host = prefs.getString("host", null) ?: return null
        val token = prefs.getString("token", null) ?: return null
        return SyncPeer(host, prefs.getInt("port", 0), token, prefs.getString("name", null) ?: "ПК")
    }

    fun setPeer(p: SyncPeer?) {
        prefs.edit().apply {
            if (p == null) clear()
            else putString("host", p.host).putInt("port", p.port).putString("token", p.token).putString("name", p.name)
        }.apply()
        _peer.value = p
        _pcLibrary.value = null
        _status.value = SyncStatus(pcName = p?.name.orEmpty())
    }

    /** Сообщить ПК адрес телефона и загрузить его медиатеку. Повторяется при каждом открытии экрана. */
    suspend fun connect(): Unit = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val p = _peer.value ?: return@withContext
        _status.update { it.copy(busy = true, error = "", pcName = p.name) }
        runCatching {
            val body = JSONObject()
                .put("name", deviceName())
                .put("port", port())
                .put("platform", "android")
                .put("version", version())
            val hello = request("POST", "/pair", body.toString().toByteArray())
            val raw = String(requestRaw("GET", "/library"), Charsets.UTF_8)
            val lib = RTrack.listFromJson(raw)
            // 2.0: «Отложенные» на ПК — такие же файлы на телефоне прячем из медиатеки.
            runCatching { JSONObject(raw).optJSONArray("shelf") }.getOrNull()?.let { a ->
                Shelf.set(context, (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Shelf.key(it.optString("name"), it.optLong("size")) } }.toSet())
            }
            hello to lib
        }.onSuccess { (hello, lib) ->
            _pcLibrary.value = lib
            _status.value = SyncStatus(
                online = true,
                pcName = hello.optString("name").ifBlank { p.name },
                pcVersion = hello.optString("version"),
                free = if (hello.isNull("free")) null else hello.optLong("free"),
            )
            Diag.log("sync", "ПК ${hello.optString("name")} на связи, треков ${lib.size}")
        }.onFailure { e ->
            _status.value = SyncStatus(online = false, pcName = p.name, error = e.message ?: "ошибка")
            Diag.log("sync", "ПК не отвечает: ${e.message}")
        }
        Unit
    }

    // ------------------------------------------------------------------ 1.13: фоновая синхронизация

    /** Когда последний раз обменивались данными / отправляли копию (мс). */
    var lastData: Long
        get() = prefs.getLong("lastData", 0L)
        set(v) = prefs.edit().putLong("lastData", v).apply()
    var lastBackup: Long
        get() = prefs.getLong("lastBackup", 0L)
        set(v) = prefs.edit().putLong("lastBackup", v).apply()

    /**
     * Телефон сопряжён «с чистого листа» (нет своей истории и плейлистов): пока пользователь
     * не решил, восстанавливаться ли из копии на ПК, сами ничего не отправляем —
     * иначе пустая копия вытеснит хорошие.
     */
    var holdAuto: Boolean
        get() = prefs.getBoolean("holdAuto", false)
        set(v) = prefs.edit().putBoolean("holdAuto", v).apply()

    /** Коротко: сообщить ПК адрес телефона без загрузки медиатеки. true — ПК на связи. */
    fun ping(): Boolean {
        val p = _peer.value ?: return false
        return runCatching {
            val body = JSONObject().put("name", deviceName()).put("port", port()).put("platform", "android").put("version", version())
            val hello = request("POST", "/pair", body.toString().toByteArray())
            _status.update {
                it.copy(
                    online = true, error = "",
                    pcName = hello.optString("name").ifBlank { p.name },
                    pcVersion = hello.optString("version"),
                    free = if (hello.isNull("free")) null else hello.optLong("free"),
                )
            }
            true
        }.getOrElse { e ->
            if (!_status.value.busy) _status.update { it.copy(online = false, error = e.message ?: "ошибка") }
            false
        }
    }

    /** Отправить файл копии на ПК. Старый ПК (до 1.17) ответит 404. */
    fun uploadBackup(file: File): JSONObject {
        val c = open("PUT", "/backup?device=${enc(deviceName())}&version=${enc(version())}")
        try {
            c.doOutput = true
            c.readTimeout = 120_000
            c.setRequestProperty("Content-Type", "application/zip")
            c.setFixedLengthStreamingMode(file.length())
            c.outputStream.use { o -> file.inputStream().use { it.copyTo(o, 64 * 1024) } }
            if (c.responseCode == 404) throw IOException("ПК не умеет хранить копии — обнови Glow на ПК до 1.17")
            ensureOk(c)
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() }.ifBlank { "{}" })
        } catch (e: java.net.ConnectException) {
            throw IOException("ПК не отвечает")
        } catch (e: java.net.SocketTimeoutException) {
            throw IOException("ПК не отвечает")
        } finally {
            c.disconnect()
        }
    }

    /** Копии телефонов на ПК, новые сверху. Старый ПК — пустой список. */
    fun pcBackups(): List<PcBackup> {
        val o = runCatching { request("GET", "/backup") }.getOrElse { e ->
            if (e.message?.startsWith("404") == true) return emptyList() else throw e
        }
        val a = o.optJSONArray("backups") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val x = a.optJSONObject(i) ?: return@mapNotNull null
            PcBackup(x.optString("id"), x.optString("device"), x.optLong("time") * 1000L, x.optLong("size"), x.optString("version"))
        }.filter { it.id.isNotBlank() }
    }

    /** Скачать копию с ПК в файл. */
    fun downloadBackup(id: String, dest: File) {
        val c = open("GET", "/backup/${enc(id)}")
        try {
            c.readTimeout = 120_000
            ensureOk(c)
            c.inputStream.use { i -> dest.outputStream().use { i.copyTo(it, 64 * 1024) } }
        } catch (e: java.net.ConnectException) {
            throw IOException("ПК не отвечает")
        } finally {
            c.disconnect()
        }
    }

    /** Имя этого телефона — так ПК подписывает его копии. */
    val phoneName: String get() = deviceName()

    // ------------------------------------------------------------------ клиент (запросы к ПК)

    private fun open(method: String, path: String): HttpURLConnection {
        val p = _peer.value ?: throw IOException("ПК не сопряжён")
        return (URL("http://${p.host}:${p.port}/glow/v1$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 4000
            readTimeout = 60_000
            useCaches = false
            setRequestProperty("Authorization", "Bearer ${p.token}")
            setRequestProperty("Connection", "close")
        }
    }

    private fun ensureOk(c: HttpURLConnection) {
        val code = c.responseCode
        if (code >= 400) {
            val msg = runCatching { JSONObject(c.errorStream.bufferedReader().use { it.readText() }).optString("error") }.getOrDefault("")
            c.disconnect()
            throw IOException(when (code) {
                401 -> "ПК не узнал ключ — отсканируй QR заново"
                507 -> "Мало места на ПК"
                else -> "$code $msg".trim()
            })
        }
    }

    private fun requestRaw(method: String, path: String, body: ByteArray? = null): ByteArray {
        val c = open(method, path)
        try {
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            ensureOk(c)
            return c.inputStream.use { it.readBytes() }
        } catch (e: java.net.ConnectException) {
            throw IOException("ПК не отвечает")
        } catch (e: java.net.SocketTimeoutException) {
            throw IOException("ПК не отвечает")
        } finally {
            c.disconnect()
        }
    }

    private fun request(method: String, path: String, body: ByteArray? = null): JSONObject =
        JSONObject(String(requestRaw(method, path, body), Charsets.UTF_8).ifBlank { "{}" })

    /** Удалить на ПК (там — в корзину Windows). */
    fun deleteOnPc(ids: List<String>): JSONObject {
        val res = request("POST", "/delete", JSONObject().put("ids", JSONArray(ids)).toString().toByteArray())
        val gone = res.optJSONArray("deleted")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet()
        if (gone.isNotEmpty()) _pcLibrary.update { l -> l?.filter { it.id !in gone } }
        return res
    }

    /** Данные ПК (история, оценки, избранное, плейлисты). */
    fun pcData(): String = String(requestRaw("GET", "/data"), Charsets.UTF_8)

    /** 2.0: схемы Glow Flow с ПК (docs/GLOWFLOW.md). null — у ПК их нет или ПК старый. */
    fun pcFlow(): String? = runCatching { String(requestRaw("GET", "/flow"), Charsets.UTF_8) }.getOrNull()?.takeIf { it.isNotBlank() }

    /** 2.4: тема телефона из Design Lab на ПК. null — темы нет, ПК старый или не отвечает. */
    fun pcTheme(): String? = runCatching { String(requestRaw("GET", "/theme"), Charsets.UTF_8) }.getOrNull()?.takeIf { it.isNotBlank() }

    /** id последней темы с ПК, о которой уже спросили. */
    var seenTheme: String
        get() = prefs.getString("seenTheme", "").orEmpty()
        set(v) = prefs.edit().putString("seenTheme", v).apply()

    /** Время последнего «Продолжить на телефоне», которое пользователь закрыл или открыл. */
    var seenHandoff: Long
        get() = prefs.getLong("seenHandoff", 0L)
        set(v) = prefs.edit().putLong("seenHandoff", v).apply()

    // ------------------------------------------------------------------ 2.4: видео с ПК

    /** Видео ПК с местами просмотра. Старый ПК (до 1.27) ответит 404 — пустой список. */
    fun pcVideos(): List<PcVideo> {
        val o = runCatching { request("GET", "/videos") }.getOrElse { e -> if (e.message?.startsWith("404") == true) return emptyList() else throw e }
        val a = o.optJSONArray("videos") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val x = a.optJSONObject(i) ?: return@mapNotNull null
            PcVideo(
                id = x.optString("id"), name = x.optString("name"), title = x.optString("title").ifBlank { x.optString("name") },
                size = x.optLong("size"), durationMs = (x.optDouble("duration", 0.0) * 1000).toLong(),
                posMs = (x.optDouble("pos", 0.0) * 1000).toLong(), handoff = x.optLong("handoff"),
            )
        }.filter { it.id.isNotBlank() && it.name.isNotBlank() }
    }

    /** Сообщить ПК, где остановились. false — такого видео там нет. */
    fun sendVideoPos(name: String, size: Long, posMs: Long): Boolean =
        request("POST", "/video-pos", JSONObject().put("name", name).put("size", size).put("pos", posMs / 1000).toString().toByteArray()).optBoolean("ok")

    /**
     * Скачать видео с ПК в Movies/Glow. ПК отдаёт файл только целиком, без перемотки по сети,
     * поэтому смотреть можно после загрузки. [alive] = false — остановиться и убрать недокачанное.
     */
    fun fetchVideo(v: PcVideo, alive: () -> Boolean, onProgress: (Long) -> Unit): android.net.Uri {
        if (v.size > 0 && freeBytes() < v.size + 200L * 1024 * 1024) throw IOException("Мало места на телефоне")
        val c = open("GET", "/video/${enc(v.id)}")
        try {
            ensureOk(c)
            val len = c.contentLengthLong.takeIf { it > 0 } ?: v.size
            val name = safePart(v.name, "video.mp4")
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())?.takeIf { it.startsWith("video/") } ?: "video/mp4"
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, mime)
            }
            var part: File? = null
            val coll = if (Build.VERSION.SDK_INT >= 29) {
                values.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Glow/")
                values.put(MediaStore.Video.Media.IS_PENDING, 1)
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStorageDirectory(), "Movies/Glow")
                if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Нет доступа к папке Movies")
                val f = unique(File(dir, name))
                part = f
                @Suppress("DEPRECATION")
                values.put(MediaStore.Video.Media.DATA, f.path)
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val uri = resolver.insert(coll, values) ?: throw IOException("Android не дал создать файл")
            try {
                val got = (resolver.openOutputStream(uri, "w") ?: throw IOException("Android не дал создать файл")).use { out ->
                    c.inputStream.use { input ->
                        val buf = ByteArray(256 * 1024)
                        var total = 0L
                        while (total < len) {
                            if (!alive()) throw Cancelled()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            total += n
                            onProgress(total)
                        }
                        total
                    }
                }
                if (got != len) throw IOException("Файл пришёл не целиком")
                if (Build.VERSION.SDK_INT >= 29) resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                part?.delete()
                throw e
            }
            return uri
        } catch (e: java.net.ConnectException) {
            throw IOException("ПК не отвечает")
        } finally {
            c.disconnect()
        }
    }

    /** Отправить свои данные на ПК; ответ — итог слияния там. */
    fun sendData(doc: String): JSONObject = request("POST", "/data", doc.toByteArray(Charsets.UTF_8))

    // ------------------------------------------------------------------ очередь передач

    fun enqueue(list: List<SyncJob>) {
        if (list.isEmpty()) return
        _jobs.update { old -> old + list.map { it.copy(id = nextJob++, state = "wait", done = 0, error = "") } }
        if (worker?.isActive != true) worker = scope.launch(Dispatchers.IO) { runQueue() }
    }

    /** Отменить всё, что ещё не закончено. */
    fun cancel() {
        cancelAll = true
        cancelRunning = true
        _jobs.update { l -> l.map { if (it.state == "wait") it.copy(state = "cancel") else it } }
    }

    fun clearDone() = _jobs.update { l -> l.filter { it.state == "wait" || it.state == "run" } }

    private fun setJob(id: Long, f: (SyncJob) -> SyncJob) = _jobs.update { l -> l.map { if (it.id == id) f(it) else it } }

    private fun runQueue() {
        cancelAll = false
        var fetched = false
        var sent = false
        while (true) {
            val j = _jobs.value.firstOrNull { it.state == "wait" } ?: break
            cancelRunning = false
            setJob(j.id) { it.copy(state = "run") }
            val r = runCatching { if (j.kind == "fetch") fetch(j) else send(j) }
            setJob(j.id) { cur ->
                r.fold(
                    onSuccess = { st -> cur.copy(state = st, done = cur.size) },
                    onFailure = { e -> if (e is Cancelled) cur.copy(state = "cancel") else cur.copy(state = "err", error = e.message ?: "ошибка") },
                )
            }
            r.onFailure { if (it !is Cancelled) Diag.log("sync", "${j.kind} ${j.name}: ${it.message}") }
            if (r.getOrNull() == "ok") { if (j.kind == "fetch") fetched = true else sent = true }
            if (cancelAll) break
        }
        if (fetched) onReceived()
        if (sent) scope.launch(Dispatchers.IO) { connect() }
    }

    /** Скачать с ПК в Music/Glow/Исполнитель/Альбом. */
    private fun fetch(j: SyncJob): String {
        if (j.size > 0 && existsHere(j.artist, j.album, j.name, j.size)) return "skip"
        if (j.size > 0 && freeBytes() < j.size + 64L * 1024 * 1024) throw IOException("Мало места на телефоне")
        val c = open("GET", "/file/${enc(j.remoteId)}")
        try {
            ensureOk(c)
            val len = c.contentLengthLong.takeIf { it > 0 } ?: j.size
            val saved = c.inputStream.use { input ->
                store(j.artist, j.album, j.name, len, input) { n -> progress(j.id, n) }
            }
            return if (saved.second) "skip" else "ok"
        } finally {
            c.disconnect()
        }
    }

    /** Отправить файл телефона на ПК. */
    private fun send(j: SyncJob): String {
        val t = localTracks().firstOrNull { it.id == j.trackId } ?: throw IOException("Файл не найден")
        val afd = context.contentResolver.openAssetFileDescriptor(t.uri, "r") ?: throw IOException("Файл не найден")
        afd.use { fd ->
            val len = fd.length.takeIf { it > 0 } ?: fd.parcelFileDescriptor.statSize
            val q = "artist=${enc(t.artist)}&album=${enc(t.album)}&name=${enc(t.fileName)}&title=${enc(t.title)}&duration=${t.durationMs / 1000}"
            val c = open("PUT", "/file?$q")
            try {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/octet-stream")
                c.setFixedLengthStreamingMode(len)
                c.outputStream.use { out -> fd.createInputStream().use { input -> copy(input, out, len, cancellable = true) { n -> progress(j.id, n) } } }
                ensureOk(c)
                val res = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                return if (res.optBoolean("existed")) "skip" else "ok"
            } finally {
                c.disconnect()
            }
        }
    }

    private var lastTick = 0L
    private fun progress(id: Long, n: Long) {
        val now = System.currentTimeMillis()
        if (now - lastTick < 250) return
        lastTick = now
        setJob(id) { it.copy(done = n) }
    }

    // ------------------------------------------------------------------ сервер (запросы с ПК)

    override fun handle(method: String, path: String, query: Map<String, String>, headers: Map<String, String>, input: InputStream, out: OutputStream) {
        val p = _peer.value
        if (p == null || headers["authorization"] != "Bearer ${p.token}") return json(out, 401, err("unauthorized"))
        val route = path.trimEnd('/')
        when {
            method == "GET" && route == "/glow/v1/hello" -> json(out, 200, hello())
            method == "GET" && route == "/glow/v1/library" ->
                json(out, 200, JSONObject().put("tracks", JSONArray(phoneTracks().map { RTrack.of(it).toJson() })))
            method == "GET" && route.startsWith("/glow/v1/file/") -> serveFile(out, dec(route.removePrefix("/glow/v1/file/")))
            method == "PUT" && route == "/glow/v1/file" -> receive(query, headers, input, out)
            method == "POST" && route == "/glow/v1/delete" -> deleteFromPc(input, headers, out)
            method == "GET" && route == "/glow/v1/data" -> json(out, 200, JSONObject(dataExport()))
            method == "POST" && route == "/glow/v1/data" -> {
                val len = (headers["content-length"]?.toIntOrNull() ?: 0).coerceIn(0, 8 * 1024 * 1024)
                val body = String(readN(input, len), Charsets.UTF_8)
                val res = runCatching { dataImport(body) }.getOrElse { JSONObject().put("ok", false).put("error", it.message ?: "ошибка").toString() }
                json(out, 200, JSONObject(res))
            }
            method == "POST" && route in setOf("/glow/v1/theme-ready", "/glow/v1/flow-ready", "/glow/v1/video-ready") -> {
                json(out, 200, JSONObject().put("ok", true))
                onPcReady(route.removePrefix("/glow/v1/").removeSuffix("-ready"))
            }
            else -> json(out, 404, err("unknown"))
        }
    }

    private fun phoneTracks(): List<Track> = localTracks().filter { !it.isCue && it.fileName.isNotBlank() }

    private fun hello(): JSONObject = JSONObject()
        .put("api", 1).put("app", "Glow").put("platform", "android")
        .put("name", deviceName()).put("version", version())
        .put("free", freeBytes()).put("total", totalBytes())

    private fun serveFile(out: OutputStream, id: String) {
        val t = phoneTracks().firstOrNull { it.id.toString() == id } ?: return json(out, 404, err("no track"))
        val afd = runCatching { context.contentResolver.openAssetFileDescriptor(t.uri, "r") }.getOrNull()
            ?: return json(out, 404, err("no file"))
        afd.use { fd ->
            val len = fd.length.takeIf { it > 0 } ?: fd.parcelFileDescriptor.statSize
            out.write(
                ("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: $len\r\n" +
                    "X-Glow-Name: ${enc(t.fileName)}\r\nConnection: close\r\n\r\n").toByteArray(),
            )
            fd.createInputStream().use { input -> copy(input, out, len, cancellable = false) {} }
            out.flush()
        }
    }

    private fun receive(q: Map<String, String>, headers: Map<String, String>, input: InputStream, out: OutputStream) {
        val name = q["name"].orEmpty()
        val len = headers["content-length"]?.toLongOrNull() ?: 0L
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext !in AUDIO) { drain(input, len); return json(out, 415, err("not audio")) }
        if (len <= 0) return json(out, 413, err("size"))
        if (freeBytes() < len + 64L * 1024 * 1024) { drain(input, len); return json(out, 507, err("no space")) }
        val (path, existed) = store(q["artist"].orEmpty(), q["album"].orEmpty(), name, len, input) {}
        json(out, 200, JSONObject().put("path", path).put("existed", existed))
        if (!existed) onReceived()
    }

    private fun deleteFromPc(input: InputStream, headers: Map<String, String>, out: OutputStream) {
        val len = (headers["content-length"]?.toIntOrNull() ?: 0).coerceIn(0, 4 * 1024 * 1024)
        val body = runCatching { JSONObject(String(readN(input, len), Charsets.UTF_8)) }.getOrNull()
            ?: return json(out, 400, err("json"))
        val ids = body.optJSONArray("ids")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        val byId = phoneTracks().associateBy { it.id.toString() }
        val deleted = ArrayList<String>()
        val failed = ArrayList<String>()
        val pending = ArrayList<Track>()
        for (id in ids) {
            val t = byId[id]
            if (t == null) { failed += id; continue }
            val own = t.folderPath.startsWith("Music/Glow", ignoreCase = true)
            // Файлы, созданные Glow, Android разрешает удалить сразу. Чужие — только после подтверждения.
            val ok = (own || Build.VERSION.SDK_INT < 29) &&
                runCatching { context.contentResolver.delete(t.uri, null, null) > 0 }.getOrDefault(false)
            if (ok) deleted += id else pending += t
        }
        json(
            out, 200,
            JSONObject().put("deleted", JSONArray(deleted)).put("failed", JSONArray(failed))
                .put("pending", JSONArray(pending.map { it.id.toString() })),
        )
        if (deleted.isNotEmpty()) onDeleted(deleted.mapNotNull { it.toLongOrNull() }.toSet())
        if (pending.isNotEmpty()) askDelete(pending)
        Diag.log("sync", "ПК удаляет: сразу ${deleted.size}, с подтверждением ${pending.size}, нет ${failed.size}")
    }

    // ------------------------------------------------------------------ файлы

    /** Уже есть файл с тем же именем и размером в Music/Glow/Исполнитель/Альбом. */
    private fun existsHere(artist: String, album: String, name: String, size: Long): Boolean {
        val (rel, n) = place(artist, album, name)
        if (Build.VERSION.SDK_INT >= 29) {
            val coll = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            return runCatching {
                context.contentResolver.query(
                    coll, arrayOf(MediaStore.Audio.Media.SIZE),
                    "${MediaStore.Audio.Media.RELATIVE_PATH}=? AND ${MediaStore.Audio.Media.DISPLAY_NAME}=?",
                    arrayOf(rel, n), null,
                )?.use { c -> c.moveToFirst() && c.getLong(0) == size } ?: false
            }.getOrDefault(false)
        }
        @Suppress("DEPRECATION")
        val f = File(Environment.getExternalStorageDirectory(), rel + n)
        return f.isFile && f.length() == size
    }

    private fun place(artist: String, album: String, name: String): Pair<String, String> {
        val rel = "$GLOW_DIR${safePart(artist, "Неизвестный исполнитель")}/${safePart(album, "Без альбома")}/"
        return rel to safePart(name, "track")
    }

    /**
     * Записать файл в Music/Glow/Исполнитель/Альбом. Тело дочитывается до конца, даже если файл уже есть.
     * Возвращает путь и признак «уже был».
     */
    private fun store(artist: String, album: String, name: String, len: Long, input: InputStream, onProgress: (Long) -> Unit): Pair<String, Boolean> {
        val (rel, n) = place(artist, album, name)
        if (existsHere(artist, album, name, len)) { drain(input, len); return (rel + n) to true }
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val coll = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, n)
                put(MediaStore.Audio.Media.RELATIVE_PATH, rel)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeOf(n))
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(coll, values) ?: throw IOException("Android не дал создать файл")
            try {
                val copied = (resolver.openOutputStream(uri, "w") ?: throw IOException("Android не дал создать файл"))
                    .use { copy(input, it, len, cancellable = true, onProgress) }
                if (copied != len) throw IOException("Файл пришёл не целиком")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
            // Если имя занято другим файлом, Android сам назовёт «name (1).ext».
            val real = runCatching {
                resolver.query(uri, arrayOf(MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull() ?: n
            return (rel + real) to false
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStorageDirectory(), rel)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Нет доступа к папке Music")
        val part = File(dir, "$n.glowpart")
        try {
            val copied = part.outputStream().use { copy(input, it, len, cancellable = true, onProgress) }
            if (copied != len) throw IOException("Файл пришёл не целиком")
        } catch (e: Throwable) {
            part.delete()
            throw e
        }
        val fin = unique(File(dir, n))
        if (!part.renameTo(fin)) { part.delete(); throw IOException("Не получилось сохранить файл") }
        MediaScannerConnection.scanFile(context, arrayOf(fin.path), null, null)
        return fin.path to false
    }

    private fun unique(f: File): File {
        if (!f.exists()) return f
        val stem = f.nameWithoutExtension
        val ext = f.extension.let { if (it.isEmpty()) "" else ".$it" }
        for (i in 2 until 10_000) {
            val c = File(f.parentFile, "$stem ($i)$ext")
            if (!c.exists()) return c
        }
        return f
    }

    private fun copy(input: InputStream, out: OutputStream, len: Long, cancellable: Boolean, onProgress: (Long) -> Unit): Long {
        val buf = ByteArray(128 * 1024)
        var total = 0L
        while (total < len) {
            if (cancellable && cancelRunning) throw Cancelled()
            val n = input.read(buf, 0, minOf(buf.size.toLong(), len - total).toInt())
            if (n < 0) break
            out.write(buf, 0, n)
            total += n
            onProgress(total)
        }
        out.flush()
        return total
    }

    private fun drain(input: InputStream, len: Long) {
        val buf = ByteArray(64 * 1024)
        var left = len
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) return
            left -= n
        }
    }

    private fun readN(input: InputStream, len: Int): ByteArray {
        val buf = ByteArray(len)
        var read = 0
        while (read < len) {
            val n = input.read(buf, read, len - read)
            if (n < 0) break
            read += n
        }
        return if (read == len) buf else buf.copyOf(read)
    }

    private fun json(out: OutputStream, code: Int, body: JSONObject) {
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        val status = when (code) { 200 -> "OK"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 404 -> "Not Found"; 413 -> "Payload Too Large"; 415 -> "Unsupported Media Type"; 507 -> "Insufficient Storage"; else -> "Error" }
        out.write("HTTP/1.1 $code $status\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(bytes)
        out.flush()
    }

    private fun err(msg: String) = JSONObject().put("error", msg)

    private fun deviceName(): String =
        runCatching { android.provider.Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL

    @Suppress("DEPRECATION")
    private fun musicRoot(): File = Environment.getExternalStorageDirectory()

    fun freeBytes(): Long = runCatching { StatFs(musicRoot().path).availableBytes }.getOrDefault(Long.MAX_VALUE)
    private fun totalBytes(): Long = runCatching { StatFs(musicRoot().path).totalBytes }.getOrDefault(0L)

    private fun mimeOf(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        val m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        return when {
            m != null && m.startsWith("audio/") -> m
            ext == "opus" || ext == "oga" || ext == "ogg" -> "audio/ogg"
            ext == "m4a" -> "audio/mp4"
            ext == "webm" -> "audio/webm"
            ext == "flac" -> "audio/flac"
            else -> "audio/mpeg"
        }
    }

    companion object {
        const val GLOW_DIR = "Music/Glow/"
        val AUDIO = setOf("mp3", "flac", "wav", "ogg", "oga", "opus", "m4a", "aac", "webm")

        fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        fun dec(s: String): String = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

        /** Ссылка из QR-кода ПК: glow://pair?v=1&h=IP&p=порт&t=ключ&n=имя. */
        fun parseLink(raw: String): SyncPeer? {
            val s = raw.trim()
            if (!s.startsWith("glow://pair", ignoreCase = true)) return null
            val m = s.substringAfter('?', "").split('&').filter { it.isNotEmpty() }
                .associate { dec(it.substringBefore('=')) to dec(it.substringAfter('=', "")) }
            if ((m["v"] ?: "1") != "1") return null
            val host = m["h"]?.takeIf { it.isNotBlank() } ?: return null
            val port = m["p"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            val token = m["t"]?.takeIf { it.length >= 16 } ?: return null
            return SyncPeer(host, port, token, m["n"].orEmpty().ifBlank { "ПК" })
        }

        /** Часть пути без запрещённых знаков — как `safe_part` на ПК. */
        fun safePart(s: String, fallback: String): String {
            var t = s.map { c -> if (c.isISOControl() || c in "<>:\"/\\|?*") '_' else c }.joinToString("")
            t = t.trim().trimEnd('.', ' ').trim()
            if (t.isEmpty() || t.all { it == '.' }) t = fallback
            val stem = t.substringBefore('.').uppercase()
            val reserved = stem in setOf("CON", "PRN", "AUX", "NUL") ||
                ((stem.startsWith("COM") || stem.startsWith("LPT")) && stem.length == 4 && stem[3].isDigit())
            if (reserved) t = "_$t"
            if (t.length > 120) {
                val ext = t.substringAfterLast('.', "").let { if (it.isEmpty() || it.length > 6) "" else ".$it" }
                t = t.take(110).trimEnd() + ext
            }
            return t
        }
    }
}

/** 2.0: файлы из «Отложенных» на ПК (имя + размер). Такие же файлы телефона не показываются в медиатеке. */
object Shelf {
    val keys = MutableStateFlow<Set<String>>(emptySet())

    fun key(name: String, size: Long) = name.lowercase() + "|" + size

    fun load(context: Context) {
        keys.value = context.getSharedPreferences("glow_sync", Context.MODE_PRIVATE).getStringSet("shelf", emptySet())?.toSet() ?: emptySet()
    }

    fun set(context: Context, v: Set<String>) {
        if (v == keys.value) return
        context.getSharedPreferences("glow_sync", Context.MODE_PRIVATE).edit().putStringSet("shelf", v).apply()
        keys.value = v
    }
}
