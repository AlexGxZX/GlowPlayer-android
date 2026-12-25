package com.glow.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.glow.player.MainViewModel
import com.glow.player.PlayerUi
import com.glow.player.Position
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.data.AppStyle
import com.glow.player.data.CoverMotion
import com.glow.player.data.CoverStyle
import androidx.compose.animation.core.animateFloatAsState
import kotlinx.coroutines.delay
import com.glow.player.data.ProgressStyle
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.LaunchedEffect
import com.glow.player.data.Diag
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun PlayerScreen(
    vm: MainViewModel,
    player: PlayerUi,
    bitmap: ImageBitmap?,
    liked: Boolean,
    onClose: () -> Unit,
    onQueue: () -> Unit,
    onMore: () -> Unit,
    onLyrics: () -> Unit = {},
    onOpenAlbum: () -> Unit = {},
) {
    val ui = LocalUi.current
    // Диагностика: какой экран выбран и какие настройки видит плеер (пишется в журнал при смене).
    LaunchedEffect(ui.style, ui.layout.minimal, ui.layout.motion, ui.look.customPlayer, ui.night, ui.md3) {
        val branch = when {
            ui.look.customPlayer -> "свой конструктор"
            formFor(ui.style) != null -> "форма стиля"
            ui.style == AppStyle.SWISS || ui.style == AppStyle.GLASS -> ui.style.name
            ui.layout.minimal || ui.traits.minimal -> "минимал"
            ui.night -> "ночной"
            ui.md3 -> "MD3"
            else -> "аура"
        }
        Diag.log("плеер", "стиль=${ui.style.name}, ветка=$branch, минимал=${ui.layout.minimal}, движение=${ui.layout.motion.name}, анимации=${ui.animations}")
    }
    // Свой экран плеера (Настройки → Конструктор плеера) — для любого стиля.
    if (ui.look.customPlayer) {
        ConstructorPlayer(PK(vm, player, bitmap, liked, onClose, onQueue, onMore, onLyrics, onOpenAlbum))
        return
    }
    // 1.7: стили без своего экрана получают свою раскладку (StyleForms.kt).
    formFor(ui.style)?.let { spec ->
        FormPlayer(spec, vm, player, bitmap, liked, onClose, onMore, onQueue, onLyrics)
        return
    }
    when (ui.style) {
        AppStyle.SWISS -> SwissPlayer(vm, player, bitmap, liked, onClose, onQueue, onMore, onLyrics)
        AppStyle.GLASS -> GlassPlayer(vm, player, bitmap, liked, onClose, onQueue, onMore, onLyrics)
        // 20 минималистичных стилей — у каждого свой экран.
        // Переключатель «Минималистичный режим» из настроек работает для любого стиля.
        else -> if (ui.layout.minimal || ui.traits.minimal) MinimalPlayer(PK(vm, player, bitmap, liked, onClose, onQueue, onMore, onLyrics))
        else if (ui.night) NightPlayer(PK(vm, player, bitmap, liked, onClose, onQueue, onMore, onLyrics))
        else if (ui.md3) Md3Player(PK(vm, player, bitmap, liked, onClose, onQueue, onMore, onLyrics))
        else AuraPlayer(vm, player, bitmap, liked, onClose, onQueue, onMore, onLyrics)
    }
}

/** Позиция читается только внутри этих маленьких блоков — остальной экран не перерисовывается каждые 400 мс. */
@Composable
internal fun rememberPosition(vm: MainViewModel): Position {
    val p by vm.position.collectAsStateWithLifecycle()
    return p
}

