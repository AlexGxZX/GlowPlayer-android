package com.glow.player.data

import android.content.ContentUris
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

/** @Immutable — Compose может пропускать перерисовку строк списка, если трек не менялся. */
@Immutable
data class Track(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val dateAdded: Long,
    /** Короткое имя папки для показа. */
    val folder: String,
    /** Полный относительный путь папки — по нему работает исключение из сканирования. */
    val folderPath: String = folder,
    val genre: String = "",
    val sizeBytes: Long = 0L,
    val mime: String = "",
    /** Номер в альбоме из тега: 1003 = диск 1, трек 3. */
    val trackNumber: Int = 0,
    /** Имя файла — по нему ищется .lrc с текстом. */
    val fileName: String = "",
    val year: Int = 0,
    /** Исполнитель альбома (для сборников «Разные исполнители»). */
    val albumArtist: String = "",
    /** Для треков из .cue: отрезок большого файла. 0 = весь файл. */
    val clipStartMs: Long = 0L,
    val clipEndMs: Long = 0L,
) {
    val isCue: Boolean get() = id < 0
    /** Номер диска (1, если не указан) и номер трека внутри диска. */
    val disc: Int get() = (trackNumber / 1000).coerceAtLeast(1)
    val trackInDisc: Int get() = trackNumber % 1000
}

private val ALBUM_ART: Uri = Uri.parse("content://media/external/audio/albumart")

/** @param customArt своя обложка (file://), если пользователь её задал. */
fun Track.toMediaItem(customArt: Uri? = null): MediaItem =
    MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setArtworkUri(
                    customArt
                        ?: (if (Yandex.isYm(id)) Yandex.coverUrl(this, 400)?.let(Uri::parse) else null)
                        ?: ContentUris.withAppendedId(ALBUM_ART, albumId),
                )
                .build()
        )
        .apply {
            // 2.3: файл, открытый «с помощью Glow» не из медиатеки, — служба найдёт его по адресу.
            if (id >= (1L shl 50) && !Yandex.isYm(id)) {
                setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            }
            if (clipStartMs > 0 || clipEndMs > 0) {
                setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clipStartMs)
                        .apply { if (clipEndMs > clipStartMs) setEndPositionMs(clipEndMs) }
                        .build(),
                )
            }
        }
        .build()

/** Если медиатека ещё не загружена, собираем трек из метаданных очереди. */
fun MediaItem.toFallbackTrack(): Track =
    Track(
        id = mediaId.toLongOrNull() ?: 0L,
        uri = Uri.EMPTY,
        title = mediaMetadata.title?.toString() ?: "Без названия",
        artist = mediaMetadata.artist?.toString() ?: "",
        album = mediaMetadata.albumTitle?.toString() ?: "",
        albumId = 0L,
        durationMs = 0L,
        dateAdded = 0L,
        folder = "",
    )
