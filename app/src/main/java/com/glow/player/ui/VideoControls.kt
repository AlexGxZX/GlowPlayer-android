package com.glow.player.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.data.AppStyle
import com.glow.player.data.Chapter
import com.glow.player.data.VideoPreview
import com.glow.player.playback.VideoEngine
import com.glow.player.playback.VideoItem
import com.glow.player.playback.VideoState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** 2.4: скорости видео — и в панели, и в Glow Flow. */
internal val VIDEO_SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

internal fun speedLabel(s: Float): String = (if (s % 1f == 0f) s.toInt().toString() else s.toString()) + "×"

// ================================================================ Характер стиля (фишка 2)

internal enum class VideoBar { ROUND, SQUARE, DOTS, WAVY, THIN }

/** Как управление видео выглядит в этом стиле: кнопка, полоса, плашки. */
@Immutable
internal class VideoSkin(
    val play: Shape,
    val fill: Brush,
    val icon: Color,
    val border: Color? = null,
    val bar: VideoBar = VideoBar.ROUND,
    val chip: Shape = RoundedCornerShape(50),
    /** Кнопка с ушками: значок стоит ниже середины. */
    val ears: Boolean = false,
)

@Composable
internal fun videoSkin(): VideoSkin {
    val ui = LocalUi.current
    val accent = ui.accent
    return remember(ui.style, accent, ui.t.radius) {
        // Значок виден и на белом, и на тёмном акценте.
        val on = if (accent.luminance() > 0.55f) Color(0xFF101014) else Color.White
        val solid = SolidColor(accent.copy(alpha = 0.9f))
        val thin = SolidColor(Color.Black.copy(alpha = 0.25f))
        val square = RoundedCornerShape(ui.t.radius.coerceAtMost(12.dp))
        when (ui.style) {
            AppStyle.BRUTALIST -> VideoSkin(RectangleShape, solid, on, Color.White, VideoBar.SQUARE, RectangleShape)
            AppStyle.SWISS -> VideoSkin(RectangleShape, solid, on, null, VideoBar.SQUARE, RectangleShape)
            AppStyle.MODULAR, AppStyle.MONO -> VideoSkin(square, solid, on, null, VideoBar.SQUARE, square)
            AppStyle.DOT_MATRIX -> VideoSkin(square, thin, accent.readableOn(false), accent, VideoBar.DOTS, square)
            AppStyle.GLASS, AppStyle.MATERIAL_GLASS, AppStyle.AERO -> VideoSkin(
                CircleShape, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.38f), Color.White.copy(alpha = 0.12f))),
                Color.White, Color.White.copy(alpha = 0.5f),
            )
            AppStyle.HOLO -> VideoSkin(CircleShape, Brush.linearGradient(HOLO_COLORS), Color(0xFF14141C))
            AppStyle.ORGANIC -> VideoSkin(blobShape, Brush.linearGradient(listOf(accent, ORGANIC_COLORS[2])), on, bar = VideoBar.WAVY)
            AppStyle.PREMIUM, AppStyle.CHAMPAGNE, AppStyle.NORDIC, AppStyle.GALLERY ->
                VideoSkin(CircleShape, thin, accent.readableOn(false), accent.readableOn(false).copy(alpha = 0.9f), VideoBar.THIN)
            AppStyle.MATERIAL_YOU, AppStyle.TONAL_CARDS, AppStyle.MONET_LIGHT, AppStyle.AMOLED_YOU ->
                VideoSkin(RoundedCornerShape(24.dp), solid, on, chip = RoundedCornerShape(10.dp))
            AppStyle.EXPRESSIVE, AppStyle.WAVY -> VideoSkin(cookieShape(9, 0.08f, 0f), solid, on, bar = VideoBar.WAVY)
            AppStyle.KITTY, AppStyle.MOON_CAT -> VideoSkin(earsCircleShape, solid, on, ears = true)
            else -> VideoSkin(CircleShape, solid, on)
        }
    }
}

