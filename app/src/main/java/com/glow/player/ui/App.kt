package com.glow.player.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.collectLatest
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glow.player.MainViewModel
import com.glow.player.SmartKind
import com.glow.player.data.AccentMode
import com.glow.player.data.CoverPalette
import com.glow.player.data.Palettes
import androidx.compose.ui.graphics.asAndroidBitmap
import com.glow.player.data.AppStyle
import com.glow.player.data.scheduled
import androidx.compose.ui.graphics.lerp
import com.glow.player.data.Track

/** Экраны приложения. */
sealed interface Route {
    data object Library : Route
    data object Player : Route
    data object Queue : Route
    data object Settings : Route
    data class SettingsSection(val page: SettingsPage) : Route
    data object Stats : Route
    data object Equalizer : Route
    data object Visualizer : Route
    /** Glow X: пластинка, на которой проверяются жесты и задержка звука. */
    data object HandLab : Route
    /** Glow X: сохранённые петли. */
    data object Moments : Route
    data class MoodR(val mood: com.glow.player.data.Mood) : Route
    data class PickTracks(val playlistId: String) : Route
    data object LyricsR : Route
    data object Missing : Route
    data class PlaylistR(val id: String) : Route
    data class Smart(val kind: SmartKind) : Route
    data object SmartList : Route
    data class SmartEdit(val id: String?) : Route
    data class CustomSmartR(val id: String) : Route
    data object Car : Route
    data class ThemeEdit(val id: String?) : Route
    data object PlayerBuilder : Route
    data object Duplicates : Route
    data object SyncR : Route
    /** 1.10: экран альбома, исполнителя, жанра или папки (ключ как у групп медиатеки). */
    data class GroupR(val key: String) : Route
    /** 1.13: аудиоредактор трека. */
    data class AudioEdit(val trackId: Long) : Route
    /** 1.14: правила Glow Flow. */
    data object FlowR : Route
    /** 2.2: Яндекс Музыка и её списки ("likes" или "uid:kind"). */
    data object YandexR : Route
    // 2.3: видео.
    data object Videos : Route
    data object VideoR : Route
    data class YandexList(val key: String) : Route
}

