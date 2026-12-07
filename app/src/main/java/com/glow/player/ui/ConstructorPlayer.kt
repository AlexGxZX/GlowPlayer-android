package com.glow.player.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.State
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontFamily
import com.glow.player.data.Arrange
import com.glow.player.data.Backdrop
import com.glow.player.data.CoverAnim
import com.glow.player.data.CoverFrame
import com.glow.player.data.FontChoice
import com.glow.player.data.HAlign
import com.glow.player.data.Knob
import com.glow.player.data.PlayShape
import com.glow.player.data.PlayerCard
import com.glow.player.data.PlayerStyle
import com.glow.player.data.TextFont
import com.glow.player.data.TextWeight
import com.glow.player.data.CoverShape
import com.glow.player.data.PlayerBg
import com.glow.player.data.PlayerBlock
import com.glow.player.data.ProgressKind
import com.glow.player.data.SideButton
import kotlin.math.PI
import kotlin.math.sin

/**
 * Свой экран плеера: блоки в выбранном порядке, своя форма обложки, вид прогресса,
 * кнопки по краям и фон. Цвета берутся из текущего стиля (или своей темы).
 * 2.0: раскладка и формы из [com.glow.player.data.PlayerStyle] (.glowplayer v2): место и рамка обложки,
 * толщина и ширина полоски, форма и размер кнопок, шрифт, «окно» вокруг блоков.
 */
@Composable
internal fun ConstructorPlayer(k: PK) = with(k) {
    val ui = LocalUi.current
    val t = ui.t
    val look = ui.look
    val ps = look.pstyle
    val engine = rememberBeatEngine(true, playing, if (ui.particles) ui.particleIntensity else 0f, ui.particleSyncMs)
    val tilt = rememberTilt(ps.coverAnim == CoverAnim.TILT && ui.animations)
    Box(Modifier.fillMaxSize().background(t.bg)) {
        PlayerBackdrop(k, engine)
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CIco(Icons.Rounded.KeyboardArrowDown, "Свернуть плеер", t.text, onClick = onClose)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    // 1.10: нажатие на название альбома открывает альбом.
                    Text(album, color = t.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.pressable(onClick = onAlbum).padding(vertical = 6.dp, horizontal = 8.dp))
                }
                CIco(Icons.Rounded.MoreVert, "Ещё", if (player.sleepAt != null) ui.accentText else t.text, onClick = onMore)
            }
            val blocks = look.visibleBlocks
            // Обложка стоит отдельно, подряд идущие остальные блоки — группой (её можно завернуть в «окно»).
            val groups = remember(blocks) {
                val g = mutableListOf<MutableList<PlayerBlock>>()
                blocks.forEach { b ->
                    if (b == PlayerBlock.COVER || g.isEmpty() || g.last().first() == PlayerBlock.COVER) g.add(mutableListOf(b)) else g.last().add(b)
                }
                g.map { it.toList() }
            }
            if (PlayerBlock.COVER !in blocks) Spacer(Modifier.weight(1f))
            groups.forEach { g ->
                if (g.first() == PlayerBlock.COVER) {
                    Spacer(Modifier.weight(0.4f))
                    val align = when (ps.coverAlign) { HAlign.START -> Alignment.Start; HAlign.END -> Alignment.End; HAlign.CENTER -> Alignment.CenterHorizontally }
                    Box(
                        Modifier.fillMaxWidth(look.coverSize.coerceIn(40, 100) / 100f).aspectRatio(1f).align(align)
                            .offset(y = ps.coverY.dp)
                            .coverAnim(ps.coverAnim, engine, tilt, ui.animations),
                    ) {
                        // Партиклы вокруг обложки — как в остальных плеерах (только если включены).
                        if (ps.particles) CoverParticles(playing, ui.palette.particles)
                        FramedCover(k, ps, engine)
                    }
                    Spacer(Modifier.weight(0.6f))
                } else {
                    CardWrap(ps.card) { g.forEach { b -> ConstructorBlock(k, b) } }
                }
            }
            Spacer(Modifier.weight(0.3f))
        }
    }
}

