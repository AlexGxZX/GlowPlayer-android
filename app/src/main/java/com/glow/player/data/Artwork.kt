package com.glow.player.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

/** Загрузка обложек (своих и встроенных в файл) и вычисление цвета свечения. */
object Artwork {

    // Кэш — 1/8 доступной приложению памяти (не меньше 32 МБ): меньше повторных декодирований при прокрутке.
    private val bitmaps = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8).coerceIn(32L * 1024 * 1024, 96L * 1024 * 1024).toInt(),
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val colors = LruCache<Long, Int>(512)
    private val missing: MutableSet<String> = Collections.synchronizedSet(HashSet())

    /**
     * Ограничиваем число одновременных декодирований: при быстрой прокрутке
     * не забиваем все потоки и не дёргаем память — список остаётся плавным.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val decoder = Dispatchers.IO.limitedParallelism(3)

    /** Растёт при смене своей обложки — экраны перезагружают картинки. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    private fun key(id: Long, size: Int) = "$id:$size"

    /** Мгновенно из памяти, без потоков — чтобы при прокрутке назад обложка не мигала. */
    /** Обложка альбома общая для всех его треков — не декодируем её для каждого трека заново. */
    private fun albumKey(t: Track, size: Int) = "a${t.albumId}:$size"

    /** Общая обложка только у настоящего альбома. Треки без альбома MediaStore помечает одним id — их делить нельзя. */
    private fun sharesAlbum(t: Track) = t.albumId > 0 && t.album.isNotBlank() && t.album != "<unknown>"
    private val SIZES = intArrayOf(144, 192, 200, 256, 320, 384, 400, 512, 768)

    /** Из памяти: точный размер, обложка альбома или такая же картинка большего размера. */
    fun cached(track: Track?, size: Int): Bitmap? {
        val t = track ?: return null
        bitmaps.get(key(t.id, size))?.let { return it }
        val shared = customKnown && sharesAlbum(t) && !hasCustom(t.id)
        if (shared) bitmaps.get(albumKey(t, size))?.let { return it }
        for (s in SIZES) if (s > size) {
            bitmaps.get(key(t.id, s))?.let { return it }
            if (shared) bitmaps.get(albumKey(t, s))?.let { return it }
        }
        return null
    }

    /** Свои обложки, отмеченные при загрузке (чтобы не проверять файл на каждом кадре). */
    private val customIds: MutableSet<Long> = Collections.synchronizedSet(HashSet())
    private fun hasCustom(id: Long) = id in customIds
    @Volatile private var customKnown = false

    /** Список треков со своими обложками (из ViewModel при запуске) — после этого обложки альбома можно делить. */
    fun primeCustom(ids: Set<Long>) {
        customIds.clear(); customIds.addAll(ids); customKnown = true
    }

    suspend fun load(context: Context, track: Track, size: Int): Bitmap? = withContext(decoder) {
        val key = key(track.id, size)
        bitmaps.get(key)?.let { return@withContext it }
        val custom = CustomCovers.file(context, track.id)
        val isCustom = custom.exists()
        if (isCustom) customIds.add(track.id) else customIds.remove(track.id)
        if (!isCustom) cached(track, size)?.let { return@withContext it }
        if (key in missing) return@withContext null

        var bitmap: Bitmap? = null
        if (isCustom) bitmap = runCatching { decodeFile(custom, size) }.getOrNull()

        // 2.2: обложка трека Яндекс Музыки — картинка с сервера Яндекса (кэш приложения).
        if (bitmap == null && Yandex.isYm(track.id)) bitmap = withContext(Dispatchers.IO) { runCatching { Yandex.cover(context, track, size) }.getOrNull() }
        if (bitmap == null && !Yandex.isYm(track.id)) bitmap = own(context, track, size)
        // 1.9.2: своей картинки нет — берём обложку соседа по альбому, затем по папке.
        if (bitmap == null && !isCustom && !Yandex.isYm(track.id)) bitmap = fromNeighbours(context, track, size)

        // Palette не умеет читать аппаратные битмапы — переводим в обычный.
        if (bitmap != null && bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap = bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }

        if (bitmap != null) {
            bitmaps.put(key, bitmap)
            // Встроенную обложку запоминаем и для всего альбома.
            if (!isCustom && sharesAlbum(track)) bitmaps.put(albumKey(track, size), bitmap)
        } else if (!Yandex.isYm(track.id)) missing.add(key) // у Яндекса нет обложки, только пока нет сети
        bitmap
    }

    private fun own(context: Context, t: Track, size: Int): Bitmap? {
        if (t.uri == Uri.EMPTY) return null
        var b: Bitmap? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            b = runCatching { context.contentResolver.loadThumbnail(t.uri, Size(size, size), null) }.getOrNull()
        }
        if (b == null) b = runCatching { fromAudioFile(context, t.uri, size) }.getOrNull()
        return b
    }

    // Соседи для подстановки обложки: тот же альбом, потом та же папка.
    /** Треки, в которых самих картинки нет (чтобы не декодировать их снова как соседей). */
    private val noOwn: MutableSet<String> = Collections.synchronizedSet(HashSet())
    @Volatile private var byAlbum: Map<String, List<Track>> = emptyMap()
    @Volatile private var byFolder: Map<String, List<Track>> = emptyMap()
    private fun albumName(t: Track) = "${t.album.lowercase()}|${t.albumArtist.ifBlank { t.artist }.lowercase()}"

    /** Медиатека изменилась (из ViewModel): обновить соседей и заново поискать обложки, которых не было. */
    fun setLibrary(list: List<Track>) {
        byAlbum = list.filter { sharesAlbum(it) }.groupBy { albumName(it) }
        byFolder = list.filter { it.folderPath.isNotBlank() }.groupBy { it.folderPath }
        noOwn.clear()
        if (missing.isNotEmpty()) {
            missing.clear()
            _version.value = _version.value + 1
        }
    }

    private fun fromNeighbours(context: Context, t: Track, size: Int): Bitmap? {
        val seen = HashSet<Long>().apply { add(t.id) }
        val groups = listOfNotNull(
            if (sharesAlbum(t)) byAlbum[albumName(t)] else null,
            byFolder[t.folderPath],
        )
        for (g in groups) {
            for (n in g.asSequence().filter { seen.add(it.id) }.take(6)) {
                val custom = CustomCovers.file(context, n.id)
                val b = cached(n, size)
                    ?: (if (custom.exists()) runCatching { decodeFile(custom, size) }.getOrNull() else null)
                    ?: if (key(n.id, size) in noOwn) null else own(context, n, size).also { if (it == null) noOwn.add(key(n.id, size)) }
                if (b != null) return b
            }
        }
        return null
    }

    /** Сбросить кэш для треков после смены обложки. */
    fun invalidate(ids: Collection<Long>) {
        customIds.addAll(ids)
        val prefixes = ids.map { "$it:" }
        // Общие обложки альбомов («a…») тоже: обложку могли записать в сам файл.
        bitmaps.snapshot().keys.filter { k -> k.startsWith("a") || prefixes.any { k.startsWith(it) } }.forEach { bitmaps.remove(it) }
        synchronized(missing) { missing.clear() }
        noOwn.clear()
        ids.forEach { colors.remove(it) }
        Palettes.invalidate(ids)
        _version.value = _version.value + 1
    }

    private fun decodeFile(file: File, size: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sampleFor(bounds.outWidth, size) })
    }

    private fun fromAudioFile(context: Context, uri: Uri, size: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val bytes = retriever.embeddedPicture ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sampleFor(bounds.outWidth, size) })
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun sampleFor(width: Int, target: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= target) sample *= 2
        return sample
    }

    /** Самый «живой» цвет обложки — из него делается свечение и акцент. */
    suspend fun accent(bitmap: Bitmap, trackId: Long): Int? = withContext(Dispatchers.Default) {
        colors.get(trackId)?.let { return@withContext it }
        val palette = Palette.from(bitmap).maximumColorCount(16).generate()
        val swatch = palette.vibrantSwatch
            ?: palette.lightVibrantSwatch
            ?: palette.mutedSwatch
            ?: palette.dominantSwatch
        swatch?.rgb?.also { colors.put(trackId, it) }
    }
}

