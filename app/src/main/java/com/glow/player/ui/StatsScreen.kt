package com.glow.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.data.AppStyle
import com.glow.player.data.Insights
import com.glow.player.data.Mood
import com.glow.player.data.Period
import com.glow.player.data.PlayEvent
import com.glow.player.data.Track
import com.glow.player.data.TrackFeatures
import java.util.Calendar

private enum class StatsTab(val title: String) { PROFILE("Профиль"), REPORTS("Отчёты"), MAP("Карта") }

val MOOD_COLORS = mapOf(
    Mood.ENERGETIC to Color(0xFFFF6B3D),
    Mood.AGGRESSIVE to Color(0xFFE0324D),
    Mood.BRIGHT to Color(0xFFFFC43D),
    Mood.RELAXED to Color(0xFF2EC4B6),
    Mood.CALM to Color(0xFF8FB4FF),
    Mood.DARK to Color(0xFF7C5CFF),
)

@Composable
fun StatsScreen(
    history: List<PlayEvent>,
    listening: Map<String, Long>,
    tracks: List<Track>,
    dayKey: (Long) -> String,
    onPlayTrack: (Track) -> Unit,
    onClearHistory: () -> Unit,
    onBack: () -> Unit,
    features: Map<Long, TrackFeatures> = emptyMap(),
    moods: Map<Long, Mood> = emptyMap(),
    onPlayList: (List<Track>) -> Unit = {},
) {
    val ui = LocalUi.current
    val t = ui.t
    val swiss = ui.style == AppStyle.SWISS
    val glass = ui.style == AppStyle.GLASS
    var tab by rememberSaveable { mutableStateOf(StatsTab.PROFILE) }

    Box(Modifier.fillMaxSize()) {
        if (glass) GlassBackdrop(ui.accent) else AmbientBackdrop(ui.accent, ui.glow * 0.6f)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface, glassy = glass)
                Text(
                    if (swiss) "МУЗЫКАЛЬНЫЙ ПРОФИЛЬ" else "Музыкальный профиль",
                    color = t.text,
                    fontSize = if (swiss) 20.sp else 24.sp,
                    fontWeight = if (swiss) FontWeight.Black else FontWeight.ExtraBold,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            ChoiceChips(StatsTab.entries, tab, { it.title }) { tab = it }
            Spacer(Modifier.height(18.dp))
            when (tab) {
                StatsTab.PROFILE -> ProfileTab(history, listening, tracks, features, moods)
                StatsTab.REPORTS -> ReportsTab(history, listening, tracks, dayKey, onPlayTrack, onClearHistory)
                StatsTab.MAP -> MapTab(tracks, features, moods, onPlayList)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun cardMod(): Modifier {
    val ui = LocalUi.current
    val t = ui.t
    val shape = t.cardShape
    return if (ui.style == AppStyle.GLASS) Modifier.glass(shape, 0.10f)
    else Modifier.clip(shape).background(t.surface).border(1.dp, t.line, shape)
}

// ---------------------------------------------------------------- Профиль

@Composable
private fun ProfileTab(
    history: List<PlayEvent>,
    listening: Map<String, Long>,
    tracks: List<Track>,
    features: Map<Long, TrackFeatures>,
    moods: Map<Long, Mood>,
) {
    val ui = LocalUi.current
    val t = ui.t
    // Профиль считается в фоне: экран открывается сразу.
    val pState = androidx.compose.runtime.produceState<com.glow.player.data.MusicProfile?>(null, history, listening, tracks, features, moods) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            Insights.profile(history, listening, tracks.associateBy { it.id }, features, moods)
        }
    }
    if (history.isEmpty()) {
        Empty()
        return
    }
    val p = pState.value ?: return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatTile("Часов музыки", "%.1f".format(p.totalHours), Modifier.weight(1f).then(cardMod()))
        StatTile("Разных треков", "${p.distinctTracks}", Modifier.weight(1f).then(cardMod()))
    }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatTile("Средний темп", p.avgBpm?.let { "$it BPM" } ?: "—", Modifier.weight(1f).then(cardMod()))
        StatTile("Чаще всего", p.peakSlot?.let { "${it.title} · ${p.peakHour}:00" } ?: "—", Modifier.weight(1f).then(cardMod()))
    }

    if (p.energy != null) {
        Spacer(Modifier.height(24.dp))
        Label("Характер звука")
        Column(Modifier.fillMaxWidth().then(cardMod()).padding(16.dp)) {
            Meter("Энергия", "Спокойно", "Мощно", p.energy)
            Spacer(Modifier.height(14.dp))
            Meter("Звучание", "Глухое", "Звонкое", p.brightness ?: 0.5f)
            Text(
                "Относительно всей твоей медиатеки, с учётом того, что ты слушаешь чаще.",
                color = t.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp),
            )
        }
    }

    if (p.moods.isNotEmpty()) {
        Spacer(Modifier.height(24.dp))
        Label("Настроение того, что слушаешь")
        Column(Modifier.fillMaxWidth().then(cardMod()).padding(16.dp)) {
            // Полоса из долей настроений.
            Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))) {
                p.moods.forEach { (m, share) ->
                    Box(Modifier.weight(share.coerceAtLeast(0.01f)).fillMaxHeight().background(MOOD_COLORS.getValue(m)))
                }
            }
            Spacer(Modifier.height(12.dp))
            p.moods.take(4).forEach { (m, share) ->
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(MOOD_COLORS.getValue(m)))
                    Text(m.title, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp).weight(1f))
                    Text("${(share * 100).toInt()}%", color = t.muted, fontSize = 13.sp)
                }
            }
        }
    }

    if (p.genres.isNotEmpty()) {
        Spacer(Modifier.height(24.dp))
        Label("Любимые жанры")
        Column(Modifier.fillMaxWidth().then(cardMod()).padding(vertical = 6.dp)) {
            p.genres.forEach { (g, share) -> BarRow(g, "${(share * 100).toInt()}%", share) }
        }
    }

    if (p.artists.isNotEmpty()) {
        Spacer(Modifier.height(24.dp))
        Label("Любимые исполнители")
        val max = p.artists.maxOf { it.second }.coerceAtLeast(1)
        Column(Modifier.fillMaxWidth().then(cardMod()).padding(vertical = 6.dp)) {
            p.artists.forEach { (a, c) -> BarRow(a, "$c", c.toFloat() / max) }
        }
    }
}