@Composable
internal fun VideoPlayButton(skin: VideoSkin, playing: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(if (skin.ears) 80.dp else 72.dp).clip(skin.play).background(skin.fill)
            .then(if (skin.border != null) Modifier.border(if (skin.play == RectangleShape) 3.dp else 1.5.dp, skin.border, skin.play) else Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (playing) "Пауза" else "Играть",
            tint = skin.icon, modifier = Modifier.padding(top = if (skin.ears) 12.dp else 0.dp).size(40.dp),
        )
    }
}

/** Небольшая плашка-кнопка над полосой: «Кадр», A–B, «Открытка». */
@Composable
internal fun VideoChip(text: String, skin: VideoSkin, on: Boolean = false, onClick: () -> Unit) {
    val accent = LocalUi.current.accent
    Box(
        Modifier.clip(skin.chip).background(if (on) accent.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.45f))
            .then(if (skin.border != null) Modifier.border(1.dp, skin.border.copy(alpha = 0.6f), skin.chip) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(text, color = if (on && accent.luminance() > 0.55f) Color(0xFF101014) else Color.White, fontSize = 13.sp, maxLines = 1)
    }
}

// ================================================================ Перемотка (фишка 15)

/** Кадр для места [ms]: сразу соседний готовый, точный — как только прочитается. */
@Composable
internal fun FramePreview(preview: VideoPreview?, ms: Long, chapter: String?, skin: VideoSkin, modifier: Modifier = Modifier) {
    var frame by remember(preview) { mutableStateOf<Bitmap?>(null) }
    val slot = preview?.slot(ms)
    LaunchedEffect(preview, slot) {
        if (preview != null && slot != null) (preview.cached(slot) ?: preview.at(slot))?.let { frame = it }
    }
    val shape = if (skin.bar == VideoBar.SQUARE || skin.bar == VideoBar.DOTS) RectangleShape else RoundedCornerShape(12.dp)
    Column(
        modifier.widthIn(max = 176.dp).clip(shape).background(Color(0xE6101018))
            .then(if (skin.border != null) Modifier.border(1.dp, skin.border, shape) else Modifier).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        frame?.let {
            Image(
                it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.size(168.dp, (168f * it.height / it.width).coerceIn(60f, 168f).dp).clip(shape),
            )
        }
        if (!chapter.isNullOrBlank()) {
            Text(AnnotatedString(chapter), color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
        }
        Text(AnnotatedString(formatTime(ms)), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 2.dp))
    }
}

@Composable
internal fun rememberVideoPreview(item: VideoItem?, durationMs: Long): VideoPreview? {
    val context = LocalContext.current
    val preview = remember(item?.id, durationMs > 0) {
        if (item == null || durationMs <= 0) null else VideoPreview(context.applicationContext, item.uri, durationMs)
    }
    DisposableEffect(preview) {
        // Экран уже закрывается, поэтому не в его scope.
        onDispose { if (preview != null) CoroutineScope(Dispatchers.IO).launch { preview.close() } }
    }
    return preview
}

/**
 * Полоса перемотки: громкость по длине видео, разрывы на границах глав, отрезок A–B.
 * [onScrub] — место под пальцем (null — отпустили), перемотка случается один раз, в конце.
 */
