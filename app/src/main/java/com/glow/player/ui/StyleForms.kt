package com.glow.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.MainViewModel
import com.glow.player.PlayerUi
import com.glow.player.data.AppStyle
import com.glow.player.data.CoverMotion
import com.glow.player.data.ProgressStyle
import com.glow.player.data.Track

/*
 * 1.7 — отдельная раскладка плеера для каждого стиля, который не имеет своего экрана.
 * Форма — это данные (FormSpec): где обложка, как выровнен текст, какая кнопка Play,
 * в карточке ли всё, что за фон. Экран один, структура у каждого стиля своя.
 */

/** Где стоит обложка. */
enum class CoverPos {
    /** Большая по центру. */
    BIG,
    /** Маленькая слева, рядом название. */
    SMALL_LEFT,
    /** В двойной рамке, как картина. */
    FRAMED,
    /** Мягкая «капля», перетекает. */
    BLOB,
    /** Внутри круга спектра. */
    RING,
    /** Голографическая фольга, переливается при наклоне. */
    FOIL,
}

/** Какая кнопка «Играть». */
enum class PlayKind { CIRCLE, PILL, RING, SQUARE, ORB, HOLO, BLOB }

/** Во что завёрнут весь блок: ничего, карточка или стекло. */
enum class Wrap { NONE, CARD, GLASS }

data class FormSpec(
    val cover: CoverPos,
    val play: PlayKind,
    /** Текст и кнопки прижаты к левому краю (иначе по центру). */
    val start: Boolean = false,
    /** Название и исполнитель над обложкой. */
    val infoFirst: Boolean = false,
    val wrap: Wrap = Wrap.NONE,
    /** Ровный фон без подвижной подложки. */
    val flat: Boolean = false,
    val progress: ProgressStyle = ProgressStyle.LINE,
)

/** Раскладка для стилей без своего экрана. null — стиль рисуется своим экраном (Aura, Immersive, минимализм, ночь…). */
fun formFor(style: AppStyle): FormSpec? = when (style) {
    AppStyle.DYNAMIC -> FormSpec(CoverPos.SMALL_LEFT, PlayKind.PILL, start = true)
    AppStyle.PREMIUM -> FormSpec(CoverPos.FRAMED, PlayKind.RING, flat = true)
    AppStyle.LIGHT -> FormSpec(CoverPos.BIG, PlayKind.SQUARE, start = true, wrap = Wrap.CARD, flat = true)
    AppStyle.HOLO -> FormSpec(CoverPos.FOIL, PlayKind.HOLO, infoFirst = true)
    AppStyle.ORGANIC -> FormSpec(CoverPos.BLOB, PlayKind.BLOB, start = true, infoFirst = true)
    AppStyle.MATERIAL_GLASS -> FormSpec(CoverPos.BIG, PlayKind.ORB, wrap = Wrap.GLASS)
    AppStyle.MONET_LIGHT -> FormSpec(CoverPos.BIG, PlayKind.PILL, infoFirst = true, flat = true)
    AppStyle.AMOLED_YOU -> FormSpec(CoverPos.BIG, PlayKind.SQUARE, start = true, progress = ProgressStyle.THICK, flat = true)
    AppStyle.WAVY -> FormSpec(CoverPos.BIG, PlayKind.CIRCLE, progress = ProgressStyle.WAVE)
    else -> null
}

