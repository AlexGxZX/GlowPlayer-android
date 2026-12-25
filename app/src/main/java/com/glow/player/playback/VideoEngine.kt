package com.glow.player.playback

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.glow.player.data.Chapter
import com.glow.player.data.Diag
import com.glow.player.data.VideoChapters
import com.glow.player.flow.FlowTrigger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/** Видео из медиатеки телефона (MediaStore.Video) или открытое «с помощью Glow». */
data class VideoItem(
    val id: Long,
    val uri: Uri,
    val title: String,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val sizeBytes: Long = 0L,
    val folder: String = "",
    val dateAdded: Long = 0L,
    val mime: String = "",
    /** Имя файла с расширением — по нему видео узнают ПК и поиск клипа. */
    val name: String = "",
)

/** Дорожка звука или субтитров для выбора (2.3, фишка 3). */
data class VideoTrackOption(val type: Int, val groupIndex: Int, val trackIndex: Int, val label: String, val language: String?, val selected: Boolean)

/** Что сейчас с видео — для экрана, «пилюли» в фоне и PiP. */
data class VideoState(
    val item: VideoItem? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val pixelRatio: Float = 1f,
    val audioOnly: Boolean = false,
    val speed: Float = 1f,
    val error: String? = null,
    val audio: List<VideoTrackOption> = emptyList(),
    val text: List<VideoTrackOption> = emptyList(),
    val textOff: Boolean = true,
    /** 2.4: вторая строка субтитров (перевод), null — выключена. */
    val translation: VideoTrackOption? = null,
    val chapters: List<Chapter> = emptyList(),
    val loopA: Long? = null,
    val loopB: Long? = null,
    /** Открыто как клип к песне: закроют — песня продолжится с этого места. */
    val clip: Boolean = false,
    /** Кадров в секунду, 0 — неизвестно (для покадрового шага). */
    val fps: Float = 0f,
)

/** 2.4: что схемы Glow Flow просят у экрана видео. */
enum class VideoCommand { AUDIO_ONLY, PIP, FULLSCREEN }

/**
 * Видеоплеер Glow на Android (2.3). Свой ExoPlayer — музыкальная очередь не трогается.
 * Звук идёт через тот же GlowAudioProcessor (EQ, кроссфид, ночной режим), FFmpeg — для AC3/DTS/TrueHD.
 * Уведомление и работу в фоне («Только звук», фишка 8) даёт [VideoService]. Аудиофокус ведёт ExoPlayer:
 * видео ставит музыку на паузу через фокус, и наоборот.
 */
@OptIn(UnstableApi::class)
object VideoEngine {
    private var player: ExoPlayer? = null
    private var app: Context? = null
    private val main = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(VideoState())
    val state: StateFlow<VideoState> = _state

    private val _cues = MutableStateFlow<List<String>>(emptyList())
    val cues: StateFlow<List<String>> = _cues

    /** Окно «картинка в картинке» сейчас открыто (ставит MainActivity). */
    val inPip = MutableStateFlow(false)
    /** Экран видео на виду — MainActivity уходит в PiP при сворачивании. */
    @Volatile var screenVisible = false
    /** MainActivity ставит сюда вход в PiP. */
    var enterPip: (() -> Unit)? = null

    fun current(): ExoPlayer? = player

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var chaptersJob: Job? = null

    /** 2.4: «началось видео» и «видео досмотрено» для Glow Flow. */
    var onFlow: ((FlowTrigger) -> Unit)? = null
    /** 2.4: видео закрывают — что, где остановились (мс) и был ли это клип с игравшим звуком. */
    var onClosed: ((item: VideoItem, positionMs: Long, clip: Boolean, playing: Boolean) -> Unit)? = null

    private val _commands = MutableSharedFlow<VideoCommand>(extraBufferCapacity = 4)
    val commands: SharedFlow<VideoCommand> = _commands
    fun command(c: VideoCommand) { _commands.tryEmit(c) }

    private val subs2 = SecondSubtitles()
    val cues2: StateFlow<List<String>> = subs2.cues

    private fun prefs(context: Context) = context.getSharedPreferences("glow_video", Context.MODE_PRIVATE)

    // ---------- Настройки видео ----------

