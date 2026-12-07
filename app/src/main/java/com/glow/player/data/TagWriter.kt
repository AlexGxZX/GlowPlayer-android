package com.glow.player.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Запись тегов в сам файл (MP3, FLAC, OGG, M4A, WAV…). Работаем с временной копией:
 * меняем теги в ней, а потом, после разрешения Android, переписываем исходный файл целиком.
 */
object TagWriter {
    data class Fields(
        val title: String, val artist: String, val album: String, val genre: String,
        val albumArtist: String = "", val year: String = "", val track: String = "", val disc: String = "",
    )

    init {
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
        // Режим Android: картинки обложек без настольных классов (java.awt / ImageIO).
        runCatching { org.jaudiotagger.tag.TagOptionSingleton.getInstance().isAndroid = true }
    }

    private fun ext(track: Track): String {
        val fromName = track.fileName.substringAfterLast('.', "").lowercase()
        if (fromName.isNotBlank()) return fromName
        return when {
            track.mime.contains("flac") -> "flac"
            track.mime.contains("ogg") || track.mime.contains("opus") -> "ogg"
            track.mime.contains("mp4") || track.mime.contains("m4a") || track.mime.contains("aac") -> "m4a"
            track.mime.contains("wav") -> "wav"
            else -> "mp3"
        }
    }

    /** Готовит изменённую копию файла. Возвращает null, если формат не поддерживается. */
    /**
     * [batch] — правка сразу нескольких треков: меняются только заполненные поля,
     * пустые не трогаются (название у каждого трека своё).
     * [cover] — картинка обложки (JPEG/PNG), записывается в файл.
     */
    suspend fun prepare(context: Context, track: Track, f: Fields, batch: Boolean = false, cover: File? = null, slot: Int = 0): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "tagwrite").apply { mkdirs(); if (slot == 0) listFiles()?.forEach { it.delete() } }
            val temp = File(dir, "edit$slot.${ext(track)}")
            context.contentResolver.openInputStream(track.uri)!!.use { input -> temp.outputStream().use { input.copyTo(it) } }
            val audio = AudioFileIO.read(temp)
            val tag = audio.tagOrCreateAndSetDefault
            fun set(key: FieldKey, v: String) {
                val value = v.trim()
                if (value.isEmpty()) { if (!batch) runCatching { tag.deleteField(key) } } else tag.setField(key, value)
            }
            set(FieldKey.TITLE, f.title)
            set(FieldKey.ARTIST, f.artist)
            set(FieldKey.ALBUM, f.album)
            set(FieldKey.GENRE, f.genre)
            if (f.albumArtist.isNotBlank()) set(FieldKey.ALBUM_ARTIST, f.albumArtist)
            if (f.year.isNotBlank()) set(FieldKey.YEAR, f.year)
            if (f.track.isNotBlank()) set(FieldKey.TRACK, f.track)
            if (f.disc.isNotBlank()) set(FieldKey.DISC_NO, f.disc)
            if (cover != null) {
                val art = org.jaudiotagger.tag.images.ArtworkFactory.createArtworkFromFile(cover)
                runCatching { tag.deleteArtworkField() }
                tag.setField(art)
            }
            audio.commit()
            temp
        }
    }

    /** Переписывает исходный файл подготовленной копией. Бросает SecurityException без разрешения. */
    suspend fun commit(context: Context, uri: Uri, temp: File) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri, "wt")!!.use { out -> temp.inputStream().use { it.copyTo(out) } }
        temp.delete()
    }
}
