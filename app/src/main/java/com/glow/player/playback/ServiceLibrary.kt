package com.glow.player.playback

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.glow.player.data.CustomCovers
import com.glow.player.data.LibraryStore
import com.glow.player.data.MusicRepository
import com.glow.player.data.SettingsRepository
import com.glow.player.data.Track
import com.glow.player.data.toMediaItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Медиатека для Android Auto, часов и голосового поиска.
 * Работает прямо в сервисе — интерфейс приложения может быть закрыт.
 */
class ServiceLibrary(private val context: Context) {
    private val repo = MusicRepository(context)
    private val store = LibraryStore(context)
    private val mutex = Mutex()
    @Volatile private var cache: List<Track>? = null
    @Volatile private var loadedAt = 0L

    suspend fun tracks(): List<Track> = mutex.withLock {
        val now = System.currentTimeMillis()
        cache?.takeIf { now - loadedAt < 10 * 60_000L } ?: run {
            store.load()
            val tags = store.tags.value
            // 2.3.2: исключённые папки и «Отложенные» не попадают и сюда — как в самом приложении.
            val excluded = runCatching { SettingsRepository(context).settings.first().excludedFolders }.getOrDefault(emptySet())
            com.glow.player.net.Shelf.load(context)
            val shelf = com.glow.player.net.Shelf.keys.value
            val list = (runCatching { repo.loadTracks() }.getOrDefault(emptyList()) + com.glow.player.data.Concerts.tracks(context))
                .filter { t -> excluded.none { ex -> t.folderPath == ex || t.folderPath.startsWith("$ex/") } }
                .filterNot { com.glow.player.net.Shelf.key(it.fileName, it.sizeBytes) in shelf }
                .map { t -> tags[t.id]?.applyTo(t) ?: t }
            cache = list
            loadedAt = now
            list
        }
    }

    /** Музыка будильника: избранное, плейлист или утренний микс; пусто — избранное, потом всё. Без одинаковых исполнителей подряд. */
    suspend fun alarmTracks(s: com.glow.player.data.AppSettings): List<Track> {
        val all = tracks()
        store.load()
        val byId = all.associateBy { it.id }
        val fav = all.filter { it.id.toString() in s.favorites }
        val list = when {
            s.alarmSource == "fav" -> fav
            s.alarmSource.isNotBlank() -> store.playlists.value.firstOrNull { it.id == s.alarmSource }?.trackIds?.mapNotNull { byId[it] } ?: fav
            else -> com.glow.player.data.Insights.timeMix(store.history.value, byId, com.glow.player.data.TimeSlot.MORNING)
        }.ifEmpty { fav }.ifEmpty { all }
        val pool = list.shuffled().toMutableList()
        val out = ArrayList<Track>(pool.size)
        while (pool.isNotEmpty() && out.size < 500) {
            val last = out.lastOrNull()?.artist
            out += pool.removeAt(pool.indexOfFirst { it.artist != last }.coerceAtLeast(0))
        }
        return out
    }

    fun playable(t: Track): MediaItem {
        val base = t.toMediaItem(CustomCovers.uriOrNull(context, t.id))
        return base.buildUpon()
            .setMediaMetadata(
                base.mediaMetadata.buildUpon()
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build(),
            )
            .build()
    }

    private fun folder(id: String, title: String, subtitle: String? = null, type: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(type)
                    .build(),
            )
            .build()

    val root: MediaItem get() = folder(ROOT, "Glow")

