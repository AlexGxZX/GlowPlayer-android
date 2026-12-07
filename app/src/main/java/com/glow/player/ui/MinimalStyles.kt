package com.glow.player.ui

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.data.AppStyle
import com.glow.player.playback.BeatBus
import kotlin.math.cos
import kotlin.math.sin

/*
 * 1.1 — двадцать минималистичных стилей. Цвета задаются токенами, а поведение —
 * «особенностями» (StyleTraits): так каждый стиль ощущается своим, но весь интерфейс
 * остаётся общим и не разваливается на двадцать копий экранов.
 */

enum class AccentRule {
    /** Акцент из обложки или свой — как обычно. */
    FREE,
    /** Акцента нет вовсе: всё в оттенках серого, цвет только в обложках. */
    NONE,
    /** Свой фиксированный цвет стиля (золото, янтарь, серебро). */
    FIXED,
    /** Приглушённый акцент. */
    MUTED,
    /** Один яркий насыщенный акцент. */
    VIVID,
}

enum class GridKind { NONE, LINES, BLUEPRINT, DOTS }

@Immutable
data class StyleTraits(
    val minimal: Boolean = false,
    val accent: AccentRule = AccentRule.FREE,
    /** Можно ли частицы, свечение и шейдерные фоны. */
    val effects: Boolean = true,
    val font: FontFamily? = null,
    val titleWeight: FontWeight = FontWeight.ExtraBold,
    val upper: Boolean = false,
    val centered: Boolean = true,
    /** Обводка карточек вместо заливки (Linear, Aero, OLED, Brutalist). */
    val border: Dp = 0.dp,
    val grid: GridKind = GridKind.NONE,
    val dotProgress: Boolean = false,
    val lineProgress: Boolean = false,
    val techInfo: Boolean = false,
    val vuMeter: Boolean = false,
    val framedCover: Boolean = false,
    val editorial: Boolean = false,
    val credits: Boolean = false,
    /** Компактное управление и много воздуха вокруг обложки. */
    val compact: Boolean = false,
    val gallery: Boolean = false,
    val softShadows: Boolean = false,
    val letterSpacing: Float = 0f,
)

fun traitsFor(style: AppStyle): StyleTraits {
    val mono = FontFamily.Monospace
    val serif = FontFamily.Serif
    return when (style) {
        AppStyle.MONO -> StyleTraits(minimal = true, accent = AccentRule.NONE, effects = false)
        AppStyle.NORDIC -> StyleTraits(minimal = true, accent = AccentRule.MUTED, effects = false, titleWeight = FontWeight.Bold)
        AppStyle.GALLERY -> StyleTraits(minimal = true, accent = AccentRule.NONE, effects = false, gallery = true, titleWeight = FontWeight.Bold)
        AppStyle.BRUTALIST -> StyleTraits(minimal = true, accent = AccentRule.VIVID, effects = false, border = 3.dp, upper = true, titleWeight = FontWeight.Black, centered = false)
        AppStyle.MODULAR -> StyleTraits(minimal = true, accent = AccentRule.FREE, effects = false)
        AppStyle.CHAMPAGNE -> StyleTraits(minimal = true, accent = AccentRule.FIXED, effects = true, font = serif, titleWeight = FontWeight.SemiBold, border = 1.dp)
        AppStyle.AERO -> StyleTraits(minimal = true, accent = AccentRule.FIXED, effects = true, border = 1.dp, titleWeight = FontWeight.SemiBold)
        AppStyle.DOT_MATRIX -> StyleTraits(minimal = true, accent = AccentRule.FIXED, effects = false, font = mono, grid = GridKind.DOTS, dotProgress = true, upper = true, techInfo = true)
        // Ночь: тонкий шрифт у «Лунного кота», с засечками у «Сказки», мягкий у «Котика».
        AppStyle.MOON_CAT -> StyleTraits(titleWeight = FontWeight.Normal)
        AppStyle.FAIRY_TALE -> StyleTraits(font = serif, titleWeight = FontWeight.Medium)
        AppStyle.KITTY -> StyleTraits(titleWeight = FontWeight.SemiBold)
        AppStyle.NIGHT_CASTLE -> StyleTraits(titleWeight = FontWeight.Medium)
        else -> StyleTraits()
    }
}

