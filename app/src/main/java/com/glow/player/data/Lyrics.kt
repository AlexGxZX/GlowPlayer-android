package com.glow.player.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File

/** Слово с временем начала — для караоке (расширенный LRC: `<00:12.34>слово`). */
@Immutable
data class LyricWord(val startMs: Long, val text: String)

@Immutable
data class LyricLine(val timeMs: Long?, val text: String, val words: List<LyricWord>? = null)

enum class LyricsSource(val title: String) {
    USER("Твой текст"),
    FOLDER("Файл .lrc"),
    EMBEDDED("Из файла трека"),
}

@Immutable
data class Lyrics(val lines: List<LyricLine>, val source: LyricsSource) {
    /** Синхронный текст — у строк есть время. */
    val synced: Boolean get() = lines.count { it.timeMs != null } >= 2
    val plain: String get() = lines.joinToString("\n") { it.text }

    /** Индекс строки, которая звучит сейчас. */
    fun indexAt(positionMs: Long): Int {
        var idx = -1
        for (i in lines.indices) {
            val t = lines[i].timeMs ?: continue
            if (t <= positionMs) idx = i else break
        }
        return idx
    }
}

object LrcParser {
    private val tag = Regex("""\[(\d{1,2}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val offsetTag = Regex("""\[offset:\s*([+-]?\d+)]""", RegexOption.IGNORE_CASE)
    private val metaTag = Regex("""^\[(ar|ti|al|by|re|ve|length|au):.*]$""", RegexOption.IGNORE_CASE)

    fun parse(text: String, source: LyricsSource): Lyrics {
        val offset = offsetTag.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val timed = ArrayList<LyricLine>()
        val plain = ArrayList<LyricLine>()
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || metaTag.matches(line) || offsetTag.matches(line)) {
                if (line.isEmpty()) plain += LyricLine(null, "")
                return@forEach
            }
            val tags = tag.findAll(line).toList()
            if (tags.isEmpty()) {
                plain += LyricLine(null, line)
            } else {
                val rawContent = line.substring(tags.last().range.last + 1).trim()
                // Караоке: <мм:сс.хх> перед словами.
                val wordTags = wordTag.findAll(rawContent).toList()
                val words = if (wordTags.isEmpty()) null else wordTags.mapIndexedNotNull { i, m ->
                    val start = m.range.last + 1
                    val end = wordTags.getOrNull(i + 1)?.range?.first ?: rawContent.length
                    val w = rawContent.substring(start, end)
                    if (w.isBlank() && i == wordTags.lastIndex) null
                    else LyricWord(ms(m.groupValues[1], m.groupValues[2], m.groupValues[3]) - offset, w)
                }
                val content = if (words == null) rawContent else rawContent.replace(wordTag, "").replace(Regex("\\s+"), " ").trim()
                tags.forEach { m ->
                    val min = m.groupValues[1].toLong()
                    val sec = m.groupValues[2].toLong()
                    val fracRaw = m.groupValues[3]
                    val frac = when (fracRaw.length) {
                        0 -> 0L
                        1 -> fracRaw.toLong() * 100
                        2 -> fracRaw.toLong() * 10
                        else -> fracRaw.take(3).toLong()
                    }
                    timed += LyricLine((min * 60_000 + sec * 1000 + frac - offset).coerceAtLeast(0), content, words)
                }
            }
        }
        return if (timed.size >= 2) Lyrics(timed.sortedBy { it.timeMs }, source)
        else Lyrics(plain.dropWhile { it.text.isBlank() }.dropLastWhile { it.text.isBlank() }, source)
    }

    private val wordTag = Regex("""<(\d{1,2}):(\d{1,2})(?:[.:](\d{1,3}))?>""")

    private fun ms(m: String, s: String, f: String): Long {
        val frac = when (f.length) { 0 -> 0L; 1 -> f.toLong() * 100; 2 -> f.toLong() * 10; else -> f.take(3).toLong() }
        return m.toLong() * 60_000 + s.toLong() * 1000 + frac
    }

    fun format(ms: Long): String {
        val m = ms / 60_000
        val s = (ms % 60_000) / 1000
        val c = (ms % 1000) / 10
        return "[%02d:%02d.%02d]".format(m, s, c)
    }

    /** Собрать .lrc из строк с временем. */
    fun toLrc(lines: List<LyricLine>): String =
        lines.joinToString("\n") { l -> (l.timeMs?.let(::format) ?: "") + l.text }
}

/**
 * Тексты песен. Приоритет: свой текст → .lrc из выбранной папки → встроенный в файл.
 * Свои тексты лежат во внутренней памяти; папка с .lrc выбирается один раз (системный выбор папки).
 */
class LyricsStore(private val context: Context) {
    private val dir = File(context.filesDir, "lyrics").apply { mkdirs() }

    /** Плоский текст всех известных Glow песен — для поиска по словам. */
    private val _index = MutableStateFlow<Map<Long, String>>(emptyMap())
    val index: StateFlow<Map<Long, String>> = _index

    private var folderUri: String = ""
    private var folderFiles: Map<String, Uri>? = null

    suspend fun loadIndex() = withContext(Dispatchers.IO) {
        val map = HashMap<Long, String>()
        dir.listFiles()?.forEach { f ->
            val id = f.nameWithoutExtension.toLongOrNull() ?: return@forEach
            runCatching { map[id] = LrcParser.parse(f.readText(), LyricsSource.USER).plain.lowercase() }
        }
        _index.value = map
    }

    fun setFolder(uri: String) {
        if (uri != folderUri) {
            folderUri = uri
            folderFiles = null
        }
    }

    /** Запомнить доступ к папке навсегда (после перезапуска тоже). */
    fun persistFolderPermission(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    suspend fun find(track: Track, embedded: String?): Lyrics? = withContext(Dispatchers.IO) {
        val user = File(dir, "${track.id}.lrc")
        if (user.exists()) return@withContext runCatching { LrcParser.parse(user.readText(), LyricsSource.USER) }.getOrNull()

        fromFolder(track)?.let { text ->
            remember(track.id, text)
            return@withContext LrcParser.parse(text, LyricsSource.FOLDER)
        }

        embedded?.takeIf { it.isNotBlank() }?.let { text ->
            remember(track.id, text)
            return@withContext LrcParser.parse(text, LyricsSource.EMBEDDED)
        }
        null
    }

    private fun remember(id: Long, text: String) {
        val plain = LrcParser.parse(text, LyricsSource.FOLDER).plain.lowercase()
        _index.update { it + (id to plain) }
    }

    private fun fromFolder(track: Track): String? {
        if (folderUri.isBlank()) return null
        val files = folderFiles ?: runCatching {
            val root = DocumentFile.fromTreeUri(context, Uri.parse(folderUri)) ?: return null
            val map = HashMap<String, Uri>()
            fun walk(d: DocumentFile, depth: Int) {
                d.listFiles().forEach { f ->
                    if (f.isDirectory && depth < 3) walk(f, depth + 1)
                    else if (f.name?.endsWith(".lrc", true) == true || f.name?.endsWith(".txt", true) == true) {
                        map[normalize(f.name!!.substringBeforeLast('.'))] = f.uri
                    }
                }
            }
            walk(root, 0)
            map
        }.getOrNull()?.also { folderFiles = it } ?: return null

        val keys = listOf(
            track.fileName.substringBeforeLast('.'),
            "${track.artist} - ${track.title}",
            track.title,
        ).map(::normalize)
        val uri = keys.firstNotNullOfOrNull { files[it] } ?: return null
        return runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
    }

    private fun normalize(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    suspend fun saveUser(trackId: Long, text: String) = withContext(Dispatchers.IO) {
        val f = File(dir, "$trackId.lrc")
        if (text.isBlank()) {
            f.delete()
            _index.update { it - trackId }
        } else {
            f.writeText(text)
            _index.update { it + (trackId to LrcParser.parse(text, LyricsSource.USER).plain.lowercase()) }
        }
    }

    fun hasUser(trackId: Long) = File(dir, "$trackId.lrc").exists()

    fun rescanFolder() {
        folderFiles = null
    }
}
