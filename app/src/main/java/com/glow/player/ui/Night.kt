package com.glow.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.glow.player.data.AppStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/*
 * Ночь: «Лунный кот», «Сказка», «Котик», «Ночной замок».
 * Здесь общие части: палитра, «живое» небо (облака, звёзды, падающая звезда),
 * рисунки (луна, кот, замок, лапки) и созвездие у играющего трека.
 * Все рисунки — кодом, поэтому перекрашиваются под акцент и почти ничего не весят.
 */

val Ui.night: Boolean get() = style.night

private val LAVENDER = Color(0xFFA891E6)

/** Палитра ночных стилей: фиолетовая ночь, оттенок подтягивается к акценту. */
fun nightTokens(style: AppStyle, accent: Color): Tokens? {
    if (!style.night) return null
    val lav = lerp(LAVENDER, accent.vivid(), 0.35f)
    fun night(bg: Long, surface: Long, radius: Dp, cover: Dp) = Tokens(
        bg = lerp(Color(bg), lav, 0.05f),
        text = lerp(Color(0xFFE6DCFF), lav, 0.12f),
        muted = lerp(Color(0xFF9184C0), lav, 0.18f),
        surface = lerp(Color(surface), lav, 0.10f),
        surfaceStrong = lerp(Color(surface), lav, 0.06f).copy(alpha = 0.96f),
        line = lav.copy(alpha = 0.22f),
        defaultAccent = LAVENDER,
        glowFactor = 0.35f,
        radius = radius,
        coverRadius = cover,
        primaryButton = lav,
        onPrimaryButton = Color(0xFF1A1530),
    )
    return when (style) {
        AppStyle.MOON_CAT -> night(0xFF1C1733, 0xFF29224A, 18.dp, 22.dp)
        AppStyle.FAIRY_TALE -> night(0xFF15112A, 0xFF231C3E, 18.dp, 20.dp)
        AppStyle.KITTY -> night(0xFF2A1F48, 0xFF3A2D62, 24.dp, 26.dp)
        AppStyle.NIGHT_CASTLE -> night(0xFF191430, 0xFF282046, 16.dp, 20.dp)
        else -> null
    }
}

// ------------------------------------------------------------------ время

/**
 * Часы для живого неба: секунды с момента запуска, обновляются каждый кадр экрана.
 * Отсчёт идёт от нуля — так у Float хватает точности и движение не дёргается.
 * Значение читается только при рисовании (в своём слое), экран не пересобирается.
 */
@Composable
internal fun rememberNightClock(running: Boolean): FloatState {
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val resumeFrom = clock.floatValue
        var start = -1L
        while (true) {
            withFrameNanos { ns ->
                if (start < 0) start = ns
                // Раз в сутки сбрасываем, чтобы точность Float не падала.
                clock.floatValue = (resumeFrom + (ns - start) / 1_000_000_000.0).rem(86_400.0).toFloat()
            }
        }
    }
    return clock
}

/** Облако и звёздочка, построенные один раз в размере 1×1 — дальше только сдвигаются и масштабируются. */
private val UNIT_CLOUD: Path by lazy {
    Path().apply {
        addOval(Rect(Offset(-0.30f, -0.02f), 0.18f))
        addOval(Rect(Offset(-0.06f, -0.10f), 0.24f))
        addOval(Rect(Offset(0.22f, -0.01f), 0.17f))
        addRoundRect(RoundRect(Rect(-0.48f, 0f, 0.42f, 0.16f), CornerRadius(0.08f)))
    }
}

private val UNIT_SPARKLE: Path by lazy {
    Path().apply {
        moveTo(0f, -1f)
        quadraticTo(0f, 0f, 1f, 0f)
        quadraticTo(0f, 0f, 0f, 1f)
        quadraticTo(0f, 0f, -1f, 0f)
        quadraticTo(0f, 0f, 0f, -1f)
        close()
    }
}

private fun DrawScope.drawUnit(path: Path, c: Offset, k: Float, color: Color) {
    withTransform({
        translate(c.x, c.y)
        scale(k, k, Offset.Zero)
    }) { drawPath(path, color) }
}

// ------------------------------------------------------------------ небо

private class Star(val x: Float, val y: Float, val r: Float, val phase: Float, val speed: Float, val sparkle: Boolean)

