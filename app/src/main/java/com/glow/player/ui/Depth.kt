package com.glow.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.glow.player.data.AppStyle
import com.glow.player.data.AlbumAnim
import com.glow.player.data.Track

/*
 * Glow 1.9 — основа дизайна: переход между альбомами и режим «Глубина».
 * Всё рисуется в слое (graphicsLayer): состояние читается только при отрисовке, экран не перестраивается.
 */

/** Ключ альбома: смена трека внутри альбома не запускает переход. */
fun albumKeyOf(t: Track?): String = when {
    t == null -> ""
    t.albumId > 0 && t.album.isNotBlank() -> "a${t.albumId}"
    t.album.isNotBlank() -> "n${t.album.lowercase()}|${t.albumArtist.ifBlank { t.artist }.lowercase()}"
    else -> "t${t.id}"
}

/**
 * Экран плеера как «сцена»: при смене альбома он плавно появляется (из глубины, сдвигом или растворением),
 * а в режиме «Глубина» ещё и чуть наклоняется вслед за телефоном.
 */
@Composable
fun AlbumStage(albumKey: String, anim: AlbumAnim, content: @Composable () -> Unit) {
    val ui = LocalUi.current
    val enabled = ui.animations && anim != AlbumAnim.OFF && !ui.saving
    val progress = remember { Animatable(1f) }
    val last = remember { arrayOf(albumKey) }
    LaunchedEffect(albumKey) {
        if (albumKey == last[0]) return@LaunchedEffect
        val first = last[0].isEmpty()
        last[0] = albumKey
        if (!enabled || first) return@LaunchedEffect
        progress.snapTo(0f)
        progress.animateTo(1f, tween(if (anim == AlbumAnim.DEPTH) 640 else 420, easing = FastOutSlowInEasing))
    }
    val tiltOn = ui.depth && ui.animations
    val tilt = LocalDepthTilt.current
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val k = progress.value
            val inv = 1f - k
            cameraDistance = 16f * density
            if (enabled && k < 1f) when (anim) {
                AlbumAnim.FADE -> {
                    alpha = 0.3f + 0.7f * k
                    scaleX = 0.97f + 0.03f * k; scaleY = scaleX
                }
                AlbumAnim.SLIDE -> {
                    alpha = 0.3f + 0.7f * k
                    translationX = size.width * 0.14f * inv
                }
                AlbumAnim.DEPTH -> {
                    alpha = 0.2f + 0.8f * k
                    scaleX = 0.84f + 0.16f * k; scaleY = scaleX
                    rotationY = 12f * inv
                }
                AlbumAnim.OFF -> Unit
            }
            if (tiltOn) {
                val t = tilt.value
                rotationY += t.x * 2.5f
                rotationX += -t.y * 2.5f
            }
        },
    ) { content() }
}

/*
 * 1.9.1 — «Глубина» под характер стиля. Слой поднимается над экраном тремя способами:
 * HARD — сплошной сдвинутый блок без размытия (Brutalist, Swiss, минимализм);
 * SOFT — мягкая тень (светлые непрозрачные стили);
 * HALO — светящиеся кольца только снаружи формы (тёмные стили и стекло: ничего не просвечивает сквозь карточку).
 * Плюс параллакс: слой смещается вслед за наклоном телефона, а тень остаётся на месте.
 */
enum class DepthKind { SOFT, HALO, HARD }

/** Наклон телефона для «Глубины» (−1..1). Один датчик на всё приложение. */
val LocalDepthTilt = staticCompositionLocalOf<State<Offset>> { mutableStateOf(Offset.Zero) }

fun depthKindFor(ui: Ui): DepthKind = when {
    ui.style == AppStyle.BRUTALIST || ui.t.square || ui.style.minimal -> DepthKind.HARD
    !ui.t.isLight || ui.style == AppStyle.GLASS || ui.mGlass || ui.t.surface.alpha < 0.9f -> DepthKind.HALO
    else -> DepthKind.SOFT
}

private val SHIFT = floatArrayOf(0f, 2.5f, 4f, 9f) // dp смещения от наклона по уровням

/**
 * Слой «Глубины». level: 1 — мелкие обложки, 2 — карточки и панели, 3 — большая обложка плеера.
 * Ставить до clip/background элемента. Когда режим выключен — ничего не делает.
 */
@Composable
fun Modifier.depthLayer(shape: Shape, level: Int): Modifier {
    val ui = LocalUi.current
    if (!ui.depth) return this
    val tilt = LocalDepthTilt.current
    val lv = level.coerceIn(1, 3)
    val kind = depthKindFor(ui)
    val t = ui.t
    val accent = ui.accent
    val shift = SHIFT[lv]
    val moving: Modifier = Modifier.graphicsLayer {
        val o = tilt.value
        translationX = o.x * shift * density
        translationY = o.y * shift * density
    }
    return when (kind) {
        DepthKind.HARD -> {
            val solid = ui.style == AppStyle.BRUTALIST
            val color = if (solid) t.text else t.text.copy(alpha = if (t.isLight) 0.16f else 0.28f)
            val off = (if (lv == 3) 10f else if (lv == 2) 6f else 3f)
            this.drawWithCache {
                val outline = shape.createOutline(size, layoutDirection, this)
                val d = off * density
                onDrawBehind {
                    val o = tilt.value
                    // Блок «лежит» на экране: слой ходит от наклона, блок — в обратную сторону.
                    translate(d - o.x * shift * density * 0.5f, d - o.y * shift * density * 0.5f) {
                        drawOutline(outline, color)
                    }
                }
            }.then(moving)
        }
        DepthKind.SOFT -> {
            val elev = (if (lv == 3) 22 else if (lv == 2) 12 else 5).dp
            this.shadow(elev, shape, clip = false, ambientColor = lerp(Color.Black, accent, 0.35f).copy(alpha = 0.45f), spotColor = Color.Black.copy(alpha = 0.55f))
                .then(moving)
                .drawWithCache {
                    val outline = shape.createOutline(size, layoutDirection, this)
                    val rim = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.9f), Color.Transparent), 0f, size.height * 0.5f)
                    onDrawWithContent {
                        drawContent()
                        drawOutline(outline, rim, style = Stroke(1.dp.toPx()))
                    }
                }
        }
        DepthKind.HALO -> {
            val rings = if (lv == 1) 2 else 4
            val step = (if (lv == 3) 5f else if (lv == 2) 3f else 2f)
            val base = if (lv == 3) 0.42f else if (lv == 2) 0.30f else 0.22f
            val glow = lerp(accent, Color.White, 0.15f)
            this.then(moving).drawWithCache {
                val sw = step * density
                // Кольца строго снаружи: каждая следующая обводка больше формы на i·step.
                val outlines = (1..rings).map { i ->
                    val g = sw * i
                    Triple(g, shape.createOutline(Size(size.width + 2 * g, size.height + 2 * g), layoutDirection, this), base * (1f - (i - 1f) / rings))
                }
                val rimOutline = shape.createOutline(size, layoutDirection, this)
                val rim = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent), 0f, size.height * 0.6f)
                onDrawWithContent {
                    for ((g, o, a) in outlines) {
                        // Центр обводки на g снаружи, толщина sw — внутрь формы не заходит.
                        translate(-g, -g) { drawOutline(o, glow.copy(alpha = a), style = Stroke(sw)) }
                    }
                    drawContent()
                    drawOutline(rimOutline, rim, style = Stroke(1.dp.toPx()))
                }
            }
        }
    }
}
