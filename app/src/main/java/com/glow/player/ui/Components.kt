package com.glow.player.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.data.Artwork
import com.glow.player.data.Track

// ---------- Обложки ----------

@Composable
fun rememberArtwork(track: Track?, size: Int = 512): ImageBitmap? {
    val context = LocalContext.current
    val version by Artwork.version.collectAsState()
    // Если картинка уже в памяти — показываем сразу, без мигания при прокрутке.
    val initial = remember(track?.id, size, version) { Artwork.cached(track, size)?.asImageBitmap() }
    val state = produceState(initialValue = initial, track?.id, size, version) {
        value = initial ?: track?.let { Artwork.load(context, it, size)?.asImageBitmap() }
    }
    return state.value
}

/** Цвет свечения: из обложки (если включено) с плавным переходом между треками. */
@Composable
fun rememberCoverAccent(track: Track?, bitmap: ImageBitmap?, fallback: Color, enabled: Boolean): Color {
    var target by remember { mutableStateOf(fallback) }
    LaunchedEffect(track?.id, bitmap, enabled, fallback) {
        target = if (enabled && track != null && bitmap != null) {
            Artwork.accent(bitmap.asAndroidBitmap(), track.id)?.let { Color(it).vivid() } ?: fallback
        } else {
            fallback
        }
    }
    return animateColorAsState(target, tween(800), label = "accent").value
}

fun placeholderBrush(seed: Long): Brush {
    val hue = ((seed * 47) % 360 + 360) % 360
    return Brush.linearGradient(
        listOf(
            Color.hsv(hue.toFloat(), 0.55f, 0.85f),
            Color.hsv(((hue + 40) % 360).toFloat(), 0.6f, 0.25f),
        )
    )
}

@Composable
fun CoverArt(
    track: Track?,
    modifier: Modifier,
    shape: Shape,
    bitmap: ImageBitmap? = null,
    size: Int = 192,
    imageModifier: Modifier = Modifier,
) {
    val loaded = rememberArtwork(if (bitmap == null) track else null, size)
    val bmp = bitmap ?: loaded
    val ui = LocalUi.current
    val night = ui.night
    Box(modifier.depthLayer(shape, if (size >= 300) 3 else 1).clip(shape).background(if (night) Brush.linearGradient(listOf(ui.t.surface, lerp(ui.t.surface, ui.accent, 0.25f))) else placeholderBrush(track?.id ?: 0L))) {
        if (bmp != null) {
            Image(bmp, contentDescription = null, modifier = Modifier.fillMaxSize().then(imageModifier), contentScale = ContentScale.Crop)
        } else if (night && track != null) {
            // Без обложки в ночных стилях — луна, кот, звезда или облако.
            val glyph = lerp(ui.accent, Color.White, 0.35f)
            Canvas(Modifier.fillMaxSize().padding(10.dp)) { drawNightGlyph(track.albumId, glyph) }
        }
    }
}

/**
 * Размытие заранее, один раз: уменьшаем картинку и снова растягиваем с фильтрацией.
 * Раньше размытие считалось видеокартой каждый кадр — из-за этого всё подтормаживало.
 */
fun preBlur(src: android.graphics.Bitmap, radiusDp: Float): android.graphics.Bitmap {
    if (radiusDp < 0.5f) return src
    val soft = if (android.os.Build.VERSION.SDK_INT >= 26 && src.config == android.graphics.Bitmap.Config.HARDWARE) {
        src.copy(android.graphics.Bitmap.Config.ARGB_8888, false) ?: return src
    } else src
    val f = (radiusDp / 2.5f).coerceIn(2f, 24f)
    val w = (soft.width / f).toInt().coerceAtLeast(4)
    val h = (soft.height / f).toInt().coerceAtLeast(4)
    val small = android.graphics.Bitmap.createScaledBitmap(soft, w, h, true)
    val smaller = android.graphics.Bitmap.createScaledBitmap(small, (w / 2).coerceAtLeast(2), (h / 2).coerceAtLeast(2), true)
    return android.graphics.Bitmap.createScaledBitmap(smaller, w, h, true)
}

/** Пользовательский фон: картинка по размеру экрана и затемнение (размытие уже в картинке). */
@Composable
fun CustomBackground(bitmap: ImageBitmap, dim: Float, @Suppress("UNUSED_PARAMETER") blur: Float, modifier: Modifier = Modifier.fillMaxSize()) {
    Box(modifier) {
        Image(
            bitmap, contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim.coerceIn(0f, 0.95f))))
    }
}

