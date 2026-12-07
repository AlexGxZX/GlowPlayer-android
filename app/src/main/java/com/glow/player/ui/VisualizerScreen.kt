package com.glow.player.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.PlayerUi
import com.glow.player.data.Backdrop
import com.glow.player.data.Look
import com.glow.player.data.VisMode
import com.glow.player.data.VisPalette
import com.glow.player.data.VisPreset
import com.glow.player.playback.VisAnalyzer
import com.glow.player.playback.VisFrame
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/*
 * Glow Visualizer 2.0 (1.11): режимы, палитры, чувствительность и плавность, пресеты,
 * обложка, которая дышит под бас, полный экран без системных панелей.
 * Данные — VisAnalyzer (отдельный отвод до эквалайзера, анализ в фоне).
 */

private fun Context.activity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Цвета палитры: от низких частот к высоким. */
fun visColors(p: VisPalette, cover: List<Color>, accent: Color): List<Color> = when (p) {
    VisPalette.COVER -> cover.ifEmpty { listOf(accent) }.let { if (it.size == 1) listOf(it[0], lerp(it[0], Color.White, 0.5f)) else it }
    VisPalette.ACCENT -> listOf(lerp(accent, Color.Black, 0.2f), accent, lerp(accent, Color.White, 0.55f))
    VisPalette.NEON -> listOf(Color(0xFFFF2BD6), Color(0xFF7C5CFF), Color(0xFF00E5FF), Color(0xFF39FF88))
    VisPalette.FIRE -> listOf(Color(0xFFB71C1C), Color(0xFFFF5722), Color(0xFFFFB300), Color(0xFFFFF59D))
    VisPalette.ICE -> listOf(Color(0xFF1A237E), Color(0xFF2979FF), Color(0xFF00E5FF), Color(0xFFE0F7FA))
    VisPalette.MONO -> listOf(Color(0xFF9E9E9E), Color.White)
}

private fun pick(colors: List<Color>, t: Float): Color {
    if (colors.size == 1) return colors[0]
    val x = t.coerceIn(0f, 1f) * (colors.size - 1)
    val i = x.toInt().coerceAtMost(colors.size - 2)
    return lerp(colors[i], colors[i + 1], x - i)
}

/** Подписка на анализ, пока экран открыт; значение меняется каждый кадр для перерисовки. */
@Composable
fun rememberVisTick(playing: Boolean, sens: Float, smooth: Float, syncMs: Int): State<Long> {
    val tick = remember { mutableLongStateOf(0L) }
    DisposableEffect(Unit) {
        VisAnalyzer.start()
        onDispose { VisAnalyzer.stop() }
    }
    VisAnalyzer.playing = playing
    VisAnalyzer.sensitivity = sens
    VisAnalyzer.smoothness = smooth
    VisAnalyzer.syncMs = syncMs
    LaunchedEffect(Unit) { while (true) withFrameNanos { tick.longValue = it } }
    return tick
}

/** Рисунок визуализатора в выбранном режиме. Перерисовывается каждый кадр, без перестройки экрана. */
@Composable
fun VisCanvas(mode: VisMode, colors: List<Color>, tick: State<Long>, modifier: Modifier, holeFraction: Float = 0f) {
    Canvas(modifier) {
        tick.value
        val f = VisAnalyzer.frame
        when (mode) {
            VisMode.BARS -> drawBars(f, colors, mirror = false)
            VisMode.MIRROR -> drawBars(f, colors, mirror = true)
            VisMode.WAVE -> drawSpectrumWave(f, colors)
            VisMode.RINGS -> drawRings(f, colors, holeFraction)
            VisMode.CIRCLE -> drawCircleRays(f, colors, holeFraction)
            VisMode.SCOPE -> drawScope(f, colors)
            VisMode.STEREO -> drawStereo(f, colors)
        }
    }
}