/** Шрифт названия из раскладки; null — как в стиле. */
@Composable
internal fun playerFont(f: TextFont): FontFamily? {
    val context = androidx.compose.ui.platform.LocalContext.current
    return when (f) {
        TextFont.STYLE -> null
        TextFont.SYSTEM -> fontFor(context, FontChoice.SYSTEM)
        TextFont.SERIF -> fontFor(context, FontChoice.SERIF)
        TextFont.MONO -> fontFor(context, FontChoice.MONO)
        TextFont.CONDENSED -> fontFor(context, FontChoice.CONDENSED)
    }
}

@Composable
private fun CardWrap(card: PlayerCard, content: @Composable ColumnScope.() -> Unit) {
    val t = LocalUi.current.t
    val shape = RoundedCornerShape(28.dp)
    val m = when (card) {
        PlayerCard.NONE -> Modifier
        PlayerCard.GLASS -> Modifier.liquidGlass(shape).padding(horizontal = 16.dp, vertical = 10.dp)
        PlayerCard.SOLID -> Modifier.clip(shape).background(t.surfaceStrong).padding(horizontal = 16.dp, vertical = 10.dp)
        PlayerCard.OUTLINE -> Modifier.border(1.5.dp, t.text.copy(alpha = 0.22f), shape).padding(horizontal = 16.dp, vertical = 10.dp)
    }
    Column(Modifier.fillMaxWidth().then(m), content = content)
}

/** Как «живёт» обложка: дыхание, бит, наклон. Вращение — внутри [ShapedCover]. */
@Composable
private fun Modifier.coverAnim(kind: CoverAnim, engine: BeatEngine, tilt: State<Offset>, animations: Boolean): Modifier {
    if (!animations) return this
    return when (kind) {
        CoverAnim.BREATHE -> {
            val tr = rememberInfiniteTransition(label = "breathe")
            val s by tr.animateFloat(1f, 1.035f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "breatheScale")
            this.graphicsLayer { scaleX = s; scaleY = s }
        }
        CoverAnim.BEAT -> this.graphicsLayer { val p = engine.pulse.floatValue; scaleX = 1f + 0.03f * p; scaleY = 1f + 0.03f * p }
        CoverAnim.TILT -> this.graphicsLayer { rotationY = tilt.value.x * 8f; rotationX = -tilt.value.y * 8f; cameraDistance = 12f * density }
        else -> this
    }
}

/** Обложка в рамке: свечение, тень, обводка, стекло, кольцо точек или «картина». */
@Composable
private fun BoxScope.FramedCover(k: PK, ps: PlayerStyle, engine: BeatEngine) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = coverShapeOf(ui.look.coverShape, ps.coverRadius, t.coverRadius)
    val accent = ui.accentText
    when (ps.coverFrame) {
        CoverFrame.NONE -> ShapedCover(k, Modifier.matchParentSize(), shape)
        CoverFrame.GLOW -> {
            Box(Modifier.matchParentSize().graphicsLayer { val p = engine.pulse.floatValue; scaleX = 1.16f + 0.05f * p; scaleY = 1.16f + 0.05f * p }
                .background(Brush.radialGradient(listOf(accent.copy(alpha = 0.55f * ui.glow.coerceIn(0.4f, 1.5f)), Color.Transparent))))
            ShapedCover(k, Modifier.matchParentSize(), shape)
        }
        CoverFrame.SHADOW -> ShapedCover(k, Modifier.matchParentSize().shadow(28.dp, shape, clip = false, ambientColor = Color.Black, spotColor = Color.Black), shape)
        CoverFrame.BORDER -> ShapedCover(k, Modifier.matchParentSize().border(3.dp, accent, shape).padding(3.dp), shape)
        CoverFrame.GLASS -> Box(Modifier.matchParentSize().liquidGlass(shape).padding(10.dp)) { ShapedCover(k, Modifier.matchParentSize(), shape) }
        CoverFrame.DOUBLE -> Box(Modifier.matchParentSize().border(2.dp, t.text.copy(alpha = 0.35f), shape).padding(8.dp).border(1.dp, accent.copy(alpha = 0.6f), shape).padding(6.dp)) {
            ShapedCover(k, Modifier.matchParentSize(), shape)
        }
        CoverFrame.DOTS -> {
            // Кольцо точек вокруг обложки, бегущая волна и пульс на бит (как в Material Glass).
            val tr = rememberInfiniteTransition(label = "dots")
            val phase by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "dotsPhase")
            val round = ui.look.coverShape == CoverShape.CIRCLE || ui.look.coverShape == CoverShape.VINYL
            Canvas(Modifier.matchParentSize()) {
                val n = 12
                val r = size.minDimension * 0.022f
                val pulse = engine.pulse.floatValue
                val pts = ArrayList<Offset>()
                if (round) {
                    val rr = size.minDimension / 2 - r
                    for (i in 0 until n * 4) { val a = i / (n * 4f) * 2 * PI; pts.add(Offset(center.x + rr * kotlin.math.cos(a).toFloat(), center.y + rr * sin(a).toFloat())) }
                } else {
                    val step = (size.width - 2 * r) / n
                    for (i in 0 until n) pts.add(Offset(r + i * step, r))
                    for (i in 0 until n) pts.add(Offset(size.width - r, r + i * step))
                    for (i in 0 until n) pts.add(Offset(size.width - r - i * step, size.height - r))
                    for (i in 0 until n) pts.add(Offset(r, size.height - r - i * step))
                }
                pts.forEachIndexed { i, p ->
                    val w = (sin((i.toFloat() / pts.size - phase) * 2 * PI * 2).toFloat() + 1f) / 2f
                    drawCircle(accent.copy(alpha = (0.25f + 0.6f * w * (0.5f + 0.5f * pulse)).coerceIn(0f, 1f)), r * (0.8f + 0.3f * w), p)
                }
            }
            ShapedCover(k, Modifier.matchParentSize().padding(26.dp), shape)
        }
    }
}

