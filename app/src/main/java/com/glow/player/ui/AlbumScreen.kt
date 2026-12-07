package com.glow.player.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.PlayerUi
import com.glow.player.data.AppStyle
import com.glow.player.data.Track

/*
 * Glow 1.10 — экран альбома (и исполнителя, жанра, папки).
 * Ключ группы как в медиатеке: al<albumId>, ar<исполнитель>, ge<жанр>, fo<папка>.
 */

/** Ключ альбома трека для экрана альбома. */
fun albumRouteKey(t: Track): String = if (t.albumId > 0) "al${t.albumId}" else "fo${t.folder}"

/**
 * 1.11: альбомы медиатеки. Сначала по albumId, потом склеиваем группы с одинаковым названием в одной папке —
 * Android иногда дробит один альбом из файлов без тегов на несколько.
 */
fun albumGroups(list: List<Track>): List<List<Track>> {
    val byId = list.groupBy { it.albumId }.values
    val merged = LinkedHashMap<String, MutableList<Track>>()
    for (v in byId) {
        val name = v.first().album.trim().lowercase()
        val key = if (name.isBlank() || name == "<unknown>") "id${v.first().albumId}" else "$name|${v.minOf { it.folderPath }}"
        merged.getOrPut(key) { ArrayList() }.addAll(v)
    }
    return merged.values.toList()
}

/** Треки группы по ключу: альбом — по номерам из тегов, остальное — по альбомам. */
fun groupTracks(all: List<Track>, key: String): List<Track> {
    val v = key.drop(2)
    val byAlbum = compareBy<Track>({ it.album.lowercase() }, { it.trackNumber }, { it.title.lowercase() })
    return when (key.take(2)) {
        "al" -> (albumGroups(all).firstOrNull { g -> g.any { it.albumId.toString() == v } } ?: emptyList())
            .sortedWith(compareBy({ it.trackNumber }, { it.title.lowercase() }))
        "ar" -> all.filter { it.artist == v }.sortedWith(byAlbum)
        "ge" -> all.filter { it.genre.ifBlank { "Без жанра" } == v }.sortedWith(byAlbum)
        "fo" -> all.filter { it.folder == v }.sortedWith(byAlbum)
        else -> emptyList()
    }
}

