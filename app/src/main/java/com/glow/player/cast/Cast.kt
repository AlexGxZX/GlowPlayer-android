package com.glow.player.cast

import android.content.Context
import android.net.wifi.WifiManager
import androidx.mediarouter.media.MediaControlIntent
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.glow.player.data.Diag
import com.glow.player.data.Track
import com.glow.player.net.LocalServer
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaQueueData
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.common.images.WebImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.URL

/** Настройки Chromecast: стандартный медиаприёмник Google, своего приёмника не нужно. */
class CastOptions : OptionsProvider {
    override fun getCastOptions(context: Context): com.google.android.gms.cast.framework.CastOptions =
        com.google.android.gms.cast.framework.CastOptions.Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

enum class CastKind(val title: String) { CHROMECAST("Chromecast"), DLNA("DLNA / UPnP") }

data class CastDevice(val id: String, val name: String, val kind: CastKind, val controlUrl: String = "", val route: MediaRouter.RouteInfo? = null)

data class CastState(
    val device: CastDevice,
    val track: Track?,
    val playing: Boolean,
    val positionMs: Long,
    val durationMs: Long,
)

/**
 * Трансляция на ТВ и колонки: Chromecast (через сервисы Google) и DLNA/UPnP (любые «умные» ТВ,
 * многие колонки и ресиверы). Устройство забирает файл с телефона по ссылке из [LocalServer].
 * Очередь ведёт телефон: когда трек на устройстве заканчивается, Glow отправляет следующий.
 */
class CastManager(private val context: Context, private val server: LocalServer) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _devices = MutableStateFlow<List<CastDevice>>(emptyList())
    val devices: StateFlow<List<CastDevice>> = _devices
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning
    private val _state = MutableStateFlow<CastState?>(null)
    val state: StateFlow<CastState?> = _state

    private var queue: List<Track> = emptyList()
    private var index = 0
    private var poll: Job? = null
    private var router: MediaRouter? = null
    private val castContext: CastContext? by lazy {
        // На телефонах без сервисов Google Chromecast просто недоступен.
        runCatching { CastContext.getSharedInstance(context) }.getOrNull()
    }