@Composable
internal fun VideoSeekBar(
    position: Long,
    duration: Long,
    chapters: List<Chapter>,
    wave: FloatArray?,
    loopA: Long?,
    loopB: Long?,
    skin: VideoSkin,
    onScrub: (Long?) -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ui = LocalUi.current
    val dur = duration.coerceAtLeast(1L)
    val scrubTo by rememberUpdatedState(onScrub)
    val seekTo by rememberUpdatedState(onSeek)
    var finger by remember { mutableStateOf<Float?>(null) }
    val fill = if (ui.accent.luminance() < 0.12f) ui.accent.readableOn(false) else ui.accent
    val brush: Brush = if (ui.style == AppStyle.HOLO) Brush.horizontalGradient(HOLO_COLORS) else SolidColor(fill)
    val label = I18n.tr("Перемотка видео")
    Canvas(
        modifier
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo((position.toFloat() / dur).coerceIn(0f, 1f), 0f..1f)
                setProgress { seekTo((it.coerceIn(0f, 1f) * dur).toLong()); true }
            }
            .pointerInput(dur) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    fun set(x: Float) {
                        val f = (x / size.width).coerceIn(0f, 1f)
                        finger = f
                        scrubTo((f * dur).toLong())
                    }
                    set(down.position.x)
                    val done = horizontalDrag(down.id) { set(it.position.x); it.consume() }
                    val f = finger
                    finger = null
                    scrubTo(null)
                    if (done && f != null) seekTo((f * dur).toLong())
                }
            },
    ) {
        val mid = size.height * 0.68f
        val w = size.width
        val at = finger ?: (position.toFloat() / dur).coerceIn(0f, 1f)
        val x = at * w
        val h = when (skin.bar) { VideoBar.THIN -> 2.dp; VideoBar.SQUARE -> 6.dp; else -> 4.dp }.toPx()
        val back = Color.White.copy(alpha = 0.28f)

        // Громкость: где тихий разговор, а где громкая сцена или песня.
        wave?.let { v ->
            val step = w / v.size
            val top = mid - h
            v.forEachIndexed { i, a ->
                val bh = a * (top - 2.dp.toPx())
                if (bh > 0.5f) drawRect(
                    if ((i + 0.5f) * step <= x) fill.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.22f),
                    Offset(i * step + step * 0.15f, top - bh), Size(step * 0.7f, bh),
                )
            }
        }
        if (loopA != null) {
            val a = loopA.toFloat() / dur * w
            val b = loopB?.let { it.toFloat() / dur * w }
            if (b != null) drawRect(fill.copy(alpha = 0.25f), Offset(a, 0f), Size(b - a, size.height))
            listOfNotNull(a, b).forEach { drawRect(Color.White, Offset(it - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height)) }
        }

        // Главы делят полосу на части.
        val gap = 1.5.dp.toPx()
        val edges = buildList {
            add(0f)
            chapters.forEach { val c = it.startMs.toFloat() / dur * w; if (c > gap * 3 && c < w - gap * 3) add(c) }
            add(w)
        }
        val round = if (skin.bar == VideoBar.SQUARE) CornerRadius.Zero else CornerRadius(h / 2)
        when (skin.bar) {
            VideoBar.DOTS -> {
                val s = 7.dp.toPx()
                var d = s / 2
                while (d < w) { drawRect(if (d <= x) fill else back, Offset(d - s * 0.3f, mid - s * 0.3f), Size(s * 0.6f, s * 0.6f)); d += s }
                edges.drop(1).dropLast(1).forEach { drawRect(Color.White, Offset(it - gap / 2, mid - s), Size(gap, s * 2)) }
            }
            else -> for (i in 0 until edges.size - 1) {
                val l = edges[i] + if (i == 0) 0f else gap / 2
                val r = edges[i + 1] - if (i == edges.size - 2) 0f else gap / 2
                drawRoundRect(back, Offset(l, mid - h / 2), Size((r - l).coerceAtLeast(0f), h), round)
                val until = minOf(r, x)
                if (until > l) {
                    if (skin.bar == VideoBar.WAVY) {
                        val p = androidx.compose.ui.graphics.Path()
                        var px = l
                        p.moveTo(px, mid + sin(px / 9.dp.toPx() * PI.toFloat()) * h * 0.7f)
                        while (px < until) { px = minOf(px + 3f, until); p.lineTo(px, mid + sin(px / 9.dp.toPx() * PI.toFloat()) * h * 0.7f) }
                        drawPath(p, brush, style = Stroke(h))
                    } else drawRoundRect(brush, Offset(l, mid - h / 2), Size(until - l, h), round)
                }
            }
        }
        val big = if (finger != null) 1.35f else 1f
        when (skin.bar) {
            VideoBar.SQUARE, VideoBar.DOTS -> (6.dp.toPx() * big).let { drawRect(Color.White, Offset(x - it / 2, mid - it * 1.4f), Size(it, it * 2.8f)) }
            VideoBar.THIN -> drawCircle(Color.White, 4.dp.toPx() * big, Offset(x, mid))
            else -> drawCircle(Color.White, 7.dp.toPx() * big, Offset(x, mid))
        }
    }
}