private fun DrawScope.drawBars(f: VisFrame, colors: List<Color>, mirror: Boolean) {
    val n = VisAnalyzer.BANDS
    val gap = size.width / n * 0.22f
    val w = size.width / n - gap
    val mid = if (mirror) size.height / 2 else size.height * 0.72f
    val maxH = if (mirror) size.height * 0.40f else size.height * 0.55f
    for (b in 0 until n) {
        val v = f.bands[b]
        val h = (v * maxH).coerceAtLeast(2f)
        val x = b * (w + gap) + gap / 2
        val c = pick(colors, b / (n - 1f))
        if (mirror) {
            drawRect(Brush.verticalGradient(listOf(c.copy(alpha = 0.25f), c, c.copy(alpha = 0.25f)), mid - h, mid + h), Offset(x, mid - h), Size(w, 2 * h))
        } else {
            drawRect(Brush.verticalGradient(listOf(c, c.copy(alpha = 0.35f)), mid - h, mid), Offset(x, mid - h), Size(w, h))
            val py = mid - f.peaks[b] * maxH - 6f
            drawRect(c.copy(alpha = 0.9f), Offset(x, py), Size(w, 3f))
            // Отражение на «полу».
            drawRect(c.copy(alpha = 0.12f), Offset(x, mid + 4f), Size(w, h * 0.25f))
        }
    }
}

private fun DrawScope.drawSpectrumWave(f: VisFrame, colors: List<Color>) {
    val n = VisAnalyzer.BANDS
    val mid = size.height / 2
    val maxH = size.height * 0.36f
    for (layer in 0 until 3) {
        val k = 1f - layer * 0.28f
        val top = Path()
        val bottom = Path()
        top.moveTo(0f, mid); bottom.moveTo(0f, mid)
        var px = 0f
        var py = 0f
        for (b in 0 until n) {
            val x = size.width * b / (n - 1f)
            val y = f.bands[b] * maxH * k
            if (b == 0) { top.lineTo(x, mid - y); bottom.lineTo(x, mid + y) } else {
                val cx = (px + x) / 2
                top.quadraticTo(px, mid - py, cx, mid - (py + y) / 2)
                bottom.quadraticTo(px, mid + py, cx, mid + (py + y) / 2)
            }
            px = x; py = y
        }
        top.lineTo(size.width, mid); bottom.lineTo(size.width, mid)
        top.close(); bottom.close()
        val brush = Brush.horizontalGradient(colors.map { it.copy(alpha = 0.3f + 0.15f * (2 - layer)) })
        drawPath(top, brush)
        drawPath(bottom, brush)
    }
}

private fun DrawScope.drawRings(f: VisFrame, colors: List<Color>, hole: Float) {
    val c = center
    val side = min(size.width, size.height)
    val base = side * (if (hole > 0f) hole / 2f + 0.04f else 0.16f)
    val span = side * 0.46f - base
    val n = VisAnalyzer.BANDS
    val steps = 96
    for (ring in 0 until 4) {
        val path = Path()
        val from = ring * n / 4
        val radius = base + span * ring / 4f
        for (s in 0..steps) {
            val a = (s / steps.toFloat()) * 2 * PI
            // Каждое кольцо — свой диапазон частот, по кругу зеркально.
            val t = if (s <= steps / 2) s / (steps / 2f) else (steps - s) / (steps / 2f)
            val v = f.bands[(from + (t * (n / 4 - 1)).toInt()).coerceIn(0, n - 1)]
            val r = radius + v * span / 4f * 1.6f
            val x = c.x + (cos(a) * r).toFloat()
            val y = c.y + (sin(a) * r).toFloat()
            if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        val col = pick(colors, ring / 3f)
        drawPath(path, col.copy(alpha = 0.18f), style = Stroke(10f))
        drawPath(path, col, style = Stroke(3f))
    }
}

private fun DrawScope.drawCircleRays(f: VisFrame, colors: List<Color>, hole: Float) {
    val c = center
    val side = min(size.width, size.height)
    val inner = side * (if (hole > 0f) hole / 2f + 0.02f else 0.2f)
    val span = side * 0.48f - inner
    val n = VisAnalyzer.BANDS
    val rays = n * 2
    val sw = (2 * PI * inner / rays * 0.55).toFloat()
    for (i in 0 until rays) {
        val b = if (i < n) i else rays - 1 - i
        val v = f.bands[b]
        val a = i * 2 * PI / rays - PI / 2
        val ca = cos(a).toFloat()
        val sa = sin(a).toFloat()
        val r2 = inner + 4f + v * span
        drawLine(pick(colors, b / (n - 1f)), Offset(c.x + ca * inner, c.y + sa * inner), Offset(c.x + ca * r2, c.y + sa * r2), sw, StrokeCap.Round)
    }
}

private fun DrawScope.drawScope(f: VisFrame, colors: List<Color>) {
    val n = VisAnalyzer.WAVE
    val mid = size.height / 2
    val amp = size.height * 0.3f * (1f + VisAnalyzer.sensitivity) / 2f
    val path = Path()
    for (i in 0 until n) {
        val x = size.width * i / (n - 1f)
        val y = mid - ((f.waveL[i] + f.waveR[i]) * 0.5f).coerceIn(-1f, 1f) * amp
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    val brush = Brush.horizontalGradient(colors)
    drawPath(path, brush, alpha = 0.25f, style = Stroke(14f))
    drawPath(path, brush, style = Stroke(3.5f))
    drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, mid), Offset(size.width, mid), 1f)
}