@Composable
private fun ColumnScope.ConstructorBlock(k: PK, b: PlayerBlock): Unit = with(k) {
    val ui = LocalUi.current
    val t = ui.t
    val look = ui.look
    val ps = look.pstyle
    when (b) {
        PlayerBlock.COVER -> Unit
        PlayerBlock.TITLE -> {
            val font = playerFont(ps.font)
            val weight = when (ps.weight) { TextWeight.REGULAR -> FontWeight.Normal; TextWeight.BOLD -> ui.traits.titleWeight; TextWeight.BLACK -> FontWeight.Black }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                val center = look.titleCenter
                // По центру: слева пустое место размером с кнопку «Избранное», чтобы текст стоял ровно посередине.
                if (center) Spacer(Modifier.size(48.dp))
                Column(Modifier.weight(1f), horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
                    Text(title, color = t.text, fontSize = ps.titleSize.sp, fontWeight = weight, fontFamily = font, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(artist, color = t.muted, fontSize = (ps.titleSize * 2 / 3).sp, fontFamily = font, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                CIco(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Избранное", if (liked) ui.accentText else t.text) { track?.let(vm::toggleFavorite) }
            }
        }
        PlayerBlock.WAVE -> {
            val p = rememberPosition(vm)
            NightWaveBars(track?.id ?: 0L, p.fraction, playing, Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 16.dp, vertical = 2.dp), ui.accentText)
        }
        PlayerBlock.PROGRESS -> Column(Modifier.fillMaxWidth(ps.progressWidth.coerceIn(50, 100) / 100f).align(Alignment.CenterHorizontally)) {
            val p = rememberPosition(vm)
            ConstructorSeek(look.progress, look.symbol, p.fraction, vm::seekTo, ui.accentText, t.text.copy(alpha = 0.18f), ps.progressThick, ps.knob)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(p.positionMs), color = t.muted, fontSize = 12.sp)
                Text(formatTime(p.durationMs), color = t.muted, fontSize = 12.sp)
            }
        }
        PlayerBlock.CONTROLS -> {
            val sc = ps.btnScale
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = when (ps.arrange) { Arrange.SPREAD -> Arrangement.SpaceBetween; else -> Arrangement.spacedBy(14.dp * sc, Alignment.CenterHorizontally) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (ps.arrange != Arrange.COMPACT) SideBtn(k, look.leftBtn, sc)
                CIco(Icons.Rounded.SkipPrevious, "Предыдущий трек", t.text, 36.dp * sc, 56.dp * sc, onClick = vm::previous)
                PlayButton(k, ps)
                CIco(Icons.Rounded.SkipNext, "Следующий трек", t.text, 36.dp * sc, 56.dp * sc, onClick = vm::next)
                if (ps.arrange != Arrange.COMPACT) SideBtn(k, look.rightBtn, sc)
            }
        }
        PlayerBlock.LINKS -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CIco(Icons.Rounded.FormatQuote, "Текст", t.muted, 24.dp, onClick = onLyrics)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { SleepLabel(player.sleepAt, player.sleepLabel) }
            CIco(Icons.Rounded.QueueMusic, "Очередь", t.muted, 24.dp, onClick = onQueue)
        }
        PlayerBlock.TECH -> {
            val tr = track
            if (tr != null) Text(
                listOfNotNull(
                    tr.mime.substringAfter('/').uppercase().takeIf { it.isNotBlank() },
                    tr.year.takeIf { it > 0 }?.toString(),
                    tr.genre.takeIf { it.isNotBlank() },
                    tr.folder.takeIf { it.isNotBlank() },
                ).joinToString(" · "),
                color = t.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) else Unit
        }
        PlayerBlock.NEXT -> {
            val next = remember(track?.id) {
                val q = vm.queueTracks()
                val i = q.indexOfFirst { it.id == track?.id }
                q.getOrNull(i + 1)
            }
            if (next != null) Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(t.radius)).background(t.surface.copy(alpha = 0.7f))
                    .pressable(onClick = onQueue).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverArt(next, Modifier.size(40.dp), RoundedCornerShape(10.dp), size = 120)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Дальше", color = t.muted, fontSize = 11.sp)
                    Text("${next.artist} — ${next.title}", color = t.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else Unit
        }
    }
}

