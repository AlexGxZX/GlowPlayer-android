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
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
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
    onOpenFlow: () -> Unit = {},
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

    val st by vm.settings.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val rules by vm.flowRules.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    val cur = player.current ?: lastPlayed

    Column(Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(14.dp))
        if (editing) {
            DashboardEditor(st.look.home) { home ->
                vm.updateSettings { it.copy(look = it.look.copy(home = home)) }
            }
        } else {
            // 1.14 Dashboard: виджеты в порядке, который выбрал пользователь.
            homeWidgets(st.look.home).filter { it.second }.forEach { (w, _) ->
                when (w) {
                    HomeWidget.CONTINUE -> if (cur != null) {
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
                    HomeWidget.MIXES -> {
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
                    }
                    HomeWidget.RECENT -> if (recent.isNotEmpty()) {
                        HomeTitle("Недавнее")
                        CoverRow(recent) { tr -> vm.startRadio(tr) }
                        Text("Нажми на обложку — включится радио по этому треку", color = t.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                    HomeWidget.TREASURES -> if (treasures.isNotEmpty()) {
                        HomeTitle("Забытые сокровища", action = "Слушать все") { vm.play(vm.smartOrder(treasures), 0) }
                        Text("Слушал часто, не пропускал — а потом забыл", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
                        CoverRow(treasures) { tr -> vm.play(treasures, treasures.indexOf(tr).coerceAtLeast(0)) }
                    }
                    HomeWidget.MOOD -> {
                        HomeTitle("Настроение")
                        if (analyzed == 0) {
                            HomeHint("Плеер ещё не послушал твою музыку. Включи зарядку — анализ пойдёт сам, или нажми «Анализировать сейчас» в настройках.")
                        } else {
                            MoodGrid(moodCounts, onOpenMood)
                        }
                    }
                    HomeWidget.FLOW -> {
                        HomeTitle("Glow Flow", action = if (rules.isEmpty()) "Создать" else "Все правила", onAction = onOpenFlow)
                        if (rules.isEmpty()) {
                            HomeHint("Правила «Когда → Сделать»: сел в машину — включился плейлист, сняли наушники — пауза, в 23:00 — таймер сна.")
                        } else {
                            rules.take(3).forEach { r -> FlowMiniRow(r, onToggle = { vm.setFlowRuleEnabled(r.id, it) }, onClick = onOpenFlow) }
                        }
                    }
                    HomeWidget.TODAY -> TodayCard(history, tracks)
                    HomeWidget.PLAYLISTS -> if (playlists.isNotEmpty()) {
                        HomeTitle("Плейлисты")
                        val byId = remember(tracks) { tracks.associateBy { it.id } }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(playlists, key = { it.id }) { p ->
                                val covers = remember(p, byId) { p.trackIds.asSequence().mapNotNull { byId[it] }.take(4).toList() }
                                MixTile(p.name, tracksWord(p.trackIds.size), covers, highlight = false) { vm.playPlaylist(p.id) }
                            }
                        }
                    }
                    HomeWidget.QUICK -> {
                        HomeTitle("Ещё")
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            QuickTile("Радио", "По последнему треку", Modifier.weight(1f), enabled = cur != null) { cur?.let(vm::startRadio) }
                            QuickTile("Профиль", "Статистика и отчёты", Modifier.weight(1f)) { onOpenStats() }
                        }
                    }
                }
                Unit
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            if (editing) "Готово" else "Изменить главную",
            color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(14.dp))
                .clickable { editing = !editing }.padding(horizontal = 14.dp, vertical = 8.dp),
        )
        Spacer(Modifier.height(8.dp))
    }
}

/** 1.14: виджеты главной (Dashboard). */
enum class HomeWidget(val title: String, val hint: String) {
    CONTINUE("Продолжить", "Текущий или последний трек"),
    MIXES("Миксы по времени суток", "Утро, день, вечер, ночь"),
    RECENT("Недавнее", "Радио по недавним трекам"),
    FLOW("Glow Flow", "Правила «Когда → Сделать»"),
    TODAY("Сегодня", "Сколько слушал за день"),
    PLAYLISTS("Плейлисты", "Включить одним нажатием"),
    TREASURES("Забытые сокровища", "Любимое, которое давно не играло"),
    MOOD("Настроение", "Плитки настроений"),
    QUICK("Ещё", "Радио и профиль"),
}

