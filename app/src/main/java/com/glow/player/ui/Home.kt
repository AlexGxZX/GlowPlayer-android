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
    onOpenYandex: () -> Unit = {},
    onOpenVideos: () -> Unit = {},
    onOpenVideo: () -> Unit = {},
    onOpenSmart: (com.glow.player.SmartKind) -> Unit = {},
) {
    val ui = LocalUi.current
    val t = ui.t
    // Подборки по всей истории считаются в фоне — главная открывается и листается без рывков.
    val feed by androidx.compose.runtime.produceState(HomeData(), tracks, history, skips) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val byId = tracks.associateBy { it.id }
            HomeData(
                recent = Insights.recent(history, byId, 14),
                daily = vm.dailyPicks(),
                mixes = TimeSlot.entries.associateWith { Insights.timeMix(history, byId, it) },
            )
        }
    }
    val recent = feed.recent
    val daily = feed.daily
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
            // 2.2: Яндекс Музыка — плитка сверху, только когда дополнение включено.
            if (st.look.ymOn) YandexHomeCard(vm, onOpenYandex)
            // 2.3: видео телефона.
            val pcVideo by vm.pcHandoff.collectAsStateWithLifecycle()
            val pcJob by vm.pcVideoJob.collectAsStateWithLifecycle()
            pcVideo?.let { h ->
                HandoffCard(h, pcJob?.takeIf { it.first == h.id }?.second, onOpen = { vm.openPcVideo(h, onOpenVideo) }, onCancel = vm::cancelPcVideo, onClose = vm::dismissHandoff)
            }
            VideosHomeCard(onOpenVideos)
            // 2.3: погода из NovaPrism и музыка под неё — только если NovaPrism стоит и делится погодой.
            NovaWeatherCard(vm, tracks, history, onOpenPlayer)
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
                    // 2.5: вместо одного и того же списка — новая подборка каждый день.
                    HomeWidget.TREASURES -> if (daily.size >= 5) {
                        val list = remember(daily) { daily.map { it.track } }
                        HomeTitle("Давно не слушал", action = "Слушать") { vm.play(list, 0) }
                        Text(
                            if (daily.any { it.days > 0 }) "Подборка на сегодня, завтра будет другая" else "Истории пока мало, поэтому здесь то, что ты ещё не включал",
                            color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp),
                        )
                        CoverRow(list) { tr -> vm.play(list, list.indexOf(tr).coerceAtLeast(0)) }
                        Text(
                            "Весь список: ${list.size}", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(12.dp)).clickable { onOpenSmart(com.glow.player.SmartKind.DAILY) }.padding(horizontal = 4.dp, vertical = 10.dp),
                        )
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
                    else -> MoreWidget(w, vm, player, tracks, history, st.favorites)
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
    TREASURES("Давно не слушал", "Новая подборка каждый день"),
    MOOD("Настроение", "Плитки настроений"),
    QUICK("Ещё", "Радио и профиль"),
    // 2.0 — новые виджеты (для тех, кто обновился, появляются скрытыми: включить в «Изменить главную»).
    CLOCK("Часы", "Время, дата и приветствие"),
    FAVORITES("Избранное", "Сердечки одним рядом"),
    NEW("Новое в медиатеке", "Последние добавленные треки"),
    ARTISTS("Любимые исполнители", "Чаще всего за месяц"),
    GENRES("Жанры", "Перемешать жанр одним нажатием"),
    WEEK("Неделя", "Минуты прослушивания по дням"),
    STREAK("Дни подряд", "Сколько дней подряд слушаешь музыку"),
    ON_THIS_DAY("В этот день", "Что играло в этот день раньше"),
    RANDOM_ALBUM("Случайный альбом", "Включить альбом наугад"),
    SLEEP("Таймер сна", "Быстрый таймер на 15, 30, 60 минут"),
    LIBRARY("Медиатека", "Треки, альбомы, исполнители, часы музыки"),
}

/** 2.0: виджеты, которые у обновившихся пользователей появляются скрытыми. */
private val NEW_IN_20 = setOf(
    HomeWidget.CLOCK, HomeWidget.FAVORITES, HomeWidget.NEW, HomeWidget.ARTISTS, HomeWidget.GENRES, HomeWidget.WEEK,
    HomeWidget.STREAK, HomeWidget.ON_THIS_DAY, HomeWidget.RANDOM_ALBUM, HomeWidget.SLEEP, HomeWidget.LIBRARY,
)