/** Кнопка «Играть» всех форм: круг, пилюля, кольцо, квадрат, стеклянный шар, капля, только значок. */
@Composable
private fun PlayButton(k: PK, ps: PlayerStyle): Unit = with(k) {
    val ui = LocalUi.current
    val t = ui.t
    val size = ps.playSize.coerceIn(48, 110).dp
    val icon = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
    val desc = if (playing) "Пауза" else "Играть"
    when (ps.play) {
        PlayShape.ORB -> GlassOrbButton(vm::togglePlay, { 0f }, size = size) {
            Icon(icon, desc, tint = t.text, modifier = Modifier.size(size * 0.5f).align(Alignment.Center))
        }
        PlayShape.PLAIN -> Box(Modifier.size(size).pressable(bounded = false, haptic = true, onClick = vm::togglePlay), contentAlignment = Alignment.Center) {
            Icon(icon, desc, tint = t.text, modifier = Modifier.size(size * 0.62f))
        }
        PlayShape.RING -> Box(
            Modifier.size(size).pressable(bounded = false, haptic = true, onClick = vm::togglePlay).border(2.5.dp, ui.accentText, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, desc, tint = ui.accentText, modifier = Modifier.size(size * 0.5f)) }
        else -> {
            val shape: Shape = when (ps.play) {
                PlayShape.PILL -> RoundedCornerShape(50)
                PlayShape.SQUARE -> RoundedCornerShape(size * 0.22f)
                PlayShape.BLOB -> blobShape
                else -> CircleShape
            }
            val w = if (ps.play == PlayShape.PILL) size * 1.6f else size
            Box(
                Modifier.size(w, size).pressable(bounded = false, haptic = true, onClick = vm::togglePlay).clip(shape).background(t.primaryButton),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, desc, tint = t.onPrimaryButton, modifier = Modifier.size(size * 0.5f)) }
        }
    }
}

