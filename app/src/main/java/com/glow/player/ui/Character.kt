package com.glow.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.glow.player.R
import com.glow.player.data.AppStyle
import com.glow.player.data.ParticleShape
import com.glow.player.data.Track
import kotlin.math.sin

/*
 * 1.7 — характер каждого стиля на Android, по образцу ПК (LOOKS):
 * свой шрифт, своё меню, свои частицы и сцена вместо обложки.
 * Таблица одна, экраны общие: стиль задаёт значения, код их применяет.
 */

/** Вид нижнего меню медиатеки. */
enum class NavKind {
    /** Стеклянная или цветная капсула (как раньше). */
    CAPSULE,
    /** Плотный док: квадратные плитки, подпись только у выбранной. */
    DOCK,
    /** Тонкая линия сверху, выбранная вкладка — точка под подписью. */
    LINE,
    /** Без подложки, выбранная вкладка подчёркнута градиентной чертой. */
    UNDERLINE,
    /** Полоса на всю ширину, без отступов и скруглений. */
    BAR,
}

/** Сцена вместо обложки в плеере — рисуется кодом, цвет из обложки. */
enum class SceneKind { NONE, VINYL, CASSETTE, LAVA, LED }

@androidx.compose.runtime.Immutable
data class StyleCharacter(
    /** Шрифт стиля (ресурс res/font), null — системный. Не перебивает выбор пользователя. */
    val font: Int? = null,
    val nav: NavKind = NavKind.CAPSULE,
    val particles: ParticleShape = ParticleShape.GLOW,
    val scene: SceneKind = SceneKind.NONE,
)

/** Характер каждого из 28 стилей. */
fun characterFor(style: AppStyle): StyleCharacter = when (style) {
    // Классические
    AppStyle.AURA -> StyleCharacter(R.font.unbounded_regular, NavKind.CAPSULE, ParticleShape.GLOW, SceneKind.LAVA)
    AppStyle.DYNAMIC -> StyleCharacter(R.font.pacifico_regular, NavKind.DOCK, ParticleShape.SPARK, SceneKind.VINYL)
    AppStyle.PREMIUM -> StyleCharacter(R.font.cormorant_regular, NavKind.LINE, ParticleShape.STAR, SceneKind.NONE)
    AppStyle.LIGHT -> StyleCharacter(R.font.inter_regular, NavKind.CAPSULE, ParticleShape.SNOW, SceneKind.CASSETTE)
    AppStyle.SWISS -> StyleCharacter(null, NavKind.BAR, ParticleShape.SQUARE, SceneKind.NONE)
    AppStyle.GLASS -> StyleCharacter(null, NavKind.CAPSULE, ParticleShape.BUBBLE, SceneKind.NONE)
    AppStyle.HOLO -> StyleCharacter(R.font.orbitron_medium, NavKind.UNDERLINE, ParticleShape.RING, SceneKind.NONE)
    AppStyle.ORGANIC -> StyleCharacter(R.font.fraunces_regular, NavKind.DOCK, ParticleShape.PETAL, SceneKind.NONE)
    AppStyle.IMMERSIVE -> StyleCharacter(R.font.bebas_regular, NavKind.LINE, ParticleShape.NOTE, SceneKind.NONE)
    AppStyle.MATERIAL_GLASS -> StyleCharacter(null, NavKind.CAPSULE, ParticleShape.BUBBLE, SceneKind.LED)

    // Минимализм
    AppStyle.MONO -> StyleCharacter(R.font.space_mono_regular, NavKind.UNDERLINE, ParticleShape.SQUARE, SceneKind.NONE)
    AppStyle.NORDIC -> StyleCharacter(null, NavKind.LINE, ParticleShape.SNOW, SceneKind.NONE)
    AppStyle.GALLERY -> StyleCharacter(R.font.playfair_regular, NavKind.BAR, ParticleShape.BUBBLE, SceneKind.NONE)
    AppStyle.BRUTALIST -> StyleCharacter(R.font.bungee_regular, NavKind.BAR, ParticleShape.SQUARE, SceneKind.NONE)
    AppStyle.MODULAR -> StyleCharacter(null, NavKind.DOCK, ParticleShape.TRIANGLE, SceneKind.NONE)
    AppStyle.CHAMPAGNE -> StyleCharacter(R.font.playfair_regular, NavKind.LINE, ParticleShape.CONFETTI, SceneKind.NONE)
    AppStyle.AERO -> StyleCharacter(null, NavKind.CAPSULE, ParticleShape.RING, SceneKind.NONE)
    AppStyle.DOT_MATRIX -> StyleCharacter(R.font.press_start_regular, NavKind.BAR, ParticleShape.SQUARE, SceneKind.LED)

    // Material 3
    AppStyle.MATERIAL_YOU -> StyleCharacter(null, NavKind.CAPSULE, ParticleShape.GLOW, SceneKind.NONE)
    AppStyle.EXPRESSIVE -> StyleCharacter(R.font.caveat_medium, NavKind.DOCK, ParticleShape.HEART, SceneKind.NONE)
    AppStyle.TONAL_CARDS -> StyleCharacter(R.font.inter_regular, NavKind.DOCK, ParticleShape.BUBBLE, SceneKind.NONE)
    AppStyle.MONET_LIGHT -> StyleCharacter(null, NavKind.CAPSULE, ParticleShape.PETAL, SceneKind.NONE)
    AppStyle.AMOLED_YOU -> StyleCharacter(null, NavKind.LINE, ParticleShape.STAR, SceneKind.NONE)
    AppStyle.WAVY -> StyleCharacter(null, NavKind.UNDERLINE, ParticleShape.BUBBLE, SceneKind.NONE)

    // Ночь
    AppStyle.MOON_CAT -> StyleCharacter(null, NavKind.CAPSULE, ParticleShape.STAR, SceneKind.NONE)
    AppStyle.FAIRY_TALE -> StyleCharacter(R.font.cormorant_regular, NavKind.LINE, ParticleShape.SPARK, SceneKind.NONE)
    AppStyle.KITTY -> StyleCharacter(R.font.caveat_medium, NavKind.DOCK, ParticleShape.HEART, SceneKind.NONE)
    AppStyle.NIGHT_CASTLE -> StyleCharacter(R.font.bebas_regular, NavKind.LINE, ParticleShape.RING, SceneKind.NONE)
}

