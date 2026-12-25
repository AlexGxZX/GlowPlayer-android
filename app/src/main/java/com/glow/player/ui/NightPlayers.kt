package com.glow.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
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

/*
 * Экраны плеера ночных стилей. Общая основа: ночное небо, крупная обложка (или нарисованная сцена),
 * псевдо-волна, перемотка с лапкой и пять кнопок. Отличаются рамкой обложки и деталями.
 */

@Composable
internal fun NightPlayer(k: PK) {
    when (LocalUi.current.style) {
        AppStyle.FAIRY_TALE -> FairyTalePlayer(k)
        AppStyle.KITTY -> KittyPlayer(k)
        AppStyle.NIGHT_CASTLE -> CastlePlayer(k)
        else -> MoonCatPlayer(k)
    }
}

// ------------------------------------------------------------------ общие детали

private val PK.playIcon get() = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
private val PK.playDesc get() = if (playing) "Пауза" else "Играть"
private val PK.repeatIcon get() = if (player.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat

@Composable
private fun NightScreen(bottomClouds: Boolean = true, decor: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Box(Modifier.fillMaxSize().background(t.bg)) {
        ui.background?.let { CustomBackground(it, ui.bgDim, ui.bgBlur) }
        // Одно небо на экран (раньше было два слоя — лишняя работа каждый кадр).
        NightSky(Modifier.fillMaxSize(), clouds = bottomClouds)
        if (bottomClouds) {
            // Облака внизу экрана, как на макетах.
            Canvas(Modifier.fillMaxSize()) {
                val c = lerp(t.surface, ui.accent, 0.10f)
                drawCloud(Offset(size.width * 0.12f, size.height * 0.96f), size.width * 0.6f, c.copy(alpha = 0.7f))
                drawCloud(Offset(size.width * 0.86f, size.height * 0.98f), size.width * 0.55f, c.copy(alpha = 0.6f))
            }
        }
        decor()
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 26.dp, vertical = 12.dp),
            content = content,
        )
    }
}

@Composable
private fun NIco(icon: ImageVector, desc: String, tint: Color, size: Dp = 26.dp, box: Dp = 48.dp, onClick: () -> Unit) {
    var hint by remember { mutableStateOf(false) }
    Box(Modifier.size(box).tourSpot(spotOf(desc)).pressable(bounded = false, onLongClick = { hint = true }, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(size))
        HintBubble(desc, hint) { hint = false }
    }
}

@Composable
private fun PK.NightTop(back: ImageVector = Icons.Rounded.KeyboardArrowDown, middle: (@Composable () -> Unit)? = null) {
    val ui = LocalUi.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        NIco(back, "Свернуть плеер", ui.t.text.copy(alpha = 0.85f), onClick = onClose)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { middle?.invoke() }
        NIco(Icons.Rounded.MoreVert, "Ещё", if (player.sleepAt != null) ui.accentText else ui.t.text.copy(alpha = 0.85f), onClick = onMore)
    }
}

/** Обложка или нарисованная сцена — по настройке. */
@Composable
private fun PK.NightArt(modifier: Modifier, shape: Shape, castle: Boolean = false) {
    val ui = LocalUi.current
    val gestures = Modifier.fillMaxSize().styleCoverMotion(playing).swipeTracks(vm::next, vm::previous).coverGestures(liked, { track?.let(vm::toggleFavorite) }, onQueue)
    Box(modifier, contentAlignment = Alignment.Center) {
        CoverParticles(playing, ui.palette.particles)
        if (ui.nightScene) {
            NightScene(gestures.clip(shape).background(lerp(ui.t.bg, ui.accent, 0.08f)), castle)
        } else {
            CoverArt(track, gestures, shape, bitmap = bitmap, size = 768)
        }
    }
}

@Composable
private fun PK.TitleRow(titleSize: Int = 26) {
    val ui = LocalUi.current
    val t = ui.t
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = t.text, fontSize = titleSize.sp, fontWeight = ui.traits.titleWeight, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
            Text(artist, color = t.muted, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        NIco(
            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            if (liked) "Убрать из избранного" else "В избранное",
            if (liked) ui.accentText else t.text.copy(alpha = 0.85f), 28.dp,
        ) { track?.let(vm::toggleFavorite) }
    }
}

