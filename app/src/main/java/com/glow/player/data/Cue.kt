package com.glow.player.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * CUE-файлы: один большой файл альбома (FLAC/APE/WAV) делится на отдельные треки.
 * .cue ищутся в папке, которую выбрал пользователь; аудиофайл — в медиатеке по имени.
 */
object Cue {
    data class Sheet(val file: String, val album: String, val performer: String, val genre: String, val year: Int, val tracks: List<Item>)
    data class Item(val number: Int, val title: String, val performer: String, val startMs: Long)

    private fun decode(bytes: ByteArray): String {
        val utf = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        return runCatching { utf.decode(ByteBuffer.wrap(bytes)).toString() }
            .getOrElse { String(bytes, Charset.forName("windows-1251")) }
            .removePrefix("﻿")
    }

    private fun unquote(s: String) = s.trim().removeSurrounding("\"")

    fun parse(text: String): List<Sheet> {
        val sheets = mutableListOf<Sheet>()
        var album = ""; var performer = ""; var genre = ""; var year = 0
        var file: String? = null
        var items = mutableListOf<Item>()
        var curNo = 0; var curTitle = ""; var curPerf = ""; var inTrack = false

        fun flushFile() {
            val f = file ?: return
            if (items.isNotEmpty()) sheets += Sheet(f, album, performer, genre, year, items.sortedBy { it.startMs })
            items = mutableListOf()
        }
        text.lineSequence().map { it.trim() }.forEach { line ->
            val cmd = line.substringBefore(' ').uppercase()
            val arg = line.substringAfter(' ', "")
            when (cmd) {
                "REM" -> {
                    val sub = arg.substringBefore(' ').uppercase(); val v = unquote(arg.substringAfter(' ', ""))
                    if (sub == "GENRE") genre = v
                    if (sub == "DATE") year = v.take(4).toIntOrNull() ?: 0
                }
                "TITLE" -> if (inTrack) curTitle = unquote(arg) else album = unquote(arg)
                "PERFORMER" -> if (inTrack) curPerf = unquote(arg) else performer = unquote(arg)
                "FILE" -> {
                    flushFile()
                    // FILE "name.flac" WAVE — имя может содержать пробелы.
                    file = if (arg.startsWith("\"")) arg.substring(1).substringBefore('"') else arg.substringBeforeLast(' ')
                    inTrack = false
                }
                "TRACK" -> { inTrack = true; curNo = arg.substringBefore(' ').toIntOrNull() ?: (items.size + 1); curTitle = ""; curPerf = "" }
                "INDEX" -> {
                    val parts = arg.trim().split(Regex("\\s+"))
                    if (parts.size >= 2 && parts[0].toIntOrNull() == 1) {
                        val t = parts[1].split(':').mapNotNull { it.toLongOrNull() }
                        if (t.size == 3) {
                            val ms = t[0] * 60_000 + t[1] * 1000 + t[2] * 1000 / 75
                            items += Item(curNo, curTitle.ifBlank { "Трек $curNo" }, curPerf, ms)
                        }
                    }
                }
            }
        }
        flushFile()
        return sheets
    }

    /** Все .cue в папке (до 4 уровней вложенности). */
    suspend fun scan(context: Context, tree: Uri): List<Sheet> = withContext(Dispatchers.IO) {
        val root = runCatching { DocumentFile.fromTreeUri(context, tree) }.getOrNull() ?: return@withContext emptyList()
        val out = mutableListOf<Sheet>()
        fun walk(d: DocumentFile, depth: Int) {
            d.listFiles().forEach { f ->
                when {
                    f.isDirectory && depth < 4 -> walk(f, depth + 1)
                    f.name?.endsWith(".cue", true) == true && f.length() < 512_000 -> runCatching {
                        context.contentResolver.openInputStream(f.uri)?.use { out += parse(decode(it.readBytes())) }
                    }
                }
            }
        }
        runCatching { walk(root, 0) }
        out
    }

    /** Заменяет большие файлы альбомов треками из .cue. */
    fun expand(library: List<Track>, sheets: List<Sheet>): List<Track> {
        if (sheets.isEmpty()) return library
        val byFile = library.groupBy { it.fileName.lowercase() }
        val byStem = library.groupBy { it.fileName.substringBeforeLast('.').lowercase() }
        val replaced = HashMap<Long, List<Track>>()
        sheets.forEach { sh ->
            val name = sh.file.substringAfterLast('/').substringAfterLast('\\').lowercase()
            // В .cue часто записан .wav, а рядом лежит .flac — ищем и по имени без расширения.
            val base = byFile[name]?.firstOrNull() ?: byStem[name.substringBeforeLast('.')]?.firstOrNull() ?: return@forEach
            if (base.id in replaced || base.clipStartMs > 0 || base.clipEndMs > 0) return@forEach
            replaced[base.id] = sh.tracks.mapIndexed { i, it ->
                val end = sh.tracks.getOrNull(i + 1)?.startMs ?: base.durationMs
                base.copy(
                    // Файл из медиатеки — id от него; файл APE/WavPack из папки (id < 0) — отдельный диапазон.
                    id = if (base.id >= 0) -(base.id * 1000 + it.number)
                    else -(2_000_000_000_000_000L + (base.id.hashCode().toLong() and 0xffffffL) * 1000 + it.number),
                    title = it.title,
                    artist = it.performer.ifBlank { sh.performer.ifBlank { base.artist } },
                    album = sh.album.ifBlank { base.album },
                    albumArtist = sh.performer,
                    genre = sh.genre.ifBlank { base.genre },
                    year = if (sh.year > 0) sh.year else base.year,
                    trackNumber = it.number,
                    durationMs = (end - it.startMs).coerceAtLeast(0),
                    clipStartMs = it.startMs,
                    clipEndMs = if (i == sh.tracks.lastIndex) 0L else end,
                )
            }
        }
        if (replaced.isEmpty()) return library
        return library.flatMap { replaced[it.id] ?: listOf(it) }
    }
}
