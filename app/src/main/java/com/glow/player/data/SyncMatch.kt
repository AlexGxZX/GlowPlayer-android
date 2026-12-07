package com.glow.player.data

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/**
 * Синхронизация 2.0: трек в том виде, в каком устройства показывают его друг другу
 * (`GET /glow/v1/library`, протокол — docs/SYNC-PROTOCOL.md в репозитории ПК).
 */
@Immutable
data class RTrack(
    val id: String,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    /** Секунды. 0 — неизвестна. */
    val duration: Double = 0.0,
    val size: Long = 0L,
    /** Расширение заглавными: MP3, FLAC… */
    val format: String = "",
    val bitrate: Int = 0,
    val trackNo: Int = 0,
    val year: String = "",
    /** Имя файла с расширением. */
    val name: String = "",
    val mtime: Long = 0L,
    /** Лежит в папке Glow (скачан синхронизацией). */
    val glow: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("artist", artist).put("album", album)
        .put("album_artist", albumArtist).put("duration", duration).put("size", size)
        .put("format", format).put("bitrate", bitrate).put("track_no", trackNo).put("year", year)
        .put("name", name).put("mtime", mtime).put("glow", glow)

    companion object {
        fun fromJson(o: JSONObject) = RTrack(
            id = o.optString("id"),
            title = o.optString("title"),
            artist = o.optString("artist"),
            album = o.optString("album"),
            albumArtist = o.optString("album_artist"),
            duration = o.optDouble("duration", 0.0).takeIf { !it.isNaN() } ?: 0.0,
            size = o.optLong("size"),
            format = o.optString("format"),
            bitrate = o.optInt("bitrate"),
            trackNo = o.optInt("track_no"),
            year = o.optString("year"),
            name = o.optString("name"),
            mtime = o.optLong("mtime"),
            glow = o.optBoolean("glow"),
        )

        fun listFromJson(text: String): List<RTrack> {
            val a: JSONArray = JSONObject(text).optJSONArray("tracks") ?: return emptyList()
            return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(::fromJson) }
        }

        /** Трек телефона для ПК. id — MediaStore _ID. */
        fun of(t: Track): RTrack {
            val sec = t.durationMs / 1000.0
            return RTrack(
                id = t.id.toString(),
                title = t.title,
                artist = t.artist,
                album = t.album,
                albumArtist = t.albumArtist,
                duration = sec,
                size = t.sizeBytes,
                format = t.fileName.substringAfterLast('.', "").uppercase(),
                bitrate = if (sec > 0 && t.sizeBytes > 0) (t.sizeBytes * 8 / sec / 1000).toInt() else 0,
                trackNo = t.trackInDisc,
                year = if (t.year > 0) t.year.toString() else "",
                name = t.fileName,
                mtime = t.dateAdded,
                glow = t.folderPath.startsWith("Music/Glow", ignoreCase = true),
            )
        }
    }
}

/** Где лежит трек. */
enum class Where { PC, PHONE, BOTH }

/** Строка общего списка: один и тот же файл на ПК и/или телефоне. */
@Immutable
data class SyncItem(
    val key: String,
    val title: String,
    val artist: String,
    val album: String,
    val format: String,
    val duration: Double,
    val size: Long,
    val pc: RTrack?,
    val phone: RTrack?,
) {
    val where: Where get() = if (pc != null && phone != null) Where.BOTH else if (pc != null) Where.PC else Where.PHONE
}

/** Сверка медиатек — то же, что `mergeLibraries` в src/js/pure.js на ПК. Менять только вместе. */
object SyncMatch {
    private val brackets = Regex("""\s*[(\[][^)\]]*(remaster|version|edit|mix|live|mono|stereo|deluxe|bonus|explicit)[^)\]]*[)\]]""")
    private val nonWord = Regex("""[^\p{L}\p{N}]+""")

    private fun fold(s: String?): String = Normalizer.normalize(s.orEmpty().lowercase().replace('ё', 'е'), Normalizer.Form.NFKC)

    /** Название или исполнитель для сравнения: без регистра, «ё», скобок «(Remastered)» и знаков. */
    fun normTitle(s: String?): String = fold(s).replace(brackets, "").replace(nonWord, " ").trim()

    fun format(t: RTrack): String = t.format.ifBlank { t.name.substringAfterLast('.', "") }.uppercase()

    /** Формат + исполнитель + название. MP3 и FLAC одной песни — разные ключи. */
    fun key(t: RTrack): String = "${format(t)}|${normTitle(t.artist)}|${normTitle(t.title.ifBlank { t.name })}"

    private fun fname(t: RTrack) = t.name.substringAfterLast('/').substringAfterLast('\\').lowercase()

    /** Длительность 0 — неизвестна, по ней не отсекаем. */
    private fun close(a: Double, b: Double) = a <= 0.0 || b <= 0.0 || kotlin.math.abs(a - b) <= 2.0