/** Применяет правило акцента стиля к акценту из обложки/настроек. */
fun applyAccentRule(style: AppStyle, accent: Color, @Suppress("UNUSED_PARAMETER") fixed: Color): Color = when (traitsFor(style).accent) {
    // Акцент меняется во всех стилях — по обложке, свой или смешанный. Стиль лишь слегка его подстраивает.
    AccentRule.FREE, AccentRule.NONE, AccentRule.FIXED -> accent
    AccentRule.MUTED -> lerp(accent.vivid(), Color(0xFF9AA39F), 0.35f)
    AccentRule.VIVID -> accent.vivid()
}

/** Токены минималистичных стилей. null — стиль не из этого набора. */
fun minimalTokens(style: AppStyle, accent: Color): Tokens? = when (style) {
    AppStyle.MONO -> Tokens(
        bg = Color(0xFF0A0A0A), text = Color(0xFFF5F5F5), muted = Color(0xFF8C8C8C),
        surface = Color(0xFF161616), surfaceStrong = Color(0xFF1E1E1E), line = Color(0x1FFFFFFF),
        defaultAccent = Color(0xFFF5F5F5), glowFactor = 0f, radius = 12.dp, coverRadius = 10.dp,
        primaryButton = Color(0xFFF5F5F5), onPrimaryButton = Color(0xFF0A0A0A),
    )
    AppStyle.NORDIC -> Tokens(
        bg = Color(0xFF1B1E1D), text = Color(0xFFE4E9E5), muted = Color(0xFF93A29A),
        surface = Color(0xFF242A27), surfaceStrong = Color(0xFF2C3330), line = Color(0x1AE4E9E5),
        defaultAccent = Color(0xFF8FB3A0), glowFactor = 0f, radius = 22.dp, coverRadius = 20.dp,
        primaryButton = Color(0xFFCFDCD3), onPrimaryButton = Color(0xFF1B1E1D),
    )
    AppStyle.GALLERY -> Tokens(
        bg = Color(0xFF0D0D0D), text = Color(0xFFF2F2F2), muted = Color(0xFF7D7D7D),
        surface = Color(0x00000000), surfaceStrong = Color(0xFF1A1A1A), line = Color(0x14FFFFFF),
        defaultAccent = Color(0xFFF2F2F2), glowFactor = 0.15f, radius = 4.dp, coverRadius = 2.dp,
        primaryButton = Color(0xFFF2F2F2), onPrimaryButton = Color(0xFF0D0D0D),
    )
    AppStyle.BRUTALIST -> Tokens(
        bg = Color(0xFF0A0A0A), text = Color(0xFFFFFFFF), muted = Color(0xFFB0B0B0),
        surface = Color(0xFF000000), surfaceStrong = Color(0xFF000000), line = Color(0xFFFFFFFF),
        defaultAccent = Color(0xFFFFE600), glowFactor = 0f, radius = 0.dp, coverRadius = 0.dp,
        primaryButton = Color(0xFFFFFFFF), onPrimaryButton = Color(0xFF000000),
    )
    AppStyle.MODULAR -> Tokens(
        bg = Color(0xFF121212), text = Color(0xFFF0F0F0), muted = Color(0xFF8A8A8A),
        surface = Color(0xFF1D1D1D), surfaceStrong = Color(0xFF242424), line = Color(0x14FFFFFF),
        defaultAccent = Color(0xFF7FA7FF), glowFactor = 0f, radius = 10.dp, coverRadius = 10.dp,
        primaryButton = Color(0xFFF0F0F0), onPrimaryButton = Color(0xFF121212),
    )
    AppStyle.CHAMPAGNE -> Tokens(
        bg = Color(0xFF1A1918), text = Color(0xFFF2EADD), muted = Color(0xFFA89F90),
        surface = Color(0xFF232120), surfaceStrong = Color(0xFF2B2826), line = Color(0x33D9C29A),
        defaultAccent = Color(0xFFD9C29A), glowFactor = 0.25f, radius = 16.dp, coverRadius = 14.dp,
        primaryButton = Color(0xFFD9C29A), onPrimaryButton = Color(0xFF1A1918),
    )
    AppStyle.AERO -> Tokens(
        bg = Color(0xFF0E141B), text = Color(0xFFEAF3FF), muted = Color(0xFF8DA2B8),
        surface = Color(0x14BFD9FF), surfaceStrong = Color(0xF0172029), line = Color(0x40BFD9FF),
        defaultAccent = Color(0xFF7CC4FF), glowFactor = 0.35f, radius = 20.dp, coverRadius = 20.dp,
        primaryButton = Color(0xFFEAF3FF), onPrimaryButton = Color(0xFF0E141B),
    )
    AppStyle.DOT_MATRIX -> Tokens(
        bg = Color(0xFF0A0A0A), text = Color(0xFFEDEDED), muted = Color(0xFF7A7A7A),
        surface = Color(0xFF151515), surfaceStrong = Color(0xFF1C1C1C), line = Color(0x1FFFFFFF),
        defaultAccent = Color(0xFFFF3B30), glowFactor = 0f, radius = 16.dp, coverRadius = 14.dp,
        primaryButton = Color(0xFFEDEDED), onPrimaryButton = Color(0xFF0A0A0A),
    )
    else -> null
}