@Composable
private fun PlayerBackdrop(k: PK, engine: BeatEngine) {
    val ui = LocalUi.current
    val t = ui.t
    when (ui.look.playerBg) {
        PlayerBg.LIGHTS, PlayerBg.WAVES, PlayerBg.PARTICLES -> AnimatedBackdrop(
            kind = when (ui.look.playerBg) { PlayerBg.LIGHTS -> Backdrop.LIGHTS; PlayerBg.WAVES -> Backdrop.WAVES; else -> Backdrop.PARTICLES },
            colors = ui.palette.visual, bg = t.bg, bitmap = k.bitmap, engine = engine,
            strength = ui.glow.coerceAtLeast(0.45f), running = ui.animations,
        )
        PlayerBg.IMAGE -> ui.playerBackground?.let { CustomBackground(it, ui.bgDim.coerceAtLeast(0.3f), ui.bgBlur) }
            ?: AmbientBackdrop(ui.accent, ui.glow)
        PlayerBg.BLUR -> {
            // Размытая обложка готовится один раз в фоне.
            val src = k.bitmap
            val blurred by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, src) {
                value = if (src == null) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    runCatching { preBlur(src.asAndroidBitmap(), 60f).asImageBitmap() }.getOrNull()
                }
            }
            val bmp = blurred
            if (bmp != null) {
                Image(
                    bmp, null,
                    Modifier.fillMaxSize().graphicsLayer { scaleX = 1.3f; scaleY = 1.3f },
                    contentScale = ContentScale.Crop,
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                )
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(t.bg.copy(alpha = 0.45f), t.bg.copy(alpha = 0.85f)))))
            }
        }
        PlayerBg.GRADIENT -> Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(lerp(t.bg, ui.accent, 0.45f), lerp(t.bg, ui.accent, 0.12f), t.bg)),
            ),
        )
        PlayerBg.STYLE -> AmbientBackdrop(ui.accent, ui.glow)
    }
}

/** Карточка с ушками для формы обложки «С ушками». */
private val earsShape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    val ear = w * 0.12f
    val r = w * 0.08f
    moveTo(0f, ear + r)
    quadraticTo(0f, ear, r, ear)
    lineTo(w * 0.10f, ear); lineTo(w * 0.16f, 0f); lineTo(w * 0.30f, ear)
    lineTo(w * 0.70f, ear); lineTo(w * 0.84f, 0f); lineTo(w * 0.90f, ear)
    lineTo(w - r, ear); quadraticTo(w, ear, w, ear + r)
    lineTo(w, h - r); quadraticTo(w, h, w - r, h)
    lineTo(r, h); quadraticTo(0f, h, 0f, h - r)
    close()
}

/** Капля: мягкая неровная форма. */
internal val blobShape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    moveTo(w * 0.5f, 0f)
    cubicTo(w * 0.86f, 0f, w, h * 0.18f, w, h * 0.48f)
    cubicTo(w, h * 0.82f, w * 0.8f, h, w * 0.5f, h)
    cubicTo(w * 0.16f, h, 0f, h * 0.86f, 0f, h * 0.54f)
    cubicTo(0f, h * 0.2f, w * 0.16f, 0f, w * 0.5f, 0f)
    close()
}

private val hexShape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    moveTo(w * 0.25f, 0f); lineTo(w * 0.75f, 0f); lineTo(w, h * 0.5f)
    lineTo(w * 0.75f, h); lineTo(w * 0.25f, h); lineTo(0f, h * 0.5f)
    close()
}

/** Форма обложки по выбору; radius ≥ 0 — своё скругление для «Скруглённой». */
internal fun coverShapeOf(kind: CoverShape, radius: Int, styleRadius: Dp): Shape = when (kind) {
    CoverShape.SQUARE -> RectangleShape
    CoverShape.CIRCLE, CoverShape.VINYL -> CircleShape
    CoverShape.EARS -> earsShape
    CoverShape.BLOB -> blobShape
    CoverShape.HEX -> hexShape
    CoverShape.ARCH -> RoundedCornerShape(topStartPercent = 50, topEndPercent = 50, bottomEndPercent = 6, bottomStartPercent = 6)
    CoverShape.SQUIRCLE -> RoundedCornerShape(32)
    CoverShape.ROUNDED -> RoundedCornerShape(if (radius >= 0) radius.dp else styleRadius)
}