private fun makeStars(seed: Int, count: Int): List<Star> {
    val rnd = java.util.Random(seed.toLong())
    return List(count) {
        Star(
            x = rnd.nextFloat(),
            y = rnd.nextFloat() * 0.75f,
            r = 0.6f + rnd.nextFloat() * 1.3f,
            phase = rnd.nextFloat() * 6.28f,
            speed = 0.6f + rnd.nextFloat() * 1.6f,
            sparkle = rnd.nextFloat() < 0.16f,
        )
    }
}

/**
 * Ночное небо: мерцающие звёзды, облака в три слоя (дальние плывут медленнее ближних)
 * и изредка — падающая звезда. Без «живой ночи» картинка неподвижна.
 * Звёзды стоят на одних и тех же местах между запусками — небо не «прыгает».
 */
@Composable
fun NightSky(
    modifier: Modifier = Modifier.fillMaxSize(),
    strength: Float = 1f,
    clouds: Boolean = true,
    gradient: Boolean = true,
) {
    val ui = LocalUi.current
    val t = ui.t
    val live = ui.liveNight
    val clock = rememberNightClock(live)
    val look = ui.look
    val stars = remember(look.stars) { makeStars(7, look.stars.coerceIn(0, 200)) }
    val flakes = remember { makeStars(11, 70) }
    val starColor = lerp(Color.White, ui.accent, 0.25f)
    val cloudColor = lerp(t.surface, ui.accent, 0.12f)
    // Свой слой: перерисовывается только небо, а не весь экран поверх него.
    Canvas(modifier.graphicsLayer()) {
        val time = if (live) clock.floatValue else 12f
        val w = size.width
        val h = size.height
        if (gradient) {
            drawRect(Brush.verticalGradient(listOf(lerp(t.bg, ui.accent, 0.10f).copy(alpha = strength), Color.Transparent), endY = h * 0.6f))
        }
        // Звёзды.
        stars.forEach { s ->
            val tw = if (live) 0.5f + 0.5f * sin(time * s.speed + s.phase) else 0.6f
            val a = (0.25f + 0.75f * tw) * strength
            val c = Offset(s.x * w, s.y * h)
            if (s.sparkle) drawUnit(UNIT_SPARKLE, c, (2.2f + s.r * 2.2f).dp.toPx() * (0.75f + 0.25f * tw), starColor.copy(alpha = a))
            else drawCircle(starColor.copy(alpha = a), s.r.dp.toPx(), c)
        }
        // Падающая звезда — раз в ~13 секунд, на 0.9 с.
        if (live) {
            val period = when (look.shooting) { 0 -> Float.MAX_VALUE; 1 -> 26f; 3 -> 6f; else -> 13f }
            val n = floor(time / period)
            val local = (time - n * period) / 0.9f
            if (look.shooting > 0 && local in 0f..1f) {
                val rnd = java.util.Random(n.toLong() * 31 + 5)
                val sx = w * (0.2f + rnd.nextFloat() * 0.7f)
                val sy = h * (0.05f + rnd.nextFloat() * 0.25f)
                val len = w * 0.22f
                val hx = sx - len * local
                val hy = sy + len * 0.45f * local
                val fade = sin(local * PI.toFloat())
                drawLine(
                    Brush.linearGradient(listOf(Color.Transparent, starColor.copy(alpha = 0.9f * fade * strength)), Offset(hx + len * 0.35f, hy - len * 0.16f), Offset(hx, hy)),
                    Offset(hx + len * 0.35f, hy - len * 0.16f), Offset(hx, hy), 1.6.dp.toPx(), cap = StrokeCap.Round,
                )
            }
        }
        if (clouds && look.sky == com.glow.player.data.SkyKind.SNOW) {
            // Снег: хлопья падают и чуть раскачиваются.
            flakes.forEach { f ->
                val fy = ((f.y / 0.75f + time * 0.035f * f.speed * look.cloudSpeed) % 1f) * h
                val fx = (f.x + 0.015f * sin(time * 0.8f * f.speed + f.phase)) * w
                drawCircle(Color.White.copy(alpha = 0.55f * strength), (0.9f + f.r).dp.toPx(), Offset(fx, fy))
            }
        } else if (clouds && look.sky == com.glow.player.data.SkyKind.FIREFLIES) {
            // Светлячки: тёплые огоньки медленно бродят и вспыхивают.
            val warm = lerp(Color(0xFFFFE08A), ui.accent, 0.25f)
            flakes.take(26).forEach { f ->
                val fx = (f.x + 0.06f * sin(time * 0.25f * f.speed * look.cloudSpeed + f.phase)) * w
                val fy = (0.35f + f.y * 0.8f + 0.05f * cos(time * 0.2f * f.speed + f.phase * 1.7f)) * h
                val glow = (0.5f + 0.5f * sin(time * 1.6f * f.speed + f.phase)).coerceIn(0f, 1f)
                val c = Offset(fx, fy)
                drawCircle(warm.copy(alpha = 0.18f * glow * strength), 9.dp.toPx(), c)
                drawCircle(warm.copy(alpha = (0.4f + 0.6f * glow) * strength), 1.8.dp.toPx(), c)
            }
        } else if (clouds) {
            // Три слоя облаков: дальние медленные и прозрачные, ближние быстрее.
            val layers = listOf(
                Triple(0.30f, 5f, 0.20f),
                Triple(0.55f, 9f, 0.28f),
                Triple(0.82f, 14f, 0.38f),
            )
            layers.forEachIndexed { li, (yy, speed, alpha) ->
                val cw = w * (0.42f + li * 0.1f)
                repeat(2) { k ->
                    val span = w + cw
                    val base = (k * 0.55f + li * 0.21f) * span
                    val x = ((base + time * speed.dp.toPx() * look.cloudSpeed) % span) - cw / 2
                    drawUnit(UNIT_CLOUD, Offset(x, h * yy + k * h * 0.04f), cw, cloudColor.copy(alpha = alpha * strength))
                }
            }
        }
    }
}