private fun Color.luminance(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

// ------------------------------------------------------------------ Фоновые узоры

/** Сетка, чертёж или точечная матрица поверх фона — по стилю. */
@Composable
fun StyleGridOverlay(modifier: Modifier = Modifier.fillMaxSize()) {
    val ui = LocalUi.current
    val kind = ui.traits.grid
    if (kind == GridKind.NONE) return
    val line = ui.t.line
    val accent = ui.accent
    Canvas(modifier) {
        when (kind) {
            GridKind.LINES -> {
                val step = size.width / 6f
                var x = step
                while (x < size.width) { drawLine(line.copy(alpha = 0.35f), Offset(x, 0f), Offset(x, size.height), 1f); x += step }
                var y = step
                while (y < size.height) { drawLine(line.copy(alpha = 0.35f), Offset(0f, y), Offset(size.width, y), 1f); y += step }
            }
            GridKind.BLUEPRINT -> {
                val small = 12.dp.toPx()
                val big = small * 5
                var x = 0f
                var i = 0
                while (x < size.width) {
                    drawLine(accent.copy(alpha = if (i % 5 == 0) 0.16f else 0.06f), Offset(x, 0f), Offset(x, size.height), 1f)
                    x += small; i++
                }
                var y = 0f
                i = 0
                while (y < size.height) {
                    drawLine(accent.copy(alpha = if (i % 5 == 0) 0.16f else 0.06f), Offset(0f, y), Offset(size.width, y), 1f)
                    y += small; i++
                }
                // Размерная линия, как на чертеже.
                drawLine(accent.copy(alpha = 0.3f), Offset(big, size.height - big), Offset(size.width - big, size.height - big), 1f)
            }
            GridKind.DOTS -> {
                val step = 14.dp.toPx()
                var y = step / 2
                while (y < size.height) {
                    var x = step / 2
                    while (x < size.width) {
                        drawCircle(line.copy(alpha = 0.5f), 1.2f, Offset(x, y))
                        x += step
                    }
                    y += step
                }
            }
            GridKind.NONE -> Unit
        }
    }
}

// ------------------------------------------------------------------ Прогресс

/** Прогресс из точек — как на матричном дисплее. */
@Composable
fun DotSeekBar(progress: Float, onSeek: (Float) -> Unit, played: Color, rest: Color, modifier: Modifier = Modifier) {
    Canvas(
        modifier
            .fillMaxWidth()
            .height(22.dp)
            .pointerInput(Unit) { detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ -> onSeek((change.position.x / size.width).coerceIn(0f, 1f)) }
            },
    ) {
        val n = 40
        val gap = size.width / n
        val r = (gap * 0.28f).coerceAtMost(3.dp.toPx())
        val cut = (progress * n).toInt()
        for (i in 0 until n) {
            drawCircle(if (i <= cut) played else rest, if (i == cut) r * 1.5f else r, Offset(gap * (i + 0.5f), size.height / 2))
        }
    }
}

/** Тончайшая линия прогресса без ползунка (Linear, Grid, Architecture). */
@Composable
fun HairlineSeekBar(progress: Float, onSeek: (Float) -> Unit, played: Color, rest: Color, modifier: Modifier = Modifier) {
    Canvas(
        modifier
            .fillMaxWidth()
            .height(22.dp)
            .pointerInput(Unit) { detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ -> onSeek((change.position.x / size.width).coerceIn(0f, 1f)) }
            },
    ) {
        val y = size.height / 2
        drawLine(rest, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        drawLine(played, Offset(0f, y), Offset(size.width * progress, y), 1.5.dp.toPx())
        drawLine(played, Offset(size.width * progress, y - 6.dp.toPx()), Offset(size.width * progress, y + 6.dp.toPx()), 1.5.dp.toPx())
    }
}

