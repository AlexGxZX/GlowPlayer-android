package com.glow.player.ui

import android.content.Context
import android.graphics.RuntimeShader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.glow.player.data.Backdrop
import com.glow.player.data.CoverMotion
import com.glow.player.data.Diag
import com.glow.player.playback.BeatBus
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// =====================================================================
// Время и наклон телефона
// =====================================================================

/** Секунды с момента появления на экране. Читать только в фазе рисования/слоя. */
@Composable
fun rememberSeconds(running: Boolean): MutableFloatState {
    val t = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var last = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (last != 0L) t.floatValue += ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
            }
        }
    }
    return t
}

/** Наклон телефона −1…1 по осям (через гироскоп). Сглаженный, без дрожания. */
@Composable
fun rememberTilt(enabled: Boolean): State<Offset> {
    val context = LocalContext.current
    val state = remember { mutableStateOf(Offset.Zero) }
    val seen = remember { BooleanArray(1) }
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose { }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (sensor == null) Diag.log("tilt", "на устройстве нет датчика наклона")
        val rot = FloatArray(9)
        val orient = FloatArray(3)
        var base: Offset? = null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (!seen[0]) {
                    seen[0] = true
                    Diag.log("tilt", "датчик наклона работает: ${sensor?.name}")
                }
                SensorManager.getRotationMatrixFromVector(rot, e.values)
                SensorManager.getOrientation(rot, orient)
                val raw = Offset(orient[2], orient[1]) // крен, тангаж
                val b = base ?: raw.also { base = it }
                val target = Offset(
                    ((raw.x - b.x) / 0.45f).coerceIn(-1f, 1f),
                    ((raw.y - b.y) / 0.45f).coerceIn(-1f, 1f),
                )
                val cur = state.value
                state.value = Offset(cur.x + (target.x - cur.x) * 0.15f, cur.y + (target.y - cur.y) * 0.15f)
                // Медленно «забываем» исходное положение, чтобы наклон считался от того, как держишь сейчас.
                base = Offset(b.x + (raw.x - b.x) * 0.004f, b.y + (raw.y - b.y) * 0.004f)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (sensor != null) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm.unregisterListener(listener) }
    }
    // Если датчик молчит или его нет, эффект всё равно виден: медленное покачивание.
    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        val start = withFrameNanos { it }
        var logged = false
        while (isActive) {
            withFrameNanos { now ->
                val sec = (now - start) / 1e9f
                if (!seen[0] && sec > 2f) {
                    if (!logged) {
                        Diag.log("tilt", "датчик не прислал данных за 2 с, включено покачивание")
                        logged = true
                    }
                    state.value = Offset(sin(sec * 0.7f) * 0.45f, cos(sec * 0.5f) * 0.3f)
                }
            }
        }
    }
    return state
}

// =====================================================================
// Живая обложка
// =====================================================================

/**
 * Движение обложки по выбранному режиму. [pulse] — вспышка бита 0…1, [tilt] — наклон телефона.
 * Всё считается в graphicsLayer: экран не перекомпоновывается, только сдвигается слой.
 */
@Composable
fun Modifier.coverMotion(motion: CoverMotion, playing: Boolean, animations: Boolean, pulse: () -> Float, tilt: State<Offset>): Modifier {
    val transition = rememberInfiniteTransition(label = "coverMotion")
    val breathe by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(4200), RepeatMode.Reverse), label = "breathe")
    val px = with(LocalDensity.current) { 14.dp.toPx() }
    val live = animations && playing
    return this.graphicsLayer {
        when (motion) {
            CoverMotion.NONE, CoverMotion.KEN_BURNS -> Unit
            CoverMotion.BREATHE -> {
                val s = if (live) 1f + 0.035f * breathe else 1f
                scaleX = s; scaleY = s
            }
            CoverMotion.PARALLAX -> {
                val t = tilt.value
                translationX = t.x * px
                translationY = t.y * px
                rotationY = -t.x * 6f
                rotationX = t.y * 6f
                cameraDistance = 12f * density
            }
            CoverMotion.BEAT -> {
                val s = 1f + 0.05f * pulse()
                scaleX = s; scaleY = s
            }
        }
    }
}

/** Наезд и панорама по картинке внутри обложки («Ken Burns»). */
@Composable
fun Modifier.kenBurns(enabled: Boolean): Modifier {
    if (!enabled) return this
    val transition = rememberInfiniteTransition(label = "kenBurns")
    val k by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Reverse), label = "kb")
    return this.graphicsLayer {
        val s = 1.12f + 0.10f * k
        scaleX = s; scaleY = s
        translationX = (k - 0.5f) * size.width * 0.08f
        translationY = (0.5f - k) * size.height * 0.05f
    }
}

// =====================================================================
// Анимированный фон
// =====================================================================

/**
 * Отдельный визуальный слой позади плеера. [engine] даёт бас и спектр, чтобы фон реагировал на музыку.
 */
