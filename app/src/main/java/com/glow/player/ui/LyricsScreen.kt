package com.glow.player.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.glow.player.data.AppStyle
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.PlayerUi
import com.glow.player.data.Backdrop
import com.glow.player.data.LrcParser
import com.glow.player.data.LyricLine
import com.glow.player.data.Lyrics
import com.glow.player.data.LyricsSource

private enum class LyricsMode { VIEW, EDIT, SYNC }

/**
 * Экран текста песни. Синхронный текст: текущая строка подсвечена и держится по центру,
 * тап по строке — перемотка. Можно вставить свой текст и разметить тайминги тапами.
 */
@Composable
fun LyricsScreen(
    vm: MainViewModel,
    player: PlayerUi,
    bitmap: ImageBitmap?,
    onClose: () -> Unit,
    onPickFile: () -> Unit = {},
    onPickFolder: () -> Unit = {},
    hasFolder: Boolean = false,
    /** null — онлайн-функции выключены. */
    onSearch: ((com.glow.player.data.Track) -> Unit)? = null,
) {
    val ui = LocalUi.current
    val t = ui.t
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    val loading by vm.lyricsLoading.collectAsStateWithLifecycle()
    val track = player.current
    var mode by remember(track?.id) { mutableStateOf(LyricsMode.VIEW) }
    val translation by vm.translation.collectAsStateWithLifecycle()
    var showTranslation by remember { mutableStateOf(true) }
    val clipboardT = androidx.compose.ui.platform.LocalClipboardManager.current
    val engine = rememberBeatEngine(true, player.isPlaying, 0f, ui.particleSyncMs)

    Box(Modifier.fillMaxSize().background(t.bg)) {
        AnimatedBackdrop(
            kind = if (bitmap != null) Backdrop.BLUR_COVER else Backdrop.GRADIENT,
            colors = ui.palette.visual,
            bg = t.bg,
            bitmap = bitmap,
            engine = engine,
            strength = 0.8f,
            running = ui.animations,
        )
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Icons.Rounded.KeyboardArrowDown, "Закрыть текст", onClose, background = t.surface)
                Row(Modifier.weight(1f).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CoverArt(track, Modifier.size(40.dp), RoundedCornerShape(if (t.square) 0.dp else 10.dp), bitmap = bitmap)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(track?.title ?: "—", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            lyrics?.source?.title ?: track?.artist.orEmpty(),
                            color = t.muted, fontSize = 12.sp, maxLines = 1,
                        )
                    }
                }
                if (mode == LyricsMode.VIEW && track != null) {
                    if (lyrics != null && lyrics?.synced == false) {
                        RoundIconButton(Icons.Rounded.Timer, "Разметить тайминги", { mode = LyricsMode.SYNC }, background = t.surface, iconSize = 20.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    if (lyrics != null && onSearch != null) {
                        RoundIconButton(Icons.Rounded.Search, "Найти другой текст", { onSearch(track) }, background = t.surface, iconSize = 20.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    RoundIconButton(Icons.Rounded.Edit, "Изменить текст", { mode = LyricsMode.EDIT }, background = t.surface, iconSize = 20.dp)
                }
            }
            // Перевод: вставляется из буфера (строка на строку текста) и показывается под каждой строкой.
            if (mode == LyricsMode.VIEW && track != null && lyrics != null) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (translation == null) {
                        Text(
                            "+ Перевод из буфера", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                                vm.saveTranslation(track, clipboardT.getText()?.text.orEmpty())
                            }.padding(6.dp),
                        )
                    } else {
                        Text(
                            if (showTranslation) "Скрыть перевод" else "Показать перевод", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { showTranslation = !showTranslation }.padding(6.dp),
                        )
                        Text(
                            "Заменить", color = t.muted, fontSize = 13.sp,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { vm.saveTranslation(track, clipboardT.getText()?.text.orEmpty()) }.padding(6.dp),
                        )
                        Text(
                            "Убрать", color = t.muted, fontSize = 13.sp,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { vm.clearTranslation(track) }.padding(6.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            when {
                track == null -> Empty("Ничего не играет")
                mode == LyricsMode.EDIT -> LyricsEditor(
                    initial = lyrics?.plain ?: "",
                    onCancel = { mode = LyricsMode.VIEW },
                    onSave = { text ->
                        // Текст не менялся — тайминги сохраняем как были.
                        val unchanged = lyrics?.synced == true && text.trim() == lyrics?.plain?.trim()
                        if (!unchanged) vm.saveLyrics(track, text)
                        mode = LyricsMode.VIEW
                    },
                )
                mode == LyricsMode.SYNC -> LyricsSyncer(
                    vm = vm,
                    playing = player.isPlaying,
                    lines = lyrics?.lines?.map { it.text }?.filter { it.isNotBlank() } ?: emptyList(),
                    onCancel = { mode = LyricsMode.VIEW },
                    onSave = { lrc ->
                        vm.saveLyrics(track, lrc)
                        mode = LyricsMode.VIEW
                    },
                )
                loading && lyrics == null -> Empty("Ищу текст…")
                lyrics == null -> NoLyrics(
                    onSearch = onSearch?.let { { it(track) } },
                    onWrite = { mode = LyricsMode.EDIT },
                    onPasteClipboard = { text -> vm.saveLyrics(track, text) },
                    onPickFile = onPickFile,
                    onPickFolder = onPickFolder.takeIf { !hasFolder },
                )
                lyrics!!.synced -> SyncedLyrics(vm, lyrics!!, if (showTranslation) translation else null)
                else -> PlainLyrics(lyrics!!, if (showTranslation) translation else null)
            }
        }
    }
}

@Composable
private fun SyncedLyrics(vm: MainViewModel, lyrics: Lyrics, translation: List<String>?) {
    val ui = LocalUi.current
    val t = ui.t
    val pos by vm.position.collectAsStateWithLifecycle()
    val current = lyrics.indexAt(pos.positionMs + 150)
    // Строки перевода сопоставляются с непустыми строками текста по порядку.
    val trIndex = remember(lyrics, translation) {
        if (translation == null) emptyMap() else {
            var k = 0
            lyrics.lines.mapIndexedNotNull { i, l -> if (l.text.isBlank()) null else translation.getOrNull(k++)?.let { i to it } }.toMap()
        }
    }
    val state = rememberLazyListState()
    LaunchedEffect(current) {
        // Отступ сверху у списка 200dp, поэтому текущая строка встаёт примерно на треть экрана.
        if (current >= 0) {
            if (ui.animations) state.animateScrollToItem(current) else state.scrollToItem(current)
        }
    }
    val look = lyricLook()
    LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 200.dp)) {
        itemsIndexed(lyrics.lines, key = { i, _ -> i }) { i, line ->
            val active = i == current
            val past = i < current
            val color by animateColorAsState(
                when {
                    active -> look.active
                    past -> t.muted.copy(alpha = 0.45f)
                    else -> t.muted.copy(alpha = 0.75f)
                },
                tween(if (ui.animations) 300 else 0), label = "lyricColor",
            )
            val scale by animateFloatAsState(if (active) 1f else 0.94f, tween(if (ui.animations) 300 else 0), label = "lyricScale")
            // Караоке: в активной строке слова подсвечиваются по мере исполнения.
            val words = line.words
            val karaoke = if (active && words != null) {
                androidx.compose.ui.text.buildAnnotatedString {
                    words.forEach { w ->
                        val sung = w.startMs <= pos.positionMs + 120
                        withStyle(androidx.compose.ui.text.SpanStyle(color = if (sung) look.active else t.muted.copy(alpha = 0.55f))) {
                            append(if (look.upper) w.text.uppercase() else w.text)
                        }
                    }
                }
            } else null
            Column(Modifier.fillMaxWidth()) {
            if (karaoke != null) Text(
                karaoke,
                fontSize = look.size,
                lineHeight = look.size * 1.3f,
                fontWeight = look.weight,
                fontFamily = look.font,
                modifier = Modifier.fillMaxWidth().clickable { line.timeMs?.let(vm::seekToMs) }.padding(vertical = 10.dp),
            ) else Text(
                line.text.ifBlank { "♪" }.let { if (look.upper) it.uppercase() else it },
                color = if (active && look.brush != null) Color.Unspecified else color,
                style = androidx.compose.ui.text.TextStyle(brush = if (active) look.brush else null, fontFamily = look.font),
                fontSize = look.size,
                lineHeight = look.size * 1.3f,
                fontWeight = look.weight,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                    }
                    .then(if (active && look.glassLine) Modifier.liquidGlass(RoundedCornerShape(18.dp)) else Modifier.clip(RoundedCornerShape(if (t.square) 0.dp else 10.dp)))
                    .clickable { line.timeMs?.let(vm::seekToMs) }
                    .padding(vertical = 10.dp, horizontal = if (look.glassLine) 14.dp else 0.dp),
            )
            trIndex[i]?.let { tr ->
                Text(tr, color = t.muted.copy(alpha = if (active) 0.95f else 0.6f), fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.padding(bottom = 6.dp))
            }
            }
        }
    }
}