/** Полная палитра обложки для Dynamic Art. Цвета — ARGB. */
data class CoverPalette(
    val vibrant: Int,
    val lightVibrant: Int,
    val darkVibrant: Int,
    val muted: Int,
    val darkMuted: Int,
    val dominant: Int,
    /** Средняя насыщенность 0…1 — яркие обложки получают свечение сильнее. */
    val saturation: Float,
    /** Средняя яркость 0…1. */
    val lightness: Float,
)

object Palettes {
    private val cache = LruCache<Long, CoverPalette>(256)

    suspend fun of(bitmap: Bitmap, trackId: Long): CoverPalette = withContext(Dispatchers.Default) {
        cache.get(trackId)?.let { return@withContext it }
        val p = Palette.from(bitmap).maximumColorCount(24).generate()
        val dominant = p.dominantSwatch?.rgb ?: 0xFF7C5CFF.toInt()
        val vibrant = p.vibrantSwatch?.rgb ?: p.lightVibrantSwatch?.rgb ?: dominant
        val hsl = FloatArray(3)
        var sat = 0f
        var light = 0f
        var total = 0
        p.swatches.forEach { sw ->
            androidx.core.graphics.ColorUtils.colorToHSL(sw.rgb, hsl)
            sat += hsl[1] * sw.population
            light += hsl[2] * sw.population
            total += sw.population
        }
        val result = CoverPalette(
            vibrant = vibrant,
            lightVibrant = p.lightVibrantSwatch?.rgb ?: vibrant,
            darkVibrant = p.darkVibrantSwatch?.rgb ?: p.darkMutedSwatch?.rgb ?: dominant,
            muted = p.mutedSwatch?.rgb ?: dominant,
            darkMuted = p.darkMutedSwatch?.rgb ?: p.darkVibrantSwatch?.rgb ?: dominant,
            dominant = dominant,
            saturation = if (total > 0) sat / total else 0.5f,
            lightness = if (total > 0) light / total else 0.5f,
        )
        cache.put(trackId, result)
        result
    }

