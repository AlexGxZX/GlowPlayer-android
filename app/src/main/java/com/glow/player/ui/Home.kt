package com.glow.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.MainViewModel
import com.glow.player.PlayerUi
import com.glow.player.data.AppStyle
import com.glow.player.data.Insights
import com.glow.player.data.Mood
import com.glow.player.data.PlayEvent
import com.glow.player.data.TimeSlot
import com.glow.player.data.Track

/**
 * «Главная»: продолжить, микс под время суток, недавнее, забытые сокровища,
 * плитки настроений и радио — всё из твоей собственной истории.
 */
@Composable
fun HomeFeed(
    vm: MainViewModel,
    player: PlayerUi,
    tracks: List<Track>,
    history: List<PlayEvent>,
    skips: Map<Long, Int>,
    moodCounts: Map<Mood, Int>,
    analyzed: Int,
    onOpenMood: (Mood) -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenStats: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    // Подборки по всей истории считаются в фоне — главная открывается и листается без рывков.
    val feed by androidx.compose.runtime.produceState(HomeData(), tracks, history, skips) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val byId = tracks.associateBy { it.id }
            HomeData(
                recent = Insights.recent(history, byId, 14),
                treasures = Insights.treasures(history, byId, skips),
                mixes = TimeSlot.entries.associateWith { Insights.timeMix(history, byId, it) },
            )
        }
    }
    val recent = feed.recent
    val treasures = feed.treasures
    val slot = remember { TimeSlot.now() }
    val mixes = feed.mixes
    val lastPlayed = recent.firstOrNull()

    Column(Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(14.dp))
        // Продолжить
        val cur = player.current ?: lastPlayed
        if (cur != null) {
            ContinueCard(
                track = cur,
                playing = player.current != null && player.isPlaying,
                live = player.current != null,
                onClick = { if (player.current != null) onOpenPlayer() else vm.startRadio(cur) },
                onToggle = { if (player.current != null) vm.togglePlay() else vm.startRadio(cur) },
            )
        } else if (tracks.isNotEmpty()) {
            HomeHint("Послушай пару треков — здесь появятся продолжение, миксы и подборки из твоей истории.")
        }

        // Микс под время суток: сначала текущий, потом остальные.
        val ordered = listOf(slot) + TimeSlot.entries.filter { it != slot }
        val withMusic = ordered.filter { (mixes[it]?.size ?: 0) >= 5 }
        if (withMusic.isNotEmpty()) {
            HomeTitle("Миксы по времени суток")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(withMusic, key = { it.name }) { s ->
                    val list = mixes.getValue(s)
                    MixTile(s.title, if (s == slot) "Сейчас · ${tracksWord(list.size)}" else tracksWord(list.size), list.take(4), highlight = s == slot) {
                        vm.play(vm.smartOrder(list), 0)
                    }
                }
            }
        }

        if (recent.isNotEmpty()) {
            HomeTitle("Недавнее")
            CoverRow(recent) { tr -> vm.startRadio(tr) }
            Text("Нажми на обложку — включится радио по этому треку", color = t.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
        }

        if (treasures.isNotEmpty()) {
            HomeTitle("Забытые сокровища", action = "Слушать все") { vm.play(vm.smartOrder(treasures), 0) }
            Text("Слушал часто, не пропускал — а потом забыл", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
            CoverRow(treasures) { tr -> vm.play(treasures, treasures.indexOf(tr).coerceAtLeast(0)) }
        }

        HomeTitle("Настроение")
        if (analyzed == 0) {
            HomeHint("Плеер ещё не послушал твою музыку. Включи зарядку — анализ пойдёт сам, или нажми «Анализировать сейчас» в настройках.")
        } else {
            MoodGrid(moodCounts, onOpenMood)
        }

        HomeTitle("Ещё")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickTile("Радио", "По последнему треку", Modifier.weight(1f), enabled = cur != null) { cur?.let(vm::startRadio) }
            QuickTile("Профиль", "Статистика и отчёты", Modifier.weight(1f)) { onOpenStats() }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun HomeTitle(text: String, action: String? = null, onAction: () -> Unit = {}) {
    val ui = LocalUi.current
    Row(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (ui.style == AppStyle.SWISS) text.uppercase() else text,
            color = ui.t.text,
            fontSize = if (ui.mGlass) 22.sp else 19.sp,
            fontWeight = if (ui.style == AppStyle.SWISS) FontWeight.Black else FontWeight.ExtraBold,
            modifier = Modifier.weight(1f),
        )
        if (action != null) {
            Text(
                action, color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onAction).padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun HomeHint(text: String) {
    Text(text, color = LocalUi.current.t.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(vertical = 8.dp))
}

@Composable
private fun ContinueCard(track: Track, playing: Boolean, live: Boolean, onClick: () -> Unit, onToggle: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(24.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(ui.accent.copy(alpha = 0.42f), ui.accent.copy(alpha = 0.10f))))
            .border(1.dp, ui.accent.copy(alpha = 0.25f), shape)
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverArt(track, Modifier.size(72.dp), if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp), size = 192)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(if (live) "ПРОДОЛЖИТЬ" else "ВКЛЮЧИТЬ СНОВА", color = ui.accentText, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Text(track.title, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (live) track.artist else "${track.artist} · радио",
                    color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier
                    .size(52.dp)
                    .pressable(bounded = false, haptic = true, onClick = onToggle)
                    .clip(if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(26.dp))
                    .background(t.primaryButton),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (!live) Icons.Rounded.Radio else if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playing) "Пауза" else "Играть",
                    tint = t.onPrimaryButton,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
}

/** Плитка микса: коллаж из четырёх обложек. */
@Composable
private fun MixTile(title: String, subtitle: String, covers: List<Track>, highlight: Boolean, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(20.dp)
    Column(
        Modifier
            .width(150.dp)
            .clip(shape)
            .background(if (highlight) ui.accent.copy(alpha = 0.22f) else t.surface)
            .border(1.dp, if (highlight) ui.accent.copy(alpha = 0.4f) else t.line, shape)
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        val inner = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp)
        Column(Modifier.fillMaxWidth().aspectRatio(1f).clip(inner)) {
            covers.chunked(2).take(2).forEach { row ->
                Row(Modifier.weight(1f)) {
                    row.forEach { tr -> CoverArt(tr, Modifier.weight(1f).aspectRatio(1f), RoundedCornerShape(0.dp), size = 144) }
                    if (row.size < 2) Box(Modifier.weight(1f).aspectRatio(1f).background(ui.accent.copy(alpha = 0.3f)))
                }
            }
        }
        Text(title, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
        Text(subtitle, color = if (highlight) ui.accentText else t.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
    }
}

@Composable
private fun CoverRow(list: List<Track>, onClick: (Track) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list, key = { it.id }) { tr ->
            Column(Modifier.width(110.dp).clickable { onClick(tr) }) {
                CoverArt(tr, Modifier.size(110.dp), if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp), size = 256)
                Text(tr.title, color = t.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                Text(tr.artist, color = t.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun QuickTile(title: String, subtitle: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(18.dp)
    Column(
        modifier
            .height(76.dp)
            .clip(shape)
            .background(t.surface)
            .border(1.dp, t.line, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, color = if (enabled) t.text else t.muted, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
        Text(subtitle, color = t.muted, fontSize = 12.sp)
    }
}


private data class HomeData(
    val recent: List<Track> = emptyList(),
    val treasures: List<Track> = emptyList(),
    val mixes: Map<TimeSlot, List<Track>> = emptyMap(),
)