    private val routerCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(r: MediaRouter, route: MediaRouter.RouteInfo) = refreshRoutes()
        override fun onRouteRemoved(r: MediaRouter, route: MediaRouter.RouteInfo) = refreshRoutes()
        override fun onRouteChanged(r: MediaRouter, route: MediaRouter.RouteInfo) = refreshRoutes()
    }

    private val selector: MediaRouteSelector by lazy {
        MediaRouteSelector.Builder()
            .addControlCategory(CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID))
            .build()
    }

    private fun refreshRoutes() {
        val r = router ?: return
        val casts = r.routes.filter { !it.isDefault && it.matchesSelector(selector) && it.isEnabled }
            .map { CastDevice("cc:" + it.id, it.name, CastKind.CHROMECAST, route = it) }
        _devices.value = (_devices.value.filter { it.kind == CastKind.DLNA } + casts).distinctBy { it.id }
    }

    /** Поиск устройств: Chromecast — постоянно, пока открыт экран; DLNA — опросом сети. */
    fun startDiscovery() {
        if (castContext != null) {
            router = MediaRouter.getInstance(context).also {
                it.addCallback(selector, routerCallback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
            }
            refreshRoutes()
        }
        scope.launch {
            _scanning.value = true
            val found = withContext(Dispatchers.IO) { Dlna.discover(context) }
            _devices.value = (_devices.value.filter { it.kind == CastKind.CHROMECAST } + found).distinctBy { it.id }
            _scanning.value = false
        }
    }

    fun stopDiscovery() {
        runCatching { router?.removeCallback(routerCallback) }
    }

    /** Отправить очередь на устройство и начать с [startIndex]. */
    fun play(device: CastDevice, tracks: List<Track>, startIndex: Int, startMs: Long) {
        if (tracks.isEmpty()) return
        if (!server.start()) { Diag.log("cast", "не удалось запустить сервер"); return }
        queue = tracks
        index = startIndex.coerceIn(0, tracks.lastIndex)
        when (device.kind) {
            CastKind.DLNA -> {
                _state.value = CastState(device, queue[index], false, startMs, queue[index].durationMs)
                scope.launch { dlnaLoad(device, startMs) }
            }
            CastKind.CHROMECAST -> {
                val route = device.route ?: return
                _state.value = CastState(device, queue[index], false, startMs, queue[index].durationMs)
                router?.selectRoute(route)
                scope.launch { chromecastLoad(startMs) }
            }
        }
        startPolling()
    }

    private fun mediaInfo(t: Track): MediaInfo? {
        val url = server.trackUrl(t.id) ?: return null
        val meta = MediaMetadata(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
            putString(MediaMetadata.KEY_TITLE, t.title)
            putString(MediaMetadata.KEY_ARTIST, t.artist)
            putString(MediaMetadata.KEY_ALBUM_TITLE, t.album)
            server.artUrl(t.id)?.let { addImage(WebImage(android.net.Uri.parse(it))) }
        }
        return MediaInfo.Builder(url).setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(t.mime.ifBlank { "audio/mpeg" }).setMetadata(meta).setStreamDuration(t.durationMs).build()
    }

    private suspend fun chromecastLoad(startMs: Long) {
        // Ждём, пока сессия с устройством установится.
        repeat(40) {
            val client = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
            if (client != null) {
                val items = queue.mapNotNull { t -> mediaInfo(t)?.let { MediaQueueItem.Builder(it).build() } }
                val data = MediaLoadRequestData.Builder()
                    .setQueueData(MediaQueueData.Builder().setItems(items).setStartIndex(index).build())
                    .setCurrentTime(startMs).setAutoplay(true).build()
                client.load(data)
                return
            }
            delay(250)
        }
        Diag.log("cast", "Chromecast не ответил")
        _state.value = null
    }

    private suspend fun dlnaLoad(device: CastDevice, startMs: Long) {
        val t = queue.getOrNull(index) ?: return
        val url = server.trackUrl(t.id) ?: return
        val ok = withContext(Dispatchers.IO) {
            Dlna.setUri(device.controlUrl, url, t, server.artUrl(t.id)) && Dlna.play(device.controlUrl)
        }
        if (!ok) { Diag.log("cast", "DLNA: устройство отказалось играть ${t.mime}"); return }
        if (startMs > 1000) { delay(1500); withContext(Dispatchers.IO) { Dlna.seek(device.controlUrl, startMs) } }
        _state.value = _state.value?.copy(track = t, playing = true, positionMs = startMs, durationMs = t.durationMs)
    }

    private fun startPolling() {
        poll?.cancel()
        poll = scope.launch {
            var wasPlaying = false
            while (isActive) {
                delay(1000)
                val s = _state.value ?: break
                when (s.device.kind) {
                    CastKind.CHROMECAST -> {
                        val client = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: continue
                        val item = client.currentItem
                        val i = item?.let { cur -> client.mediaQueue.indexOfItemWithId(cur.itemId) } ?: -1
                        if (i >= 0) index = i
                        _state.value = s.copy(
                            track = queue.getOrNull(index), playing = client.isPlaying,
                            positionMs = client.approximateStreamPosition, durationMs = client.streamDuration.takeIf { it > 0 } ?: s.durationMs,
                        )
                    }
                    CastKind.DLNA -> {
                        val (pos, dur, transport) = withContext(Dispatchers.IO) { Dlna.status(s.device.controlUrl) }
                        val playing = transport == "PLAYING" || transport == "TRANSITIONING"
                        // Трек закончился сам — отправляем следующий.
                        if (wasPlaying && transport == "STOPPED" && (dur <= 0 || pos == 0L || pos >= dur - 3000)) {
                            if (index < queue.lastIndex) { index++; dlnaLoad(s.device, 0) } else _state.value = s.copy(playing = false)
                            wasPlaying = false
                            continue
                        }
                        wasPlaying = playing
                        _state.value = s.copy(playing = playing, positionMs = pos, durationMs = if (dur > 0) dur else s.durationMs)
                    }
                }
            }
        }
    }

    fun togglePlay() {
        val s = _state.value ?: return
        scope.launch {
            when (s.device.kind) {
                CastKind.CHROMECAST -> castContext?.sessionManager?.currentCastSession?.remoteMediaClient?.togglePlayback()
                CastKind.DLNA -> withContext(Dispatchers.IO) { if (s.playing) Dlna.pause(s.device.controlUrl) else Dlna.play(s.device.controlUrl) }
            }
            _state.value = s.copy(playing = !s.playing)
        }
    }

    fun next() = skip(+1)
    fun previous() = skip(-1)

    private fun skip(d: Int) {
        val s = _state.value ?: return
        val ni = (index + d).coerceIn(0, queue.lastIndex)
        if (ni == index) return
        index = ni
        scope.launch {
            when (s.device.kind) {
                CastKind.CHROMECAST -> {
                    val c = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
                    if (d > 0) c?.queueNext(null) else c?.queuePrev(null)
                }
                CastKind.DLNA -> dlnaLoad(s.device, 0)
            }
        }
    }

    fun seek(ms: Long) {
        val s = _state.value ?: return
        scope.launch {
            when (s.device.kind) {
                CastKind.CHROMECAST -> castContext?.sessionManager?.currentCastSession?.remoteMediaClient
                    ?.seek(MediaSeekOptions.Builder().setPosition(ms).build())
                CastKind.DLNA -> withContext(Dispatchers.IO) { Dlna.seek(s.device.controlUrl, ms) }
            }
            _state.value = s.copy(positionMs = ms)
        }
    }

    /** Остановить трансляцию. Возвращает позицию — чтобы продолжить на телефоне. */
    fun stop(): Pair<Int, Long> {
        val s = _state.value
        val result = index to (s?.positionMs ?: 0L)
        poll?.cancel()
        if (s != null) scope.launch {
            when (s.device.kind) {
                CastKind.CHROMECAST -> castContext?.sessionManager?.endCurrentSession(true)
                CastKind.DLNA -> withContext(Dispatchers.IO) { Dlna.stop(s.device.controlUrl) }
            }
        }
        _state.value = null
        return result
    }
}