// ------------------------------------------------------------------ Приборы

/** Уровень громкости музыки 0…1 с инерцией — для стрелок и индикаторов. */
@Composable
fun rememberAudioLevel(running: Boolean, attack: Float = 0.25f, release: Float = 0.08f): androidx.compose.runtime.MutableFloatState {
    val level = remember { mutableFloatStateOf(0f) }
    // Сила реакции на музыку (Настройки → Эффекты), 0..2.
    val react = LocalUi.current.look.beat
    LaunchedEffect(running, react) {
        if (!running) {
            level.floatValue = 0f
            return@LaunchedEffect
        }
        val sample = BeatBus.Sample()
        while (true) {
            val now = withFrameNanos { it }
            val at = now - 180_000_000L
            BeatBus.read(at - 120_000_000L, at, sample)
            val target = if (sample.fresh) (sample.level * 2.4f * react).coerceIn(0f, 1f) else level.floatValue * 0.96f
            level.floatValue += (target - level.floatValue) * if (target > level.floatValue) attack else release
        }
    }
    return level
}

/** Стрелочный VU-индикатор (Analog, Hi-Fi): стрелка ходит по громкости музыки. */
@Composable
fun VuMeter(modifier: Modifier, needle: Color, scale: Color, warn: Color, running: Boolean, offset: Float = 0f) {
    val level = rememberAudioLevel(running)
    Canvas(modifier.graphicsLayer()) {
        val cx = size.width / 2
        val cy = size.height * 0.95f
        val r = size.height * 0.8f
        val from = -150.0
        val to = -30.0
        // Шкала.
        for (i in 0..20) {
            val a = Math.toRadians(from + (to - from) * i / 20)
            val long = i % 5 == 0
            val r1 = r * if (long) 0.82f else 0.88f
            val c = if (i >= 15) warn else scale
            drawLine(
                c,
                Offset(cx + (cos(a) * r1).toFloat(), cy + (sin(a) * r1).toFloat()),
                Offset(cx + (cos(a) * r).toFloat(), cy + (sin(a) * r).toFloat()),
                if (long) 2.dp.toPx() else 1.dp.toPx(),
            )
        }
        drawArc(scale.copy(alpha = 0.5f), (from).toFloat(), (to - from).toFloat(), false, Offset(cx - r, cy - r), Size(r * 2, r * 2), style = Stroke(1.dp.toPx()))
        val a = Math.toRadians(from + (to - from) * (level.floatValue * (1f - offset * 0.15f)).coerceIn(0f, 1f))
        drawLine(
            needle,
            Offset(cx, cy),
            Offset(cx + (cos(a) * r * 0.92f).toFloat(), cy + (sin(a) * r * 0.92f).toFloat()),
            2.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawCircle(needle, 4.dp.toPx(), Offset(cx, cy))
    }
}

/** Техническая строка Hi-Fi: формат, частота, разрядность, битрейт. */
@Composable
fun TechInfoLine(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        color = color,
        fontSize = 11.sp,
        fontFamily = FontFamily.Monospace,
        letterSpacing = 1.5.sp,
        modifier = modifier,
    )
}


/** Фон-атмосфера минималистичных стилей: софит музея, тёплая дека, холодный воздух и т.д. */
@Composable
fun StyleBackdrop(modifier: Modifier = Modifier.fillMaxSize()) {
    val ui = LocalUi.current
    if (!ui.traits.minimal) return
    val style = ui.style
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        fun glow(c: Color, x: Float, y: Float, r: Float) =
            drawCircle(Brush.radialGradient(listOf(c, Color.Transparent), Offset(x, y), r), r, Offset(x, y))
        when (style) {
            AppStyle.AERO -> {
                glow(Color(0x407CC4FF), w * 0.85f, h * 0.1f, w * 0.7f)
                glow(Color(0x26B9FFE9), w * 0.1f, h * 0.8f, w * 0.6f)
            }
            AppStyle.CHAMPAGNE -> glow(Color(0x33D9C29A), w * 0.5f, h * 0.2f, w * 0.85f)
            AppStyle.NORDIC -> glow(Color(0x1F8FB3A0), w * 0.2f, h * 0.15f, w * 0.8f)
            else -> Unit
        }
    }
}