@Composable
private fun Meter(title: String, left: String, right: String, value: Float) {
    val ui = LocalUi.current
    val t = ui.t
    Text(title, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(t.line)) {
        Box(Modifier.fillMaxWidth(value.coerceIn(0.03f, 1f)).fillMaxHeight().background(ui.accent))
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(left, color = t.muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
        Text(right, color = t.muted, fontSize = 11.sp)
    }
}

@Composable
private fun BarRow(title: String, value: String, fraction: Float) {
    val ui = LocalUi.current
    val t = ui.t
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(title, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
            Text(value, color = t.muted, fontSize = 13.sp)
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(t.line)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).height(4.dp).background(ui.accent))
        }
    }
}

// ---------------------------------------------------------------- Отчёты

@Composable
private fun ReportsTab(
    history: List<PlayEvent>,
    listening: Map<String, Long>,
    tracks: List<Track>,
    dayKey: (Long) -> String,
    onPlayTrack: (Track) -> Unit,
    onClearHistory: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val swiss = ui.style == AppStyle.SWISS
    var period by rememberSaveable { mutableStateOf(Period.WEEK) }
    // Отчёт, серия и тепловая карта — в фоне.
    val calc = androidx.compose.runtime.produceState<Triple<com.glow.player.data.Report, com.glow.player.data.Streak, IntArray>?>(null, history, listening, tracks, period) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val byId = tracks.associateBy { it.id }
            Triple(Insights.report(history, listening, byId, period, dayKey), Insights.streak(listening, dayKey), Insights.heatmap(history))
        }
    }.value

    ChoiceChips(Period.entries, period, { it.title }) { period = it }
    val (report, streak, heat) = calc ?: return
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatTile("Прослушиваний", "${report.plays}", Modifier.weight(1f).then(cardMod()))
        StatTile("Часов", "%.1f".format(report.listenMs / 3_600_000.0), Modifier.weight(1f).then(cardMod()))
    }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatTile("Серия дней", "${streak.current} 🔥", Modifier.weight(1f).then(cardMod()))
        StatTile("Рекорд серии", "${streak.best}", Modifier.weight(1f).then(cardMod()))
    }

    if (period == Period.WEEK) {
        Spacer(Modifier.height(24.dp))
        Label("Минут в день")
        WeekBars(listening, dayKey)
    }

    Spacer(Modifier.height(24.dp))
    Label("Главные треки")
    Column(Modifier.fillMaxWidth().then(cardMod()).padding(vertical = 6.dp)) {
        if (report.topTracks.isEmpty()) Empty()
        report.topTracks.forEachIndexed { i, (track, count) -> TrackLine(i + 1, track, "$count×", onPlayTrack) }
    }

    if (report.risers.isNotEmpty()) {
        Spacer(Modifier.height(24.dp))
        Label("Неожиданные взлёты")
        Column(Modifier.fillMaxWidth().then(cardMod()).padding(vertical = 6.dp)) {
            report.risers.forEach { (track, count) -> TrackLine(null, track, "↑ $count×", onPlayTrack) }
        }
    }

    if (report.topArtists.isNotEmpty()) {
        Spacer(Modifier.height(24.dp))
        Label("Главные исполнители")
        val max = report.topArtists.maxOf { it.second }.coerceAtLeast(1)
        Column(Modifier.fillMaxWidth().then(cardMod()).padding(vertical = 6.dp)) {
            report.topArtists.forEach { (a, c) -> BarRow(a, "$c", c.toFloat() / max) }
        }
    }

    // 2.3: погода года из NovaPrism — что ты слушал в дождь, снег и солнце.
    if (period == Period.YEAR) YearWeather(history, tracks, onPlayTrack)

    Spacer(Modifier.height(24.dp))
    Label("В какие часы слушаешь")
    Heatmap(heat)

    Spacer(Modifier.height(24.dp))
    var confirmClear by remember { mutableStateOf(false) }
    Text(
        if (confirmClear) "Точно очистить? Нажми ещё раз" else if (swiss) "ОЧИСТИТЬ ИСТОРИЮ" else "Очистить историю",
        color = if (confirmClear) Color(0xFFFF6B6B) else t.muted,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clickable(role = Role.Button) {
                if (confirmClear) {
                    onClearHistory()
                    confirmClear = false
                } else {
                    confirmClear = true
                }
            }
            .padding(vertical = 12.dp),
    )
}

