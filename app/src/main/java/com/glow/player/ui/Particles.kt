package com.glow.player.ui

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import com.glow.player.data.AppStyle
import com.glow.player.data.ParticleShape
import com.glow.player.playback.BeatBus
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Движок «партиклы в бит». Каждый кадр читает анализ звука из [BeatBus]
 * с задержкой [syncMs] (звук обрабатывается раньше, чем звучит), выпускает частицы
 * на ударах и считает [pulse] — им пульсируют обложка и свечение.
 *
 * Частицы хранятся в простых массивах и рисуются одним Canvas: никаких объектов
 * на кадр, поэтому даже 150 частиц не грузят телефон.
 */
class BeatEngine(private val capacity: Int, private val upward: Boolean) {
    private val x = FloatArray(capacity)
    private val y = FloatArray(capacity)
    private val vx = FloatArray(capacity)
    private val vy = FloatArray(capacity)
    private val life = FloatArray(capacity)
    private val maxLife = FloatArray(capacity)
    private val radius = FloatArray(capacity)
    private val spin = FloatArray(capacity)
    /** Случайное число на частицу: форма в режиме «вперемешку» и цвет конфетти. */
    private val kind = IntArray(capacity)
    private var count = 0
    private val path = Path()

    /** Меняется каждый кадр — Canvas перерисовывается, но экран не перекомпоновывается. */
    val frame: MutableLongState = mutableLongStateOf(0L)

    /** 0…1, вспышка на ударе с плавным затуханием. */
    val pulse: MutableFloatState = mutableFloatStateOf(0f)

    /** Плавный уровень громкости 0…1. */
    val level: MutableFloatState = mutableFloatStateOf(0f)

    /** Сглаженный спектр 0…1 по полосам — для визуализатора и волн. Читать в фазе рисования. */
    val spectrum = FloatArray(BeatBus.BANDS)

    /** Сглаженный бас 0…1. */
    var bass = 0f
        private set

    var size: Size = Size.Zero
    var originFraction = Offset(0.5f, 0.5f)
    var spawnRadiusFraction = 0.42f
    /** Точка вылета в пикселях (если задана) — например, центр обложки в мини-плеере. */
    var origin: ((Size) -> Offset)? = null

    private val sample = BeatBus.Sample()
    /** Сила реакции на музыку из настроек (0..2). */
    var react = 1f
    private var lastRead = 0L
    private var ambientCarry = 0f

    fun step(frameNanos: Long, dtSec: Float, syncMs: Int, intensity: Float, active: Boolean) {
        val target = frameNanos - syncMs * 1_000_000L
        if (lastRead == 0L || lastRead > target) lastRead = target - 50_000_000L
        if (active) BeatBus.read(lastRead, target, sample) else sample.beat = 0f
        lastRead = target

        val fresh = active && sample.fresh
        for (b in spectrum.indices) {
            val target = if (fresh) sample.spectrum[b] else 0f
            spectrum[b] = if (target > spectrum[b]) spectrum[b] + (target - spectrum[b]) * 0.55f else spectrum[b] * 0.86f + target * 0.14f
        }
        bass = if (fresh) bass + (sample.bass * react - bass) * 0.35f else bass * 0.9f
        val lvlTarget = if (fresh) sample.level else level.floatValue * 0.92f
        level.floatValue += (lvlTarget - level.floatValue) * 0.25f
        pulse.floatValue = max(pulse.floatValue * 0.88f, (sample.beat * react).coerceAtMost(1.5f))

        if (size.width > 0f && active && intensity > 0f) {
            if (sample.beat > 0f) spawn((6 + 22 * sample.beat * intensity).toInt(), burst = true, strength = sample.beat)
            ambientCarry += level.floatValue * intensity * 18f * dtSec
            while (ambientCarry >= 1f) {
                spawn(1, burst = false, strength = 0.3f)
                ambientCarry -= 1f
            }
        }

        var i = 0
        val drag = 1f - 1.6f * dtSec
        while (i < count) {
            life[i] -= dtSec
            if (life[i] <= 0f) {
                removeAt(i)
                continue
            }
            x[i] += vx[i] * dtSec
            y[i] += vy[i] * dtSec
            vx[i] *= drag
            vy[i] *= drag
            if (upward) vy[i] -= 30f * dtSec
            spin[i] += dtSec * 90f
            i++
        }
        frame.longValue = frameNanos
    }

