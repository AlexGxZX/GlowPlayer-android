package com.glow.player.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Build
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.data.AppStyle
import com.glow.player.MainViewModel
import com.glow.player.data.Concerts
import com.glow.player.data.VideoLibrary
import com.glow.player.data.VideoWave
import com.glow.player.net.PcVideo
import com.glow.player.playback.VideoCommand
import com.glow.player.playback.VideoEngine
import com.glow.player.playback.VideoItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private fun Context.videoActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private val videoPermission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE

// ================================================================ Раздел «Видео»

/** 2.3: раздел «Видео» — все видео телефона, по папкам, с отметкой «досмотрено до». */
@Composable
fun VideosScreen(vm: MainViewModel, onBack: () -> Unit, onOpenVideo: () -> Unit, bottomInset: Boolean) {
    val ui = LocalUi.current
    val t = ui.t
    val context = LocalContext.current
    val glass = ui.style == AppStyle.GLASS
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, videoPermission) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(videoPermission) }
    // Список уже есть у MainViewModel; пока он не готов — «Ищу видео…», а не «не нашлось».
    val known by vm.videos.collectAsStateWithLifecycle()
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(granted) {
        if (granted) { vm.refreshVideos().join(); loaded = true }
    }
    val videos = if (known.isEmpty() && granted && !loaded) null else known
    val pcVideos by vm.pcVideos.collectAsStateWithLifecycle()
    val handoff by vm.pcHandoff.collectAsStateWithLifecycle()
    val pcJob by vm.pcVideoJob.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshPcVideos() }
    var onPc by remember { mutableStateOf(false) }
    var folder by remember { mutableStateOf<String?>(null) }
    val all = videos.orEmpty()
    val folders = remember(all) { all.groupingBy { it.folder }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val shown = remember(all, folder) { if (folder == null) all else all.filter { it.folder == folder } }

    Box(Modifier.fillMaxSize()) {
        if (glass) GlassBackdrop(ui.accent) else AmbientBackdrop(ui.accent, ui.glow * 0.7f)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = top + 12.dp,
                bottom = bottom + if (bottomInset) BottomInset + 20.dp else 40.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface, glassy = glass)
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("Видео", color = t.text, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                    Text(
                        when {
                            !granted -> "Нужен доступ к видео на телефоне"
                            videos == null -> "Ищу видео…"
                            else -> "${all.size} видео · свечение кадра, дорожки, субтитры, «картинка в картинке»"
                        },
                        color = t.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp),
                    )
                    if (!granted) {
                        Box(
                            Modifier.padding(top = 14.dp).clip(RoundedCornerShape(50)).background(ui.accent)
                                .clickable { ask.launch(videoPermission) }.padding(horizontal = 16.dp, vertical = 9.dp),
                        ) { Text("Разрешить доступ", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                    }
                    handoff?.let { h ->
                        HandoffCard(h, pcJob?.takeIf { it.first == h.id }?.second, onOpen = { vm.openPcVideo(h, onOpenVideo) }, onCancel = vm::cancelPcVideo, onClose = vm::dismissHandoff)
                    }
                    if (folders.size > 1 || pcVideos.isNotEmpty()) {
                        Row(
                            Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            VChip("Все", folder == null && !onPc) { folder = null; onPc = false }
                            if (pcVideos.isNotEmpty()) VChip("На ПК", onPc) { onPc = true }
                            folders.forEach { f -> VChip(f.ifBlank { "Без папки" }, folder == f && !onPc) { folder = f; onPc = false } }
                        }
                    }
                }
            }
            if (onPc) {
                items(pcVideos, key = { "pc:${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { v ->
                    PcVideoRow(
                        v, onPhone = remember(v, known) { vm.videoOnPhone(v) != null }, part = pcJob?.takeIf { it.first == v.id }?.second,
                        onOpen = { vm.openPcVideo(v, onOpenVideo) }, onCancel = vm::cancelPcVideo,
                    )
                }
                return@LazyVerticalGrid
            }
            items(shown, key = { it.id }) { v ->
                VideoTile(v) {
                    VideoEngine.open(context, v)
                    onOpenVideo()
                }
            }
            if (videos != null && granted && all.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("На телефоне не нашлось видео.", color = t.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 24.dp))
                }
            }
        }
    }
}