@Composable
fun FormPlayer(
    spec: FormSpec,
    vm: MainViewModel,
    player: PlayerUi,
    bitmap: ImageBitmap?,
    liked: Boolean,
    onClose: () -> Unit,
    onMore: () -> Unit,
    onQueue: () -> Unit,
    onLyrics: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val track = player.current
    val engine = rememberBeatEngine(true, player.isPlaying, if (ui.particles) ui.particleIntensity else 0f, ui.particleSyncMs)
    // Наклон нужен параллаксу обложки и фольге Holo (как в AuraPlayer).
    val tilt = rememberTilt((ui.layout.motion == CoverMotion.PARALLAX || ui.style == AppStyle.HOLO) && ui.animations)
    val inner: @Composable ColumnScope.() -> Unit = {
        FormBody(spec, vm, player, bitmap, liked, engine, tilt, onQueue, onLyrics)
    }

    Box(Modifier.fillMaxSize()) {
        if (spec.flat) {
            Box(Modifier.matchParentSize().background(t.bg))
        } else {
            AnimatedBackdrop(
                kind = ui.layout.backdrop,
                colors = ui.palette.visual,
                bg = t.bg,
                bitmap = bitmap,
                engine = engine,
                strength = ui.glow.coerceAtLeast(0.45f),
                running = ui.animations,
            )
        }
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            FormTop(player, onClose, onMore)
            Spacer(Modifier.weight(0.3f))
            // 2.0: «окно» вокруг плеера Material Glass включается в настройках, по умолчанию его нет.
            val wrap = if (spec.wrap == Wrap.GLASS && !ui.look.glassCard) Wrap.NONE else spec.wrap
            when (wrap) {
                Wrap.NONE -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { inner() }
                Wrap.CARD -> Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(t.surfaceStrong).padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { inner() }
                Wrap.GLASS -> Column(
                    Modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(32.dp)).padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { inner() }
            }
            Spacer(Modifier.weight(0.5f))
        }
    }
}

@Composable
private fun FormTop(player: PlayerUi, onClose: () -> Unit, onMore: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RoundIconButton(Icons.Rounded.KeyboardArrowDown, "Свернуть плеер", onClose, background = t.surface)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("СЕЙЧАС ИГРАЕТ", color = t.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            Text("${player.currentIndex + 1} из ${player.queueSize}", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        RoundIconButton(
            Icons.Rounded.MoreHoriz, "Ещё", onMore,
            background = t.surface,
            tint = if (player.sleepAt != null) ui.accentText else t.text,
        )
    }
}

@Composable
private fun ColumnScope.FormBody(
    spec: FormSpec,
    vm: MainViewModel,
    player: PlayerUi,
    bitmap: ImageBitmap?,
    liked: Boolean,
    engine: BeatEngine,
    tilt: State<Offset>,
    onQueue: () -> Unit,
    onLyrics: () -> Unit,
) {
    val track = player.current
    val hand = Modifier.coverHand(vm, track, liked, onQueue)
    val align: Alignment.Horizontal = if (spec.start) Alignment.Start else Alignment.CenterHorizontally

    if (spec.cover == CoverPos.SMALL_LEFT) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FormCover(spec.cover, track, bitmap, player.isPlaying, engine, tilt, Modifier.size(150.dp), hand)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) { FormInfo(spec, vm, track, liked) }
        }
    } else {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = align) {
            if (spec.infoFirst) {
                FormInfo(spec, vm, track, liked)
                Spacer(Modifier.height(18.dp))
                FormCover(spec.cover, track, bitmap, player.isPlaying, engine, tilt, Modifier.fillMaxWidth(0.8f), hand)
            } else {
                FormCover(spec.cover, track, bitmap, player.isPlaying, engine, tilt, Modifier.fillMaxWidth(0.8f), hand)
                Spacer(Modifier.height(18.dp))
                FormInfo(spec, vm, track, liked)
            }
        }
    }

    Spacer(Modifier.height(18.dp))
    val prog = if (LocalUi.current.layout.progress != ProgressStyle.LINE) LocalUi.current.layout.progress else spec.progress
    AuraProgress(vm, prog, track?.id ?: 0L)
    Spacer(Modifier.height(16.dp))
    FormControls(spec.play, vm, player, engine)
    Spacer(Modifier.height(12.dp))
    FormLinks(player, onQueue, onLyrics)
}