    private val _glow = MutableStateFlow(-1)
    /** Свечение вокруг кадра: 0 — выключено, 1 — мягкое, 2 — яркое. */
    fun glow(context: Context): StateFlow<Int> {
        if (_glow.value < 0) {
            val p = prefs(context)
            _glow.value = p.getInt("glow_level", if (p.getBoolean("glow", true)) 2 else 0)
        }
        return _glow
    }
    fun setGlow(context: Context, level: Int) {
        _glow.value = level
        prefs(context).edit().putInt("glow_level", level).apply()
    }

    private val _dialog = MutableStateFlow(false)
    /** 2.4: «Чёткие диалоги» — речь вперёд, взрывы тише. Запоминается для всех видео. */
    val dialog: StateFlow<Boolean> = _dialog
    fun setDialog(context: Context, on: Boolean) {
        _dialog.value = on
        AudioFx.videoDialog = on
        prefs(context).edit().putBoolean("dialog", on).apply()
    }
    fun backgroundAudio(context: Context) = prefs(context).getBoolean("bg_audio", true)
    fun setBackgroundAudio(context: Context, on: Boolean) = prefs(context).edit().putBoolean("bg_audio", on).apply()
    fun autoPip(context: Context) = prefs(context).getBoolean("auto_pip", true)
    fun setAutoPip(context: Context, on: Boolean) = prefs(context).edit().putBoolean("auto_pip", on).apply()
    /** 0 — вписать, 1 — заполнить (обрезать края), 2 — растянуть. */
    fun zoom(context: Context) = prefs(context).getInt("zoom", 0)
    fun setZoom(context: Context, z: Int) = prefs(context).edit().putInt("zoom", z).apply()

    /** Позиция просмотра: продолжить с того же места. */
    fun savedPosition(context: Context, id: Long): Long = prefs(context).getLong("pos_$id", 0L)
    fun watchedFraction(context: Context, v: VideoItem): Float {
        if (v.durationMs <= 0) return 0f
        return (savedPosition(context, v.id).toFloat() / v.durationMs).coerceIn(0f, 1f)
    }

    /** 2.4: место просмотра пришло с ПК. */
    fun setSavedPosition(context: Context, id: Long, ms: Long) {
        prefs(context).edit().apply { if (ms > 5_000) putLong("pos_$id", ms) else remove("pos_$id") }.apply()
    }

    private fun savePosition() {
        val p = player ?: return
        val ctx = app ?: return
        val item = _state.value.item ?: return
        val pos = p.currentPosition
        val dur = p.duration
        val e = prefs(ctx).edit()
        // Досмотрел почти до конца — в следующий раз с начала.
        if (dur > 0 && pos > dur - 15_000) e.remove("pos_${item.id}") else if (pos > 10_000) e.putLong("pos_${item.id}", pos)
        e.apply()
    }

    private val saver = object : Runnable {
        override fun run() {
            if (player?.isPlaying == true) savePosition()
            main.postDelayed(this, 5_000L)
        }
    }

    /** Петля A–B: проверка чаще кадра не нужна, реже 40 мс — слышно хвост после B. */
    private val looper = object : Runnable {
        override fun run() {
            val p = player ?: return
            val a = _state.value.loopA ?: return
            val b = _state.value.loopB ?: return
            if (p.currentPosition >= b) p.seekTo(a)
            main.postDelayed(this, 40L)
        }
    }

    // ---------- Плеер ----------

