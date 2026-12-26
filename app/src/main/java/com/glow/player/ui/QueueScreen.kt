package com.glow.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.foundation.lazy.items
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.rounded.DragHandle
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
import androidx.compose.ui.graphics.Brush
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
import com.glow.player.MainViewModel
import com.glow.player.PlayerUi
import com.glow.player.data.AppStyle
import kotlin.math.roundToInt

private val RowHeight = 64.dp

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun QueueScreen(vm: MainViewModel, player: PlayerUi, autoContinue: Boolean, onBack: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val glass = ui.style == AppStyle.GLASS
    val swiss = ui.style == AppStyle.SWISS
    val mg = ui.mGlass
    // Material Glass: очередь — выдвижная стеклянная панель, тянется вниз, чтобы закрыть.
    var sheetDrag by remember { mutableFloatStateOf(0f) }
    val closePx = with(LocalDensity.current) { 140.dp.toPx() }
    val rowPx = with(LocalDensity.current) { RowHeight.toPx() }

    var dragFrom by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val entries by rememberUpdatedState(player.upNext)
    val removed by vm.removed.collectAsStateWithLifecycle()
    val hasPrevious by vm.hasPreviousQueue.collectAsStateWithLifecycle()
    val playlistQueue by vm.playlistQueue.collectAsStateWithLifecycle()
    val recent = remember(player.current?.id) { vm.recentlyPlayed(20).filter { it.id != player.current?.id } }

    fun cardModifier(shape: androidx.compose.ui.graphics.Shape): Modifier = when {
        glass -> Modifier.glass(shape, 0.10f)
        mg -> Modifier.clip(shape).background(Color.White.copy(alpha = 0.07f)).border(1.dp, Color.White.copy(alpha = 0.08f), shape)
        else -> Modifier.clip(shape).background(t.surface).border(1.dp, t.line, shape)
    }

    Box(Modifier.fillMaxSize()) {
        if (glass) GlassBackdrop(ui.accent)
        else if (mg) AmbientBackdrop(ui.glassTint, ui.glow.coerceAtLeast(0.5f))
        else AmbientBackdrop(ui.accent, ui.glow * 0.7f)

        Column(
            if (mg) Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 24.dp)
                .graphicsLayer { translationY = sheetDrag }
                .liquidGlass(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 12.dp)
            else Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            if (mg) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragEnd = { if (sheetDrag > closePx) onBack() else sheetDrag = 0f },
                                onDragCancel = { sheetDrag = 0f },
                            ) { _: androidx.compose.ui.input.pointer.PointerInputChange, dy: Float -> sheetDrag = (sheetDrag + dy).coerceAtLeast(0f) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(40.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.35f)))
                }
            }
            // 2.5: не помещаются в строку (широкий шрифт, есть прошлая очередь) — кнопки переходят на вторую, а не давят заголовок.
            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (mg) GlassIconButton(Icons.Rounded.KeyboardArrowDown, "Назад к плееру", onBack)
                    else RoundIconButton(Icons.Rounded.ArrowBack, "Назад к плееру", onBack, background = if (swiss) Color.Transparent else t.surface, glassy = glass)
                    Text(
                        if (swiss) "ОЧЕРЕДЬ" else "Очередь",
                        color = t.text,
                        fontSize = if (swiss) 13.sp else 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
                androidx.compose.foundation.layout.FlowRow(Modifier.heightIn(min = 48.dp), verticalArrangement = Arrangement.Center) {
                    if (hasPrevious) {
                        Text(
                            if (swiss) "ПРОШЛАЯ" else "Прошлая очередь",
                            color = ui.accentText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clickable(role = Role.Button, onClick = vm::restorePreviousQueue)
                                .padding(10.dp),
                        )
                    }
                    Text(
                        if (swiss) "В ПЛЕЙЛИСТ" else "В плейлист",
                        color = ui.accentText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable(role = Role.Button) { vm.saveQueueAsPlaylist() }
                            .padding(10.dp),
                    )
                    Text(
                        if (swiss) "ОЧИСТИТЬ" else "Очистить",
                        color = t.muted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable(role = Role.Button, onClick = vm::clearUpNext)
                            .padding(12.dp),
                    )
                }
            }

            // Сейчас играет
            player.current?.let { cur ->
                Spacer(Modifier.height(16.dp))
                Box {
                    if (ui.glow > 0.01f) {
                        Box(
                            Modifier
                                .size(110.dp)
                                .background(Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.6f * ui.glow), Color.Transparent)))
                        )
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(104.dp)
                            .then(cardModifier(t.cardShape))
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CoverArt(cur, Modifier.size(76.dp), if (swiss) RoundedCornerShape(0.dp) else RoundedCornerShape(18.dp), size = 192)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text("СЕЙЧАС ИГРАЕТ", color = ui.accentText, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                            Text(cur.title, color = t.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(cur.artist, color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        PlayingMark(ui.accentText, player.isPlaying, height = 18.dp)
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (swiss) "ДАЛЕЕ" else "Далее", color = t.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    val minutes = player.upNext.sumOf { it.track.durationMs } / 60_000
                    Text("${tracksWord(player.upNext.size)} · $minutes мин · удерживай, чтобы переставить", color = t.muted, fontSize = 12.sp)
                }
                RoundIconButton(
                    Icons.Rounded.Shuffle,
                    "Перемешать очередь",
                    vm::toggleShuffle,
                    background = if (player.shuffle) ui.accent.copy(alpha = 0.2f) else t.surface,
                    tint = if (player.shuffle) ui.accentText else t.muted,
                    shape = if (swiss) RoundedCornerShape(0.dp) else androidx.compose.foundation.shape.CircleShape,
                    iconSize = 18.dp,
                )
            }
            Spacer(Modifier.height(6.dp))

            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
                itemsIndexed(player.upNext, key = { _, e -> "${e.index}:${e.track.id}" }) { pos, entry ->
                    val dragging = pos == dragFrom
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(RowHeight)
                            .zIndex(if (dragging) 1f else 0f)
                            .graphicsLayer {
                                translationY = if (dragging) dragOffset else 0f
                                scaleX = if (dragging) 1.02f else 1f
                                scaleY = if (dragging) 1.02f else 1f
                            }
                            .background(if (dragging) t.surfaceStrong else Color.Transparent)
                            .pointerInput(entry.index, pos) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        dragFrom = pos
                                        dragOffset = 0f
                                    },
                                    onDragEnd = {
                                        val steps = (dragOffset / rowPx).roundToInt()
                                        val to = (dragFrom + steps).coerceIn(0, entries.lastIndex)
                                        if (dragFrom >= 0 && to != dragFrom) vm.moveInUpNext(dragFrom, to)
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
                            }
                            .clickable { vm.playQueueItem(entry.index) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CoverArt(entry.track, Modifier.size(48.dp), if (swiss) RoundedCornerShape(0.dp) else RoundedCornerShape(12.dp), size = 144)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(entry.track.title, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${entry.track.artist} · ${formatTime(entry.track.durationMs)}",
                                color = t.muted,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        RoundIconButton(
                            Icons.Rounded.PushPin,
                            if (entry.pinned) "Открепить" else "Закрепить в начале",
                            { vm.togglePin(entry) },
                            tint = if (entry.pinned) ui.accentText else t.muted.copy(alpha = 0.6f),
                            iconSize = 18.dp,
                        )
                        RoundIconButton(Icons.Rounded.Close, "Убрать из очереди", { vm.removeFromQueue(entry.index) }, tint = t.muted, iconSize = 18.dp)
                        Icon(Icons.Rounded.DragHandle, contentDescription = null, tint = t.muted, modifier = Modifier.size(20.dp))
                    }
                }
                if (recent.isNotEmpty()) {
                    item(key = "recent-title") {
                        Text(
                            if (swiss) "НЕДАВНО ИГРАЛИ" else "Недавно играли",
                            color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                            modifier = Modifier.padding(top = 20.dp, bottom = 6.dp),
                        )
                    }
                    items(recent, key = { "recent-${it.id}" }) { tr ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(58.dp)
                                .clickable { vm.playNext(listOf(tr)) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CoverArt(tr, Modifier.size(42.dp), if (swiss) RoundedCornerShape(0.dp) else RoundedCornerShape(10.dp), size = 144)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(tr.title, color = t.text.copy(alpha = 0.85f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(tr.artist, color = t.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("Следующим", color = ui.accentText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // «Вернуть» после удаления — 6 секунд.
            removed?.let { r ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(t.cardShape)
                        .background(t.surfaceStrong.copy(alpha = 1f))
                        .border(1.dp, t.line, t.cardShape)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Убрано «${r.track.title}»", color = t.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(
                        "Вернуть", color = ui.accentText, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.clickable(role = Role.Button, onClick = vm::undoRemove).tapHeight().padding(start = 12.dp),
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .then(cardModifier(t.cardShape))
                    .padding(start = 18.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (playlistQueue) {
                    // 2.1: очередь плейлиста — только его треки, похожие не добавляются.
                    Column(Modifier.weight(1f)) {
                        Text("Играет плейлист", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("Только его треки. В конце — остановка", color = t.muted, fontSize = 12.sp)
                    }
                    Text(
                        if (swiss) "ВЕСЬ ПЛЕЙЛИСТ" else "Весь плейлист",
                        color = ui.accentText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable(role = Role.Button, onClick = vm::restoreWholePlaylist).tapHeight().padding(10.dp),
                    )
                } else {
                    Column(Modifier.weight(1f)) {
                        Text("Продолжать похожими", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("Когда очередь кончится — из треков на устройстве", color = t.muted, fontSize = 12.sp)
                    }
                    Text(
                        if (swiss) "ЕЩЁ" else "Ещё треки",
                        color = ui.accentText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable(role = Role.Button, onClick = vm::addMoreSimilar).tapHeight().padding(10.dp),
                    )
                    GlowSwitch(autoContinue, { on -> vm.updateSettings { it.copy(autoContinue = on) } })
                }
            }
        }
    }
}