/** Свечение позади обложки: размытая сама обложка (Android 12+) или мягкий градиент. */
@Composable
fun CoverGlow(bitmap: ImageBitmap?, accent: Color, strength: Float, modifier: Modifier, pulse: Boolean) {
    if (strength <= 0.01f) return
    val transition = rememberInfiniteTransition(label = "pulse")
    val p by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(tween(2600), RepeatMode.Reverse),
        label = "pulseScale",
    )
    // «Дыхание»: по осям с разным периодом — свечение медленно меняет форму, а не просто пульсирует.
    val sy by transition.animateFloat(
        initialValue = 1.04f,
        targetValue = 0.97f,
        animationSpec = infiniteRepeatable(tween(3700), RepeatMode.Reverse),
        label = "breathY",
    )
    val scale = if (pulse) p else 1f
    val breathY = if (pulse) sy else 1f
    if (bitmap != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .graphicsLayer {
                    scaleX = 1.12f * scale
                    scaleY = 1.12f * scale * breathY
                    alpha = strength
                }
                .blur(72.dp, BlurredEdgeTreatment.Unbounded),
        )
    } else {
        Canvas(modifier.graphicsLayer { scaleX = 1.5f * scale; scaleY = 1.5f * scale * breathY }) {
            drawCircle(
                Brush.radialGradient(
                    listOf(accent.copy(alpha = 0.75f * strength), accent.copy(alpha = 0f)),
                    center = center,
                    radius = size.minDimension / 2,
                )
            )
        }
    }
}

// ---------- Фоны ----------

@Composable
fun AmbientBackdrop(accent: Color, strength: Float, modifier: Modifier = Modifier.fillMaxSize()) {
    val ui = LocalUi.current
    // Свой фон: картинка, затемнение и (Android 12+) размытие. Поверх — звёзды ночных стилей.
    val bg = ui.background
    if (bg != null) {
        CustomBackground(bg, ui.bgDim, ui.bgBlur, modifier)
        if (ui.night || ui.liveNight) NightSky(modifier, strength = 0.8f, clouds = ui.night, gradient = false)
        return
    }
    // Ночные стили — своё небо; «живая ночь» в других стилях — звёзды и облака поверх их фона.
    if (ui.night) {
        NightSky(modifier)
        return
    }
    if (ui.liveNight) NightSky(modifier, strength = 0.7f, gradient = false)
    // Минималистичные стили: сетка, чертёж или точечная матрица.
    StyleBackdrop(modifier)
    StyleGridOverlay(modifier)
    when (ui.style) {
        com.glow.player.data.AppStyle.ORGANIC -> PaintBackdrop(ui.palette.visual, strength.coerceAtLeast(0.35f), ui.animations, modifier)
        com.glow.player.data.AppStyle.PREMIUM -> {
            Canvas(modifier) {
                if (strength > 0.01f) drawRect(
                    Brush.radialGradient(
                        listOf(accent.copy(alpha = 0.16f * strength), Color.Transparent),
                        center = Offset(size.width / 2, size.height * 0.2f),
                        radius = size.height * 0.55f,
                    )
                )
            }
            GrainOverlay(modifier)
        }
        else -> {
            if (strength <= 0.01f) return
            // Aura и остальные: свечение медленно «дышит» и смещается.
            val breathing = ui.animations && ui.style == com.glow.player.data.AppStyle.AURA
            val tr = rememberInfiniteTransition(label = "ambient")
            val k by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(9000), RepeatMode.Reverse), label = "ambientK")
            Canvas(modifier.graphicsLayer()) {
                val f = if (breathing) k else 0.5f
                drawRect(
                    Brush.radialGradient(
                        listOf(accent.copy(alpha = (0.28f + 0.08f * f) * strength), Color.Transparent),
                        center = Offset(size.width * (0.42f + 0.16f * f), size.height * (0.22f + 0.04f * f)),
                        radius = size.height * (0.55f + 0.1f * f),
                    )
                )
                if (breathing) drawRect(
                    Brush.radialGradient(
                        listOf(accent.shiftHue(40f).copy(alpha = 0.12f * strength * (1f - f)), Color.Transparent),
                        center = Offset(size.width * (0.9f - 0.2f * f), size.height * 0.62f),
                        radius = size.height * 0.4f,
                    )
                )
            }
        }
    }
}