/** Шрифт стиля, если он задан. Вызывать в композиции. */
@Composable
fun rememberStyleFont(res: Int?): FontFamily? {
    if (res == null) return null
    val font = Font(res)
    return remember(res) { FontFamily(font) }
}

/** Сцена вместо обложки: обложка становится частью картинки (пластинка, кассета, свет, лава, точки). */
@Composable
fun SceneCover(
    scene: SceneKind,
    track: Track?,
    bitmap: ImageBitmap?,
    colors: List<Color>,
    accent: Color,
    playing: Boolean,
    animate: Boolean,
    modifier: Modifier,
) {
    val secs = rememberSeconds(animate && playing)
    Box(modifier, contentAlignment = Alignment.Center) {
        when (scene) {
            SceneKind.NONE -> CoverArt(track, Modifier.matchParentSize(), RoundedCornerShape(28.dp), bitmap = bitmap)

            SceneKind.VINYL -> {
                Canvas(Modifier.matchParentSize()) {
                    val r = size.minDimension / 2f
                    drawCircle(Color(0xFF0D0D10), radius = r)
                    for (k in 0 until 9) {
                        drawCircle(Color.White.copy(alpha = 0.06f), radius = r * (0.6f + k * 0.04f), style = Stroke(1.dp.toPx()))
                    }
                    drawCircle(accent.copy(alpha = 0.7f), radius = r * 0.98f, style = Stroke(2.dp.toPx()))
                }
                Box(Modifier.fillMaxSize(0.56f).graphicsLayer { rotationZ = secs.floatValue * 36f }) {
                    CoverArt(track, Modifier.matchParentSize(), CircleShape, bitmap = bitmap)
                }
            }

            SceneKind.CASSETTE -> {
                Canvas(Modifier.matchParentSize()) {
                    val w = size.width
                    val h = size.height
                    val body = Color(0xFF1B1C22)
                    drawRoundRect(body, cornerRadius = CornerRadius(w * 0.05f))
                    drawRoundRect(
                        Color(0xFFEDE8DC),
                        topLeft = Offset(w * 0.14f, h * 0.08f),
                        size = androidx.compose.ui.geometry.Size(w * 0.72f, h * 0.42f),
                        cornerRadius = CornerRadius(w * 0.02f),
                    )
                    // Окошко с лентой и две катушки.
                    drawRoundRect(Color(0xFF0A0A0C), topLeft = Offset(w * 0.2f, h * 0.62f), size = androidx.compose.ui.geometry.Size(w * 0.6f, h * 0.24f), cornerRadius = CornerRadius(w * 0.03f))
                    val angle = secs.floatValue * 90f
                    for (cx in listOf(w * 0.32f, w * 0.68f)) {
                        val c = Offset(cx, h * 0.74f)
                        drawCircle(Color(0xFF2A2A30), radius = w * 0.14f, center = c)
                        rotate(angle, c) {
                            for (s in 0 until 3) {
                                val a = s * 120f * 0.017453292f
                                drawLine(
                                    Color(0xFFE8E2D2),
                                    start = c,
                                    end = Offset(c.x + kotlin.math.cos(a) * w * 0.1f, c.y + kotlin.math.sin(a) * w * 0.1f),
                                    strokeWidth = 2.dp.toPx(),
                                )
                            }
                        }
                    }
                }
                Column(Modifier.matchParentSize()) {
                    Spacer(Modifier.weight(0.08f))
                    Row(Modifier.fillMaxWidth().weight(0.42f)) {
                        Spacer(Modifier.weight(0.14f))
                        Box(Modifier.weight(0.72f).fillMaxHeight()) {
                            CoverArt(track, Modifier.matchParentSize(), RoundedCornerShape(4.dp), bitmap = bitmap)
                        }
                        Spacer(Modifier.weight(0.14f))
                    }
                    Spacer(Modifier.weight(0.5f))
                }
            }

            SceneKind.LAVA -> {
                Canvas(Modifier.matchParentSize()) {
                    val t = secs.floatValue
                    val cols = colors.ifEmpty { listOf(accent) }
                    for (i in 0 until 4) {
                        val c = cols[i % cols.size]
                        val cx = size.width * (0.5f + 0.3f * sin(t * 0.37f + i * 1.9f))
                        val cy = size.height * (0.5f + 0.3f * sin(t * 0.29f + i * 2.7f + 1f))
                        val rad = size.minDimension * (0.42f + 0.08f * sin(t * 0.5f + i))
                        drawCircle(
                            brush = Brush.radialGradient(listOf(c.copy(alpha = 0.85f), Color.Transparent), center = Offset(cx, cy), radius = rad),
                            radius = rad,
                            center = Offset(cx, cy),
                        )
                    }
                }
                Box(Modifier.fillMaxSize(0.74f).clip(RoundedCornerShape(26.dp))) {
                    CoverArt(track, Modifier.matchParentSize(), RoundedCornerShape(26.dp), bitmap = bitmap)
                }
            }

            SceneKind.LED -> {
                Canvas(Modifier.matchParentSize()) {
                    val n = 12
                    val cell = size.minDimension / n
                    val t = secs.floatValue
                    for (y in 0 until n) {
                        for (x in 0 until n) {
                            val w = 0.5f + 0.5f * sin(x * 0.6f + y * 0.45f - t * 4f)
                            drawCircle(
                                accent.copy(alpha = 0.12f + 0.8f * w * w),
                                radius = cell * 0.3f,
                                center = Offset((x + 0.5f) * cell, (y + 0.5f) * cell),
                            )
                        }
                    }
                }
                Box(Modifier.fillMaxSize(0.8f).clip(RoundedCornerShape(12.dp))) {
                    CoverArt(track, Modifier.matchParentSize(), RoundedCornerShape(12.dp), bitmap = bitmap)
                }
            }
        }
    }
}