@Composable
fun AnimatedBackdrop(
    kind: Backdrop,
    colors: List<Color>,
    bg: Color,
    bitmap: ImageBitmap?,
    engine: BeatEngine,
    strength: Float,
    running: Boolean,
    modifier: Modifier = Modifier.fillMaxSize(),
) {
    val time = rememberSeconds(running)
    val c0 = colors.getOrElse(0) { Color(0xFF7C5CFF) }
    val c1 = colors.getOrElse(1) { c0.shiftHue(35f) }
    val c2 = colors.getOrElse(2) { c0.shiftHue(-40f) }
    when (kind) {
        Backdrop.GLOW -> AmbientBackdrop(c0, strength, modifier)

        Backdrop.BLUR_COVER -> {
            if (bitmap != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Image(
                    bitmap, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = modifier
                        .graphicsLayer {
                            val s = 1.25f + 0.04f * engine.pulse.floatValue
                            scaleX = s; scaleY = s
                            alpha = 0.55f
                        }
                        .blur(60.dp, BlurredEdgeTreatment.Rectangle),
                )
                Canvas(modifier) { drawRect(Brush.verticalGradient(listOf(bg.copy(alpha = 0.35f), bg.copy(alpha = 0.85f)))) }
            } else {
                AmbientBackdrop(c0, 1f, modifier)
            }
        }

        Backdrop.GRADIENT -> Canvas(modifier) {
            val t = time.floatValue
            val w = size.width
            val h = size.height
            val b = engine.bass
            fun blob(c: Color, ax: Float, ay: Float, sp: Float, ph: Float, r: Float) {
                val cx = w * (0.5f + ax * sin(t * sp + ph))
                val cy = h * (0.45f + ay * cos(t * sp * 0.8f + ph))
                val rr = r * (1f + 0.12f * b)
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.55f * strength), c.copy(alpha = 0f)), Offset(cx, cy), rr), rr, Offset(cx, cy))
            }
            blob(c0, 0.35f, 0.25f, 0.21f, 0f, w * 0.95f)
            blob(c1, 0.30f, 0.30f, 0.17f, 2.1f, w * 0.85f)
            blob(c2, 0.40f, 0.20f, 0.13f, 4.2f, w * 0.80f)
        }

        Backdrop.LIGHTS -> Canvas(modifier) {
            val t = time.floatValue
            val w = size.width
            val h = size.height
            for (i in 0 until 9) {
                val seed = i * 1.618f
                val cx = w * (0.5f + 0.45f * sin(t * (0.05f + i * 0.011f) + seed * 3f))
                val cy = h * (0.5f + 0.45f * cos(t * (0.04f + i * 0.009f) + seed * 5f))
                val tw = 0.5f + 0.5f * sin(t * (0.6f + i * 0.13f) + seed)
                val r = w * (0.10f + 0.06f * ((i * 37) % 5) / 4f) * (1f + 0.25f * engine.pulse.floatValue)
                val c = listOf(c0, c1, c2)[i % 3]
                drawCircle(
                    Brush.radialGradient(listOf(c.copy(alpha = (0.25f + 0.45f * tw) * strength), c.copy(alpha = 0f)), Offset(cx, cy), r),
                    r, Offset(cx, cy),
                )
            }
        }

        Backdrop.WAVES -> {
            if (Build.VERSION.SDK_INT >= 33) {
                ShaderWaves(c0, c1, bg, time, engine, strength, modifier)
            } else {
                Canvas(modifier) {
                    val t = time.floatValue
                    val b = engine.bass
                    listOf(c0 to 0.62f, c1 to 0.72f, c2 to 0.82f).forEachIndexed { k, (c, base) ->
                        val path = Path()
                        val amp = size.height * (0.035f + 0.05f * b) * (1f + k * 0.3f)
                        path.moveTo(0f, size.height)
                        var x = 0f
                        val step = size.width / 48f
                        while (x <= size.width + step) {
                            val y = size.height * base + amp * sin(x / size.width * 2f * PI.toFloat() * (1.2f + k * 0.4f) + t * (0.6f + k * 0.25f))
                            path.lineTo(x, y)
                            x += step
                        }
                        path.lineTo(size.width, size.height)
                        path.close()
                        drawPath(path, Brush.verticalGradient(listOf(c.copy(alpha = 0.45f * strength), c.copy(alpha = 0.05f))))
                    }
                }
            }
        }

        Backdrop.PARTICLES -> Canvas(modifier) {
            val t = time.floatValue
            val w = size.width
            val h = size.height
            val lvl = engine.level.floatValue
            for (i in 0 until 46) {
                val seed = (i * 7919) % 1000 / 1000f
                val speed = 0.012f + seed * 0.02f
                val x = w * ((seed * 13.7f + 0.04f * sin(t * 0.5f + i)) % 1f)
                val y = h * (1f - ((t * speed + seed * 3.1f) % 1f))
                val r = (1.5f + seed * 3.5f) * density * (1f + 0.8f * lvl)
                val c = listOf(c0, c1, c2)[i % 3]
                drawCircle(c.copy(alpha = (0.25f + 0.5f * lvl) * strength), r * 2.6f, Offset(x, y), alpha = 0.35f)
                drawCircle(c.copy(alpha = (0.6f + 0.4f * lvl) * strength), r, Offset(x, y))
            }
        }
    }
}

