package com.glow.player.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.glow.player.data.Track
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Перламутровые цвета голограммы. */
val HOLO_COLORS = listOf(Color(0xFFFF9AD5), Color(0xFFA8C0FF), Color(0xFF8FFFF0), Color(0xFFFFF6A8))

/** Природные цвета: мох, глина, песок, шалфей. */
val ORGANIC_COLORS = listOf(Color(0xFF7F9A6A), Color(0xFFC98B6B), Color(0xFFE8DCC4), Color(0xFFA8B89A))

// =====================================================================
// Holographic
// =====================================================================

/**
 * Обложка в голографической рамке: рамка переливается по кругу и при наклоне телефона,
 * по картинке проходит радужный блик.
 */
@Composable
fun HoloCover(track: Track?, bitmap: ImageBitmap?, tilt: State<Offset>, animate: Boolean, modifier: Modifier, imageModifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "holo")
    val spin by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "holoSpin")
    val outer = RoundedCornerShape(34.dp)
    val inner = RoundedCornerShape(31.dp)
    Box(modifier.shadow(40.dp, outer, ambientColor = HOLO_COLORS[1], spotColor = HOLO_COLORS[0])) {
        // Рамка: вращающийся перламутр.
        Canvas(Modifier.matchParentSize().clip(outer)) {
            val r = (if (animate) spin else 0f) + tilt.value.x * 60f
            rotate(r) {
                drawCircle(Brush.sweepGradient(HOLO_COLORS + HOLO_COLORS.first()), radius = size.maxDimension)
            }
        }
        Box(Modifier.matchParentSize().padding(3.dp)) {
            CoverArt(track, Modifier.matchParentSize(), inner, bitmap = bitmap, imageModifier = imageModifier)
            // Радужный блик, который «едет» при наклоне.
            Canvas(Modifier.matchParentSize().clip(inner)) {
                val shift = tilt.value.x * size.width * 0.4f + tilt.value.y * size.height * 0.2f
                drawRect(
                    Brush.linearGradient(
                        0.30f to Color.Transparent,
                        0.42f to HOLO_COLORS[0].copy(alpha = 0.28f),
                        0.50f to HOLO_COLORS[2].copy(alpha = 0.28f),
                        0.58f to HOLO_COLORS[3].copy(alpha = 0.22f),
                        0.70f to Color.Transparent,
                        start = Offset(-size.width * 0.2f + shift, 0f),
                        end = Offset(size.width * 1.2f + shift, size.height),
                    )
                )
            }
        }
    }
}

/** Кнопка «Играть» с голографическим кольцом. */
@Composable
fun HoloPlayButton(playing: Boolean, onClick: () -> Unit, pulse: () -> Float, content: @Composable BoxScope.() -> Unit) {
    val transition = rememberInfiniteTransition(label = "holoBtn")
    val spin by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "btnSpin")
    Box(
        Modifier
            .size(76.dp)
            .graphicsLayer {
                val s = 1f + 0.05f * pulse()
                scaleX = s; scaleY = s
            }
            .shadow(22.dp, CircleShape, ambientColor = HOLO_COLORS[0], spotColor = HOLO_COLORS[1])
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            rotate(if (playing) spin else 0f) {
                drawCircle(Brush.sweepGradient(HOLO_COLORS + HOLO_COLORS.first()))
            }
            drawCircle(Color(0xFF110F22), radius = size.minDimension / 2 - 2.5.dp.toPx())
        }
        content()
    }
}

/** Радужная кисть для прогресса и текста. */
val holoBrush: Brush get() = Brush.horizontalGradient(HOLO_COLORS.take(3))

// =====================================================================
// Organic
// =====================================================================

/** Мягкая «живая» форма: круг, по краю которого бегут медленные волны. */
class BlobShape(private val phase: Float, private val amount: Float = 0.07f) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path()
        val cx = size.width / 2
        val cy = size.height / 2
        val r = min(size.width, size.height) / 2 * (1f - amount)
        val n = 90
        for (i in 0..n) {
            val a = (i.toFloat() / n) * 2f * PI.toFloat()
            val k = 1f + amount * (0.6f * sin(3f * a + phase) + 0.4f * sin(5f * a - phase * 1.3f))
            val x = cx + cos(a) * r * k
            val y = cy + sin(a) * r * k
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }
}

/** Обложка-«капля», которая медленно перетекает. Форма меняется в слое — без перерисовки экрана. */
@Composable
fun OrganicCover(track: Track?, bitmap: ImageBitmap?, animate: Boolean, modifier: Modifier, imageModifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "blob")
    val phase by transition.animateFloat(0f, 2f * PI.toFloat(), infiniteRepeatable(tween(12000, easing = LinearEasing)), label = "blobPhase")
    Box(
        modifier.graphicsLayer {
            shape = BlobShape(if (animate) phase else 0.8f)
            clip = true
            shadowElevation = 24.dp.toPx()
        }
    ) {
        CoverArt(track, Modifier.matchParentSize(), RectangleShape, bitmap = bitmap, imageModifier = imageModifier)
    }
}

@Composable
fun OrganicPlayButton(onClick: () -> Unit, animate: Boolean, pulse: () -> Float, content: @Composable BoxScope.() -> Unit) {
    val transition = rememberInfiniteTransition(label = "blobBtn")
    val phase by transition.animateFloat(0f, 2f * PI.toFloat(), infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "btnPhase")
    Box(
        Modifier
            .size(86.dp)
            .graphicsLayer {
                shape = BlobShape(if (animate) phase else 0.4f, 0.09f)
                clip = true
                shadowElevation = 16.dp.toPx()
                val s = 1f + 0.05f * pulse()
                scaleX = s; scaleY = s
            }
            .background(ORGANIC_COLORS[2])
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** Прогресс «ручейком»: сыгранная часть — мягкая волна, остальное — прямая линия. */
@Composable
fun OrganicProgress(progress: Float, onSeek: (Float) -> Unit, color: Color, rest: Color, thumb: Color, animate: Boolean) {
    val transition = rememberInfiniteTransition(label = "stream")
    val flow by transition.animateFloat(0f, 2f * PI.toFloat(), infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "flow")
    var drag by remember { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val p = (drag ?: progress).coerceIn(0f, 1f)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(30.dp)
            .pointerInput(Unit) { detectTapGestures { o -> seek((o.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                val snap = ChorusSnap()
                detectHorizontalDragGestures(
                    onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        drag?.let { seek(it) }
                        drag = null
                    },
                    onDragCancel = { drag = null },
                ) { change, _ ->
                    change.consume()
                    drag = snap.at((change.position.x / size.width).coerceIn(0f, 1f), size.width, density)
                }
            }
    ) {
        val y = size.height / 2
        val end = size.width * p
        val amp = 4.dp.toPx()
        val path = Path()
        var x = 0f
        path.moveTo(0f, y)
        while (x <= end) {
            path.lineTo(x, y + amp * sin(x / 10.dp.toPx() + if (animate) flow else 0f))
            x += 2f
        }
        drawLine(rest, Offset(end, y), Offset(size.width, y), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        drawPath(path, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(thumb, 7.dp.toPx(), Offset(end, y + amp * sin(end / 10.dp.toPx() + if (animate) flow else 0f)))
    }
}