@Composable
private fun ShapedCover(k: PK, modifier: Modifier, shape: Shape) = with(k) {
    val ui = LocalUi.current
    val t = ui.t
    val gestures = Modifier.swipeTracks(vm::next, vm::previous).coverGestures(liked, { track?.let(vm::toggleFavorite) }, onQueue)
    val spin = ui.look.coverShape == CoverShape.CIRCLE && ui.look.pstyle.coverAnim == CoverAnim.ROTATE
    when {
        ui.look.coverShape == CoverShape.VINYL -> {
            // Пластинка: крутится, пока играет; бороздки и наклейка-обложка в центре.
            // Крутится, пока играет, и останавливается там, где была пауза.
            val rot = remember { androidx.compose.animation.core.Animatable(0f) }
            androidx.compose.runtime.LaunchedEffect(playing, ui.animations) {
                if (playing && ui.animations) {
                    while (true) rot.animateTo(rot.value + 360f, tween(6000, easing = LinearEasing))
                }
            }
            Box(modifier.then(gestures).graphicsLayer { rotationZ = rot.value % 360f }, contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2
                    drawCircle(Color(0xFF111114), r)
                    for (i in 1..14) drawCircle(Color.White.copy(alpha = 0.035f + (i % 3) * 0.01f), r * (0.42f + i * 0.04f), style = Stroke(1f))
                    drawArc(Color.White.copy(alpha = 0.08f), -60f, 40f, false, Offset(center.x - r * 0.9f, center.y - r * 0.9f), Size(r * 1.8f, r * 1.8f), style = Stroke(r * 0.12f))
                }
                CoverArt(track, Modifier.fillMaxSize(0.4f), CircleShape, bitmap = bitmap, size = 400)
                Box(Modifier.size(10.dp).clip(CircleShape).background(t.bg))
            }
        }
        spin -> {
            // 2.0: круглая обложка вращается, пока играет.
            val rot = remember { androidx.compose.animation.core.Animatable(0f) }
            androidx.compose.runtime.LaunchedEffect(playing, ui.animations) {
                if (playing && ui.animations) {
                    while (true) rot.animateTo(rot.value + 360f, tween(12000, easing = LinearEasing))
                }
            }
            CoverArt(track, modifier.then(gestures).graphicsLayer { rotationZ = rot.value % 360f }, shape, bitmap = bitmap, size = 768)
        }
        else -> CoverArt(track, modifier.then(gestures), shape, bitmap = bitmap, size = 768)
    }
}