@Composable
internal fun AuraProgress(vm: MainViewModel, style: ProgressStyle = ProgressStyle.LINE, seed: Long = 0L, holo: Boolean = false, organic: Boolean = false) {
    val ui = LocalUi.current
    val t = ui.t
    val pos = rememberPosition(vm)
    val tr = ui.traits
    if (tr.dotProgress || tr.lineProgress) {
        val rest = if (t.isLight) Color(0x26000000) else Color(0x26FFFFFF)
        if (tr.dotProgress) DotSeekBar(pos.fraction, vm::seekTo, ui.accent, rest)
        else HairlineSeekBar(pos.fraction, vm::seekTo, t.text, rest)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(pos.positionMs), color = t.muted, fontSize = 12.sp, fontFamily = if (tr.dotProgress) androidx.compose.ui.text.font.FontFamily.Monospace else null)
            Text(formatTime(pos.durationMs), color = t.muted, fontSize = 12.sp, fontFamily = if (tr.dotProgress) androidx.compose.ui.text.font.FontFamily.Monospace else null)
        }
        return
    }
    if (organic && style == ProgressStyle.LINE) {
        OrganicProgress(pos.fraction, vm::seekTo, color = ui.palette.progress, rest = t.line, thumb = t.text, animate = ui.animations)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(pos.positionMs), color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(formatTime(pos.durationMs), color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        return
    }
    val fill = when (ui.style) {
        AppStyle.PREMIUM -> ui.accent
        AppStyle.DYNAMIC -> ui.palette.progress
        AppStyle.MATERIAL_GLASS -> lerp(ui.glassTint, Color.White, 0.35f)
        else -> t.text
    }
    val track = if (t.isLight) Color(0x1F000000) else Color(0x1FFFFFFF)
    when (style) {
        ProgressStyle.WAVE -> WaveSeekBar(pos.fraction, vm::seekTo, seed, played = fill, rest = track, glow = if (ui.glow > 0.05f) ui.accent else null)
        ProgressStyle.THICK -> SeekBar(pos.fraction, vm::seekTo, track = track, fill = fill, thickness = 10.dp, glow = if (ui.glow > 0.05f) ui.accent else null, fillBrush = if (holo) holoBrush else null)
        ProgressStyle.LINE -> SeekBar(
            progress = pos.fraction,
            onSeek = vm::seekTo,
            track = track,
            fill = fill,
            thumb = if (holo) Color.White else fill,
            glow = if (ui.glow > 0.05f) ui.accent else null,
            fillBrush = if (holo) holoBrush else null,
            thickness = if (holo) 6.dp else 4.dp,
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatTime(pos.positionMs), color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Text(formatTime(pos.durationMs), color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SwissProgress(vm: MainViewModel) {
    val ui = LocalUi.current
    val t = ui.t
    val pos = rememberPosition(vm)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
        Text(formatTime(pos.positionMs), color = t.text, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp)
        Text("−" + formatTime((pos.durationMs - pos.positionMs).coerceAtLeast(0)), color = t.muted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
    SeekBar(
        progress = pos.fraction,
        onSeek = vm::seekTo,
        track = t.line,
        fill = t.text,
        thickness = 8.dp,
        rounded = false,
        marker = ui.accent,
    )
}

@Composable
private fun GlassProgress(vm: MainViewModel, seed: Long = 0L) {
    val ui = LocalUi.current
    val pos = rememberPosition(vm)
    val soft = Color.White.copy(alpha = 0.78f)
    when (ui.layout.progress) {
        ProgressStyle.WAVE -> WaveSeekBar(pos.fraction, vm::seekTo, seed, played = Color.White, rest = Color.White.copy(alpha = 0.22f))
        ProgressStyle.THICK -> SeekBar(pos.fraction, vm::seekTo, track = Color.White.copy(alpha = 0.18f), fill = Color.White.copy(alpha = 0.95f), thickness = 12.dp)
        ProgressStyle.LINE -> SeekBar(pos.fraction, vm::seekTo, track = Color.White.copy(alpha = 0.18f), fill = Color.White.copy(alpha = 0.95f), thickness = 6.dp)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatTime(pos.positionMs), color = soft, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(formatTime(pos.durationMs), color = soft, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Свайп по обложке влево/вправо — следующий/предыдущий трек. */
@Composable
internal fun Modifier.swipeTracks(onNext: () -> Unit, onPrev: () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val threshold = with(LocalDensity.current) { 80.dp.toPx() }
    val next by rememberUpdatedState(onNext)
    val prev by rememberUpdatedState(onPrev)
    return this
        .graphicsLayer {
            translationX = offset.value
            rotationZ = offset.value / 60f
            alpha = 1f - (abs(offset.value) / (threshold * 4)).coerceIn(0f, 0.4f)
        }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragEnd = {
                    val v = offset.value
                    if (v < -threshold) next() else if (v > threshold) prev()
                    scope.launch { offset.animateTo(0f, tween(260)) }
                },
                onDragCancel = { scope.launch { offset.animateTo(0f, tween(200)) } },
            ) { change, drag ->
                change.consume()
                scope.launch { offset.snapTo(offset.value + drag) }
            }
        }
}

/**
 * Жесты на обложке: двойной тап — в избранное (с сердцем-вспышкой), свайп вверх — очередь.
 * Выключаются в настройках.
 */
@Composable
internal fun Modifier.coverGestures(liked: Boolean, onLike: () -> Unit, onSwipeUp: () -> Unit): Modifier {
    val ui = LocalUi.current
    if (!ui.coverGestures) return this
    val scope = rememberCoroutineScope()
    val burst = remember { Animatable(0f) }
    val like by rememberUpdatedState(onLike)
    val up by rememberUpdatedState(onSwipeUp)
    val isLiked by rememberUpdatedState(liked)
    val threshold = with(LocalDensity.current) { 90.dp.toPx() }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    return this
        .tourSpot("cover")
        .pointerInput(Unit) {
            detectTapGestures(onDoubleTap = {
                if (!isLiked) like()
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                scope.launch {
                    burst.snapTo(0.001f)
                    burst.animateTo(1f, tween(750))
                    burst.snapTo(0f)
                }
            })
        }
        .pointerInput(Unit) {
            var total = 0f
            detectVerticalDragGestures(
                onDragStart = { total = 0f },
                onDragEnd = { if (total < -threshold) up() },
            ) { change, dy ->
                total += dy
                change.consume()
            }
        }
        .drawWithContent {
            drawContent()
            val p = burst.value
            if (p > 0f) {
                val k = 1f - (1f - p) * (1f - p)
                val sz = size.minDimension * (0.16f + 0.14f * k)
                val cx = size.width / 2f
                val cy = size.height / 2f
                val heart = androidx.compose.ui.graphics.Path().apply {
                    moveTo(cx, cy + sz * 0.9f)
                    cubicTo(cx - sz * 1.4f, cy + sz * 0.1f, cx - sz * 0.9f, cy - sz * 1.1f, cx, cy - sz * 0.4f)
                    cubicTo(cx + sz * 0.9f, cy - sz * 1.1f, cx + sz * 1.4f, cy + sz * 0.1f, cx, cy + sz * 0.9f)
                    close()
                }
                val a = if (p < 0.6f) 1f else (1f - (p - 0.6f) / 0.4f)
                drawPath(heart, Color.White.copy(alpha = 0.92f * a))
            }
        }
}

// =====================================================================
// Aura / Dynamic Art / Dark Premium / Clean Light — общий макет, разные токены
// =====================================================================

@Composable
private fun AuraPlayer(
    vm: MainViewModel,
    player: PlayerUi,
    bitmap: ImageBitmap?,
    liked: Boolean,
    onClose: () -> Unit,
    onQueue: () -> Unit,
    onMore: () -> Unit,
    onLyrics: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val lay = ui.layout
    val pal = ui.palette
    val track = player.current
    val engine = rememberBeatEngine(true, player.isPlaying, if (ui.particles) ui.particleIntensity else 0f, ui.particleSyncMs)
    val holo = ui.style == AppStyle.HOLO
    val organic = ui.style == AppStyle.ORGANIC
    val immersive = ui.style == AppStyle.IMMERSIVE
    val mg = ui.mGlass
    val dyn = ui.style == AppStyle.DYNAMIC
    val premium = ui.style == AppStyle.PREMIUM
    val tr = ui.traits
    val minimal = tr.minimal
    val full = lay.cover == CoverStyle.FULL || immersive
    // Голограмма переливается при наклоне, даже если параллакс обложки выключен.
    val tilt = rememberTilt((lay.motion == CoverMotion.PARALLAX || holo) && ui.animations)
    val kenBurns = lay.motion == CoverMotion.KEN_BURNS && ui.animations

    // Минималистичный режим: лишнее прячется, касание показывает его на 4 секунды.
    // Immersive: управление само прячется через несколько секунд, как в видеоплеере.
    val hideable = lay.minimal || immersive
    var revealed by remember { mutableStateOf(immersive) }
    LaunchedEffect(revealed) {
        if (revealed) {
            delay(4000)
            revealed = false
        }
    }
    val showExtras = !hideable || revealed
    val extrasAlpha by animateFloatAsState(if (showExtras) 1f else 0f, tween(if (ui.animations) 350 else 0), label = "extras")
    fun Modifier.extra() = this.revealable(showExtras, { extrasAlpha }) { revealed = true }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(hideable) { if (hideable) detectTapGestures { revealed = true } }
    ) {
        AnimatedBackdrop(
            kind = if ((holo || organic) && lay.backdrop == com.glow.player.data.Backdrop.GLOW) com.glow.player.data.Backdrop.GRADIENT else lay.backdrop,
            colors = pal.visual,
            bg = t.bg,
            bitmap = bitmap,
            engine = engine,
            strength = if (lay.backdrop == com.glow.player.data.Backdrop.GLOW) ui.glow else ui.glow.coerceAtLeast(0.45f),
            running = ui.animations,
        )

        // «Во весь экран»: обложка от края до края, плавно растворяется в фоне.
        if (full) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(if (immersive) 0.66f else 0.92f)
                    .graphicsLayer {
                        if (lay.motion == CoverMotion.PARALLAX) {
                            translationX = tilt.value.x * 18.dp.toPx()
                            translationY = tilt.value.y * 12.dp.toPx()
                            scaleX = 1.06f; scaleY = 1.06f
                        } else if (lay.motion == CoverMotion.BEAT) {
                            val s2 = 1f + 0.03f * engine.pulse.floatValue
                            scaleX = s2; scaleY = s2
                        }
                    }
            ) {
                CoverArt(
                    track, Modifier.matchParentSize().swipeTracks(vm::next, vm::previous).coverGestures(liked, { track?.let(vm::toggleFavorite) }, onQueue),
                    androidx.compose.ui.graphics.RectangleShape, bitmap = bitmap, size = 768,
                    imageModifier = Modifier.kenBurns(kenBurns),
                )
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                0f to t.bg.copy(alpha = 0.55f),
                                0.22f to Color.Transparent,
                                0.6f to Color.Transparent,
                                1f to t.bg,
                            )
                        )
                )
                if (ui.particles) {
                    engine.originFraction = Offset(0.5f, 0.55f)
                    engine.spawnRadiusFraction = 0.3f
                    ParticleLayer(engine, pal.particles, ui.style, Modifier.matchParentSize())
                }
            }
        }

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            Row(Modifier.fillMaxWidth().extra(), verticalAlignment = Alignment.CenterVertically) {
                if (mg) GlassIconButton(Icons.Rounded.KeyboardArrowDown, "Свернуть плеер", onClose)
                else RoundIconButton(Icons.Rounded.KeyboardArrowDown, "Свернуть плеер", onClose, background = t.surface)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("СЕЙЧАС ИГРАЕТ", color = t.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    Text("${player.currentIndex + 1} из ${player.queueSize}", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                if (mg) GlassIconButton(Icons.Rounded.MoreHoriz, "Ещё", onMore, tint = if (player.sleepAt != null) ui.accentText else t.text)
                else RoundIconButton(
                    Icons.Rounded.MoreHoriz, "Ещё", onMore,
                    background = t.surface,
                    tint = if (player.sleepAt != null) ui.accentText else t.text,
                    iconSize = 22.dp,
                )
            }

            if (full) {
                Spacer(Modifier.weight(1f))
            } else {
                Spacer(Modifier.weight(0.6f))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .fillMaxWidth(
                                (lay.coverScale * (if (tr.compact) 0.72f else 1f) * (if (tr.vuMeter) 0.86f else 1f)).coerceIn(0.45f, 1f),
                            )
                            .aspectRatio(1f)
                            .coverMotion(lay.motion, player.isPlaying, ui.animations, { engine.pulse.floatValue }, tilt)
                            // Museum: обложка как картина — паспарту и тень.
                            .then(
                                if (tr.framedCover) Modifier
                                    .shadow(16.dp, androidx.compose.ui.graphics.RectangleShape)
                                    .background(Color.White)
                                    .padding(14.dp)
                                else Modifier,
                            )
                    ) {
                        CoverGlow(
                            bitmap, ui.accent, ui.glow,
                            Modifier.matchParentSize().graphicsLayer {
                                val p = engine.pulse.floatValue
                                scaleX = 1f + 0.10f * p
                                scaleY = 1f + 0.10f * p
                                if (lay.motion == CoverMotion.PARALLAX) {
                                    // Свечение уходит в противоположную сторону — получается глубина.
                                    translationX = -tilt.value.x * 22.dp.toPx()
                                    translationY = -tilt.value.y * 22.dp.toPx()
                                }
                            },
                            pulse = ui.animations && player.isPlaying && !ui.particles,
                        )
                        if (ui.particles) {
                            engine.originFraction = Offset(0.5f, 0.5f)
                            engine.spawnRadiusFraction = if (lay.cover == CoverStyle.SQUARE) 0.42f else 0.4f
                            ParticleLayer(engine, pal.particles, ui.style, Modifier.matchParentSize())
                        }
                        val scene = characterFor(ui.style).scene
                        when {
                            // 1.7: сцена вместо обложки (пластинка, кассета, лава, светодиоды).
                            scene != SceneKind.NONE -> SceneCover(
                                scene = scene,
                                track = track,
                                bitmap = bitmap,
                                colors = pal.visual,
                                accent = ui.accent,
                                playing = player.isPlaying,
                                animate = ui.animations,
                                modifier = Modifier
                                    .matchParentSize()
                                    .swipeTracks(vm::next, vm::previous).coverGestures(liked, { track?.let(vm::toggleFavorite) }, onQueue),
                            )
                            holo -> HoloCover(
                                track, bitmap, tilt, ui.animations,
                                Modifier.matchParentSize().swipeTracks(vm::next, vm::previous).coverGestures(liked, { track?.let(vm::toggleFavorite) }, onQueue),
                                imageModifier = Modifier.kenBurns(kenBurns),
                            )
                            organic -> OrganicCover(
                                track, bitmap, ui.animations,
                                Modifier.matchParentSize().swipeTracks(vm::next, vm::previous).coverGestures(liked, { track?.let(vm::toggleFavorite) }, onQueue),
                                imageModifier = Modifier.kenBurns(kenBurns),
                            )
                            else -> StyledCover(
                                style = lay.cover,
                                track = track,
                                bitmap = bitmap,
                                playing = player.isPlaying,
                                kenBurns = kenBurns,
                                modifier = Modifier
                                    .matchParentSize()
                                    .swipeTracks(vm::next, vm::previous).coverGestures(liked, { track?.let(vm::toggleFavorite) }, onQueue),
                            )
                        }
                    }
                }
                if (tr.vuMeter) {
                    Spacer(Modifier.height(10.dp))
                    VuMeter(
                        Modifier.fillMaxWidth(0.62f).height(64.dp).align(Alignment.CenterHorizontally),
                        needle = ui.accent,
                        scale = t.muted,
                        warn = Color(0xFFE0533A),
                        running = player.isPlaying && ui.animations,
                    )
                }
                if (tr.framedCover && track != null) {
                    // Подпись как в музее: исполнитель, название, год.
                    Spacer(Modifier.height(14.dp))
                    Text(
                        listOfNotNull(track.artist, track.album.takeIf { it.isNotBlank() }, track.year.takeIf { it > 0 }?.toString()).joinToString(", "),
                        color = t.muted, fontSize = 12.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }
                Spacer(Modifier.weight(0.5f))
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), horizontalAlignment = if (tr.credits) Alignment.CenterHorizontally else Alignment.Start) {
                    if (tr.editorial && track != null) {
                        Text(
                            listOfNotNull(
                                "№ %02d".format(track.trackNumber.coerceAtLeast(player.currentIndex + 1)),
                                track.year.takeIf { it > 0 }?.toString(),
                                track.genre.takeIf { it.isNotBlank() },
                            ).joinToString("  ·  ").uppercase(),
                            color = ui.accentText, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    if (immersive && lay.showAlbum && !track?.album.isNullOrBlank()) {
                        Text(track?.album.orEmpty().uppercase(), color = pal.progress, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.8.sp, maxLines = 1)
                    }
                    Text(
                        (track?.title ?: "—").let { if (tr.upper || tr.credits) it.uppercase() else it },
                        textAlign = if (tr.credits) androidx.compose.ui.text.style.TextAlign.Center else null,
                        style = androidx.compose.ui.text.TextStyle(
                            brush = if (holo) Brush.horizontalGradient(listOf(Color.White, HOLO_COLORS[1].copy(alpha = 1f), HOLO_COLORS[2], Color.White)) else null,
                            fontFamily = if (organic || premium) androidx.compose.ui.text.font.FontFamily.Serif else androidx.compose.material3.LocalTextStyle.current.fontFamily,
                        ),
                        // Dynamic Art красит и типографику: название — светлым оттенком обложки.
                        color = if (holo) Color.Unspecified else if (dyn) lerp(pal.progress, Color.White, 0.6f) else t.text,
                        fontSize = when {
                            tr.editorial -> 40.sp
                            tr.credits -> 20.sp
                            minimal -> 26.sp
                            immersive -> 38.sp
                            organic || mg -> 30.sp
                            else -> 24.sp
                        },
                        lineHeight = if (tr.editorial) 42.sp else if (immersive) 40.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
                        fontWeight = if (minimal) tr.titleWeight else if (immersive || mg) FontWeight.ExtraBold else FontWeight.Bold,
                        letterSpacing = when {
                            tr.letterSpacing != 0f -> tr.letterSpacing.sp
                            tr.editorial -> (-1).sp
                            immersive -> (-1).sp
                            mg -> (-0.6).sp
                            else -> androidx.compose.ui.unit.TextUnit.Unspecified
                        },
                        maxLines = if (immersive || tr.editorial) 2 else 1,
                        pixelLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOfNotNull(track?.artist, track?.album?.takeIf { lay.showAlbum && !immersive && it.isNotBlank() }).joinToString(" · "),
                        color = if (dyn) pal.progress.copy(alpha = 0.9f) else if (premium) ui.accent.copy(alpha = 0.85f) else t.muted,
                        fontSize = if (tr.credits) 12.sp else 15.sp,
                        fontWeight = if (tr.credits) FontWeight.Light else FontWeight.Medium,
                        letterSpacing = if (tr.credits) 3.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (tr.techInfo) {
                        val info by vm.streamInfo.collectAsStateWithLifecycle()
                        val i = info?.takeIf { it.mediaId == track?.id?.toString() }
                        if (i != null) {
                            Spacer(Modifier.height(6.dp))
                            TechInfoLine(
                                listOfNotNull(
                                    i.mime?.substringAfter('/')?.replace("mpeg", "mp3")?.replace("x-", ""),
                                    i.sampleRate.takeIf { it > 0 }?.let { "%.1f kHz".format(it / 1000f) },
                                    i.bitrate.takeIf { it > 0 }?.let { "${it / 1000} kbps" },
                                    if (i.channels == 1) "mono" else if (i.channels == 2) "stereo" else null,
                                ).joinToString("  ·  "),
                                ui.accentText,
                            )
                        }
                    }
                    StarRow(vm, track)
                }
                if (lay.showFavorite && !tr.credits) {
                    Box(Modifier.extra()) {
                        RoundIconButton(
                            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            if (liked) "Убрать из избранного" else "В избранное",
                            { track?.let(vm::toggleFavorite) },
                            tint = if (liked) ui.accentText else t.muted,
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            AuraProgress(vm, lay.progress, track?.id ?: 0L, holo = holo, organic = organic)

            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = if (lay.showShuffleRepeat) Arrangement.SpaceBetween else Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (lay.showShuffleRepeat) {
                    Box(Modifier.extra()) {
                        RoundIconButton(Icons.Rounded.Shuffle, "Перемешать", vm::toggleShuffle, tint = if (player.shuffle) ui.accentText else t.muted)
                    }
                }
                if (mg) GlassIconButton(Icons.Rounded.SkipPrevious, "Предыдущий трек", vm::previous, size = 60.dp, iconSize = 32.dp)
                else RoundIconButton(Icons.Rounded.SkipPrevious, "Предыдущий трек", vm::previous, size = 56.dp, iconSize = 34.dp)
                val playIcon: @Composable () -> Unit = {
                    Icon(
                        if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (player.isPlaying) "Пауза" else "Играть",
                        tint = if (holo || mg) Color.White else t.onPrimaryButton,
                        modifier = Modifier.size(36.dp),
                    )
                }
                when {
                    holo -> HoloPlayButton(player.isPlaying && ui.animations, vm::togglePlay, { engine.pulse.floatValue }) { playIcon() }
                    organic -> OrganicPlayButton(vm::togglePlay, ui.animations, { engine.pulse.floatValue }) { playIcon() }
                    mg -> GlassOrbButton(vm::togglePlay, { engine.pulse.floatValue }) { playIcon() }
                    else -> Box(
                        Modifier
                            .size(if (tr.compact) 60.dp else 76.dp)
                            .pressable(bounded = false, haptic = true, onClick = vm::togglePlay)
                            .graphicsLayer {
                                val p = engine.pulse.floatValue
                                scaleX = 1f + 0.05f * p
                                scaleY = 1f + 0.05f * p
                            }
                            .shadow(
                                if (ui.glow > 0.05f) 18.dp else if (minimal && !tr.softShadows) 0.dp else 4.dp,
                                if (t.square) androidx.compose.ui.graphics.RectangleShape else CircleShape,
                                ambientColor = ui.accent, spotColor = ui.accent,
                            )
                            .clip(if (t.square) androidx.compose.ui.graphics.RectangleShape else CircleShape)
                            .background(t.primaryButton)
                            .then(if (tr.border > 0.dp) Modifier.border(tr.border, t.text, if (t.square) androidx.compose.ui.graphics.RectangleShape else CircleShape) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) { playIcon() }
                }
                if (mg) GlassIconButton(Icons.Rounded.SkipNext, "Следующий трек", vm::next, size = 60.dp, iconSize = 32.dp)
                else RoundIconButton(Icons.Rounded.SkipNext, "Следующий трек", vm::next, size = 56.dp, iconSize = 34.dp)
                if (lay.showShuffleRepeat) {
                    Box(Modifier.extra()) {
                        RoundIconButton(
                            if (player.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            "Повтор", vm::cycleRepeat,
                            tint = if (player.repeatMode != Player.REPEAT_MODE_OFF) ui.accentText else t.muted,
                        )
                    }
                }
            }

            Spacer(Modifier.weight(0.4f))
            Row(
                Modifier.fillMaxWidth().extra(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SleepLabel(player.sleepAt, player.sleepLabel)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier
                        .height(40.dp)
                        .pill(mg)
                        .clickable(role = Role.Button, onClick = onLyrics)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.FormatQuote, contentDescription = null, tint = t.text, modifier = Modifier.size(18.dp))
                    Text("Текст", color = t.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                if (lay.showQueue) {
                    Row(
                        Modifier
                            .height(40.dp)
                            .pill(mg)
                            .clickable(role = Role.Button, onClick = onQueue)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.QueueMusic, contentDescription = null, tint = t.text, modifier = Modifier.size(18.dp))
                        Text("Очередь", color = t.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                }
            }
        }
    }
}

/** Кнопка-«пилюля» внизу плеера: в Material Glass — стеклянная, в Linear/Grid — контур. */
@Composable
private fun Modifier.pill(glass: Boolean): Modifier {
    val ui = LocalUi.current
    val shape = if (ui.t.square) androidx.compose.ui.graphics.RectangleShape else RoundedCornerShape(20.dp)
    return if (glass) liquidGlass(shape)
    else clip(shape).background(ui.t.surface).then(if (ui.traits.border > 0.dp) Modifier.border(ui.traits.border.coerceAtMost(1.5.dp), ui.t.line, shape) else Modifier)
}

/** Обложка в выбранном виде: квадрат, круг или вращающийся винил. */
@Composable
private fun StyledCover(
    style: CoverStyle,
    track: com.glow.player.data.Track?,
    bitmap: ImageBitmap?,
    playing: Boolean,
    modifier: Modifier,
    kenBurns: Boolean = false,
) {
    val ui = LocalUi.current
    val t = ui.t
    val img = Modifier.kenBurns(kenBurns)
    when (style) {
        CoverStyle.ROUND -> CoverArt(
            track, modifier.shadow(if (t.isLight) 18.dp else 30.dp, CircleShape, ambientColor = ui.accent, spotColor = ui.accent),
            CircleShape, bitmap = bitmap, imageModifier = img,
        )
        CoverStyle.VINYL -> {
            val rotation = remember { Animatable(0f) }
            LaunchedEffect(playing, ui.animations) {
                if (playing && ui.animations) {
                    while (isActive) {
                        rotation.animateTo(rotation.value + 360f, tween(9000, easing = LinearEasing))
                        rotation.snapTo(rotation.value % 360f)
                    }
                }
            }
            Box(modifier.shadow(30.dp, CircleShape, ambientColor = ui.accent, spotColor = ui.accent).clip(CircleShape)) {
                Canvas(Modifier.matchParentSize().graphicsLayer { rotationZ = rotation.value }) {
                    drawCircle(Color(0xFF0C0C0E))
                    val r = size.minDimension / 2
                    var k = 0.98f
                    while (k > 0.36f) {
                        drawCircle(Color.White.copy(alpha = 0.045f), r * k, style = androidx.compose.ui.graphics.drawscope.Stroke(1.2f))
                        k -= 0.035f
                    }
                    drawArc(
                        Brush.sweepGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.10f), Color.Transparent, Color.Transparent, Color.White.copy(alpha = 0.08f), Color.Transparent)),
                        0f, 360f, true,
                    )
                }
                CoverArt(
                    track,
                    Modifier
                        .align(Alignment.Center)
                        .fillMaxSize(0.62f)
                        .graphicsLayer { rotationZ = rotation.value },
                    CircleShape,
                    bitmap = bitmap,
                )
                Box(Modifier.align(Alignment.Center).size(14.dp).clip(CircleShape).background(t.bg))
            }
        }
        else -> CoverArt(
            track,
            modifier.shadow(if (t.isLight) 18.dp else 30.dp, t.coverShape, ambientColor = ui.accent, spotColor = ui.accent),
            t.coverShape,
            bitmap = bitmap,
            imageModifier = img,
        )
    }
}

// =====================================================================
// Swiss
// =====================================================================

@Composable
private fun SwissPlayer(
    vm: MainViewModel,
    player: PlayerUi,
    bitmap: ImageBitmap?,
    liked: Boolean,
    onClose: () -> Unit,
    onQueue: () -> Unit,
    onMore: () -> Unit,
    onLyrics: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val track = player.current
    val ink = Color(0xFF0E0E0E)

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(2.dp).background(t.text))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            SwissLabel("← НАЗАД", t.text, onClose)
            SwissLabel("%03d / %03d".format(player.currentIndex + 1, player.queueSize), t.text)
            SwissLabel(if (player.sleepAt != null) "ЕЩЁ ●" else "ЕЩЁ", if (player.sleepAt != null) ui.accent else t.muted, onMore)
        }

        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f).padding(end = 10.dp).align(Alignment.Bottom)) {
                if (ui.layout.showAlbum) Text("АЛЬБОМ", color = t.muted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                if (ui.layout.showAlbum) Text(track?.album?.ifBlank { "—" } ?: "—", color = t.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 3)
            }
            val engine = rememberBeatEngine(true, player.isPlaying, if (ui.particles) ui.particleIntensity else 0f, ui.particleSyncMs)
            Box(Modifier.weight(3f).aspectRatio(1f)) {
                if (ui.particles) ParticleLayer(engine, ui.accent, ui.style, Modifier.matchParentSize())
                CoverArt(
                    track,
                    Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            val p = engine.pulse.floatValue
                            scaleX = 1f + 0.02f * p
                            scaleY = 1f + 0.02f * p
                        }
                        .swipeTracks(vm::next, vm::previous).coverGestures(liked, { track?.let(vm::toggleFavorite) }, onQueue),
                    RoundedCornerShape(0.dp),
                    bitmap = bitmap,
                )
                Box(Modifier.align(Alignment.BottomStart).size(44.dp).background(ui.accent))
            }
        }

        Spacer(Modifier.height(20.dp))
        val title = (track?.title ?: "—").uppercase()
        // Длинное слово не рвётся по буквам, а уменьшается (2.5).
        FitText(
            title,
            color = t.text,
            fontSize = when {
                title.length > 24 -> 38.sp
                title.length > 14 -> 48.sp
                else -> 62.sp
            },
            lineHeight = when {
                title.length > 24 -> 36.sp
                title.length > 14 -> 45.sp
                else -> 56.sp
            },
            fontWeight = FontWeight.Black,
            letterSpacing = (-2).sp,
            maxLines = 3,
            min = 0.4f,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(track?.artist ?: "", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
            if (ui.layout.showFavorite) {
                SwissLabel(if (liked) "● В ИЗБРАННОМ" else "+ В ИЗБРАННОЕ", ui.accent) { track?.let(vm::toggleFavorite) }
            }
        }

        Spacer(Modifier.weight(1f))
        SwissProgress(vm)

        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().height(72.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            SwissCell("←", Modifier.weight(1f).fillMaxSize(), t.surface, t.text, big = true, onClick = vm::previous)
            SwissCell(if (player.isPlaying) "ПАУЗА" else "ИГРАТЬ", Modifier.weight(2f).fillMaxSize(), ui.accent, ink, big = true, onClick = vm::togglePlay)
            SwissCell("→", Modifier.weight(1f).fillMaxSize(), t.surface, t.text, big = true, onClick = vm::next)
        }
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (ui.layout.showShuffleRepeat) SwissCell("МИКС", Modifier.weight(1f).fillMaxSize(), t.surface, if (player.shuffle) ui.accent else t.muted, onClick = vm::toggleShuffle)
            if (ui.layout.showShuffleRepeat) SwissCell(
                when (player.repeatMode) {
                    Player.REPEAT_MODE_ALL -> "ПОВТОР: ВСЕ"
                    Player.REPEAT_MODE_ONE -> "ПОВТОР: 1"
                    else -> "ПОВТОР"
                },
                Modifier.weight(1f).fillMaxSize(),
                t.surface,
                if (player.repeatMode != Player.REPEAT_MODE_OFF) ui.accent else t.muted,
                onClick = vm::cycleRepeat,
            )
            SwissCell("ТЕКСТ", Modifier.weight(1f).fillMaxSize(), t.surface, t.text, onClick = onLyrics)
            if (ui.layout.showQueue) SwissCell("ОЧЕРЕДЬ", Modifier.weight(1f).fillMaxSize(), t.surface, t.text, onClick = onQueue)
        }
    }
}