/** Волна и перемотка с лапкой. */
@Composable
private fun PK.NightProgress() {
    val ui = LocalUi.current
    val t = ui.t
    val p = rememberPosition(vm)
    val col = lerp(ui.accentText, t.text, 0.15f)
    NightWaveBars(track?.id ?: 0L, p.fraction, playing, Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 30.dp), col)
    Spacer(Modifier.height(10.dp))
    PawSeekBar(p.fraction, vm::seekTo, col, t.text.copy(alpha = 0.18f))
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatTime(p.positionMs), color = t.muted, fontSize = 13.sp)
        Text(formatTime(p.durationMs), color = t.muted, fontSize = 13.sp)
    }
}

/** Перемотка: тонкая дорожка, ручка — кошачья лапка. */
@Composable
internal fun PawSeekBar(progress: Float, onSeek: (Float) -> Unit, played: Color, rest: Color, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    Canvas(
        modifier
            .fillMaxWidth()
            .height(34.dp)
            .graphicsLayer()
            .pointerInput(Unit) { detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> onSeek((c.position.x / size.width).coerceIn(0f, 1f)) } },
    ) {
        val y = size.height / 2
        val r = 12.dp.toPx()
        val x = (size.width * progress).coerceIn(r, size.width - r)
        drawLine(rest, Offset(0f, y), Offset(size.width, y), 4.dp.toPx(), cap = StrokeCap.Round)
        drawLine(played, Offset(0f, y), Offset(x, y), 4.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(lerp(ui.t.bg, played, 0.25f), r, Offset(x, y))
        drawPaw(Offset(x, y + r * 0.3f), r * 0.78f, played)
    }
}

/** Пять кнопок. playButton — своя кнопка «играть» у стиля. */
@Composable
private fun PK.NightControls(playButton: @Composable () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val ink = t.text.copy(alpha = 0.9f)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        NIco(Icons.Rounded.Shuffle, "Перемешать", if (player.shuffle) ui.accentText else t.muted, 24.dp, onClick = vm::toggleShuffle)
        NIco(Icons.Rounded.SkipPrevious, "Предыдущий трек", ink, 38.dp, 58.dp, onClick = vm::previous)
        playButton()
        NIco(Icons.Rounded.SkipNext, "Следующий трек", ink, 38.dp, 58.dp, onClick = vm::next)
        NIco(repeatIcon, "Повтор", if (player.repeatMode != Player.REPEAT_MODE_OFF) ui.accentText else t.muted, 24.dp, onClick = vm::cycleRepeat)
    }
}

/** Play в тонком кольце. */
@Composable
private fun PK.RingPlay() {
    val ui = LocalUi.current
    Box(
        Modifier.size(78.dp).pressable(bounded = false, haptic = true, onClick = vm::togglePlay)
            .clip(CircleShape).background(ui.t.surface.copy(alpha = 0.6f)).border(1.5.dp, ui.accentText.copy(alpha = 0.45f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(playIcon, playDesc, tint = ui.accentText, modifier = Modifier.size(38.dp)) }
}

/** Нижние ссылки «Текст» и «Очередь». */
@Composable
private fun PK.NightLinks() {
    val ui = LocalUi.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        NIco(Icons.Rounded.FormatQuote, "Текст", ui.t.muted, 24.dp, onClick = onLyrics)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { SleepLabel(player.sleepAt, player.sleepLabel) }
        NIco(Icons.Rounded.QueueMusic, "Очередь", ui.t.muted, 24.dp, onClick = onQueue)
    }
}

// ------------------------------------------------------------------ Лунный кот

@Composable
private fun MoonCatPlayer(k: PK) = with(k) {
    val ui = LocalUi.current
    val t = ui.t
    NightScreen {
        NightTop(middle = { Text(album.ifBlank { "Ночной эфир" }, color = t.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) })
        Spacer(Modifier.weight(0.25f))
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            NightArt(Modifier.fillMaxSize().padding(top = 18.dp), RoundedCornerShape(t.coverRadius))
            // Кот спит прямо на обложке.
            if (!ui.nightScene) Canvas(Modifier.fillMaxWidth().height(40.dp)) {
                drawSleepingCat(size.width * 0.76f, size.height * 0.98f, size.height * 2.3f, lerp(t.bg, Color.Black, 0.35f), eye = lerp(ui.accent, Color.White, 0.45f).copy(alpha = 0.7f))
            }
        }
        Spacer(Modifier.weight(0.3f))
        TitleRow()
        Spacer(Modifier.height(12.dp))
        NightProgress()
        Spacer(Modifier.height(10.dp))
        NightControls { RingPlay() }
        Spacer(Modifier.weight(0.25f))
        NightLinks()
    }
}