private const val WAVES_SRC = """
uniform float2 resolution;
uniform float time;
uniform float bass;
uniform float strength;
layout(color) uniform half4 colorA;
layout(color) uniform half4 colorB;
layout(color) uniform half4 background;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / resolution;
    float amp = 0.035 + 0.06 * bass;
    half4 col = background;
    for (int i = 0; i < 4; i++) {
        float fi = float(i);
        float freq = 1.4 + fi * 0.55;
        float speed = 0.35 + fi * 0.18;
        float base = 0.52 + fi * 0.11;
        float y = base
            + amp * sin(uv.x * 6.2831 * freq + time * speed + fi * 1.7)
            + amp * 0.5 * sin(uv.x * 6.2831 * freq * 2.1 - time * speed * 1.3);
        float edge = smoothstep(y - 0.004, y + 0.03, uv.y);
        half4 c = mix(colorA, colorB, half(fi / 3.0));
        float glowLine = exp(-abs(uv.y - y) * 90.0) * 0.6;
        col = mix(col, c, half(edge * 0.32 * strength));
        col += c * half(glowLine * strength);
    }
    return half4(col.rgb, 1.0);
}
"""

/** Жидкие волны шейдером (Android 13+): плавно на любом экране, качаются от баса. */
@RequiresApi(33)
@Composable
private fun ShaderWaves(a: Color, b: Color, bg: Color, time: MutableFloatState, engine: BeatEngine, strength: Float, modifier: Modifier) {
    val shader = remember { RuntimeShader(WAVES_SRC) }
    val brush = remember(shader) { ShaderBrush(shader) }
    Canvas(modifier) {
        shader.setFloatUniform("resolution", size.width, size.height)
        shader.setFloatUniform("time", time.floatValue)
        shader.setFloatUniform("bass", engine.bass)
        shader.setFloatUniform("strength", strength.coerceIn(0f, 1.5f))
        shader.setColorUniform("colorA", a.toArgb())
        shader.setColorUniform("colorB", b.toArgb())
        shader.setColorUniform("background", bg.toArgb())
        drawRect(brush)
    }
}

// =====================================================================
// Круговой визуализатор
// =====================================================================

/**
 * Круговой спектр вокруг центра: 64 луча (32 полосы, отражённые зеркально),
 * длина — от громкости полосы, цвета — переливом по палитре.
 */
@Composable
fun CircularSpectrum(engine: BeatEngine, colors: List<Color>, innerFraction: Float, modifier: Modifier) {
    Canvas(modifier) {
        engine.frame.longValue // перерисовка каждый кадр
        val bands = BeatBus.BANDS
        val rays = bands * 2
        val cx = size.width / 2
        val cy = size.height / 2
        val inner = size.minDimension * innerFraction / 2
        val maxLen = size.minDimension * 0.22f
        val stroke = (2f * PI.toFloat() * inner / rays) * 0.55f
        val pulse = engine.pulse.floatValue
        for (i in 0 until rays) {
            val band = if (i < bands) i else rays - 1 - i
            val v = engine.spectrum[band]
            val ang = (i.toFloat() / rays) * 2f * PI.toFloat() - PI.toFloat() / 2
            val len = maxLen * (0.06f + 0.94f * v) * (1f + 0.25f * pulse)
            val r0 = inner + 6f
            val start = Offset(cx + cos(ang) * r0, cy + sin(ang) * r0)
            val end = Offset(cx + cos(ang) * (r0 + len), cy + sin(ang) * (r0 + len))
            val c = lerpPalette(colors, i.toFloat() / rays)
            drawLine(c.copy(alpha = 0.25f), start, end, strokeWidth = stroke * 2.2f, cap = StrokeCap.Round)
            drawLine(c, start, end, strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }
}

/** Цвет по кругу палитры, плавно между соседними. */
fun lerpPalette(colors: List<Color>, t: Float): Color {
    if (colors.isEmpty()) return Color.White
    if (colors.size == 1) return colors[0]
    val x = (t.coerceIn(0f, 1f)) * colors.size
    val i = x.toInt() % colors.size
    val j = (i + 1) % colors.size
    return androidx.compose.ui.graphics.lerp(colors[i], colors[j], x - x.toInt())
}

/**
 * Движение обложки из настроек «Плеер и эффекты» — одинаково для всех стилей:
 * параллакс, дыхание, пульс на басах. Наклон и пульс считаются здесь же.
 */
@Composable
fun Modifier.styleCoverMotion(playing: Boolean): Modifier {
    val ui = LocalUi.current
    val engine = rememberBeatEngine(true, playing, if (ui.particles) ui.particleIntensity else 0f, ui.particleSyncMs)
    val tilt = rememberTilt((ui.layout.motion == CoverMotion.PARALLAX) && ui.animations)
    return coverMotion(ui.layout.motion, playing, ui.animations, { engine.pulse.floatValue }, tilt)
}