// ================================================================ Субтитры (фишка 9)

/** Субтитры тем же начертанием, что и тексты песен этого стиля, и перевод под ними. */
@Composable
internal fun VideoSubtitles(lines: List<String>, second: List<String>, pip: Boolean, modifier: Modifier) {
    if (lines.isEmpty() && second.isEmpty()) return
    val look = lyricLook()
    val k = if (pip) 0.42f else 0.72f
    // Светлые стили пишут тёмным, а под субтитрами — любое кино.
    val main = if (look.active.luminance() < 0.35f) Color.White else look.active
    val shadow = Shadow(Color.Black, Offset(0f, 2f), 10f)
    fun shown(l: List<String>) = l.joinToString("\n").let { if (look.upper) it.uppercase() else it }
    Column(
        modifier.clip(RoundedCornerShape(if (LocalUi.current.t.square) 0.dp else 10.dp))
            .background(if (look.glassLine) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.38f)).padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (lines.isNotEmpty()) SubLine(shown(lines), look, main, look.size * k, shadow, look.brush)
        if (second.isNotEmpty()) SubLine(shown(second), look, Color.White.copy(alpha = 0.78f), look.size * (k * 0.78f), shadow, null)
    }
}

@Composable
private fun SubLine(text: String, look: LyricLook, color: Color, size: TextUnit, shadow: Shadow, brush: Brush?) {
    val base = androidx.compose.material3.LocalTextStyle.current
    val style = base.merge(if (brush != null) TextStyle(brush = brush, shadow = shadow) else TextStyle(color = color, shadow = shadow))
    Text(
        AnnotatedString(text), color = if (brush != null) Color.Unspecified else color, fontSize = size, lineHeight = size * 1.25f,
        fontWeight = look.weight, fontFamily = look.font, textAlign = TextAlign.Center, style = style,
    )
}

// ================================================================ Панели

internal enum class VideoPanel { NONE, SETTINGS, CHAPTERS }

/** Что панель умеет кроме самого [VideoEngine]: делает экран или MainViewModel. */
internal class VideoPanelActions(
    val cover: () -> Unit,
    val resetCover: () -> Unit,
    val postcard: () -> Unit,
    val continueOnPc: () -> Unit,
    val saveConcert: () -> Unit,
    val removeConcert: () -> Unit,
)