    private fun spawn(n: Int, burst: Boolean, strength: Float) {
        val minDim = size.minDimension
        val o = origin?.invoke(size)
        val cx = o?.x ?: (size.width * originFraction.x)
        val cy = o?.y ?: (size.height * originFraction.y)
        val r0 = minDim * spawnRadiusFraction
        repeat(n) {
            if (count >= capacity) return
            val a = Random.nextFloat() * 2f * PI.toFloat()
            val speed = if (burst) (minDim * (0.6f + Random.nextFloat() * 0.9f) * (0.6f + strength)) else minDim * (0.12f + Random.nextFloat() * 0.2f)
            val k = count
            x[k] = cx + cos(a) * r0
            y[k] = cy + sin(a) * r0
            vx[k] = cos(a) * speed
            vy[k] = sin(a) * speed * if (upward) 0.5f else 1f
            maxLife[k] = if (burst) 0.7f + Random.nextFloat() * 0.6f else 1.4f + Random.nextFloat() * 1.2f
            life[k] = maxLife[k]
            radius[k] = minDim * (if (burst) 0.008f + Random.nextFloat() * 0.014f else 0.005f + Random.nextFloat() * 0.008f)
            spin[k] = Random.nextFloat() * 360f
            kind[k] = Random.nextInt(1 shl 16)
            count++
        }
    }

    private fun removeAt(i: Int) {
        val last = count - 1
        x[i] = x[last]; y[i] = y[last]; vx[i] = vx[last]; vy[i] = vy[last]
        life[i] = life[last]; maxLife[i] = maxLife[last]; radius[i] = radius[last]; spin[i] = spin[last]
        kind[i] = kind[last]
        count--
    }

    fun draw(scope: DrawScope, color: Color, style: AppStyle, shape: ParticleShape = ParticleShape.AUTO) = with(scope) {
        val base = if (shape == ParticleShape.AUTO) autoShape(style) else shape
        for (i in 0 until count) {
            val t = (life[i] / maxLife[i]).coerceIn(0f, 1f)
            val a = t * t
            val c = Offset(x[i], y[i])
            val r = radius[i] * (0.6f + 0.4f * t)
            val s = if (base == ParticleShape.MIX) MIXABLE[kind[i] % MIXABLE.size] else base
            drawShape(s, i, c, r, a, color, style)
        }
    }

    // 1.7: форма частиц по характеру стиля (Character.kt); свой выбор в настройках важнее.
    private fun autoShape(style: AppStyle): ParticleShape = characterFor(style).particles