// ------------------------------------------------------------------ рисунки

/** Четырёхлучевая звёздочка ✦. */
internal fun DrawScope.drawSparkle(c: Offset, r: Float, color: Color) {
    val p = Path().apply {
        moveTo(c.x, c.y - r)
        quadraticTo(c.x, c.y, c.x + r, c.y)
        quadraticTo(c.x, c.y, c.x, c.y + r)
        quadraticTo(c.x, c.y, c.x - r, c.y)
        quadraticTo(c.x, c.y, c.x, c.y - r)
        close()
    }
    drawPath(p, color)
}

/** Облако из нескольких кругов. Круги объединены в один контур — на пересечениях нет тёмных пятен. */
internal fun DrawScope.drawCloud(c: Offset, w: Float, color: Color) {
    val p = Path().apply {
        addOval(Rect(Offset(c.x - w * 0.30f, c.y - w * 0.02f), w * 0.18f))
        addOval(Rect(Offset(c.x - w * 0.06f, c.y - w * 0.10f), w * 0.24f))
        addOval(Rect(Offset(c.x + w * 0.22f, c.y - w * 0.01f), w * 0.17f))
        addRoundRect(RoundRect(Rect(c.x - w * 0.48f, c.y, c.x + w * 0.42f, c.y + w * 0.16f), CornerRadius(w * 0.08f)))
    }
    drawPath(p, color)
}

/** Полумесяц со свечением. */
internal fun DrawScope.drawMoon(c: Offset, r: Float, color: Color, glow: Float = 0.35f) {
    if (glow > 0f) drawCircle(Brush.radialGradient(listOf(color.copy(alpha = glow), Color.Transparent), c, r * 2.4f), r * 2.4f, c)
    val full = Path().apply { addOval(Rect(c, r)) }
    val bite = Path().apply { addOval(Rect(Offset(c.x + r * 0.45f, c.y - r * 0.28f), r * 0.86f)) }
    drawPath(Path.combine(PathOperation.Difference, full, bite), color)
}

/** Ухо: скруглённый треугольник отдельным контуром — голова под ним не «просвечивает». */
private fun ear(baseL: Offset, tip: Offset, baseR: Offset): Path = Path().apply {
    moveTo(baseL.x, baseL.y)
    lineTo(tip.x + (baseL.x - tip.x) * 0.12f, tip.y + (baseL.y - tip.y) * 0.12f)
    quadraticTo(tip.x, tip.y, tip.x + (baseR.x - tip.x) * 0.12f, tip.y + (baseR.y - tip.y) * 0.12f)
    lineTo(baseR.x, baseR.y)
    close()
}

private fun lerpO(a: Offset, b: Offset, f: Float) = Offset(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)

/** Ухо с внутренней частью. */
private fun DrawScope.drawEar(baseL: Offset, tip: Offset, baseR: Offset, color: Color, inner: Color?) {
    drawPath(ear(baseL, tip, baseR), color)
    if (inner != null) {
        val c = Offset((baseL.x + tip.x + baseR.x) / 3, (baseL.y + tip.y + baseR.y) / 3 + (baseL.y - tip.y) * 0.05f)
        drawPath(ear(lerpO(baseL, c, 0.45f), lerpO(tip, c, 0.35f), lerpO(baseR, c, 0.45f)), inner)
    }
}