// ------------------------------------------------------------------ Сказка

@Composable
private fun FairyTalePlayer(k: PK) = with(k) {
    val ui = LocalUi.current
    val t = ui.t
    val ink = lerp(ui.accent, Color.White, 0.35f)
    NightScreen {
        NightTop(middle = {
            Canvas(Modifier.size(24.dp)) { drawPaw(Offset(size.width / 2, size.height * 0.62f), size.width * 0.42f, ink.copy(alpha = 0.8f)) }
        })
        Spacer(Modifier.weight(0.2f))
        // Обложка в «окне»: рамка, занавеска слева и звезда на ниточке.
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val shape = RoundedCornerShape(t.coverRadius)
            NightArt(Modifier.fillMaxSize().border(2.dp, ink.copy(alpha = 0.45f), shape), shape, castle = true)
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val curtain = androidx.compose.ui.graphics.Path().apply {
                    moveTo(0f, 0f)
                    lineTo(w * 0.24f, 0f)
                    cubicTo(w * 0.16f, h * 0.3f, w * 0.10f, h * 0.5f, w * 0.15f, h * 0.62f)
                    cubicTo(w * 0.10f, h * 0.8f, w * 0.05f, h * 0.92f, 0f, h)
                    close()
                }
                drawPath(curtain, Brush.horizontalGradient(listOf(lerp(t.surface, ui.accent, 0.35f).copy(alpha = 0.9f), lerp(t.surface, ui.accent, 0.2f).copy(alpha = 0.55f)), 0f, w * 0.24f))
                drawLine(ink.copy(alpha = 0.6f), Offset(w * 0.82f, 0f), Offset(w * 0.82f, h * 0.18f), 1.dp.toPx())
                drawSparkle(Offset(w * 0.82f, h * 0.21f), 9.dp.toPx(), ink)
            }
        }
        Spacer(Modifier.weight(0.3f))
        TitleRow(28)
        Spacer(Modifier.height(10.dp))
        NightProgress()
        Spacer(Modifier.height(8.dp))
        NightControls { RingPlay() }
        Spacer(Modifier.weight(0.25f))
        NightLinks()
    }
}

// ------------------------------------------------------------------ Котик

/** Карточка с кошачьими ушками сверху. */
private val earsCardShape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    val earH = w * 0.11f
    val r = w * 0.08f
    moveTo(0f, earH + r)
    quadraticTo(0f, earH, r, earH)
    lineTo(w * 0.12f, earH)
    lineTo(w * 0.17f, 0f)
    lineTo(w * 0.30f, earH)
    lineTo(w * 0.70f, earH)
    lineTo(w * 0.83f, 0f)
    lineTo(w * 0.88f, earH)
    lineTo(w - r, earH)
    quadraticTo(w, earH, w, earH + r)
    lineTo(w, h - r)
    quadraticTo(w, h, w - r, h)
    lineTo(r, h)
    quadraticTo(0f, h, 0f, h - r)
    close()
}

/**
 * Круглая кнопка с ушками. Круг и ушки объединяются в один контур (Union):
 * раньше они были подконтурами одного пути, и в местах перекрытия заливка инвертировалась.
 */
internal val earsCircleShape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    val ear = h * 0.2f
    val head = androidx.compose.ui.graphics.Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(0f, ear, w, h))
    }
    val earL = androidx.compose.ui.graphics.Path().apply {
        moveTo(w * 0.12f, h * 0.45f)
        lineTo(w * 0.18f, 0f)
        lineTo(w * 0.46f, ear + h * 0.05f)
        close()
    }
    val earR = androidx.compose.ui.graphics.Path().apply {
        moveTo(w * 0.88f, h * 0.45f)
        lineTo(w * 0.82f, 0f)
        lineTo(w * 0.54f, ear + h * 0.05f)
        close()
    }
    val ears = androidx.compose.ui.graphics.Path.combine(androidx.compose.ui.graphics.PathOperation.Union, earL, earR)
    addPath(androidx.compose.ui.graphics.Path.combine(androidx.compose.ui.graphics.PathOperation.Union, head, ears))
}