    private fun DrawScope.drawShape(shape: ParticleShape, i: Int, c: Offset, r: Float, a: Float, color: Color, style: AppStyle) {
        when (shape) {
            ParticleShape.SQUARE -> rotate(spin[i], c) {
                drawRect(color.copy(alpha = a), Offset(c.x - r, c.y - r), Size(r * 2, r * 2))
            }
            ParticleShape.BUBBLE -> {
                drawCircle(color.copy(alpha = a * 0.3f), r * 1.4f, c)
                drawCircle(Color.White.copy(alpha = a * 0.55f), r * 1.6f, c, style = Stroke(width = r * 0.3f))
                drawCircle(Color.White.copy(alpha = a * 0.7f), r * 0.35f, Offset(c.x - r * 0.6f, c.y - r * 0.6f))
            }
            ParticleShape.RING -> {
                val grow = 1f + (1f - a) * 1.2f
                drawCircle(color.copy(alpha = a * 0.9f), r * 1.5f * grow, c, style = Stroke(width = r * 0.4f))
            }
            ParticleShape.SPARK -> {
                // Хвост направлен против движения — летит как искра.
                val tail = Offset(c.x - vx[i] * 0.05f, c.y - vy[i] * 0.05f)
                drawLine(color.copy(alpha = a * 0.35f), tail, c, strokeWidth = r * 1.6f, cap = StrokeCap.Round)
                drawLine(Color.White.copy(alpha = a * 0.9f), tail, c, strokeWidth = r * 0.5f, cap = StrokeCap.Round)
            }
            ParticleShape.STAR -> {
                drawCircle(color.copy(alpha = a * 0.18f), r * 2.6f, c)
                rotate(spin[i], c) { drawPath(star(c, r * 1.7f, r * 0.7f, 5), color.copy(alpha = a)) }
            }
            ParticleShape.HEART -> rotate(sin(spin[i] / 40f) * 18f, c) {
                drawPath(heart(c, r * 1.6f), color.copy(alpha = a))
            }
            ParticleShape.NOTE -> rotate(sin(spin[i] / 50f) * 14f, c) { note(c, r * 1.5f, color.copy(alpha = a)) }
            ParticleShape.TRIANGLE -> rotate(spin[i], c) {
                drawPath(star(c, r * 1.6f, r * 1.6f * 0.5f, 3, polygon = true), color.copy(alpha = a))
            }
            ParticleShape.SNOW -> rotate(spin[i] * 0.4f, c) {
                val col = (if (style == AppStyle.LIGHT) color else Color.White).copy(alpha = a * 0.9f)
                for (k in 0 until 3) {
                    val ang = k * PI.toFloat() / 3f
                    val dx = cos(ang) * r * 1.8f
                    val dy = sin(ang) * r * 1.8f
                    drawLine(col, Offset(c.x - dx, c.y - dy), Offset(c.x + dx, c.y + dy), strokeWidth = r * 0.3f, cap = StrokeCap.Round)
                }
                drawCircle(color.copy(alpha = a * 0.25f), r * 2.2f, c)
            }
            ParticleShape.PETAL -> rotate(spin[i] * 0.7f, c) {
                drawOval(color.copy(alpha = a * 0.9f), Offset(c.x - r * 0.7f, c.y - r * 1.6f), Size(r * 1.4f, r * 3.2f))
                drawOval(Color.White.copy(alpha = a * 0.25f), Offset(c.x - r * 0.25f, c.y - r * 1.2f), Size(r * 0.5f, r * 1.6f))
            }
            ParticleShape.CONFETTI -> rotate(spin[i] * 2.2f, c) {
                val col = if (kind[i] % 3 == 0) color else CONFETTI[(kind[i] shr 2) % CONFETTI.size]
                // «Переворот» листочка — ширина пульсирует.
                val w = r * 2.2f * kotlin.math.abs(cos(spin[i] / 25f)).coerceAtLeast(0.15f)
                drawRect(col.copy(alpha = a), Offset(c.x - w / 2f, c.y - r * 0.7f), Size(w, r * 1.4f))
            }
            ParticleShape.GLOW, ParticleShape.AUTO, ParticleShape.MIX -> {
                if (style == AppStyle.LIGHT) {
                    drawCircle(color.copy(alpha = a * 0.8f), r, c)
                } else {
                    drawCircle(color.copy(alpha = a * 0.22f), r * 2.8f, c)
                    drawCircle(color.copy(alpha = a * 0.95f), r, c)
                    drawCircle(Color.White.copy(alpha = a * 0.6f), r * 0.45f, c)
                }
            }
        }
    }