/**
 * Спящий свернувшийся кот. (x, y) — низ середины, w — ширина.
 * eye — цвет «лунного света»: контур спины, глаза, нос, усы и внутренняя сторона ушей.
 */
internal fun DrawScope.drawSleepingCat(x: Float, y: Float, w: Float, color: Color, eye: Color? = null) {
    val h = w * 0.42f
    val left = x - w / 2
    val headC = Offset(left + w * 0.22f, y - h * 0.50f)
    val hr = h * 0.44f
    // Хвост обвивает тело снизу — рисуем первым, тело ляжет сверху.
    val tail = Path().apply {
        moveTo(left + w * 0.93f, y - h * 0.30f)
        cubicTo(left + w * 1.03f, y + h * 0.12f, left + w * 0.66f, y + h * 0.16f, left + w * 0.30f, y + h * 0.02f)
    }
    drawPath(tail, color, style = Stroke(h * 0.20f, cap = StrokeCap.Round))
    // Тело: спина повыше сзади.
    drawOval(color, Offset(left + w * 0.16f, y - h * 0.98f), Size(w * 0.84f, h * 0.98f))
    drawOval(color, Offset(left + w * 0.52f, y - h * 1.04f), Size(w * 0.42f, h * 0.80f))
    // Голова и уши (отдельными контурами).
    val inner = eye?.copy(alpha = (eye.alpha * 0.45f))
    drawEar(Offset(headC.x - hr * 0.92f, headC.y - hr * 0.30f), Offset(headC.x - hr * 0.95f, headC.y - hr * 1.38f), Offset(headC.x - hr * 0.12f, headC.y - hr * 0.86f), color, inner)
    drawEar(Offset(headC.x + hr * 0.10f, headC.y - hr * 0.92f), Offset(headC.x + hr * 0.62f, headC.y - hr * 1.55f), Offset(headC.x + hr * 0.92f, headC.y - hr * 0.48f), color, inner)
    drawOval(color, Offset(headC.x - hr * 1.05f, headC.y - hr * 0.95f), Size(hr * 2.1f, hr * 1.85f))
    // Передняя лапка под мордочкой.
    drawOval(color, Offset(headC.x - hr * 0.55f, y - h * 0.16f), Size(hr * 1.5f, h * 0.20f))
    if (eye != null) {
        val sw = h * 0.035f
        // Лунный свет по спине.
        drawArc(eye.copy(alpha = eye.alpha * 0.45f), 200f, 110f, false, Offset(left + w * 0.30f, y - h * 1.0f), Size(w * 0.62f, h * 0.9f), style = Stroke(sw * 1.2f, cap = StrokeCap.Round))
        // Закрытые глаза.
        val er = hr * 0.20f
        listOf(-0.42f, 0.30f).forEach { k ->
            drawArc(eye, 20f, 140f, false, Offset(headC.x + hr * k - er, headC.y - hr * 0.05f - er), Size(er * 2, er * 2), style = Stroke(sw, cap = StrokeCap.Round))
        }
        // Нос — маленький треугольник, усы ниже.
        val noseX = headC.x - hr * 0.05f
        val noseY = headC.y + hr * 0.26f
        val nose = Path().apply {
            moveTo(noseX - hr * 0.09f, noseY)
            lineTo(noseX + hr * 0.09f, noseY)
            lineTo(noseX, noseY + hr * 0.08f)
            close()
        }
        drawPath(nose, eye.copy(alpha = eye.alpha * 0.85f))
        val wy = headC.y + hr * 0.38f
        listOf(-1f, 1f).forEach { side ->
            val sx = headC.x - hr * 0.05f + side * hr * 0.25f
            drawLine(eye.copy(alpha = eye.alpha * 0.4f), Offset(sx, wy), Offset(sx + side * hr * 0.75f, wy - hr * 0.08f), sw * 0.6f, cap = StrokeCap.Round)
            drawLine(eye.copy(alpha = eye.alpha * 0.4f), Offset(sx, wy + hr * 0.08f), Offset(sx + side * hr * 0.72f, wy + hr * 0.18f), sw * 0.6f, cap = StrokeCap.Round)
        }
        // Пальчики передней лапки: три разделения.
        val px = headC.x + hr * 0.2f
        listOf(-0.42f, 0f, 0.42f).forEach { d ->
            drawLine(eye.copy(alpha = eye.alpha * 0.4f), Offset(px + hr * d, y - h * 0.12f), Offset(px + hr * d, y - h * 0.03f), sw * 0.6f, cap = StrokeCap.Round)
        }
    }
}

