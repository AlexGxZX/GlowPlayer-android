package com.glow.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.data.AudioEditor
import com.glow.player.data.EditFormat
import com.glow.player.data.EditPreview
import com.glow.player.data.EditState
import com.glow.player.data.PcmCache
import com.glow.player.data.Seg
import com.glow.player.data.Track
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/* ======================================================================
 * 1.13 — аудиоредактор: обрезка, вырезы, плавности, громкость, нормализация.
 * Неразрушающе: исходник не меняется, результат сохраняется копией.
 * ====================================================================== */

private fun msText(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d.%d".format(s / 60, s % 60, (ms % 1000) / 100)
}

@Composable
fun AudioEditorScreen(vm: MainViewModel, trackId: Long, onBack: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val track = remember(trackId) { tracks.firstOrNull { it.id == trackId } }
    if (track == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    var cache by remember { mutableStateOf<PcmCache?>(null) }
    var loadProgress by remember { mutableFloatStateOf(0f) }
    var error by remember { mutableStateOf<String?>(null) }
    var st by remember { mutableStateOf(EditState(listOf(Seg(0, track.durationMs.coerceAtLeast(1))))) }
    val undo = remember { mutableStateListOf<EditState>() }
    // Выделение на шкале результата, мс.
    var selA by remember { mutableLongStateOf(0L) }
    var selB by remember { mutableLongStateOf(0L) }
    val preview = remember { EditPreview(scope) }
    val playing by preview.playing.collectAsStateWithLifecycle()
    val pos by preview.position.collectAsStateWithLifecycle()
    var exportOpen by remember { mutableStateOf(false) }

    LaunchedEffect(trackId) {
        runCatching { AudioEditor.decode(context, track) { p -> loadProgress = p } }
            .onSuccess { c ->
                cache = c
                st = EditState(listOf(Seg(0, c.durationMs)))
                selA = 0; selB = c.durationMs
            }
            .onFailure { error = it.message ?: "Не получилось открыть файл" }
    }
    DisposableEffect(Unit) {
        onDispose { preview.stop(); AudioEditor.clear(context) }
    }

    fun apply(n: EditState) {
        preview.stop()
        undo.add(st)
        if (undo.size > 50) undo.removeAt(0)
        st = n
        selA = selA.coerceIn(0, n.lengthMs); selB = selB.coerceIn(selA, n.lengthMs)
        preview.seek(min(pos, n.lengthMs))
    }
    fun play(from: Long, to: Long = Long.MAX_VALUE) {
        val c = cache ?: return
        vm.pauseForEditor()
        preview.play(c, st, from, to)
    }
    val hasSel = selB - selA >= 50 && !(selA == 0L && selB == st.lengthMs)

    Box(Modifier.fillMaxSize().background(t.bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text("Аудиоредактор", color = t.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    Text("${track.title} · ${track.artist}", color = t.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val c = cache
            when {
                error != null -> Text(error.orEmpty(), color = t.text, fontSize = 15.sp, modifier = Modifier.padding(20.dp))
                c == null -> Column(Modifier.padding(20.dp)) {
                    Text("Читаю файл… ${(loadProgress * 100).toInt()}%", color = t.text, fontSize = 15.sp)
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(t.line)) {
                        Box(Modifier.fillMaxWidth(loadProgress).height(4.dp).background(ui.accent))
                    }
                }
                else -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                    Waveform(
                        c, st, selA, selB, pos,
                        onSeek = { ms -> preview.stop(); preview.seek(ms) },
                        onSelect = { a, b -> selA = a; selB = b },
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Text(msText(pos), color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("Длина ${msText(st.lengthMs)} из ${msText(c.durationMs)}", color = t.muted, fontSize = 12.sp)
                    }
                    // Транспорт.
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier.size(52.dp).clip(CircleShape).background(t.primaryButton).clickable { if (playing) preview.stop() else play(if (pos >= st.lengthMs - 100) 0L else pos) },
                            contentAlignment = Alignment.Center,
                        ) { Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = t.onPrimaryButton) }
                        EdButton("Слушать выделение", enabled = hasSel, modifier = Modifier.weight(1f)) { play(selA, selB) }
                        EdButton("Отменить", enabled = undo.isNotEmpty(), modifier = Modifier.width(110.dp)) {
                            preview.stop(); st = undo.removeAt(undo.lastIndex); selA = 0; selB = st.lengthMs
                        }
                    }
                    // Выделение.
                    Card {
                        Column(Modifier.padding(14.dp)) {
                            Text("Выделение", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("Проведи пальцем по волне, чтобы выделить. Нажатие — переход к месту.", color = t.muted, fontSize = 12.sp)
                            Spacer(Modifier.height(8.dp))
                            Nudge("Начало", selA, onChange = { selA = it.coerceIn(0, selB) })
                            Nudge("Конец", selB, onChange = { selB = it.coerceIn(selA, st.lengthMs) })
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                EdButton("Оставить выделенное", enabled = hasSel, primary = true, modifier = Modifier.weight(1f)) {
                                    apply(st.keep(selA, selB)); selA = 0; selB = st.lengthMs
                                }
                                EdButton("Вырезать", enabled = hasSel, modifier = Modifier.weight(1f)) {
                                    val a = selA
                                    apply(st.cut(selA, selB)); selA = a; selB = a
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                EdButton("Начало отсюда", enabled = pos in 100 until st.lengthMs, modifier = Modifier.weight(1f)) {
                                    apply(st.keep(pos, st.lengthMs)); selA = 0; selB = st.lengthMs; preview.seek(0)
                                }
                                EdButton("Конец здесь", enabled = pos in 100 until st.lengthMs, modifier = Modifier.weight(1f)) {
                                    apply(st.keep(0, pos)); selA = 0; selB = st.lengthMs
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    // Плавности и громкость.
                    Card {
                        Column(Modifier.padding(14.dp)) {
                            Text("Плавное появление: ${"%.1f".format(st.fadeInMs / 1000f)} с", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            AccentSlider(st.fadeInMs / 1000f, 0f..10f) { v -> st = st.copy(fadeInMs = min((v * 1000).toLong(), st.lengthMs / 2)) }
                            Text("Затухание: ${"%.1f".format(st.fadeOutMs / 1000f)} с", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            AccentSlider(st.fadeOutMs / 1000f, 0f..10f) { v -> st = st.copy(fadeOutMs = min((v * 1000).toLong(), st.lengthMs / 2)) }
                            Text(
                                if (st.normalize) "Громкость: нормализация" else "Громкость: ${if (st.gainDb > 0) "+" else ""}${"%.1f".format(st.gainDb)} дБ",
                                color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            )
                            if (!st.normalize) AccentSlider(st.gainDb, -12f..12f) { v -> st = st.copy(gainDb = (v * 2).toInt() / 2f) }
                        }
                        Divider()
                        SwitchRow("Нормализовать", "Поднять громкость так, чтобы самый громкий момент был на −1 дБ — без искажений", st.normalize) { on ->
                            st = st.copy(normalize = on)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Изменения настроек слышны при следующем запуске предпросмотра. Исходный файл не меняется.",
                        color = t.muted, fontSize = 11.sp,
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
            if (cache != null) {
                Box(Modifier.padding(16.dp)) {
                    BigButton("Сохранить копию…", Icons.Rounded.Save, primary = true, modifier = Modifier.fillMaxWidth()) { preview.stop(); exportOpen = true }
                }
            }
        }
        val c = cache
        if (c != null) ExportPanel(vm, track, c, st, exportOpen, onDismiss = { exportOpen = false })
    }
}

@Composable
private fun EdButton(text: String, enabled: Boolean = true, primary: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp)
    Box(
        modifier.height(44.dp).clip(shape)
            .background(if (primary && enabled) t.primaryButton else t.surface)
            .border(1.dp, t.line, shape)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = when { !enabled -> t.muted.copy(alpha = 0.5f); primary -> t.onPrimaryButton; else -> t.text },
        )
    }
}

/** Время с кнопками ±0.1 с и ±1 с. */
@Composable
private fun Nudge(label: String, ms: Long, onChange: (Long) -> Unit) {
    val t = LocalUi.current.t
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = t.muted, fontSize = 13.sp, modifier = Modifier.width(64.dp))
        Text(msText(ms), color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        listOf(-1000L to "−1", -100L to "−.1", 100L to "+.1", 1000L to "+1").forEach { (d, s) ->
            Box(
                Modifier.padding(start = 4.dp).size(width = 44.dp, height = 32.dp).clip(RoundedCornerShape(8.dp)).background(t.surface)
                    .border(1.dp, t.line, RoundedCornerShape(8.dp)).clickable { onChange(ms + d) },
                contentAlignment = Alignment.Center,
            ) { Text(s, color = t.text, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

/** Волна результата: вырезанное уже убрано, стыки отмечены, плавности видны. */
@Composable
private fun Waveform(
    c: PcmCache, st: EditState, selA: Long, selB: Long, pos: Long,
    onSeek: (Long) -> Unit, onSelect: (Long, Long) -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val len = st.lengthMs.coerceAtLeast(1)
    // Пики блоков по 10 мс для отрезков результата.
    val blocks = remember(c, st.segments) {
        val out = ArrayList<Float>()
        st.segments.forEach { s ->
            val a = (s.start / 10).toInt().coerceIn(0, c.blocks.size)
            val b = (s.end / 10).toInt().coerceIn(a, c.blocks.size)
            for (i in a until b) out += c.blocks[i]
        }
        out.toFloatArray()
    }
    val shape = RoundedCornerShape(if (t.square) 0.dp else 14.dp)
    var dragStart by remember { mutableLongStateOf(0L) }
    Canvas(
        Modifier.fillMaxWidth().height(170.dp).clip(shape).background(t.surface).border(1.dp, t.line, shape)
            .pointerInput(len) {
                detectTapGestures { o -> onSeek((o.x / size.width * len).toLong().coerceIn(0, len)) }
            }
            .pointerInput(len) {
                detectDragGestures(
                    onDragStart = { o -> dragStart = (o.x / size.width * len).toLong().coerceIn(0, len); onSelect(dragStart, dragStart) },
                    onDrag = { ch, _ ->
                        val now = (ch.position.x / size.width * len).toLong().coerceIn(0, len)
                        onSelect(min(dragStart, now), max(dragStart, now))
                    },
                )
            },
    ) {
        val w = size.width
        val h = size.height
        val mid = h / 2
        val bars = (w / 3f).toInt().coerceAtLeast(1)
        // Выделение.
        if (selB > selA) drawRect(ui.accent.copy(alpha = 0.18f), Offset(selA.toFloat() / len * w, 0f), Size((selB - selA).toFloat() / len * w, h))
        for (i in 0 until bars) {
            val a = (i.toLong() * blocks.size / bars).toInt()
            val b = max(a + 1, ((i + 1).toLong() * blocks.size / bars).toInt()).coerceAtMost(blocks.size)
            var p = 0f
            for (k in a until b) if (blocks[k] > p) p = blocks[k]
            val x = i * 3f + 1f
            val ms = (x / w * len).toLong()
            val inSel = ms in selA until selB
            // Плавности и громкость — сразу на волне.
            var g = if (st.normalize) 1f else Math.pow(10.0, st.gainDb / 20.0).toFloat()
            if (st.fadeInMs > 0 && ms < st.fadeInMs) g *= ms.toFloat() / st.fadeInMs
            if (st.fadeOutMs > 0 && ms > len - st.fadeOutMs) g *= (len - ms).toFloat() / st.fadeOutMs
            val amp = (p * g).coerceIn(0.01f, 1f) * (h * 0.46f)
            drawRect(if (inSel) ui.accent else t.muted.copy(alpha = 0.7f), Offset(x, mid - amp), Size(2f, amp * 2))
        }
        // Стыки вырезов.
        st.joints.forEach { j -> val x = j.toFloat() / len * w; drawRect(Color(0xFFFF6B6B), Offset(x - 1f, 0f), Size(2f, h)) }
        // Плейхед.
        val px = pos.coerceIn(0, len).toFloat() / len * w
        drawRect(t.text, Offset(px - 1f, 0f), Size(2f, h))
    }
}

@Composable
private fun ExportPanel(vm: MainViewModel, track: Track, c: PcmCache, st: EditState, visible: Boolean, onDismiss: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val canFlac = remember(c) { AudioEditor.canFlac(c.sampleRate, c.channels) }
    val formats = remember(st.onlyCuts, canFlac) {
        buildList {
            if (AudioEditor.isMp3(track) && st.onlyCuts) add(EditFormat.MP3_COPY)
            if (canFlac) add(EditFormat.FLAC)
            add(EditFormat.WAV)
            add(EditFormat.AAC)
        }
    }
    val lossless = AudioEditor.isLossless(track)
    var format by remember(formats) {
        mutableStateOf(
            when {
                EditFormat.MP3_COPY in formats -> EditFormat.MP3_COPY
                lossless -> if (canFlac) EditFormat.FLAC else EditFormat.WAV
                else -> EditFormat.AAC
            },
        )
    }
    var name by remember(track) { mutableStateOf("${track.artist} - ${track.title} (правка)".trim().removePrefix("- ")) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    BottomPanel(visible = visible, onDismiss = { if (!busy) onDismiss() }) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Сохранить копию", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(10.dp))
            FieldBox(name, "Имя файла") { name = it.take(100) }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState())) { ChoiceChips(formats, format, { it.title }) { format = it } }
            Spacer(Modifier.height(8.dp))
            val note = when {
                format == EditFormat.MP3_COPY -> "Кадры MP3 копируются как есть — качество не меняется. Точность реза ~26 мс."
                format.lossy && !lossless -> "Перекодирование: качество немного снизится. Чтобы не терять его, выбери FLAC или WAV."
                format.lossy -> "Перекодирование в AAC: файл меньше, качество немного ниже исходника."
                !lossless -> "Без новых потерь, но файл будет больше исходника. Для MP3 без перекодирования оставь только обрезку и вырезы."
                else -> "Без потерь."
            }
            Text(note, color = t.muted, fontSize = 12.sp)
            Text("Папка: Music/Glow/Правки", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(12.dp))
            if (busy) {
                Text("Сохраняю… ${(progress * 100).toInt()}%", color = t.text, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(t.line)) {
                    Box(Modifier.fillMaxWidth(progress).height(4.dp).background(ui.accent))
                }
            } else {
                BigButton("Сохранить", Icons.Rounded.Save, primary = true, modifier = Modifier.fillMaxWidth()) {
                    busy = true
                    progress = 0f
                    scope.launch {
                        runCatching { AudioEditor.export(context, track, c, st, format, name) { p -> progress = p } }
                            .onSuccess { path -> vm.editorSaved(path); onDismiss() }
                            .onFailure { vm.notify(it.message ?: "Не получилось сохранить") }
                        busy = false
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