/** Порядок и видимость из Look.home; новые виджеты (из будущих версий) добавляются в конец видимыми. */
fun homeWidgets(home: List<String>): List<Pair<HomeWidget, Boolean>> {
    val seen = LinkedHashMap<HomeWidget, Boolean>()
    home.forEach { k ->
        val w = runCatching { HomeWidget.valueOf(k.removePrefix("-")) }.getOrNull() ?: return@forEach
        if (w !in seen) seen[w] = !k.startsWith("-")
    }
    HomeWidget.entries.forEach { if (it !in seen) seen[it] = true }
    return seen.map { it.key to it.value }
}

/** Редактор главной: перетаскивание за строку (долгое нажатие) и глазок «показывать». */
@Composable
private fun DashboardEditor(home: List<String>, onChange: (List<String>) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    var order by remember(home) { mutableStateOf(homeWidgets(home)) }
    var dragging by remember { mutableStateOf<HomeWidget?>(null) }
    var dy by remember { mutableFloatStateOf(0f) }
    val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { 64.dp.toPx() }
    fun save() = onChange(order.map { (w, on) -> if (on) w.name else "-" + w.name })
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp)

    HomeTitle("Главная")
    HomeHint("Зажми строку и перетащи, чтобы поменять порядок. Глазок — показывать на главной.")
    Column {
        order.forEach { (w, on) ->
            key(w) {
                val isDrag = dragging == w
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .zIndex(if (isDrag) 1f else 0f)
                        .graphicsLayer { translationY = if (isDrag) dy else 0f; scaleX = if (isDrag) 1.03f else 1f; scaleY = scaleX }
                        .pointerInput(w) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { dragging = w; dy = 0f },
                                onDragEnd = { dragging = null; dy = 0f; save() },
                                onDragCancel = { dragging = null; dy = 0f; save() },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dy += amount.y
                                    val from = order.indexOfFirst { it.first == w }
                                    val shift = (dy / rowPx).roundToInt()
                                    val to = (from + shift).coerceIn(0, order.lastIndex)
                                    if (from >= 0 && to != from) {
                                        order = order.toMutableList().apply { add(to, removeAt(from)) }
                                        dy -= (to - from) * rowPx
                                    }
                                },
                            )
                        }
                        .padding(vertical = 4.dp)
                        .clip(shape)
                        .background(if (isDrag) ui.accent.copy(alpha = 0.22f) else t.surface)
                        .border(1.dp, if (isDrag) ui.accent.copy(alpha = 0.5f) else t.line, shape)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.DragHandle, null, tint = t.muted, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(w.title, color = if (on) t.text else t.muted, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(w.hint, color = t.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(
                        if (on) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        contentDescription = if (on) "Скрыть" else "Показать",
                        tint = if (on) ui.accentText else t.muted,
                        modifier = Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).clickable {
                            order = order.map { if (it.first == w) it.first to !it.second else it }
                            save()
                        }.padding(9.dp),
                    )
                }
            }
        }
    }
    Text(
        "Как было",
        color = t.muted, fontSize = 12.sp,
        modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).clickable {
            order = homeWidgets(com.glow.player.data.Look.DEFAULT_HOME); save()
        }.padding(8.dp),
    )
}

@Composable
private fun FlowMiniRow(r: com.glow.player.flow.FlowRule, onToggle: (Boolean) -> Unit, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(shape).background(t.surface).border(1.dp, t.line, shape)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(r.name.ifBlank { "Правило" }, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(r.problem ?: flowSummary(r), color = if (r.problem != null) ui.accentText else t.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        androidx.compose.material3.Switch(checked = r.enabled, onCheckedChange = onToggle)
    }
}

/** «Сегодня»: минуты и треки за день по истории прослушиваний. */
@Composable
private fun TodayCard(history: List<PlayEvent>, tracks: List<Track>) {
    val ui = LocalUi.current
    val t = ui.t
    val stats = remember(history, tracks) {
        val c = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }
        val from = c.timeInMillis
        val byId = tracks.associateBy { it.id }
        val today = history.filter { it.at >= from }
        val ms = today.sumOf { byId[it.trackId]?.durationMs ?: 0L }
        val artist = today.mapNotNull { byId[it.trackId]?.artist?.takeIf { a -> a.isNotBlank() } }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        Triple(ms / 60_000, today.size, artist)
    }
    HomeTitle("Сегодня")
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(t.surface).border(1.dp, t.line, shape).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${stats.first} мин", color = ui.accentText, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            Text(tracksWord(stats.second), color = t.muted, fontSize = 13.sp)
        }
        if (stats.third != null) {
            Column(horizontalAlignment = Alignment.End) {
                Text("чаще всего", color = t.muted, fontSize = 11.sp)
                Text(stats.third!!, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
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