@Composable
private fun SideBtn(k: PK, b: SideButton, sc: Float = 1f) = with(k) {
    val ui = LocalUi.current
    val t = ui.t
    val i = 24.dp * sc
    val bx = 48.dp * sc
    when (b) {
        SideButton.SHUFFLE -> CIco(Icons.Rounded.Shuffle, "Перемешать", if (player.shuffle) ui.accentText else t.muted, i, bx, onClick = vm::toggleShuffle)
        SideButton.REPEAT -> CIco(
            if (player.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Повтор",
            if (player.repeatMode != Player.REPEAT_MODE_OFF) ui.accentText else t.muted, i, bx, onClick = vm::cycleRepeat,
        )
        SideButton.LIKE -> CIco(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Избранное", if (liked) ui.accentText else t.muted, i, bx) { track?.let(vm::toggleFavorite) }
        SideButton.QUEUE -> CIco(Icons.Rounded.QueueMusic, "Очередь", t.muted, i, bx, onClick = onQueue)
        SideButton.LYRICS -> CIco(Icons.Rounded.FormatQuote, "Текст", t.muted, i, bx, onClick = onLyrics)
        SideButton.NONE -> Spacer(Modifier.size(bx))
    }
}

@Composable
private fun CIco(icon: ImageVector, desc: String, tint: Color, size: Dp = 24.dp, box: Dp = 48.dp, onClick: () -> Unit) {
    var hint by remember { mutableStateOf(false) }
    Box(Modifier.size(box).pressable(bounded = false, onLongClick = { hint = true }, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(size))
        HintBubble(desc, hint) { hint = false }
    }
}

/** Перемотка всех видов: линия, волна, точки, лапка, свой символ; 2.0 — толстая, сегменты, светящаяся, точечный дисплей. */
@Composable
internal fun ConstructorSeek(
    kind: ProgressKind, symbol: String, progress: Float, onSeek: (Float) -> Unit, played: Color, rest: Color,
    thick: Int = 4, knob: Knob = Knob.DOT,
) {
    val ui = LocalUi.current
    val measurer = rememberTextMeasurer()
    Canvas(
        Modifier
            .fillMaxWidth()
            .height((24 + thick * 2).coerceAtLeast(36).dp)
            .graphicsLayer()
            .pointerInput(Unit) { detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> onSeek((c.position.x / size.width).coerceIn(0f, 1f)) } },
    ) {
        val y = size.height / 2
        val x = size.width * progress.coerceIn(0f, 1f)
        val sw = thick.coerceIn(2, 14).dp.toPx()
        fun drawKnob() {
            when (knob) {
                Knob.NONE -> Unit
                Knob.DOT -> drawCircle(played, sw / 2 + 5.dp.toPx(), Offset(x, y))
                Knob.RING -> { drawCircle(ui.t.bg, sw / 2 + 5.dp.toPx(), Offset(x, y)); drawCircle(played, sw / 2 + 5.dp.toPx(), Offset(x, y), style = Stroke(2.5.dp.toPx())) }
                Knob.BAR -> drawLine(played, Offset(x, y - sw - 6.dp.toPx()), Offset(x, y + sw + 6.dp.toPx()), 3.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        fun line(w: Float) {
            drawLine(rest, Offset(0f, y), Offset(size.width, y), w, cap = StrokeCap.Round)
            drawLine(played, Offset(0f, y), Offset(x, y), w, cap = StrokeCap.Round)
        }
        when (kind) {
            ProgressKind.LINE -> { line(sw); drawKnob() }
            ProgressKind.BAR -> { line(sw * 2.2f); drawKnob() }
            ProgressKind.GLOW -> {
                drawLine(rest, Offset(0f, y), Offset(size.width, y), sw, cap = StrokeCap.Round)
                for (g in 3 downTo 1) drawLine(played.copy(alpha = 0.12f * g), Offset(0f, y), Offset(x, y), sw * (1f + g * 1.2f), cap = StrokeCap.Round)
                drawLine(played, Offset(0f, y), Offset(x, y), sw, cap = StrokeCap.Round)
                drawCircle(played.copy(alpha = 0.3f), sw * 3f, Offset(x, y))
                drawKnob()
            }
            ProgressKind.SEGMENTS -> {
                val n = 24
                val gap = 3.dp.toPx()
                val w = (size.width - gap * (n - 1)) / n
                for (i in 0 until n) {
                    val sx = i * (w + gap)
                    drawLine(if (sx + w / 2 <= x) played else rest, Offset(sx, y), Offset(sx + w, y), sw, cap = StrokeCap.Butt)
                }
            }
            ProgressKind.BLOCKS -> {
                val cell = (sw * 1.4f).coerceAtLeast(5.dp.toPx())
                val n = (size.width / cell).toInt().coerceAtLeast(10)
                val c = size.width / n
                for (i in 0 until n) for (row in -1..1) {
                    val cx = c * (i + 0.5f)
                    drawCircle(if (cx <= x) played else rest, c * 0.32f, Offset(cx, y + row * c))
                }
            }
            ProgressKind.WAVE -> {
                drawLine(rest, Offset(x, y), Offset(size.width, y), sw, cap = StrokeCap.Round)
                val path = Path()
                var px = 0f
                path.moveTo(0f, y)
                val amp = 4.dp.toPx()
                val len = 22.dp.toPx()
                while (px < x) {
                    px += 2f
                    path.lineTo(px.coerceAtMost(x), y + amp * sin(px / len * 2 * PI).toFloat())
                }
                drawPath(path, played, style = Stroke(sw, cap = StrokeCap.Round))
                drawKnob()
            }
            ProgressKind.DOTS -> {
                val n = 40
                for (i in 0 until n) {
                    val dx = size.width * (i + 0.5f) / n
                    drawCircle(if (dx <= x) played else rest, if (dx <= x) sw * 0.65f else sw * 0.5f, Offset(dx, y))
                }
            }
            ProgressKind.PAW -> {
                line(sw)
                val r = 12.dp.toPx()
                val cx = x.coerceIn(r, size.width - r)
                drawCircle(lerp(ui.t.bg, played, 0.25f), r, Offset(cx, y))
                drawPaw(Offset(cx, y + r * 0.3f), r * 0.78f, played)
            }
            ProgressKind.SYMBOL -> {
                line(sw)
                val layout = measurer.measure(symbol.take(2).ifBlank { "●" }, TextStyle(color = played, fontSize = 22.sp, fontWeight = FontWeight.Bold))
                val tx = (x - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width)
                drawText(layout, topLeft = Offset(tx, y - layout.size.height / 2f))
            }
        }
    }
}