@Composable
private fun FormInfo(spec: FormSpec, vm: MainViewModel, track: Track?, liked: Boolean) {
    val ui = LocalUi.current
    val t = ui.t
    val textAlign = if (spec.start) TextAlign.Start else TextAlign.Center
    val lay = ui.layout
    val album = track?.album?.takeIf { lay.showAlbum && !lay.minimal && it.isNotBlank() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), horizontalAlignment = if (spec.start) Alignment.Start else Alignment.CenterHorizontally) {
            Text(
                track?.title ?: "—",
                color = if (ui.style == AppStyle.DYNAMIC) lerp(ui.palette.progress, Color.White, 0.6f) else t.text,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                textAlign = textAlign,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                listOfNotNull(track?.artist, album).joinToString(" · "),
                color = t.muted,
                fontSize = 15.sp,
                textAlign = textAlign,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (lay.showFavorite && !lay.minimal) {
            RoundIconButton(
                if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (liked) "Убрать из избранного" else "В избранное",
                { track?.let(vm::toggleFavorite) },
                tint = if (liked) ui.accentText else t.muted,
            )
        }
    }
}

/** Обложка для выбранной позиции. Сцена (пластинка, кассета и т.д.), если она у стиля есть. */
@Composable
private fun FormCover(pos: CoverPos, track: Track?, bitmap: ImageBitmap?, playing: Boolean, engine: BeatEngine, tilt: State<Offset>, modifier: Modifier, hand: Modifier) {
    val ui = LocalUi.current
    val t = ui.t
    // Движение обложки (параллакс, дыхание, удар) — то же, что в AuraPlayer.
    val moved = modifier.coverMotion(ui.layout.motion, playing, ui.animations, { engine.pulse.floatValue }, tilt).then(hand)
    // Партиклы вокруг обложки — как в AuraPlayer; слой не двигается вместе с обложкой.
    Box(contentAlignment = Alignment.Center) {
        if (ui.particles) {
            engine.originFraction = Offset(0.5f, 0.5f)
            engine.spawnRadiusFraction = 0.4f
            ParticleLayer(engine, ui.palette.particles, ui.style, Modifier.matchParentSize())
        }
        FormCoverBody(pos, moved, track, bitmap, playing, engine, tilt)
    }
}

@Composable
private fun FormCoverBody(pos: CoverPos, moved: Modifier, track: Track?, bitmap: ImageBitmap?, playing: Boolean, engine: BeatEngine, tilt: State<Offset>) {
    val ui = LocalUi.current
    val t = ui.t
    when (pos) {
        CoverPos.FOIL -> Box(moved.aspectRatio(1f)) {
            HoloCover(track, bitmap, tilt, ui.animations, Modifier.matchParentSize())
        }
        CoverPos.RING -> Box(moved.aspectRatio(1f), contentAlignment = Alignment.Center) {
            CircularSpectrum(engine, ui.palette.visual, 0.62f, Modifier.matchParentSize())
            Box(Modifier.fillMaxSize(0.7f)) {
                FormCoverArt(track, bitmap, playing, CircleShape)
            }
        }
        CoverPos.BLOB -> OrganicCover(track, bitmap, ui.animations, moved.aspectRatio(1f))
        CoverPos.FRAMED -> Box(
            moved
                .aspectRatio(1f)
                .border(1.dp, ui.accent.copy(alpha = 0.8f))
                .padding(10.dp)
                .border(1.dp, ui.accent.copy(alpha = 0.35f))
                .padding(6.dp),
        ) {
            FormCoverArt(track, bitmap, playing, t.coverShape)
        }
        else -> Box(moved.aspectRatio(1f)) {
            FormCoverArt(track, bitmap, playing, t.coverShape)
        }
    }
}

@Composable
private fun BoxScope.FormCoverArt(track: Track?, bitmap: ImageBitmap?, playing: Boolean, shape: Shape) {
    val ui = LocalUi.current
    val scene = characterFor(ui.style).scene
    if (scene != SceneKind.NONE) {
        SceneCover(
            scene = scene,
            track = track,
            bitmap = bitmap,
            colors = ui.palette.visual,
            accent = ui.accent,
            playing = playing,
            animate = ui.animations,
            modifier = Modifier.matchParentSize(),
        )
    } else {
        CoverArt(track, Modifier.matchParentSize(), shape, bitmap = bitmap)
    }
}