@Composable
private fun WeekBars(listening: Map<String, Long>, dayKey: (Long) -> String) {
    val ui = LocalUi.current
    val t = ui.t
    val days = remember(listening) {
        val cal = Calendar.getInstance()
        (6 downTo 0).map { back ->
            val c = cal.clone() as Calendar
            c.add(Calendar.DAY_OF_YEAR, -back)
            val label = arrayOf("Вс", "Пн", "Вт", "Ср", "Чт", "Пт", "Сб")[c.get(Calendar.DAY_OF_WEEK) - 1]
            label to (listening[dayKey(c.timeInMillis)] ?: 0L)
        }
    }
    val maxMs = (days.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)
    Row(
        Modifier.fillMaxWidth().then(cardMod()).padding(16.dp).height(150.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        days.forEach { (label, ms) ->
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Text("${ms / 60_000}", color = t.muted, fontSize = 11.sp)
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .fillMaxHeight((ms.toFloat() / maxMs).coerceIn(0.03f, 1f))
                        .clip(if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(8.dp))
                        .background(if (ms > 0) ui.accent else t.line)
                )
                Spacer(Modifier.height(6.dp))
                Text(label, color = t.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Тепловая карта: строки — дни недели, столбцы — часы. */
@Composable
private fun Heatmap(grid: IntArray) {
    val ui = LocalUi.current
    val t = ui.t
    val max = (grid.maxOrNull() ?: 0).coerceAtLeast(1)
    val days = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
    Column(Modifier.fillMaxWidth().then(cardMod()).padding(14.dp)) {
        Row {
            Column(Modifier.width(24.dp)) {
                days.forEach { d ->
                    Box(Modifier.height(16.dp), contentAlignment = Alignment.CenterStart) { Text(d, color = t.muted, fontSize = 9.sp) }
                    Spacer(Modifier.height(3.dp))
                }
            }
            Canvas(Modifier.weight(1f).height((7 * 19).dp)) {
                val cw = size.width / 24f
                val ch = 16.dp.toPx()
                val gap = 3.dp.toPx()
                for (d in 0 until 7) for (h in 0 until 24) {
                    val v = grid[d * 24 + h].toFloat() / max
                    drawRoundRect(
                        if (v == 0f) t.line else ui.accent.copy(alpha = 0.18f + 0.82f * v),
                        topLeft = Offset(h * cw + 1f, d * (ch + gap)),
                        size = Size(cw - 2f, ch),
                        cornerRadius = CornerRadius(if (t.square) 0f else 3f),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, top = 4.dp)) {
            listOf("0", "6", "12", "18", "23").forEachIndexed { i, s ->
                Text(s, color = t.muted, fontSize = 9.sp, modifier = Modifier.weight(if (i == 4) 0.3f else 1f))
            }
        }
        Text("За последние 90 дней", color = t.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun TrackLine(rank: Int?, track: Track, value: String, onPlay: (Track) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Row(
        Modifier.fillMaxWidth().clickable { onPlay(track) }.padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (rank != null) Text("$rank", color = ui.accentText, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.width(22.dp))
        CoverArt(track, Modifier.size(44.dp), if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(10.dp), size = 144)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = t.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(value, color = t.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ---------------------------------------------------------------- Карта библиотеки

private enum class MapAxes(val title: String, val xName: String, val yName: String) {
    ENERGY_BPM("Энергия × Темп", "Темп →", "Энергия ↑"),
    BRIGHT_BASS("Звонкость × Бас", "Звонкость →", "Бас ↑"),
    DYN_ENERGY("Динамика × Энергия", "Динамика →", "Энергия ↑"),
}

private enum class MapColor(val title: String) { MOOD("Настроение"), GENRE("Жанр") }

private val GENRE_COLORS = listOf(
    Color(0xFFFF6B3D), Color(0xFF2EC4B6), Color(0xFFFFC43D), Color(0xFF8FB4FF), Color(0xFFE0324D), Color(0xFFB388FF),
)

/** Вся коллекция точками. Тап по области — включается музыка из этой области. */
@Composable
private fun MapTab(tracks: List<Track>, features: Map<Long, TrackFeatures>, moods: Map<Long, Mood>, onPlay: (List<Track>) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    var axes by rememberSaveable { mutableStateOf(MapAxes.ENERGY_BPM) }
    var colorBy by rememberSaveable { mutableStateOf(MapColor.MOOD) }
    var touch by remember { mutableStateOf<Offset?>(null) }

    val withF = remember(tracks, features) { tracks.filter { features[it.id] != null } }
    // Координаты — ранги (0…1), чтобы точки распределялись равномерно, а не слипались.
    val points = remember(withF, axes) {
        fun pick(f: TrackFeatures): Pair<Float, Float> = when (axes) {
            MapAxes.ENERGY_BPM -> f.bpm to f.energy
            MapAxes.BRIGHT_BASS -> f.brightness to f.bass
            MapAxes.DYN_ENERGY -> f.dynamics to f.energy
        }
        val raw = withF.map { pick(features.getValue(it.id)) }
        fun ranks(v: List<Float>): FloatArray {
            val order = v.indices.sortedBy { v[it] }
            val out = FloatArray(v.size)
            order.forEachIndexed { r, i -> out[i] = if (v.size > 1) r.toFloat() / (v.size - 1) else 0.5f }
            return out
        }
        val xs = ranks(raw.map { it.first })
        val ys = ranks(raw.map { it.second })
        withF.indices.map { Offset(xs[it], 1f - ys[it]) }
    }
    val topGenres = remember(withF) {
        withF.map { it.genre.ifBlank { "Без жанра" } }.groupingBy { it }.eachCount().entries
            .sortedByDescending { it.value }.take(GENRE_COLORS.size).map { it.key }
    }

    if (withF.size < 10) {
        Text(
            "Для карты нужно, чтобы плеер проанализировал звук твоих треков. Включи зарядку — анализ пойдёт сам, или нажми «Анализировать сейчас» в настройках. Сейчас готово: ${withF.size}.",
            color = t.muted, fontSize = 13.sp, lineHeight = 18.sp,
        )
        return
    }

    ChoiceChips(MapAxes.entries, axes, { it.title }) { axes = it }
    Spacer(Modifier.height(8.dp))
    ChoiceChips(MapColor.entries, colorBy, { it.title }) { colorBy = it }
    Spacer(Modifier.height(12.dp))

    Box(Modifier.fillMaxWidth().aspectRatio(1f).then(cardMod()).padding(10.dp)) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(points, withF) {
                    detectTapGestures { pos ->
                        val n = Offset(pos.x / size.width, pos.y / size.height)
                        touch = n
                        val near = withF.indices
                            .map { it to (points[it] - n).getDistance() }
                            .filter { it.second < 0.12f }
                            .sortedBy { it.second }
                            .take(40)
                            .map { withF[it.first] }
                        if (near.isNotEmpty()) onPlay(near)
                    }
                },
        ) {
            val w = size.width
            val h = size.height
            // Сетка.
            for (k in 1..3) {
                drawLine(t.line, Offset(w * k / 4f, 0f), Offset(w * k / 4f, h), strokeWidth = 1f)
                drawLine(t.line, Offset(0f, h * k / 4f), Offset(w, h * k / 4f), strokeWidth = 1f)
            }
            val r = (3.dp.toPx() * (if (withF.size > 600) 0.7f else 1f))
            withF.forEachIndexed { i, tr ->
                val c = when (colorBy) {
                    MapColor.MOOD -> moods[tr.id]?.let { MOOD_COLORS[it] } ?: t.muted
                    MapColor.GENRE -> topGenres.indexOf(tr.genre.ifBlank { "Без жанра" }).let { gi -> if (gi >= 0) GENRE_COLORS[gi] else t.muted.copy(alpha = 0.5f) }
                }
                drawCircle(c.copy(alpha = 0.85f), r, Offset(points[i].x * w, points[i].y * h))
            }
            touch?.let { tp ->
                drawCircle(Color.White.copy(alpha = 0.7f), 0.12f * w, Offset(tp.x * w, tp.y * h), style = Stroke(1.5.dp.toPx()))
            }
        }
        Text(axes.yName, color = t.muted, fontSize = 10.sp, modifier = Modifier.align(Alignment.TopStart))
        Text(axes.xName, color = t.muted, fontSize = 10.sp, modifier = Modifier.align(Alignment.BottomEnd))
    }
    Text("Нажми на область — включится музыка оттуда", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    Spacer(Modifier.height(10.dp))
    // Легенда.
    val legend: List<Pair<String, Color>> = when (colorBy) {
        MapColor.MOOD -> Mood.entries.map { it.title to MOOD_COLORS.getValue(it) }
        MapColor.GENRE -> topGenres.mapIndexed { i, g -> g to GENRE_COLORS[i] }
    }
    legend.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            row.forEach { (name, c) ->
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(c))
                    Text(name, color = t.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

// ---------------------------------------------------------------- Общее

@Composable
private fun StatTile(title: String, value: String, modifier: Modifier) {
    val ui = LocalUi.current
    Column(modifier.padding(16.dp)) {
        Text(value, color = ui.t.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(title, color = ui.t.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Label(text: String) {
    val ui = LocalUi.current
    Text(text.uppercase(), color = ui.t.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun Empty() {
    Text(
        "Пока пусто — статистика появится, когда послушаешь пару треков.",
        color = LocalUi.current.t.muted,
        fontSize = 13.sp,
        modifier = Modifier.padding(16.dp),
    )
}

// ---------------------------------------------------------------- 2.3: погода года (NovaPrism)

@Composable
private fun YearWeather(history: List<PlayEvent>, tracks: List<Track>, onPlayTrack: (Track) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val context = androidx.compose.ui.platform.LocalContext.current
    val installed = remember { com.glow.player.data.NovaWeather.installed(context) }
    if (!installed) return
    val stats = androidx.compose.runtime.produceState<List<com.glow.player.data.WeatherMusic>?>(null, history, tracks) {
        val days = com.glow.player.data.NovaWeather.days(context)
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.glow.player.data.NovaWeather.yearMusic(history, days, tracks.associateBy { it.id })
        }
    }.value ?: return
    Spacer(Modifier.height(24.dp))
    Label("Погода года")
    if (stats.isEmpty()) {
        Text(
            "Нет погоды из NovaPrism: открой NovaPrism и проверь, что включено «Делиться погодой с Glow».",
            color = t.muted,
            fontSize = 13.sp,
            modifier = Modifier.fillMaxWidth().then(cardMod()).padding(16.dp),
        )
        return
    }
    val max = stats.maxOf { it.plays }.coerceAtLeast(1)
    Column(Modifier.fillMaxWidth().then(cardMod()).padding(vertical = 6.dp)) {
        stats.forEach { s -> BarRow("${s.group.title} · ${s.days} дн.", "${s.plays}", s.plays.toFloat() / max) }
    }
    val tops = stats.filter { it.top != null && it.topCount >= 2 }
    if (tops.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Column(Modifier.fillMaxWidth().then(cardMod()).padding(vertical = 6.dp)) {
            tops.forEach { s -> TrackLine(null, s.top!!, s.group.title, onPlayTrack) }
        }
    }
    Text(
        "Погода — архив ERA5 из NovaPrism для твоего города; прослушивания относятся к погоде своего дня.",
        color = t.muted,
        fontSize = 11.sp,
        modifier = Modifier.padding(top = 8.dp),
    )
}