/** Живой фон Glass: цветные пятна из палитры обложки медленно плавают и смещаются при наклоне телефона. */
@Composable
fun GlassBackdrop(accent: Color, modifier: Modifier = Modifier.fillMaxSize()) {
    val ui = LocalUi.current
    val colors = ui.palette.visual
    val c0 = colors.getOrElse(0) { accent }
    val c1 = colors.getOrElse(2) { accent.shiftHue(70f) }
    val c2 = colors.getOrElse(1) { accent }
    val time = rememberSeconds(ui.animations)
    val tilt = rememberTilt(ui.animations)
    Canvas(modifier.graphicsLayer()) {
        val tm = time.floatValue
        val tx = tilt.value.x * size.width * 0.06f
        val ty = tilt.value.y * size.height * 0.04f
        fun blob(c: Color, cx: Float, cy: Float, r: Float, a: Float) {
            drawCircle(
                Brush.radialGradient(listOf(c.copy(alpha = a), c.copy(alpha = 0f)), center = Offset(cx, cy), radius = r),
                radius = r,
                center = Offset(cx, cy),
            )
        }
        val w = size.width
        val h = size.height
        blob(c0, w * (0.1f + 0.08f * kotlin.math.sin(tm * 0.11f)) + tx, h * (0.1f + 0.04f * kotlin.math.cos(tm * 0.09f)) + ty, w * 0.95f, 0.85f)
        blob(c1, w * (0.95f + 0.06f * kotlin.math.cos(tm * 0.07f)) - tx, h * (0.5f + 0.06f * kotlin.math.sin(tm * 0.08f)) - ty, w * 0.85f, 0.7f)
        blob(c2, w * (0.3f + 0.1f * kotlin.math.sin(tm * 0.05f)) + tx * 0.5f, h * 1.02f, w * 0.8f, 0.5f)
    }
}

/** Organic: пятна, как краска в воде, медленно перетекают. */
@Composable
fun PaintBackdrop(colors: List<Color>, strength: Float, running: Boolean, modifier: Modifier = Modifier.fillMaxSize()) {
    val time = rememberSeconds(running)
    Canvas(modifier.graphicsLayer()) {
        val tm = time.floatValue
        val w = size.width
        val h = size.height
        colors.take(3).forEachIndexed { i, c ->
            val ph = i * 2.1f
            val cx = w * (0.5f + 0.38f * kotlin.math.sin(tm * 0.05f + ph))
            val cy = h * (0.3f + 0.3f * i * 0.6f + 0.08f * kotlin.math.cos(tm * 0.04f + ph))
            val r = w * (0.55f + 0.12f * kotlin.math.sin(tm * 0.06f + ph * 1.3f))
            drawCircle(
                Brush.radialGradient(listOf(c.copy(alpha = 0.26f * strength), Color.Transparent), center = Offset(cx, cy), radius = r),
                radius = r,
                center = Offset(cx, cy),
            )
        }
    }
}

/** Dark Premium: мелкое зерно, как у дорогой бумаги. Точки считаются один раз. */
@Composable
fun GrainOverlay(modifier: Modifier = Modifier.fillMaxSize()) {
    Box(
        modifier.drawWithCache {
            val rnd = kotlin.random.Random(7)
            val n = ((size.width * size.height) / 900f).toInt().coerceIn(400, 3000)
            val light = List(n) { Offset(rnd.nextFloat() * size.width, rnd.nextFloat() * size.height) }
            val dark = List(n / 2) { Offset(rnd.nextFloat() * size.width, rnd.nextFloat() * size.height) }
            onDrawBehind {
                drawPoints(light, androidx.compose.ui.graphics.PointMode.Points, Color.White.copy(alpha = 0.035f), strokeWidth = 1.6f)
                drawPoints(dark, androidx.compose.ui.graphics.PointMode.Points, Color.Black.copy(alpha = 0.25f), strokeWidth = 1.6f)
            }
        }
    )
}

/** Кнопка из одного текста не ниже [min]: пиксельный шрифт низкий, и без этого она ужимается вслед за ним. */
fun Modifier.tapHeight(min: androidx.compose.ui.unit.Dp = 44.dp): Modifier = heightIn(min = min).wrapContentHeight()

