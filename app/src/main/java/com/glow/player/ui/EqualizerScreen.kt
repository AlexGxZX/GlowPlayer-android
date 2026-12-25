package com.glow.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.data.AppSettings
import com.glow.player.data.AppStyle
import com.glow.player.data.EQ_PRESETS
import com.glow.player.playback.AudioFx
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MAX_DB = 12f

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EqualizerScreen(
    settings: AppSettings,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    onPreview: (bands: List<Float>?, preamp: Float?, balance: Float?) -> Unit,
    onSavePreset: () -> Unit,
    onBack: () -> Unit,
    onImportAutoEq: () -> Unit = {},
    onOpenAutoEqSite: () -> Unit = {},
    /** 2.5: на чём сейчас играет музыка — у этих наушников может быть свой звук. */
    device: com.glow.player.playback.OutputDevice? = null,
) {
    val ui = LocalUi.current
    val t = ui.t
    val glass = ui.style == AppStyle.GLASS
    val swiss = ui.style == AppStyle.SWISS
    val shape = t.cardShape
    fun card(): Modifier = if (glass) Modifier.glass(shape, 0.10f)
    else Modifier.clip(shape).background(t.surface).border(1.dp, t.line, shape)

    // Локальная копия полос — двигается мгновенно, в настройки пишется при отпускании.
    var bands by remember(settings.eqBands) { mutableStateOf(settings.eqBands) }
    var preamp by remember(settings.preampDb) { mutableFloatStateOf(settings.preampDb) }
    var balance by remember(settings.balance) { mutableFloatStateOf(settings.balance) }
    var confirmDelete by remember { mutableStateOf<String?>(null) }

    fun commitBands(list: List<Float>) {
        val name = EQ_PRESETS.entries.firstOrNull { it.value == list }?.key
            ?: settings.customPresets.entries.firstOrNull { it.value == list }?.key
            ?: "Свой"
        onChange { it.copy(eqBands = list, eqPreset = name, eqEnabled = true) }
    }

    Box(Modifier.fillMaxSize()) {
        if (glass) GlassBackdrop(ui.accent) else AmbientBackdrop(ui.accent, ui.glow * 0.5f)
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
                    if (swiss) "ЗВУК" else "Эквалайзер",
                    color = t.text,
                    fontSize = 26.sp,
                    fontWeight = if (swiss) FontWeight.Black else FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f).padding(start = 12.dp),
                )
                GlowSwitch(settings.eqEnabled, { on ->
                    AudioFx.preview(enabled = on)
                    onChange { it.copy(eqEnabled = on) }
                })
            }

            Spacer(Modifier.height(14.dp))
            DeviceEqCard(settings, device, onChange)

            // Режим: 10 полос или параметрический (в том числе профили AutoEQ).
            Spacer(Modifier.height(14.dp))
            ChoiceChips(listOf(false, true), settings.parametric, { if (it) "Параметрический" else "10 полос" }) { p ->
                AudioFx.preview(parametric = p)
                onChange { it.copy(parametric = p, eqEnabled = true) }
            }
            if (settings.parametric) {
                Spacer(Modifier.height(14.dp))
                ParametricEditor(settings, onChange, onImportAutoEq, onOpenAutoEqSite, card())
            } else {
            // Пресеты
            Spacer(Modifier.height(18.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val all = EQ_PRESETS.keys.map { it to false } + settings.customPresets.keys.map { it to true }
                all.forEach { (name, custom) ->
                    val on = settings.eqEnabled && settings.eqPreset == name
                    val chipShape = if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(18.dp)
                    val deleting = confirmDelete == name
                    Box(
                        Modifier
                            .height(36.dp)
                            .clip(chipShape)
                            .background(
                                when {
                                    deleting -> Color(0xFFFF6B6B)
                                    on -> ui.accent
                                    else -> t.surface
                                }
                            )
                            .combinedClickable(
                                onLongClick = if (custom) ({ confirmDelete = name }) else null,
                                onClick = {
                                    if (deleting) {
                                        onChange { s -> s.copy(customPresets = s.customPresets - name, eqPreset = if (s.eqPreset == name) "Свой" else s.eqPreset) }
                                        confirmDelete = null
                                    } else {
                                        confirmDelete = null
                                        val list = EQ_PRESETS[name] ?: settings.customPresets[name] ?: return@combinedClickable
                                        bands = list
                                        onPreview(list, null, null)
                                        onChange { it.copy(eqBands = list, eqPreset = name, eqEnabled = true) }
                                    }
                                },
                            )
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (deleting) "Удалить «$name»?" else name,
                            color = if (on || deleting) Color.White else t.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Box(
                    Modifier
                        .height(36.dp)
                        .clip(if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(18.dp))
                        .border(1.dp, ui.accent, if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(18.dp))
                        .clickable(role = Role.Button, onClick = onSavePreset)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("+ Сохранить", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (settings.customPresets.isNotEmpty()) {
                Text("Удерживай свой пресет, чтобы удалить", color = t.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
            }

            // Кривая + полосы
            Spacer(Modifier.height(16.dp))
            Column(card().padding(vertical = 16.dp, horizontal = 8.dp)) {
                EqCurve(bands, Modifier.fillMaxWidth().height(70.dp).padding(horizontal = 10.dp))
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    bands.forEachIndexed { i, db ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                (if (db > 0) "+" else "") + db.roundToInt(),
                                color = if (abs(db) > 0.4f) ui.accentText else t.muted,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(6.dp))
                            VerticalBandSlider(
                                value = db,
                                enabled = settings.eqEnabled,
                                onChange = { v ->
                                    bands = bands.toMutableList().also { it[i] = v }
                                    onPreview(bands, null, null)
                                },
                                onCommit = { commitBands(bands) },
                                modifier = Modifier.height(190.dp),
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(AudioFx.LABELS[i], color = t.muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            }

            // Усиление и баланс
            Spacer(Modifier.height(16.dp))
            Column(card().padding(16.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text("Усиление", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("%+.1f дБ".format(preamp), color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                EqSlider(preamp, -12f..6f, onValueChange = { preamp = it; onPreview(null, it, null) }) {
                    onChange { s -> s.copy(preampDb = preamp) }
                }
                Text("Убавь, если с сильным басом звук хрипит. Прибавь для тихих записей.", color = t.muted, fontSize = 12.sp)

                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth()) {
                    Text("Баланс", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(
                        when {
                            abs(balance) < 0.02f -> "По центру"
                            balance < 0 -> "Левее ${(-balance * 100).roundToInt()}%"
                            else -> "Правее ${(balance * 100).roundToInt()}%"
                        },
                        color = ui.accentText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                EqSlider(balance, -1f..1f, onValueChange = { v ->
                    val snapped = if (abs(v) < 0.04f) 0f else v
                    balance = snapped
                    onPreview(null, null, snapped)
                }) { onChange { s -> s.copy(balance = balance) } }
                Row(Modifier.fillMaxWidth()) {
                    Text("Л", color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("П", color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(16.dp))
            Column(card()) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        RowTitle("ReplayGain")
                        Text("Выравнивает громкость треков по тегу в файле", color = t.muted, fontSize = 12.sp)
                    }
                    GlowSwitch(settings.replayGain, { on -> onChange { it.copy(replayGain = on) } })
                }
            }

            // 2.1: эффекты в аудиопотоке (как в Rust-ядре ПК).
            Spacer(Modifier.height(16.dp))
            Text("Эффекты", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
            Column(card()) {
                FxRow("Громкость по EBU R128", "Треки без тегов звучат одинаково громко (−18 LUFS). Трек меряется в фоне один раз", settings.autoLoudness) { on ->
                    onChange { it.copy(autoLoudness = on) }
                }
                FxRow("Моно", "Оба канала в каждое ухо — удобно с одним наушником", settings.monoAudio) { on ->
                    onChange { it.copy(monoAudio = on) }
                }
                FxRow("Ночной режим", "Тихое громче, громкое тише — можно слушать, не будя соседей", settings.nightMode) { on ->
                    onChange { it.copy(nightMode = on) }
                }
                FxRow("Пропускать тишину", "Сокращает тишину в начале, в конце и длинные паузы", settings.trimSilence) { on ->
                    onChange { it.copy(trimSilence = on) }
                }
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp)) {
                    RowTitle("Кроссфид для наушников")
                    Text("Звук выходит из головы и звучит как из колонок", color = t.muted, fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Выкл", "Мягкий", "Средний", "Сильный").forEachIndexed { i, label ->
                            val on = settings.crossfeed == i
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (on) ui.accent.copy(alpha = 0.22f) else t.text.copy(alpha = 0.06f))
                                    .clickable(role = Role.Button) { onChange { it.copy(crossfeed = i) } }
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(label, color = if (on) ui.accentText else t.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                "Сбросить всё",
                color = t.muted,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable(role = Role.Button) {
                        val flat = EQ_PRESETS.getValue("Ровный")
                        bands = flat
                        preamp = 0f
                        balance = 0f
                        onPreview(flat, 0f, 0f)
                        onChange { it.copy(eqBands = flat, eqPreset = "Ровный", preampDb = 0f, balance = 0f) }
                    }
                    .padding(vertical = 12.dp),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun EqSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onFinished: () -> Unit,
) {
    val ui = LocalUi.current
    Slider(
        value = value.coerceIn(range.start, range.endInclusive),
        onValueChange = onValueChange,
        onValueChangeFinished = onFinished,
        valueRange = range,
        colors = SliderDefaults.colors(
            thumbColor = ui.accent,
            activeTrackColor = ui.accent,
            inactiveTrackColor = ui.t.line,
        ),
    )
}

/** Вертикальный ползунок полосы: −12…+12 дБ, середина — 0. */
@Composable
private fun VerticalBandSlider(
    value: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ui = LocalUi.current
    val t = ui.t
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    fun valueAt(y: Float, h: Float) = ((0.5f - y / h) * 2f * MAX_DB).coerceIn(-MAX_DB, MAX_DB).let { (it * 10).roundToInt() / 10f }

    Canvas(
        modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectTapGestures { o ->
                    change(valueAt(o.y, size.height.toFloat()))
                    commit()
                }
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = { commit() },
                    onDragCancel = { commit() },
                ) { c, _ ->
                    c.consume()
                    change(valueAt(c.position.y, size.height.toFloat()))
                }
            }
    ) {
        val w = 4.dp.toPx()
        val cx = size.width / 2
        val mid = size.height / 2
        val y = mid - (value / MAX_DB) * mid
        val accent = if (enabled) ui.accent else t.muted
        drawRoundRect(t.line, Offset(cx - w / 2, 0f), Size(w, size.height), CornerRadius(w / 2))
        drawLine(t.muted.copy(alpha = 0.5f), Offset(cx - 8.dp.toPx(), mid), Offset(cx + 8.dp.toPx(), mid), 1.dp.toPx())
        val top = minOf(mid, y)
        drawRoundRect(accent, Offset(cx - w / 2, top), Size(w, abs(mid - y)), CornerRadius(w / 2))
        if (enabled && ui.glow > 0.05f) drawCircle(accent.copy(alpha = 0.3f), 14.dp.toPx(), Offset(cx, y))
        drawCircle(if (t.isLight) Color.White else t.text, 9.dp.toPx(), Offset(cx, y))
        drawCircle(accent, 9.dp.toPx(), Offset(cx, y), style = Stroke(2.5f.dp.toPx()))
    }
}

/** Плавная кривая АЧХ поверх полос — сразу видно, что делает пресет. */
@Composable
private fun EqCurve(bands: List<Float>, modifier: Modifier) {
    val ui = LocalUi.current
    Canvas(modifier) {
        val n = bands.size
        val step = size.width / (n - 1)
        val mid = size.height / 2
        val pts = bands.mapIndexed { i, db -> Offset(i * step, mid - db / MAX_DB * mid * 0.9f) }
        val path = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until n) {
                val p0 = pts[i - 1]
                val p1 = pts[i]
                val cxm = (p0.x + p1.x) / 2
                cubicTo(cxm, p0.y, cxm, p1.y, p1.x, p1.y)
            }
        }
        val fill = Path().apply {
            addPath(path)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(ui.accent.copy(alpha = 0.35f), Color.Transparent)))
        drawPath(path, ui.accent, style = Stroke(2.5f.dp.toPx()))
        drawLine(ui.t.line, Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
    }
}

@Composable
private fun FxRow(title: String, subtitle: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    val t = LocalUi.current.t
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            RowTitle(title)
            Text(subtitle, color = t.muted, fontSize = 12.sp)
        }
        GlowSwitch(checked, onToggle)
    }
}