@Composable
fun GlowApp(vm: MainViewModel = viewModel()) {
    val storedSettings by vm.settings.collectAsStateWithLifecycle()
    val customThemes by vm.customThemes.collectAsStateWithLifecycle()
    // Расписание тем: раз в минуту проверяем час и подставляем стиль этого времени суток.
    val hour by androidx.compose.runtime.produceState(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
        while (true) {
            value = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            kotlinx.coroutines.delay(60_000)
        }
    }
    // Действующие настройки: с расписанием и стилем-основой своей темы.
    val settings = remember(storedSettings, hour, customThemes) {
        val s0 = storedSettings.scheduled(hour)
        val th = customThemes.firstOrNull { it.id == s0.look.themeId }
        if (th != null) s0.copy(style = th.base) else s0
    }
    val customTheme = remember(settings.look.themeId, customThemes) { customThemes.firstOrNull { it.id == settings.look.themeId } }
    val player by vm.player.collectAsStateWithLifecycle()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val customCovers by vm.customCovers.collectAsStateWithLifecycle()
    val moods by vm.moods.collectAsStateWithLifecycle()
    val moodCounts = remember(moods, tracks) {
        val ids = tracks.map { it.id }.toHashSet()
        moods.filterKeys { it in ids }.values.groupingBy { it }.eachCount()
    }
    val analyzedCount = moods.size
    val context = LocalContext.current

    // ---------- Разрешения ----------
    val audioPermission =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        granted = result[audioPermission] == true ||
            ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
    }
    LaunchedEffect(granted) { if (granted) vm.loadLibrary() }

    // ---------- Своя обложка: системный выбор фото, разрешения не нужны ----------
    var coverTarget by remember { mutableStateOf<List<Track>?>(null) }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val target = coverTarget
        if (uri != null && target != null) vm.setCustomCover(target, uri)
        coverTarget = null
    }

    // ---------- Стиль ----------
    val baseTokens = tokensFor(settings.style, Color.Gray)
    val coverBitmap = rememberArtwork(player.current, 512)
    val custom = customTheme?.accent?.takeIf { it != 0 }?.let { Color(it) } ?: Color(settings.customAccent)
    val coverAccent = rememberCoverAccent(
        player.current, coverBitmap,
        fallback = if (settings.accentMode == AccentMode.COVER) baseTokens.defaultAccent else custom,
        enabled = settings.accentMode != AccentMode.CUSTOM,
    )
    val accentRaw = when (if (customTheme?.accent != null && customTheme.accent != 0 && settings.accentMode == AccentMode.MIX) AccentMode.CUSTOM else settings.accentMode) {
        AccentMode.COVER -> coverAccent
        AccentMode.CUSTOM -> custom
        AccentMode.MIX -> lerp(coverAccent, custom, 0.55f)
    }
    // Минималистичные стили: без акцента (Mono, OLED), свой цвет (золото, янтарь), приглушённый или один яркий.
    val accentTarget = applyAccentRule(settings.style, accentRaw, baseTokens.defaultAccent)
    val traits = traitsFor(settings.style)
    val accent by animateColorAsState(accentTarget, tween(500), label = "accentMode")

    // Умный Dynamic Art: вся палитра обложки — фон, прогресс, частицы, визуализатор, сила свечения.
    var coverPalette by remember { mutableStateOf<CoverPalette?>(null) }
    LaunchedEffect(player.current?.id, coverBitmap) {
        val b = coverBitmap
        val tr = player.current
        coverPalette = if (b != null && tr != null) Palettes.of(b.asAndroidBitmap(), tr.id) else null
    }
    val mGlass = settings.style == AppStyle.MATERIAL_GLASS
    // 1.9: «Цветовая схема из обложки» включает то же самое для любого стиля.
    val dynamic = (settings.style == AppStyle.DYNAMIC || settings.style == AppStyle.IMMERSIVE || mGlass || settings.look.coverScheme) &&
        settings.accentMode != AccentMode.CUSTOM
    val cp = coverPalette.takeIf { dynamic }
    fun c(argb: Int?, fallback: Color) = argb?.let { Color(it) } ?: fallback
    val dynBg by animateColorAsState(
        cp?.let { lerp(Color(0xFF060608), Color(it.darkMuted), 0.62f) } ?: tokensFor(settings.style, accent).bg, tween(900), label = "dynBg",
    )
    val dynProgress by animateColorAsState(c(cp?.lightVibrant, accent).vivid(), tween(900), label = "dynProgress")
    val dynParticles by animateColorAsState(c(cp?.vibrant, accent).vivid(), tween(900), label = "dynParticles")
    val v0 by animateColorAsState(c(cp?.vibrant, accent).vivid(), tween(900), label = "v0")
    val v1 by animateColorAsState(c(cp?.lightVibrant, accent.shiftHue(35f)), tween(900), label = "v1")
    val v2 by animateColorAsState(c(cp?.muted, accent.shiftHue(-40f)).vivid(), tween(900), label = "v2")
    val v3 by animateColorAsState(c(cp?.dominant, accent.shiftHue(160f)), tween(900), label = "v3")
    val glowBoost = cp?.let { (0.6f + it.saturation * 0.9f).coerceIn(0.55f, 1.35f) } ?: 1f

    // Оттенок стекла: фиолетовый альбом — фиолетовое стекло, оранжевый — янтарное и т.д.
    val glassTint by animateColorAsState(
        when {
            mGlass -> c(cp?.vibrant ?: cp?.dominant, accent).vivid()
            else -> Color.White
        },
        tween(900), label = "glassTint",
    )
    // Светлая / тёмная тема поверх любого стиля.
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val wantLight: Boolean? = when (settings.themeMode) {
        com.glow.player.data.ThemeMode.STYLE -> null
        com.glow.player.data.ThemeMode.SYSTEM -> !systemDark
        com.glow.player.data.ThemeMode.DARK -> false
        com.glow.player.data.ThemeMode.LIGHT -> true
    }
    val tokens = if (customTheme != null) {
        // Своя тема: её цвета и скругления поверх стиля-основы.
        tokensFor(settings.style, accent).withTheme(customTheme)
    } else tokensFor(settings.style, accent).let { tk -> if (wantLight != null) tk.themed(wantLight, accent) else tk }.let { tk ->
        when {
            dynamic && !mGlass && !tk.isLight -> tk.copy(bg = dynBg, surfaceStrong = lerp(dynBg, Color.Black, 0.35f).copy(alpha = 0.95f))
            // Светлая тема: лёгкий оттенок обложки, чтобы текст оставался читаемым.
            dynamic && settings.look.coverScheme && tk.isLight && cp != null -> tk.copy(bg = lerp(tk.bg, c(cp.lightVibrant ?: cp.dominant, tk.bg), 0.10f))
            else -> tk
        }
    }
    // Значки строки состояния: тёмные на светлой теме, светлые на тёмной.
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        (context as? android.app.Activity)?.window?.let { w ->
            androidx.core.view.WindowCompat.getInsetsController(w, view).apply {
                isAppearanceLightStatusBars = tokens.isLight
                isAppearanceLightNavigationBars = tokens.isLight
            }
        }
    }
    val bg by animateColorAsState(tokens.bg, tween(800), label = "bg")
    // Энергосбережение: низкий заряд или режим экономии — тяжёлые эффекты выключаются.
    val lowPower = rememberLowPower()
    // Первые ~1.5 с после запуска — без тяжёлых эффектов (частицы, живая ночь):
    // в это время читается медиатека и строится интерфейс, пусть всё успеет без рывков.
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(1500); warm = true }
    // Своя картинка для плеера (конструктор плеера → фон «Своя картинка»).
    val playerBgVersion by vm.playerBgVersion.collectAsStateWithLifecycle()
    val playerBackground by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, settings.look.playerBg, playerBgVersion) {
        value = if (settings.look.playerBg != com.glow.player.data.PlayerBg.IMAGE) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { android.graphics.BitmapFactory.decodeFile(vm.playerBgFile.absolutePath)?.asImageBitmap() }.getOrNull()
        }
    }
    // Свой фон: читаем картинку в фоне один раз, когда она меняется.
    // Размытие считается один раз здесь, в фоне, — не каждый кадр на видеокарте.
    val blurKey = (settings.bgBlur / 2f).toInt()
    val customBackground by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, settings.customBg, blurKey) {
        val path = settings.customBg.substringBefore('#')
        value = if (path.isBlank()) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { android.graphics.BitmapFactory.decodeFile(path)?.let { preBlur(it, blurKey * 2f) }?.asImageBitmap() }.getOrNull()
        }
    }
    val saving = settings.batterySaver && lowPower
    LaunchedEffect(saving) { if (saving) vm.notify("Энергосбережение: частицы, размытие и шейдеры выключены") }
    val ui = Ui(
        style = settings.style,
        t = tokens.copy(bg = bg),
        accent = accent,
        accentText = accent.readableOn(tokens.isLight),
        glow = settings.glow * tokens.glowFactor * glowBoost,
        animations = settings.animations,
        particles = settings.particles && !saving && traits.effects && warm,
        particleShape = settings.particleShape,
        particleIntensity = settings.particleIntensity,
        particleSyncMs = settings.particleSyncMs,
        layout = PlayerLayout(
            cover = settings.coverStyle,
            coverScale = settings.coverScale,
            progress = settings.progressStyle,
            showAlbum = settings.showAlbum,
            showFavorite = settings.showFavorite,
            showShuffleRepeat = settings.showShuffleRepeat,
            showQueue = settings.showQueueButton,
            motion = settings.coverMotion,
            backdrop = if (saving || !traits.effects) com.glow.player.data.Backdrop.GLOW else settings.backdrop,
            minimal = settings.minimalMode,
        ),
        glassBlur = settings.glassBlur && !saving,
        navTabs = settings.navTabs,
        oneHand = settings.oneHand,
        coverGestures = settings.coverGestures,
        saving = saving,
        background = customBackground,
        look = settings.look,
        // 1.12: обводка карточек из своей темы.
        traits = customTheme?.outline?.let { traits.copy(border = it.dp) } ?: traits,
        playerBackground = playerBackground,
        depth = settings.look.depth && !saving,
        bgDim = settings.bgDim,
        bgBlur = settings.bgBlur,
        twoPane = settings.twoPane && androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 720,
        glassLevel = settings.glassLevel,
        bottomNav = settings.bottomNav,
        nightScene = settings.nightScene,
        liveNight = warm && !saving && settings.animations && settings.liveNight && (settings.style.night || settings.liveNightAll),
        glassTint = glassTint,
        palette = when {
            dynamic -> UiPalette(dynProgress, dynParticles, listOf(v0, v1, v2, v3))
            settings.style == AppStyle.HOLO && settings.accentMode == AccentMode.COVER -> UiPalette(HOLO_COLORS[1], HOLO_COLORS[0], HOLO_COLORS)
            settings.style == AppStyle.ORGANIC && settings.accentMode == AccentMode.COVER -> UiPalette(ORGANIC_COLORS[3], ORGANIC_COLORS[2], ORGANIC_COLORS)
            else -> UiPalette.from(accent)
        },
    )

    // Glow X: вибрация одна на всё приложение, сила — из настроек.
    remember(context) { Buzz.init(context) }
    Buzz.level = settings.look.haptics
    LiveButtons.on = settings.look.liveButtons
    com.glow.player.playback.Hand.keepVoice = settings.look.keepVoice

    // ---------- Шрифт ----------
    val fontVersion by vm.fontVersion.collectAsStateWithLifecycle()
    // У некоторых стилей свой шрифт (Dot Matrix — моноширинный, Magazine — с засечками), если пользователь не выбрал другой.
    // 1.7: у каждого стиля свой шрифт из res/font (если пользователь не выбрал другой).
    val styleFamily = rememberStyleFont(characterFor(settings.style).font)
    val fontFamily = remember(settings.font, fontVersion, settings.style, styleFamily) {
        styleFamily?.takeIf { settings.font == com.glow.player.data.FontChoice.SYSTEM }
            ?: traitsFor(settings.style).font?.takeIf { settings.font == com.glow.player.data.FontChoice.SYSTEM }
            ?: fontFor(context, settings.font)
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFont(uri)
    }
    val playCounts by vm.playCounts.collectAsStateWithLifecycle()
    val lyricsIndex by vm.lyricsIndex.collectAsStateWithLifecycle()
    val historyAll by vm.history.collectAsStateWithLifecycle()
    val skipsAll by vm.skips.collectAsStateWithLifecycle()
    val ratingsAll by vm.ratings.collectAsStateWithLifecycle()
    val missingAll by vm.missing.collectAsStateWithLifecycle()
    val featuresAll by vm.features.collectAsStateWithLifecycle()
    val moodsAll by vm.moods.collectAsStateWithLifecycle()

    // Короткие сообщения («Новых треков: 3», «Пропускаю битый файл»).
    var toast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        // Новое сообщение сразу сменяет прошлое, а не ждёт своей очереди по три секунды.
        vm.messages.collectLatest { msg ->
            toast = msg
            kotlinx.coroutines.delay(3000)
            toast = null
        }
    }

    // ---------- Навигация ----------
    val stack = remember { mutableStateListOf<Route>(Route.Library) }
    val route = stack.last()
    // Для журнала подвисаний: на каком экране было.
    androidx.compose.runtime.SideEffect { com.glow.player.data.Diag.screen = route.toString().substringBefore('(').substringAfterLast('.') }
    // 2.4: журнал скорости — когда после запуска показались треки.
    LaunchedEffect(tracks.isNotEmpty()) {
        if (tracks.isNotEmpty()) {
            androidx.compose.runtime.withFrameNanos { }
            com.glow.player.data.SpeedLog.libraryShown(tracks.size)
        }
    }
    // Широкий экран: медиатека и плеер рядом, отдельно плеер не открываем.
    val wide = settings.twoPane && androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 720
    fun go(r: Route) {
        if (wide && r == Route.Player && stack.last() == Route.Library) return
        if (stack.last() != r) stack.add(r)
    }
    // 1.14: состояние каждого экрана (прокрутка, вкладка, поиск) живёт, пока экран в стеке.
    // Раньше при уходе в плеер экран выходил из композиции и по «Назад» открывался с начала списка.
    val screenStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    fun back() {
        if (stack.size > 1) {
            val gone = stack.removeAt(stack.lastIndex)
            if (gone !in stack) screenStates.removeState(gone.toString())
        }
    }

    // ---------- Меню и диалоги ----------
    var menu by remember { mutableStateOf<MenuTarget?>(null) }
    var nameRequest by remember { mutableStateOf<NameRequest?>(null) }
    var deleteRequest by remember { mutableStateOf<List<Track>?>(null) }
    var sleepMenu by remember { mutableStateOf(false) }
    var speedPanel by remember { mutableStateOf(false) }
    var outputPanel by remember { mutableStateOf(false) }
    var castPanel by remember { mutableStateOf(false) }
    var bookmarksPanel by remember { mutableStateOf(false) }
    val outputs by vm.outputs.collectAsStateWithLifecycle()
    val currentOutput by vm.currentOutput.collectAsStateWithLifecycle()
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle()
    val alarmRinging by vm.alarmRinging.collectAsStateWithLifecycle()
    // Будильник выключили — Glow больше не показывается поверх экрана блокировки.
    var wasRinging by remember { mutableStateOf(false) }
    LaunchedEffect(alarmRinging) {
        if (wasRinging && !alarmRinging && Build.VERSION.SDK_INT >= 27) (context as? android.app.Activity)?.apply {
            setShowWhenLocked(false)
            setTurnScreenOn(false)
        }
        wasRinging = alarmRinging
    }
    val profileNames by vm.profileNames.collectAsStateWithLifecycle()

    val autoEqPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importAutoEq(uri)
    }
    // M3U и файл синхронизации с ПК.
    var m3uExportFor by remember { mutableStateOf<String?>(null) }
    val m3uExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        if (uri != null) vm.exportM3u(m3uExportFor, uri)
    }
    val m3uImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importM3u(uri)
    }
    val syncExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportSync(uri)
    }
    val syncImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importSync(uri)
    }
    // Разрешение Android на изменение файла при записи тегов.
    val writePermission = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        vm.onWritePermission(res.resultCode == android.app.Activity.RESULT_OK)
    }
    LaunchedEffect(vm) {
        vm.writeRequests.collect { sender ->
            writePermission.launch(androidx.activity.result.IntentSenderRequest.Builder(sender).build())
        }
    }
    // Тексты: файл .lrc для трека и папка для автопоиска.
    val lyricsFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val tr = player.current
        if (uri != null && tr != null) vm.importLyricsFile(tr, uri)
    }
    val lyricsFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setLyricsFolder(uri)
    }
    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.setCustomBackground(uri)
    }
    val cueFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setCueFolder(uri)
    }

    // Резервная копия: сохранить, восстановить, папка для автокопии.
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.exportBackup(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBackup(uri)
    }
    val backupFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setBackupFolder(uri)
    }

    // Будильник переставляется при каждом изменении его настроек.
    LaunchedEffect(settings.alarmEnabled, settings.alarmHour, settings.alarmMinute, settings.alarmDays) {
        // По сохранённым настройкам: в первый миг после запуска здесь ещё значения по умолчанию — будильник выключен.
        vm.scheduleAlarm()
    }

    // Интенты извне: будильник, «Окей, Google, включи…», виджеты.
    val pendingIntent by com.glow.player.IntentBus.pending.collectAsStateWithLifecycle()
    LaunchedEffect(pendingIntent, tracks.isNotEmpty()) {
        val i = pendingIntent ?: return@LaunchedEffect
        when {
            i.getBooleanExtra(com.glow.player.alarm.AlarmScheduler.EXTRA_ALARM, false) -> vm.startAlarm()
            i.action == android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH ->
                vm.playFromSearch(i.getStringExtra(android.app.SearchManager.QUERY).orEmpty())
            i.hasExtra(com.glow.player.IntentBus.EXTRA_PLAYLIST) -> {
                if (tracks.isEmpty()) return@LaunchedEffect
                vm.playPlaylist(i.getStringExtra(com.glow.player.IntentBus.EXTRA_PLAYLIST).orEmpty())
                if (stack.last() != Route.Player) stack.add(Route.Player)
            }
            // 2.0: уведомление фонового Glow Flow — выполнить правило/схему.
            i.hasExtra(com.glow.player.flow.FlowBackground.EXTRA_FLOW) -> {
                if (tracks.isEmpty()) return@LaunchedEffect
                vm.runFlowRef(i.getStringExtra(com.glow.player.flow.FlowBackground.EXTRA_FLOW).orEmpty())
            }
            // 2.3: NovaPrism просит музыку под погоду. Нет доступа к погоде — микс по времени суток.
            i.getBooleanExtra(com.glow.player.data.NovaWeather.EXTRA_WEATHER_MIX, false) -> {
                if (tracks.isEmpty()) return@LaunchedEffect
                val now = com.glow.player.data.NovaWeather.current(context)
                val mood = now?.let { com.glow.player.data.NovaWeather.mood(it) } ?: com.glow.player.data.Mood.CALM
                val list = com.glow.player.data.NovaWeather.mix(
                    mood,
                    if (now != null) vm.moodTracks(mood) else emptyList(),
                    vm.history.value,
                    tracks,
                )
                if (list.isNotEmpty()) {
                    vm.play(list, 0)
                    if (stack.last() != Route.Player) stack.add(Route.Player)
                }
                if (now == null) {
                    android.widget.Toast.makeText(
                        context,
                        I18n.tr("Погода NovaPrism недоступна — включил микс по времени суток"),
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
            }
            i.getBooleanExtra(com.glow.player.IntentBus.EXTRA_OPEN_PLAYER, false) ->
                if (stack.last() != Route.Player) stack.add(Route.Player)
            // Ссылка glow://pair из QR-кода ПК (если сканировали системной камерой).
            // 2.3: уведомление видео — вернуться к картинке.
            i.getBooleanExtra(com.glow.player.playback.VideoEngine.EXTRA_OPEN_VIDEO, false) -> {
                if (com.glow.player.playback.VideoEngine.state.value.item != null && stack.last() != Route.VideoR) stack.add(Route.VideoR)
            }
            // 2.3: «Открыть с помощью Glow» — видео и музыка из файлового менеджера, мессенджера, браузера.
            i.action == android.content.Intent.ACTION_VIEW && i.data != null && i.data?.scheme != "glow" -> {
                val uri = i.data!!
                val mime = i.type ?: runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
                if (mime.startsWith("video/")) {
                    val item = com.glow.player.playback.VideoEngine.itemFromUri(context, uri, mime)
                    com.glow.player.playback.VideoEngine.open(context, item)
                    if (stack.last() != Route.VideoR) stack.add(Route.VideoR)
                } else {
                    vm.openExternal(uri, mime)
                    if (stack.last() != Route.Player && !wide) stack.add(Route.Player)
                }
            }
            i.data?.scheme == "glow" -> {
                vm.syncPair(i.dataString.orEmpty())
                if (stack.last() != Route.SyncR) stack.add(Route.SyncR)
            }
        }
        com.glow.player.IntentBus.pending.value = null
    }
    var infoTrack by remember { mutableStateOf<Track?>(null) }
    // 2.3: карточка для сторис.
    var storyFor by remember { mutableStateOf<Track?>(null) }
    // 2.4.1: поиск текста по базам.
    var lyricsFor by remember { mutableStateOf<Track?>(null) }
    var editTrack by remember { mutableStateOf<Track?>(null) }
    val selection = remember { SelectionState(androidx.compose.runtime.mutableStateListOf()) }
    var pickFor by remember { mutableStateOf<List<Track>?>(null) }
    // 2.5: вопрос перед удалением плейлиста, подсказки и тур.
    var confirm by remember { mutableStateOf<ConfirmRequest?>(null) }
    var tourOffer by remember { mutableStateOf(false) }
    val tipsReady by vm.tipsReady.collectAsStateWithLifecycle()
    fun startTour() {
        tourOffer = false
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        Tour.running = true
    }
    fun tourSeen() { if (!settings.look.tourDone) vm.updateSettings { it.copy(look = it.look.copy(tourDone = true)) } }
    val anyOverlay = menu != null || nameRequest != null || sleepMenu || infoTrack != null || editTrack != null ||
        pickFor != null || confirm != null || HelpBus.open != null || Tour.running || (selection.active && stack.last() == Route.Library)
    BackHandler(enabled = stack.size > 1 && !anyOverlay) { back() }
    // Тур предлагаем один раз: когда музыка нашлась, человек на главном экране и ничего не открыто.
    val calm = granted && tipsReady && !settings.look.tourDone && tracks.isNotEmpty() && route == Route.Library && !anyOverlay && !alarmRinging
    LaunchedEffect(calm) {
        if (calm) { kotlinx.coroutines.delay(1800); tourOffer = true } else tourOffer = false
    }

    // Язык интерфейса.
    LaunchedEffect(settings.language) { I18n.lang = settings.language; I18n.reset() }

    // Режим автомобиля включён — открываем его экран поверх всего.
    LaunchedEffect(settings.carMode) {
        if (settings.carMode && stack.last() != Route.Car) stack.add(Route.Car)
    }

    val actions = remember(vm, settings.onlineFeatures) {
        TrackActions(
            playNext = { vm.playNext(listOf(it)) },
            addToQueue = { vm.addToQueue(listOf(it)) },
            toggleFavorite = vm::toggleFavorite,
            addToPlaylist = { p, t -> vm.addToPlaylist(p.id, listOf(t)) },
            newPlaylistWith = { track ->
                nameRequest = NameRequest("Новый плейлист", "", "Создать") { name -> vm.createPlaylist(name, listOf(track)) }
            },
            removeFromPlaylist = vm::removeFromPlaylist,
            pickCover = { list ->
                coverTarget = list
                coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            clearCover = vm::clearCustomCover,
            albumOf = vm::albumTracks,
            openAlbum = { t -> if (stack.last() != Route.GroupR(albumRouteKey(t))) stack.add(Route.GroupR(albumRouteKey(t))) },
            openArtist = { t -> if (t.artist.isNotBlank() && stack.last() != Route.GroupR("ar${t.artist}")) stack.add(Route.GroupR("ar${t.artist}")) },
            openSleepTimer = { sleepMenu = true },
            openEqualizer = { if (stack.last() != Route.Equalizer) stack.add(Route.Equalizer) },
            showInfo = { infoTrack = it },
            editInfo = { editTrack = it },
            openVisualizer = { if (stack.last() != Route.Visualizer) stack.add(Route.Visualizer) },
            startSelection = { selection.start(it.id) },
            openLyrics = { if (stack.last() != Route.LyricsR) stack.add(Route.LyricsR) },
            startRadio = vm::startRadio,
            rate = vm::setRating,
            openSpeed = { speedPanel = true },
            markAB = vm::markAB,
            openBookmarks = { bookmarksPanel = true },
            openOutput = { outputPanel = true },
            online = settings.onlineFeatures,
            fetchLyrics = { lyricsFor = it },
            fetchCover = vm::fetchCoverOnline,
            setAsSound = vm::setAsSound,
            share = vm::shareTrack,
            storyCard = { storyFor = it },
            hasClip = { vm.clipFor(it) != null },
            openClip = { if (vm.openClip(it) && stack.last() != Route.VideoR) stack.add(Route.VideoR) },
            deleteTracks = { deleteRequest = it },
            openEditor = { t -> if (stack.last() != Route.AudioEdit(t.id)) stack.add(Route.AudioEdit(t.id)) },
        )
    }

    // Glow X: куда улетает песня, которую бросили с обложки или из списка.
    val handActions = remember(vm) {
        HandActions(
            toPlaylist = { t ->
                if (com.glow.player.data.Yandex.isYm(t.id)) vm.notify("Песню из Яндекс Музыки нельзя добавить в плейлист Glow") else pickFor = listOf(t)
            },
            playNext = { vm.playNext(listOf(it)) },
            toQueue = { vm.addToQueue(listOf(it)) },
        )
    }

    // Сколько места снизу занимают мини-плеер и панель вкладок.
    val toastTop = route == Route.Player || route == Route.Visualizer || route == Route.LyricsR || route == Route.Car || route == Route.VideoR || anyOverlay
    val toastLift = (if (route == Route.Library && settings.bottomNav) GlassNavHeight else 0.dp) + when {
        player.current == null || wide -> 14.dp
        route == Route.Library || route is Route.PlaylistR || route is Route.Smart || route is Route.MoodR || route is Route.GroupR ||
            route is Route.CustomSmartR || route == Route.YandexR || route is Route.YandexList || route == Route.Videos -> 88.dp
        else -> 14.dp
    }
    val depthTilt = rememberTilt(ui.depth && ui.animations)
    val colorScheme = if (tokens.isLight) lightColorScheme(primary = accent) else darkColorScheme(primary = accent)
    MaterialTheme(colorScheme = colorScheme) {
        CompositionLocalProvider(
            LocalUi provides ui,
            LocalHandActions provides handActions,
            LocalDepthTilt provides depthTilt,
            LocalContentColor provides tokens.text,
            LocalTextStyle provides LocalTextStyle.current.copy(fontFamily = fontFamily),
        ) {
            Box(Modifier.fillMaxSize().background(bg)) {
                if (!granted) {
                    PermissionScreen {
                        val perms = buildList {
                            add(audioPermission)
                            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        permissionLauncher.launch(perms.toTypedArray())
                    }
                } else {
                    AnimatedContent(
                        targetState = route,
                        transitionSpec = {
                            if (settings.look.motion == com.glow.player.data.Motion.OFF) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else if (settings.animations && settings.look.motion == com.glow.player.data.Motion.FAST) {
                                fadeIn(tween(120)) togetherWith fadeOut(tween(90))
                            } else if (settings.animations && settings.look.depth && !saving) {
                                // «Глубина»: новый экран поднимается из глубины, прежний уходит на зрителя (назад — наоборот).
                                val back = targetState == Route.Library || (initialState == Route.Player && targetState != Route.Queue)
                                if (!back) (fadeIn(tween(260)) + scaleIn(tween(420, easing = FastOutSlowInEasing), initialScale = 0.86f)) togetherWith
                                    (fadeOut(tween(220)) + scaleOut(tween(420, easing = FastOutSlowInEasing), targetScale = 1.08f))
                                else (fadeIn(tween(260)) + scaleIn(tween(420, easing = FastOutSlowInEasing), initialScale = 1.08f)) togetherWith
                                    (fadeOut(tween(220)) + scaleOut(tween(420, easing = FastOutSlowInEasing), targetScale = 0.86f))
                            } else if (settings.animations && mGlass) {
                                // Material motion: плеер и очередь выезжают снизу, остальное — мягкий масштаб.
                                val up = targetState == Route.Player || targetState == Route.Queue
                                val down = initialState == Route.Player || initialState == Route.Queue
                                when {
                                    up -> (fadeIn(tween(220)) + slideInVertically(tween(380, easing = FastOutSlowInEasing)) { it / 4 }) togetherWith
                                        (fadeOut(tween(200)) + scaleOut(tween(380), targetScale = 0.96f))
                                    down -> (fadeIn(tween(260)) + scaleIn(tween(380, easing = FastOutSlowInEasing), initialScale = 0.96f)) togetherWith
                                        (fadeOut(tween(200)) + slideOutVertically(tween(320)) { it / 4 })
                                    else -> (fadeIn(tween(260)) + scaleIn(tween(340, easing = FastOutSlowInEasing), initialScale = 0.94f)) togetherWith
                                        (fadeOut(tween(160)) + scaleOut(tween(340), targetScale = 1.03f))
                                }
                            } else if (settings.animations && (settings.style == AppStyle.PREMIUM || settings.style == AppStyle.CHAMPAGNE)) {
                                // Премиальность — в неспешности.
                                (fadeIn(tween(520)) + slideInVertically(tween(600, easing = FastOutSlowInEasing)) { it / 24 }) togetherWith fadeOut(tween(300))
                            } else if (settings.animations) {
                                (fadeIn(tween(240)) + slideInVertically(tween(300)) { it / 16 }) togetherWith fadeOut(tween(160))
                            } else {
                                EnterTransition.None togetherWith ExitTransition.None
                            }
                        },
                        label = "screen",
                    ) { r ->
                        screenStates.SaveableStateProvider(r.toString()) {
                        when (r) {
                            Route.Library -> TwoPane(
                                wide = wide,
                                showRight = player.current != null,
                                left = {
                                    LibraryScreen(
                                    vm = vm,
                                    tracks = tracks,
                                    loading = loading,
                                    player = player,
                                    favorites = settings.favorites,
                                    playlists = playlists,
                                    onOpenPlayer = { go(Route.Player) },
                                    onOpenSettings = { go(Route.Settings) },
                                    onOpenStats = { go(Route.Stats) },
                                    onOpenPlaylist = { go(Route.PlaylistR(it)) },
                                    onOpenSmart = { go(Route.Smart(it)) },
                                    onOpenCustomSmart = { go(Route.CustomSmartR(it)) },
                                    onOpenSmartBuilder = { go(Route.SmartList) },
                                    onOpenMoments = { go(Route.Moments) },
                                    onCreatePlaylist = {
                                        nameRequest = NameRequest("Новый плейлист", "", "Создать") { name -> vm.createPlaylist(name) }
                                    },
                                    onTrackMenu = { menu = it },
                                    albumLayout = settings.albumLayout,
                                    density = settings.trackDensity,
                                    artistCircles = settings.artistCircles,
                                    moodCounts = moodCounts,
                                    analyzed = analyzedCount,
                                    onOpenMood = { go(Route.MoodR(it)) },
                                    onOpenGroup = { go(Route.GroupR(it)) },
                                    onOpenFlow = { go(Route.FlowR) },
                                    onOpenYandex = { go(Route.YandexR) },
                                    onOpenVideos = { go(Route.Videos) },
                                    onOpenVideo = { go(Route.VideoR) },
                                    selection = selection,
                                    onPickPlaylistFor = { pickFor = it },
                                    trackSort = settings.trackSort,
                                    onSortChange = { v -> vm.updateSettings { it.copy(trackSort = v) } },
                                    playCounts = playCounts,
                                    lyricsIndex = lyricsIndex,
                                    history = historyAll,
                                    skips = skipsAll,
                                    ratings = ratingsAll,
                                    onDeleteTracks = { deleteRequest = it },
                                )
                                },
                                right = {
                                    PlayerScreen(
                                        vm = vm,
                                        player = player,
                                        bitmap = coverBitmap,
                                        liked = player.current?.id?.toString() in settings.favorites,
                                        onClose = {},
                                        onQueue = { go(Route.Queue) },
                                        onMore = { player.current?.let { menu = MenuTarget(it, fromPlayer = true) } },
                                        onLyrics = { go(Route.LyricsR) },
                                        onOpenAlbum = { player.current?.let { go(Route.GroupR(albumRouteKey(it))) } },
                                    )
                                },
                            )
                            Route.Player -> AlbumStage(albumKeyOf(player.current), settings.look.albumAnim) {
                                PlayerScreen(
                                    vm = vm,
                                    player = player,
                                    bitmap = coverBitmap,
                                    liked = player.current?.id?.toString() in settings.favorites,
                                    onClose = ::back,
                                    onQueue = { go(Route.Queue) },
                                    onMore = { player.current?.let { menu = MenuTarget(it, fromPlayer = true) } },
                                    onLyrics = { go(Route.LyricsR) },
                                    onOpenAlbum = { player.current?.let { go(Route.GroupR(albumRouteKey(it))) } },
                                )
                            }
                            Route.Queue -> QueueScreen(
                                vm = vm,
                                player = player,
                                autoContinue = settings.autoContinue,
                                onBack = ::back,
                            )
                            Route.Settings -> SettingsHub(vm.appVersion, ::back) { go(Route.SettingsSection(it)) }
                            is Route.SettingsSection -> {
                                val folders by vm.folders.collectAsStateWithLifecycle()
                                val analysisState by vm.analysis.collectAsStateWithLifecycle()
                                SettingsScreen(
                                    settings = settings,
                                    folders = folders,
                                    onChange = vm::updateSettings,
                                    onFolderExcluded = vm::setFolderExcluded,
                                    onRescan = { vm.loadLibrary(force = true) },
                                    onOpenEq = { go(Route.Equalizer) },
                                    analysis = analysisState,
                                    analyzedCount = analyzedCount,
                                    totalCount = tracks.size,
                                    onAnalyzeNow = vm::analyzeNow,
                                    onStopAnalysis = vm::stopAnalysis,
                                    onResetAnalysis = vm::resetAnalysis,
                                    onPickFont = { fontPicker.launch(arrayOf("font/ttf", "font/otf", "font/*", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream", "*/*")) },
                                    onBack = ::back,
                                    page = r.page,
                                    extraSections = listOf<@Composable () -> Unit>({
                                        ExtraSettings(
                                            settings, vm::updateSettings,
                                            ExtraActions(
                                                currentOutput = currentOutput,
                                                onOpenOutput = { outputPanel = true },
                                                playlists = playlists,
                                                profiles = profileNames,
                                                onSaveProfile = {
                                                    nameRequest = NameRequest("Профиль оформления", "Мой стиль ${profileNames.size + 1}", "Сохранить") { vm.saveProfile(it) }
                                                },
                                                onApplyProfile = vm::applyProfile,
                                                onDeleteProfile = vm::deleteProfile,
                                                onExport = { exportLauncher.launch("Glow-backup.zip") },
                                                onImport = { importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                                                onPickBackupFolder = { backupFolderLauncher.launch(null) },
                                                onClearBackupFolder = vm::clearBackupFolder,
                                                onBackupNow = { vm.backupNow() },
                                                exactAlarms = com.glow.player.alarm.AlarmScheduler.canExact(context),
                                                lyricsFolder = settings.lyricsFolder,
                                                missingCount = missingAll.size,
                                                onOpenMissing = { go(Route.Missing) },
                                                onHandLab = { go(Route.HandLab) },
                                                onPickLyricsFolder = { lyricsFolderPicker.launch(null) },
                                                onClearLyricsFolder = vm::clearLyricsFolder,
                                                onSyncExport = { syncExport.launch("glow-sync.json") },
                                                onSyncImport = { syncImport.launch(arrayOf("application/json", "text/*", "*/*")) },
                                                onOpenSmartBuilder = { go(Route.SmartList) },
                                                cueFolder = settings.cueFolder,
                                                hasBackground = settings.customBg.isNotBlank(),
                                                onPickBackground = {
                                                    backgroundPicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                                },
                                                onClearBackground = vm::clearCustomBackground,
                                                onOpenEq = { go(Route.Equalizer) },
                                                onTour = ::startTour,
                                                onPickCueFolder = { cueFolderPicker.launch(null) },
                                                onClearCueFolder = vm::clearCueFolder,
                                                onM3uImport = { m3uImport.launch(arrayOf("audio/x-mpegurl", "audio/mpegurl", "application/vnd.apple.mpegurl", "*/*")) },
                                                onAllowExactAlarms = {
                                                    if (Build.VERSION.SDK_INT >= 31) runCatching {
                                                        context.startActivity(
                                                            android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                                                .setData(android.net.Uri.parse("package:" + context.packageName)),
                                                        )
                                                    }
                                                },
                                            ),
                                        )
                                    }, {
                                        CustomizeSettings(
                                            vm = vm, settings = settings,
                                            onEditTheme = { go(Route.ThemeEdit(it)) },
                                            onOpenPlayerBuilder = { go(Route.PlayerBuilder) },
                                        )
                                    }, {
                                        ToolsSettings(vm, settings, onOpenSync = { go(Route.SyncR) }) { go(Route.Duplicates) }
                                    }, {
                                        OnlineSettings(vm, settings) { go(Route.YandexR) }
                                    }),
                                )
                            }
                            Route.Stats -> {
                                val history by vm.history.collectAsStateWithLifecycle()
                                val listening by vm.listening.collectAsStateWithLifecycle()
                                StatsScreen(
                                    history = history,
                                    listening = listening,
                                    tracks = tracks,
                                    dayKey = vm.store::dayKey,
                                    onPlayTrack = { vm.play(listOf(it), 0) },
                                    onClearHistory = vm::clearHistory,
                                    onBack = ::back,
                                    features = featuresAll,
                                    moods = moodsAll,
                                    onPlayList = { vm.play(it, 0) },
                                )
                            }
                            Route.Visualizer -> VisualizerScreen(vm = vm, player = player, bitmap = coverBitmap, onClose = ::back)
                            Route.HandLab -> HandLabScreen(vm, player, coverBitmap, onBack = ::back)
                            Route.Moments -> MomentsScreen(vm, onBack = ::back, onOpenPlayer = { go(Route.Player) }, onRename = { nameRequest = it })
                            Route.Missing -> MissingScreen(vm, onBack = ::back)
                            Route.LyricsR -> LyricsScreen(
                                vm = vm, player = player, bitmap = coverBitmap,
                                onClose = ::back,
                                onPickFile = { lyricsFilePicker.launch(arrayOf("*/*")) },
                                onPickFolder = { lyricsFolderPicker.launch(null) },
                                hasFolder = settings.lyricsFolder.isNotBlank(),
                                onSearch = { tr: Track -> lyricsFor = tr }.takeIf { settings.onlineFeatures },
                            )
                            Route.Equalizer -> EqualizerScreen(
                                settings = settings,
                                device = currentOutput,
                                onChange = vm::updateSettings,
                                onPreview = { b, p, bal -> vm.previewEq(b, p, bal) },
                                onSavePreset = {
                                    nameRequest = NameRequest("Сохранить пресет", "", "Сохранить") { raw ->
                                        val name = raw.trim().ifEmpty { "Мой пресет" }
                                        vm.updateSettings { s -> s.copy(customPresets = s.customPresets + (name to s.eqBands), eqPreset = name) }
                                    }
                                },
                                onBack = ::back,
                                onImportAutoEq = { autoEqPicker.launch(arrayOf("text/*", "*/*")) },
                                onOpenAutoEqSite = {
                                    runCatching {
                                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://autoeq.app")))
                                    }
                                },
                            )
                            is Route.PlaylistR -> {
                                val playlist = playlists.firstOrNull { it.id == r.id }
                                if (playlist == null) {
                                    LaunchedEffect(Unit) { back() }
                                } else {
                                    val list = remember(playlist.trackIds, tracks) { vm.tracksByIds(playlist.trackIds) }
                                    PlaylistScreen(
                                        title = playlist.name,
                                        subtitle = "Мой плейлист",
                                        tracks = list,
                                        playlistId = playlist.id,
                                        currentId = player.current?.id,
                                        isPlaying = player.isPlaying,
                                        onBack = ::back,
                                        onPlay = vm::playPlaylistTracks,
                                        onShuffle = vm::shufflePlaylistTracks,
                                        onRename = {
                                            nameRequest = NameRequest("Переименовать", playlist.name, "Сохранить") { vm.renamePlaylist(playlist.id, it) }
                                        },
                                        onDelete = {
                                            confirm = ConfirmRequest(
                                                "Удалить «${playlist.name}»?",
                                                "Плейлист исчезнет насовсем. Сами треки останутся на телефоне.",
                                                "Удалить",
                                            ) {
                                                vm.deletePlaylist(playlist.id)
                                                back()
                                            }
                                        },
                                        onMove = { from, to -> vm.movePlaylistItem(playlist.id, from, to) },
                                        onTrackMenu = { menu = it },
                                        onAddTracks = { go(Route.PickTracks(playlist.id)) },
                                        onExport = {
                                            m3uExportFor = playlist.id
                                            m3uExport.launch(playlist.name.replace(Regex("[\\\\/:*?\"<>|]"), "_") + ".m3u8")
                                        },
                                        vm = vm,
                                        player = player,
                                        onOpenPlayer = { go(Route.Player) },
                                    )
                                }
                            }
                            is Route.PickTracks -> {
                                val playlist = playlists.firstOrNull { it.id == r.playlistId }
                                if (playlist == null) {
                                    LaunchedEffect(Unit) { back() }
                                } else {
                                    PickTracksScreen(
                                        playlist = playlist,
                                        tracks = tracks,
                                        onAdd = { list -> vm.addToPlaylist(playlist.id, list) },
                                        onBack = ::back,
                                        allPlaylists = playlists,
                                    )
                                }
                            }
                            is Route.MoodR -> {
                                val list = remember(r.mood, tracks, moods) { vm.moodTracks(r.mood) }
                                PlaylistScreen(
                                    title = r.mood.title,
                                    subtitle = r.mood.subtitle + " · по звуку треков",
                                    tracks = list,
                                    playlistId = null,
                                    currentId = player.current?.id,
                                    isPlaying = player.isPlaying,
                                    onBack = ::back,
                                    onPlay = vm::playPlaylistTracks,
                                    onShuffle = vm::shufflePlaylistTracks,
                                    onRename = {},
                                    onDelete = {},
                                    onMove = { _, _ -> },
                                    onTrackMenu = { menu = it },
                                    vm = vm,
                                    player = player,
                                    onOpenPlayer = { go(Route.Player) },
                                )
                            }
                            is Route.ThemeEdit -> DesignLabScreen(vm, r.id, ::back)
                            Route.PlayerBuilder -> PlayerBuilderScreen(vm, ::back) { go(Route.Player) }
                            Route.Duplicates -> DuplicatesScreen(vm, ::back)
                            Route.SyncR -> SyncScreen(vm, onBack = ::back)
                            is Route.GroupR -> AlbumScreen(
                                vm = vm, player = player, groupKey = r.key, onBack = ::back,
                                onOpenGroup = { go(Route.GroupR(it)) },
                                onTrackMenu = { menu = it },
                                onOpenPlayer = { go(Route.Player) },
                            )
                            is Route.AudioEdit -> AudioEditorScreen(vm, r.trackId, ::back)
                            Route.FlowR -> FlowScreen(vm, ::back)
                            Route.Videos -> VideosScreen(vm, onBack = ::back, onOpenVideo = { go(Route.VideoR) }, bottomInset = player.current != null)
                            Route.VideoR -> VideoPlayerScreen(vm, onLeave = ::back)
                            Route.YandexR -> YandexScreen(
                                vm = vm, player = player, onBack = ::back,
                                onOpenList = { go(Route.YandexList(it)) },
                                onOpenPlayer = { go(Route.Player) },
                            )
                            is Route.YandexList -> {
                                val ymLikes by vm.ymLikes.collectAsStateWithLifecycle()
                                val ymLists by vm.ymLists.collectAsStateWithLifecycle()
                                val ymPls by vm.ymPlaylists.collectAsStateWithLifecycle()
                                val likesList = r.key == "likes"
                                val list = if (likesList) ymLikes else ymLists[r.key]
                                LaunchedEffect(r.key) { if (list == null) vm.ymLoad(if (likesList) "likes" else "list", r.key) }
                                PlaylistScreen(
                                    title = if (likesList) "Мне нравится" else ymPls?.firstOrNull { it.key == r.key }?.title ?: "Плейлист",
                                    subtitle = if (list == null) "Загружаю из Яндекс Музыки…" else "Яндекс Музыка",
                                    tracks = list ?: emptyList(),
                                    playlistId = null,
                                    currentId = player.current?.id,
                                    isPlaying = player.isPlaying,
                                    onBack = ::back,
                                    onPlay = vm::playPlaylistTracks,
                                    onShuffle = vm::shufflePlaylistTracks,
                                    onRename = {},
                                    onDelete = {},
                                    onMove = { _, _ -> },
                                    onTrackMenu = { menu = it },
                                    vm = vm,
                                    player = player,
                                    onOpenPlayer = { go(Route.Player) },
                                )
                            }
                            Route.SmartList -> SmartListScreen(
                                vm = vm, onBack = ::back,
                                onOpen = { go(Route.CustomSmartR(it)) },
                                onEdit = { go(Route.SmartEdit(it)) },
                            )
                            is Route.SmartEdit -> SmartEditorScreen(vm, r.id, ::back)
                            is Route.CustomSmartR -> {
                                val smarts by vm.customSmarts.collectAsStateWithLifecycle()
                                val smart = smarts.firstOrNull { it.id == r.id }
                                val history by vm.history.collectAsStateWithLifecycle()
                                val ratingsNow by vm.ratings.collectAsStateWithLifecycle()
                                if (smart == null) LaunchedEffect(Unit) { back() } else {
                                    val list = remember(smart, tracks, history, ratingsNow, settings.favorites) { vm.runSmart(smart) }
                                    PlaylistScreen(
                                        title = smart.name,
                                        subtitle = "Умный плейлист · собирается по правилам",
                                        tracks = list,
                                        playlistId = null,
                                        currentId = player.current?.id,
                                        isPlaying = player.isPlaying,
                                        onBack = ::back,
                                        onPlay = vm::playPlaylistTracks,
                                        onShuffle = vm::shufflePlaylistTracks,
                                        onRename = {},
                                        onDelete = {},
                                        onMove = { _, _ -> },
                                        onTrackMenu = { menu = it },
                                        vm = vm,
                                        player = player,
                                        onOpenPlayer = { go(Route.Player) },
                                    )
                                }
                            }
                            Route.Car -> CarScreen(vm = vm, player = player, onExit = {
                                vm.updateSettings { it.copy(carMode = false) }
                                back()
                            })
                            is Route.Smart -> {
                                val history by vm.history.collectAsStateWithLifecycle()
                                val list = remember(r.kind, tracks, history, playlists) { vm.smartTracks(r.kind) }
                                PlaylistScreen(
                                    title = r.kind.title,
                                    subtitle = r.kind.subtitle,
                                    tracks = list,
                                    playlistId = null,
                                    currentId = player.current?.id,
                                    isPlaying = player.isPlaying,
                                    onBack = ::back,
                                    onPlay = vm::playPlaylistTracks,
                                    onShuffle = vm::shufflePlaylistTracks,
                                    onRename = {},
                                    onDelete = {},
                                    onMove = { _, _ -> },
                                    onTrackMenu = { menu = it },
                                    vm = vm,
                                    player = player,
                                    onOpenPlayer = { go(Route.Player) },
                                )
                            }
                        }
                        }
                    }
                }

                // 1.11: окно «Доступна версия» с тем, что нового во всех пропущенных версиях.
                UpdatePanel(vm)

                TrackMenu(
                    ratings = ratingsAll,
                    target = menu,
                    playlists = playlists,
                    favorites = settings.favorites,
                    customCovers = customCovers,
                    actions = actions,
                    onDismiss = { menu = null },
                )
                ThrowLayer()
                SleepMenu(
                    visible = sleepMenu,
                    sleepAt = player.sleepAt,
                    onPick = { minutes ->
                        vm.setSleepTimer(minutes)
                        sleepMenu = false
                    },
                    onDismiss = { sleepMenu = false },
                    sleepLabel = player.sleepLabel,
                    onPickTracks = { n ->
                        vm.setSleepAfterTracks(n)
                        sleepMenu = false
                    },
                )
                SpeedPanel(
                    visible = speedPanel,
                    speed = settings.speed,
                    pitch = settings.pitch,
                    onChange = vm::setSpeed,
                    onDismiss = { speedPanel = false },
                )
                OutputPanel(
                    visible = outputPanel,
                    outputs = outputs,
                    current = currentOutput,
                    onPick = vm::chooseOutput,
                    onOpenBluetooth = {
                        runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) }
                    },
                    onDismiss = { outputPanel = false },
                    onCast = { castPanel = true },
                )
                CastPanel(vm, castPanel) { castPanel = false }
                CastBar(vm) { castPanel = true }
                // 2.3: видео играет звуком в фоне — плашка, чтобы вернуться к картинке или закрыть.
                if (granted && route != Route.VideoR) {
                    VideoPill(
                        Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                            .padding(start = 16.dp, end = 16.dp, bottom = if (player.current != null) BottomInset + 8.dp else 16.dp),
                    ) { go(Route.VideoR) }
                }
                BookmarksPanel(
                    visible = bookmarksPanel,
                    marks = player.current?.id?.let { bookmarks[it] }.orEmpty(),
                    onAdd = vm::addBookmark,
                    onSeek = vm::seekToMs,
                    onRemove = { ms -> player.current?.let { vm.removeBookmark(it.id, ms) } },
                    onDismiss = { bookmarksPanel = false },
                )
                lyricsFor?.let { tr -> LyricsSearchDialog(vm, tr) { lyricsFor = null } }
                storyFor?.let { st ->
                    val pos by vm.position.collectAsStateWithLifecycle()
                    StoryDialog(st, if (player.current?.id == st.id) pos.fraction else 0f) { storyFor = null }
                }
                // 2.4: на ПК собрали тему для телефона.
                PcThemeSheet(vm)
                AlarmOverlay(
                    visible = alarmRinging,
                    title = player.current?.let { "${it.artist} — ${it.title}" },
                    onStop = { vm.stopAlarm() },
                    onSnooze = { vm.stopAlarm(snooze = true) },
                )
                HelpPanel()
                TourOffer(
                    visible = tourOffer, newcomer = vm.freshInstall,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                        .padding(start = 14.dp, end = 14.dp, bottom = toastLift),
                    onStart = { tourSeen(); startTour() }, onLater = { tourOffer = false; tourSeen() },
                )
                TourOverlay(
                    hasTrack = player.current != null && !wide,
                    onPlace = { place ->
                        val want = if (place == TourPlace.PLAYER) Route.Player else Route.Library
                        if (stack.last() != want) {
                            while (stack.size > 1) stack.removeAt(stack.lastIndex)
                            if (want != Route.Library) stack.add(want)
                        }
                    },
                    onFinish = { while (stack.size > 1) stack.removeAt(stack.lastIndex); tourSeen() },
                )
                // Всплывающее сообщение.
                androidx.compose.animation.AnimatedVisibility(
                    visible = toast != null && !Tour.running,
                    enter = fadeIn(tween(200)),
                    exit = fadeOut(tween(300)),
                    // 2.5: не поверх заголовка и кнопок. В плеере — под верхней строкой, на остальных экранах — над мини-плеером.
                    modifier = if (toastTop) Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 68.dp)
                    else Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = toastLift),
                ) {
                    Box(
                        Modifier
                            .padding(horizontal = 20.dp)
                            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { toast = null }
                            .panelSurface(RoundedCornerShape(if (tokens.radius == 0.dp) 0.dp else 18.dp))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text(toast.orEmpty(), color = tokens.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                val stream by vm.streamInfo.collectAsStateWithLifecycle()
                val feats by vm.features.collectAsStateWithLifecycle()
                FileInfoPanel(
                    track = infoTrack, stream = stream, onDismiss = { infoTrack = null },
                    features = infoTrack?.let { feats[it.id] },
                    mood = infoTrack?.let { moods[it.id] },
                )
                EditInfoPanel(
                    track = editTrack,
                    original = editTrack?.let(vm::originalTrack),
                    onSave = { ti, ar, al, ge -> editTrack?.let { vm.editTags(it, ti, ar, al, ge) } },
                    onReset = { editTrack?.let(vm::resetTags) },
                    onDismiss = { editTrack = null },
                    onWriteFile = { f -> editTrack?.let { vm.writeTagsToFile(it, f) } },
                )
                PlaylistPickerPanel(
                    tracks = pickFor,
                    playlists = playlists,
                    onPick = { p ->
                        pickFor?.let { vm.addToPlaylist(p.id, it) }
                        selection.clear()
                    },
                    onNew = {
                        val list = pickFor.orEmpty()
                        nameRequest = NameRequest("Новый плейлист", "", "Создать") { name ->
                            vm.createPlaylist(name, list)
                            selection.clear()
                        }
                    },
                    onDismiss = { pickFor = null },
                )
                NameDialog(request = nameRequest, onDismiss = { nameRequest = null })
                ConfirmDialog(confirm) { confirm = null }
                DeleteFilesDialog(deleteRequest, onConfirm = { list -> selection.clear(); vm.deleteFiles(list) }, onDismiss = { deleteRequest = null })
            }
        }
    }
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Box(Modifier.fillMaxSize()) {
        AmbientBackdrop(ui.accent, if (ui.style == AppStyle.SWISS) 0f else 1f)
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .size(112.dp)
                    .clip(RoundedCornerShape(if (t.radius == 0.dp) 0.dp else 36.dp))
                    .background(Brush.linearGradient(listOf(ui.accent.vivid(), ui.accent.copy(alpha = 0.4f)))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(48.dp))
            }
            Spacer(Modifier.height(40.dp))
            Text("Найдём вашу музыку", color = t.text, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text(
                "Плеер соберёт медиатеку из файлов на телефоне. Ничего не загружается в сеть.",
                color = t.muted,
                fontSize = 15.sp,
                lineHeight = 22.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .clip(RoundedCornerShape(if (t.radius == 0.dp) 0.dp else 28.dp))
                    .background(t.primaryButton)
                    .clickable(role = Role.Button, onClick = onRequest),
                contentAlignment = Alignment.Center,
            ) {
                Text("Разрешить доступ к музыке", color = t.onPrimaryButton, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

/** Общая высота «воздуха» снизу под мини-плеер. */
val BottomInset = 120.dp

/** Шрифт интерфейса по выбору в настройках. Свой файл — из внутренней памяти. */
fun fontFor(context: android.content.Context, choice: com.glow.player.data.FontChoice): androidx.compose.ui.text.font.FontFamily {
    return when (choice) {
        com.glow.player.data.FontChoice.SYSTEM -> androidx.compose.ui.text.font.FontFamily.Default
        com.glow.player.data.FontChoice.SERIF -> androidx.compose.ui.text.font.FontFamily.Serif
        com.glow.player.data.FontChoice.MONO -> androidx.compose.ui.text.font.FontFamily.Monospace
        com.glow.player.data.FontChoice.CONDENSED -> androidx.compose.ui.text.font.FontFamily(
            androidx.compose.ui.text.font.Typeface(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL))
        )
        com.glow.player.data.FontChoice.PIXEL, com.glow.player.data.FontChoice.UNBOUNDED, com.glow.player.data.FontChoice.PACIFICO,
        com.glow.player.data.FontChoice.CORMORANT, com.glow.player.data.FontChoice.INTER, com.glow.player.data.FontChoice.ORBITRON,
        com.glow.player.data.FontChoice.FRAUNCES, com.glow.player.data.FontChoice.BEBAS, com.glow.player.data.FontChoice.SPACE_MONO,
        com.glow.player.data.FontChoice.PLAYFAIR, com.glow.player.data.FontChoice.BUNGEE, com.glow.player.data.FontChoice.CAVEAT ->
            androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.font.Font(choice.res))
        com.glow.player.data.FontChoice.CUSTOM -> runCatching {
            val file = java.io.File(context.filesDir, "custom_font")
            // Проверяем, что файл читается как шрифт, иначе падать будет при первой отрисовке.
            android.graphics.Typeface.createFromFile(file)
            androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.font.Font(file))
        }.getOrDefault(androidx.compose.ui.text.font.FontFamily.Default)
    }
}


/** Две панели рядом на широком экране; на телефоне — только левая. */
@Composable
private fun TwoPane(wide: Boolean, showRight: Boolean, left: @Composable () -> Unit, right: @Composable () -> Unit) {
    if (!wide) {
        left()
        return
    }
    androidx.compose.foundation.layout.Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxSize()) { left() }
        if (showRight) {
            Box(Modifier.width(1.dp).fillMaxSize().background(LocalUi.current.t.line))
            Box(Modifier.weight(1f).fillMaxSize()) { right() }
        }
    }
}