/** Нажатие: кнопка чуть сжимается, по желанию — лёгкая вибрация. [onLongClick] — например, показать подсказку. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Modifier.pressable(
    role: Role = Role.Button,
    haptic: Boolean = false,
    bounded: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier {
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val ui = LocalUi.current
    val sc by animateFloatAsState(if (pressed && ui.animations) 0.9f else 1f, tween(if (pressed) 90 else 220), label = "press")
    val hf = androidx.compose.ui.platform.LocalHapticFeedback.current
    val view = androidx.compose.ui.platform.LocalView.current
    val look = ui.look
    val click = {
        // Вибрация и звук нажатий — по настройкам (Настройки → Мелочи).
        if (haptic && look.haptics != com.glow.player.data.Haptics.OFF) {
            hf.performHapticFeedback(
                if (look.haptics == com.glow.player.data.Haptics.STRONG) androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress
                else androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove,
            )
        }
        if (look.clickSound) view.playSoundEffect(android.view.SoundEffectConstants.CLICK)
        onClick()
    }
    val base = this.graphicsLayer { scaleX = sc; scaleY = sc }
    return if (onLongClick != null) {
        base.combinedClickable(
            interactionSource = src,
            indication = androidx.compose.material3.ripple(bounded = bounded),
            role = role,
            onLongClick = {
                hf.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                onLongClick()
            },
            onClick = click,
        )
    } else {
        base.clickable(interactionSource = src, indication = androidx.compose.material3.ripple(bounded = bounded), role = role, onClick = click)
    }
}

/** Короткая подсказка над кнопкой при долгом нажатии — чтобы не путать, что делает кнопка. */
@Composable
fun HintBubble(text: String, visible: Boolean, onDismiss: () -> Unit) {
    if (!visible || text.isBlank()) return
    val ui = LocalUi.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    LaunchedEffect(text) {
        kotlinx.coroutines.delay(1800)
        onDismiss()
    }
    androidx.compose.ui.window.Popup(
        alignment = Alignment.TopCenter,
        offset = androidx.compose.ui.unit.IntOffset(0, with(density) { -46.dp.roundToPx() }),
        onDismissRequest = onDismiss,
    ) {
        Box(
            Modifier
                .panelSurface(RoundedCornerShape(if (ui.t.square) 0.dp else 12.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                text,
                color = ui.t.text,
                fontSize = 13.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/** Скелетон-строки на время первого сканирования медиатеки. */
@Composable
fun SkeletonRows(count: Int = 7) {
    val ui = LocalUi.current
    val t = ui.t
    val tr = rememberInfiniteTransition(label = "skeleton")
    val a by tr.animateFloat(0.35f, 0.8f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "skeletonA")
    val base = if (t.isLight) Color.Black.copy(alpha = 0.07f) else Color.White.copy(alpha = 0.08f)
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(12.dp)
    androidx.compose.foundation.layout.Column {
        repeat(count) { i ->
            Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).graphicsLayer { alpha = a }.clip(shape).background(base))
                androidx.compose.foundation.layout.Spacer(Modifier.width(14.dp))
                androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxWidth(0.4f + (i * 37 % 40) / 100f).height(12.dp).graphicsLayer { alpha = a }.clip(shape).background(base))
                    androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth(0.25f + (i * 53 % 30) / 100f).height(10.dp).graphicsLayer { alpha = a * 0.7f }.clip(shape).background(base))
                }
            }
        }
    }
}

fun Modifier.glass(shape: Shape, alpha: Float = 0.10f): Modifier =
    this.clip(shape)
        .background(Color.White.copy(alpha = alpha))
        .border(1.dp, Color.White.copy(alpha = 0.22f), shape)

// ---------- Кнопки и элементы управления ----------

@Composable
fun RoundIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    background: Color = Color.Transparent,
    tint: Color = LocalUi.current.t.text,
    shape: Shape = CircleShape,
    glassy: Boolean = false,
) {
    val styled = if (glassy) Modifier.glass(shape, 0.12f) else Modifier.clip(shape).background(background)
    var hint by remember { mutableStateOf(false) }
    Box(
        modifier.size(size).tourSpot(spotOf(description))
            .pressable(bounded = false, onLongClick = { hint = true }, onClick = onClick).then(styled),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(iconSize))
        if (description == "Настройки" && hasNew()) NewDot(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp))
        HintBubble(description, hint) { hint = false }
    }
}

@Composable
fun GlowSwitch(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    val square = ui.t.radius == 0.dp
    val shape = if (square) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp)
    val knobShape = if (square) RoundedCornerShape(0.dp) else CircleShape
    val offset by animateDpAsState(if (checked) 24.dp else 4.dp, tween(if (ui.animations) 200 else 0), label = "knob")
    val track = if (checked) ui.accent else if (ui.t.isLight) Color(0x22000000) else Color(0x29FFFFFF)
    Box(
        modifier
            .size(52.dp, 32.dp)
            .clip(shape)
            .background(track)
            .clickable(role = Role.Switch) { onChange(!checked) },
    ) {
        Box(
            Modifier
                .offset(x = offset, y = 4.dp)
                .size(24.dp)
                .clip(knobShape)
                .background(Color.White)
        )
    }
}