/** Кот выглядывает из-за края: голова с ушами, мордочка и две лапки. (cx, edgeY) — середина края. */
internal fun DrawScope.drawPeekingCat(cx: Float, edgeY: Float, w: Float, color: Color, eye: Color) {
    val r = w * 0.32f
    val inner = eye.copy(alpha = eye.alpha * 0.4f)
    // Уши — отдельно, под головой.
    drawEar(Offset(cx - r * 1.08f, edgeY - r * 0.55f), Offset(cx - r * 0.98f, edgeY - r * 1.80f), Offset(cx - r * 0.18f, edgeY - r * 1.12f), color, inner)
    drawEar(Offset(cx + r * 0.18f, edgeY - r * 1.12f), Offset(cx + r * 0.98f, edgeY - r * 1.80f), Offset(cx + r * 1.08f, edgeY - r * 0.55f), color, inner)
    drawOval(color, Offset(cx - r * 1.18f, edgeY - r * 1.30f), Size(r * 2.36f, r * 1.95f))
    val sw = r * 0.06f
    if (eye.alpha > 0f) {
        // Закрытые глаза.
        val er = r * 0.2f
        listOf(-0.45f, 0.45f).forEach { k ->
            drawArc(eye, 20f, 140f, false, Offset(cx + r * k - er, edgeY - r * 0.62f - er), Size(er * 2, er * 2), style = Stroke(sw, cap = StrokeCap.Round))
        }
        // Нос, ротик «ω» и усы.
        drawCircle(eye.copy(alpha = eye.alpha * 0.8f), r * 0.07f, Offset(cx, edgeY - r * 0.38f))
        drawArc(eye.copy(alpha = eye.alpha * 0.7f), 0f, 180f, false, Offset(cx - r * 0.16f, edgeY - r * 0.40f), Size(r * 0.16f, r * 0.14f), style = Stroke(sw * 0.7f, cap = StrokeCap.Round))
        drawArc(eye.copy(alpha = eye.alpha * 0.7f), 0f, 180f, false, Offset(cx, edgeY - r * 0.40f), Size(r * 0.16f, r * 0.14f), style = Stroke(sw * 0.7f, cap = StrokeCap.Round))
        listOf(-1f, 1f).forEach { side ->
            val sx = cx + side * r * 0.35f
            val sy = edgeY - r * 0.36f
            drawLine(eye.copy(alpha = eye.alpha * 0.35f), Offset(sx, sy), Offset(sx + side * r * 0.75f, sy - r * 0.10f), sw * 0.6f, cap = StrokeCap.Round)
            drawLine(eye.copy(alpha = eye.alpha * 0.35f), Offset(sx, sy + r * 0.1f), Offset(sx + side * r * 0.72f, sy + r * 0.16f), sw * 0.6f, cap = StrokeCap.Round)
        }
    }
    // Лапки на краю с пальчиками.
    listOf(-1.3f, 1.3f).forEach { k ->
        val px = cx + r * k
        drawOval(color, Offset(px - r * 0.36f, edgeY - r * 0.16f), Size(r * 0.72f, r * 0.5f))
        if (eye.alpha > 0f) listOf(-0.2f, 0f, 0.2f).forEach { d ->
            drawLine(eye.copy(alpha = eye.alpha * 0.45f), Offset(px + r * d, edgeY + r * 0.06f), Offset(px + r * d, edgeY + r * 0.24f), sw * 0.7f, cap = StrokeCap.Round)
        }
    }
}

/**
 * Отпечаток лапы: подушечка и четыре вытянутых пальчика, развёрнутых веером.
 * Пальцы повёрнуты к центру дуги, поэтому выглядят как настоящие, а не как круги.
 */
internal fun DrawScope.drawPaw(c: Offset, r: Float, color: Color) {
    drawOval(color, Offset(c.x - r * 0.52f, c.y - r * 0.05f), Size(r * 1.04f, r * 0.86f))
    val arcC = Offset(c.x, c.y - r * 0.05f)
    val toeR = r * 0.70f
    listOf(-38f, -13f, 13f, 38f).forEach { deg ->
        val rad = Math.toRadians(deg.toDouble())
        val tc = Offset(arcC.x + toeR * kotlin.math.sin(rad).toFloat(), arcC.y - toeR * kotlin.math.cos(rad).toFloat())
        rotate(deg, pivot = tc) {
            drawOval(color, Offset(tc.x - r * 0.15f, tc.y - r * 0.19f), Size(r * 0.30f, r * 0.38f))
        }
    }
}

