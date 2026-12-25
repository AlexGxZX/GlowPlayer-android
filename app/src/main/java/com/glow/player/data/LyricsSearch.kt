package com.glow.player.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.roundToInt

/** Где Glow ищет тексты. Порядок — порядок опроса, как на ПК. [plain] — там только текст без времени строк. */
enum class LyricsBase(val id: String, val title: String, val about: String, val plain: Boolean = false) {
    LRCLIB("lrclib", "LRCLIB", "Открытая база, чаще всего с таймингом"),
    YANDEX("yandex", "Яндекс Музыка", "Нужны вход и подписка Плюс"),
    BINI("bini", "BiniLyrics", "Бывает подсветка по словам"),
    KUGOU("kugou", "KuGou", "Много русских и узбекских песен"),
    NETEASE("netease", "NetEase", "Большой азиатский каталог"),
    GENIUS("genius", "Genius", "Обычный текст, без тайминга", plain = true),
    OVH("ovh", "lyrics.ovh", "Обычный текст, запасной источник", plain = true),
}

/** Найденный текст. [duration] в секундах, 0 — база её не сообщает. */
data class LyricsHit(val base: LyricsBase, val artist: String, val title: String, val duration: Double, val synced: Boolean, val text: String) {
    /** Время стоит у каждого слова — будет караоке. */
    val byWord: Boolean get() = synced && WORD.containsMatchIn(text)

    private companion object { val WORD = Regex("<\\d{1,2}:\\d{2}") }
}

/**
 * 2.4.1: поиск текста в нескольких базах — перенос с ПК (net.rs, lyrdb.rs, genius.rs), те же правила отбора.
 * Сбой одной базы остальным не мешает. Musixmatch не перенесён: без настоящего ключа он отдаёт чужие тексты.
 */
object LyricsSearch {
    private const val UA = "Glow/2.4 (Android music player)"
    /** Насколько может отличаться длина песни, чтобы метки времени ещё подходили. */
    private const val SAME_LEN = 4.0

    /** Причина, понятная человеку: «не отвечает», «нет связи», «ошибка сервера 503». */
    class Failed(message: String) : IOException(message)

    // ---------------------------------------------------------------- HTTP