/** «Продолжить на телефоне» с ПК. */
@Composable
internal fun HandoffCard(v: PcVideo, part: Float?, onOpen: () -> Unit, onCancel: () -> Unit, onClose: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp).clip(t.cardShape)
            .background(Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.lerp(t.surfaceStrong, ui.accent, 0.35f), t.surfaceStrong)))
            .clickable(enabled = part == null, onClick = onOpen).padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Досмотреть с ПК", color = t.muted, fontSize = 12.sp)
            Text(AnnotatedString(v.title), color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (part != null) "Скачиваю: ${(part * 100).roundToInt()}%" else "с ${formatTime(v.posMs)}", color = t.muted, fontSize = 13.sp)
        }
        RoundIconButton(Icons.Rounded.Close, if (part != null) "Отменить загрузку" else "Не нужно", if (part != null) onCancel else onClose)
    }
}

@Composable
private fun PcVideoRow(v: PcVideo, onPhone: Boolean, part: Float?, onOpen: () -> Unit, onCancel: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Row(
        Modifier.fillMaxWidth().clip(t.cardShape).background(t.surface).clickable(enabled = part == null, onClick = onOpen).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(AnnotatedString(v.title), color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    part != null -> "Скачиваю: ${(part * 100).roundToInt()}%"
                    onPhone -> "Есть на телефоне"
                    else -> "Скачать и смотреть · ${v.size / 1_048_576} МБ"
                },
                color = t.muted, fontSize = 12.sp,
            )
        }
        if (part != null) RoundIconButton(Icons.Rounded.Close, "Отменить загрузку", onCancel, size = 40.dp)
        else if (v.posMs > 0) Text(AnnotatedString(formatTime(v.posMs)), color = ui.accentText, fontSize = 12.sp)
    }
}

@Composable
private fun VChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) ui.accent else t.surface)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
    ) { Text(text, color = if (selected) Color.White else t.text, fontSize = 13.sp, maxLines = 1) }
}

@Composable
private fun VideoTile(v: VideoItem, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val context = LocalContext.current
    val covers by VideoLibrary.coverVersion.collectAsStateWithLifecycle()
    val thumb by produceState(VideoLibrary.cachedThumb(v.id), v.id, covers) { value = VideoLibrary.thumb(context, v) }
    val watched = remember(v.id) { VideoEngine.watchedFraction(context, v) }
    Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(placeholderBrush(v.id)),
        ) {
            thumb?.let {
                Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (v.durationMs > 0) {
                Text(
                    formatTime(v.durationMs),
                    color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            if (watched > 0.01f) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.Black.copy(alpha = 0.4f))) {
                    Box(Modifier.fillMaxWidth(watched).fillMaxHeight().background(ui.accent))
                }
            }
        }
        Text(
            v.title, color = t.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
    }
}

// ================================================================ «Пилюля»: видео играет звуком в фоне