@Composable
internal fun VideoSettingsPanel(st: VideoState, hasCover: Boolean, own: Boolean, actions: VideoPanelActions, onClose: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val ui = LocalUi.current
    val skin = videoSkin()
    var bg by remember { mutableStateOf(VideoEngine.backgroundAudio(context)) }
    var autoPip by remember { mutableStateOf(VideoEngine.autoPip(context)) }
    val glow by VideoEngine.glow(context).collectAsStateWithLifecycle()
    val dialog by VideoEngine.dialog.collectAsStateWithLifecycle()
    PanelFrame("Видео", onClose, modifier) {
        PanelLabel("Звук")
        if (st.audio.size < 2) PanelNote("Одна дорожка")
        else st.audio.forEach { o -> TrackChoice(o.label, o.selected) { VideoEngine.selectTrack(context, o) } }
        VSwitchRow("Чёткие диалоги", dialog) { VideoEngine.setDialog(context, it) }
        PanelNote("Речь громче, взрывы и музыка тише")

        PanelLabel("Субтитры")
        TrackChoice("Выключены", st.textOff) { VideoEngine.subtitlesOff(context) }
        st.text.forEach { o -> TrackChoice(o.label, o.selected && !st.textOff) { VideoEngine.selectTrack(context, o) } }
        if (st.text.isEmpty()) PanelNote("В файле нет субтитров") else PanelNote("Язык запоминается для следующих видео.")
        if (st.text.size > 1) {
            PanelLabel("Вторая строка — перевод")
            TrackChoice("Без перевода", st.translation == null) { VideoEngine.translation(context, null) }
            st.text.forEach { o ->
                val on = st.translation?.let { it.groupIndex == o.groupIndex && it.trackIndex == o.trackIndex } == true
                TrackChoice(o.label, on) { VideoEngine.translation(context, o) }
            }
        }

        PanelLabel("Скорость")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            VIDEO_SPEEDS.forEach { s -> VideoChip(speedLabel(s), skin, abs(st.speed - s) < 0.01f) { VideoEngine.setSpeed(s) } }
        }

        PanelLabel("Свечение вокруг кадра")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Нет", "Мягкое", "Яркое").forEachIndexed { i, n -> VideoChip(n, skin, glow == i) { VideoEngine.setGlow(context, i) } }
        }

        PanelLabel("Кадр")
        ActionRow("Открытка из кадра", actions.postcard)
        if (own) {
            ActionRow("Сделать кадр обложкой", actions.cover)
            if (hasCover) ActionRow("Вернуть обычную обложку", actions.resetCover)
        }

        PanelLabel("Просмотр")
        ActionRow("Продолжить на ПК", actions.continueOnPc)
        VSwitchRow("Звук в фоне, если свернуть Glow", bg) { bg = it; VideoEngine.setBackgroundAudio(context, it) }
        if (Build.VERSION.SDK_INT >= 26) VSwitchRow("Картинка в картинке при сворачивании", autoPip) { autoPip = it; VideoEngine.setAutoPip(context, it) }
    }
}

/** Главы: переход и «концерт → альбом» (фишка 7). */
@Composable
internal fun VideoChaptersPanel(st: VideoState, position: Long, own: Boolean, saved: Boolean, actions: VideoPanelActions, onClose: () -> Unit, modifier: Modifier) {
    val ui = LocalUi.current
    val now = VideoEngine.chapterAt(position, st.chapters)
    PanelFrame("Главы", onClose, modifier) {
        if (own) {
            if (saved) ActionRow("Убрать альбом концерта", actions.removeConcert)
            else {
                ActionRow("Сохранить концерт альбомом", actions.saveConcert)
                PanelNote("Каждая глава станет песней в медиатеке. Видео не копируется.")
            }
            Spacer(Modifier.padding(4.dp))
        }
        st.chapters.forEachIndexed { i, c ->
            val on = c === now
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (on) ui.accent.copy(alpha = 0.25f) else Color.Transparent)
                    .clickable { VideoEngine.seekTo(c.startMs) }.padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (c.title.isBlank()) Text("Глава ${i + 1}", color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                else Text(AnnotatedString(c.title), color = Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(AnnotatedString(formatTime(c.startMs)), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.padding(start = 10.dp))
            }
        }
    }
}

@Composable
private fun PanelFrame(title: String, onClose: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxHeight().widthIn(max = 340.dp).fillMaxWidth(0.85f).background(Color(0xF0101018))
            // Касания панели не доходят до жестов видео под ней.
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }
            .statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            RoundIconButton(Icons.Rounded.Close, "Закрыть", onClose, size = 40.dp, iconSize = 20.dp, tint = Color.White)
        }
        content()
    }
}

@Composable
private fun PanelLabel(text: String) {
    Text(text.uppercase(), color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
}

@Composable
private fun PanelNote(text: String) {
    Text(text, color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
}

@Composable
private fun ActionRow(label: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
    ) { Text(label, color = Color.White, fontSize = 14.sp) }
}

@Composable
private fun TrackChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    val ui = LocalUi.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (selected) ui.accent.copy(alpha = 0.25f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (selected) ui.accent else Color.White.copy(alpha = 0.2f)))
        Spacer(Modifier.width(10.dp))
        Text(label, color = Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun VSwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
        GlowSwitch(checked, onChange)
    }
}