private fun DrawScope.drawStereo(f: VisFrame, colors: List<Color>) {
    // Фигура Лиссажу: левый канал против правого, повёрнута на 45° (моно — вертикальная линия).
    val n = VisAnalyzer.WAVE
    val c = center
    val amp = min(size.width, size.height) * 0.4f * (1f + VisAnalyzer.sensitivity) / 2f
    for (i in 1 until n) {
        val l0 = f.waveL[i - 1]; val r0 = f.waveR[i - 1]
        val l1 = f.waveL[i]; val r1 = f.waveR[i]
        val p0 = Offset(c.x + (l0 - r0) * 0.707f * amp, c.y - (l0 + r0) * 0.707f * amp)
        val p1 = Offset(c.x + (l1 - r1) * 0.707f * amp, c.y - (l1 + r1) * 0.707f * amp)
        drawLine(pick(colors, i / (n - 1f)).copy(alpha = 0.75f), p0, p1, 2.5f, StrokeCap.Round)
    }
}

/** Полноэкранный визуализатор. Касание — показать управление; кнопка слева — режимы, палитры, пресеты. */
@Composable
fun VisualizerScreen(vm: MainViewModel, player: PlayerUi, bitmap: ImageBitmap?, onClose: () -> Unit) {
    val ui = LocalUi.current
    val pal = ui.palette
    val settings by vm.settings.collectAsStateWithLifecycle()
    val look = settings.look
    val engine = rememberBeatEngine(true, player.isPlaying, 0f, ui.particleSyncMs, capacity = 60)
    val tick = rememberVisTick(player.isPlaying, look.visSens, look.visSmooth, ui.particleSyncMs)
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        // Полный экран: прячем строку состояния и навигацию; свайп от края показывает их на время.
        val window = view.context.activity()?.window
        val ctl = window?.let { WindowCompat.getInsetsController(it, view) }
        ctl?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctl?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            view.keepScreenOn = false
            ctl?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    var controls by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf(false) }
    LaunchedEffect(controls, panel) {
        if (controls && !panel) {
            delay(3500)
            controls = false
        }
    }
    val alpha by animateFloatAsState(if (controls || panel) 1f else 0f, tween(400), label = "vizControls")
    val bg = Color(0xFF050507)
    val colors = visColors(look.visPalette, pal.visual, ui.accent)
    val withCover = look.visCover && (look.visMode == VisMode.RINGS || look.visMode == VisMode.CIRCLE)
    val hole = if (withCover) 0.46f else 0f

    Box(
        Modifier
            .fillMaxSize()
            .background(bg)
            .pointerInput(Unit) { detectTapGestures { if (panel) panel = false else controls = !controls } },
    ) {
        AnimatedBackdrop(
            kind = if (ui.layout.backdrop == Backdrop.GLOW) Backdrop.GRADIENT else ui.layout.backdrop,
            colors = colors,
            bg = bg,
            bitmap = bitmap,
            engine = engine,
            strength = 0.5f,
            running = true,
        )
        VisCanvas(look.visMode, colors, tick, Modifier.fillMaxSize(), hole)
        if (withCover) {
            CoverArt(
                track = player.current,
                bitmap = bitmap,
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(hole)
                    .aspectRatio(1f)
                    .graphicsLayer {
                        tick.value
                        val fr = VisAnalyzer.frame
                        // Обложка «дышит» под бас и вздрагивает на ударах.
                        val s = 1f + 0.07f * fr.bass + 0.05f * fr.beat
                        scaleX = s; scaleY = s
                    },
            )
        } else if (look.visCover && (bitmap != null || player.current != null)) {
            // В остальных режимах — небольшая обложка сверху.
            CoverArt(
                track = player.current, bitmap = bitmap, shape = RoundedCornerShape(14.dp),
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 48.dp).size(88.dp)
                    .graphicsLayer { tick.value; val s = 1f + 0.08f * VisAnalyzer.frame.beat; scaleX = s; scaleY = s },
            )
        }

        // Предупреждения видны всегда, проверяются раз в четверть секунды.
        val status = remember(tick.value / 250_000_000L) { VisAnalyzer.status }
        val warn = when (status) {
            VisAnalyzer.Status.BIT_PERFECT -> "Включён bit-perfect: звук идёт на ЦАП без обработки, поэтому визуализатор выключен. Выключить bit-perfect можно в настройках звука."
            VisAnalyzer.Status.NO_PCM -> "Этот трек играет без расшифровки на телефоне (например, звук сразу на ресивер) — визуализатору нечего показать."
            else -> null
        }
        if (warn != null) {
            Text(
                warn, color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 70.dp, start = 16.dp, end = 16.dp)
                    .clip(RoundedCornerShape(14.dp)).background(Color(0xCC3A1A1A)).padding(12.dp),
            )
        }

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(24.dp)
                .graphicsLayer { this.alpha = alpha },
        ) {
            Row(Modifier.fillMaxWidth()) {
                RoundIconButton(Icons.Rounded.Tune, "Настройки визуализатора", { if (controls || panel) panel = !panel else controls = true }, background = Color.White.copy(alpha = 0.08f), tint = Color.White)
                Spacer(Modifier.weight(1f))
                RoundIconButton(Icons.Rounded.Close, "Закрыть визуализатор", { if (controls) onClose() else controls = true }, background = Color.White.copy(alpha = 0.08f), tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            if (!panel) {
                Text(
                    player.current?.title ?: "", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    player.current?.artist ?: "", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp,
                    textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.Rounded.SkipPrevious, "Предыдущий трек", { if (controls) vm.previous() else controls = true }, size = 56.dp, iconSize = 32.dp, tint = Color.White)
                    Spacer(Modifier.size(24.dp))
                    Box(
                        Modifier.size(68.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.92f))
                            .clickable(role = Role.Button) { if (controls) vm.togglePlay() else controls = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (player.isPlaying) "Пауза" else "Играть",
                            tint = Color(0xFF050507), modifier = Modifier.size(32.dp),
                        )
                    }
                    Spacer(Modifier.size(24.dp))
                    RoundIconButton(Icons.Rounded.SkipNext, "Следующий трек", { if (controls) vm.next() else controls = true }, size = 56.dp, iconSize = 32.dp, tint = Color.White)
                }
            }
        }

        AnimatedVisibility(panel, enter = fadeIn(tween(160)), exit = fadeOut(tween(160)), modifier = Modifier.align(Alignment.BottomCenter)) {
            VisPanel(look) { change -> vm.updateLook(change) }
        }
    }
}