/** Порядок и видимость из Look.home; новые виджеты (из будущих версий) добавляются в конец видимыми. */
fun homeWidgets(home: List<String>): List<Pair<HomeWidget, Boolean>> {
    val seen = LinkedHashMap<HomeWidget, Boolean>()
    home.forEach { k ->
        val w = runCatching { HomeWidget.valueOf(k.removePrefix("-")) }.getOrNull() ?: return@forEach
        if (w !in seen) seen[w] = !k.startsWith("-")
    }
    HomeWidget.entries.forEach { if (it !in seen) seen[it] = it !in NEW_IN_20 }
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
        // Слева цифры целиком, имя исполнителя берёт остаток: широкий шрифт иначе сжимал цифры в столбик.
        Column {
            Text("${stats.first} мин", color = ui.accentText, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            Text(tracksWord(stats.second), color = t.muted, fontSize = 13.sp)
        }
        if (stats.third != null) {
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text("чаще всего", color = t.muted, fontSize = 11.sp)
                Text(stats.third!!, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.End, overflow = TextOverflow.Ellipsis)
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
                Text(track.title, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    if (live) track.artist else "${track.artist} · радио",
                    color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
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
        FitText(subtitle, color = if (highlight) ui.accentText else t.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
    }
}

@Composable
private fun CoverRow(list: List<Track>, onClick: (Track) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    // Узкие карточки: пиксельный шрифт сразу мелкий, чтобы у соседних был один размер.
    val pixel = pixelUi()
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list, key = { it.id }) { tr ->
            Column(Modifier.width(110.dp).clickable { onClick(tr) }) {
                CoverArt(tr, Modifier.size(110.dp), if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp), size = 256)
                Text(tr.title, color = t.text, fontSize = if (pixel) 9.sp else 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                Text(tr.artist, color = t.muted, fontSize = if (pixel) 9.sp else 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    val daily: List<com.glow.player.data.DailyPicks.Pick> = emptyList(),
    val mixes: Map<TimeSlot, List<Track>> = emptyMap(),
)


// ---------------------------------------------------------------- 2.0: новые виджеты Dashboard

@Composable
private fun MoreWidget(w: HomeWidget, vm: MainViewModel, player: PlayerUi, tracks: List<Track>, history: List<PlayEvent>, favorites: Set<String>) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(20.dp)
    val card = Modifier.fillMaxWidth().clip(shape).background(t.surface).border(1.dp, t.line, shape).padding(16.dp)
    when (w) {
        HomeWidget.CLOCK -> {
            val now by androidx.compose.runtime.produceState(System.currentTimeMillis()) {
                while (true) { value = System.currentTimeMillis(); kotlinx.coroutines.delay(20_000) }
            }
            val c = remember(now) { java.util.Calendar.getInstance().apply { timeInMillis = now } }
            val h = c.get(java.util.Calendar.HOUR_OF_DAY)
            val hello = when (h) { in 5..11 -> "Доброе утро"; in 12..17 -> "Добрый день"; in 18..22 -> "Добрый вечер"; else -> "Доброй ночи" }
            Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text("%02d:%02d".format(h, c.get(java.util.Calendar.MINUTE)), color = t.text, fontSize = 52.sp, fontWeight = FontWeight.Black)
                Text(hello + " · " + java.text.SimpleDateFormat("EEEE, d MMMM", java.util.Locale.getDefault()).format(java.util.Date(now)), color = t.muted, fontSize = 14.sp)
            }
        }
        HomeWidget.FAVORITES -> {
            val list = remember(tracks, favorites) { tracks.filter { it.id.toString() in favorites }.take(30) }
            if (list.isNotEmpty()) {
                HomeTitle("Избранное", action = "Перемешать") { vm.play(list.shuffled(), 0) }
                CoverRow(list) { tr -> vm.play(list, list.indexOf(tr).coerceAtLeast(0)) }
            }
        }
        HomeWidget.NEW -> {
            val list = remember(tracks) { tracks.sortedByDescending { it.dateAdded }.take(20) }
            if (list.isNotEmpty()) {
                HomeTitle("Новое в медиатеке", action = "Слушать") { vm.play(list, 0) }
                CoverRow(list) { tr -> vm.play(list, list.indexOf(tr).coerceAtLeast(0)) }
            }
        }
        HomeWidget.ARTISTS -> {
            val top = remember(history, tracks) {
                val byId = tracks.associateBy { it.id }
                val from = System.currentTimeMillis() - 30L * 24 * 3600_000
                history.filter { it.at >= from }.mapNotNull { byId[it.trackId]?.artist?.takeIf { a -> a.isNotBlank() } }
                    .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(8).map { it.key }
            }
            if (top.isNotEmpty()) {
                HomeTitle("Любимые исполнители")
                ChipFlow(top) { a -> tracks.filter { it.artist == a }.takeIf { it.isNotEmpty() }?.let { vm.play(it.shuffled(), 0) } }
            }
        }
        HomeWidget.GENRES -> {
            val genres = remember(tracks) {
                tracks.mapNotNull { it.genre.trim().takeIf { g -> g.isNotBlank() } }.groupingBy { it }.eachCount()
                    .entries.sortedByDescending { it.value }.take(12).map { it.key }
            }
            if (genres.isNotEmpty()) {
                HomeTitle("Жанры")
                ChipFlow(genres) { g -> tracks.filter { it.genre.trim() == g }.takeIf { it.isNotEmpty() }?.let { vm.play(it.shuffled(), 0) } }
            }
        }
        HomeWidget.WEEK -> {
            val days = remember(history, tracks) {
                val byId = tracks.associateBy { it.id }
                val c = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
                val today = c.timeInMillis
                (6 downTo 0).map { back ->
                    val from = today - back * 24L * 3600_000
                    val to = from + 24L * 3600_000
                    history.filter { it.at in from until to }.sumOf { byId[it.trackId]?.durationMs ?: 0L } / 60_000
                }
            }
            HomeTitle("Неделя")
            val max = (days.maxOrNull() ?: 0L).coerceAtLeast(1L)
            Row(card.height(130.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                days.forEachIndexed { i, m ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$m", color = t.muted, fontSize = 10.sp)
                        Box(
                            Modifier.fillMaxWidth().height((70f * m / max).coerceAtLeast(3f).dp).clip(RoundedCornerShape(6.dp))
                                .background(if (i == 6) ui.accentText else ui.accentText.copy(alpha = 0.45f)),
                        )
                    }
                }
            }
        }
        HomeWidget.STREAK -> {
            val streak = remember(history) {
                val day = 24L * 3600_000
                val tz = java.util.TimeZone.getDefault()
                val days = history.map { (it.at + tz.getOffset(it.at)) / day }.toSet()
                val now = System.currentTimeMillis()
                var d = (now + tz.getOffset(now)) / day
                if (d !in days) d -= 1
                var n = 0
                while (d in days) { n++; d-- }
                n
            }
            HomeTitle("Дни подряд")
            Row(card, verticalAlignment = Alignment.CenterVertically) {
                Text("$streak", color = ui.accentText, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
                Text(
                    if (streak == 0) "Включи что-нибудь — начнём серию" else "дней подряд с музыкой",
                    color = t.muted, fontSize = 14.sp, modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
        HomeWidget.ON_THIS_DAY -> {
            val list = remember(history, tracks) {
                val byId = tracks.associateBy { it.id }
                val now = java.util.Calendar.getInstance()
                val dom = now.get(java.util.Calendar.DAY_OF_MONTH)
                val c = java.util.Calendar.getInstance()
                val monthAgo = System.currentTimeMillis() - 25L * 24 * 3600_000
                history.filter { e ->
                    e.at < monthAgo && run { c.timeInMillis = e.at; c.get(java.util.Calendar.DAY_OF_MONTH) == dom }
                }.mapNotNull { byId[it.trackId] }.distinctBy { it.id }.take(20)
            }
            if (list.isNotEmpty()) {
                HomeTitle("В этот день", action = "Слушать") { vm.play(list, 0) }
                CoverRow(list) { tr -> vm.play(list, list.indexOf(tr).coerceAtLeast(0)) }
            }
        }
        HomeWidget.RANDOM_ALBUM -> {
            HomeTitle("Случайный альбом")
            QuickTile("Наугад", "Включить альбом целиком", Modifier.fillMaxWidth(), enabled = tracks.isNotEmpty()) {
                val albums = tracks.filter { it.album.isNotBlank() }.groupBy { it.album to it.folderPath }.values.filter { it.size >= 3 }
                albums.randomOrNull()?.sortedWith(compareBy({ it.disc }, { it.trackInDisc }))?.let { vm.play(it, 0) }
            }
        }
        HomeWidget.SLEEP -> {
            HomeTitle("Таймер сна")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(15, 30, 60).forEach { m -> QuickTile("$m", "минут", Modifier.weight(1f)) { vm.setSleepTimer(m) } }
                QuickTile("Выкл", if (player.sleepAt != null) "сейчас вкл" else "нет", Modifier.weight(1f), enabled = player.sleepAt != null) { vm.setSleepTimer(null) }
            }
        }
        HomeWidget.LIBRARY -> {
            val st = remember(tracks) {
                listOf(
                    tracks.size to "треков",
                    tracks.map { it.album to it.folderPath }.distinct().size to "альбомов",
                    tracks.map { it.artist }.filter { it.isNotBlank() }.distinct().size to "исполнителей",
                    (tracks.sumOf { it.durationMs } / 3_600_000).toInt() to "часов",
                )
            }
            HomeTitle("Медиатека")
            Row(card, horizontalArrangement = Arrangement.SpaceBetween) {
                st.forEach { (n, label) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$n", color = t.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                        Text(label, color = t.muted, fontSize = 11.sp)
                    }
                }
            }
        }
        else -> Unit
    }
}

@Composable
private fun ChipFlow(labels: List<String>, onClick: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(labels, key = { it }) { l -> FilterChip(l, false) { onClick(l) } }
    }
}

/** 2.2: вход в раздел Яндекс Музыки с главной; кнопка справа сразу включает «Мою волну». */
/** 2.3: погода NovaPrism сейчас и кнопка «музыка под погоду». */
@Composable
private fun NovaWeatherCard(vm: MainViewModel, tracks: List<Track>, history: List<PlayEvent>, onOpenPlayer: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val context = androidx.compose.ui.platform.LocalContext.current
    val now by androidx.compose.runtime.produceState<com.glow.player.data.NovaNow?>(null) {
        if (com.glow.player.data.NovaWeather.installed(context)) value = com.glow.player.data.NovaWeather.current(context)
    }
    val w = now ?: return
    if (tracks.isEmpty()) return
    val mood = com.glow.player.data.NovaWeather.mood(w)
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
    val temp = w.temperature?.let { v ->
        val r = kotlin.math.round(v).toInt()
        if (r < 0) "−${-r}°" else "$r°"
    } ?: "—"
    Row(
        Modifier.fillMaxWidth().padding(bottom = 14.dp).clip(shape)
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.lerp(t.surface, MOOD_COLORS[mood] ?: ui.accent, 0.28f), t.surface)))
            .clickable { com.glow.player.data.NovaWeather.open(context) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${w.city} · $temp", color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${com.glow.player.data.NovaWeather.label(w.condition)} · ${mood.title}",
                color = t.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(ui.accent)
                .clickable {
                    val list = com.glow.player.data.NovaWeather.mix(mood, vm.moodTracks(mood), history, tracks)
                    if (list.isNotEmpty()) {
                        vm.play(list, 0)
                        onOpenPlayer()
                    }
                }
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) { Text("Под погоду", color = androidx.compose.ui.graphics.Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
    }
}

/** 2.3: вход в раздел «Видео». */
@Composable
private fun VideosHomeCard(onOpen: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().padding(bottom = 14.dp).clip(shape)
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.lerp(t.surface, ui.accent, 0.18f), t.surface)))
            .clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Видео", color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text("Свечение кадра, дорожки, субтитры, картинка в картинке", color = t.muted, fontSize = 12.sp, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun YandexHomeCard(vm: MainViewModel, onOpen: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val status by vm.ymStatus.collectAsStateWithLifecycle()
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().padding(bottom = 14.dp).clip(shape)
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.lerp(t.surface, ui.accent, 0.3f), t.surface)))
            .clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Яндекс Музыка", color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(
                if (status?.on == true) "Моя волна, лайки и плейлисты" else "Войди по коду — без пароля",
                color = t.muted, fontSize = 12.sp,
            )
        }
        if (status?.on == true) {
            Box(
                Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(ui.accent)
                    .clickable { vm.ymStartWave() }.padding(horizontal = 14.dp, vertical = 8.dp),
            ) { Text("Моя волна", color = androidx.compose.ui.graphics.Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
        }
    }
}