    private fun url(base: String, vararg q: Pair<String, String>) =
        if (q.isEmpty()) base else base + "?" + q.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }

    /** null — 404: такой песни нет. */
    private fun get(url: String, max: Int = 2 * 1024 * 1024, referer: String? = null): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 12_000
            c.setRequestProperty("User-Agent", UA)
            if (referer != null) c.setRequestProperty("Referer", referer)
            val code = c.responseCode
            if (code == 404) return null
            if (code !in 200..299) throw Failed("ошибка сервера $code")
            val out = ByteArrayOutputStream()
            c.inputStream.use { s ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = s.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > max) throw Failed("изменился формат ответа")
                }
            }
            return out.toString("UTF-8")
        } finally {
            c.disconnect()
        }
    }

    private fun json(url: String, referer: String? = null): JSONObject = JSONObject(get(url, referer = referer) ?: "{}")

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    /** optString отдаёт «null» строкой. */
    private fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k)

    private fun reason(e: Throwable): String = when (e) {
        is Failed -> e.message.orEmpty()
        is SocketTimeoutException -> "не отвечает"
        is JSONException -> "изменился формат ответа"
        is IOException -> "нет связи"
        else -> "изменился формат ответа"
    }

    // ---------------------------------------------------------------- та же песня?

    private fun loose(s: String): String = s.lowercase().substringBefore('(').substringBefore('[').substringBefore(" feat")
        .replace('ё', 'е').filter { it.isLetterOrDigit() }

    internal fun sameTitle(a: String, b: String): Boolean {
        val x = loose(a)
        val y = loose(b)
        return x.isNotEmpty() && y.isNotEmpty() && (x == y || x in y || y in x)
    }

    private fun latin(s: String) = s.any { it in 'a'..'z' || it in 'A'..'Z' }

    /** Разные алфавиты («Кино» и «Kino») сравнить нельзя — верим названию. */
    private fun sameArtist(theirs: String, ours: String) = ours.isBlank() || theirs.isEmpty() || latin(theirs) != latin(ours) ||
        sameTitle(theirs, ours) || sameTitle(ours.split(',', ';', '&', '/').first(), theirs)

    /** Имя латиницей («Zemfira») с нашим не сравнить, тогда длина должна совпасть точнее. */
    internal fun matches(who: String, name: String, len: Double, artist: String, title: String, duration: Double, limit: Double = SAME_LEN): Boolean {
        if (!sameTitle(name, title) || !sameArtist(who, artist)) return false
        val known = duration > 0 && len > 0
        if (artist.isNotBlank() && latin(who) != latin(artist)) return known && abs(len - duration) <= 2
        return !known || abs(len - duration) <= limit
    }

    private val times = Regex("\\[[^\\]]*]|<[^>]*>")

    /** Текст без меток: у версии другой длины время строк не подходит. */
    internal fun stripTimes(text: String) = text.lines().joinToString("\n") { it.replace(times, "").trim() }.trim()

    /** «Подключите подписку на Плюс, чтобы видеть тексты песен» вместо текста. */
    internal fun isStub(text: String): Boolean {
        val t = stripTimes(text).lowercase()
        fun has(vararg w: String) = w.any { it in t }
        return t.length < 300 && has("подписк", "подпиш", "subscri") && has("плюс", "plus", "premium", "премиум") && has("текст", "lyrics")
    }

    private val noise = listOf("remaster", "version", "edit", "mix", "live", "mono", "stereo", "deluxe", "bonus", "explicit", "feat", "ft.", "radio", "original", "demo", "remix")

    /** Как в тегах и очищенно: без номера трека, «(Remastered 2011)», «- Live», «feat. …», только первый исполнитель. */
    fun variants(artist: String, title: String): List<Pair<String, String>> {
        val a0 = artist.trim()
        val t0 = title.trim()
        var a = a0
        var t = t0.replace(Regex("^\\d{1,3}\\s*[.\\-_)]+\\s*(?=\\S)"), "")
        if (a.isEmpty() || "unknown" in a.lowercase() || "неизвестн" in a.lowercase()) {
            val cut = Regex("\\s+[-–—]\\s+").find(t)
            a = if (cut != null) t.substring(0, cut.range.first).trim() else ""
            if (cut != null) t = t.substring(cut.range.last + 1).trim()
        }
        var t2 = t.replace(Regex("\\([^()]*\\)|\\[[^\\[\\]]*]")) { m -> if (noise.any { it in m.value.lowercase() }) "" else m.value }
            .replace(Regex("\\s+"), " ").trim()
        Regex("\\s[-–—]\\s").find(t2)?.let { m ->
            val tail = t2.substring(m.range.last + 1).lowercase()
            if (noise.any { it in tail } || (tail.any(Char::isDigit) && tail.length < 25)) t2 = t2.substring(0, m.range.first).trim()
        }
        t2 = t2.replace(Regex("\\s(feat|ft)\\.?\\s.*$", RegexOption.IGNORE_CASE), "").trim()
        val a2 = a.split(Regex("[,;/]| & | feat| ft\\.| x | и ", RegexOption.IGNORE_CASE)).first().trim()
        return (listOf(a0 to t0) + listOf(a to t2, a2 to t2).filter { it.second.isNotEmpty() }).distinct()
    }

    // ---------------------------------------------------------------- поиск

    /** Варианты из одной базы. Блокирует поток. */
    private fun ask(base: LyricsBase, artist: String, title: String, duration: Double, max: Int): List<LyricsHit> = when (base) {
        LyricsBase.LRCLIB -> lrclib(artist, title, duration, max)
        LyricsBase.YANDEX -> yandex(artist, title, duration, max)
        LyricsBase.BINI -> bini(artist, title, duration, max)
        LyricsBase.KUGOU -> kugou(artist, title, duration, max)
        LyricsBase.NETEASE -> netease(artist, title, duration)
        LyricsBase.GENIUS -> genius(artist, title, max)
        LyricsBase.OVH -> ovh(artist, title)
    }.filter { it.text.isNotBlank() && !isStub(it.text) }.distinctBy { it.text }

    /** Ниже — лучше: с таймингом и ближе по длине. */
    fun score(h: LyricsHit, duration: Double): Double =
        (if (h.synced) 0.0 else 1000.0) + (if (duration > 0 && h.duration > 0) abs(h.duration - duration) else 30.0)

    /** Ручной поиск: все базы сразу, [onAnswer] — по мере ответов (в потоке вызвавшего). Ошибка — причина словами. */
    suspend fun candidates(
        artist: String, title: String, duration: Double, bases: List<LyricsBase>,
        onAnswer: (LyricsBase, List<LyricsHit>, String?) -> Unit,
    ) = coroutineScope {
        bases.forEach { b ->
            launch {
                val r = withContext(Dispatchers.IO) { runCatching { ask(b, artist.trim(), title.trim(), duration, if (b == LyricsBase.LRCLIB) 8 else 3) } }
                currentCoroutineContext().ensureActive()
                r.exceptionOrNull()?.let { Diag.log("тексты", "${b.title}: ${it.message}") }
                onAnswer(b, r.getOrDefault(emptyList()), r.exceptionOrNull()?.let(::reason))
            }
        }
    }

    /** Итог автоматического поиска: текст или «не нашлось»; [failed] — какая-то база не ответила, стоит спросить ещё. */
    class Found(val hit: LyricsHit?, val failed: Boolean)

    /** Лучший текст сам: сначала первая база, потом остальные с таймингом разом, в конце — обычные тексты. */
    suspend fun find(track: Track, bases: List<LyricsBase>): Found = withContext(Dispatchers.IO) {
        val secs = track.durationMs / 1000.0
        val (plainBases, timed) = bases.partition { it.plain }
        val waves = (listOf(timed.take(1), timed.drop(1)) + plainBases.map { listOf(it) }).filter { it.isNotEmpty() }
        val dead = HashSet<LyricsBase>()
        var plain: LyricsHit? = null
        for ((a, t) in variants(track.artist, track.title)) for (wave in waves) {
            val alive = wave.filter { it !in dead && !(plain != null && it.plain) }
            val answers = coroutineScope { alive.map { b -> async { b to runCatching { ask(b, a, t, secs, 1) } } }.map { it.await() } }
            for ((b, r) in answers) {
                val hit = r.getOrElse { dead += b; null }?.minByOrNull { score(it, secs) } ?: continue
                // Время строк от песни другой длины только сбивает: остаются слова.
                if (hit.synced && (secs <= 0 || hit.duration <= 0 || abs(hit.duration - secs) <= SAME_LEN)) return@withContext Found(hit, false)
                if (plain == null) plain = if (hit.synced) hit.copy(synced = false, text = stripTimes(hit.text)) else hit
            }
        }
        Found(plain, dead.any { it != LyricsBase.OVH && it != LyricsBase.YANDEX })
    }

    // ---------------------------------------------------------------- LRCLIB

    private fun lrclib(artist: String, title: String, duration: Double, max: Int): List<LyricsHit> {
        fun list(vararg q: Pair<String, String>) = JSONArray(get(url("https://lrclib.net/api/search", *q)) ?: "[]").objects().mapNotNull { o ->
            val synced = o.str("syncedLyrics")
            val text = synced.ifBlank { o.str("plainLyrics") }
            if (text.isBlank() || !sameTitle(o.str("trackName"), title)) null
            else LyricsHit(LyricsBase.LRCLIB, o.str("artistName"), o.str("trackName"), o.optDouble("duration", 0.0), synced.isNotBlank(), text)
        }
        // Второй запрос одной строкой выручает, когда исполнитель записан иначе; там длина должна совпасть.
        val exact = list("track_name" to title, "artist_name" to artist).filter { duration <= 0 || max > 1 || abs(it.duration - duration) <= 60 }
        val found = exact.ifEmpty { list("q" to "$artist $title".trim()).filter { sameArtist(it.artist, artist) || (duration > 0 && abs(it.duration - duration) <= 3) } }
        return found.sortedBy { score(it, duration) }.take(max)
    }

    // ---------------------------------------------------------------- Яндекс

    private fun yandex(artist: String, title: String, duration: Double, max: Int): List<LyricsHit> =
        Yandex.lyricTracks("$artist $title".trim())
            .filter { sameTitle(it.title, title) && sameArtist(it.artist, artist) && (duration <= 0 || max > 1 || it.duration <= 0 || abs(it.duration - duration) <= SAME_LEN) }
            .sortedBy { (if (it.synced) 0.0 else 100.0) + if (duration > 0) abs(it.duration - duration) else 0.0 }
            .take(max)
            .mapNotNull { t ->
                val (text, synced) = Yandex.lyrics(t.id) ?: return@mapNotNull null
                if (isStub(text)) throw Failed("тексты только с подпиской Плюс")
                LyricsHit(LyricsBase.YANDEX, t.artist, t.title, t.duration, synced, text)
            }

    // ---------------------------------------------------------------- KuGou

    private val kugouCredits = listOf(
        "作词", "作詞", "作曲", "编曲", "編曲", "制作", "混音", "母带", "和声", "监制", "词：", "曲：",
        "lyrics by", "composed by", "written by", "produced by", "arranged by", "music by",
    )
    private val timed = Regex("^\\[\\d.*")

    /** Без заголовка, строки «Исполнитель - Песня» и авторов. null — текста нет («инструментал»). */
    internal fun kugouClean(raw: String, artist: String, title: String): String? {
        val out = ArrayList<String>()
        var texts = 0
        for (l in raw.removePrefix("\uFEFF").lines()) {
            val line = l.trim()
            if (!timed.matches(line)) {
                // Из заголовка нужен только сдвиг времени.
                if (line.startsWith("[offset:") && line != "[offset:0]") out += line
                continue
            }
            val body = line.substringAfterLast(']').trim().lowercase()
            if (kugouCredits.any { body.startsWith(it) }) continue
            if (texts == 0 && " - " in body && title.trim().lowercase() in body && artist.trim().lowercase() in body) continue
            if ("纯音乐" in body) return null
            if (body.isNotEmpty()) texts++
            out += entities(line)
        }
        return if (texts >= 3) out.joinToString("\n") else null
    }

    private fun kugouSearch(vararg q: Pair<String, String>) =
        json(url("https://lyrics.kugou.com/search", "ver" to "1", "man" to "yes", "client" to "pc", *q)).optJSONArray("candidates").objects()

    private fun kugouText(c: JSONObject, artist: String, title: String): String? {
        val key = c.str("accesskey").ifBlank { return null }
        val v = json(url("https://lyrics.kugou.com/download", "ver" to "1", "client" to "pc", "fmt" to "lrc", "charset" to "utf8", "id" to c.str("id"), "accesskey" to key))
        return kugouClean(String(Base64.decode(v.str("content"), Base64.DEFAULT), Charsets.UTF_8), artist, title)
    }

    private fun kugou(artist: String, title: String, duration: Double, max: Int): List<LyricsHit> {
        val out = ArrayList<LyricsHit>()
        fun add(who: String, name: String, len: Double, text: String?) {
            if (text != null && out.none { it.text == text }) out += LyricsHit(LyricsBase.KUGOU, who.replace("、", ", "), name, len, true, text)
        }
        // Сразу по базе текстов.
        val q = arrayListOf("keyword" to "$artist - $title".trim(' ', '-'))
        if (duration > 0) q += "duration" to (duration * 1000).toLong().toString()
        kugouSearch(*q.toTypedArray())
            .filter { matches(it.str("singer"), it.str("song"), it.optDouble("duration", 0.0) / 1000, artist, title, duration) }
            .take(max + 1)
            .forEach { c -> if (out.size < max) add(c.str("singer"), c.str("song"), c.optDouble("duration", 0.0) / 1000, kugouText(c, artist, title)) }
        // Потом по каталогу песен: текст ищется по отпечатку песни.
        // Длинный запрос кириллицей KuGou часто не понимает, поэтому второй раз — только исполнитель.
        for ((word, size) in listOf("$artist $title".trim() to "10", artist to "50")) {
            if (word.isBlank() || out.isNotEmpty()) continue
            json(url("https://mobileservice.kugou.com/api/v3/search/song", "version" to "9108", "plat" to "0", "pagesize" to size, "showtype" to "0", "keyword" to word))
                .optJSONObject("data")?.optJSONArray("info").objects()
                .filter { it.str("hash").isNotEmpty() && matches(it.str("singername"), it.str("songname"), it.optDouble("duration", 0.0), artist, title, duration) }
                .take(max + 1)
                .forEach { s ->
                    if (out.size < max) kugouSearch("hash" to s.str("hash")).firstOrNull()
                        ?.let { add(s.str("singername"), s.str("songname"), s.optDouble("duration", 0.0), kugouText(it, artist, title)) }
                }
        }
        return out
    }

    // ---------------------------------------------------------------- BiniLyrics (TTML)

    private fun bini(artist: String, title: String, duration: Double, max: Int): List<LyricsHit> {
        if (artist.isBlank() || title.isBlank()) return emptyList()
        return json(url("https://lyrics-api.binimum.org/", "track" to title, "artist" to artist)).optJSONArray("results").objects()
            // Адрес приходит из ответа, поэтому ходим только на известный сервер.
            .filter { it.str("lyricsUrl").startsWith("https://lrc.red/") && matches(it.str("artist_name"), it.str("track_name"), it.optDouble("duration", 0.0), artist, title, duration, 60.0) }
            .sortedBy { r ->
                val len = r.optDouble("duration", 0.0)
                val diff = if (duration > 0 && len > 0) abs(len - duration) else 0.0
                (if (r.str("timing_type") == "none" || diff > SAME_LEN) 1000 else 0) + diff.roundToInt() * 2 + (if (r.str("timing_type") == "word") 0 else 3)
            }
            .take(max)
            .mapNotNull { r ->
                val (text, synced) = ttmlToLrc(get(r.str("lyricsUrl")) ?: return@mapNotNull null) ?: throw Failed("изменился формат ответа")
                val len = r.optDouble("duration", 0.0)
                val far = duration > 0 && len > 0 && abs(len - duration) > SAME_LEN
                LyricsHit(LyricsBase.BINI, r.str("artist_name"), r.str("track_name"), len, synced && !far, if (synced && far) stripTimes(text) else text)
            }
    }

    /** «17.407», «1:16.304», «1:02:03.4», «5s» → секунды. */
    private fun ttmlTime(s: String): Double? = s.removeSuffix("s").split(':').fold(0.0 as Double?) { acc, p -> p.toDoubleOrNull()?.let { (acc ?: return null) * 60 + it } }

    private fun attr(tag: String, name: String): String? = tag.substringAfter(" $name=\"", "").substringBefore('"').ifEmpty { null }

    private fun stamp(t: Double): String {
        val c = (t.coerceAtLeast(0.0) * 100).roundToInt()
        return "%02d:%02d.%02d".format(java.util.Locale.US, c / 6000, c / 100 % 60, c % 100)
    }

    /** TTML → LRC, у текстов по словам ещё и <время>слово. Второе — есть ли время. */
    internal fun ttmlToLrc(xml: String): Pair<String, Boolean>? {
        var p = xml.indexOf("<body").takeIf { it >= 0 } ?: return null
        val out = ArrayList<String>()
        var synced = false
        var line: StringBuilder? = null
        var at: Double? = null
        // Открытые <span>: время (пока не записано) и «пропустить» для переводов и транслита.
        class Span(var time: Double?, val skip: Boolean)
        val spans = ArrayList<Span>()
        while (true) {
            val i = xml.indexOf('<', p)
            if (i < 0) break
            val l = line
            if (l != null && i > p && spans.none { it.skip }) {
                spans.lastOrNull()?.let { s -> s.time?.let { l.append('<').append(stamp(it)).append('>') }; s.time = null }
                l.append(entities(xml.substring(p, i)).replace(Regex("[<>\\n]"), " "))
            }
            val end = xml.indexOf('>', i)
            if (end < 0) return null
            val tag = xml.substring(i + 1, end)
            p = end + 1
            val closed = tag.endsWith('/')
            when (tag.takeWhile { it != ' ' && it != '\n' }.removeSuffix("/")) {
                "p" -> if (!closed) { at = attr(tag, "begin")?.let(::ttmlTime); line = StringBuilder(); spans.clear() }
                "span" -> if (!closed) spans += Span(attr(tag, "begin")?.let(::ttmlTime), attr(tag, "ttm:role").let { it != null && it != "x-bg" })
                "/span" -> spans.removeLastOrNull2()
                "/p" -> {
                    val text = line?.toString()?.trim().orEmpty()
                    val t = at
                    if (text.isNotEmpty()) { if (t != null) { synced = true; out += "[${stamp(t)}]$text" } else out += text }
                    line = null
                }
                // Пустая строка между куплетами обычного текста.
                "/div" -> if (!synced && out.isNotEmpty()) out += ""
            }
        }
        val text = out.joinToString("\n").trim()
        return if (text.isEmpty()) null else text to synced
    }

    /** removeLast() из JDK 21 на старых Android нет. */
    private fun <T> ArrayList<T>.removeLastOrNull2() { if (isNotEmpty()) removeAt(size - 1) }

    // ---------------------------------------------------------------- NetEase

    private fun netease(artist: String, title: String, duration: Double): List<LyricsHit> {
        val ref = "https://music.163.com/"
        val songs = json(url("https://music.163.com/api/search/get", "s" to "$artist $title".trim(), "type" to "1", "limit" to "10"), ref)
            .optJSONObject("result")?.optJSONArray("songs").objects()
        fun len(o: JSONObject) = o.optDouble("duration", 0.0) / 1000
        fun who(o: JSONObject) = o.optJSONArray("artists").objects().joinToString(", ") { it.str("name") }
        val song = songs.filter { matches(who(it), it.str("name"), len(it), artist, title, duration) }
            .minByOrNull { if (duration > 0) abs(len(it) - duration) else 0.0 } ?: return emptyList()
        val v = json(url("https://music.163.com/api/song/lyric", "id" to song.optLong("id").toString(), "lv" to "1", "kv" to "1", "tv" to "-1"), ref)
        if (v.optBoolean("nolyric") || v.optBoolean("pureMusic")) return emptyList()
        val lines = v.optJSONObject("lrc")?.str("lyric").orEmpty().lines().filter { l -> l.substringAfterLast(']').trim().let { b -> kugouCredits.none { b.startsWith(it) } } }
        return listOf(LyricsHit(LyricsBase.NETEASE, who(song), song.str("name"), len(song), lines.count { timed.matches(it) } >= 2, lines.joinToString("\n").trim()))
    }

    // ---------------------------------------------------------------- Genius

    /** Genius пишет русские имена как «Кино (Kino)» — сравниваем и то, что в скобках. */
    private fun sameGenius(theirs: String, ours: String) = sameTitle(theirs, ours) || sameTitle(theirs.substringAfter('(', "").substringBefore(')'), ours)

    private fun genius(artist: String, title: String, max: Int): List<LyricsHit> =
        geniusHits(json(url("https://genius.com/api/search/song", "q" to "$artist $title".trim(), "per_page" to "10")), artist, title).take(max).mapNotNull { (who, name, link) ->
            val text = geniusText(get(link, 6 * 1024 * 1024) ?: return@mapNotNull null) ?: throw Failed("изменился формат ответа")
            LyricsHit(LyricsBase.GENIUS, who, name, 0.0, false, text)
        }

    internal fun geniusHits(v: JSONObject, artist: String, title: String): List<Triple<String, String, String>> {
        val sections = v.optJSONObject("response")?.optJSONArray("sections") ?: throw Failed("изменился формат ответа")
        return sections.objects().flatMap { it.optJSONArray("hits").objects() }.filter { it.str("type") == "song" }.mapNotNull { it.optJSONObject("result") }
            .filter { r ->
                r.str("url").startsWith("https://genius.com/") && !r.optBoolean("instrumental") && r.str("lyrics_state").let { it.isEmpty() || it == "complete" } &&
                    sameGenius(r.str("title"), title) &&
                    (artist.isBlank() || sameGenius(r.optJSONObject("primary_artist")?.str("name").orEmpty(), artist) || sameGenius(r.str("artist_names"), artist))
            }
            .map { Triple(it.optJSONObject("primary_artist")?.str("name").orEmpty(), it.str("title"), it.str("url")) }.distinctBy { it.third }
    }

    /** Текст со страницы песни. null — разметка незнакомая. */
    internal fun geniusText(page: String): String? {
        val raw = StringBuilder()
        var p = page.indexOf(CONTAINER)
        while (p >= 0) {
            val start = page.indexOf('>', p) + 1
            if (start == 0) break
            raw.append(htmlText(page, start)).append('\n')
            p = page.indexOf(CONTAINER, start)
        }
        if (raw.isBlank()) stateHtml(page)?.let { raw.append(htmlText(it, 0)) }
        val out = ArrayList<String>()
        for (l in entities(raw.toString()).lines()) {
            val line = l.trim().replace(Regex("\\s+"), " ").let { if (it.startsWith('[') && it.endsWith(']')) "" else it }
            if (line.isNotEmpty() || out.lastOrNull()?.isNotEmpty() == true) out += line
        }
        return out.joinToString("\n").trim().ifEmpty { null }
    }

    /** Тот же текст, но в данных страницы: window.__PRELOADED_STATE__ = JSON.parse('…'). */
    private fun stateHtml(page: String): String? {
        val js = page.substringAfter("__PRELOADED_STATE__ = JSON.parse('", "").ifEmpty { return null }
        val json = StringBuilder()
        var i = 0
        while (i < js.length && js[i] != '\'') {
            if (js[i] == '\\' && i + 1 < js.length) i++
            json.append(js[i++])
        }
        return runCatching { JSONObject(json.toString()) }.getOrNull()
            ?.optJSONObject("songPage")?.optJSONObject("lyricsData")?.optJSONObject("body")?.str("html")?.ifEmpty { null }
    }

    private const val CONTAINER = "data-lyrics-container=\"true\""
    private val void = setOf("br", "img", "hr", "input", "meta", "link", "wbr")

    /** Текст до закрытия тега, внутри которого начали; <br> — новая строка, служебные блоки пропускаются. */
    private fun htmlText(html: String, from: Int): String {
        val out = StringBuilder()
        var depth = 1
        var skip = -1
        var p = from
        while (true) {
            val i = html.indexOf('<', p)
            if (i < 0) return out.toString()
            if (skip < 0) out.append(html.substring(p, i).replace(Regex("[\\r\\n]"), " "))
            val e = html.indexOf('>', i)
            if (e < 0) return out.toString()
            val tag = html.substring(i + 1, e)
            p = e + 1
            val name = tag.trimStart('/').takeWhile { it.isLetterOrDigit() }.lowercase()
            if (name == "br" && skip < 0) out.append('\n')
            if (name.isEmpty() || name in void || tag.endsWith('/')) continue
            if (tag.startsWith('/')) {
                depth--
                if (depth <= skip) skip = -1
                if (depth <= 0) return out.toString()
            } else {
                if (skip < 0 && ("data-exclude-from-selection=\"true\"" in tag || "LyricsHeader" in tag)) skip = depth
                depth++
            }
        }
    }

    // ---------------------------------------------------------------- lyrics.ovh

    private fun ovh(artist: String, title: String): List<LyricsHit> {
        if (artist.isBlank() || title.isBlank()) return emptyList()
        fun part(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        val text = json("https://api.lyrics.ovh/v1/${part(artist)}/${part(title)}").str("lyrics").replace("\r\n", "\n").trim()
        return if (text.length > 20) listOf(LyricsHit(LyricsBase.OVH, artist, title, 0.0, false, text)) else emptyList()
    }

    // ----------------------------------------------------------------

    private val entity = Regex("&(#[xX][0-9a-fA-F]{1,6}|#\\d{1,7}|[a-z]{2,6});")

    internal fun entities(s: String): String = entity.replace(s) { m ->
        when (val n = m.groupValues[1]) {
            "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "
            else -> {
                val code = if (n.startsWith("#x", true)) n.drop(2).toIntOrNull(16) else if (n.startsWith('#')) n.drop(1).toIntOrNull() else null
                if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else m.value
            }
        }
    }
}