@Composable
fun SeekBar(
    progress: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    track: Color,
    fill: Color,
    thickness: Dp = 4.dp,
    rounded: Boolean = true,
    thumb: Color? = null,
    glow: Color? = null,
    marker: Color? = null,
    fillBrush: Brush? = null,
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val p = (drag ?: progress).coerceIn(0f, 1f)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(Unit) {
                detectTapGestures { o -> seek((o.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        drag?.let { seek(it) }
                        drag = null
                    },
                    onDragCancel = { drag = null },
                ) { change, _ ->
                    change.consume()
                    drag = (change.position.x / size.width).coerceIn(0f, 1f)
                }
            }
    ) {
        val th = thickness.toPx()
        val y = size.height / 2
        val r = if (rounded) CornerRadius(th / 2) else CornerRadius.Zero
        drawRoundRect(track, Offset(0f, y - th / 2), Size(size.width, th), r)
        val fw = size.width * p
        if (glow != null && fw > 0f) {
            drawRoundRect(glow.copy(alpha = 0.35f), Offset(0f, y - th * 1.5f), Size(fw, th * 3), CornerRadius(th * 1.5f))
        }
        if (fillBrush != null) drawRoundRect(fillBrush, Offset(0f, y - th / 2), Size(fw, th), r)
        else drawRoundRect(fill, Offset(0f, y - th / 2), Size(fw, th), r)
        marker?.let {
            drawRect(it, Offset(fw - 1.dp.toPx(), y - 10.dp.toPx()), Size(2.dp.toPx(), 20.dp.toPx()))
        }
        thumb?.let { drawCircle(it, radius = 7.dp.toPx(), center = Offset(fw, y)) }
    }
}

@Composable
fun EqBars(color: Color, playing: Boolean, modifier: Modifier = Modifier, height: Dp = 16.dp) {
    val ui = LocalUi.current
    val transition = rememberInfiniteTransition(label = "eq")
    val rest = listOf(0.55f, 1f, 0.4f, 0.75f)
    val values = rest.mapIndexed { i, r ->
        val v by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(380 + i * 140, easing = LinearEasing), RepeatMode.Reverse),
            label = "bar$i",
        )
        if (playing && ui.animations) v else r
    }
    Row(
        modifier.height(height),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        values.forEach { h ->
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight(h)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        }
    }
}

/** Прогресс «волной»: столбики псевдо-формы трека (одинаковые для одного трека), сыгранная часть — ярче. */
@Composable
fun WaveSeekBar(
    progress: Float,
    onSeek: (Float) -> Unit,
    seed: Long,
    played: Color,
    rest: Color,
    glow: Color? = null,
    modifier: Modifier = Modifier,
) {
    val heights = remember(seed) {
        val rnd = kotlin.random.Random(seed)
        var prev = 0.5f
        List(56) {
            prev = (prev * 0.55f + rnd.nextFloat() * 0.45f).coerceIn(0.15f, 1f)
            prev
        }
    }
    var drag by remember { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val p = (drag ?: progress).coerceIn(0f, 1f)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(Unit) { detectTapGestures { o -> seek((o.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        drag?.let { seek(it) }
                        drag = null
                    },
                    onDragCancel = { drag = null },
                ) { change, _ ->
                    change.consume()
                    drag = (change.position.x / size.width).coerceIn(0f, 1f)
                }
            }
    ) {
        val n = heights.size
        val gap = 2.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        heights.forEachIndexed { i, h ->
            val x = i * (w + gap)
            val bh = size.height * h
            val y = (size.height - bh) / 2
            val isPlayed = (x + w / 2) / size.width <= p
            if (isPlayed && glow != null) {
                drawRoundRect(glow.copy(alpha = 0.25f), Offset(x - 1f, y - 2f), Size(w + 2f, bh + 4f), CornerRadius(w))
            }
            drawRoundRect(if (isPlayed) played else rest, Offset(x, y), Size(w, bh), CornerRadius(w / 2))
        }
    }
}

/**
 * Для минималистичного режима: пока элемент спрятан, он прозрачный и не нажимается —
 * первое касание только показывает интерфейс.
 */
fun Modifier.revealable(visible: Boolean, alpha: () -> Float, onReveal: () -> Unit): Modifier =
    this
        .graphicsLayer { this.alpha = alpha() }
        .pointerInput(visible) {
            if (!visible) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        e.changes.forEach { it.consume() }
                        if (e.changes.any { it.pressed }) onReveal()
                    }
                }
            }
        }
