package com.glow.player.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.glow.player.data.AppStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * Material 3: Material You, Expressive, Tonal Cards, Monet Light, AMOLED You, Wavy.
 * Цвета — тональные, из обложки; формы и движение — по Material 3 и M3 Expressive.
 */

val Ui.md3: Boolean get() = style.md3

/** Токены Material 3: тональная палитра из цвета обложки. */
fun md3Tokens(style: AppStyle, accent: Color): Tokens? {
    if (!style.md3) return null
    val v = accent.vivid()
    fun dark(surfaceTone: Float, radius: Dp, primary: Color, onPrimary: Color) = Tokens(
        bg = lerp(Color(0xFF121115), v, 0.06f),
        text = lerp(Color(0xFFF5F0F7), v, 0.04f),
        muted = lerp(Color(0xFFBDB7C4), v, 0.20f),
        surface = lerp(Color(0xFF1E1C22), v, surfaceTone),
        surfaceStrong = lerp(Color(0xFF29262E), v, surfaceTone + 0.04f),
        line = v.copy(alpha = 0.14f),
        defaultAccent = Color(0xFF9A82FF),
        glowFactor = 0.15f,
        radius = radius,
        coverRadius = radius,
        primaryButton = primary,
        onPrimaryButton = onPrimary,
    )
    return when (style) {
        AppStyle.MATERIAL_YOU, AppStyle.WAVY -> dark(0.10f, 28.dp, lerp(v, Color.White, 0.55f), lerp(v, Color.Black, 0.8f))
        AppStyle.EXPRESSIVE -> dark(0.16f, 32.dp, v, if (v.lum() > 0.55f) Color(0xFF1A1320) else Color.White)
        AppStyle.TONAL_CARDS -> dark(0.14f, 32.dp, lerp(v, Color.White, 0.5f), lerp(v, Color.Black, 0.8f))
        AppStyle.MONET_LIGHT -> Tokens(
            bg = lerp(Color(0xFFFFFBFE), v, 0.10f),
            text = lerp(Color(0xFF1C1B1F), v, 0.15f),
            muted = lerp(Color(0xFF625B71), v, 0.20f),
            surface = lerp(Color.White, v, 0.16f),
            surfaceStrong = lerp(Color.White, v, 0.07f),
            line = v.copy(alpha = 0.18f),
            defaultAccent = Color(0xFF7D5CE6),
            isLight = true,
            glowFactor = 0f,
            radius = 28.dp,
            coverRadius = 28.dp,
            primaryButton = lerp(v, Color.Black, 0.28f),
            onPrimaryButton = Color.White,
        )
        AppStyle.AMOLED_YOU -> Tokens(
            bg = Color.Black,
            text = Color.White,
            muted = lerp(Color(0xFFA0A0A0), v, 0.25f),
            surface = lerp(Color.Black, v, 0.12f),
            surfaceStrong = lerp(Color.Black, v, 0.18f),
            line = v.copy(alpha = 0.22f),
            defaultAccent = Color(0xFF9A82FF),
            glowFactor = 0f,
            radius = 28.dp,
            coverRadius = 28.dp,
            primaryButton = v,
            onPrimaryButton = if (v.lum() > 0.55f) Color.Black else Color.White,
        )
        else -> null
    }
}

private fun Color.lum() = 0.2126f * red + 0.7152f * green + 0.0722f * blue

@Composable
internal fun Md3Player(k: PK) {
    when (LocalUi.current.style) {
        AppStyle.EXPRESSIVE -> ExpressivePlayer(k)
        AppStyle.TONAL_CARDS -> TonalCardsPlayer(k)
        else -> MaterialYouPlayer(k, wavy = LocalUi.current.style == AppStyle.WAVY)
    }
}

// ------------------------------------------------------------------ общие детали M3

private val PK.playIcon get() = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
private val PK.playDesc get() = if (playing) "Пауза" else "Играть"
private val PK.repeatIcon get() = if (player.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat

@Composable
private fun PK.M3Cover(modifier: Modifier, shape: Shape) {
    val ui = LocalUi.current
    Box(modifier, contentAlignment = Alignment.Center) {
        CoverParticles(playing, ui.palette.particles)
        CoverArt(
            track,
            Modifier.fillMaxSize().styleCoverMotion(playing).swipeTracks(vm::next, vm::previous).coverGestures(liked, { track?.let(vm::toggleFavorite) }, onQueue),
            shape, bitmap = bitmap, size = 768,
        )
    }
}

/** Тональная круглая кнопка (secondary container). */
@Composable
private fun TonalIcon(icon: ImageVector, desc: String, size: Dp = 48.dp, iconSize: Dp = 24.dp, active: Boolean = false, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    var hint by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Box(
        Modifier
            .size(size)
            .tourSpot(spotOf(desc))
            .pressable(bounded = false, onLongClick = { hint = true }, onClick = onClick)
            .clip(CircleShape)
            .background(if (active) lerp(t.surfaceStrong, ui.accent, 0.35f) else t.surface),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = desc, tint = if (active) t.text else t.text.copy(alpha = 0.9f), modifier = Modifier.size(iconSize))
        HintBubble(desc, hint) { hint = false }
    }
}