/** Оформление текста песни под тему. */
internal data class LyricLook(
    val active: Color,
    val size: androidx.compose.ui.unit.TextUnit,
    val weight: FontWeight,
    val font: androidx.compose.ui.text.font.FontFamily? = null,
    val upper: Boolean = false,
    val brush: Brush? = null,
    val glassLine: Boolean = false,
)

@Composable
internal fun lyricLook(): LyricLook {
    val ui = LocalUi.current
    val t = ui.t
    val serif = androidx.compose.ui.text.font.FontFamily.Serif
    return when (ui.style) {
        AppStyle.SWISS -> LyricLook(ui.accent, 30.sp, FontWeight.Black, upper = true)
        AppStyle.HOLO -> LyricLook(t.text, 27.sp, FontWeight.ExtraBold, brush = Brush.horizontalGradient(listOf(Color.White) + HOLO_COLORS + Color.White))
        AppStyle.ORGANIC -> LyricLook(t.text, 28.sp, FontWeight.SemiBold, font = serif)
        AppStyle.PREMIUM -> LyricLook(ui.accent, 26.sp, FontWeight.Medium, font = serif)
        AppStyle.DYNAMIC -> LyricLook(androidx.compose.ui.graphics.lerp(ui.palette.progress, Color.White, 0.55f), 27.sp, FontWeight.ExtraBold)
        AppStyle.IMMERSIVE -> LyricLook(Color.White, 32.sp, FontWeight.Black)
        AppStyle.GLASS, AppStyle.MATERIAL_GLASS -> LyricLook(t.text, 26.sp, FontWeight.ExtraBold, glassLine = true)
        else -> if (ui.traits.minimal) LyricLook(
            if (ui.traits.accent == AccentRule.NONE) t.text else ui.accentText,
            if (ui.traits.credits) 20.sp else 26.sp,
            ui.traits.titleWeight,
            font = ui.traits.font,
            upper = ui.traits.upper || ui.traits.credits,
        ) else LyricLook(t.text, 26.sp, FontWeight.ExtraBold)
    }
}