    fun invalidate(ids: Collection<Long>) = ids.forEach { cache.remove(it) }
}

/** Свои обложки: квадратный JPEG во внутренней памяти приложения на каждый трек. */
object CustomCovers {

    fun file(context: Context, trackId: Long): File = File(File(context.filesDir, "covers"), "$trackId.jpg")

    fun uriOrNull(context: Context, trackId: Long): Uri? =
        file(context, trackId).takeIf { it.exists() }?.let { Uri.fromFile(it) }

    fun has(context: Context, trackId: Long): Boolean = file(context, trackId).exists()

    /** Обрезает картинку по центру в квадрат до 1200 px и сохраняет для всех указанных треков. */
    suspend fun set(context: Context, trackIds: List<Long>, source: Uri): Boolean = withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return@withContext false
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1200) sample *= 2
        val decoded = context.contentResolver.openInputStream(source)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return@withContext false

        val side = minOf(decoded.width, decoded.height)
        val square = Bitmap.createBitmap(decoded, (decoded.width - side) / 2, (decoded.height - side) / 2, side, side)
        val scaled = if (side > 1200) Bitmap.createScaledBitmap(square, 1200, 1200, true) else square

        val dir = File(context.filesDir, "covers").apply { mkdirs() }
        val first = File(dir, "${trackIds.first()}.jpg")
        first.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        trackIds.drop(1).forEach { id -> first.copyTo(File(dir, "$id.jpg"), overwrite = true) }
        Artwork.invalidate(trackIds)
        true
    }

    suspend fun clear(context: Context, trackIds: List<Long>) = withContext(Dispatchers.IO) {
        trackIds.forEach { file(context, it).delete() }
        Artwork.invalidate(trackIds)
    }
}