/** Силуэт замка с горящими окнами. (cx, base) — середина низа, w — ширина. */
internal fun DrawScope.drawCastle(cx: Float, base: Float, w: Float, color: Color, window: Color) {
    val left = cx - w / 2
    val p = Path().apply {
        // Стена.
        addRect(Rect(left + w * 0.10f, base - w * 0.36f, left + w * 0.90f, base))
        // Башни и шпили.
        fun tower(x: Float, tw: Float, th: Float, roof: Float) {
            addRect(Rect(x - tw / 2, base - th, x + tw / 2, base))
            moveTo(x - tw * 0.62f, base - th)
            lineTo(x, base - th - roof)
            lineTo(x + tw * 0.62f, base - th)
            close()
        }
        tower(left + w * 0.16f, w * 0.14f, w * 0.52f, w * 0.20f)
        tower(left + w * 0.50f, w * 0.20f, w * 0.72f, w * 0.30f)
        tower(left + w * 0.82f, w * 0.13f, w * 0.48f, w * 0.18f)
        tower(left + w * 0.34f, w * 0.10f, w * 0.44f, w * 0.14f)
    }
    drawPath(p, color)
    // Тонкий шпиль-флагшток на главной башне.
    drawLine(color, Offset(left + w * 0.50f, base - w * 1.02f), Offset(left + w * 0.50f, base - w * 1.10f), w * 0.012f)
    // Окна.
    val ww = w * 0.035f
    listOf(
        0.50f to 0.55f, 0.50f to 0.40f, 0.16f to 0.36f, 0.82f to 0.30f, 0.66f to 0.18f, 0.27f to 0.14f, 0.34f to 0.30f,
    ).forEach { (fx, fy) ->
        val x = left + w * fx
        val y = base - w * fy
        // Окно-арка с лёгким тёплым ореолом.
        drawCircle(Brush.radialGradient(listOf(window.copy(alpha = 0.22f), Color.Transparent), Offset(x, y - ww * 0.2f), ww * 1.6f), ww * 1.6f, Offset(x, y - ww * 0.2f))
        drawRoundRect(window.copy(alpha = 0.85f), Offset(x - ww * 0.4f, y - ww), Size(ww * 0.8f, ww * 1.5f), CornerRadius(ww * 0.4f, ww * 0.4f))
    }
}

/** Мягкий холм по низу области. */
internal fun DrawScope.drawHill(top: Float, color: Color, bulge: Float = 0.12f) {
    val p = Path().apply {
        moveTo(0f, top + size.height * bulge * 0.4f)
        cubicTo(size.width * 0.3f, top - size.height * bulge, size.width * 0.7f, top - size.height * bulge * 0.2f, size.width, top + size.height * bulge * 0.3f)
        lineTo(size.width, size.height)
        lineTo(0f, size.height)
        close()
    }
    drawPath(p, color)
}

// ------------------------------------------------------------------ сцены

/** Нарисованная сцена вместо обложки: луна, звёзды, облака, холм и спящий кот (или замок). */
@Composable
internal fun NightScene(modifier: Modifier, castle: Boolean = false) {
    val ui = LocalUi.current
    val t = ui.t
    val moon = lerp(ui.accent, Color.White, 0.35f)
    val dark = lerp(t.bg, Color.Black, 0.45f)
    Box(modifier) {
        NightSky(Modifier.fillMaxSize(), strength = 1f, clouds = true, gradient = false)
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawMoon(Offset(w * 0.38f, h * 0.30f), w * 0.17f, moon)
            drawCloud(Offset(w * 0.18f, h * 0.66f), w * 0.55f, lerp(t.surface, ui.accent, 0.18f).copy(alpha = 0.8f))
            drawCloud(Offset(w * 0.86f, h * 0.60f), w * 0.5f, lerp(t.surface, ui.accent, 0.14f).copy(alpha = 0.8f))
            if (castle) {
                drawCastle(w * 0.72f, h * 0.86f, w * 0.42f, dark, lerp(Color(0xFFFFC6A8), ui.accent, 0.3f))
                drawHill(h * 0.84f, lerp(t.surface, Color.Black, 0.25f), 0.06f)
            } else {
                drawHill(h * 0.74f, lerp(t.surface, Color.Black, 0.25f))
                drawSleepingCat(w * 0.66f, h * 0.76f, w * 0.44f, dark, eye = moon.copy(alpha = 0.6f))
            }
        }
    }
}

// ------------------------------------------------------------------ созвездие