@Composable
private fun PK.M3Top(subtitle: String) {
    val t = LocalUi.current.t
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TonalIcon(Icons.Rounded.KeyboardArrowDown, "Свернуть плеер", onClick = onClose)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Сейчас играет", color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TonalIcon(Icons.Rounded.MoreVert, "Ещё", active = player.sleepAt != null, onClick = onMore)
    }
}

/** Ползунок M3: толстая дорожка, зазор и вертикальная ручка. */
@Composable
private fun PK.M3Slider() {
    val ui = LocalUi.current
    val t = ui.t
    val p = rememberPosition(vm)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(Unit) { detectTapGestures { vm.seekTo((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> vm.seekTo((c.position.x / size.width).coerceIn(0f, 1f)) } },
    ) {
        val h = 14.dp.toPx()
        val y = size.height / 2
        val gap = 6.dp.toPx()
        val x = size.width * p.fraction
        val r = androidx.compose.ui.geometry.CornerRadius(h / 2)
        if (x - gap > 0f) drawRoundRect(t.primaryButton, Offset(0f, y - h / 2), Size(x - gap, h), r)
        if (x + gap < size.width) drawRoundRect(lerp(t.surface, t.primaryButton, 0.25f), Offset(x + gap, y - h / 2), Size(size.width - x - gap, h), r)
        drawRoundRect(t.primaryButton, Offset(x - 2.dp.toPx(), y - 20.dp.toPx()), Size(4.dp.toPx(), 40.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
    }
}

/** Волнистый прогресс, как в плеере Android 13+: волна шевелится во время игры и выпрямляется на паузе. */
@Composable
internal fun PK.WavyProgress(height: Dp = 40.dp) {
    val ui = LocalUi.current
    val t = ui.t
    val p = rememberPosition(vm)
    val amp by animateFloatAsState(if (playing) 1f else 0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow), label = "waveAmp")
    val tr = rememberInfiniteTransition(label = "wave")
    val phase by tr.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "wavePhase")
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(height)
            .pointerInput(Unit) { detectTapGestures { vm.seekTo((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> vm.seekTo((c.position.x / size.width).coerceIn(0f, 1f)) } },
    ) {
        val y = size.height / 2
        val x = size.width * p.fraction
        val wl = 30.dp.toPx()
        val a = 4.dp.toPx() * amp
        val sw = 5.dp.toPx()
        val path = Path()
        var px = 0f
        path.moveTo(0f, y)
        while (px <= x) {
            path.lineTo(px, y + a * sin((px / wl) * 2 * PI.toFloat() - (if (ui.animations) phase else 0f)))
            px += 2f
        }
        drawPath(path, t.primaryButton, style = Stroke(sw, cap = StrokeCap.Round))
        if (x + 8.dp.toPx() < size.width) {
            drawLine(lerp(t.surface, t.primaryButton, 0.3f), Offset(x + 8.dp.toPx(), y), Offset(size.width, y), sw, cap = StrokeCap.Round)
        }
        drawRoundRect(t.primaryButton, Offset(x - 2.dp.toPx(), y - 13.dp.toPx()), Size(4.dp.toPx(), 26.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
    }
}

@Composable
private fun PK.M3Times() {
    val t = LocalUi.current.t
    val p = rememberPosition(vm)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatTime(p.positionMs), color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Text(formatTime(p.durationMs), color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

/** Кнопка play в виде FAB: скруглённый квадрат цвета primary. */
@Composable
private fun PK.Fab(width: Dp = 96.dp, height: Dp = 80.dp, corner: Int = 30) {
    val t = LocalUi.current.t
    Box(
        Modifier
            .size(width, height)
            .pressable(bounded = false, haptic = true, onClick = vm::togglePlay)
            .clip(RoundedCornerShape(corner))
            .background(t.primaryButton),
        contentAlignment = Alignment.Center,
    ) { Icon(playIcon, playDesc, tint = t.onPrimaryButton, modifier = Modifier.size(38.dp)) }
}

/** Тональные кнопки «Текст» и «Очередь». */
@Composable
private fun PK.M3Chips() {
    val t = LocalUi.current.t
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        SleepLabel(player.sleepAt, player.sleepLabel)
        Spacer(Modifier.weight(1f))
        M3Chip(Icons.Rounded.FormatQuote, "Текст", onLyrics)
        M3Chip(Icons.Rounded.QueueMusic, "Очередь", onQueue)
    }
}

@Composable
private fun M3Chip(icon: ImageVector, text: String, onClick: () -> Unit) {
    val t = LocalUi.current.t
    Row(
        Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(t.surface).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, tint = t.text, modifier = Modifier.size(18.dp))
        Text(text, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PK.M3Fav() {
    val ui = LocalUi.current
    TonalIcon(
        if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
        if (liked) "Убрать из избранного" else "В избранное",
        active = liked,
    ) { track?.let(vm::toggleFavorite) }
}

@Composable
private fun M3Screen(content: @Composable ColumnScope.() -> Unit) {
    val ui = LocalUi.current
    Box(Modifier.fillMaxSize().background(ui.t.bg)) {
        // Мягкий тональный отсвет сверху — фирменный «цвет из обложки».
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(ui.accent.copy(alpha = if (ui.t.isLight) 0.18f else 0.14f), Color.Transparent),
                    endY = size.height * 0.55f,
                ),
            )
        }
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp),
            content = content,
        )
    }
}

// ------------------------------------------------------------------ Material You / Monet Light / AMOLED You / Wavy

@Composable
private fun MaterialYouPlayer(k: PK, wavy: Boolean) = with(k) {
    val ui = LocalUi.current
    val t = ui.t
    M3Screen {
        M3Top(album.ifBlank { artist })
        Spacer(Modifier.weight(0.4f))
        M3Cover(Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(t.coverRadius))
        Spacer(Modifier.weight(0.4f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = t.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                Text(artist, color = t.muted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            M3Fav()
        }
        StarRow(vm, track)
        if (wavy) WavyProgress() else M3Slider()
        M3Times()
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TonalIcon(Icons.Rounded.Shuffle, "Перемешать", 44.dp, 20.dp, active = player.shuffle, onClick = vm::toggleShuffle)
            TonalIcon(Icons.Rounded.SkipPrevious, "Предыдущий трек", 60.dp, 30.dp, onClick = vm::previous)
            Fab()
            TonalIcon(Icons.Rounded.SkipNext, "Следующий трек", 60.dp, 30.dp, onClick = vm::next)
            TonalIcon(repeatIcon, "Повтор", 44.dp, 20.dp, active = player.repeatMode != Player.REPEAT_MODE_OFF, onClick = vm::cycleRepeat)
        }
        Spacer(Modifier.weight(0.3f))
        M3Chips()
    }
}

// ------------------------------------------------------------------ Expressive

/** «Печенье»: круг с мягкими волнами по краю — фирменная форма M3 Expressive. */
internal fun cookieShape(lobes: Int, depth: Float, rotation: Float): Shape = GenericShape { size, _ ->
    val cx = size.width / 2
    val cy = size.height / 2
    val r = minOf(cx, cy) / (1f + depth)
    val steps = 180
    for (i in 0..steps) {
        val a = 2 * PI * i / steps + rotation
        val rr = r * (1f + depth * cos(lobes * (a - rotation)).toFloat())
        val x = cx + (rr * cos(a)).toFloat()
        val y = cy + (rr * sin(a)).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

@Composable
private fun ExpressivePlayer(k: PK) = with(k) {
    val ui = LocalUi.current
    val t = ui.t
    val tr = rememberInfiniteTransition(label = "expressive")
    val spin by tr.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(24000, easing = LinearEasing)), label = "spin")
    // Глубина волн растёт во время игры — форма «дышит».
    val depth by animateFloatAsState(if (playing) 0.07f else 0.035f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessVeryLow), label = "depth")
    val rot = if (playing && ui.animations) spin else 0f
    M3Screen {
        M3Top(album.ifBlank { artist })
        Spacer(Modifier.weight(0.3f))
        Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            // Большая мягкая форма-подложка сзади.
            Box(
                Modifier.fillMaxSize().graphicsLayer { rotationZ = -rot * 57.3f * 0.5f }
                    .clip(cookieShape(5, 0.08f, 0f)).background(t.surface),
            )
            M3Cover(Modifier.fillMaxSize(0.86f), cookieShape(9, depth, rot))
        }
        Spacer(Modifier.weight(0.3f))
        Text(title, color = t.text, fontSize = 34.sp, lineHeight = 36.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(artist, color = ui.accentText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        WavyProgress()
        M3Times()
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            MorphKey(Icons.Rounded.SkipPrevious, "Предыдущий трек", 64.dp, 72.dp, false, vm::previous)
            MorphPlay(this@with)
            MorphKey(Icons.Rounded.SkipNext, "Следующий трек", 64.dp, 72.dp, false, vm::next)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MorphKey(Icons.Rounded.Shuffle, "Перемешать", 48.dp, 0.dp, player.shuffle, vm::toggleShuffle, Modifier.weight(1f))
            MorphKey(repeatIcon, "Повтор", 48.dp, 0.dp, player.repeatMode != Player.REPEAT_MODE_OFF, vm::cycleRepeat, Modifier.weight(1f))
            MorphKey(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "В избранное", 48.dp, 0.dp, liked, { track?.let(vm::toggleFavorite) }, Modifier.weight(1f))
        }
        Spacer(Modifier.weight(0.2f))
        M3Chips()
    }
}

/** Play меняет форму: на паузе — круг, во время игры — скруглённый квадрат, при нажатии сплющивается. */
@Composable
private fun MorphPlay(k: PK) {
    val t = LocalUi.current.t
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val corner by animateFloatAsState(
        if (pressed) 18f else if (k.playing) 28f else 50f,
        spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow), label = "playCorner",
    )
    val w by animateFloatAsState(if (k.playing) 128f else 96f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow), label = "playW")
    val hf = androidx.compose.ui.platform.LocalHapticFeedback.current
    Box(
        Modifier
            .size(w.dp, 96.dp)
            .clip(RoundedCornerShape(corner.toInt()))
            .background(t.primaryButton)
            .clickable(interactionSource = src, indication = androidx.compose.material3.ripple(), role = Role.Button) {
                hf.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                k.vm.togglePlay()
            },
        contentAlignment = Alignment.Center,
    ) { Icon(if (k.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (k.playing) "Пауза" else "Играть", tint = t.onPrimaryButton, modifier = Modifier.size(44.dp)) }
}

@Composable
private fun MorphKey(icon: ImageVector, desc: String, height: Dp, width: Dp, active: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    val t = ui.t
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val corner by animateFloatAsState(if (pressed) 30f else if (active) 34f else 50f, spring(dampingRatio = 0.5f), label = "keyCorner")
    Box(
        (if (width > 0.dp) modifier.size(width, height) else modifier.height(height))
            .clip(RoundedCornerShape(corner.toInt()))
            .background(if (active) lerp(t.surfaceStrong, ui.accent, 0.4f) else t.surface)
            .clickable(interactionSource = src, indication = androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = t.text, modifier = Modifier.size(26.dp)) }
}

// ------------------------------------------------------------------ Tonal Cards

@Composable
private fun TonalCardsPlayer(k: PK) = with(k) {
    val ui = LocalUi.current
    val t = ui.t
    val gap = 10.dp
    M3Screen {
        M3Top(album.ifBlank { artist })
        Spacer(Modifier.height(8.dp))
        // Карточка обложки забирает всё свободное место.
        TonalCard(Modifier.fillMaxWidth().weight(1f), tone = 0) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                M3Cover(Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true), RoundedCornerShape(24.dp))
            }
        }
        Spacer(Modifier.height(gap))
        TonalCard(Modifier.fillMaxWidth(), tone = 1) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = t.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(artist, color = t.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                M3Fav()
            }
            M3Slider()
            M3Times()
        }
        Spacer(Modifier.height(gap))
        TonalCard(Modifier.fillMaxWidth(), tone = 2) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TonalIcon(Icons.Rounded.Shuffle, "Перемешать", 44.dp, 20.dp, active = player.shuffle, onClick = vm::toggleShuffle)
                TonalIcon(Icons.Rounded.SkipPrevious, "Предыдущий трек", 56.dp, 28.dp, onClick = vm::previous)
                Fab(88.dp, 72.dp, 28)
                TonalIcon(Icons.Rounded.SkipNext, "Следующий трек", 56.dp, 28.dp, onClick = vm::next)
                TonalIcon(repeatIcon, "Повтор", 44.dp, 20.dp, active = player.repeatMode != Player.REPEAT_MODE_OFF, onClick = vm::cycleRepeat)
            }
        }
        Spacer(Modifier.height(gap))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            // «Далее» и кнопки — две карточки рядом.
            TonalCard(Modifier.weight(1.6f).height(92.dp), tone = 1, onClick = onQueue) {
                Text("Далее", color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                val next = player.upNext.firstOrNull()?.track
                Text(next?.title ?: "Очередь закончится", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                Text(next?.artist.orEmpty(), color = t.muted, fontSize = 12.sp, maxLines = 1)
            }
            TonalCard(Modifier.weight(1f).height(92.dp), tone = 2, onClick = onLyrics) {
                Icon(Icons.Rounded.FormatQuote, null, tint = t.text, modifier = Modifier.size(22.dp))
                Spacer(Modifier.height(4.dp))
                Text("Текст", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun TonalCard(modifier: Modifier, tone: Int, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val c = when (tone) {
        0 -> t.surface
        1 -> lerp(t.surface, ui.accent, if (t.isLight) 0.10f else 0.08f)
        else -> lerp(t.surfaceStrong, ui.accent, if (t.isLight) 0.18f else 0.14f)
    }
    Column(
        modifier.clip(RoundedCornerShape(32.dp)).background(c)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
        content = content,
    )
}