    fun merge(pcTracks: List<RTrack>, phoneTracks: List<RTrack>): List<SyncItem> {
        val byKey = HashMap<String, MutableList<RTrack>>()
        val byFile = HashMap<String, RTrack>()
        for (p in phoneTracks) {
            byKey.getOrPut(key(p)) { ArrayList() }.add(p)
            if (p.size > 0) byFile["${fname(p)}|${p.size}"] = p
        }
        val used = HashSet<String>()
        val out = ArrayList<SyncItem>(pcTracks.size + phoneTracks.size)
        fun item(pc: RTrack?, phone: RTrack?): SyncItem {
            val t = pc ?: phone!!
            return SyncItem(key(t), t.title.ifBlank { t.name }, t.artist, t.album, format(t), t.duration, t.size, pc, phone)
        }
        for (t in pcTracks) {
            var m = byKey[key(t)]?.firstOrNull { it.id !in used && close(it.duration, t.duration) }
            if (m == null && t.size > 0) {
                val f = byFile["${fname(t)}|${t.size}"]
                if (f != null && f.id !in used && close(f.duration, t.duration)) m = f
            }
            if (m != null) used += m.id
            out += item(t, m)
        }
        for (p in phoneTracks) if (p.id !in used) out += item(null, p)
        return out
    }
}

/**
 * Обмен историей, оценками, избранным и плейлистами (`/glow/v1/data`) — тот же документ, что
 * `pcDataDoc`/`applyDataDoc` в src/js/pure.js на ПК. Треки — по id документа со ссылкой,
 * получатель сам находит у себя тот же файл (правила [SyncMatch.merge]). Только для треков на обоих.
 */
object SyncData {
    private fun usable(t: Track) = !t.isCue && t.fileName.isNotBlank()

    fun build(
        tracks: List<Track>,
        favorites: Set<String>,
        ratings: Map<Long, Int>,
        history: List<PlayEvent>,
        playlists: List<Playlist>,
    ): JSONObject {
        val byId = tracks.filter(::usable).associateBy { it.id }
        val refs = JSONObject()
        fun id(x: Long): String? {
            val t = byId[x] ?: return null
            val k = x.toString()
            if (!refs.has(k)) {
                val r = RTrack.of(t)
                refs.put(k, JSONObject().put("title", r.title).put("artist", r.artist).put("album", r.album)
                    .put("duration", r.duration).put("size", r.size).put("format", r.format).put("name", r.name))
            }
            return k
        }
        val favs = JSONArray().apply { favorites.mapNotNull { it.toLongOrNull()?.let(::id) }.forEach { put(it) } }
        val rates = JSONObject().apply { ratings.forEach { (k, v) -> if (v > 0) id(k)?.let { put(it, v) } } }
        val plays = JSONObject().apply { history.groupingBy { it.trackId }.eachCount().forEach { (k, n) -> id(k)?.let { put(it, n) } } }
        val hist = JSONArray().apply {
            history.takeLast(3000).forEach { e -> id(e.trackId)?.let { put(JSONObject().put("id", it).put("t", e.at / 1000)) } }
        }
        val pls = JSONArray().apply {
            playlists.forEach { p -> put(JSONObject().put("name", p.name).put("tracks", JSONArray(p.trackIds.mapNotNull(::id)))) }
        }
        return JSONObject().put("api", 1).put("kind", "glow-data").put("platform", "android")
            .put("favorites", favs).put("ratings", rates).put("plays", plays)
            .put("history", hist).put("playlists", pls).put("tracks", refs)
    }

    /** Что пришло, уже в своих id треков. */
    data class Incoming(
        val matched: Int,
        val favorites: List<Long>,
        val ratings: Map<Long, Int>,
        val history: List<PlayEvent>,
        val playlists: List<Pair<String, List<Long>>>,
    )

    fun parse(text: String, local: List<Track>): Incoming {
        val root = JSONObject(text)
        val refsObj = root.optJSONObject("tracks") ?: JSONObject()
        val refs = refsObj.keys().asSequence().mapNotNull { k -> refsObj.optJSONObject(k)?.let { RTrack.fromJson(it).copy(id = k) } }.toList()
        val mine = local.filter(::usable).map { RTrack.of(it) }
        val map = HashMap<String, Long>()
        for (m in SyncMatch.merge(refs, mine)) {
            val a = m.pc ?: continue
            val b = m.phone ?: continue
            b.id.toLongOrNull()?.let { id -> map[a.id] = id }
        }
        fun ids(a: JSONArray?): List<Long> = a?.let { arr -> (0 until arr.length()).mapNotNull { map[arr.optString(it)] } } ?: emptyList()
        val rates = HashMap<Long, Int>()
        root.optJSONObject("ratings")?.let { o -> o.keys().forEach { k -> map[k]?.let { id -> rates[id] = o.optInt(k).coerceIn(0, 5) } } }
        val hist = root.optJSONArray("history")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val id = map[o.optString("id")] ?: return@mapNotNull null
                val t = o.optLong("t")
                if (t > 0) PlayEvent(id, t * 1000) else null
            }
        } ?: emptyList()
        val pls = root.optJSONArray("playlists")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name").trim()
                if (name.isEmpty()) null else name to ids(o.optJSONArray("tracks"))
            }
        } ?: emptyList()
        return Incoming(map.size, ids(root.optJSONArray("favorites")).distinct(), rates, hist, pls)
    }
}