/** Точки маленького созвездия (как «Ковш»), в долях квадрата. */
private val CONSTELLATION = listOf(
    0.08f to 0.62f, 0.30f to 0.50f, 0.50f to 0.58f, 0.66f to 0.40f, 0.92f to 0.30f, 0.84f to 0.72f, 0.62f to 0.82f,
)
private val LINKS = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 4, 2 to 6, 6 to 5, 5 to 4)

/**
 * Созвездие у играющего трека: звёзды соединены линиями и пульсируют в такт басам.
 * На паузе медленно гаснет до тихого свечения.
 */
@Composable
fun PlayingConstellation(color: Color, playing: Boolean, modifier: Modifier = Modifier.size(24.dp)) {
    val ui = LocalUi.current
    val live = ui.animations && !ui.saving
    val level = rememberAudioLevel(playing && live)
    val clock = rememberNightClock(playing && live)
    val fade = androidx.compose.animation.core.animateFloatAsState(if (playing) 1f else 0.4f, androidx.compose.animation.core.tween(900), label = "constFade")
    Canvas(modifier.graphicsLayer()) {
        val time = clock.floatValue
        val lv = level.floatValue
        val a = fade.value
        val w = size.width
        val pts = CONSTELLATION.map { (x, y) -> Offset(x * w, y * size.height) }
        LINKS.forEach { (i, j) ->
            drawLine(color.copy(alpha = (0.28f + 0.3f * lv) * a), pts[i], pts[j], 1.dp.toPx(), cap = StrokeCap.Round)
        }
        pts.forEachIndexed { i, p ->
            val tw = 0.5f + 0.5f * sin(time * 2.4f + i * 1.3f)
            val r = (1.1f + 0.9f * lv + 0.35f * tw).dp.toPx()
            if (lv > 0.05f) drawCircle(color.copy(alpha = 0.25f * lv * a), r * 2.6f, p)
            drawCircle(color.copy(alpha = (0.7f + 0.3f * tw) * a), r, p)
        }
    }
}

/** Отметка играющего трека: созвездие в «живой ночи» и ночных стилях, иначе — столбики. */
@Composable
fun PlayingMark(color: Color, playing: Boolean, modifier: Modifier = Modifier, height: Dp = 16.dp) {
    val ui = LocalUi.current
    when (ui.look.mark) {
        com.glow.player.data.MarkKind.BARS -> EqBars(color, playing, modifier, height)
        com.glow.player.data.MarkKind.STARS -> PlayingConstellation(color, playing, modifier.size(height + 8.dp))
        com.glow.player.data.MarkKind.DOT -> PulseDot(color, playing, modifier.size(height))
        com.glow.player.data.MarkKind.NOTE -> NoteMark(color, playing, modifier.size(height + 4.dp))
        com.glow.player.data.MarkKind.AUTO ->
            if (ui.night || ui.liveNight) PlayingConstellation(color, playing, modifier.size(height + 8.dp))
            else EqBars(color, playing, modifier, height)
    }
}

/** Пульсирующая точка: дышит в такт басам. */
@Composable
private fun PulseDot(color: Color, playing: Boolean, modifier: Modifier) {
    val ui = LocalUi.current
    val level = rememberAudioLevel(playing && ui.animations && !ui.saving)
    Canvas(modifier.graphicsLayer()) {
        val r = size.minDimension / 2
        val lv = level.floatValue
        drawCircle(color.copy(alpha = 0.25f * (0.4f + lv)), r * (0.7f + 0.3f * lv), center)
        drawCircle(color.copy(alpha = if (playing) 1f else 0.5f), r * (0.36f + 0.14f * lv), center)
    }
}

/** Нотка: покачивается под музыку. */
@Composable
private fun NoteMark(color: Color, playing: Boolean, modifier: Modifier) {
    val ui = LocalUi.current
    val level = rememberAudioLevel(playing && ui.animations && !ui.saving)
    androidx.compose.material3.Icon(
        androidx.compose.material.icons.Icons.Rounded.MusicNote, contentDescription = null,
        tint = color.copy(alpha = if (playing) 1f else 0.55f),
        modifier = modifier.graphicsLayer {
            val lv = level.floatValue
            rotationZ = -12f + 24f * lv
            scaleX = 0.9f + 0.2f * lv
            scaleY = 0.9f + 0.2f * lv
        },
    )
}

// ------------------------------------------------------------------ шапка медиатеки

