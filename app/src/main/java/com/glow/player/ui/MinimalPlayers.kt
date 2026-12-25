package com.glow.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.glow.player.MainViewModel
import com.glow.player.PlayerUi
import com.glow.player.data.AppStyle

/*
 * Экраны плеера для двадцати минималистичных стилей. У каждого своя композиция:
 * где обложка, как выглядит время, кнопки и прогресс. Общие только детали (PK).
 */

/** Всё, что нужно экрану плеера. */
internal class PK(
    val vm: MainViewModel,
    val player: PlayerUi,
    val bitmap: ImageBitmap?,
    val liked: Boolean,
    val onClose: () -> Unit,
    val onQueue: () -> Unit,
    val onMore: () -> Unit,
    val onLyrics: () -> Unit,
    val onAlbum: () -> Unit = {},
) {
    val track get() = player.current
    val playing get() = player.isPlaying
    val title get() = track?.title ?: "—"
    val artist get() = track?.artist.orEmpty()
    val album get() = track?.album.orEmpty()
    val year get() = track?.year?.takeIf { it > 0 }?.toString()
}

@Composable
internal fun MinimalPlayer(k: PK) {
    when (LocalUi.current.style) {
        AppStyle.MONO -> MonoPlayer(k)
        AppStyle.NORDIC -> NordicPlayer(k)
        AppStyle.GALLERY -> GalleryPlayer(k)
        AppStyle.BRUTALIST -> BrutalistPlayer(k)
        AppStyle.MODULAR -> ModularPlayer(k)
        AppStyle.CHAMPAGNE -> ChampagnePlayer(k)
        AppStyle.AERO -> AeroPlayer(k)
        AppStyle.DOT_MATRIX -> DotMatrixPlayer(k)
        else -> MonoPlayer(k)
    }
}

// =====================================================================
// Общие детали
// =====================================================================

@Composable
private fun PK.Cover(modifier: Modifier, shape: Shape = RectangleShape) {
    // 1.7: если у стиля есть сцена (Dot Matrix — светодиоды), обложка выходит в ней.
    val ui = LocalUi.current
    val scene = characterFor(ui.style).scene
    // Размеры и выравнивание — на внешний контейнер: иначе без картинки обложка сжималась в ноль и свайп пропадал.
    val moved = Modifier.fillMaxSize().styleCoverMotion(player.isPlaying)
    Box(modifier, contentAlignment = Alignment.Center) {
        CoverParticles(player.isPlaying, ui.palette.particles)
        if (scene != SceneKind.NONE) {
            SceneCover(
                scene, track, bitmap, ui.palette.visual, ui.accent, player.isPlaying, ui.animations,
                moved.swipeTracks(vm::next, vm::previous).coverGestures(liked, { track?.let(vm::toggleFavorite) }, onQueue),
            )
        } else {
            CoverArt(
                track,
                moved.swipeTracks(vm::next, vm::previous).coverGestures(liked, { track?.let(vm::toggleFavorite) }, onQueue),
                shape,
                bitmap = bitmap,
                size = 768,
            )
        }
    }
}

@Composable
private fun Screen(bg: Color, content: @Composable ColumnScope.() -> Unit) = Screen(Modifier.background(bg), content)

@Composable
private fun Screen(background: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().then(background)) {
        StyleGridOverlay()
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp),
            content = content,
        )
    }
}

@Composable
private fun Ico(icon: ImageVector, desc: String, tint: Color, size: Dp = 26.dp, box: Dp = 48.dp, onClick: () -> Unit) {
    var hint by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Box(
        Modifier.size(box).tourSpot(spotOf(desc)).pressable(bounded = false, onLongClick = { hint = true }, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(size))
        HintBubble(desc, hint) { hint = false }
    }
}