/** DLNA / UPnP: поиск рендереров (SSDP) и команды AVTransport (SOAP). */
object Dlna {
    private const val ST = "urn:schemas-upnp-org:device:MediaRenderer:1"
    private const val AVT = "urn:schemas-upnp-org:service:AVTransport:1"

    fun discover(context: Context): List<CastDevice> {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = wifi?.createMulticastLock("glow-ssdp")?.apply { setReferenceCounted(false); acquire() }
        val locations = LinkedHashSet<String>()
        try {
            MulticastSocket().use { sock ->
                sock.soTimeout = 1200
                val msg = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $ST\r\n\r\n".toByteArray()
                val group = InetAddress.getByName("239.255.255.250")
                repeat(2) { sock.send(DatagramPacket(msg, msg.size, group, 1900)) }
                val buf = ByteArray(4096)
                val end = System.currentTimeMillis() + 3500
                while (System.currentTimeMillis() < end) {
                    val p = DatagramPacket(buf, buf.size)
                    try { sock.receive(p) } catch (_: java.net.SocketTimeoutException) { continue }
                    val text = String(p.data, 0, p.length)
                    text.lineSequence().firstOrNull { it.startsWith("location:", true) }
                        ?.substringAfter(':')?.trim()?.let { locations += it }
                }
            }
        } catch (e: Exception) {
            Diag.error("dlna", e)
        } finally {
            runCatching { lock?.release() }
        }
        return locations.mapNotNull { describe(it) }
    }