    private fun renderers(context: Context) = object : DefaultRenderersFactory(context) {
        init {
            setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
            setEnableDecoderFallback(true)
        }

        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
            DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf<AudioProcessor>(GlowAudioProcessor(analysis = false, video = true)))
                .setEnableFloatOutput(false)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
    }

    private fun ensure(context: Context): ExoPlayer {
        player?.let { return it }
        val ctx = context.applicationContext
        app = ctx
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        val p = ExoPlayer.Builder(ctx, renderers(ctx))
            .setAudioAttributes(attrs, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        p.addListener(listener)
        player = p
        applyLanguages(ctx)
        _dialog.value = prefs(ctx).getBoolean("dialog", false)
        AudioFx.videoDialog = _dialog.value
        subs2.attach(ctx, p)
        return p
    }

    private val listener = object : Player.Listener {
        override fun onEvents(p: Player, events: Player.Events) {
            publish()
        }

        override fun onCues(cueGroup: CueGroup) {
            _cues.value = plain(cueGroup)
        }

        override fun onPlayerError(error: PlaybackException) {
            Diag.log("видео", "ошибка: ${error.errorCodeName} ${error.message}")
            _state.value = _state.value.copy(error = "Видео не открылось: ${error.errorCodeName}")
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val p = player ?: return
            if (playbackState == Player.STATE_READY && startWhenReady) {
                // Клип готов показать первый кадр: только теперь замолкает песня, поэтому паузы между ними нет.
                startWhenReady = false
                ServiceBridge.pauseMusic?.invoke()
                p.play()
            }
            if (playbackState == Player.STATE_ENDED) onFlow?.invoke(FlowTrigger.VIDEO_END)
        }

        override fun onTracksChanged(tracks: Tracks) {
            val ctx = app ?: return
            // Язык второй строки запомнен — включаем её и у этого видео.
            val lang = prefs(ctx).getString("text2_lang", null)
            if (_state.value.translation == null && lang != null) {
                options(tracks).second.firstOrNull { it.language == lang && !it.selected }?.let { translation(ctx, it, remember = false) }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) savePosition()
        }
    }

    private fun publish() {
        val p = player ?: return
        val vs: VideoSize = p.videoSize
        val (audio, text) = options(p.currentTracks)
        val params = p.trackSelectionParameters
        _state.value = _state.value.copy(
            playing = p.isPlaying,
            buffering = p.playbackState == Player.STATE_BUFFERING,
            durationMs = p.duration.coerceAtLeast(0L),
            width = vs.width,
            height = vs.height,
            pixelRatio = vs.pixelWidthHeightRatio,
            speed = p.playbackParameters.speed,
            fps = p.videoFormat?.frameRate?.takeIf { it > 1f } ?: _state.value.fps,
            audio = audio,
            text = text,
            textOff = C.TRACK_TYPE_TEXT in params.disabledTrackTypes || text.none { it.selected },
        )
    }

    private fun options(tracks: Tracks): Pair<List<VideoTrackOption>, List<VideoTrackOption>> {
        val audio = ArrayList<VideoTrackOption>()
        val text = ArrayList<VideoTrackOption>()
        tracks.groups.forEachIndexed { gi, g ->
            if (g.type != C.TRACK_TYPE_AUDIO && g.type != C.TRACK_TYPE_TEXT) return@forEachIndexed
            for (ti in 0 until g.length) {
                if (!g.isTrackSupported(ti)) continue
                val f = g.getTrackFormat(ti)
                val lang = f.language?.takeIf { it.isNotBlank() && it != C.LANGUAGE_UNDETERMINED }
                val langName = lang?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.getDefault()).replaceFirstChar { c -> c.titlecase() } }
                val extra = buildList {
                    if (g.type == C.TRACK_TYPE_AUDIO) {
                        if (f.channelCount == 6) add("5.1") else if (f.channelCount == 8) add("7.1") else if (f.channelCount == 1) add("моно")
                        f.sampleMimeType?.substringAfter('/')?.uppercase()?.let { add(it.removePrefix("VND.").take(8)) }
                    }
                }.joinToString(" · ")
                val base = listOfNotNull(f.label?.takeIf { it.isNotBlank() }, langName).distinct().joinToString(" · ")
                    .ifBlank { if (g.type == C.TRACK_TYPE_AUDIO) "Дорожка ${audio.size + 1}" else "Субтитры ${text.size + 1}" }
                val label = if (extra.isNotBlank()) "$base · $extra" else base
                val opt = VideoTrackOption(g.type, gi, ti, label, lang, g.isTrackSelected(ti))
                if (g.type == C.TRACK_TYPE_AUDIO) audio += opt else text += opt
            }
        }
        return audio to text
    }

    /** Запомненный язык звука и субтитров — для всех следующих видео. */
    private fun applyLanguages(context: Context) {
        val p = player ?: return
        val pr = prefs(context)
        val audioLang = pr.getString("audio_lang", null)
        val textLang = pr.getString("text_lang", null)
        val b = p.trackSelectionParameters.buildUpon()
        if (audioLang != null) b.setPreferredAudioLanguage(audioLang)
        when {
            textLang == null || textLang == "off" -> b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, textLang == "off")
            textLang == C.LANGUAGE_UNDETERMINED -> b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setSelectUndeterminedTextLanguage(true)
            else -> b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setPreferredTextLanguage(textLang)
        }
        p.trackSelectionParameters = b.build()
    }

    fun selectTrack(context: Context, opt: VideoTrackOption) {
        val p = player ?: return
        val group = p.currentTracks.groups.getOrNull(opt.groupIndex) ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(opt.type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, opt.trackIndex))
            .build()
        val key = if (opt.type == C.TRACK_TYPE_AUDIO) "audio_lang" else "text_lang"
        prefs(context).edit().putString(key, opt.language ?: C.LANGUAGE_UNDETERMINED).apply()
        publish()
    }

    fun subtitlesOff(context: Context) {
        val p = player ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        prefs(context).edit().putString("text_lang", "off").apply()
        _cues.value = emptyList()
        publish()
    }

    /** 2.4: вторая строка субтитров под первой (перевод). null — убрать. */
    fun translation(context: Context, opt: VideoTrackOption?, remember: Boolean = true) {
        val p = player ?: return
        val group = opt?.let { p.currentTracks.groups.getOrNull(it.groupIndex)?.mediaTrackGroup }
        subs2.show(p.currentMediaItem, group, opt?.trackIndex ?: 0)
        _state.value = _state.value.copy(translation = opt?.takeIf { group != null })
        if (remember) prefs(context).edit().putString("text2_lang", opt?.language).apply()
    }

    // ---------- Открыть, управление ----------

    private var startWhenReady = false

    /**
     * @param startMs открыть с этого места; null — продолжить с запомненного.
     * @param clip клип к играющей песне: песня звучит, пока видео не готово, после закрытия продолжится.
     */
    fun open(context: Context, item: VideoItem, startMs: Long? = null, clip: Boolean = false) {
        val p = ensure(context)
        savePosition()
        val media = MediaItem.Builder()
            .setMediaId("video:${item.id}")
            .setUri(item.uri)
            .apply { if (item.mime.isNotBlank()) setMimeType(item.mime) }
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(item.title)
                    .setArtist(item.folder.ifBlank { "Видео" })
                    .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
                    .build(),
            )
            .build()
        // Каждое видео — со своих переопределений дорожек; язык берётся из запомненного.
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
            .build()
        applyLanguages(context)
        val start = startMs ?: savedPosition(context, item.id)
        startWhenReady = clip
        subs2.show(null, null, 0)
        // «Играть вместе с другими» фокус не делит — свою музыку останавливаем сами.
        if (!clip) ServiceBridge.pauseMusic?.invoke()
        p.setMediaItem(media, start)
        p.setPlaybackSpeed(1f)
        p.playWhenReady = !clip
        p.prepare()
        _cues.value = emptyList()
        _state.value = VideoState(item = item, playing = true, audioOnly = false, clip = clip)
        main.removeCallbacks(looper)
        val ctx = context.applicationContext
        chaptersJob?.cancel()
        chaptersJob = scope.launch {
            val list = VideoChapters.load(ctx, item.uri)
            if (_state.value.item?.id != item.id) return@launch
            _state.value = _state.value.copy(chapters = list)
            // Условие «В видео есть главы» проверяется уже по прочитанному файлу.
            onFlow?.invoke(FlowTrigger.VIDEO_START)
        }
        main.removeCallbacks(saver)
        main.post(saver)
        Diag.log("видео", "открыто: ${item.mime} ${item.width}x${item.height}")
        VideoService.start(context)
    }

    fun attach(view: TextureView) {
        player?.setVideoTextureView(view)
    }

    fun detach(view: TextureView) {
        player?.clearVideoTextureView(view)
    }

    fun toggle() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else {
            if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
            if (p.playbackState == Player.STATE_IDLE) p.prepare() // после ошибки
            p.play()
        }
    }

    fun pause() { player?.pause() }

    fun seekTo(ms: Long) {
        val p = player ?: return
        p.seekTo(ms.coerceIn(0L, p.duration.coerceAtLeast(0L)))
    }

    fun seekBy(ms: Long) {
        val p = player ?: return
        seekTo(p.currentPosition + ms)
    }

    fun position(): Long = player?.currentPosition ?: 0L

    /** 2.4: на кадр вперёд или назад (видео встаёт на паузу). */
    fun frameStep(dir: Int) {
        val p = player ?: return
        p.pause()
        val frame = 1000f / _state.value.fps.let { if (it > 1f) it else 25f }
        // Чуть меньше кадра назад и чуть больше вперёд: округление до миллисекунд не оставит на том же кадре.
        val now = p.currentPosition
        seekTo(if (dir > 0) now + kotlin.math.ceil(frame).toLong() else now - kotlin.math.ceil(frame).toLong())
    }

    /** 2.4: петля A–B: первое нажатие — начало, второе — конец, третье — убрать. */
    fun markAB() {
        val p = player ?: return
        val s = _state.value
        val now = p.currentPosition
        main.removeCallbacks(looper)
        _state.value = when {
            s.loopA == null -> s.copy(loopA = now)
            s.loopB == null && now - s.loopA >= 300 -> s.copy(loopB = now)
            s.loopB == null -> s.copy(loopA = now)
            else -> s.copy(loopA = null, loopB = null)
        }
        if (_state.value.loopB != null) main.post(looper)
    }

    /** Глава, которая идёт в этот момент. */
    fun chapterAt(ms: Long, list: List<Chapter> = _state.value.chapters): Chapter? = list.lastOrNull { it.startMs <= ms + 10 }

    fun chapterStep(dir: Int) {
        val now = position()
        val list = _state.value.chapters
        if (dir > 0) list.firstOrNull { it.startMs > now + 1_000 }?.let { seekTo(it.startMs) }
        else seekTo(list.lastOrNull { it.startMs < now - 3_000 }?.startMs ?: 0L)
    }

    fun setSpeed(speed: Float) {
        player?.setPlaybackSpeed(speed)
        publish()
    }

    /** «Только звук» (фишка 8): видео не декодируется, звук играет дальше в фоне с уведомлением. */
    fun setAudioOnly(on: Boolean) {
        val p = player ?: return
        if (_state.value.audioOnly == on) return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, on)
            .build()
        _state.value = _state.value.copy(audioOnly = on)
    }

    fun close(context: Context) {
        val closing = _state.value
        val pos = player?.let { if (it.playbackState == Player.STATE_ENDED) 0L else it.currentPosition } ?: 0L
        val wasPlaying = player?.playWhenReady == true || startWhenReady
        savePosition()
        startWhenReady = false
        chaptersJob?.cancel()
        subs2.show(null, null, 0)
        main.removeCallbacks(saver)
        main.removeCallbacks(looper)
        VideoService.stop(context)
        // Плеер не освобождаем: stop() отдаёт декодеры и аудиофокус, а служба при новом видео берёт тот же плеер.
        player?.let {
            it.stop()
            it.clearMediaItems()
            it.clearVideoSurface()
        }
        _cues.value = emptyList()
        _state.value = VideoState()
        closing.item?.let { onClosed?.invoke(it, pos, closing.clip, wasPlaying) }
    }

    /** Открыть видео из чужого приложения («Открыть с помощью»). */
    fun itemFromUri(context: Context, uri: Uri, mime: String?): VideoItem {
        var title = uri.lastPathSegment?.substringAfterLast('/') ?: "Видео"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { title = it }
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        val id = (1L shl 50) + (uri.toString().hashCode().toLong() and 0xFFFFFFFFL)
        return VideoItem(id = id, uri = uri, title = title.substringBeforeLast('.'), sizeBytes = size, folder = "", mime = mime.orEmpty(), name = title)
    }

    /** Команда для уведомления: открыть экран видео. */
    const val EXTRA_OPEN_VIDEO = "glow_open_video"

    fun openIntent(context: Context): Intent =
        Intent(context, com.glow.player.MainActivity::class.java)
            .putExtra(EXTRA_OPEN_VIDEO, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
}