private val PK.playIcon get() = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
private val PK.playDesc get() = if (playing) "Пауза" else "Играть"
private val PK.repeatIcon get() = if (player.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat

/** Верх экрана: свернуть и «ещё». Подпись в центре — по стилю. */
@Composable
private fun PK.Top(tint: Color, center: String? = null, centerFont: FontFamily? = null, upper: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Ico(Icons.Rounded.KeyboardArrowDown, "Свернуть плеер", tint, onClick = onClose)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (center != null) {
                Text(
                    if (upper) center.uppercase() else center,
                    color = tint.copy(alpha = 0.6f), fontSize = 11.sp, fontFamily = centerFont,
                    letterSpacing = 1.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Ico(Icons.Rounded.MoreHoriz, "Ещё", if (player.sleepAt != null) LocalUi.current.accentText else tint, onClick = onMore)
    }
}

/** Ссылки «Текст / Очередь» текстом — без пилюль и карточек. */
@Composable
private fun PK.Links(color: Color, upper: Boolean = false, font: FontFamily? = null, center: Boolean = false) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (center) Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally) else Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SleepLabel(player.sleepAt, player.sleepLabel)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            LinkText(if (upper) "ТЕКСТ" else "Текст", color, font, onLyrics)
            LinkText(if (upper) "ОЧЕРЕДЬ" else "Очередь", color, font, onQueue)
        }
    }
}

@Composable
private fun LinkText(text: String, color: Color, font: FontFamily?, onClick: () -> Unit) {
    Text(
        text, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = font, letterSpacing = 0.8.sp,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button, onClick = onClick).tapHeight().padding(horizontal = 4.dp, vertical = 8.dp),
    )
}

/** Кнопки без подложек: только значки. */
@Composable
private fun PK.BareControls(tint: Color, muted: Color, playSize: Dp = 44.dp, withModes: Boolean = true) {
    val ui = LocalUi.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        if (withModes) Ico(Icons.Rounded.Shuffle, "Перемешать", if (player.shuffle) ui.accentText else muted, 22.dp, onClick = vm::toggleShuffle)
        Ico(Icons.Rounded.SkipPrevious, "Предыдущий трек", tint, 34.dp, 56.dp, onClick = vm::previous)
        Ico(playIcon, playDesc, tint, playSize, playSize + 20.dp) { vm.togglePlay() }
        Ico(Icons.Rounded.SkipNext, "Следующий трек", tint, 34.dp, 56.dp, onClick = vm::next)
        if (withModes) Ico(repeatIcon, "Повтор", if (player.repeatMode != Player.REPEAT_MODE_OFF) ui.accentText else muted, 22.dp, onClick = vm::cycleRepeat)
    }
}

@Composable
private fun PK.Times(color: Color, font: FontFamily? = null, size: TextUnit = 12.sp) {
    val p = rememberPosition(vm)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatTime(p.positionMs), color = color, fontSize = size, fontFamily = font)
        Text("−" + formatTime((p.durationMs - p.positionMs).coerceAtLeast(0L)), color = color, fontSize = size, fontFamily = font)
    }
}