@Composable
private fun PlainLyrics(lyrics: Lyrics, translation: List<String>? = null) {
    val t = LocalUi.current.t
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        val look = lyricLook()
        var k = 0
        lyrics.lines.forEach { l ->
            Text(
                if (look.upper) l.text.uppercase() else l.text,
                color = t.text, fontSize = 20.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold,
                fontFamily = look.font,
            )
            if (translation != null && l.text.isNotBlank()) translation.getOrNull(k++)?.let {
                Text(it, color = t.muted, fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.padding(bottom = 8.dp))
            }
        }
        Spacer(Modifier.height(24.dp))
        Text("Текст без таймингов. Нажми ⏱ сверху, чтобы разметить строки под музыку.", color = t.muted, fontSize = 13.sp)
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun NoLyrics(onSearch: (() -> Unit)?, onWrite: () -> Unit, onPasteClipboard: (String) -> Unit, onPickFile: () -> Unit, onPickFolder: (() -> Unit)?) {
    val ui = LocalUi.current
    val t = ui.t
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var hint by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Текста пока нет", color = t.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(8.dp))
        Text(
            hint ?: if (onSearch != null) "Найди его в интернете или вставь свой. Тайминги потом можно разметить кнопкой ⏱." else "Скопируй текст песни откуда угодно и вставь сюда. Тайминги потом можно разметить кнопкой ⏱.",
            color = t.muted, fontSize = 14.sp, lineHeight = 20.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        if (onSearch != null) {
            BigButton("Найти в интернете", Icons.Rounded.Search, primary = true, modifier = Modifier.fillMaxWidth(), onClick = onSearch)
            Spacer(Modifier.height(10.dp))
        }
        BigButton("Вставить из буфера", Icons.Rounded.FormatQuote, primary = onSearch == null, modifier = Modifier.fillMaxWidth()) {
            val text = clipboard.getText()?.text?.trim().orEmpty()
            if (text.isBlank()) hint = "В буфере обмена нет текста. Скопируй слова песни и нажми ещё раз."
            else onPasteClipboard(text)
        }
        Spacer(Modifier.height(10.dp))
        BigButton("Набрать вручную", Icons.Rounded.Edit, primary = false, modifier = Modifier.fillMaxWidth(), onClick = onWrite)
        Spacer(Modifier.height(10.dp))
        // .lrc с таймингами — текст сразу будет подсвечиваться под музыку.
        BigButton("Выбрать файл .lrc", Icons.Rounded.FormatQuote, primary = false, modifier = Modifier.fillMaxWidth(), onClick = onPickFile)
        if (onPickFolder != null) {
            Spacer(Modifier.height(16.dp))
            Text(
                "Или разреши Glow одну папку — и он сам найдёт .lrc рядом с треками",
                color = t.muted, fontSize = 13.sp, lineHeight = 18.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Включить автопоиск",
                color = ui.accentText, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onPickFolder)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun Empty(text: String) {
    val t = LocalUi.current.t
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = t.muted, fontSize = 15.sp)
    }
}

@Composable
private fun LyricsEditor(initial: String, onCancel: () -> Unit, onSave: (String) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    var text by remember(initial) { mutableStateOf(initial) }
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxSize()) {
        Text(
            "Вставь или набери текст песни — каждая строка с новой строки",
            color = t.muted, fontSize = 12.sp,
        )
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(shape)
                .background(t.surface)
                .border(1.dp, t.line, shape)
                .padding(14.dp),
        ) {
            if (text.isEmpty()) Text("Текст песни…", color = t.muted, fontSize = 16.sp)
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                textStyle = TextStyle(color = t.text, fontSize = 16.sp, lineHeight = 24.sp),
                cursorBrush = SolidColor(ui.accent),
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton("Отмена", Icons.Rounded.Undo, primary = false, modifier = Modifier.weight(1f), onClick = onCancel)
            BigButton(if (text.isBlank()) "Удалить" else "Сохранить", Icons.Rounded.Edit, primary = true, modifier = Modifier.weight(1f)) { onSave(text) }
        }
    }
}