@Composable
private fun SwissLabel(text: String, color: Color, onClick: (() -> Unit)? = null) {
    Text(
        text,
        color = color,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.5.sp,
        modifier = if (onClick != null) Modifier.tourSpot(if (text.startsWith("ЕЩЁ")) "more" else null).clickable(role = Role.Button, onClick = onClick).tapHeight(48.dp).padding(vertical = 12.dp) else Modifier,
    )
}

@Composable
private fun SwissCell(text: String, modifier: Modifier, bg: Color, fg: Color, big: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier
            .background(bg)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = if (big) 18.sp else 11.sp, fontWeight = if (big) FontWeight.Black else FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

// =====================================================================
// Liquid Glass
// =====================================================================

@Composable
private fun GlassPlayer(
    vm: MainViewModel,
    player: PlayerUi,
    bitmap: ImageBitmap?,
    liked: Boolean,
    onClose: () -> Unit,
    onQueue: () -> Unit,
    onMore: () -> Unit,
    onLyrics: () -> Unit,
) {
    val ui = LocalUi.current
    val track = player.current
    // В светлой теме стекло молочное, а текст тёмный.
    val white = LocalUi.current.t.text
    val soft = white.copy(alpha = 0.78f)

    Box(Modifier.fillMaxSize()) {
        GlassBackdrop(ui.accent)
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Icons.Rounded.KeyboardArrowDown, "Свернуть плеер", onClose, glassy = true)
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .height(36.dp)
                        .glass(RoundedCornerShape(18.dp), 0.12f)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Сейчас играет", color = white, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.weight(1f))
                RoundIconButton(
                    Icons.Rounded.MoreHoriz, "Ещё", onMore, glassy = true, iconSize = 22.dp,
                    tint = if (player.sleepAt != null) ui.accent.vivid() else white,
                )
            }

            Spacer(Modifier.weight(0.5f))
            val engine = rememberBeatEngine(true, player.isPlaying, if (ui.particles) ui.particleIntensity else 0f, ui.particleSyncMs)
            val round = ui.layout.cover == CoverStyle.ROUND || ui.layout.cover == CoverStyle.VINYL
            Box(
                Modifier
                    .fillMaxWidth(0.84f * ui.layout.coverScale.coerceIn(0.55f, 1f))
                    .aspectRatio(1f)
                    .graphicsLayer {
                        val p = engine.pulse.floatValue
                        scaleX = 1f + 0.02f * p
                        scaleY = 1f + 0.02f * p
                    }
            ) {
                if (ui.particles) ParticleLayer(engine, ui.accent.vivid(), ui.style, Modifier.matchParentSize())
                Box(
                    Modifier
                        .matchParentSize()
                        .glass(if (round) CircleShape else RoundedCornerShape(40.dp), 0.10f)
                        .padding(10.dp)
                ) {
                    CoverArt(track, Modifier.matchParentSize().swipeTracks(vm::next, vm::previous).coverGestures(liked, { track?.let(vm::toggleFavorite) }, onQueue), if (round) CircleShape else RoundedCornerShape(30.dp), bitmap = bitmap)
                    Highlight(round)
                }
            }
            Spacer(Modifier.weight(1f))

            // 2.0: стеклянное «окно» под кнопками — по желанию (Настройки → Плеер), по умолчанию его нет.
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(if (ui.look.glassCard) Modifier.glass(RoundedCornerShape(32.dp), 0.10f) else Modifier)
                    .padding(horizontal = if (ui.look.glassCard) 20.dp else 4.dp, vertical = 18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(track?.title ?: "—", color = white, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(track?.artist ?: "", color = soft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (ui.layout.showFavorite) RoundIconButton(
                        if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        if (liked) "Убрать из избранного" else "В избранное",
                        { track?.let(vm::toggleFavorite) },
                        glassy = true,
                        iconSize = 20.dp,
                    )
                }
                Spacer(Modifier.height(10.dp))
                GlassProgress(vm, track?.id ?: 0L)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    if (ui.layout.showShuffleRepeat) RoundIconButton(Icons.Rounded.Shuffle, "Перемешать", vm::toggleShuffle, tint = if (player.shuffle) white else soft.copy(alpha = 0.5f), iconSize = 20.dp)
                    RoundIconButton(Icons.Rounded.SkipPrevious, "Предыдущий трек", vm::previous, size = 56.dp, iconSize = 32.dp, tint = white)
                    Box(
                        Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.28f))
                            .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                            .clickable(role = Role.Button, onClick = vm::togglePlay),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (player.isPlaying) "Пауза" else "Играть",
                            tint = white,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                    RoundIconButton(Icons.Rounded.SkipNext, "Следующий трек", vm::next, size = 56.dp, iconSize = 32.dp, tint = white)
                    if (ui.layout.showShuffleRepeat) RoundIconButton(
                        if (player.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        "Повтор", vm::cycleRepeat,
                        tint = if (player.repeatMode != Player.REPEAT_MODE_OFF) white else soft.copy(alpha = 0.5f),
                        iconSize = 20.dp,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier
                        .height(40.dp)
                        .glass(RoundedCornerShape(20.dp), 0.12f)
                        .clickable(role = Role.Button, onClick = onLyrics)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.FormatQuote, contentDescription = null, tint = white, modifier = Modifier.size(18.dp))
                    Text("Текст", color = white, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                if (ui.layout.showQueue) Row(
                    Modifier
                        .height(40.dp)
                        .glass(RoundedCornerShape(20.dp), 0.12f)
                        .clickable(role = Role.Button, onClick = onQueue)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.QueueMusic, contentDescription = null, tint = white, modifier = Modifier.size(18.dp))
                    Text("Очередь", color = white, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** Блик на стекле обложки. */
@Composable
private fun BoxScope.Highlight(round: Boolean = false) {
    Box(
        Modifier
            .matchParentSize()
            .clip(if (round) CircleShape else RoundedCornerShape(30.dp))
            .background(
                Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.28f),
                    0.35f to Color.Transparent,
                    1f to Color.Transparent,
                )
            )
    )
}

// =====================================================================
// Таймер сна
// =====================================================================

@Composable
internal fun SleepLabel(sleepAt: Long?, label: String? = null) {
    val ui = LocalUi.current
    if (label != null) {
        Text("Сон: $label", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        return
    }
    if (sleepAt == null) {
        Spacer(Modifier.width(1.dp))
        return
    }
    val minutes = ((sleepAt - System.currentTimeMillis()) / 60_000L + 1).coerceAtLeast(1)
    Text("Сон через $minutes мин", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
fun SleepMenu(
    visible: Boolean,
    sleepAt: Long?,
    onPick: (Int?) -> Unit,
    onDismiss: () -> Unit,
    sleepLabel: String? = null,
    onPickTracks: (Int) -> Unit = {},
) {
    val ui = LocalUi.current
    val t = ui.t
    AnimatedVisibility(visible, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(12.dp)
                    .panelSurface(t.cardShape)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(20.dp),
            ) {
                Text("Таймер сна", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                Text(
                    if (sleepAt != null || sleepLabel != null) "Таймер включён" + (sleepLabel?.let { ": $it" } ?: "")
                    else "Последние 30 секунд музыка плавно затихает",
                    color = t.muted,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 30, 45, 60, 90).forEach { m ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp))
                                .background(t.surface)
                                .clickable(role = Role.Button) { onPick(m) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("$m", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1 to "Конец трека", 3 to "3 трека", 5 to "5 треков").forEach { (n, label) ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp))
                                .background(t.surface)
                                .clickable(role = Role.Button) { onPickTracks(n) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(label, color = t.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Text("Числа сверху — минуты", color = t.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                if (sleepAt != null || sleepLabel != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Выключить таймер",
                        color = ui.accentText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable(role = Role.Button) { onPick(null) }
                            .padding(vertical = 10.dp),
                    )
                }
            }
        }
    }
}