    /** Звезда (или многоугольник при [polygon]) с центром [c]. Path переиспользуется. */
    private fun star(c: Offset, outer: Float, inner: Float, points: Int, polygon: Boolean = false): Path {
        path.reset()
        val n = if (polygon) points else points * 2
        for (k in 0 until n) {
            val rr = if (polygon || k % 2 == 0) outer else inner
            val ang = -PI.toFloat() / 2f + k * 2f * PI.toFloat() / n
            val px = c.x + cos(ang) * rr
            val py = c.y + sin(ang) * rr
            if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        return path
    }

    private fun heart(c: Offset, s: Float): Path {
        path.reset()
        path.moveTo(c.x, c.y + s * 0.9f)
        path.cubicTo(c.x - s * 1.4f, c.y + s * 0.1f, c.x - s * 0.9f, c.y - s * 1.1f, c.x, c.y - s * 0.4f)
        path.cubicTo(c.x + s * 0.9f, c.y - s * 1.1f, c.x + s * 1.4f, c.y + s * 0.1f, c.x, c.y + s * 0.9f)
        path.close()
        return path
    }

    /** Восьмая нота: головка, штиль и флажок. */
    private fun DrawScope.note(c: Offset, s: Float, col: Color) {
        val head = Offset(c.x - s * 0.3f, c.y + s * 0.6f)
        rotate(-20f, head) { drawOval(col, Offset(head.x - s * 0.55f, head.y - s * 0.38f), Size(s * 1.1f, s * 0.76f)) }
        val stemX = head.x + s * 0.45f
        drawLine(col, Offset(stemX, head.y), Offset(stemX, c.y - s * 1.2f), strokeWidth = s * 0.18f)
        path.reset()
        path.moveTo(stemX, c.y - s * 1.2f)
        path.cubicTo(stemX + s * 0.2f, c.y - s * 0.7f, stemX + s * 0.9f, c.y - s * 0.6f, stemX + s * 0.6f, c.y - s * 0.05f)
        drawPath(path, col, style = Stroke(width = s * 0.18f, cap = StrokeCap.Round))
    }

    private companion object {
        val MIXABLE = listOf(
            ParticleShape.GLOW, ParticleShape.SPARK, ParticleShape.STAR, ParticleShape.HEART,
            ParticleShape.NOTE, ParticleShape.SQUARE, ParticleShape.TRIANGLE, ParticleShape.RING,
            ParticleShape.BUBBLE, ParticleShape.SNOW, ParticleShape.PETAL, ParticleShape.CONFETTI,
        )
        val CONFETTI = listOf(
            Color(0xFFFFD166), Color(0xFF06D6A0), Color(0xFFEF476F),
            Color(0xFF4CC9F0), Color(0xFFB388FF), Color.White,
        )
    }
}

/** Создаёт движок и крутит его каждый кадр, пока [active] или пока частицы не догорели. */
@Composable
fun rememberBeatEngine(
    enabled: Boolean,
    playing: Boolean,
    intensity: Float,
    syncMs: Int,
    capacity: Int = 160,
    upward: Boolean = false,
): BeatEngine {
    val engine = remember(capacity, upward) { BeatEngine(capacity, upward) }
    engine.react = LocalUi.current.look.beat
    LaunchedEffect(engine, enabled, playing, intensity, syncMs) {
        if (!enabled) return@LaunchedEffect
        var prev = 0L
        var idleFrames = 0
        while (isActive) {
            withFrameNanos { now ->
                val dt = if (prev == 0L) 0.016f else ((now - prev) / 1e9f).coerceIn(0f, 0.05f)
                prev = now
                engine.step(now, dt, syncMs, intensity, active = playing)
            }
            // На паузе даём частицам догореть, потом перестаём тратить кадры.
            if (!playing) {
                idleFrames++
                if (idleFrames > 120 && engine.pulse.floatValue < 0.01f) break
            } else {
                idleFrames = 0
            }
        }
    }
    return engine
}

/** Слой частиц. Рисует за границами себя — частицы вылетают из-за обложки. */
@Composable
fun ParticleLayer(
    engine: BeatEngine,
    color: Color,
    style: AppStyle,
    modifier: Modifier,
    shape: ParticleShape = LocalUi.current.particleShape,
) {
    Canvas(modifier.graphicsLayer()) {
        engine.size = size
        engine.frame.longValue // подписка на кадры
        engine.draw(this, color, style, shape)
    }
}
