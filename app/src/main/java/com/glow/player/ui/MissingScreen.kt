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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.data.AppStyle
import com.glow.player.data.MissingTrack

/**
 * Безопасное обновление библиотеки: треки, которые пропали после пересканирования,
 * хотя на них ссылаются плейлисты, история или оценки. Можно перенести на новый файл,
 * убрать отовсюду или оставить как есть.
 */
@Composable
fun MissingScreen(vm: MainViewModel, onBack: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val missing by vm.missing.collectAsStateWithLifecycle()
    val found = missing.count { it.candidate != null }

    Box(Modifier.fillMaxSize()) {
        if (ui.style == AppStyle.GLASS) GlassBackdrop(ui.accent) else AmbientBackdrop(ui.accent, ui.glow * 0.5f)
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface)
                    Text("Пропавшие треки", color = t.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 12.dp))
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "Эти файлы пропали из медиатеки — их переместили, переименовали или удалили. " +
                        "На них ссылаются плейлисты, избранное, история или оценки. Если файл найден на новом месте, всё можно перенести на него.",
                    color = t.muted, fontSize = 13.sp, lineHeight = 18.sp,
                )
                if (found > 1) {
                    Spacer(Modifier.height(14.dp))
                    ActionButton("Перенести все найденные ($found)", primary = true) { vm.relinkAll() }
                }
                Spacer(Modifier.height(16.dp))
                if (missing.isEmpty()) {
                    Text("Всё на месте — пропавших треков нет.", color = t.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 24.dp))
                }
            }
            items(missing, key = { it.known.id }) { m -> MissingCard(m, vm) }
        }
    }
}

@Composable
private fun MissingCard(m: MissingTrack, vm: MainViewModel) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = t.cardShape
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(shape)
            .background(t.surface)
            .border(1.dp, t.line, shape)
            .padding(14.dp),
    ) {
        Text(m.known.title, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
        Text(m.known.artist, color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (m.uses.isNotBlank()) Text(m.uses, color = ui.accentText, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(10.dp))
        val c = m.candidate
        if (c != null) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.surfaceStrong).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverArt(c, Modifier.size(40.dp), RoundedCornerShape(if (t.square) 0.dp else 8.dp), size = 96)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Нашёлся здесь", color = t.muted, fontSize = 11.sp)
                    Text(c.folder.ifBlank { c.fileName }, color = t.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(formatTime(c.durationMs), color = t.muted, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("Перенести", primary = true, modifier = Modifier.weight(1f)) { vm.relink(m, c) }
                ActionButton("Убрать", modifier = Modifier.weight(1f)) { vm.forgetMissing(m) }
            }
        } else {
            Text("Файл не найден — возможно, удалён.", color = t.muted, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("Убрать отовсюду", modifier = Modifier.weight(1f)) { vm.forgetMissing(m) }
                ActionButton("Оставить", modifier = Modifier.weight(1f)) { vm.ignoreMissing(m) }
            }
        }
    }
}

@Composable
internal fun ActionButton(text: String, primary: Boolean = false, modifier: Modifier = Modifier.fillMaxWidth(), onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp)
    Box(
        modifier
            .height(44.dp)
            .clip(shape)
            .background(if (primary) t.primaryButton else t.surfaceStrong)
            .border(1.dp, if (primary) t.primaryButton else t.line, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (primary) t.onPrimaryButton else t.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}
