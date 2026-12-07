package com.glow.player.net

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.glow.player.data.Artwork
import com.glow.player.data.Diag
import com.glow.player.data.Track
import kotlinx.coroutines.runBlocking
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.Executors

/**
 * Маленький HTTP-сервер в домашней сети. Нужен для двух вещей:
 * 1) трансляция — телевизор/колонка/Chromecast забирают файл трека по ссылке;
 * 2) синхронизация с Glow на ПК по Wi-Fi (GET/POST /<код>/sync).
 *
 * Все адреса начинаются с секретного кода — посторонние в сети ничего не получат.
 * Работает, только пока включена трансляция или синхронизация по Wi-Fi.
 */
class LocalServer(
    private val context: Context,
    private val trackById: (Long) -> Track?,
    private val syncExport: suspend () -> String,
    private val syncImport: suspend (String) -> String,
) {
    /** Синхронизация 2.0: запросы /glow/v1/… (ключ проверяет сам обработчик). */
    fun interface GlowHandler {
        fun handle(method: String, path: String, query: Map<String, String>, headers: Map<String, String>, input: java.io.InputStream, out: OutputStream)
    }

    @Volatile var glow: GlowHandler? = null

    /** Код доступа: 6 цифр, хранится, чтобы ПК не приходилось вводить его заново. */
    val code: String = run {
        val prefs = context.getSharedPreferences("lan", Context.MODE_PRIVATE)
        prefs.getString("code", null) ?: (100000 + java.security.SecureRandom().nextInt(900000)).toString().also {
            prefs.edit().putString("code", it).apply()
        }
    }

    @Volatile private var socket: ServerSocket? = null
    private val pool = Executors.newFixedThreadPool(6)
    private var nsdListener: NsdManager.RegistrationListener? = null
    var port: Int = 0
        private set

    val running: Boolean get() = socket?.isClosed == false

    @Synchronized
    fun start(advertise: Boolean = false): Boolean {
        if (running) {
            if (advertise) advertise()
            return true
        }
        val s = runCatching { ServerSocket(47800) }.getOrNull() ?: runCatching { ServerSocket(0) }.getOrNull() ?: return false
        socket = s
        port = s.localPort
        Thread({
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                pool.execute { handle(c) }
            }
        }, "glow-http").apply { isDaemon = true; start() }
        Diag.log("lan", "сервер на порту $port")
        if (advertise) advertise()
        return true
    }

    @Synchronized
    fun stop() {
        runCatching { socket?.close() }
        socket = null
        nsdListener?.let { l -> runCatching { (context.getSystemService(Context.NSD_SERVICE) as NsdManager).unregisterService(l) } }
        nsdListener = null
    }

    /** Объявить Glow в сети (mDNS «_glow._tcp»), чтобы ПК нашёл телефон сам. */
    private fun advertise() {
        if (nsdListener != null) return
        val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val info = NsdServiceInfo().apply {
            serviceName = "Glow (${android.os.Build.MODEL})"
            serviceType = "_glow._tcp."
            port = this@LocalServer.port
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) = Diag.log("lan", "объявлен как ${i.serviceName}")
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) = Diag.log("lan", "mDNS ошибка $e")
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        }
        nsdListener = l
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }
    }

    fun address(): String? = localIp()?.let { "http://$it:$port" }
    fun trackUrl(id: Long): String? = address()?.let { "$it/$code/t/$id" }
    fun artUrl(id: Long): String? = address()?.let { "$it/$code/art/$id" }

    // ------------------------------------------------------------------ запросы

    private fun handle(c: Socket) {
        c.use { sock ->
            runCatching {
                sock.soTimeout = 15_000
                val input = BufferedInputStream(sock.getInputStream())
                val requestLine = readLine(input) ?: return
                val headers = HashMap<String, String>()
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val i = line.indexOf(':')
                    if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
                }
                val parts = requestLine.split(' ')
                val method = parts.getOrNull(0) ?: "GET"
                val path = parts.getOrNull(1)?.substringBefore('?') ?: "/"
                val out = sock.getOutputStream()
                if (path.startsWith("/glow/v1/")) {
                    val h = glow ?: return respond(out, 404, "application/json", "{\"error\":\"sync off\"}".toByteArray())
                    sock.soTimeout = 60_000
                    val query = parts.getOrNull(1).orEmpty().substringAfter('?', "").split('&').filter { it.isNotEmpty() }
                        .associate { GlowSync.dec(it.substringBefore('=')) to GlowSync.dec(it.substringAfter('=', "")) }
                    h.handle(method, path, query, headers, input, out)
                    return
                }
                val seg = path.trim('/').split('/')
                if (seg.firstOrNull() != code) {
                    // Без кода отвечаем только «я тут» — для поиска с ПК.
                    if (path == "/glow") return respond(out, 200, "application/json", """{"app":"glow-android","needCode":true}""".toByteArray())
                    return respond(out, 403, "text/plain", "forbidden".toByteArray())
                }
                when (seg.getOrNull(1)) {
                    "t" -> serveTrack(out, seg.getOrNull(2)?.toLongOrNull(), headers["range"], method == "HEAD")
                    "art" -> serveArt(out, seg.getOrNull(2)?.toLongOrNull())
                    "sync" -> if (method == "POST") {
                        val len = headers["content-length"]?.toIntOrNull() ?: 0
                        val body = readBody(input, len)
                        val result = runBlocking { syncImport(body) }
                        respond(out, 200, "application/json", result.toByteArray())
                    } else {
                        respond(out, 200, "application/json", runBlocking { syncExport() }.toByteArray())
                    }
                    "info" -> respond(out, 200, "application/json", """{"app":"glow-android","device":"${android.os.Build.MODEL}"}""".toByteArray())
                    else -> respond(out, 404, "text/plain", "not found".toByteArray())
                }
            }.onFailure { if (it !is SocketTimeoutException) Diag.error("lan", it) }
        }
    }

    private fun serveTrack(out: OutputStream, id: Long?, range: String?, head: Boolean) {
        val t = id?.let(trackById) ?: return respond(out, 404, "text/plain", "no track".toByteArray())
        val afd = context.contentResolver.openAssetFileDescriptor(t.uri, "r") ?: return respond(out, 404, "text/plain", "no file".toByteArray())
        afd.use { fd ->
            val total = fd.length.takeIf { it > 0 } ?: fd.parcelFileDescriptor.statSize
            var start = 0L
            var end = total - 1
            var partial = false
            if (range != null && range.startsWith("bytes=")) {
                val r = range.removePrefix("bytes=").substringBefore(',')
                val a = r.substringBefore('-').toLongOrNull()
                val b = r.substringAfter('-').toLongOrNull()
                if (a != null) { start = a; if (b != null) end = minOf(b, total - 1) }
                else if (b != null) { start = (total - b).coerceAtLeast(0) }
                partial = true
            }
            if (start >= total) return respond(out, 416, "text/plain", ByteArray(0))
            val len = end - start + 1
            val mime = t.mime.ifBlank { "audio/mpeg" }
            val h = StringBuilder()
            h.append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            h.append("Content-Type: $mime\r\n")
            h.append("Content-Length: $len\r\n")
            h.append("Accept-Ranges: bytes\r\n")
            if (partial) h.append("Content-Range: bytes $start-$end/$total\r\n")
            // Заголовки DLNA — без них часть телевизоров не начинает воспроизведение.
            h.append("transferMode.dlna.org: Streaming\r\n")
            h.append("contentFeatures.dlna.org: DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\r\n")
            h.append("Connection: close\r\n\r\n")
            out.write(h.toString().toByteArray())
            if (head) return
            fd.createInputStream().use { input ->
                skipFully(input, start)
                val buf = ByteArray(64 * 1024)
                var left = len
                while (left > 0) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    left -= n
                }
            }
            out.flush()
        }
    }

    private fun serveArt(out: OutputStream, id: Long?) {
        val t = id?.let(trackById) ?: return respond(out, 404, "text/plain", ByteArray(0))
        val bmp = runBlocking { Artwork.load(context, t, 512) } ?: return respond(out, 404, "text/plain", ByteArray(0))
        val bytes = ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
        respond(out, 200, "image/jpeg", bytes)
    }

    private fun respond(out: OutputStream, code: Int, type: String, body: ByteArray) {
        val status = when (code) { 200 -> "OK"; 206 -> "Partial Content"; 403 -> "Forbidden"; 404 -> "Not Found"; 416 -> "Range Not Satisfiable"; else -> "Error" }
        out.write("HTTP/1.1 $code $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(body)
        out.flush()
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
            if (sb.length > 8192) return sb.toString()
        }
    }

    private fun readBody(input: InputStream, len: Int): String {
        if (len <= 0) return ""
        val buf = ByteArray(len.coerceAtMost(50 * 1024 * 1024))
        var read = 0
        while (read < buf.size) {
            val n = input.read(buf, read, buf.size - read)
            if (n < 0) break
            read += n
        }
        return String(buf, 0, read, Charsets.UTF_8)
    }

    private fun skipFully(input: InputStream, n: Long) {
        var left = n
        while (left > 0) {
            val s = input.skip(left)
            if (s <= 0) { if (input.read() < 0) return; left-- } else left -= s
        }
    }

    companion object {
        /** IPv4-адрес телефона в локальной сети (Wi-Fi или точка доступа). */
        fun localIp(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
        }.getOrNull()
    }
}
