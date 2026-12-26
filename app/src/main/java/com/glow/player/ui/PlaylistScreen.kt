package com.glow.player.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.glow.player.data.AppStyle
import com.glow.player.data.Track
import kotlin.math.roundToInt

private val PlRowHeight = 66.dp

/**
 * Экран плейлиста. Для своих плейлистов ([playlistId] не null) можно переименовать,
 * удалить и переставлять треки за «ручку» справа.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlaylistScreen(
    title: String,
    subtitle: String,
    tracks: List<Track>,
    playlistId: String?,
    currentId: Long?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onShuffle: (List<Track>) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onMove: (Int, Int) -> Unit,
    onTrackMenu: (MenuTarget) -> Unit,
    onAddTracks: (() -> Unit)? = null,
    vm: com.glow.player.MainViewModel? = null,
    player: com.glow.player.PlayerUi? = null,
    onOpenPlayer: () -> Unit = {},
    onExport: (() -> Unit)? = null,
) {
    val ui = LocalUi.current
    val t = ui.t
    val swiss = ui.style == AppStyle.SWISS
    val glass = ui.style == AppStyle.GLASS
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val rowPx = with(LocalDensity.current) { PlRowHeight.toPx() }

    var dragFrom by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val size by rememberUpdatedState(tracks.size)

    Box(Modifier.fillMaxSize()) {
        if (glass) GlassBackdrop(ui.accent) else AmbientBackdrop(ui.accent, ui.glow * 0.7f)

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp, end = 20.dp, top = top + 12.dp,
                bottom = bottom + if (player?.current != null) BottomInset + 20.dp else 40.dp,
            ),
        ) {
            item(key = "header", contentType = "header") {
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface, glassy = glass)
                        Spacer(Modifier.weight(1f))
                        if (playlistId != null) {
                            if (onExport != null) {
                                RoundIconButton(Icons.Rounded.Share, "Сохранить как M3U", onExport, background = t.surface, glassy = glass, iconSize = 20.dp)
                                Spacer(Modifier.width(8.dp))
                            }
                            RoundIconButton(Icons.Rounded.Edit, "Переименовать", onRename, background = t.surface, glassy = glass, iconSize = 20.dp)
                            Spacer(Modifier.width(8.dp))
                            RoundIconButton(Icons.Rounded.Delete, "Удалить плейлист", onDelete, background = t.surface, glassy = glass, iconSize = 20.dp)
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Box(Modifier.size(132.dp)) {
                            CoverGlow(null, ui.accent, ui.glow, Modifier.size(132.dp), pulse = false)
                            PlaylistCover(vm, playlistId, tracks.firstOrNull(), Modifier.size(132.dp), if (swiss) RoundedCornerShape(0.dp) else RoundedCornerShape(22.dp), size = 384)
                        }
                        Spacer(Modifier.width(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (swiss) title.uppercase() else title,
                                color = t.text,
                                fontSize = if (swiss) 30.sp else 24.sp,
                                lineHeight = if (swiss) 28.sp else 28.sp,
                                fontWeight = if (swiss) FontWeight.Black else FontWeight.ExtraBold,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(subtitle, color = t.muted, fontSize = 13.sp, maxLines = 2)
                            val minutes = tracks.sumOf { it.durationMs } / 60_000
                            Text("${tracksWord(tracks.size)} · $minutes мин", color = t.muted, fontSize = 13.sp)
                        }
                    }
                    // Своя обложка и цвет плейлиста.
                    if (vm != null && playlistId != null) {
                        Spacer(Modifier.height(10.dp))
                        PlaylistLookRow(vm, playlistId)
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BigButton("Слушать", Icons.Rounded.PlayArrow, primary = true, modifier = Modifier.weight(1f)) { onPlay(tracks, 0) }
                        BigButton("Перемешать", Icons.Rounded.Shuffle, primary = false, modifier = Modifier.weight(1f)) { onShuffle(tracks) }
                    }
                    if (playlistId != null && onAddTracks != null) {
                        Spacer(Modifier.height(10.dp))
                        BigButton("Добавить треки", Icons.Rounded.Add, primary = false, modifier = Modifier.fillMaxWidth(), onClick = onAddTracks)
                    }
                    Spacer(Modifier.height(12.dp))
                    if (tracks.isEmpty()) {
                        Text(
                            if (playlistId != null) "Пока пусто. Нажми «Добавить треки» и отметь нужные галочками." else "Здесь пока ничего нет.",
                            color = t.muted,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                }
            }

            itemsIndexed(tracks, key = { i, tr -> "$i:${tr.id}" }, contentType = { _, _ -> "track" }) { i, tr ->
                val dragging = i == dragFrom
                val current = tr.id == currentId
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(PlRowHeight)
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (dragging) dragOffset else 0f
                            scaleX = if (dragging) 1.02f else 1f
                            scaleY = if (dragging) 1.02f else 1f
                        }
                        .background(if (dragging) t.surfaceStrong else Color.Transparent)
                        .trackPress(
                            tr,
                            onLongClick = { onTrackMenu(MenuTarget(tr, playlistId, if (playlistId != null) i else -1)) },
                            selecting = false,
                            onClick = { onPlay(tracks, i) },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (swiss) {
                        Text((i + 1).toString().padStart(3, '0'), color = if (current) ui.accent else t.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(40.dp))
                    } else {
                        CoverArt(tr, Modifier.size(48.dp), RoundedCornerShape(12.dp), size = 144)
                        Spacer(Modifier.width(14.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            tr.title,
                            color = if (current) ui.accentText else t.text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(tr.artist, color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (current) {
                        PlayingMark(ui.accentText, isPlaying, Modifier.width(18.dp))
                        Spacer(Modifier.width(10.dp))
                    } else {
                        Text(formatTime(tr.durationMs), color = t.muted, fontSize = 13.sp)
                        Spacer(Modifier.width(6.dp))
                    }
                    if (playlistId != null) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .pointerInput(i) {
                                    detectDragGestures(
                                        onDragStart = {
                                            dragFrom = i
                                            dragOffset = 0f
                                        },
                                        onDragEnd = {
                                            val to = (dragFrom + (dragOffset / rowPx).roundToInt()).coerceIn(0, size - 1)
                                            if (dragFrom >= 0 && to != dragFrom) onMove(dragFrom, to)
                                            dragFrom = -1
                                            dragOffset = 0f
                                        },
                                        onDragCancel = {
                                            dragFrom = -1
                                            dragOffset = 0f
                                        },
                                    ) { change, amount ->
                                        change.consume()
                                        dragOffset += amount.y
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.DragHandle, contentDescription = "Перетащить", tint = t.muted, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }

        // Тот же мини-плеер, что и в медиатеке.
        if (vm != null && player?.current != null) {
            MiniPlayer(
                player = player,
                vm = vm,
                haze = null,
                onOpen = onOpenPlayer,
                onToggle = vm::togglePlay,
                onNext = vm::next,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding(),
            )
        }
    }
}

@Composable
fun BigButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = when {
        t.radius == 0.dp -> RoundedCornerShape(0.dp)
        else -> RoundedCornerShape(26.dp)
    }
    val bg = when {
        primary && ui.style == AppStyle.SWISS -> ui.accent
        primary && ui.style == AppStyle.GLASS -> Color.White.copy(alpha = 0.9f)
        primary -> t.primaryButton
        else -> t.surface
    }
    val fg = when {
        primary && (ui.style == AppStyle.SWISS || ui.style == AppStyle.GLASS) -> Color(0xFF0B0B0F)
        primary -> t.onPrimaryButton
        else -> t.text
    }
    Row(
        modifier
            .height(52.dp)
            .clip(shape)
            .background(bg)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        FitText(if (ui.style == AppStyle.SWISS) text.uppercase() else text, color = fg, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
    }
}