    /** Читает описание устройства: имя и адрес управления AVTransport. */
    private fun describe(location: String): CastDevice? = runCatching {
        val xml = get(location) ?: return null
        val name = tag(xml, "friendlyName") ?: "Устройство"
        val services = Regex("<service>(.*?)</service>", RegexOption.DOT_MATCHES_ALL).findAll(xml).map { it.groupValues[1] }
        val avt = services.firstOrNull { it.contains("AVTransport") } ?: return null
        val control = tag(avt, "controlURL") ?: return null
        val base = tag(xml, "URLBase")?.trimEnd('/') ?: URL(location).let { "${it.protocol}://${it.host}:${it.port}" }
        val url = if (control.startsWith("http")) control else base + (if (control.startsWith("/")) control else "/$control")
        CastDevice("dlna:$location", name, CastKind.DLNA, controlUrl = url)
    }.getOrNull()

    private fun tag(xml: String, name: String): String? =
        Regex("<(?:\\w+:)?$name>(.*?)</(?:\\w+:)?$name>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)?.trim()

    private fun get(url: String): String? = runCatching {
        (URL(url).openConnection() as HttpURLConnection).run {
            connectTimeout = 3000; readTimeout = 4000
            inputStream.bufferedReader().use { it.readText() }.also { disconnect() }
        }
    }.getOrNull()

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun soap(control: String, action: String, args: String): String? = runCatching {
        val body = """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:$action xmlns:u="$AVT"><InstanceID>0</InstanceID>$args</u:$action></s:Body></s:Envelope>"""
        (URL(control).openConnection() as HttpURLConnection).run {
            requestMethod = "POST"; doOutput = true; connectTimeout = 3000; readTimeout = 5000
            setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            setRequestProperty("SOAPACTION", "\"$AVT#$action\"")
            outputStream.use { it.write(body.toByteArray()) }
            val ok = responseCode in 200..299
            val text = (if (ok) inputStream else errorStream)?.bufferedReader()?.use { it.readText() }
            disconnect()
            if (!ok) { Diag.log("dlna", "$action → $responseCode"); null } else text ?: ""
        }
    }.getOrNull()

    fun setUri(control: String, url: String, t: Track, art: String?): Boolean {
        val mime = t.mime.ifBlank { "audio/mpeg" }
        val didl = """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/"><item id="${t.id}" parentID="0" restricted="1"><dc:title>${esc(t.title)}</dc:title><upnp:artist>${esc(t.artist)}</upnp:artist><upnp:album>${esc(t.album)}</upnp:album>${art?.let { "<upnp:albumArtURI>${esc(it)}</upnp:albumArtURI>" } ?: ""}<upnp:class>object.item.audioItem.musicTrack</upnp:class><res protocolInfo="http-get:*:$mime:*">${esc(url)}</res></item></DIDL-Lite>"""
        return soap(control, "SetAVTransportURI", "<CurrentURI>${esc(url)}</CurrentURI><CurrentURIMetaData>${esc(didl)}</CurrentURIMetaData>") != null
    }

    fun play(control: String) = soap(control, "Play", "<Speed>1</Speed>") != null
    fun pause(control: String) = soap(control, "Pause", "") != null
    fun stop(control: String) = soap(control, "Stop", "") != null

    fun seek(control: String, ms: Long): Boolean {
        val s = ms / 1000
        val t = "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60)
        return soap(control, "Seek", "<Unit>REL_TIME</Unit><Target>$t</Target>") != null
    }

    /** Позиция, длительность (мс) и состояние: PLAYING / PAUSED_PLAYBACK / STOPPED / TRANSITIONING. */
    fun status(control: String): Triple<Long, Long, String> {
        val pos = soap(control, "GetPositionInfo", "")
        val tr = soap(control, "GetTransportInfo", "")
        fun ms(v: String?): Long {
            val p = v?.split(':')?.mapNotNull { it.substringBefore('.').toLongOrNull() } ?: return 0
            return if (p.size == 3) (p[0] * 3600 + p[1] * 60 + p[2]) * 1000 else 0
        }
        return Triple(ms(pos?.let { tag(it, "RelTime") }), ms(pos?.let { tag(it, "TrackDuration") }), tr?.let { tag(it, "CurrentTransportState") } ?: "")
    }
}

@Suppress("unused")
private val keepMediaControl = MediaControlIntent.CATEGORY_REMOTE_PLAYBACK