/** Прогресс-линия своей толщины и цвета, с перемоткой касанием и протяжкой. */
@Composable
private fun PK.Bar(played: Color, rest: Color, height: Dp = 3.dp, round: Boolean = true, thumb: Boolean = false) {
    val p = rememberPosition(vm)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(24.dp)
            .pointerInput(Unit) { detectTapGestures { vm.seekTo((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> vm.seekTo((c.position.x / size.width).coerceIn(0f, 1f)) } },
    ) {
        val h = height.toPx()
        val y = size.height / 2
        val r = if (round) androidx.compose.ui.geometry.CornerRadius(h / 2) else androidx.compose.ui.geometry.CornerRadius.Zero
        drawRoundRect(rest, Offset(0f, y - h / 2), Size(size.width, h), r)
        drawRoundRect(played, Offset(0f, y - h / 2), Size(size.width * p.fraction, h), r)
        if (thumb) drawCircle(played, h * 2f, Offset(size.width * p.fraction, y))
    }
}

@Composable
private fun PK.Fav(tint: Color, on: Color) {
    Ico(
        if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
        if (liked) "Убрать из избранного" else "В избранное",
        if (liked) on else tint, 24.dp,
    ) { track?.let(vm::toggleFavorite) }
}

// =====================================================================
// 01. Mono — чёрно-белый, цвет только в обложке
// =====================================================================

@Composable
private fun MonoPlayer(k: PK) = with(k) {
    val t = LocalUi.current.t
    Screen(t.bg) {
        Top(t.text)
        Spacer(Modifier.weight(0.5f))
        Cover(Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(6.dp))
        Spacer(Modifier.height(28.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = t.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                Text(artist, color = t.muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Fav(t.muted, t.text)
        }
        StarRow(vm, track)
        Spacer(Modifier.height(14.dp))
        Bar(t.text, t.line, 2.dp)
        Times(t.muted)
        Spacer(Modifier.height(12.dp))
        BareControls(t.text, t.muted, 48.dp)
        Spacer(Modifier.weight(0.4f))
        Links(t.muted)
    }
}

// =====================================================================
// 03. Nordic — спокойная панель снизу, мягкие формы
// =====================================================================

@Composable
private fun NordicPlayer(k: PK) = with(k) {
    val t = LocalUi.current.t
    Screen(t.bg) {
        Top(t.muted, "Сейчас играет")
        Spacer(Modifier.weight(0.4f))
        Cover(Modifier.fillMaxWidth(0.82f).aspectRatio(1f).align(Alignment.CenterHorizontally), RoundedCornerShape(28.dp))
        Spacer(Modifier.weight(0.4f))
        // Всё управление — в одной спокойной серо-зелёной панели.
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(t.surface).padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Text(title, color = t.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
            Text(artist, color = t.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            Bar(LocalUi.current.accentText, t.line, 6.dp)
            Times(t.muted)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Ico(Icons.Rounded.SkipPrevious, "Предыдущий трек", t.text, 30.dp, onClick = vm::previous)
                Box(
                    Modifier.size(64.dp).clip(RoundedCornerShape(22.dp)).background(t.primaryButton).pressable(haptic = true) { vm.togglePlay() },
                    contentAlignment = Alignment.Center,
                ) { Icon(playIcon, playDesc, tint = t.onPrimaryButton, modifier = Modifier.size(32.dp)) }
                Ico(Icons.Rounded.SkipNext, "Следующий трек", t.text, 30.dp, onClick = vm::next)
            }
            ModesRow(t.muted)
        }
        Spacer(Modifier.height(10.dp))
        Links(t.muted)
    }
}

// =====================================================================
// 04. Gallery — обложка во всю ширину, подпись как в каталоге
// =====================================================================

@Composable
private fun GalleryPlayer(k: PK) = with(k) {
    val t = LocalUi.current.t
    Box(Modifier.fillMaxSize().background(t.bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Box(Modifier.padding(horizontal = 12.dp)) { Top(t.text) }
            Spacer(Modifier.weight(0.3f))
            // Обложка от края до края — главный экспонат.
            Cover(Modifier.fillMaxWidth().aspectRatio(1f))
            Column(Modifier.padding(horizontal = 24.dp)) {
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.Top) {
                    Text("%02d".format(player.currentIndex + 1), color = t.muted, fontSize = 12.sp, modifier = Modifier.width(34.dp).padding(top = 3.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, color = t.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(artist, album.ifBlank { null }, year).joinToString(" — "), color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Fav(t.muted, t.text)
                }
                Spacer(Modifier.height(8.dp))
                Bar(t.text, t.line, 1.dp, round = false)
                BareControls(t.text, t.muted, 40.dp)
            }
            Spacer(Modifier.weight(0.5f))
            Box(Modifier.padding(horizontal = 24.dp)) { Links(t.muted) }
        }
    }
}

// =====================================================================
// 12. Brutalist — огромный капс, толстые рамки, кнопки-плиты
// =====================================================================

@Composable
private fun BrutalistPlayer(k: PK) = with(k) {
    val ui = LocalUi.current
    val t = ui.t
    val y = ui.accent
    Screen(t.bg) {
        // Нажимается вся половина полосы, а не только слово.
        Row(Modifier.fillMaxWidth().height(52.dp).border(3.dp, t.text)) {
            BarHalf("← НАЗАД", Alignment.CenterStart, onClose)
            BarHalf("ЕЩЁ +", Alignment.CenterEnd, onMore)
        }
        Spacer(Modifier.height(12.dp))
        FitText(
            title.uppercase(), color = t.text, fontSize = 52.sp, lineHeight = 50.sp, fontWeight = FontWeight.Black,
            letterSpacing = (-2).sp, maxLines = 3, min = 0.4f,
        )
        Box(Modifier.fillMaxWidth().background(y).padding(horizontal = 8.dp, vertical = 4.dp)) {
            Text(artist.uppercase(), color = t.bg, fontSize = 16.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().weight(1f)) {
            Cover(Modifier.weight(1f).fillMaxHeight().border(3.dp, t.text))
        }
        Spacer(Modifier.height(12.dp))
        val p = rememberPosition(vm)
        Box(Modifier.fillMaxWidth().height(22.dp).border(3.dp, t.text)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(p.fraction.coerceAtLeast(0.001f)).background(t.text))
            Canvas(
                Modifier.matchParentSize()
                    .pointerInput(Unit) { detectTapGestures { vm.seekTo((it.x / size.width).coerceIn(0f, 1f)) } },
            ) {}
        }
        Text("${formatTime(p.positionMs)} / ${formatTime(p.durationMs)}", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().height(70.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BrutKey("<<", Modifier.weight(1f), false) { vm.previous() }
            BrutKey(if (playing) "СТОП" else "ИГРАТЬ", Modifier.weight(2f), true) { vm.togglePlay() }
            BrutKey(">>", Modifier.weight(1f), false) { vm.next() }
        }
        // Перемешать и повтор: подсвечены, когда режим включён (выключаются в настройках).
        if (ui.layout.showShuffleRepeat) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().height(52.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BrutKey("МИКС", Modifier.weight(1f), player.shuffle) { vm.toggleShuffle() }
                BrutKey(
                    if (player.repeatMode == Player.REPEAT_MODE_ONE) "ПОВТОР 1" else "ПОВТОР",
                    Modifier.weight(1f), player.repeatMode != Player.REPEAT_MODE_OFF,
                ) { vm.cycleRepeat() }
            }
        }
        Spacer(Modifier.height(8.dp))
        Links(t.text, upper = true)
    }
}

/** Перемешать и повтор маленькими иконками в одну строку — для минималистичных плееров без своего ряда. */
@Composable
private fun PK.ModesRow(muted: Color) {
    val ui = LocalUi.current
    if (!ui.layout.showShuffleRepeat) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        Ico(Icons.Rounded.Shuffle, "Перемешать", if (player.shuffle) ui.accentText else muted, 22.dp, onClick = vm::toggleShuffle)
        Ico(repeatIcon, "Повтор", if (player.repeatMode != Player.REPEAT_MODE_OFF) ui.accentText else muted, 22.dp, onClick = vm::cycleRepeat)
    }
}

@Composable
private fun RowScope.BarHalf(text: String, align: Alignment, onClick: () -> Unit) {
    Box(Modifier.weight(1f).fillMaxHeight().tourSpot(if (text.startsWith("ЕЩЁ")) "more" else null).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp), contentAlignment = align) {
        Text(text, color = LocalUi.current.t.text, fontSize = 15.sp, fontWeight = FontWeight.Black, maxLines = 1)
    }
}

@Composable
private fun BrutKey(text: String, modifier: Modifier, filled: Boolean, onClick: () -> Unit) {
    val t = LocalUi.current.t
    Box(
        modifier.fillMaxHeight().background(if (filled) t.text else t.bg).border(3.dp, t.text).pressable(haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (filled) t.bg else t.text, fontSize = 20.sp, fontWeight = FontWeight.Black) }
}

// =====================================================================
// 16. Modular — всё из одинаковых плиток одной геометрии
// =====================================================================

@Composable
private fun ModularPlayer(k: PK) = with(k) {
    val ui = LocalUi.current
    val t = ui.t
    val r = RoundedCornerShape(14.dp)
    val pos = rememberPosition(vm)
    val gap = 8.dp
    Screen(t.bg) {
        Top(t.text)
        Spacer(Modifier.height(6.dp))
        // Обложка забирает всё свободное место — модули ниже фиксированной высоты.
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Cover(Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true), r)
        }
        Spacer(Modifier.height(gap))
        // Ряд маленьких модулей: время, лайк, перемешивание, повтор.
        Row(Modifier.fillMaxWidth().height(60.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
            Tile(Modifier.weight(2f).fillMaxHeight()) {
                Text(formatTime(pos.positionMs), color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("из " + formatTime(pos.durationMs), color = t.muted, fontSize = 11.sp)
            }
            Tile(Modifier.weight(1f).fillMaxHeight(), onClick = { track?.let(vm::toggleFavorite) }) {
                Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "В избранное", tint = if (liked) ui.accentText else t.muted, modifier = Modifier.size(24.dp))
            }
            Tile(Modifier.weight(1f).fillMaxHeight(), onClick = vm::toggleShuffle) {
                Icon(Icons.Rounded.Shuffle, "Перемешать", tint = if (player.shuffle) ui.accentText else t.muted, modifier = Modifier.size(22.dp))
            }
            Tile(Modifier.weight(1f).fillMaxHeight(), onClick = vm::cycleRepeat) {
                Icon(repeatIcon, "Повтор", tint = if (player.repeatMode != Player.REPEAT_MODE_OFF) ui.accentText else t.muted, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.height(gap))
        // Модуль трека: название, оценка, прогресс.
        Tile(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(artist, color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                StarRow(vm, track)
            }
            Spacer(Modifier.height(4.dp))
            Bar(ui.accent, t.line, 4.dp)
        }
        Spacer(Modifier.height(gap))
        // Управление: те же модули, play — двойной ширины.
        Row(Modifier.fillMaxWidth().height(68.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
            Tile(Modifier.weight(1f).fillMaxHeight(), onClick = vm::previous) {
                Icon(Icons.Rounded.SkipPrevious, "Предыдущий трек", tint = t.text, modifier = Modifier.size(28.dp))
            }
            Tile(Modifier.weight(2f).fillMaxHeight(), filled = true, onClick = vm::togglePlay) {
                Icon(playIcon, playDesc, tint = t.onPrimaryButton, modifier = Modifier.size(34.dp))
            }
            Tile(Modifier.weight(1f).fillMaxHeight(), onClick = vm::next) {
                Icon(Icons.Rounded.SkipNext, "Следующий трек", tint = t.text, modifier = Modifier.size(28.dp))
            }
        }
        Spacer(Modifier.height(gap))
        // Модуль «Далее»: следующие два трека, нажатие открывает очередь.
        val next = player.upNext.take(2)
        Tile(Modifier.fillMaxWidth(), onClick = onQueue, center = false) {
            Text("ДАЛЕЕ", color = t.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Spacer(Modifier.height(6.dp))
            if (next.isEmpty()) {
                Text("Очередь закончится на этом треке", color = t.muted, fontSize = 13.sp)
            }
            next.forEach { e ->
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    CoverArt(e.track, Modifier.size(30.dp), RoundedCornerShape(7.dp), size = 96)
                    Spacer(Modifier.width(10.dp))
                    Text(e.track.title, color = t.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(e.track.artist, color = t.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(90.dp))
                }
            }
        }
        Spacer(Modifier.height(gap))
        Row(Modifier.fillMaxWidth().height(46.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
            Tile(Modifier.weight(1f).fillMaxHeight(), onClick = onLyrics) { Text("Текст", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            Tile(Modifier.weight(1f).fillMaxHeight(), onClick = onQueue) { Text("Очередь", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            Tile(Modifier.weight(1f).fillMaxHeight().tourSpot("more"), onClick = onMore) {
                Text(if (player.sleepAt != null) "Ещё ●" else "Ещё", color = if (player.sleepAt != null) ui.accentText else t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Tile(modifier: Modifier, filled: Boolean = false, onClick: (() -> Unit)? = null, center: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val t = LocalUi.current.t
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (filled) t.primaryButton else t.surface)
            .then(if (onClick != null) Modifier.pressable(onClick = onClick) else Modifier)
            .padding(12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = if (onClick != null && center) Alignment.CenterHorizontally else Alignment.Start,
        content = content,
    )
}

// =====================================================================
// 18. Champagne — круглая обложка в золотом кольце, засечки, тонкие линии
// =====================================================================

@Composable
private fun ChampagnePlayer(k: PK) = with(k) {
    val t = LocalUi.current.t
    val gold = LocalUi.current.accentText
    val serif = FontFamily.Serif
    Screen(Modifier.background(Brush.radialGradient(listOf(lerp(t.bg, gold, 0.10f), t.bg), radius = 1400f))) {
        Top(gold, "Glow", serif)
        Spacer(Modifier.weight(0.4f))
        Box(Modifier.fillMaxWidth(0.78f).aspectRatio(1f).align(Alignment.CenterHorizontally)) {
            Canvas(Modifier.matchParentSize()) {
                drawCircle(gold.copy(alpha = 0.7f), size.minDimension / 2, style = Stroke(1.dp.toPx()))
                drawCircle(gold.copy(alpha = 0.25f), size.minDimension / 2 - 6.dp.toPx(), style = Stroke(0.5.dp.toPx()))
            }
            Cover(Modifier.matchParentSize().padding(12.dp), CircleShape)
        }
        Spacer(Modifier.height(26.dp))
        Text(title, color = t.text, fontSize = 26.sp, fontFamily = serif, fontWeight = FontWeight.Normal, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
        Text(artist, color = gold, fontSize = 13.sp, fontFamily = serif, fontStyle = FontStyle.Italic, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(0.5.dp).background(gold.copy(alpha = 0.4f)))
            Text("  ✦  ", color = gold, fontSize = 10.sp)
            Box(Modifier.weight(1f).height(0.5.dp).background(gold.copy(alpha = 0.4f)))
        }
        Bar(gold, gold.copy(alpha = 0.2f), 1.5.dp, thumb = true)
        Times(t.muted, serif)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            RingKey(Icons.Rounded.SkipPrevious, "Предыдущий трек", 52.dp, gold) { vm.previous() }
            RingKey(playIcon, playDesc, 74.dp, gold) { vm.togglePlay() }
            RingKey(Icons.Rounded.SkipNext, "Следующий трек", 52.dp, gold) { vm.next() }
        }
        ModesRow(t.muted)
        Spacer(Modifier.weight(0.4f))
        Links(gold, font = serif, center = true)
    }
}

@Composable
private fun RingKey(icon: ImageVector, desc: String, size: Dp, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).border(1.dp, color.copy(alpha = 0.7f), CircleShape).pressable(bounded = false, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = color, modifier = Modifier.size(size * 0.46f)) }
}

// =====================================================================
// 23. Aero — воздух: парящая полупрозрачная карточка с тонким контуром
// =====================================================================

@Composable
private fun AeroPlayer(k: PK) = with(k) {
    val t = LocalUi.current.t
    val ice = LocalUi.current.accent
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(lerp(t.bg, ice, 0.10f), t.bg)))) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Brush.radialGradient(listOf(ice.copy(alpha = 0.25f), Color.Transparent), Offset(size.width * 0.8f, size.height * 0.15f), size.width * 0.7f), size.width * 0.7f, Offset(size.width * 0.8f, size.height * 0.15f))
            drawCircle(Brush.radialGradient(listOf(ice.copy(alpha = 0.14f), Color.Transparent), Offset(size.width * 0.1f, size.height * 0.75f), size.width * 0.6f), size.width * 0.6f, Offset(size.width * 0.1f, size.height * 0.75f))
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp)) {
            Top(t.text)
            Spacer(Modifier.weight(0.3f))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(Brush.verticalGradient(listOf(t.text.copy(alpha = 0.08f), t.text.copy(alpha = 0.03f))))
                    .border(1.dp, Brush.verticalGradient(listOf(t.text.copy(alpha = 0.5f), t.text.copy(alpha = 0.1f))), RoundedCornerShape(28.dp))
                    .padding(16.dp),
            ) {
                Cover(Modifier.fillMaxWidth().aspectRatio(1f).border(1.dp, t.text.copy(alpha = 0.25f), RoundedCornerShape(20.dp)), RoundedCornerShape(20.dp))
                Spacer(Modifier.height(16.dp))
                Text(title, color = t.text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                Text(artist, color = t.muted, fontSize = 14.sp, maxLines = 1)
                Spacer(Modifier.height(8.dp))
                Bar(ice, t.text.copy(alpha = 0.12f), 2.dp, thumb = true)
                Times(t.muted)
            }
            Spacer(Modifier.weight(0.3f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RingKey(Icons.Rounded.SkipPrevious, "Предыдущий трек", 52.dp, t.text) { vm.previous() }
                Box(
                    Modifier.size(72.dp).clip(CircleShape)
                        .background(Brush.linearGradient(listOf(lerp(ice, Color.White, 0.5f), ice)))
                        .pressable(bounded = false, haptic = true) { vm.togglePlay() },
                    contentAlignment = Alignment.Center,
                ) { Icon(playIcon, playDesc, tint = Color(0xFF0E141B), modifier = Modifier.size(34.dp)) }
                RingKey(Icons.Rounded.SkipNext, "Следующий трек", 52.dp, t.text) { vm.next() }
            }
            ModesRow(t.muted)
            Spacer(Modifier.height(10.dp))
            Links(t.muted)
        }
    }
}

// =====================================================================
// 24. Dot Matrix — время точками, круглая обложка в точечном кольце
// =====================================================================

@Composable
private fun DotMatrixPlayer(k: PK) = with(k) {
    val t = LocalUi.current.t
    val red = LocalUi.current.accent
    val pos = rememberPosition(vm)
    Screen(t.bg) {
        Top(t.text, "● GLOW", FontFamily.Monospace)
        Spacer(Modifier.height(10.dp))
        DotText(formatTime(pos.positionMs), t.text, Modifier.fillMaxWidth().height(70.dp))
        Spacer(Modifier.weight(0.3f))
        Box(Modifier.fillMaxWidth(0.72f).aspectRatio(1f).align(Alignment.CenterHorizontally)) {
            // Кольцо из точек = прогресс трека.
            Canvas(Modifier.matchParentSize()) {
                val n = 72
                val r = size.minDimension / 2 - 4.dp.toPx()
                val lit = (pos.fraction * n).toInt()
                for (i in 0 until n) {
                    val a = Math.toRadians(-90.0 + 360.0 * i / n)
                    drawCircle(
                        if (i <= lit) (if (i == lit) red else t.text) else t.line,
                        2.4.dp.toPx(),
                        Offset(center.x + (kotlin.math.cos(a) * r).toFloat(), center.y + (kotlin.math.sin(a) * r).toFloat()),
                    )
                }
            }
            Cover(Modifier.matchParentSize().padding(18.dp), CircleShape)
        }
        Spacer(Modifier.weight(0.3f))
        Text(title.uppercase(), color = t.text, fontSize = 20.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
        Text(artist.uppercase(), color = t.muted, fontSize = 13.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
        Spacer(Modifier.height(10.dp))
        DotSeekBar(pos.fraction, vm::seekTo, red, t.line)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Ico(Icons.Rounded.SkipPrevious, "Предыдущий трек", t.text, 30.dp, onClick = vm::previous)
            Box(
                Modifier.size(70.dp).clip(CircleShape).background(t.text).pressable(bounded = false, haptic = true) { vm.togglePlay() },
                contentAlignment = Alignment.Center,
            ) { Icon(playIcon, playDesc, tint = t.bg, modifier = Modifier.size(32.dp)) }
            Ico(Icons.Rounded.SkipNext, "Следующий трек", t.text, 30.dp, onClick = vm::next)
        }
        ModesRow(t.muted)
        Links(t.muted, upper = true, font = FontFamily.Monospace)
    }
}

/** Текст из точек 5×7, как на матричном дисплее. Цифры и двоеточие. */
@Composable
private fun DotText(text: String, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val glyphs = text.map { DOT_FONT[it] ?: DOT_FONT.getValue(' ') }
        val cols = glyphs.sumOf { (it.firstOrNull()?.length ?: 0) + 1 }
        val cell = minOf(size.height / 7f, size.width / cols)
        var x = (size.width - cols * cell) / 2
        val y0 = (size.height - 7 * cell) / 2
        glyphs.forEach { g ->
            g.forEachIndexed { row, line ->
                line.forEachIndexed { col, ch ->
                    val c = Offset(x + col * cell + cell / 2, y0 + row * cell + cell / 2)
                    drawCircle(if (ch == '#') color else color.copy(alpha = 0.06f), cell * 0.36f, c)
                }
            }
            x += ((g.firstOrNull()?.length ?: 0) + 1) * cell
        }
    }
}

private val DOT_FONT: Map<Char, List<String>> = mapOf(
    '0' to listOf(".###.", "#...#", "#..##", "#.#.#", "##..#", "#...#", ".###."),
    '1' to listOf("..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###."),
    '2' to listOf(".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####"),
    '3' to listOf("#####", "...#.", "..#..", "...#.", "....#", "#...#", ".###."),
    '4' to listOf("...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#."),
    '5' to listOf("#####", "#....", "####.", "....#", "....#", "#...#", ".###."),
    '6' to listOf("..##.", ".#...", "#....", "####.", "#...#", "#...#", ".###."),
    '7' to listOf("#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#..."),
    '8' to listOf(".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###."),
    '9' to listOf(".###.", "#...#", "#...#", ".####", "....#", "...#.", ".##.."),
    ':' to listOf(".", ".", "#", ".", "#", ".", "."),
    ' ' to listOf("..", "..", "..", "..", "..", "..", ".."),
)

