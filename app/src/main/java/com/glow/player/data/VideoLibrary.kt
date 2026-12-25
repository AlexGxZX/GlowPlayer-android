package com.glow.player.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import com.glow.player.playback.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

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
                        name = name,
                    )
                }
            }
        }.onFailure { Diag.log("видео", "медиатека: ${it.message}") }
        out
    }

    fun cachedThumb(id: Long): Bitmap? = thumbs.get(id)

    /** Растёт, когда обложку поменяли руками, — плитки перечитывают картинку. */
    private val _coverVersion = MutableStateFlow(0)
    val coverVersion: StateFlow<Int> = _coverVersion

    private fun coverFile(context: Context, id: Long) = File(File(context.filesDir, "video_covers"), "$id.jpg")

    fun hasCover(context: Context, id: Long): Boolean = coverFile(context, id).exists()

    /** 2.4: обложка из кадра, который выбрал пользователь. */
    suspend fun setCover(context: Context, id: Long, frame: Bitmap): Boolean = withContext(Dispatchers.IO) {
        val ok = writeCover(context, id, frame)
        if (ok) {
            thumbs.remove(id)
            _coverVersion.update { it + 1 }
        }
        ok
    }

    suspend fun clearCover(context: Context, id: Long) = withContext(Dispatchers.IO) {
        coverFile(context, id).delete()
        thumbs.remove(id)
        _coverVersion.update { it + 1 }
    }

    /** Файл обложки для альбома-концерта: выбранный кадр или миниатюра. */
    suspend fun coverUri(context: Context, v: VideoItem): Uri? = withContext(Dispatchers.IO) {
        if (!hasCover(context, v.id)) writeCover(context, v.id, thumb(context, v) ?: return@withContext null)
        coverFile(context, v.id).takeIf { it.exists() }?.let(Uri::fromFile)
    }

    private fun writeCover(context: Context, id: Long, frame: Bitmap): Boolean = runCatching {
        val f = coverFile(context, id)
        f.parentFile?.mkdirs()
        val k = 960f / maxOf(frame.width, frame.height)
        val small = if (k < 1f) Bitmap.createScaledBitmap(frame, (frame.width * k).toInt().coerceAtLeast(1), (frame.height * k).toInt().coerceAtLeast(1), true) else frame
        f.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    }.getOrDefault(false)

    /** Обложка видео: выбранный кадр, иначе миниатюра Android; если она чёрная (титры, затемнение) — кадр поярче. */
    suspend fun thumb(context: Context, v: VideoItem): Bitmap? {
        thumbs.get(v.id)?.let { return it }
        val bmp = withContext(Dispatchers.IO) {
            val own = coverFile(context, v.id)
            if (own.exists()) BitmapFactory.decodeFile(own.path, BitmapFactory.Options().apply { inSampleSize = 2 })?.let { return@withContext it }
            val sys = runCatching {
                if (Build.VERSION.SDK_INT >= 29) {
                    context.contentResolver.loadThumbnail(v.uri, Size(320, 180), null)
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Video.Thumbnails.getThumbnail(context.contentResolver, v.id, MediaStore.Video.Thumbnails.MINI_KIND, null)
                }
            }.getOrNull()
            if (sys != null && VideoFrames.brightness(sys) >= VideoFrames.DARK) sys
            else brighter.withLock { VideoFrames.brightFrame(context, v) } ?: sys
        } ?: return null
        thumbs.put(v.id, bmp)
        return bmp
    }

    /** Поиск кадра поярче открывает видео целиком — по одному за раз. */
    private val brighter = Mutex()
}