/** Декоративная шапка медиатеки в ночных стилях: кот на краю, луна или замок. */
@Composable
fun NightBanner(modifier: Modifier) {
    val ui = LocalUi.current
    val t = ui.t
    val style = ui.style
    val moon = lerp(ui.accent, Color.White, 0.35f)
    val dark = lerp(t.bg, Color.Black, 0.5f)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        when (style) {
            AppStyle.NIGHT_CASTLE -> {
                drawMoon(Offset(w * 0.22f, h * 0.38f), h * 0.22f, moon)
                drawCastle(w * 0.78f, h, h * 0.95f, dark, lerp(Color(0xFFFFC6A8), ui.accent, 0.3f))
                drawSparkle(Offset(w * 0.46f, h * 0.25f), 6.dp.toPx(), moon.copy(alpha = 0.8f))
            }
            AppStyle.FAIRY_TALE -> {
                drawMoon(Offset(w * 0.80f, h * 0.42f), h * 0.24f, moon)
                // Звезда на ниточке.
                drawLine(moon.copy(alpha = 0.5f), Offset(w * 0.64f, 0f), Offset(w * 0.64f, h * 0.5f), 1.dp.toPx())
                drawSparkle(Offset(w * 0.64f, h * 0.58f), 8.dp.toPx(), moon)
                drawSparkle(Offset(w * 0.16f, h * 0.3f), 5.dp.toPx(), moon.copy(alpha = 0.7f))
            }
            else -> {
                // Волна-край и кот, выглядывающий из-за неё.
                val edge = h * 0.82f
                val wave = Path().apply {
                    moveTo(0f, edge + h * 0.08f)
                    cubicTo(w * 0.3f, edge - h * 0.06f, w * 0.6f, edge + h * 0.14f, w, edge - h * 0.02f)
                    lineTo(w, h); lineTo(0f, h); close()
                }
                drawSparkle(Offset(w * 0.12f, h * 0.45f), 6.dp.toPx(), moon.copy(alpha = 0.8f))
                drawSparkle(Offset(w * 0.9f, h * 0.3f), 5.dp.toPx(), moon.copy(alpha = 0.7f))
                drawPeekingCat(w * 0.62f, edge + h * 0.02f, h * 0.9f, dark, moon.copy(alpha = 0.75f))
                drawPath(wave, t.surface)
                if (style == AppStyle.KITTY) drawPaw(Offset(w * 0.3f, edge + h * 0.08f), 6.dp.toPx(), moon.copy(alpha = 0.6f))
            }
        }
    }
}

/** Небольшой значок вместо отсутствующей обложки: луна, кот, звезда или облако. */
internal fun DrawScope.drawNightGlyph(seed: Long, color: Color) {
    val w = size.width
    val h = size.height
    val c = Offset(w / 2, h / 2)
    when ((abs(seed) % 4).toInt()) {
        0 -> drawMoon(Offset(w * 0.46f, h * 0.5f), w * 0.24f, color, glow = 0f)
        1 -> drawPeekingCat(w / 2, h * 0.86f, w * 0.7f, color, color.copy(alpha = 0f))
        2 -> drawSparkle(c, w * 0.28f, color)
        else -> drawCloud(Offset(w * 0.52f, h * 0.55f), w * 0.72f, color)
    }
}

/** Псевдо-волна трека: столбики одинаковые для одного трека, сыгранная часть ярче, качаются под музыку. */
@Composable
fun NightWaveBars(seed: Long, progress: Float, playing: Boolean, modifier: Modifier, color: Color, bars: Int = 28) {
    val ui = LocalUi.current
    val level = rememberAudioLevel(playing && ui.animations && !ui.saving)
    val heights = remember(seed) {
        val rnd = java.util.Random(seed)
        List(bars) { i ->
            val env = sin(PI * (i + 0.5) / bars).toFloat()
            (0.15f + 0.85f * env * (0.35f + rnd.nextFloat() * 0.65f)).coerceIn(0.12f, 1f)
        }
    }
    Canvas(modifier.graphicsLayer()) {
        val gap = size.width / bars
        val bw = gap * 0.42f
        val lv = level.floatValue
        heights.forEachIndexed { i, hh ->
            val x = gap * i + gap / 2
            val wob = 1f + lv * 0.35f * cos(i * 0.9f + lv * 3f)
            val bh = (size.height * hh * wob).coerceIn(bw, size.height)
            val played = (i + 0.5f) / bars <= progress
            drawRoundRect(
                color.copy(alpha = if (played) 0.9f else 0.32f),
                Offset(x - bw / 2, size.height - bh), Size(bw, bh), CornerRadius(bw / 2),
            )
        }
    }
}