@Composable
private fun FormControls(kind: PlayKind, vm: MainViewModel, player: PlayerUi, engine: BeatEngine) {
    val ui = LocalUi.current
    val t = ui.t
    val icon = if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
    val desc = if (player.isPlaying) "Пауза" else "Играть"
    val modes = ui.layout.showShuffleRepeat
    val repeatOn = player.repeatMode != androidx.media3.common.Player.REPEAT_MODE_OFF
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        // Перемешать и повтор — по краям, как в остальных стилях (выключаются в настройках).
        if (modes) RoundIconButton(
            Icons.Rounded.Shuffle, "Перемешать", vm::toggleShuffle,
            tint = if (player.shuffle) ui.accentText else t.muted, size = 44.dp, iconSize = 22.dp,
        )
        RoundIconButton(Icons.Rounded.SkipPrevious, "Предыдущий трек", vm::previous, size = 56.dp, iconSize = 34.dp)
        when (kind) {
            PlayKind.HOLO -> HoloPlayButton(player.isPlaying && ui.animations, vm::togglePlay, { engine.pulse.floatValue }) {
                FormPlayIcon(icon, desc, Color.White)
            }
            PlayKind.BLOB -> OrganicPlayButton(vm::togglePlay, ui.animations, { engine.pulse.floatValue }) {
                FormPlayIcon(icon, desc, Color.White)
            }
            PlayKind.ORB -> GlassOrbButton(vm::togglePlay, { engine.pulse.floatValue }) {
                FormPlayIcon(icon, desc, Color.White)
            }
            PlayKind.PILL -> Row(
                Modifier
                    .height(56.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(ui.accent)
                    .clickable(role = Role.Button, onClick = vm::togglePlay)
                    .padding(horizontal = 26.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(icon, contentDescription = desc, tint = Color.White, modifier = Modifier.size(24.dp))
                Text(if (player.isPlaying) "Пауза" else "Играть", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            else -> {
                val shape: Shape = when (kind) {
                    PlayKind.SQUARE -> RoundedCornerShape(18.dp)
                    else -> CircleShape
                }
                val fill = if (kind == PlayKind.RING) Color.Transparent else t.primaryButton
                val fg = if (kind == PlayKind.RING) ui.accent else t.onPrimaryButton
                Box(
                    Modifier
                        .size(if (kind == PlayKind.RING) 70.dp else 72.dp)
                        .clip(shape)
                        .background(fill)
                        .then(if (kind == PlayKind.RING) Modifier.border(2.dp, ui.accent, shape) else Modifier)
                        .clickable(role = Role.Button, onClick = vm::togglePlay),
                    contentAlignment = Alignment.Center,
                ) {
                    FormPlayIcon(icon, desc, fg)
                }
            }
        }
        RoundIconButton(Icons.Rounded.SkipNext, "Следующий трек", vm::next, size = 56.dp, iconSize = 34.dp)
        if (modes) RoundIconButton(
            if (player.repeatMode == androidx.media3.common.Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
            "Повтор", vm::cycleRepeat,
            tint = if (repeatOn) ui.accentText else t.muted, size = 44.dp, iconSize = 22.dp,
        )
    }
}

@Composable
private fun FormPlayIcon(icon: ImageVector, desc: String, tint: Color) {
    Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(34.dp))
}

@Composable
private fun FormLinks(player: PlayerUi, onQueue: () -> Unit, onLyrics: () -> Unit) {
    val lay = LocalUi.current.layout
    if (lay.minimal) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        SleepLabel(player.sleepAt, player.sleepLabel)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FormLinkPill("Текст", Icons.Rounded.FormatQuote, onLyrics)
            if (lay.showQueue) FormLinkPill("Очередь", Icons.Rounded.QueueMusic, onQueue)
        }
    }
}

@Composable
private fun FormLinkPill(label: String, icon: ImageVector, onClick: () -> Unit) {
    val t = LocalUi.current.t
    Row(
        Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(t.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = t.text, modifier = Modifier.size(18.dp))
        Text(label, color = t.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