/**
 * Разметка таймингов: включаешь трек и на начале каждой строки жмёшь «Отметить».
 * После этого текст подсвечивается синхронно с музыкой.
 */
@Composable
private fun LyricsSyncer(
    vm: MainViewModel,
    playing: Boolean,
    lines: List<String>,
    onCancel: () -> Unit,
    onSave: (String) -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val pos by vm.position.collectAsStateWithLifecycle()
    val times = remember(lines) { mutableStateListOf<Long>() }
    val state = rememberLazyListState()
    LaunchedEffect(times.size) { if (times.size in lines.indices) state.animateScrollToItem((times.size - 2).coerceAtLeast(0)) }

    Column(Modifier.fillMaxSize()) {
        Text(
            "Включи трек с начала и жми «Отметить», когда начинается подсвеченная строка.",
            color = t.muted, fontSize = 13.sp, lineHeight = 18.sp,
        )
        Spacer(Modifier.height(10.dp))
        LazyColumn(state = state, modifier = Modifier.weight(1f)) {
            itemsIndexed(lines) { i, line ->
                val done = i < times.size
                val next = i == times.size
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (done) LrcParser.format(times[i]).trim('[', ']') else "",
                        color = ui.accentText, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(64.dp),
                    )
                    Text(
                        line,
                        color = when {
                            next -> t.text
                            done -> t.muted
                            else -> t.muted.copy(alpha = 0.6f)
                        },
                        fontSize = if (next) 20.sp else 16.sp,
                        fontWeight = if (next) FontWeight.ExtraBold else FontWeight.SemiBold,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(
                if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (playing) "Пауза" else "Играть",
                vm::togglePlay, background = t.surface, size = 52.dp,
            )
            RoundIconButton(Icons.Rounded.Undo, "Отменить отметку", { if (times.isNotEmpty()) times.removeAt(times.lastIndex) }, background = t.surface, size = 52.dp)
            val allDone = times.size >= lines.size
            BigButton(
                when {
                    allDone -> "Сохранить"
                    else -> "Отметить ${times.size + 1}/${lines.size}"
                },
                Icons.Rounded.Timer, primary = true, modifier = Modifier.weight(1f),
            ) {
                if (allDone) {
                    onSave(LrcParser.toLrc(lines.mapIndexed { i, l -> LyricLine(times[i], l) }))
                } else {
                    times += pos.positionMs
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Отмена",
            color = t.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(role = Role.Button, onClick = onCancel).tapHeight().padding(vertical = 8.dp),
        )
    }
}
