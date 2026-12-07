package com.glow.player.data

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Читает музыку, которая уже есть на устройстве, через системный индекс MediaStore. */
class MusicRepository(private val context: Context) {

    suspend fun loadTracks(): List<Track> = withContext(Dispatchers.IO) {
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val collection = if (modern) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        @Suppress("DEPRECATION")
        val folderColumn = if (modern) MediaStore.Audio.Media.RELATIVE_PATH else MediaStore.Audio.Media.DATA

        val hasGenre = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(folderColumn)
            add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.TRACK)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.YEAR)
            if (hasGenre) add(MediaStore.Audio.Media.GENRE)
            if (hasGenre) {
                add(MediaStore.Audio.Media.DISC_NUMBER)
                add(MediaStore.Audio.Media.ALBUM_ARTIST)
            }
        }.toTypedArray()
        // Только музыка и не короче 20 секунд: отсекаем звуки уведомлений и голосовые.
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= ?"
        val args = arrayOf("20000")
        val sort = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        val result = ArrayList<Track>()
        context.contentResolver.query(collection, projection, selection, args, sort)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val iAlbumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val iDuration = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val iDate = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val iFolder = c.getColumnIndexOrThrow(folderColumn)
            val iSize = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val iMime = c.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val iTrack = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val iYear = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val iGenre = if (hasGenre) c.getColumnIndex(MediaStore.Audio.Media.GENRE) else -1
            val iDisc = if (hasGenre) c.getColumnIndex(MediaStore.Audio.Media.DISC_NUMBER) else -1
            val iAlbumArtist = if (hasGenre) c.getColumnIndex(MediaStore.Audio.Media.ALBUM_ARTIST) else -1

            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val rawFolder = c.getString(iFolder).orEmpty()
                val folderPath = if (modern) {
                    rawFolder.trimEnd('/')
                } else {
                    rawFolder.substringBeforeLast('/')
                        .substringAfter("/storage/emulated/0/")
                        .trimEnd('/')
                }
                val folder = folderPath.substringAfterLast('/')
                // Номер трека приводим к виду «диск × 1000 + трек»: так многодисковые альбомы
                // сортируются правильно и на старых, и на новых Android.
                val rawTrack = c.getInt(iTrack)
                val discTag = if (iDisc >= 0) c.getString(iDisc)?.substringBefore('/')?.trim()?.toIntOrNull() ?: 0 else 0
                val trackNo = when {
                    discTag > 0 -> discTag * 1000 + rawTrack % 1000
                    else -> rawTrack
                }
                result += Track(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    title = c.getString(iTitle)?.takeIf { it.isNotBlank() } ?: "Без названия",
                    artist = c.getString(iArtist)?.takeUnless { it.isBlank() || it == "<unknown>" }
                        ?: "Неизвестный исполнитель",
                    album = c.getString(iAlbum)?.takeUnless { it == "<unknown>" }.orEmpty(),
                    albumId = c.getLong(iAlbumId),
                    durationMs = c.getLong(iDuration),
                    dateAdded = c.getLong(iDate),
                    folder = folder.ifEmpty { "Память" },
                    folderPath = folderPath.ifEmpty { "Память" },
                    genre = if (iGenre >= 0) c.getString(iGenre).orEmpty() else "",
                    sizeBytes = c.getLong(iSize),
                    mime = c.getString(iMime).orEmpty(),
                    trackNumber = trackNo,
                    albumArtist = if (iAlbumArtist >= 0) c.getString(iAlbumArtist)?.takeUnless { it.isBlank() || it == "<unknown>" }.orEmpty() else "",
                    fileName = c.getString(iName).orEmpty(),
                    year = c.getInt(iYear),
                )
            }
        }
        result
    }
}