@Composable
private fun VisPanel(look: Look, update: ((Look) -> Look) -> Unit) {
    val label = Color.White.copy(alpha = 0.7f)
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp)
            .clip(RoundedCornerShape(22.dp)).background(Color(0xEE101016))
            .pointerInput(Unit) { detectTapGestures { } }
            .verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text("Пресеты", color = label, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        ChoiceChips<VisPreset?>(VisPreset.BUILT_IN, VisPreset.BUILT_IN.firstOrNull { it.same(look) }, { it?.name.orEmpty() }) { p -> p?.let { pr -> update { l -> pr.applyTo(l) } } }
        Spacer(Modifier.height(12.dp))
        Text("Режим", color = label, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        ChoiceChips(VisMode.entries, look.visMode, { it.title }) { v -> update { it.copy(visMode = v) } }
        Spacer(Modifier.height(12.dp))
        Text("Палитра", color = label, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        ChoiceChips(VisPalette.entries, look.visPalette, { it.title }) { v -> update { it.copy(visPalette = v) } }
        Spacer(Modifier.height(12.dp))
        Text("Чувствительность", color = label, fontSize = 12.sp)
        AccentSlider(look.visSens, 0.5f..2f) { v -> update { it.copy(visSens = v) } }
        Text("Плавность", color = label, fontSize = 12.sp)
        AccentSlider(look.visSmooth, 0f..1f) { v -> update { it.copy(visSmooth = v) } }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Обложка, которая дышит под бас", color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
            GlowSwitch(look.visCover, { on -> update { it.copy(visCover = on) } })
        }
        Text(
            "Звук для визуализатора берётся из плеера до эквалайзера, сам звук не меняется. Сдвиг по времени — та же настройка, что у частиц.",
            color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp,
        )
    }
}
