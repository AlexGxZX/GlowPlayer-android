package com.glow.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.data.AppStyle
import com.glow.player.data.Moment
import com.glow.player.data.Track
import com.glow.player.playback.Hand
import java.util.Locale

/** Glow X: «Моменты» — сохранённые петли. Нажал — место повторяется, пока не остановишь или не уйдёшь с экрана. */
@Composable
fun MomentsScreen(vm: MainViewModel, onBack: () -> Unit, onOpenPlayer: () -> Unit, onRename: (NameRequest) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val moments by vm.moments.collectAsStateWithLifecycle()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val on by vm.momentOn.collectAsStateWithLifecycle()
    val byId = remember(tracks) { tracks.associateBy { it.id } }
    var open by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { vm.stopMoment() } }

    Box(Modifier.fillMaxSize()) {
        if (ui.style == AppStyle.GLASS) GlassBackdrop(ui.accent) else AmbientBackdrop(ui.accent, ui.glow * 0.5f)
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        ) {
            item(key = "head") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface)
                    Text("Моменты", color = t.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 12.dp))
                }
                Spacer(Modifier.height(16.dp))
                if (moments.isEmpty()) Text(
                    "Здесь живут любимые места песен. В плеере удержи палец на обложке: кусок начнёт повторяться ровно в такт. Отпусти и нажми «В Моменты».",
                    color = t.muted, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            items(moments, key = { it.id }) { m ->
                MomentCard(
                    m, byId[m.trackId], playing = on == m.id, open = open == m.id,
                    onPlay = { if (on == m.id) vm.stopMoment() else vm.playMoment(m, loop = true) },
                    onMore = { open = if (open == m.id) null else m.id },
                    onSong = { vm.playMoment(m, loop = false); onOpenPlayer() },
                    onRename = { onRename(NameRequest("Переименовать", I18n.tr(m.name), "Сохранить") { vm.renameMoment(m.id, it) }) },
                    onDelete = { vm.deleteMoment(m.id) },
                )
            }
        }
    }
}

@Composable
private fun MomentCard(
    m: Moment, track: Track?, playing: Boolean, open: Boolean,
    onPlay: () -> Unit, onMore: () -> Unit, onSong: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = t.cardShape
    val done = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        done.floatValue = 0f
        while (playing) withFrameNanos {
            Hand.positionMs?.let { p -> done.floatValue = ((p - m.from) / m.lengthMs).coerceIn(0.0, 1.0).toFloat() }
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(shape).background(t.surface)
            .border(1.dp, if (playing) ui.accent.copy(alpha = 0.7f) else t.line, shape),
    ) {
        Row(
            Modifier.fillMaxWidth()
                // Сколько круга прошло — видно прямо на карточке.
                .drawBehind { if (playing) drawRect(ui.accent.copy(alpha = 0.16f), size = Size(size.width * done.floatValue, size.height)) }
                .clickable(role = Role.Button, onClick = onPlay)
                .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f).alpha(if (track == null) 0.5f else 1f), verticalAlignment = Alignment.CenterVertically) {
                CoverArt(track, Modifier.size(52.dp), RoundedCornerShape(if (t.square) 0.dp else 12.dp), size = 144)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(m.name, color = if (playing) ui.accentText else t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(m.title, color = t.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val len = String.format(Locale.US, "%.1f", m.lengthMs / 1000) + " " + I18n.tr("с")
                    Text(
                        if (track == null) "Файла сейчас нет" else if (m.artist.isBlank()) len else "$len · ${m.artist}",
                        color = t.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            RoundIconButton(if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, if (playing) "Остановить" else "Повторять", onPlay)
            RoundIconButton(Icons.Rounded.MoreVert, "Ещё", onMore)
        }
        if (open) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (track != null) ActionButton("Открыть песню с этого места", modifier = Modifier.fillMaxWidth(), onClick = onSong)
            // Друг под другом: в половине строки «Переименовать» широким шрифтом не помещается.
            ActionButton("Переименовать", modifier = Modifier.fillMaxWidth(), onClick = onRename)
            ActionButton("Удалить", modifier = Modifier.fillMaxWidth(), onClick = onDelete)
        }
    }
}