@Composable
private fun KittyPlayer(k: PK) = with(k) {
    val ui = LocalUi.current
    val t = ui.t
    val ink = lerp(ui.accent, Color.White, 0.3f)
    NightScreen(decor = {
        Canvas(Modifier.fillMaxSize()) {
            drawPaw(Offset(size.width * 0.12f, size.height * 0.93f), 16.dp.toPx(), ink.copy(alpha = 0.35f))
            drawPaw(Offset(size.width * 0.9f, size.height * 0.95f), 10.dp.toPx(), ink.copy(alpha = 0.3f))
        }
    }) {
        NightTop()
        Spacer(Modifier.weight(0.15f))
        Box(
            Modifier.fillMaxWidth().clip(earsCardShape).background(t.surface.copy(alpha = 0.75f))
                .border(1.5.dp, ink.copy(alpha = 0.35f), earsCardShape).padding(start = 14.dp, end = 14.dp, top = 46.dp, bottom = 14.dp),
        ) {
            NightArt(Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(t.coverRadius))
        }
        Spacer(Modifier.weight(0.25f))
        TitleRow()
        Spacer(Modifier.height(10.dp))
        NightProgress()
        Spacer(Modifier.height(8.dp))
        NightControls {
            Box(
                Modifier.size(84.dp, 92.dp).pressable(bounded = false, haptic = true, onClick = vm::togglePlay)
                    .clip(earsCircleShape).background(t.primaryButton),
                contentAlignment = Alignment.BottomCenter,
            ) { Icon(playIcon, playDesc, tint = t.onPrimaryButton, modifier = Modifier.padding(bottom = 22.dp).size(38.dp)) }
        }
        Spacer(Modifier.weight(0.2f))
        NightLinks()
    }
}

// ------------------------------------------------------------------ Ночной замок

@Composable
private fun CastlePlayer(k: PK) = with(k) {
    val ui = LocalUi.current
    val t = ui.t
    NightScreen(bottomClouds = false) {
        // Замок — в шапке медиатеки и в нарисованной сцене; в плеере только луна, чтобы ничего не мешало.
        NightTop(middle = {
            Canvas(Modifier.size(34.dp)) { drawMoon(Offset(size.width * 0.5f, size.height * 0.5f), size.width * 0.32f, lerp(ui.accent, Color.White, 0.35f), glow = 0.25f) }
        })
        Spacer(Modifier.weight(0.25f))
        Box(Modifier.fillMaxWidth(0.88f).aspectRatio(1f).align(Alignment.CenterHorizontally)) {
            NightArt(Modifier.fillMaxSize(), RoundedCornerShape(t.coverRadius), castle = true)
            // Звёздочка-значок в углу обложки.
            Box(
                Modifier.align(Alignment.BottomEnd).padding(10.dp).size(30.dp).clip(CircleShape).background(t.bg.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(16.dp)) { drawSparkle(Offset(size.width / 2, size.height / 2), size.width / 2, ui.accentText) }
            }
        }
        Spacer(Modifier.weight(0.3f))
        TitleRow()
        Spacer(Modifier.height(10.dp))
        NightProgress()
        Spacer(Modifier.height(8.dp))
        NightControls {
            Box(
                Modifier.size(width = 96.dp, height = 64.dp).pressable(bounded = false, haptic = true, onClick = vm::togglePlay)
                    .clip(RoundedCornerShape(32.dp)).background(t.primaryButton),
                contentAlignment = Alignment.Center,
            ) { Icon(playIcon, playDesc, tint = t.onPrimaryButton, modifier = Modifier.size(36.dp)) }
        }
        Spacer(Modifier.weight(0.45f))
        NightLinks()
    }
}

// ------------------------------------------------------------------ строка трека

/** Строка трека в ночных стилях: обложка в рамке, играющий трек подсвечен, справа — созвездие. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun NightTrackRow(
    track: com.glow.player.data.Track,
    current: Boolean,
    playing: Boolean,
    onLongClick: (() -> Unit)?,
    checked: Boolean?,
    onClick: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = RoundedCornerShape(t.radius)
    Row(
        Modifier
            .fillMaxWidth()
            .height(72.dp)
            .clip(shape)
            .then(if (current) Modifier.background(t.surface.copy(alpha = 0.85f)).border(1.dp, ui.accentText.copy(alpha = 0.4f), shape) else Modifier)
            .combinedClickable(onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val cs = RoundedCornerShape(12.dp)
        Box(Modifier.size(54.dp).border(1.dp, t.line, cs).padding(1.dp)) {
            CoverArt(track, Modifier.fillMaxSize(), cs, size = 144)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, color = if (current) ui.accentText else t.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        when {
            checked != null -> CheckMark(checked)
            current -> PlayingConstellation(ui.accentText, playing, Modifier.size(26.dp))
            else -> Text(formatTime(track.durationMs), color = t.muted, fontSize = 13.sp)
        }
    }
}