/** Видео ушло в «Только звук» — маленькая плашка поверх приложения: вернуться к картинке, пауза, закрыть. */
@Composable
fun VideoPill(modifier: Modifier, onOpen: () -> Unit) {
    val st by VideoEngine.state.collectAsStateWithLifecycle()
    val pip by VideoEngine.inPip.collectAsStateWithLifecycle()
    val item = st.item ?: return
    if (pip) return
    val ui = LocalUi.current
    val context = LocalContext.current
    Row(
        modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(50)).background(Color(0xE6101018))
            .clickable(onClick = onOpen).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Headphones, contentDescription = null, tint = ui.accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(item.title, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(4.dp))
        RoundIconButton(if (st.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Пауза", { VideoEngine.toggle() }, size = 34.dp, iconSize = 20.dp, tint = Color.White)
        RoundIconButton(Icons.Rounded.Close, "Закрыть видео", { VideoEngine.close(context) }, size = 34.dp, iconSize = 18.dp, tint = Color.White)
    }
}

// ================================================================ Экран видео

private enum class DragMode { SEEK, BRIGHT, VOLUME }

/**
 * 2.3: экран видео. Кадр в TextureView (его можно обрезать и читать цвета краёв для свечения),
 * жесты: двойной тап по краям ±10 с, в центре — пауза; удержание — 2×; свайп по горизонтали — перемотка,
 * по вертикали слева — яркость, справа — громкость.
 */
@Composable
fun VideoPlayerScreen(vm: MainViewModel, onLeave: () -> Unit) {
    val ui = LocalUi.current
    val context = LocalContext.current
    val activity = remember(context) { context.videoActivity() }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val st by VideoEngine.state.collectAsStateWithLifecycle()
    val cues by VideoEngine.cues.collectAsStateWithLifecycle()
    val pip by VideoEngine.inPip.collectAsStateWithLifecycle()
    var controls by remember { mutableStateOf(true) }
    var touchedAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val cues2 by VideoEngine.cues2.collectAsStateWithLifecycle()
    var panel by remember { mutableStateOf(VideoPanel.NONE) }
    val glow by VideoEngine.glow(context).collectAsStateWithLifecycle()
    val skin = videoSkin()
    var postcard by remember { mutableStateOf<Postcard?>(null) }
    // Место под пальцем при перемотке — для превью кадра.
    var scrub by remember { mutableStateOf<Long?>(null) }
    val preview = rememberVideoPreview(st.item, st.durationMs)
    // Волну считаем, только когда видео уже идёт: открытие важнее.
    val wave by produceState<FloatArray?>(null, st.item?.id, st.durationMs > 0) {
        value = null
        val item = st.item ?: return@produceState
        if (st.durationMs <= 0) return@produceState
        delay(2_500)
        value = VideoWave.load(context, item.copy(durationMs = st.durationMs))
    }
    val covers by VideoLibrary.coverVersion.collectAsStateWithLifecycle()
    val concerts by Concerts.list.collectAsStateWithLifecycle()
    // Видео из другого приложения («Открыть с помощью») живёт, пока открыто: ни обложки, ни альбома у него быть не может.
    val own = st.item?.let { it.id < 1L shl 50 } == true
    var zoom by remember { mutableIntStateOf(VideoEngine.zoom(context)) }
    var hint by remember { mutableStateOf<String?>(null) }
    var keepAudio by remember { mutableStateOf(false) }
    var landscape by remember { mutableStateOf(false) }
    var texture by remember { mutableStateOf<TextureView?>(null) }
    val position by produceState(0L) {
        while (true) {
            value = VideoEngine.position()
            delay(250)
        }
    }

    // Открыли экран — картинка снова нужна; полноэкранный режим без системных панелей.
    LaunchedEffect(Unit) { VideoEngine.setAudioOnly(false) }
    DisposableEffect(activity) {
        VideoEngine.screenVisible = true
        val window = activity?.window
        val insets = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        insets?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets?.hide(WindowInsetsCompat.Type.systemBars())
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            VideoEngine.screenVisible = false
            insets?.show(WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window?.let { w ->
                val lp = w.attributes
                lp.screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                w.attributes = lp
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    // Ушли с экрана: «Только звук» — играет дальше в фоне, иначе видео закрывается.
    DisposableEffect(Unit) {
        onDispose {
            if (keepAudio) VideoEngine.setAudioOnly(true) else VideoEngine.close(context)
        }
    }
    // Свернули Glow без PiP: звук дальше (если включено), кадры не декодируем. Закрыли окно PiP — пауза.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var pipEndedAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(pip) { if (!pip) pipEndedAt = System.currentTimeMillis() }
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_STOP -> {
                    if (VideoEngine.inPip.value || System.currentTimeMillis() - pipEndedAt < 1500) VideoEngine.pause()
                    else if (VideoEngine.backgroundAudio(context)) VideoEngine.setAudioOnly(true)
                    else VideoEngine.pause()
                }
                Lifecycle.Event.ON_START -> VideoEngine.setAudioOnly(false)
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    // Просьбы схем Glow Flow.
    LaunchedEffect(Unit) {
        VideoEngine.commands.collect { c ->
            when (c) {
                VideoCommand.AUDIO_ONLY -> { keepAudio = true; onLeave() }
                VideoCommand.PIP -> VideoEngine.enterPip?.invoke()
                VideoCommand.FULLSCREEN -> {
                    // Вертикальному видео поворот только мешает.
                    val s = VideoEngine.state.value
                    if (s.height == 0 || s.width >= s.height) {
                        landscape = true
                        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                }
            }
        }
    }
    // Управление прячется через 3 с без касаний.
    LaunchedEffect(controls, touchedAt, st.playing, panel, scrub != null) {
        if (controls && st.playing && panel == VideoPanel.NONE && scrub == null) {
            delay(3000)
            controls = false
        }
    }
    LaunchedEffect(hint) {
        if (hint != null) {
            delay(900)
            hint = null
        }
    }

    // ---------- Свечение вокруг кадра (фишка 1): цвета краёв кадра, 6 раз в секунду ----------
    var edges by remember { mutableStateOf(listOf(Color.Black, Color.Black, Color.Black, Color.Black)) }
    val sample = remember { Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888) }
    val glowActive = glow > 0 && !pip && !st.audioOnly && zoom == 0
    LaunchedEffect(glowActive, texture) {
        val tv = texture ?: return@LaunchedEffect
        if (!glowActive) return@LaunchedEffect
        while (true) {
            if (tv.isAvailable) {
                runCatching { tv.getBitmap(sample) }.getOrNull()?.let { edges = edgeColors(it) }
            }
            delay(170)
        }
    }
    val top by animateColorAsState(edges[0], tween(450), label = "gt")
    val right by animateColorAsState(edges[1], tween(450), label = "gr")
    val bottom by animateColorAsState(edges[2], tween(450), label = "gb")
    val left by animateColorAsState(edges[3], tween(450), label = "gl")

    /** Кадр на экране в размере самого видео, а не экрана. */
    fun grab(): Bitmap? {
        val tv = texture?.takeIf { it.isAvailable } ?: return null
        val w = st.width * st.pixelRatio
        val h = st.height.toFloat()
        if (w < 2 || h < 2) return null
        val k = minOf(1f, 1920f / maxOf(w, h))
        return runCatching { tv.getBitmap((w * k).roundToInt(), (h * k).roundToInt()) }.getOrNull()
    }

    fun grabCard() {
        VideoEngine.pause()
        val frame = grab() ?: run { hint = "Кадр ещё не готов"; return }
        val pos = VideoEngine.position()
        val chapter = if (st.chapters.size > 1) VideoEngine.chapterAt(pos, st.chapters)?.title.orEmpty() else ""
        postcard = Postcard(frame, st.item?.title.orEmpty(), listOf(chapter, formatTime(pos)).filter { it.isNotBlank() }.joinToString(" · "))
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).clipToBounds(), contentAlignment = Alignment.Center) {
        val cw = constraints.maxWidth.toFloat()
        val ch = constraints.maxHeight.toFloat()
        val ar = if (st.width > 0 && st.height > 0) st.width * st.pixelRatio / st.height else 16f / 9f
        val (fw, fh) = when (zoom) {
            1 -> if (cw / ch > ar) cw to cw / ar else ch * ar to ch
            2 -> cw to ch
            else -> if (cw / ch > ar) ch * ar to ch else cw to cw / ar
        }

        if (glowActive) {
            val spread = with(density) { (if (glow == 1) 90.dp else 140.dp).toPx() }
            val power = if (glow == 1) 0.5f else 1f
            Canvas(
                Modifier.fillMaxSize().then(
                    if (Build.VERSION.SDK_INT >= 31) Modifier.blur(40.dp, BlurredEdgeTreatment.Unbounded) else Modifier,
                ),
            ) {
                val l = (size.width - fw) / 2f
                val tp = (size.height - fh) / 2f
                val avg = Color(
                    (top.red + right.red + bottom.red + left.red) / 4f,
                    (top.green + right.green + bottom.green + left.green) / 4f,
                    (top.blue + right.blue + bottom.blue + left.blue) / 4f,
                )
                drawCircle(
                    Brush.radialGradient(listOf(avg.copy(alpha = 0.35f * power), Color.Transparent), center = center, radius = maxOf(size.width, size.height) * 0.75f),
                    radius = maxOf(size.width, size.height),
                )
                drawRect(
                    Brush.verticalGradient(listOf(Color.Transparent, top.copy(alpha = 0.75f * power)), startY = tp - spread, endY = tp + 2f),
                    topLeft = Offset(l - spread * 0.3f, tp - spread), size = Size(fw + spread * 0.6f, spread + 2f),
                )
                drawRect(
                    Brush.verticalGradient(listOf(bottom.copy(alpha = 0.75f * power), Color.Transparent), startY = tp + fh - 2f, endY = tp + fh + spread),
                    topLeft = Offset(l - spread * 0.3f, tp + fh - 2f), size = Size(fw + spread * 0.6f, spread + 2f),
                )
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Transparent, left.copy(alpha = 0.75f * power)), startX = l - spread, endX = l + 2f),
                    topLeft = Offset(l - spread, tp - spread * 0.3f), size = Size(spread + 2f, fh + spread * 0.6f),
                )
                drawRect(
                    Brush.horizontalGradient(listOf(right.copy(alpha = 0.75f * power), Color.Transparent), startX = l + fw - 2f, endX = l + fw + spread),
                    topLeft = Offset(l + fw - 2f, tp - spread * 0.3f), size = Size(spread + 2f, fh + spread * 0.6f),
                )
            }
        }

        AndroidView(
            factory = { ctx ->
                TextureView(ctx).also {
                    VideoEngine.attach(it)
                    texture = it
                }
            },
            onRelease = { VideoEngine.detach(it) },
            modifier = Modifier.size(with(density) { fw.toDp() }, with(density) { fh.toDp() }),
        )

        if (st.audioOnly) {
            Icon(Icons.Rounded.Headphones, contentDescription = null, tint = ui.accent, modifier = Modifier.size(64.dp))
        }

        VideoSubtitles(
            cues, cues2, pip,
            Modifier.align(Alignment.BottomCenter)
                .padding(bottom = if (pip) 6.dp else if (controls) 130.dp else 36.dp, start = 24.dp, end = 24.dp),
        )
        if (pip) return@BoxWithConstraints

        // ---------- Жесты ----------
        var drag by remember { mutableStateOf<DragMode?>(null) }
        var acc by remember { mutableFloatStateOf(0f) }
        var startPos by remember { mutableLongStateOf(0L) }
        var startLevel by remember { mutableFloatStateOf(0f) }
        var seekTarget by remember { mutableLongStateOf(-1L) }
        var speedBefore by remember { mutableFloatStateOf(1f) }
        Box(
            Modifier.fillMaxSize()
                .pointerInputTaps(
                    onTap = {
                        controls = !controls
                        touchedAt = System.currentTimeMillis()
                    },
                    onDoubleTap = { x ->
                        when {
                            x < cw / 3f -> { VideoEngine.seekBy(-10_000); hint = "−10 с" }
                            x > cw * 2f / 3f -> { VideoEngine.seekBy(10_000); hint = "+10 с" }
                            else -> VideoEngine.toggle()
                        }
                    },
                    onHold = { held ->
                        if (held) {
                            speedBefore = VideoEngine.state.value.speed
                            VideoEngine.setSpeed(maxOf(2f, speedBefore))
                            hint = "2×"
                        } else VideoEngine.setSpeed(speedBefore)
                    },
                    scope = scope,
                    key = cw to ch,
                )
                .pointerInputDrags(
                    onStart = { x ->
                        drag = null
                        acc = 0f
                        startPos = VideoEngine.position()
                        startLevel = if (x < cw / 2f) currentBrightness(activity) else currentVolume(context)
                        seekTarget = -1L
                    },
                    onDrag = { x, dx, dy ->
                        if (drag == null) {
                            drag = if (abs(dx) > abs(dy)) DragMode.SEEK else if (x < cw / 2f) DragMode.BRIGHT else DragMode.VOLUME
                            if (drag == DragMode.BRIGHT) startLevel = currentBrightness(activity)
                            if (drag == DragMode.VOLUME) startLevel = currentVolume(context)
                        }
                        when (drag) {
                            DragMode.SEEK -> {
                                acc += dx
                                val span = minOf(st.durationMs, 180_000L).coerceAtLeast(30_000L)
                                seekTarget = (startPos + (acc / cw * span).toLong()).coerceIn(0L, st.durationMs.coerceAtLeast(0L))
                                scrub = seekTarget
                                val delta = (seekTarget - startPos) / 1000
                                hint = "${formatTime(seekTarget)}  (${if (delta >= 0) "+" else "−"}${abs(delta)} с)"
                            }
                            DragMode.BRIGHT -> {
                                acc -= dy
                                val v = (startLevel + acc / ch * 1.3f).coerceIn(0.01f, 1f)
                                setBrightness(activity, v)
                                hint = "Яркость ${(v * 100).roundToInt()}%"
                            }
                            DragMode.VOLUME -> {
                                acc -= dy
                                val v = (startLevel + acc / ch * 1.3f).coerceIn(0f, 1f)
                                setVolume(context, v)
                                hint = "Громкость ${(v * 100).roundToInt()}%"
                            }
                            null -> Unit
                        }
                    },
                    onEnd = {
                        if (drag == DragMode.SEEK && seekTarget >= 0) VideoEngine.seekTo(seekTarget)
                        drag = null
                        scrub = null
                    },
                    key = cw to ch,
                ),
        )

        // Свайп по кадру: превью посередине. У полосы своё, над пальцем.
        val swipe = scrub?.takeIf { drag == DragMode.SEEK }
        if (swipe != null) FramePreview(preview, swipe, VideoEngine.chapterAt(swipe, st.chapters)?.title, skin, Modifier.align(Alignment.Center))
        hint?.let { h ->
            Text(
                h, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(if (swipe != null) BiasAlignment(0f, -0.6f) else Alignment.Center).clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        if (st.buffering && hint == null) {
            CircularProgressIndicator(color = ui.accent, modifier = Modifier.align(Alignment.Center).size(48.dp))
        }

        // ---------- Управление ----------
        AnimatedVisibility(controls, enter = fadeIn(tween(160)), exit = fadeOut(tween(220)), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxWidth().height(120.dp).align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent))),
                )
                Box(
                    Modifier.fillMaxWidth().height(160.dp).align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))),
                )
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundIconButton(Icons.Rounded.ArrowBack, "Закрыть видео", onLeave, tint = Color.White)
                    Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                        Text(
                            AnnotatedString(st.item?.title.orEmpty()), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        val chapter = VideoEngine.chapterAt(position, st.chapters)?.title.orEmpty()
                        if (st.clip) Text("Клип · закроешь — песня продолжится", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        else if (chapter.isNotBlank()) Text(AnnotatedString(chapter), color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    RoundIconButton(Icons.Rounded.Headphones, "Только звук", {
                        keepAudio = true
                        onLeave()
                    }, tint = Color.White)
                    if (st.chapters.size > 1) RoundIconButton(Icons.AutoMirrored.Rounded.FormatListBulleted, "Главы", { panel = VideoPanel.CHAPTERS }, tint = Color.White)
                    RoundIconButton(Icons.Rounded.Subtitles, "Дорожки и субтитры", { panel = VideoPanel.SETTINGS }, tint = Color.White)
                    if (Build.VERSION.SDK_INT >= 26) {
                        RoundIconButton(Icons.Rounded.PictureInPictureAlt, "Картинка в картинке", { VideoEngine.enterPip?.invoke() }, tint = Color.White)
                    }
                }
                Row(
                    // Лежачий телефон невысокий: кнопки выше, чтобы не закрывать субтитры.
                    Modifier.align(if (ch < with(density) { 500.dp.toPx() }) BiasAlignment(0f, -0.35f) else Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                ) {
                    RoundIconButton(Icons.Rounded.Replay10, "Назад на 10 с", { VideoEngine.seekBy(-10_000) }, size = 52.dp, iconSize = 30.dp, tint = Color.White)
                    VideoPlayButton(skin, st.playing) { VideoEngine.toggle(); touchedAt = System.currentTimeMillis() }
                    RoundIconButton(Icons.Rounded.Forward10, "Вперёд на 10 с", { VideoEngine.seekBy(10_000) }, size = 52.dp, iconSize = 30.dp, tint = Color.White)
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    // Палец на полосе: превью кадра над ним, с названием главы.
                    val at = scrub
                    if (at != null && drag == null) {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val half = 88.dp
                            val x = (maxWidth * (at.toFloat() / st.durationMs.coerceAtLeast(1L))).coerceIn(half, maxOf(half, maxWidth - half))
                            Box(Modifier.offset(x = x - half).width(half * 2), contentAlignment = Alignment.BottomCenter) {
                                FramePreview(preview, at, VideoEngine.chapterAt(at, st.chapters)?.title, skin)
                            }
                        }
                    } else if (!st.playing || st.loopA != null) {
                        // На паузе — то, что делают с кадром.
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VideoChip("‹ Кадр", skin) { VideoEngine.frameStep(-1) }
                            VideoChip("Кадр ›", skin) { VideoEngine.frameStep(1) }
                            VideoChip(if (st.loopA == null) "A–B" else if (st.loopB == null) "A · отметь B" else "A–B ×", skin, st.loopA != null) {
                                VideoEngine.markAB()
                                touchedAt = System.currentTimeMillis()
                            }
                            VideoChip("Открытка", skin) { grabCard() }
                        }
                    }
                    VideoSeekBar(
                        position = position, duration = st.durationMs, chapters = st.chapters, wave = wave,
                        loopA = st.loopA, loopB = st.loopB, skin = skin,
                        onScrub = { scrub = it },
                        onSeek = { VideoEngine.seekTo(it); touchedAt = System.currentTimeMillis() },
                        modifier = Modifier.fillMaxWidth().height(40.dp),
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(AnnotatedString("${formatTime(scrub ?: position)} / ${formatTime(st.durationMs)}"), color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, modifier = Modifier.weight(1f))
                        if (st.speed != 1f) Text(speedLabel(st.speed), color = ui.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 8.dp))
                        RoundIconButton(Icons.Rounded.AspectRatio, listOf("Вписать", "Заполнить", "Растянуть")[zoom], {
                            zoom = (zoom + 1) % 3
                            VideoEngine.setZoom(context, zoom)
                            hint = listOf("Вписать", "Заполнить", "Растянуть")[zoom]
                        }, size = 38.dp, iconSize = 20.dp, tint = Color.White)
                        RoundIconButton(Icons.Rounded.ScreenRotation, "Повернуть экран", {
                            landscape = !landscape
                            activity?.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        }, size = 38.dp, iconSize = 20.dp, tint = Color.White)
                    }
                }
            }
        }

        if (panel != VideoPanel.NONE) {
            androidx.activity.compose.BackHandler { panel = VideoPanel.NONE }
            // Касание мимо панели закрывает её.
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { panel = VideoPanel.NONE } })
            val item = st.item
            val actions = VideoPanelActions(
                cover = {
                    val f = grab()
                    if (item != null && f != null) scope.launch { hint = if (VideoLibrary.setCover(context, item.id, f)) "Обложка готова" else "Не получилось сохранить" }
                    else hint = "Кадр ещё не готов"
                },
                resetCover = { if (item != null) scope.launch { VideoLibrary.clearCover(context, item.id) } },
                postcard = { panel = VideoPanel.NONE; grabCard() },
                continueOnPc = { if (item != null) { VideoEngine.pause(); vm.continueOnPc(item, VideoEngine.position()) } },
                saveConcert = { if (item != null) vm.saveConcert(item, st.chapters) },
                removeConcert = { if (item != null) vm.removeConcert(item.id) },
            )
            if (panel == VideoPanel.CHAPTERS) VideoChaptersPanel(
                st, position, own, saved = concerts.any { it.videoId == item?.id }, actions, { panel = VideoPanel.NONE }, Modifier.align(Alignment.CenterEnd),
            ) else VideoSettingsPanel(
                st, hasCover = remember(item?.id, covers) { item != null && VideoLibrary.hasCover(context, item.id) }, own, actions,
                { panel = VideoPanel.NONE }, Modifier.align(Alignment.CenterEnd),
            )
        }
        postcard?.let { PostcardDialog(it) { postcard = null } }
        st.error?.let { e ->
            Text(
                e, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(32.dp).clip(RoundedCornerShape(12.dp))
                    .background(Color(0xCC401020)).padding(14.dp),
            )
        }
    }
}

