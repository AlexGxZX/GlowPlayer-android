package com.glow.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.data.LyricsBase
import com.glow.player.data.LyricsHit
import com.glow.player.data.LyricsSearch
import com.glow.player.data.Track
import kotlin.math.abs

/** Что ответила база: null в [error] и пустой список — такого текста там нет. */
internal data class BaseAnswer(val hits: List<LyricsHit>, val error: String?)

/** 2.4.1: найти текст в нескольких базах и выбрать подходящий, как на ПК. */
@Composable
fun LyricsSearchDialog(vm: MainViewModel, track: Track, onDismiss: () -> Unit) {
    // Настройку читаем, чтобы список баз был нынешним; сами базы даёт vm.
    val settings by vm.settings.collectAsStateWithLifecycle()
    val bases = remember(settings.look) { vm.lyricsBases() }
    val start = remember(track.id) { vm.originalTrack(track).let { LyricsSearch.variants(it.artist, it.title).last() } }
    var artist by remember(track.id) { mutableStateOf(start.first) }
    var title by remember(track.id) { mutableStateOf(start.second) }
    var run by remember { mutableIntStateOf(0) }
    val answers = remember { mutableStateMapOf<LyricsBase, BaseAnswer>() }
    LaunchedEffect(track.id, run) {
        answers.clear()
        if (title.isNotBlank()) LyricsSearch.candidates(artist, title, track.durationMs / 1000.0, bases) { b, hits, error -> answers[b] = BaseAnswer(hits, error) }
    }
    BackHandler { onDismiss() }
    LyricsSearchContent(
        artist, title, track.durationMs, bases, answers,
        onArtist = { artist = it }, onTitle = { title = it }, onSearch = { run++ },
        onTake = { vm.takeLyrics(track, it); onDismiss() }, onDismiss = onDismiss,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LyricsSearchContent(
    artist: String, title: String, durationMs: Long, bases: List<LyricsBase>, answers: Map<LyricsBase, BaseAnswer>,
    onArtist: (String) -> Unit, onTitle: (String) -> Unit, onSearch: () -> Unit, onTake: (LyricsHit) -> Unit, onDismiss: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val secs = durationMs / 1000.0
    val found = answers.values.flatMap { it.hits }.sortedBy { LyricsSearch.score(it, secs) }
    var open by remember { mutableStateOf<LyricsHit?>(null) }
    val focus = LocalFocusManager.current
    Column(
        Modifier.fillMaxSize().background(t.bg).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { focus.clearFocus() }
            .statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Найти текст", color = t.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            RoundIconButton(Icons.Rounded.Close, "Закрыть", onDismiss, background = t.surface)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchField(artist, "Исполнитель", onArtist) { focus.clearFocus(); onSearch() }
                SearchField(title, "Название", onTitle) { focus.clearFocus(); onSearch() }
            }
            Spacer(Modifier.width(10.dp))
            RoundIconButton(Icons.Rounded.Search, "Искать", { focus.clearFocus(); onSearch() }, background = ui.accent, tint = contentOn(ui.accent), size = 52.dp)
        }
        // Что ответила каждая база: видно, где пусто, а где нет связи.
        FlowRow(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            bases.forEach { b ->
                val a = answers[b]
                val state = when {
                    a == null -> "ищу…"
                    a.error != null -> a.error
                    a.hits.isEmpty() -> "нет"
                    else -> a.hits.size.toString()
                }
                Row(Modifier.clip(RoundedCornerShape(if (t.square) 0.dp else 10.dp)).background(t.surface).padding(horizontal = 9.dp, vertical = 5.dp)) {
                    Text(b.title, color = if (a?.hits.isNullOrEmpty()) t.muted else t.text, fontSize = 12.sp)
                    Spacer(Modifier.width(5.dp))
                    Text(state, color = if (a?.hits.isNullOrEmpty()) t.muted else ui.accentText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (found.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    when {
                        bases.isEmpty() -> "Все источники выключены: Настройки → Тексты песен"
                        answers.size < bases.size -> "Ищу текст…"
                        else -> "Ничего не нашлось. Попробуй написать иначе."
                    },
                    color = t.muted, fontSize = 15.sp, modifier = Modifier.padding(24.dp),
                )
            }
        } else LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(found) { h -> HitCard(h, secs, open == h, { open = if (open == h) null else h }) { onTake(h) } }
        }
    }
}

/** Значок виден и на светлом, и на тёмном акценте. */
private fun contentOn(c: Color) = if (c.luminance() > 0.55f) Color(0xFF101014) else Color.White

private val stamps = Regex("\\[[^\\]]*]|<\\d[^>]*>")

@Composable
private fun HitCard(h: LyricsHit, secs: Double, open: Boolean, onToggle: () -> Unit, onTake: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val lines = remember(h) { h.text.lines().map { it.replace(stamps, "").trim() }.filter { it.isNotEmpty() } }
    Column(
        Modifier.fillMaxWidth().clip(t.cardShape).background(t.surface).border(1.dp, t.line, t.cardShape)
            .clickable(onClick = onToggle).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(AnnotatedString(listOf(h.artist, h.title).filter { it.isNotBlank() }.joinToString(" — ")), color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val kind = if (h.byWord) "по словам" else if (h.synced) "с таймингом" else "без тайминга"
                val length = if (h.duration > 0) " · " + formatTime((h.duration * 1000).toLong()) else ""
                Text("${h.base.title} · $kind$length", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                if (h.synced && secs > 0 && h.duration > 0 && abs(h.duration - secs) > 4) {
                    Text("Длина другая — тайминг может не совпасть", color = ui.accentText, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.width(10.dp))
            RoundIconButton(Icons.Rounded.Check, "Взять", onTake, background = ui.accent, tint = contentOn(ui.accent))
        }
        Text(
            AnnotatedString(if (open) lines.joinToString("\n") else lines.take(3).joinToString(" / ")),
            color = t.text.copy(alpha = 0.8f), fontSize = 13.sp, lineHeight = 19.sp,
            maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun SearchField(value: String, hint: String, onChange: (String) -> Unit, onSearch: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = RoundedCornerShape(if (t.square) 0.dp else 14.dp)
    Box(
        Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(shape).background(t.surface).border(1.dp, t.line, shape).padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Text(hint, color = t.muted, fontSize = 15.sp)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = TextStyle(color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Medium), cursorBrush = SolidColor(ui.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
