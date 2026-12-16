package com.glow.player.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import com.glow.player.playback.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 2.3: видео на телефоне (MediaStore.Video) и их миниатюры. */
object VideoLibrary {
    private val thumbs = object : LruCache<Long, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount
    }

    suspend fun load(context: Context): List<VideoItem> = withContext(Dispatchers.IO) {
        val out = ArrayList<VideoItem>()
        val collection = if (Build.VERSION.SDK_INT >= 29) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val cols = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.TITLE,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.MIME_TYPE,
        )
        runCatching {
            context.contentResolver.query(collection, cols, null, null, "${MediaStore.Video.Media.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val name = c.getString(1).orEmpty()
                    val title = c.getString(2)?.takeIf { it.isNotBlank() } ?: name.substringBeforeLast('.')
                    out += VideoItem(
                        id = id,
                        uri = ContentUris.withAppendedId(collection, id),
                        title = title,
                        durationMs = c.getLong(3),
                        width = c.getInt(4),
                        height = c.getInt(5),
                        sizeBytes = c.getLong(6),
                        folder = c.getString(7).orEmpty(),
                        dateAdded = c.getLong(8),
                        mime = c.getString(9).orEmpty(),
                    )
                }
            }
        }.onFailure { Diag.log("видео", "медиатека: ${it.message}") }
        out
    }

    fun cachedThumb(id: Long): Bitmap? = thumbs.get(id)

    /** Миниатюра 320×180 (кадр, который выбрал Android). */
    suspend fun thumb(context: Context, v: VideoItem): Bitmap? {
        thumbs.get(v.id)?.let { return it }
        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= 29) {
                    context.contentResolver.loadThumbnail(v.uri, Size(320, 180), null)
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Video.Thumbnails.getThumbnail(context.contentResolver, v.id, MediaStore.Video.Thumbnails.MINI_KIND, null)
                }
            }.getOrNull()
        } ?: return null
        thumbs.put(v.id, bmp)
        return bmp
    }
}
