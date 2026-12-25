package com.glow.player.data

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Глава видео: начало (мс) и название. */
data class Chapter(val startMs: Long, val title: String)

/**
 * 2.4: главы видео. Media3 их не отдаёт, поэтому читаем сами:
 * MP4/MOV — список Nero (`moov/udta/chpl`) или дорожка глав QuickTime (`tref/chap`), MKV/WebM — элемент Chapters.
 * Читаются только заголовки, сам фильм в память не попадает.
 */
object VideoChapters {
    /** Чтение из произвольного места файла. */
    interface Source {
        val size: Long
        /** Ровно [n] байт с позиции [pos]; меньше — ошибка. */
        fun read(pos: Long, n: Int): ByteArray
    }

    private const val MAX_BLOCK = 16 * 1024 * 1024
    private const val MAX_CHAPTERS = 500

    suspend fun load(context: Context, uri: Uri): List<Chapter> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { fd -> read(channelSource(fd)) }
        }.onFailure { Diag.log("видео", "главы: ${it.message}") }.getOrNull() ?: emptyList()
    }

    private fun channelSource(fd: ParcelFileDescriptor): Source {
        val ch: FileChannel = FileInputStream(fd.fileDescriptor).channel
        return object : Source {
            override val size = ch.size()
            override fun read(pos: Long, n: Int): ByteArray {
                if (n < 0 || n > MAX_BLOCK || pos < 0 || pos + n > size) throw IOException("за концом файла")
                val b = ByteBuffer.allocate(n)
                while (b.hasRemaining()) if (ch.read(b, pos + b.position()) < 0) throw IOException("файл оборван")
                return b.array()
            }
        }
    }

    fun read(src: Source): List<Chapter> {
        if (src.size < 16) return emptyList()
        val head = src.read(0, 8)
        val raw = if (be(head, 0, 4) == 0x1A45DFA3L) mkv(src) else mp4(src)
        return raw.asSequence().filter { it.startMs >= 0 }.sortedBy { it.startMs }.distinctBy { it.startMs }.take(MAX_CHAPTERS).toList()
    }

    private fun be(b: ByteArray, at: Int, n: Int): Long {
        var v = 0L
        for (i in 0 until n) v = (v shl 8) or (b[at + i].toLong() and 0xFF)
        return v
    }

    // ---------------------------------------------------------------- MP4

    private class Box(val type: String, val start: Long, val end: Long)

    private fun boxes(src: Source, from: Long, to: Long): List<Box> {
        val out = ArrayList<Box>()
        var p = from
        while (p + 8 <= to && out.size < 4096) {
            val h = src.read(p, 8)
            var size = be(h, 0, 4)
            var head = 8
            if (size == 1L) {
                size = be(src.read(p + 8, 8), 0, 8)
                head = 16
            } else if (size == 0L) size = to - p
            if (size < head || p + size > to) break
            out += Box(String(h, 4, 4, Charsets.ISO_8859_1), p + head, p + size)
            p += size
        }
        return out
    }

    private fun Source.child(b: Box, vararg path: String): Box? {
        var cur = b
        for (t in path) cur = boxes(this, cur.start, cur.end).firstOrNull { it.type == t } ?: return null
        return cur
    }

    private fun Source.body(b: Box): ByteArray {
        val n = b.end - b.start
        if (n > MAX_BLOCK) throw IOException("слишком большая таблица")
        return read(b.start, n.toInt())
    }

    private fun mp4(src: Source): List<Chapter> {
        val moov = boxes(src, 0, src.size).firstOrNull { it.type == "moov" } ?: return emptyList()
        val nero = runCatching { src.child(moov, "udta", "chpl")?.let { chpl(src.body(it)) } }.getOrNull().orEmpty()
        if (nero.size > 1) return nero
        return runCatching { chapterTrack(src, moov) }.getOrDefault(emptyList()).ifEmpty { nero }
    }

    /** Список Nero: время в единицах по 100 нс. */
    private fun chpl(b: ByteArray): List<Chapter> {
        val version = b[0].toInt()
        var p = if (version == 0) 4 else 8
        val count = b[p++].toInt() and 0xFF
        val out = ArrayList<Chapter>()
        repeat(count) {
            if (p + 9 > b.size) return out
            val t = be(b, p, 8) / 10_000
            val n = b[p + 8].toInt() and 0xFF
            p += 9
            if (p + n > b.size) return out
            out += Chapter(t, String(b, p, n, Charsets.UTF_8).trim())
            p += n
        }
        return out
    }

    /** Дорожка глав QuickTime: на неё ссылается `tref/chap` видео или звука, каждая глава — текстовый сэмпл. */
    private fun chapterTrack(src: Source, moov: Box): List<Chapter> {
        val traks = boxes(src, moov.start, moov.end).filter { it.type == "trak" }
        val ids = traks.mapNotNull { src.child(it, "tref", "chap") }.flatMap { c ->
            val b = src.body(c)
            (0 until b.size / 4).map { be(b, it * 4, 4) }
        }.toSet()
        if (ids.isEmpty()) return emptyList()
        for (tr in traks) {
            val tkhd = src.child(tr, "tkhd")?.let { src.body(it) } ?: continue
            val id = if (tkhd[0].toInt() == 1) be(tkhd, 20, 4) else be(tkhd, 12, 4)
            if (id !in ids) continue
            // У видео может быть и дорожка картинок к главам — нужна текстовая.
            val hdlr = src.child(tr, "mdia", "hdlr")?.let { src.body(it) } ?: continue
            if (String(hdlr, 8, 4, Charsets.ISO_8859_1) !in setOf("text", "sbtl")) continue
            val mdhd = src.child(tr, "mdia", "mdhd")?.let { src.body(it) } ?: continue
            val scale = (if (mdhd[0].toInt() == 1) be(mdhd, 20, 4) else be(mdhd, 12, 4)).coerceAtLeast(1)
            val stbl = src.child(tr, "mdia", "minf", "stbl") ?: continue
            val list = samples(src, stbl, scale)
            if (list.isNotEmpty()) return list
        }
        return emptyList()
    }

    private fun samples(src: Source, stbl: Box, scale: Long): List<Chapter> {
        val stts = src.child(stbl, "stts")?.let { src.body(it) } ?: return emptyList()
        val stsz = src.child(stbl, "stsz")?.let { src.body(it) } ?: return emptyList()
        val stsc = src.child(stbl, "stsc")?.let { src.body(it) } ?: return emptyList()
        val co64 = src.child(stbl, "co64")?.let { src.body(it) }
        val stco = co64 ?: src.child(stbl, "stco")?.let { src.body(it) } ?: return emptyList()
        val wide = if (co64 != null) 8 else 4

        val count = be(stsz, 8, 4).toInt().coerceIn(0, MAX_CHAPTERS)
        val same = be(stsz, 4, 4)
        val sizes = LongArray(count) { if (same > 0) same else be(stsz, 12 + it * 4, 4) }
        val times = LongArray(count)
        var i = 0
        var t = 0L
        for (e in 0 until be(stts, 4, 4).toInt()) {
            val n = be(stts, 8 + e * 8, 4)
            val d = be(stts, 12 + e * 8, 4)
            var k = 0L
            while (k < n && i < count) { times[i++] = t; t += d; k++ }
            if (i >= count) break
        }
        // Где лежит каждый сэмпл: чанк и сколько сэмплов в нём.
        val offsets = LongArray(count) { -1 }
        val chunks = be(stco, 4, 4).toInt()
        val groups = be(stsc, 4, 4).toInt()
        var s = 0
        var g = 0
        for (c in 1..chunks) {
            while (g + 1 < groups && be(stsc, 8 + (g + 1) * 12, 4) <= c) g++
            val per = be(stsc, 8 + g * 12 + 4, 4)
            var at = be(stco, 8 + (c - 1) * wide, wide)
            var k = 0L
            while (k < per && s < count) { offsets[s] = at; at += sizes[s]; s++; k++ }
            if (s >= count) break
        }
        return (0 until count).mapNotNull { n ->
            if (offsets[n] < 0 || sizes[n] < 2) return@mapNotNull null
            val b = src.read(offsets[n], sizes[n].coerceAtMost(4096).toInt())
            val len = be(b, 0, 2).toInt().coerceAtMost(b.size - 2)
            val utf16 = len >= 2 && be(b, 2, 2) in setOf(0xFEFFL, 0xFFFEL)
            Chapter(times[n] * 1000 / scale, String(b, 2, len, if (utf16) Charsets.UTF_16 else Charsets.UTF_8).trim())
        }
    }

    // ---------------------------------------------------------------- MKV / WebM

    private class El(val id: Long, val start: Long, val end: Long)

    /** Элемент EBML с позиции [p]: id, начало и конец содержимого. Неизвестный размер — до конца родителя. */
    private fun el(src: Source, p: Long, limit: Long): El? {
        if (p + 2 > limit) return null
        val h = src.read(p, minOf(12L, limit - p).toInt())
        val idLen = Integer.numberOfLeadingZeros(h[0].toInt() and 0xFF) - 24 + 1
        if (idLen > 4 || idLen >= h.size) return null
        val first = h[idLen].toInt() and 0xFF
        val szLen = Integer.numberOfLeadingZeros(first) - 24 + 1
        if (szLen > 8 || idLen + szLen > h.size) return null
        val mask = (1L shl (7 * szLen)) - 1
        val size = be(h, idLen, szLen) and mask
        val start = p + idLen + szLen
        val end = if (size == mask) limit else start + size
        return El(be(h, 0, idLen), start, end)
    }

    private inline fun each(src: Source, from: Long, to: Long, body: (El) -> Boolean) {
        var p = from
        var n = 0
        while (p < to && n++ < 200_000) {
            val e = el(src, p, to) ?: return
            if (!body(e)) return
            if (e.end <= p) return
            p = e.end
        }
    }

    private const val SEGMENT = 0x18538067L
    private const val SEEK_HEAD = 0x114D9B74L
    private const val SEEK = 0x4DBBL
    private const val SEEK_ID = 0x53ABL
    private const val SEEK_POS = 0x53ACL
    private const val CLUSTER = 0x1F43B675L
    private const val CHAPTERS = 0x1043A770L
    private const val EDITION = 0x45B9L
    private const val ATOM = 0xB6L
    private const val TIME_START = 0x91L
    private const val HIDDEN = 0x98L
    private const val DISPLAY = 0x80L
    private const val CH_STRING = 0x85L

    private fun Source.num(e: El): Long = read(e.start, (e.end - e.start).coerceIn(0, 8).toInt()).let { be(it, 0, it.size) }

    private fun mkv(src: Source): List<Chapter> {
        var seg: El? = null
        each(src, 0, src.size) { e -> if (e.id == SEGMENT) { seg = e; false } else true }
        val s = seg ?: return emptyList()
        val end = minOf(s.end, src.size)
        var chapters: El? = null
        var pointed = -1L
        each(src, s.start, end) { e ->
            when (e.id) {
                CHAPTERS -> { chapters = e; false }
                SEEK_HEAD -> {
                    each(src, e.start, e.end) { k ->
                        if (k.id == SEEK) {
                            var id = 0L
                            var pos = -1L
                            each(src, k.start, k.end) { x -> if (x.id == SEEK_ID) id = src.num(x) else if (x.id == SEEK_POS) pos = src.num(x); true }
                            if (id == CHAPTERS && pos >= 0) pointed = s.start + pos
                        }
                        true
                    }
                    pointed < 0
                }
                // Дальше сам фильм: главы, если они есть после него, найдены через SeekHead.
                CLUSTER -> false
                else -> true
            }
        }
        val c = chapters ?: (if (pointed in 0 until end) el(src, pointed, end)?.takeIf { it.id == CHAPTERS } else null) ?: return emptyList()
        var out: List<Chapter> = emptyList()
        // Первого издания достаточно: другие — режиссёрские версии того же файла.
        each(src, c.start, c.end) { ed ->
            if (ed.id == EDITION) {
                val list = ArrayList<Chapter>()
                each(src, ed.start, ed.end) { a -> if (a.id == ATOM && list.size < MAX_CHAPTERS) atom(src, a)?.let { list += it }; true }
                out = list
                list.isEmpty()
            } else true
        }
        return out
    }

    private fun atom(src: Source, a: El): Chapter? {
        var start = -1L
        var title = ""
        var hidden = false
        each(src, a.start, a.end) { x ->
            when (x.id) {
                TIME_START -> start = src.num(x) / 1_000_000
                HIDDEN -> hidden = src.num(x) != 0L
                DISPLAY -> if (title.isEmpty()) each(src, x.start, x.end) { d ->
                    if (d.id == CH_STRING) title = String(src.read(d.start, (d.end - d.start).coerceIn(0, 4096).toInt()), Charsets.UTF_8).trim()
                    true
                }
            }
            true
        }
        return if (start < 0 || hidden) null else Chapter(start, title)
    }
}
