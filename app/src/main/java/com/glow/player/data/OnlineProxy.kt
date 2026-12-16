package com.glow.player.data

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * 2.2: «Прокси для онлайн-функций» (Яндекс Музыка, тексты, обложки, обновления).
 * Локальная сеть (синхронизация с ПК, Chromecast, DLNA) всегда идёт напрямую.
 * Формат: `хост:порт` или `http://хост:порт` — HTTP-прокси, `socks5://хост:порт` — SOCKS.
 */
object OnlineProxy {
    private val original: ProxySelector? = ProxySelector.getDefault()
    @Volatile private var current = ""

    /** Разбор строки настройки: null — пусто или с ошибкой. */
    fun parse(spec: String): Proxy? {
        val s = spec.trim()
        if (s.isEmpty()) return null
        val socks = s.startsWith("socks", ignoreCase = true)
        val rest = s.substringAfter("://", s).trimEnd('/')
        val host = rest.substringBeforeLast(':').trim()
        val port = rest.substringAfterLast(':', "").toIntOrNull() ?: return null
        if (host.isEmpty() || port !in 1..65535) return null
        return Proxy(if (socks) Proxy.Type.SOCKS else Proxy.Type.HTTP, InetSocketAddress.createUnresolved(host, port))
    }

    @Synchronized
    fun apply(spec: String) {
        if (spec == current) return
        current = spec
        val proxy = parse(spec)
        if (proxy == null) {
            ProxySelector.setDefault(original)
            return
        }
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI?): List<Proxy> {
                val host = uri?.host.orEmpty()
                return if (host.isEmpty() || isLocal(host)) listOf(Proxy.NO_PROXY) else listOf(proxy)
            }

            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {}
        })
    }

    private fun isLocal(h: String): Boolean {
        val host = h.lowercase().trim('[', ']')
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".lan")) return true
        if (host == "::1" || host.startsWith("fe80:") || host.startsWith("fc") || host.startsWith("fd")) return host.contains(':')
        val p = host.split('.').mapNotNull { it.toIntOrNull() }
        if (p.size != 4) return false
        return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31) || (p[0] == 169 && p[1] == 254)
    }
}