    suspend fun children(parentId: String): List<MediaItem> {
        val all = tracks()
        // Плейлисты меняет интерфейс — перечитываем свежие.
        if (parentId == PLAYLISTS || parentId.startsWith("pl:")) store.load()
        return when {
            parentId == ROOT -> listOf(
                folder(RECENT, "Недавно добавленные"),
                folder(FAVORITES, "Избранное"),
                folder(ALBUMS, "Альбомы", type = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS),
                folder(ARTISTS, "Исполнители", type = MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS),
                folder(PLAYLISTS, "Плейлисты", type = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
            )
            parentId == RECENT -> all.sortedByDescending { it.dateAdded }.take(200).map(::playable)
            parentId == FAVORITES -> favorites(all).map(::playable)
            parentId == ALBUMS -> all.filter { it.albumId != 0L }.groupBy { it.albumId }.values
                .sortedBy { it.first().album.lowercase() }
                .map { v -> folder("album:${v.first().albumId}", v.first().album.ifBlank { "Без альбома" }, v.first().artist, MediaMetadata.MEDIA_TYPE_ALBUM) }
            parentId.startsWith("album:") -> {
                val id = parentId.removePrefix("album:").toLongOrNull()
                all.filter { it.albumId == id }.sortedWith(compareBy({ it.trackNumber }, { it.title })).map(::playable)
            }
            parentId == ARTISTS -> all.groupBy { it.artist }.keys.sortedBy { it.lowercase() }
                .map { folder("artist:$it", it, type = MediaMetadata.MEDIA_TYPE_ARTIST) }
            parentId.startsWith("artist:") -> {
                val a = parentId.removePrefix("artist:")
                all.filter { it.artist == a }.sortedWith(compareBy({ it.album }, { it.trackNumber })).map(::playable)
            }
            parentId == PLAYLISTS -> store.playlists.value.map { folder("pl:${it.id}", it.name, "${it.trackIds.size}", MediaMetadata.MEDIA_TYPE_PLAYLIST) }
            parentId.startsWith("pl:") -> {
                val p = store.playlists.value.firstOrNull { it.id == parentId.removePrefix("pl:") }
                val byId = all.associateBy { it.id }
                p?.trackIds?.mapNotNull { byId[it] }?.map(::playable) ?: emptyList()
            }
            else -> emptyList()
        }
    }

    private suspend fun favorites(all: List<Track>): List<Track> {
        val fav = runCatching { SettingsRepository(context).settings.first().favorites }.getOrDefault(emptySet())
        return all.filter { it.id.toString() in fav }
    }

    /**
     * Голосовой и текстовый поиск: «включи Imagine Dragons», «включи плейлист Дорога».
     * Пустой запрос («включи музыку в Glow») — всё вперемешку.
     */
    suspend fun search(query: String): List<Track> {
        val all = tracks()
        val q = query.trim().lowercase()
            .removePrefix("плейлист ").removePrefix("playlist ").removePrefix("альбом ").removePrefix("album ")
            .trim()
        if (q.isEmpty()) return all.shuffled().take(200)
        store.load()
        store.playlists.value.firstOrNull { it.name.lowercase() == q || it.name.lowercase().contains(q) }?.let { p ->
            val byId = all.associateBy { it.id }
            val list = p.trackIds.mapNotNull { byId[it] }
            if (list.isNotEmpty()) return list
        }
        val artist = all.filter { it.artist.lowercase() == q }
        if (artist.isNotEmpty()) return artist.shuffled()
        val album = all.filter { it.album.lowercase() == q }.sortedBy { it.trackNumber }
        if (album.isNotEmpty()) return album
        val words = q.split(' ').filter { it.length > 1 }
        return all.map { t ->
            val hay = "${t.title} ${t.artist} ${t.album} ${t.genre}".lowercase()
            var score = 0
            if (t.title.lowercase() == q) score += 10
            if (hay.contains(q)) score += 5
            score += words.count { hay.contains(it) }
            t to score
        }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }.take(100)
    }

    /** Элементы из Android Auto или голоса приходят без адреса файла — находим сами. */
    suspend fun resolve(items: List<MediaItem>): List<MediaItem> {
        val query = items.firstOrNull()?.requestMetadata?.searchQuery
        if (items.size == 1 && query != null) return search(query).map(::playable)
        if (items.all { it.localConfiguration != null }) return items
        val byId = tracks().associateBy { it.id.toString() }
        return items.flatMap { item ->
            when {
                item.localConfiguration != null -> listOf(item)
                byId[item.mediaId] != null -> listOf(playable(byId.getValue(item.mediaId)))
                // 2.3: «Открыть с помощью Glow» — файла нет в медиатеке, играем по адресу.
                item.requestMetadata.mediaUri != null -> listOf(item.buildUpon().setUri(item.requestMetadata.mediaUri).build())
                else -> children(item.mediaId).filter { it.mediaMetadata.isPlayable == true }
            }
        }
    }

    suspend fun item(id: String): MediaItem? =
        if (id == ROOT) root else tracks().firstOrNull { it.id.toString() == id }?.let(::playable)

    fun invalidate() {
        cache = null
    }

    companion object {
        const val ROOT = "glow_root"
        const val RECENT = "glow_recent"
        const val FAVORITES = "glow_favorites"
        const val ALBUMS = "glow_albums"
        const val ARTISTS = "glow_artists"
        const val PLAYLISTS = "glow_playlists"
    }
}