private fun albumSubtitle(v: List<Track>): String {
    val who = v.firstOrNull { it.albumArtist.isNotBlank() }?.albumArtist
        ?: if (v.map { it.artist }.distinct().size > 2) "Разные исполнители" else v.first().artist
    val year = v.firstOrNull { it.year > 0 }?.year
    return listOfNotNull(who, year?.toString()).joinToString(" · ")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumScreen(
    vm: MainViewModel,
    player: PlayerUi,
    groupKey: String,
    onBack: () -> Unit,
    onOpenGroup: (String) -> Unit,
    onTrackMenu: (MenuTarget) -> Unit,
    onOpenPlayer: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val all by vm.tracks.collectAsStateWithLifecycle()
    val list = remember(all, groupKey) { groupTracks(all, groupKey) }
    val kind = groupKey.take(2)
    val isAlbum = kind == "al"
    val first = list.firstOrNull()
    val title = when (kind) {
        "al" -> first?.album?.ifBlank { "Без альбома" }
        else -> groupKey.drop(2)
    } ?: ""
    // Для исполнителя, жанра и папки — их альбомы сверху лентой.
    val albums = remember(list, kind) {
        if (isAlbum) emptyList() else albumGroups(list.filter { it.albumId > 0 })
            .map { v -> v.sortedBy { it.trackNumber } }.sortedByDescending { v -> v.firstOrNull { it.year > 0 }?.year ?: 0 }
    }
    val discs = remember(list) { list.map { it.disc }.distinct().size }
    val square = t.square || ui.style == AppStyle.BRUTALIST
    val coverShape = if (square) RoundedCornerShape(0.dp) else RoundedCornerShape(26.dp)
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val glass = ui.style == AppStyle.GLASS

    // 1.14: прокрутка сохраняется при уходе в плеер, при возврате виден играющий трек.
    val listState = rememberLazyListState()
    val ids = remember(list) { list.map { it.id } }
    KeepCurrentInView(listState, ids, player.current?.id, base = 1 + if (albums.size > 1) 1 else 0)

    Box(Modifier.fillMaxSize()) {
        if (glass) GlassBackdrop(ui.accent) else AmbientBackdrop(ui.accent, ui.glow * 0.7f)
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(
                start = 20.dp, end = 20.dp, top = top + 12.dp,
                bottom = bottom + if (player.current != null) BottomInset + 20.dp else 40.dp,
            ),
        ) {
            item(key = "header", contentType = "header") {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth()) {
                        RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface, glassy = glass)
                    }
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
                        CoverGlow(null, ui.accent, ui.glow, Modifier.size(240.dp), pulse = false)
                        CoverArt(first, Modifier.size(232.dp), coverShape, size = 512)
                    }
                    Spacer(Modifier.height(20.dp))
                    Text(
                        if (square) title.uppercase() else title,
                        color = t.text, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold,
                        maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    )
                    if (list.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        val who = if (isAlbum) albumSubtitle(list) else when (kind) { "ar" -> "Исполнитель"; "ge" -> "Жанр"; else -> "Папка" }
                        Text(
                            who, color = ui.accentText, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = if (isAlbum && first != null && first.artist.isNotBlank()) Modifier.combinedClickable(onClick = { onOpenGroup("ar${first.artist}") }) else Modifier,
                        )
                        val minutes = list.sumOf { it.durationMs } / 60_000
                        Text(
                            listOfNotNull(tracksWord(list.size), "$minutes мин", if (discs > 1) "$discs диска" else null).joinToString(" · "),
                            color = t.muted, fontSize = 13.sp,
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BigButton("Слушать", Icons.Rounded.PlayArrow, primary = true, modifier = Modifier.weight(1f)) { vm.play(list, 0) }
                        BigButton("Перемешать", Icons.Rounded.Shuffle, primary = false, modifier = Modifier.weight(1f)) { vm.shuffleAll(list) }
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }
            if (albums.size > 1) {
                item(key = "albums", contentType = "albums") {
                    Column {
                        Text("Альбомы", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                            items(albums, key = { it.first().albumId }) { v ->
                                val a = v.first()
                                Column(Modifier.width(120.dp).combinedClickable(onClick = { onOpenGroup("al${a.albumId}") })) {
                                    CoverArt(a, Modifier.size(120.dp), if (square) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp), size = 256)
                                    Spacer(Modifier.height(6.dp))
                                    Text(a.album.ifBlank { "Без альбома" }, color = t.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    v.firstOrNull { it.year > 0 }?.let { Text(it.year.toString(), color = t.muted, fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                }
            }
            itemsIndexed(list, key = { _, tr -> tr.id }, contentType = { _, _ -> "track" }) { i, tr ->
                if (isAlbum && discs > 1 && (i == 0 || list[i - 1].disc != tr.disc)) {
                    Text("Диск ${tr.disc}", color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                }
                val number = if (isAlbum && tr.trackNumber % 1000 > 0) tr.trackNumber % 1000 else i + 1
                TrackRow(
                    tr, number,
                    current = player.current?.id == tr.id,
                    playing = player.isPlaying,
                    onLongClick = { onTrackMenu(MenuTarget(tr)) },
                ) { vm.play(list, i) }
            }
            if (list.isEmpty()) {
                item(key = "empty") {
                    Text("Здесь пока пусто — возможно, файлы удалены или папка исключена.", color = t.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 24.dp))
                }
            }
        }
        MiniPlayer(
            player = player,
            vm = vm,
            haze = null,
            onOpen = onOpenPlayer,
            onToggle = vm::togglePlay,
            onNext = vm::next,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        )
    }
}