// ---------------------------------------------------------------- помощники

/** Средние цвета краёв кадра: верх, право, низ, лево. */
private fun edgeColors(b: Bitmap): List<Color> {
    val w = b.width
    val h = b.height
    val px = IntArray(w * h)
    b.getPixels(px, 0, w, 0, 0, w, h)
    fun avg(x0: Int, y0: Int, x1: Int, y1: Int): Color {
        var r = 0L
        var g = 0L
        var bl = 0L
        var n = 0
        for (y in y0 until y1) for (x in x0 until x1) {
            val c = px[y * w + x]
            r += (c shr 16) and 0xFF
            g += (c shr 8) and 0xFF
            bl += c and 0xFF
            n++
        }
        if (n == 0) return Color.Black
        // Чуть ярче и насыщеннее: тёмные края иначе почти не светятся.
        fun boost(v: Long) = ((v / n).toFloat() / 255f * 1.25f).coerceIn(0f, 1f)
        return Color(boost(r), boost(g), boost(bl))
    }
    val d = 3
    return listOf(avg(0, 0, w, d), avg(w - d, 0, w, h), avg(0, h - d, w, h), avg(0, 0, d, h))
}

private fun currentBrightness(activity: Activity?): Float {
    val a = activity ?: return 0.5f
    val v = a.window.attributes.screenBrightness
    if (v >= 0f) return v
    return runCatching {
        android.provider.Settings.System.getInt(a.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f
    }.getOrDefault(0.5f)
}

private fun setBrightness(activity: Activity?, v: Float) {
    val w = activity?.window ?: return
    val lp = w.attributes
    lp.screenBrightness = v
    w.attributes = lp
}

private fun currentVolume(context: Context): Float {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    return am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
}

private fun setVolume(context: Context, v: Float) {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max).roundToInt(), 0) }
}

/** Тап, двойной тап (x касания) и удержание (true — начали держать, false — отпустили). */
private fun Modifier.pointerInputTaps(
    onTap: () -> Unit,
    onDoubleTap: (Float) -> Unit,
    onHold: (Boolean) -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
    key: Any,
): Modifier = this.then(
    Modifier.pointerInput(key) {
        detectTapGestures(
            onPress = {
                var held = false
                val job: Job = scope.launch {
                    delay(550)
                    held = true
                    onHold(true)
                }
                tryAwaitRelease()
                job.cancel()
                if (held) onHold(false)
            },
            onTap = { onTap() },
            onDoubleTap = { onDoubleTap(it.x) },
        )
    },
)

private fun Modifier.pointerInputDrags(
    onStart: (Float) -> Unit,
    onDrag: (x: Float, dx: Float, dy: Float) -> Unit,
    onEnd: () -> Unit,
    key: Any,
): Modifier = this.then(
    Modifier.pointerInput(key) {
        detectDragGestures(
            onDragStart = { onStart(it.x) },
            onDragEnd = onEnd,
            onDragCancel = onEnd,
            onDrag = { change, amount ->
                change.consume()
                onDrag(change.position.x, amount.x, amount.y)
            },
        )
    },
)
