package com.glow.player

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.glow.player.data.AppSettings
import com.glow.player.data.CustomCovers
import com.glow.player.data.LibraryStore
import com.glow.player.data.MusicRepository
import com.glow.player.data.PlayEvent
import com.glow.player.data.Playlist
import com.glow.player.data.SettingsRepository
import com.glow.player.data.TagEdit
import com.glow.player.data.Lyrics
import com.glow.player.data.LyricsStore
import com.glow.player.data.FeatureExtractor
import com.glow.player.data.FeatureStore
import com.glow.player.data.Mood
import com.glow.player.data.MoodModel
import com.glow.player.data.TrackFeatures
import com.glow.player.work.AnalysisWorker
import com.glow.player.data.Track
import com.glow.player.data.toFallbackTrack
import com.glow.player.data.toMediaItem
import com.glow.player.playback.AudioFx
import com.glow.player.playback.AudioRoute
import com.glow.player.playback.EqProfile
import com.glow.player.playback.OutputDevice
import com.glow.player.data.PositionStore
import com.glow.player.data.AppearanceProfiles
import com.glow.player.data.Backup
import com.glow.player.data.AutoBackupWorker
import com.glow.player.alarm.AlarmScheduler
import androidx.media3.common.PlaybackParameters
import androidx.media3.session.SessionCommand
import kotlinx.coroutines.flow.first
import com.glow.player.playback.AlarmState
import com.glow.player.playback.GlowShuffleOrder
import com.glow.player.playback.ListenLog
import com.glow.player.playback.PlaybackMessages
import com.glow.player.playback.PlaybackService
import com.glow.player.playback.ResumeStore
import com.glow.player.playback.ServiceBridge
import com.glow.player.playback.SleepTimer
import com.glow.player.playback.StreamInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Immutable
data class QueueEntry(val index: Int, val track: Track, val pinned: Boolean = false)

/** Что убрали из очереди последним — чтобы можно было вернуть. */
@Immutable
data class RemovedItem(val index: Int, val track: Track, val at: Long)

/** Состояние плеера БЕЗ позиции: меняется редко, поэтому списки не перерисовываются каждые полсекунды. */
@Immutable
data class PlayerUi(
    val current: Track? = null,
    val isPlaying: Boolean = false,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val currentIndex: Int = -1,
    val queueSize: Int = 0,
    val upNext: List<QueueEntry> = emptyList(),
    /** Время (System.currentTimeMillis), когда сработает таймер сна, или null. */
    val sleepAt: Long? = null,
    /** Подпись таймера, если он не по времени: «до конца трека», «ещё 3 трека». */
    val sleepLabel: String? = null,
)

/** Позиция отдельно — её читают только полоса прогресса и время. */
@Immutable
data class Position(val positionMs: Long = 0L, val durationMs: Long = 0L) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

enum class SmartKind(val title: String, val subtitle: String) {
    DAILY("Подборка дня", "Давно не слушал — каждый день новая"),
    RECENT("Недавно добавленные", "За последние 30 дней"),
    TOP("Часто слушаю", "Больше всего прослушиваний"),
    FORGOTTEN("Давно не слушал", "Нравилось, но больше месяца не играло"),
    NEVER("Ещё не слушал", "Ни разу не включались"),
    UNLISTED("Без плейлиста", "Треки, которых нет ни в одном твоём плейлисте"),
    TOP_RATED("4★ и выше", "Твои лучшие оценки"),
    UNRATED("Без оценки", "Треки, которым ты ещё не поставил звёзды"),
}

@Immutable
data class FolderInfo(val path: String, val name: String, val count: Int)

class MainViewModel(private val app: Application) : AndroidViewModel(app) {

    private val repo = MusicRepository(app)
    private val settingsRepo = SettingsRepository(app)
    val store = LibraryStore(app)

    val settings: StateFlow<AppSettings> =
        settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    /** Все найденные треки, включая исключённые папки. */
    private val allTracks = MutableStateFlow<List<Track>>(emptyList())

    /** Все треки со своими тегами (если их меняли). */
    private val tagged: StateFlow<List<Track>> = combine(allTracks, store.tags) { list, tags ->
        if (tags.isEmpty()) list else list.map { t -> tags[t.id]?.applyTo(t) ?: t }
    }.onEach { list -> byId = list.associateBy { it.id.toString() } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Треки медиатеки с учётом исключённых папок. */
    // Зависим только от исключённых папок, а не от всех настроек: иначе каждое движение
    // ползунка в настройках пересобирало бы медиатеку и экран тормозил.
    val tracks: StateFlow<List<Track>> = combine(
        tagged, settings.map { it.excludedFolders }.distinctUntilChanged(),
        com.glow.player.net.Shelf.keys.also { com.glow.player.net.Shelf.load(app) },
    ) { list, excluded, shelf ->
        val shown = if (excluded.isEmpty()) list
        else list.filter { t -> excluded.none { ex -> t.folderPath == ex || t.folderPath.startsWith("$ex/") } }
        // 2.0: треки, отложенные на ПК («Отложенные»), не показываем — файл остаётся на месте.
        if (shelf.isEmpty()) shown else shown.filterNot { com.glow.player.net.Shelf.key(it.fileName, it.sizeBytes) in shelf }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val tagEdits: StateFlow<Map<Long, TagEdit>> = store.tags

    val folders: StateFlow<List<FolderInfo>> = allTracks.map { list ->
        list.groupBy { it.folderPath }
            .map { (path, v) -> FolderInfo(path, v.first().folder, v.size) }
            .sortedBy { it.path.lowercase() }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val playlists: StateFlow<List<Playlist>> = store.playlists
    val history: StateFlow<List<PlayEvent>> = store.history
    val skips: StateFlow<Map<Long, Int>> = store.skips

    /** «Радио по треку»: бесконечная очередь похожих, даже если «Продолжать похожими» выключено. */
    private var radio = false

    /** 2.0.2: очередь из плейлиста — играют только его треки, «Продолжать похожими» её не дополняет. */
    private var closedQueue = ResumeStore.closed
        set(v) {
            field = v
            ResumeStore.closed = v
        }
    /** 2.1: треки плейлиста, который сейчас играет, — для кнопки «Весь плейлист». */
    private var closedSource: List<Track>? = null
    private val _playlistQueue = MutableStateFlow(ResumeStore.closed)
    val playlistQueue: StateFlow<Boolean> = _playlistQueue
    val listening: StateFlow<Map<String, Long>> = store.listening

    /** Сколько раз играл каждый трек. */
    val playCounts: StateFlow<Map<Long, Int>> = combine(store.history, store.older) { h, o ->
        store.playCounts(h, o)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Данные декодера о текущем потоке (формат, частота, битрейт, ReplayGain). */
    val streamInfo: StateFlow<StreamInfo?> = AudioFx.fileInfo

    // ---------- Характер звука и настроение ----------

    /** Признаки разобранных треков (без неудачных попыток). */
    // Пока идёт анализ, признаки меняются после каждого трека. Раньше модель настроений и все
    // настроения пересчитывались в главном потоке каждый раз — теперь в фоне и не чаще раза в 1.5 с.
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    val features: StateFlow<Map<Long, TrackFeatures>> = FeatureStore.features
        .debounce(1500)
        .map { m -> m.filterValues { it.energy >= 0f } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val moodModel: StateFlow<MoodModel> = features.map { MoodModel(it) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, MoodModel(emptyMap()))

    val moods: StateFlow<Map<Long, Mood>> = combine(features, moodModel) { f, m -> f.mapValues { m.mood(it.value) } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    @Immutable
    data class AnalysisState(val running: Boolean = false, val done: Int = 0, val total: Int = 0)

    private val _analysis = MutableStateFlow(AnalysisState())
    val analysis: StateFlow<AnalysisState> = _analysis
    private var analysisJob: Job? = null

    /** Разобрать всё, что ещё не разобрано, прямо сейчас (с прогрессом). */
    fun analyzeNow() {
        if (analysisJob?.isActive == true) return
        analysisJob = viewModelScope.launch {
            FeatureStore.ensureLoaded(app)
            val todo = allTracks.value.filter { it.id !in FeatureStore.features.value }
            _analysis.value = AnalysisState(true, 0, todo.size)
            todo.forEachIndexed { i, t ->
                if (!isActive) return@launch
                val f = FeatureExtractor.analyze(app, t.uri) ?: AnalysisWorker.FAILED
                FeatureStore.put(t.id, f)
                _analysis.value = AnalysisState(true, i + 1, todo.size)
                if (i % 20 == 19) FeatureStore.save(app)
            }
            FeatureStore.save(app)
            _analysis.value = AnalysisState(false, todo.size, todo.size)
        }
    }

    fun stopAnalysis() {
        analysisJob?.cancel()
        _analysis.value = _analysis.value.copy(running = false)
        viewModelScope.launch { FeatureStore.save(app) }
    }

    fun resetAnalysis() {
        stopAnalysis()
        viewModelScope.launch { FeatureStore.clear(app) }
    }

    fun moodTracks(mood: Mood): List<Track> {
        val m = moods.value
        return tracks.value.filter { m[it.id] == mood }.shuffled()
    }

    // ---------- Тексты песен ----------

    val lyricsStore = LyricsStore(app)
    val lyricsIndex: StateFlow<Map<Long, String>> = lyricsStore.index
    private val lyricsVersion = MutableStateFlow(0)

    private val _lyrics = MutableStateFlow<Lyrics?>(null)
    /** Текст текущего трека (или null, если не нашёлся). */
    val lyrics: StateFlow<Lyrics?> = _lyrics
    private val _lyricsLoading = MutableStateFlow(false)
    val lyricsLoading: StateFlow<Boolean> = _lyricsLoading

    fun saveLyrics(track: Track, text: String) {
        viewModelScope.launch {
            lyricsStore.saveUser(track.id, text)
            lyricsVersion.value = lyricsVersion.value + 1
        }
    }

    /** Текст из выбранного файла .lrc или .txt. */
    fun importLyricsFile(track: Track, uri: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { app.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
            }
            if (text.isNullOrBlank()) {
                _messages.tryEmit("Не получилось прочитать файл")
            } else {
                saveLyrics(track, text.removePrefix("\uFEFF"))
                _messages.tryEmit("Текст добавлен")
            }
        }
    }

    fun setLyricsFolder(uri: Uri) {
        lyricsStore.persistFolderPermission(uri)
        updateSettings { it.copy(lyricsFolder = uri.toString()) }
        lyricsStore.rescanFolder()
        lyricsVersion.value = lyricsVersion.value + 1
    }

    fun clearLyricsFolder() {
        updateSettings { it.copy(lyricsFolder = "") }
        lyricsVersion.value = lyricsVersion.value + 1
    }

    fun seekToMs(ms: Long) {
        val c = controller ?: return
        c.seekTo(ms.coerceAtLeast(0))
        _position.value = Position(ms, c.duration.coerceAtLeast(0L))
    }

    private val _customCovers = MutableStateFlow<Set<Long>>(emptySet())
    val customCovers: StateFlow<Set<Long>> = _customCovers

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading

    private val _player = MutableStateFlow(PlayerUi())
    val player: StateFlow<PlayerUi> = _player

    private val _position = MutableStateFlow(Position())
    val position: StateFlow<Position> = _position

    /** 2.2: к трекам медиатеки всегда подклеены известные треки Яндекс Музыки (очередь, история, поиск по id). */
    @Volatile private var byId: Map<String, Track> = emptyMap()
        set(v) {
            val ym = com.glow.player.data.Yandex.knownTracks()
            field = if (ym.isEmpty()) v else HashMap(v).apply { putAll(ym) }
        }

    /** Короткие сообщения для пользователя (показываются внизу экрана). */
    private val _messages = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: kotlinx.coroutines.flow.SharedFlow<String> = _messages

    // 1.0: состояние, которое нужно уже в init.
    private val positions = PositionStore(app)
    val bookmarks: StateFlow<Map<Long, List<Long>>> = positions.bookmarks
    private val longTrackMs = 20 * 60_000L
    private var pendingSearch: String? = null
    val alarmRinging: StateFlow<Boolean> = AlarmState.ringing
    private val known = com.glow.player.data.KnownTracks(app)
    private val _missing = MutableStateFlow<List<com.glow.player.data.MissingTrack>>(emptyList())
    /** Пропавшие треки: на них ссылаются плейлисты, история, оценки, а файла уже нет. */
    val missing: StateFlow<List<com.glow.player.data.MissingTrack>> = _missing

    private val themeStore = com.glow.player.data.ThemeStore(app)
    val customThemes: StateFlow<List<com.glow.player.data.CustomTheme>> = themeStore.themes
    private val playlistLooks = com.glow.player.data.PlaylistLooks(app)
    val playlistColors: StateFlow<Map<String, Int>> = playlistLooks.colors
    val playlistCovers: StateFlow<Map<String, Long>> = playlistLooks.covers
    private val smartStore = com.glow.player.data.SmartStore(app)
    val customSmarts: StateFlow<List<com.glow.player.data.CustomSmart>> = smartStore.lists

    fun saveSmart(s: com.glow.player.data.CustomSmart) { viewModelScope.launch { smartStore.put(s) } }
    fun deleteSmart(id: String) { viewModelScope.launch { smartStore.delete(id) } }

    // ---------- Glow X: «Моменты» ----------

    private val momentStore = com.glow.player.data.MomentStore(app)
    val moments: StateFlow<List<com.glow.player.data.Moment>> = momentStore.list
    private val _momentOn = MutableStateFlow<String?>(null)
    /** Какой момент сейчас повторяется. */
    val momentOn: StateFlow<String?> = _momentOn
    private var momentJob: Job? = null

    fun saveMoment(track: Track, span: com.glow.player.data.LoopSpan) {
        if (moments.value.any { it.same(track.id, span) }) { _messages.tryEmit("Этот момент уже сохранён"); return }
        val part = com.glow.player.data.SongMaps.current.value?.takeIf { it.first == track.id }?.second
            ?.partAt(((span.from + span.to) / 2000).toFloat())?.kind?.title ?: "Момент"
        momentStore.add(
            com.glow.player.data.Moment(
                java.util.UUID.randomUUID().toString(), track.id, track.title, track.artist, span.from, span.to,
                "$part · ${com.glow.player.ui.formatTime(span.from.toLong())}", System.currentTimeMillis(),
            ),
        )
        _messages.tryEmit("Сохранено в «Моменты»")
    }

    fun renameMoment(id: String, name: String) { if (name.isNotBlank()) momentStore.rename(id, name.trim()) }
    fun deleteMoment(id: String) {
        if (_momentOn.value == id) stopMoment()
        momentStore.delete(id)
    }

    /** Включить песню с этого места; [loop] — и повторять отрезок, пока не остановят. */
    fun playMoment(m: com.glow.player.data.Moment, loop: Boolean) {
        stopMoment()
        val c = controller ?: return
        val key = m.trackId.toString()
        val track = byId[key]
        if (track == null && c.currentMediaItem?.mediaId != key) { _messages.tryEmit("Этой песни сейчас нет на телефоне"); return }
        if (loop && cast.state.value != null) { _messages.tryEmit("Моменты повторяются только на самом телефоне"); return }
        val at = m.from.toLong()
        if (c.currentMediaItem?.mediaId == key) c.seekTo(at)
        else {
            val i = (0 until c.mediaItemCount).firstOrNull { c.getMediaItemAt(it).mediaId == key }
            if (i != null) c.seekTo(i, at)
            else if (c.mediaItemCount == 0) { play(listOf(track!!), 0); c.seekTo(at) }
            else {
                val next = c.currentMediaItemIndex + 1
                if (c.shuffleModeEnabled && next == c.mediaItemCount) GlowShuffleOrder.insertAfter = next to 1
                c.addMediaItem(next, item(track!!))
                c.seekTo(next, at)
            }
        }
        wake(c)
        c.play()
        if (!loop) return
        _momentOn.value = m.id
        momentJob = viewModelScope.launch {
            try {
                val hand = com.glow.player.playback.Hand
                val ab = com.glow.player.playback.AbLoop
                val started = kotlinx.coroutines.withTimeoutOrNull(6000) { while (c.currentMediaItem?.mediaId != key || !c.isPlaying) delay(30); true } == true
                if (!started) return@launch
                val span = com.glow.player.data.LoopSpan(m.from, m.to)
                var byHand = hand.touch() == null
                if (byHand) {
                    hand.loop(span)
                    byHand = kotlinx.coroutines.withTimeoutOrNull(3200) { while (!hand.active) delay(30); true } == true
                }
                if (!byHand) {
                    hand.release()
                    // Повтор плеера короче полсекунды не бывает: берём несколько кругов подряд.
                    val rounds = kotlin.math.ceil(ab.MIN_MS / m.lengthMs).coerceAtLeast(1.0)
                    ab.set(at, (m.from + m.lengthMs * rounds).toLong())
                }
                while (c.currentMediaItem?.mediaId == key && c.playWhenReady &&
                    (if (byHand) hand.state.value.mode == com.glow.player.playback.HandMode.LOOP else ab.state.value.on)
                ) delay(150)
                if (!byHand) ab.clear()
            } finally {
                if (_momentOn.value == m.id) _momentOn.value = null
            }
        }
    }

    fun stopMoment() {
        val on = _momentOn.value != null
        momentJob?.cancel()
        momentJob = null
        _momentOn.value = null
        if (!on) return
        com.glow.player.playback.Hand.release()
        com.glow.player.playback.AbLoop.clear()
    }

    fun runSmart(s: com.glow.player.data.CustomSmart): List<Track> {
        val h = history.value
        val counts = store.playCounts()
        val last = HashMap<Long, Long>()
        h.forEach { e -> if ((last[e.trackId] ?: 0) < e.at) last[e.trackId] = e.at }
        val ctx = com.glow.player.data.SmartContext(counts, ratings.value, store.skips.value, settings.value.favorites, last)
        return com.glow.player.data.SmartEngine.run(s, tracks.value, ctx)
    }

    private val ratingStore = com.glow.player.data.RatingStore(app)
    val ratings: StateFlow<Map<Long, Int>> = ratingStore.ratings

    private val profiles = AppearanceProfiles(app)
    val profileNames: StateFlow<List<String>> = profiles.names

    /** Закреплённые в начале очереди (mediaId). */
    private val pinned = LinkedHashSet<String>()

    private val _removed = MutableStateFlow<RemovedItem?>(null)
    val removed: StateFlow<RemovedItem?> = _removed

    /** Прошлая очередь (до последнего «включить список»), чтобы её можно было вернуть. */
    private data class QueueSnapshot(
        val ids: List<String>, val index: Int, val position: Long,
        val radio: Boolean, val closed: Boolean, val source: List<Track>?, val wave: YmWave?,
    )

    private fun snapshot(c: MediaController) = QueueSnapshot(
        (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId },
        c.currentMediaItemIndex, c.currentPosition, radio, closedQueue, closedSource, ymWave,
    )

    private var previousQueue: QueueSnapshot? = null
    private val _hasPreviousQueue = MutableStateFlow(false)
    val hasPreviousQueue: StateFlow<Boolean> = _hasPreviousQueue

    private var mediaObserver: android.database.ContentObserver? = null
    private var rescanJob: Job? = null
    private var controller: MediaController? = null
    private var restored = false

    // Учёт прослушивания текущего трека.
    private var listenedForCurrent = 0L
    private var countedCurrent = false
    private var pendingListening = 0L
    private var currentMediaId: Long? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            // Список «Далее» пересобираем, только когда очередь или порядок реально поменялись.
            sync(
                events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                ),
            )
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // 2.2: «Моя волна» узнаёт, что дослушали, а что пропустили.
            ymTrackChanged(mediaItem?.mediaId, listenedForCurrent)
            // Перелистнул сам в первые 30 секунд — считаем пропуском.
            val prev = currentMediaId
            if (prev != null && reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK &&
                !countedCurrent && listenedForCurrent in 1L..29_999L
            ) store.recordSkip(prev)
            currentMediaId = mediaItem?.mediaId?.toLongOrNull()
            controller?.let { resumeLongTrack(it) }
            listenedForCurrent = 0L
            countedCurrent = false
            mediaItem?.mediaId?.let { pinned.remove(it) }
            maybeExtendQueue()
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) flowEngine.event(com.glow.player.flow.FlowTrigger.TRACK_CHANGE)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) flowEngine.event(com.glow.player.flow.FlowTrigger.PLAY_START)
            if (!isPlaying) flushListening()
        }
    }

    init {
        ListenLog.uiAlive = true
        viewModelScope.launch {
            store.load()
            // Что прослушано, пока интерфейс был закрыт, а музыка играла.
            val pending = withContext(Dispatchers.IO) { ListenLog.take(app) }
            store.mergeHistory(pending.plays.map { (id, at) -> PlayEvent(id, at) })
            store.mergeListening(pending.listening)
        }
        // 2.3.2: таймер сна живёт в службе — здесь только показываем.
        viewModelScope.launch {
            SleepTimer.state.collect { t ->
                _player.update { it.copy(sleepAt = t.at, sleepLabel = if (t.tracksLeft > 0) sleepLabelFor(t.tracksLeft) else null) }
            }
        }
        viewModelScope.launch { PlaybackMessages.flow.collect { _messages.tryEmit(it) } }
        // Будильник собрал свою очередь — прошлые радио, волна и плейлист к ней не относятся.
        viewModelScope.launch {
            alarmRinging.collect { on ->
                if (on) {
                    pinned.clear()
                    radio = false
                    ymWave = null
                    _ymWaveOn.value = false
                    closedQueue = false
                    closedSource = null
                    _playlistQueue.value = false
                }
            }
        }
        viewModelScope.launch { positions.load() }
        // Виджет плейлистов обновляется вместе с плейлистами.
        viewModelScope.launch {
            // Первое значение — просто загрузка с диска, виджет и так актуален: не дёргаем его при запуске.
            store.playlists.drop(1).collect { runCatching { com.glow.player.widget.PlaylistsWidget.refresh(app) } }
        }
        viewModelScope.launch { profiles.load() }
        viewModelScope.launch { ratingStore.load() }
        viewModelScope.launch { smartStore.load() }
        viewModelScope.launch { momentStore.load() }
        viewModelScope.launch { themeStore.load() }
        // Проверка обновлений раз в 3 дня, если указан репозиторий (в фоне, после запуска).
        viewModelScope.launch {
            delay(8000)
            val l = settings.value.look
            if (l.updateRepo.isNotBlank() && System.currentTimeMillis() - l.lastUpdateCheck > 3 * 86_400_000L) checkUpdates(false)
        }
        viewModelScope.launch { playlistLooks.load() }
        viewModelScope.launch { FeatureStore.ensureLoaded(app) }
        // Индекс текстов нужен только для поиска — грузим, когда приложение уже открылось.
        viewModelScope.launch { delay(2500); lyricsStore.loadIndex() }
        // Текст текущего трека: ищем при смене трека, встроенного текста, папки или после правки.
        viewModelScope.launch {
            combine(
                player.map { it.current }.distinctUntilChanged(),
                com.glow.player.playback.LyricsBus.embedded,
                settings.map { it.lyricsFolder }.distinctUntilChanged(),
                lyricsVersion,
            ) { track, emb, folder, _ -> Triple(track, emb, folder) }
                .collectLatest { (track, emb, folder) ->
                    lyricsStore.setFolder(folder)
                    if (track == null) {
                        _lyrics.value = null
                        return@collectLatest
                    }
                    _lyricsLoading.value = true
                    val embedded = emb?.takeIf { it.mediaId == track.id.toString() }?.text
                    _lyrics.value = runCatching { lyricsStore.find(track, embedded) }.getOrNull()
                    _translation.value = withContext(Dispatchers.IO) {
                        runCatching { translationFile(track.id).takeIf { it.exists() }?.readLines() }.getOrNull()
                    }
                    _lyricsLoading.value = false
                    // Встроенный текст плеер сообщает чуть позже — autoLyrics ждёт, и новое значение отменит поиск.
                    if (_lyrics.value == null) autoLyrics(track)
                }
        }
        // Автообновление: скачал или удалил трек — медиатека обновится сама.
        mediaObserver = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                // Пока файлы копируются, MediaStore шлёт десятки уведомлений — ждём, когда всё утихнет.
                rescanJob?.cancel()
                rescanJob = viewModelScope.launch {
                    delay(4000)
                    reloadQuietly()
                }
            }
        }
        runCatching {
            app.contentResolver.registerContentObserver(
                android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, mediaObserver!!,
            )
        }
        viewModelScope.launch {
            settings.map { it.backgroundAnalysis }.distinctUntilChanged().collect { on ->
                if (on) AnalysisWorker.schedule(app) else AnalysisWorker.cancel(app)
            }
        }
        viewModelScope.launch {
            _customCovers.value = withContext(Dispatchers.IO) { loadCustomCoverIds() }
            com.glow.player.data.Artwork.primeCustom(_customCovers.value)
        }
        viewModelScope.launch {
            tracks.collect { list -> com.glow.player.data.Artwork.setLibrary(list) }
        }
        viewModelScope.launch {
            val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
            val c = MediaController.Builder(app, token).buildAsync().await()
            controller = c
            c.addListener(listener)
            c.currentMediaItem?.mediaId?.let { id ->
                currentMediaId = id.toLongOrNull()
                if (id == ListenLog.mediaId) {
                    listenedForCurrent = ListenLog.listened
                    countedCurrent = ListenLog.counted
                }
            }
            sync()
            restoreIfNeeded()
            settingsRepo.settings.first().let { st ->
                if (st.speed != 1f || st.pitch != 1f) c.playbackParameters = PlaybackParameters(st.speed, st.pitch)
            }
            pendingSearch?.let {
                pendingSearch = null
                playFromSearch(it)
            }
        }
        viewModelScope.launch {
            var tick = 0
            while (isActive) {
                delay(TICK_MS)
                val c = controller ?: continue
                if (c.isPlaying) {
                    // Glow X: пока песня в руках, показываем место под пальцем, а не место замолчавшего плеера.
                    _position.value = Position(com.glow.player.playback.Hand.positionMs?.toLong() ?: c.currentPosition, c.duration.coerceAtLeast(0L))
                    trackListening(c)
                    if (tick % 5 == 0) rememberLongPosition(c)
                    if (++tick % 25 == 0) {
                        flushListening()
                        viewModelScope.launch { positions.flushResume() }
                    }
                }
            }
        }
    }

    // ---------- Медиатека ----------

    fun loadLibrary(force: Boolean = false) {
        if (_loading.value) return
        if (!force && allTracks.value.isNotEmpty()) return
        viewModelScope.launch {
            _loading.value = true
            // Чтение медиатеки, CUE и теги — в фоне; главный поток получает готовое.
            val (raw, list, map) = withContext(Dispatchers.Default) {
                // 2.2: треки Яндекса из очереди должны быть известны до восстановления очереди.
                com.glow.player.data.Yandex.init(app)
                val raw = runCatching { repo.loadTracks() }.getOrDefault(emptyList())
                val list = withCue(raw)
                val tags = store.tags.value
                Triple(raw, list, list.map { t -> tags[t.id]?.applyTo(t) ?: t }.associateBy { it.id.toString() })
            }
            byId = map
            allTracks.value = list
            _loading.value = false
            sync()
            restoreIfNeeded()
            withContext(Dispatchers.Default) { checkMissing(raw, announce = true) }
        }
    }

    // ---------- CUE ----------

    private var cueSheets: List<com.glow.player.data.Cue.Sheet>? = null
    private var extraTracks: List<Track>? = null

    private suspend fun withCue(raw: List<Track>): List<Track> {
        val folder = settings.value.cueFolder.ifBlank { settingsRepo.settings.first().cueFolder }
        // 2.4: концерты, разложенные по главам, — тоже отрезки одного файла.
        val concerts = com.glow.player.data.Concerts.tracks(app)
        if (folder.isBlank()) return raw + concerts
        val sheets = cueSheets ?: com.glow.player.data.Cue.scan(app, Uri.parse(folder)).also { cueSheets = it }
        return com.glow.player.data.Cue.expand(raw, sheets) + concerts
    }

    // ---------- 2.4: видео — клип к треку, концерт альбомом, видео с ПК ----------

    private val _videos = MutableStateFlow<List<com.glow.player.playback.VideoItem>>(emptyList())
    /** Видео телефона (пусто, пока нет доступа). */
    val videos: StateFlow<List<com.glow.player.playback.VideoItem>> = _videos

    fun refreshVideos(): kotlinx.coroutines.Job {
        val permission = if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_VIDEO else android.Manifest.permission.READ_EXTERNAL_STORAGE
        if (app.checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED) return kotlinx.coroutines.Job().apply { complete() }
        return viewModelScope.launch { _videos.value = com.glow.player.data.VideoLibrary.load(app) }
    }

    fun clipFor(track: Track): com.glow.player.playback.VideoItem? =
        com.glow.player.data.VideoClips.find(track.title, track.artist, _videos.value)

    /** Клип вместо песни: с того же места, а после него песня продолжится. */
    fun openClip(track: Track): Boolean {
        val clip = clipFor(track) ?: return false
        val c = controller
        val same = c?.currentMediaItem?.mediaId == track.id.toString()
        // Полсекунды запаса: столько песня ещё играет, пока открывается видео.
        val start = if (same && c != null) c.currentPosition + (if (c.isPlaying) 500 else 0) else 0L
        com.glow.player.playback.VideoEngine.open(app, clip, startMs = start, clip = same)
        return true
    }

    fun saveConcert(v: com.glow.player.playback.VideoItem, chapters: List<com.glow.player.data.Chapter>) {
        viewModelScope.launch {
            // Плеер знает длину точнее медиатеки.
            val length = com.glow.player.playback.VideoEngine.state.value.durationMs.takeIf { it > 0 } ?: v.durationMs
            val concert = com.glow.player.data.Concerts.of(v.copy(durationMs = length), chapters)
            withContext(Dispatchers.IO) { com.glow.player.data.Concerts.put(app, concert) }
            val ids = com.glow.player.data.Concerts.tracksOf(concert).map { it.id }
            com.glow.player.data.VideoLibrary.coverUri(app, v)?.let { cover ->
                if (CustomCovers.set(app, ids, cover)) _customCovers.update { it + ids }
            }
            _messages.tryEmit("Концерт сохранён альбомом: ${concert.chapters.size} песен")
            reloadQuietly()
        }
    }

    fun removeConcert(videoId: Long) {
        viewModelScope.launch {
            val ids = com.glow.player.data.Concerts.list.value.firstOrNull { it.videoId == videoId }?.let(com.glow.player.data.Concerts::tracksOf)?.map { it.id }.orEmpty()
            withContext(Dispatchers.IO) { com.glow.player.data.Concerts.remove(app, videoId) }
            CustomCovers.clear(app, ids)
            _customCovers.update { it - ids.toSet() }
            _messages.tryEmit("Альбом концерта убран, видео осталось")
            reloadQuietly()
        }
    }

    private val _pcVideos = MutableStateFlow<List<com.glow.player.net.PcVideo>>(emptyList())
    val pcVideos: StateFlow<List<com.glow.player.net.PcVideo>> = _pcVideos

    private val _pcHandoff = MutableStateFlow<com.glow.player.net.PcVideo?>(null)
    /** На ПК нажали «Продолжить на телефоне». */
    val pcHandoff: StateFlow<com.glow.player.net.PcVideo?> = _pcHandoff

    /** Загрузка видео с ПК: id и доля. */
    private val _pcVideoJob = MutableStateFlow<Pair<String, Float>?>(null)
    val pcVideoJob: StateFlow<Pair<String, Float>?> = _pcVideoJob
    @Volatile private var pcVideoAlive = false

    fun refreshPcVideos(announce: Boolean = false) {
        if (glowSync.peer.value == null) return
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { glowSync.pcVideos() }.getOrNull() } ?: return@launch
            _pcVideos.value = list
            val hand = list.filter { it.handoff > glowSync.seenHandoff }.maxByOrNull { it.handoff }
            _pcHandoff.value = hand
            if (announce && hand != null) _messages.tryEmit("С ПК: досмотреть «${hand.title}»")
        }
    }

    fun dismissHandoff() {
        _pcHandoff.value?.let { glowSync.seenHandoff = it.handoff }
        _pcHandoff.value = null
    }

    /** То же видео уже лежит на телефоне: то же имя и размер. */
    fun videoOnPhone(v: com.glow.player.net.PcVideo): com.glow.player.playback.VideoItem? =
        _videos.value.firstOrNull { it.name.equals(v.name, true) && (v.size == 0L || it.sizeBytes == v.size) }

    /** Открыть видео с ПК с того места, где остановились; если его нет на телефоне — сначала скачать. */
    fun openPcVideo(v: com.glow.player.net.PcVideo, onReady: () -> Unit) {
        videoOnPhone(v)?.let { local ->
            dismissHandoff()
            com.glow.player.playback.VideoEngine.open(app, local, startMs = v.posMs)
            onReady()
            return
        }
        if (_pcVideoJob.value != null) { _messages.tryEmit("Уже качается другое видео"); return }
        pcVideoAlive = true
        _pcVideoJob.value = v.id to 0f
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    glowSync.fetchVideo(v, { pcVideoAlive }) { n ->
                        val part = if (v.size > 0) n.toFloat() / v.size else 0f
                        if (part - (_pcVideoJob.value?.second ?: 0f) >= 0.01f) _pcVideoJob.value = v.id to part
                    }
                }
            }
            _pcVideoJob.value = null
            val uri = r.getOrNull()
            if (uri == null) {
                _messages.tryEmit(if (!pcVideoAlive) "Загрузка видео отменена" else r.exceptionOrNull()?.message ?: "Не получилось скачать видео")
                return@launch
            }
            dismissHandoff()
            val item = com.glow.player.playback.VideoItem(
                id = android.content.ContentUris.parseId(uri), uri = uri, title = v.title, durationMs = v.durationMs,
                sizeBytes = v.size, folder = "Glow", name = v.name,
            )
            com.glow.player.playback.VideoEngine.setSavedPosition(app, item.id, v.posMs)
            refreshVideos()
            _messages.tryEmit("«${v.title}» на телефоне — открой в разделе «Видео»")
        }
    }

    fun cancelPcVideo() { pcVideoAlive = false }

    /** «Продолжить на ПК»: ПК запомнит место, если такое видео у него есть. */
    fun continueOnPc(v: com.glow.player.playback.VideoItem, posMs: Long) {
        if (glowSync.peer.value == null) { _messages.tryEmit("Сначала соедини телефон с ПК: Настройки → Синхронизация"); return }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { glowSync.sendVideoPos(v.name, v.sizeBytes, posMs) } }
            _messages.tryEmit(
                r.fold(
                    { ok -> if (ok) "ПК продолжит с ${com.glow.player.ui.formatTime(posMs)}" else "На ПК нет такого видео" },
                    { it.message ?: "ПК не отвечает" },
                ),
            )
        }
    }

    private fun videoClosed(v: com.glow.player.playback.VideoItem, posMs: Long, clip: Boolean, playing: Boolean) {
        if (clip) controller?.let { c ->
            if (c.duration <= 0 || posMs < c.duration - 1_000) c.seekTo(posMs) else c.seekToNextMediaItem()
            if (playing) c.play()
        }
        // Место просмотра — на ПК, если там есть это видео. Молча: сеть могла пропасть.
        if (_pcVideos.value.any { it.name.equals(v.name, true) && (it.size == 0L || it.size == v.sizeBytes) }) {
            viewModelScope.launch(Dispatchers.IO) { runCatching { glowSync.sendVideoPos(v.name, v.sizeBytes, posMs) } }
        }
    }

    /** 2.5: настройки прочитаны и решено, что показывать как новое (до этого тур не предлагаем). */
    val tipsReady = MutableStateFlow(false)

    /** Glow только что установили, а не обновили. */
    val freshInstall: Boolean by lazy {
        runCatching { app.packageManager.getPackageInfo(app.packageName, 0).let { it.firstInstallTime == it.lastUpdateTime } }.getOrDefault(false)
    }

    init {
        viewModelScope.launch {
            if (settingsRepo.settings.first().look.newSeen == null) {
                // Новичку новое — всё: отмечать «новое» незачем.
                val seen = if (freshInstall) com.glow.player.ui.WhatsNew.items.map { it.id }.toSet() else emptySet()
                settingsRepo.update { it.copy(look = it.look.copy(newSeen = it.look.newSeen ?: seen)) }
            }
            tipsReady.value = true
        }
        com.glow.player.playback.VideoEngine.onClosed = ::videoClosed
        com.glow.player.playback.VideoEngine.onFlow = { flowEngine.event(it) }
        refreshVideos()
    }

    // ---------- 2.4: тема с ПК ----------

    private val _pcTheme = MutableStateFlow<com.glow.player.data.CustomTheme?>(null)
    /** ПК прислал новую тему — спросить, применить ли. */
    val pcTheme: StateFlow<com.glow.player.data.CustomTheme?> = _pcTheme
    private var pcThemeId = ""

    private suspend fun checkPcTheme() {
        val text = withContext(Dispatchers.IO) { glowSync.pcTheme() } ?: return
        // id меняется при каждом сохранении на ПК: об одной и той же теме второй раз не спрашиваем.
        val id = runCatching { org.json.JSONObject(text).optString("id") }.getOrNull().orEmpty()
        if (id.isBlank() || id == glowSync.seenTheme) return
        val t = com.glow.player.data.CustomTheme.parse(text) ?: return
        pcThemeId = id
        // Свой постоянный id: новая тема с ПК заменяет прошлую, а не копится в списке.
        _pcTheme.value = t.copy(id = "pc")
    }

    fun answerPcTheme(apply: Boolean) {
        val t = _pcTheme.value ?: return
        _pcTheme.value = null
        glowSync.seenTheme = pcThemeId
        saveTheme(t, apply)
        _messages.tryEmit(if (apply) "Тема «${t.name}» применена" else "Тема «${t.name}» лежит в «Своих темах»")
    }

    /** ПК сообщил, что у него есть новое, — забираем сразу, а не через 15 минут. */
    private fun pcReady(kind: String) {
        viewModelScope.launch {
            when (kind) {
                "theme" -> checkPcTheme()
                "flow" -> withContext(Dispatchers.IO) { glowSync.pcFlow() }?.let { applyPcFlow(it); _messages.tryEmit("Схемы Glow Flow с ПК обновлены") }
                "video" -> refreshPcVideos(announce = true)
            }
        }
    }

    fun setCueFolder(uri: Uri) {
        runCatching { app.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        updateSettings { it.copy(cueFolder = uri.toString()) }
        cueSheets = null
        extraTracks = null
        viewModelScope.launch {
            val sheets = com.glow.player.data.Cue.scan(app, uri)
            cueSheets = sheets
            _messages.tryEmit(if (sheets.isEmpty()) "В папке нет файлов .cue" else "Найдено CUE: ${sheets.size} — обновляю медиатеку")
            kotlinx.coroutines.delay(300)
            loadLibrary(force = true)
        }
    }

    fun clearCueFolder() {
        updateSettings { it.copy(cueFolder = "") }
        cueSheets = emptyList()
        extraTracks = emptyList()
        viewModelScope.launch { kotlinx.coroutines.delay(300); cueSheets = null; extraTracks = null; loadLibrary(force = true) }
    }

    @Volatile private var reloading = false

    private data class ReloadResult(val raw: List<Track>, val list: List<Track>, val before: Int, val byId: Map<String, Track>)

    private suspend fun reloadQuietly() {
        if (reloading || _loading.value) return
        reloading = true
        try {
            // Вся тяжёлая работа — в фоне, главный поток только получает готовый результат.
            val result = withContext(Dispatchers.Default) {
                val raw = runCatching { repo.loadTracks() }.getOrNull() ?: return@withContext null
                val list = withCue(raw)
                val old = allTracks.value
                if (list == old) return@withContext null
                val tags = store.tags.value
                val map = list.map { t -> tags[t.id]?.applyTo(t) ?: t }.associateBy { it.id.toString() }
                ReloadResult(raw, list, old.size, map)
            } ?: return
            val (raw, list, before, map) = result
            byId = map
            allTracks.value = list
            val diff = list.size - before
            if (diff > 0) _messages.tryEmit("Новых треков: $diff")
            sync()
            withContext(Dispatchers.Default) { checkMissing(raw, announce = true) }
        } finally {
            reloading = false
        }
    }

    fun setFolderExcluded(path: String, excluded: Boolean) = updateSettings {
        it.copy(excludedFolders = if (excluded) it.excludedFolders + path else it.excludedFolders - path)
    }

    fun tracksByIds(ids: List<Long>): List<Track> = ids.mapNotNull { byId[it.toString()] }

    fun smartTracks(kind: SmartKind): List<Track> {
        val list = tracks.value
        val counts = playCounts.value
        val now = System.currentTimeMillis()
        val month = 30L * 24 * 60 * 60 * 1000
        return when (kind) {
            SmartKind.DAILY -> dailyPicks().map { it.track }
            SmartKind.RECENT -> list.filter { now - it.dateAdded * 1000 < month }.sortedByDescending { it.dateAdded }
            SmartKind.TOP -> list.filter { (counts[it.id] ?: 0) > 0 }.sortedByDescending { counts[it.id] ?: 0 }.take(100)
            SmartKind.NEVER -> list.filter { (counts[it.id] ?: 0) == 0 }
            SmartKind.TOP_RATED -> list.filter { (ratings.value[it.id] ?: 0) >= 4 }
                .sortedWith(compareByDescending<Track> { ratings.value[it.id] ?: 0 }.thenByDescending { counts[it.id] ?: 0 })
            SmartKind.UNRATED -> list.filter { (ratings.value[it.id] ?: 0) == 0 }.sortedByDescending { counts[it.id] ?: 0 }
            SmartKind.UNLISTED -> {
                val listed = store.playlists.value.flatMap { it.trackIds }.toHashSet()
                list.filter { it.id !in listed }
            }
            SmartKind.FORGOTTEN -> {
                val last = HashMap<Long, Long>()
                history.value.forEach { e -> if ((last[e.trackId] ?: 0L) < e.at) last[e.trackId] = e.at }
                list.filter { t ->
                    val c = counts[t.id] ?: 0
                    val l = last[t.id] ?: return@filter false
                    c >= 2 && now - l > month
                }.sortedByDescending { counts[it.id] ?: 0 }
            }
        }
    }

    /** 2.5: подборка дня. Составленная сегодня хранится до завтра: новые прослушивания и оценки её не меняют. */
    fun dailyPicks(): List<com.glow.player.data.DailyPicks.Pick> = synchronized(dailyLock) {
        val list = tracks.value
        val plays = history.value
        if (list.isEmpty()) return emptyList()
        val prefs = app.getSharedPreferences("daily", 0)
        val day = java.util.Calendar.getInstance().let { "${it.get(java.util.Calendar.YEAR)}-${it.get(java.util.Calendar.DAY_OF_YEAR)}" }
        val fresh by lazy {
            com.glow.player.data.DailyPicks.of(list, plays, store.skips.value, settings.value.favorites, ratings.value)
        }
        // Пока история не прочитана, решать рано.
        if (plays.isEmpty()) return fresh
        if (prefs.getString("day", "") == day) {
            val last = HashMap<Long, Long>()
            plays.forEach { e -> if ((last[e.trackId] ?: 0L) < e.at) last[e.trackId] = e.at }
            val now = System.currentTimeMillis()
            val saved = prefs.getString("ids", "").orEmpty().split(",").mapNotNull { byId[it] }.map { t ->
                com.glow.player.data.DailyPicks.Pick(t, last[t.id]?.let { ((now - it) / 86_400_000L).toInt() } ?: -1)
            }
            if (saved.isNotEmpty()) return saved
        }
        prefs.edit().putString("day", day).putString("ids", fresh.joinToString(",") { it.track.id.toString() }).apply()
        fresh
    }
    private val dailyLock = Any()

    /** 2.5: «Умный микс» — порядок по темпу и напору. [first] ставится первым. */
    private fun tempoOrder(list: List<Track>, first: Track? = null): List<Track> {
        val feats = features.value
        val recent = recentlyHeard()
        val all = if (first != null) listOf(first) + list else list
        return com.glow.player.data.SmartMix.order(
            all.size, if (first != null) 0 else -1,
            { i -> feats[all[i].id].let { f -> com.glow.player.data.SmartMix.Song(f?.bpm ?: 0f, f?.energy ?: 0f, all[i].artist) } },
            late = { i -> all[i].id in recent },
        ).map { all[it] }.let { if (first != null) it.drop(1) else it }
    }

    /** Что звучало за последние часы («Не повторять трек», иначе 6 часов). */
    private fun recentlyHeard(): Set<Long> {
        val hours = settings.value.noRepeatHours.takeIf { it > 0 } ?: 6
        val since = System.currentTimeMillis() - hours * 3_600_000L
        return history.value.asSequence().filter { it.at >= since }.map { it.trackId }.toHashSet()
    }

    // ---------- Управление ----------

    private fun item(track: Track): MediaItem =
        track.toMediaItem(if (track.id in _customCovers.value) CustomCovers.uriOrNull(app, track.id) else null)

    fun play(list: List<Track>, startIndex: Int) = playQueue(list, startIndex, closed = false)

    /** Плейлист: в очереди только его треки. */
    fun playPlaylistTracks(list: List<Track>, startIndex: Int) = playQueue(list, startIndex, closed = true)

    fun shufflePlaylistTracks(list: List<Track>) = shuffleQueue(list, closed = true)

    private fun playQueue(list: List<Track>, startIndex: Int, closed: Boolean) {
        val c = controller ?: return
        if (list.isEmpty()) return
        if (c.mediaItemCount > 0) {
            previousQueue = snapshot(c)
            _hasPreviousQueue.value = true
        }
        pinned.clear()
        radio = false
        ymWave = null
        _ymWaveOn.value = false
        closedQueue = closed
        closedSource = if (closed) list else null
        _playlistQueue.value = closed
        c.setMediaItems(list.map(::item), startIndex.coerceIn(0, list.lastIndex), 0L)
        c.prepare()
        c.play()
    }

    fun shuffleAll(list: List<Track>) = shuffleQueue(list, closed = false)

    private fun shuffleQueue(list: List<Track>, closed: Boolean) {
        val c = controller ?: return
        if (list.isEmpty()) return
        if (settings.value.look.tempoMix && features.value.isNotEmpty()) {
            c.shuffleModeEnabled = false
            playQueue(tempoOrder(list), 0, closed)
        } else if (settings.value.smartShuffle) {
            // Свой порядок: чередуем исполнителей, недавно звучавшее — в конец.
            c.shuffleModeEnabled = false
            playQueue(smartOrder(list), 0, closed)
        } else {
            c.shuffleModeEnabled = true
            playQueue(list, list.indices.random(), closed)
        }
    }

    /** Умное перемешивание: без двух одинаковых исполнителей подряд, свежее вперёд. */
    fun smartOrder(list: List<Track>): List<Track> {
        val recent = recentlyHeard()
        val fresh = list.filter { it.id !in recent }.shuffled().toMutableList()
        val stale = list.filter { it.id in recent }.shuffled().toMutableList()
        val out = ArrayList<Track>(list.size)
        fun take(pool: MutableList<Track>) {
            while (pool.isNotEmpty()) {
                val last = out.lastOrNull()?.artist
                val prev = out.getOrNull(out.size - 2)?.artist
                val i = pool.indexOfFirst { it.artist != last && it.artist != prev }.takeIf { it >= 0 }
                    ?: pool.indexOfFirst { it.artist != last }.takeIf { it >= 0 }
                    ?: 0
                out += pool.removeAt(i)
            }
        }
        take(fresh)
        take(stale)
        return out
    }

    fun playNext(tracks: List<Track>) = playNext(tracks, if (tracks.size == 1) "Сыграет следующим" else "Сыграют следующими: ${tracks.size}")

    /** Обложку бросили вверх: песня прозвучит ещё раз. Раньше этот свайп открывал очередь — первые разы напоминаем. */
    fun playAgainNext(t: Track) {
        val prefs = app.getSharedPreferences("hand", 0)
        val told = prefs.getInt("queue_moved", 0)
        if (told < 3) prefs.edit().putInt("queue_moved", told + 1).apply()
        playNext(listOf(t), if (told < 3) "Сыграет ещё раз следующим. Очередь теперь — свайп вверх под обложкой" else "Сыграет ещё раз следующим")
    }

    private fun playNext(tracks: List<Track>, say: String) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        if (c.mediaItemCount == 0) return play(tracks, 0)
        // Ставим сразу после закреплённых треков.
        val at = lastPinned(c) + 1
        if (c.shuffleModeEnabled && at == c.mediaItemCount) GlowShuffleOrder.insertAfter = at to tracks.size
        c.addMediaItems(at, tracks.map(::item))
        _messages.tryEmit(say)
    }

    /** Номер последнего закреплённого сразу за текущим (или самого текущего) — в том порядке, в котором играет. */
    private fun lastPinned(c: MediaController): Int {
        val tl = c.currentTimeline
        var last = c.currentMediaItemIndex
        while (true) {
            val next = if (tl.isEmpty) C.INDEX_UNSET else tl.getNextWindowIndex(last, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
            if (next == C.INDEX_UNSET || c.getMediaItemAt(next).mediaId !in pinned) return last
            last = next
        }
    }

    /** Вся очередь в том порядке, в котором играет (номера в плеере). */
    private fun playOrder(c: MediaController): List<Int> {
        val tl = c.currentTimeline
        if (tl.isEmpty) return emptyList()
        val out = ArrayList<Int>(tl.windowCount)
        var i = tl.getFirstWindowIndex(c.shuffleModeEnabled)
        while (i != C.INDEX_UNSET && out.size < tl.windowCount) {
            out += i
            i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
        }
        return out
    }

    /** При перемешивании двигаем трек внутри перемешанного порядка: сам режим не выключаем. */
    private fun moveInShuffle(c: MediaController, index: Int, after: Int) {
        val order = playOrder(c).toMutableList()
        if (index == after || !order.remove(index)) return
        order.add(order.indexOf(after) + 1, index)
        ServiceBridge.shuffleOrder?.invoke(order.toIntArray())
    }

    // ---------- Очередь: закрепление, возврат, история ----------

    /** Закрепить трек из «Далее»: он встаёт первым после текущего и остаётся впереди. */
    fun togglePin(entry: QueueEntry) {
        val c = controller ?: return
        val id = entry.track.id.toString()
        if (id in pinned) {
            pinned.remove(id)
        } else if (c.shuffleModeEnabled) {
            moveInShuffle(c, entry.index, lastPinned(c))
            pinned += id
        } else {
            val target = lastPinned(c) + 1
            val from = entry.index
            if (from != target) c.moveMediaItem(from, if (from < target) target - 1 else target)
            pinned += id
        }
        sync()
    }

    fun undoRemove() {
        val c = controller ?: return
        val r = _removed.value ?: return
        c.addMediaItem(r.index.coerceAtMost(c.mediaItemCount), item(r.track))
        _removed.value = null
    }

    fun restorePreviousQueue() {
        val c = controller ?: return
        val snap = previousQueue ?: return
        val list = snap.ids.mapNotNull { byId[it] }
        if (list.isEmpty()) return
        previousQueue = snapshot(c).takeIf { it.ids.isNotEmpty() }
        _hasPreviousQueue.value = previousQueue != null
        pinned.clear()
        radio = snap.radio
        closedQueue = snap.closed
        closedSource = snap.source
        _playlistQueue.value = snap.closed && snap.source != null
        ymWave = snap.wave
        _ymWaveOn.value = snap.wave != null
        val (idx, pos) = ResumeStore.place(ResumeStore.Saved(snap.ids, snap.index, snap.position, false, 0, snap.closed)) { it in byId }
        c.setMediaItems(list.map(::item), idx, pos)
        c.prepare()
        c.play()
    }

    /** Недавно игравшие треки (без повторов), свежие сверху. */
    fun recentlyPlayed(limit: Int = 30): List<Track> {
        val seen = HashSet<Long>()
        val out = ArrayList<Track>()
        for (e in history.value.asReversed()) {
            if (!seen.add(e.trackId)) continue
            byId[e.trackId.toString()]?.let { out += it }
            if (out.size >= limit) break
        }
        return out
    }

    fun addToQueue(tracks: List<Track>) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        if (c.mediaItemCount == 0) return play(tracks, 0)
        c.addMediaItems(tracks.map(::item))
        _messages.tryEmit(if (tracks.size == 1) "Добавлено в конец очереди" else "Добавлено в конец очереди: ${tracks.size}")
    }

    /** 1.13: аудиоредактор — остановить музыку на время предпросмотра. */
    fun pauseForEditor() { controller?.pause() }

    /** 1.13: правка сохранена — перечитать медиатеку. */
    fun editorSaved(path: String) {
        _messages.tryEmit("Сохранено: $path")
        reloadSoon()
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekTo(0L)
            c.play()
        }
    }

    fun next() {
        val c = controller ?: return
        c.seekToNext()
        wake(c)
    }

    fun previous() {
        val c = controller ?: return
        c.seekToPrevious()
        wake(c)
    }

    /** После ошибки плеер стоит: без подготовки он не откроет и следующий трек. */
    private fun wake(c: MediaController) {
        if (c.playbackState == Player.STATE_IDLE && c.mediaItemCount > 0) c.prepare()
    }

    fun seekTo(fraction: Float) {
        val c = controller ?: return
        val dur = c.duration.takeIf { it > 0 } ?: return
        val ms = (dur * fraction).toLong()
        c.seekTo(ms)
        _position.value = Position(ms, dur)
    }

    fun toggleShuffle() {
        controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun playQueueItem(index: Int) {
        val c = controller ?: return
        c.seekTo(index, 0L)
        wake(c)
        c.play()
    }

    fun removeFromQueue(index: Int) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount) return
        val track = trackOf(c.getMediaItemAt(index))
        pinned.remove(track.id.toString())
        c.removeMediaItem(index)
        val r = RemovedItem(index, track, System.currentTimeMillis())
        _removed.value = r
        viewModelScope.launch {
            delay(6000)
            if (_removed.value == r) _removed.value = null
        }
    }

    /** Убрать из очереди все треки с этими id (после удаления файлов). */
    private fun dropFromQueue(ids: Set<Long>) {
        val c = controller ?: return
        for (i in c.mediaItemCount - 1 downTo 0) {
            val id = runCatching { trackOf(c.getMediaItemAt(i)).id }.getOrNull() ?: continue
            if (id in ids) { pinned.remove(id.toString()); c.removeMediaItem(i) }
        }
    }

    /** Переставить трек в очереди: from/to — позиции в списке «Далее». */
    fun moveInUpNext(from: Int, to: Int) {
        val c = controller ?: return
        val entries = _player.value.upNext
        if (from !in entries.indices || to !in entries.indices || from == to) return
        if (c.shuffleModeEnabled) {
            // Вниз — встаёт за тем, на чьё место перетащили; вверх — перед ним, то есть за его предыдущим.
            val after = if (from < to) entries[to].index else entries.getOrNull(to - 1)?.index ?: c.currentMediaItemIndex
            moveInShuffle(c, entries[from].index, after)
            return
        }
        c.moveMediaItem(entries[from].index, entries[to].index)
    }

    fun clearUpNext() {
        val c = controller ?: return
        val idx = c.currentMediaItemIndex
        val count = c.mediaItemCount
        if (idx + 1 < count) c.removeMediaItems(idx + 1, count)
        if (idx > 0) c.removeMediaItems(0, idx)
    }

    // ---------- Плейлисты ----------

    fun createPlaylist(name: String, tracks: List<Track> = emptyList()): Playlist = store.create(name, tracks.map { it.id })
    fun renamePlaylist(id: String, name: String) = store.rename(id, name)
    fun deletePlaylist(id: String) = store.delete(id)
    fun addToPlaylist(id: String, tracks: List<Track>) = store.addTracks(id, tracks.map { it.id })
    fun removeFromPlaylist(id: String, position: Int) = store.removeAt(id, position)
    fun movePlaylistItem(id: String, from: Int, to: Int) = store.move(id, from, to)

    // ---------- Свои обложки ----------

    fun setCustomCover(tracks: List<Track>, image: Uri) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            val ok = runCatching { CustomCovers.set(app, tracks.map { it.id }, image) }.getOrDefault(false)
            if (ok) {
                _customCovers.update { it + tracks.map { t -> t.id } }
                refreshQueueArtwork(tracks.map { it.id }.toSet())
            }
        }
    }

    // ---------- 1.5: кастомизация ----------

    fun playlistCoverFile(id: String) = playlistLooks.coverFile(id)

    fun updateLook(transform: (com.glow.player.data.Look) -> com.glow.player.data.Look) {
        val before = settings.value.look
        updateSettings { it.copy(look = transform(it.look)) }
        val after = transform(before)
        // Виджет и уведомление перечитывают вид сами — подтолкнём их.
        if (after.widgetAlpha != before.widgetAlpha || after.widgetTint != before.widgetTint || after.widgetRadius != before.widgetRadius) {
            viewModelScope.launch { delay(400); runCatching { com.glow.player.widget.GlowWidget.refresh(app) } }
        }
    }

    fun saveTheme(t: com.glow.player.data.CustomTheme, apply: Boolean = true) {
        viewModelScope.launch {
            themeStore.put(t)
            if (apply) updateSettings { t.applyTo(it) }
        }
    }

    fun deleteTheme(id: String) {
        viewModelScope.launch {
            themeStore.delete(id)
            if (settings.value.look.themeId == id) updateLook { it.copy(themeId = "") }
        }
    }

    fun applyTheme(id: String) {
        val t = customThemes.value.firstOrNull { it.id == id } ?: return
        updateSettings { t.applyTo(it) }
    }

    /** Тема из кода «GLOW1:…» или JSON (буфер обмена). */
    fun importThemeCode(text: String): Boolean {
        val t = com.glow.player.data.CustomTheme.parse(text) ?: run { _messages.tryEmit("Это не код темы Glow"); return false }
        saveTheme(t)
        val newer = com.glow.player.data.CustomTheme.formatOf(text) > com.glow.player.data.CustomTheme.FORMAT
        _messages.tryEmit(if (newer) "Тема из новой версии Glow: часть настроек могла не перенестись" else "Тема «${t.name}» добавлена")
        return true
    }

    fun exportTheme(t: com.glow.player.data.CustomTheme, uri: Uri) {
        viewModelScope.launch {
            _messages.tryEmit(if (writeText(uri, t.toJson().toString(1))) "Тема сохранена в файл" else "Не получилось записать файл")
        }
    }

    // ---------- 1.10: пресеты плеера ----------

    fun applyPlayerPreset(p: com.glow.player.data.PlayerPreset) {
        updateLook { p.applyTo(it) }
        _messages.tryEmit("Пресет «${p.name}» применён")
    }

    fun savePlayerPreset(name: String) {
        val n = name.trim().take(40).ifBlank { "Мой пресет" }
        updateLook { l -> l.copy(presets = l.presets.filterNot { it.name == n } + com.glow.player.data.PlayerPreset.of(n, l)) }
        _messages.tryEmit("Пресет «$n» сохранён")
    }

    fun deletePlayerPreset(name: String) {
        updateLook { l -> l.copy(presets = l.presets.filterNot { it.name == name }) }
    }

    fun exportPlayerPreset(p: com.glow.player.data.PlayerPreset, uri: Uri) {
        viewModelScope.launch {
            _messages.tryEmit(if (writeText(uri, p.toJson().toString(1))) "Пресет сохранён в файл" else "Не получилось записать файл")
        }
    }

    /** Импорт .glowplayer: пресет добавляется в список «Мои» и сразу применяется. */
    fun importPlayerPreset(uri: Uri) {
        viewModelScope.launch {
            val text = readText(uri)
            val p = text?.let { com.glow.player.data.PlayerPreset.parse(it) }
            if (p == null) { _messages.tryEmit("Это не пресет плеера Glow"); return@launch }
            val newer = runCatching { org.json.JSONObject(text).optInt("v", 1) }.getOrDefault(1) > com.glow.player.data.PlayerPreset.VERSION
            updateLook { l -> p.applyTo(l).copy(presets = l.presets.filterNot { it.name == p.name } + p) }
            _messages.tryEmit(if (newer) "Пресет из новой версии Glow: часть настроек могла не перенестись" else "Пресет «${p.name}» добавлен и применён")
        }
    }

    fun importThemeFile(uri: Uri) {
        viewModelScope.launch { readText(uri)?.let { importThemeCode(it) } ?: _messages.tryEmit("Не получилось прочитать файл") }
    }

    /** Палитра из картинки: тёмный фон, поверхности, текст и акцент — из самых заметных цветов. */
    suspend fun themeFromImage(uri: Uri, base: com.glow.player.data.CustomTheme): com.glow.player.data.CustomTheme? {
        val bmp = withContext(Dispatchers.IO) { decodeScaled(uri, 400) } ?: return null
        val p = com.glow.player.data.Palettes.of(bmp, -System.nanoTime())
        val dark = androidx.core.graphics.ColorUtils.blendARGB(p.darkMuted, 0xFF000000.toInt(), 0.55f)
        val surface = androidx.core.graphics.ColorUtils.blendARGB(p.darkMuted, p.muted, 0.35f)
        val text = androidx.core.graphics.ColorUtils.blendARGB(0xFFFFFFFF.toInt(), p.lightVibrant, 0.15f)
        val muted = androidx.core.graphics.ColorUtils.blendARGB(0xFFBFBFBF.toInt(), p.muted, 0.4f)
        val line = androidx.core.graphics.ColorUtils.setAlphaComponent(p.lightVibrant, 0x40)
        return base.copy(bg = dark, surface = surface, text = text, muted = muted, accent = p.vibrant, line = line, light = false)
    }

    /** Читает картинку, уменьшая до maxSide и учитывая поворот. */
    private fun decodeScaled(uri: Uri, maxSide: Int): android.graphics.Bitmap? = runCatching {
        val cr = app.contentResolver
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bmp = cr.openInputStream(uri)?.use {
            android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return@runCatching null
        val rotation = cr.openInputStream(uri)?.use {
            when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
            }
        } ?: 0f
        if (rotation != 0f) android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, android.graphics.Matrix().apply { postRotate(rotation) }, true) else bmp
    }.getOrNull()

    private suspend fun saveImage(uri: Uri, file: java.io.File, maxSide: Int): Boolean = withContext(Dispatchers.IO) {
        val bmp = decodeScaled(uri, maxSide) ?: return@withContext false
        runCatching { file.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) } }.isSuccess
    }

    fun setPlayerBackground(uri: Uri) {
        viewModelScope.launch {
            val f = java.io.File(app.filesDir, "player_background.jpg")
            if (saveImage(uri, f, 1600)) updateLook { it.copy(playerBg = com.glow.player.data.PlayerBg.IMAGE) }.also { playerBgVersion.value = System.currentTimeMillis() }
            else _messages.tryEmit("Не получилось открыть картинку")
        }
    }

    /** Меняется, когда картинка фона плеера перезаписана. */
    val playerBgVersion = MutableStateFlow(0L)
    val playerBgFile: java.io.File get() = java.io.File(app.filesDir, "player_background.jpg")

    fun setPlaylistCover(id: String, uri: Uri) {
        viewModelScope.launch {
            if (saveImage(uri, playlistLooks.coverFile(id), 800)) playlistLooks.coverChanged(id, true)
            else _messages.tryEmit("Не получилось открыть картинку")
        }
    }

    fun clearPlaylistCover(id: String) {
        viewModelScope.launch(Dispatchers.IO) { playlistLooks.coverFile(id).delete(); playlistLooks.coverChanged(id, false) }
    }

    fun setPlaylistColor(id: String, color: Int?) { viewModelScope.launch { playlistLooks.setColor(id, color) } }

    // ---------- Свой фон ----------

    /** Копирует картинку в папку приложения, уменьшив до ~1600 px: фон не зависит от галереи и не тормозит. */
    fun setCustomBackground(uri: Uri) {
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    val cr = app.contentResolver
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    cr.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
                    val bmp = cr.openInputStream(uri)?.use {
                        android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                    } ?: return@runCatching null
                    // Учитываем поворот из EXIF (фото с телефона).
                    val rotation = cr.openInputStream(uri)?.use {
                        when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                            6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
                        }
                    } ?: 0f
                    val out = if (rotation != 0f) {
                        android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, android.graphics.Matrix().apply { postRotate(rotation) }, true)
                    } else bmp
                    val file = java.io.File(app.filesDir, "background.jpg")
                    file.outputStream().use { out.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                    file.absolutePath
                }.getOrNull()
            }
            if (path == null) { _messages.tryEmit("Не получилось открыть картинку"); return@launch }
            // Метка времени в конце — чтобы новая картинка с тем же именем точно перечиталась.
            updateSettings { it.copy(customBg = "$path#${System.currentTimeMillis()}") }
        }
    }

    fun clearCustomBackground() {
        updateSettings { it.copy(customBg = "") }
        viewModelScope.launch(Dispatchers.IO) { runCatching { java.io.File(app.filesDir, "background.jpg").delete() } }
    }

    // ---------- Звонок и «Поделиться» ----------

    fun shareTrack(track: Track) {
        val send = android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType(track.mime.ifBlank { "audio/*" })
            .putExtra(android.content.Intent.EXTRA_STREAM, track.uri)
            .putExtra(android.content.Intent.EXTRA_TITLE, "${track.artist} — ${track.title}")
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching {
            app.startActivity(
                android.content.Intent.createChooser(send, track.title)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION),
            )
        }.onFailure { _messages.tryEmit("Не получилось поделиться") }
    }

    fun setAsSound(track: Track, type: Int) {
        if (!android.provider.Settings.System.canWrite(app)) {
            _messages.tryEmit("Разреши Glow менять системные настройки и нажми ещё раз")
            runCatching {
                app.startActivity(
                    android.content.Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS)
                        .setData(Uri.parse("package:" + app.packageName))
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            return
        }
        val ok = runCatching { android.media.RingtoneManager.setActualDefaultRingtoneUri(app, type, track.uri) }.isSuccess
        val what = when (type) {
            android.media.RingtoneManager.TYPE_NOTIFICATION -> "Звук уведомлений"
            android.media.RingtoneManager.TYPE_ALARM -> "Звук будильника"
            else -> "Мелодия звонка"
        }
        _messages.tryEmit(if (ok) "$what: «${track.title}»" else "Android не дал поменять звук")
    }

    // ---------- Онлайн по запросу (LRCLIB, Cover Art Archive) ----------

    private val _onlineBusy = MutableStateFlow(false)
    val onlineBusy: StateFlow<Boolean> = _onlineBusy

    /** Базы, где сейчас можно искать текст. Яндекс — только со входом и подпиской: без неё он текст не отдаёт. */
    fun lyricsBases(): List<com.glow.player.data.LyricsBase> {
        val look = settings.value.look
        return com.glow.player.data.LyricsBase.entries.filter {
            it.id !in look.lyricsOff && (it != com.glow.player.data.LyricsBase.YANDEX || (look.ymOn && com.glow.player.data.Yandex.hasLyrics))
        }
    }

    fun takeLyrics(track: Track, hit: com.glow.player.data.LyricsHit) {
        saveLyrics(track, hit.text)
        _messages.tryEmit((if (hit.synced) "Текст с таймингом сохранён" else "Текст сохранён") + " · " + hit.base.title)
    }

    private val lyricsMisses by lazy { app.getSharedPreferences("glow_lyrics_miss", android.content.Context.MODE_PRIVATE) }

    /** «Искать текст сам»: у играющего трека текста нет — спросить базы и сохранить найденное. */
    private suspend fun autoLyrics(track: Track) {
        val s = settings.value
        if (!s.onlineFeatures || !s.look.lyricsAuto || lyricsStore.hasUser(track.id)) return
        val key = track.id.toString()
        // «Не нашлось» помним неделю, а если какая-то база не ответила — час.
        if (System.currentTimeMillis() < lyricsMisses.getLong(key, 0L)) return
        // Треки пролистывают быстро — спрашиваем, когда остановились на одном.
        delay(2_000)
        val bases = lyricsBases()
        if (bases.isEmpty()) return
        _lyricsLoading.value = true
        try {
            val r = com.glow.player.data.LyricsSearch.find(originalTrack(track), bases)
            val hit = r.hit
            if (hit != null) saveLyrics(track, hit.text)
            else lyricsMisses.edit().putLong(key, System.currentTimeMillis() + if (r.failed) 3_600_000L else 7 * 86_400_000L).apply()
        } finally {
            _lyricsLoading.value = false
        }
    }

    fun fetchCoverOnline(track: Track) {
        if (_onlineBusy.value) return
        viewModelScope.launch {
            _onlineBusy.value = true
            _messages.tryEmit("Ищу обложку…")
            val file = com.glow.player.data.Online.cover(app.cacheDir, originalTrack(track), settings.value.look.moreSources)
            _onlineBusy.value = false
            if (file == null) { _messages.tryEmit("Обложка не нашлась"); return@launch }
            // Обложку ставим на весь альбом.
            val targets = albumTracks(track).ifEmpty { listOf(track) }
            setCustomCover(targets, Uri.fromFile(file))
            _messages.tryEmit("Обложка сохранена")
        }
    }

    fun clearCustomCover(tracks: List<Track>) {
        viewModelScope.launch {
            CustomCovers.clear(app, tracks.map { it.id })
            _customCovers.update { it - tracks.map { t -> t.id }.toSet() }
            refreshQueueArtwork(tracks.map { it.id }.toSet())
        }
    }

    /** Сохранить свои теги. Пустое поле = вернуть значение из файла. */
    fun editTags(track: Track, title: String, artist: String, album: String, genre: String) {
        val original = allTracks.value.firstOrNull { it.id == track.id } ?: track
        fun pick(v: String, orig: String) = v.trim().takeIf { it.isNotEmpty() && it != orig }
        val edit = TagEdit(pick(title, original.title), pick(artist, original.artist), pick(album, original.album), pick(genre, original.genre))
        val finalEdit = if (edit == TagEdit()) null else edit
        store.setTags(track.id, finalEdit)
        byId = byId + (track.id.toString() to (finalEdit?.applyTo(original) ?: original))
        refreshQueueArtwork(setOf(track.id))
    }

    // ---------- Запись тегов в файл ----------

    /** Запрос разрешения Android на изменение/удаление файлов (показывает системный диалог). */
    val writeRequests = kotlinx.coroutines.flow.MutableSharedFlow<android.content.IntentSender>(extraBufferCapacity = 1)
    /** Что сделать после ответа на системный диалог. */
    private var pendingAction: (suspend (Boolean) -> Unit)? = null

    fun writeTagsToFile(track: Track, fields: com.glow.player.data.TagWriter.Fields) = writeTags(listOf(track), fields, batch = false, cover = null)

    /**
     * Запись тегов (и обложки) сразу в несколько файлов. В пакетном режиме меняются только заполненные поля.
     * Android спрашивает разрешение один раз на все файлы.
     */
    fun writeTags(list: List<Track>, fields: com.glow.player.data.TagWriter.Fields, batch: Boolean, cover: Uri?) {
        val targets = list.filterNot { it.isCue }.map { originalTrack(it) }
        if (targets.isEmpty()) { _messages.tryEmit("Треки из CUE — теги хранятся в файле .cue"); return }
        viewModelScope.launch {
            _messages.tryEmit(if (targets.size > 1) "Готовлю ${targets.size} файлов…" else "Готовлю файл…")
            val coverFile = cover?.let { u ->
                withContext(Dispatchers.IO) {
                    val bmp = decodeScaled(u, 1000) ?: return@withContext null
                    java.io.File(app.cacheDir, "tagcover.jpg").also { f -> f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) } }
                }
            }
            val prepared = ArrayList<Pair<Track, java.io.File>>()
            var failed = 0
            targets.forEachIndexed { i, t ->
                com.glow.player.data.TagWriter.prepare(app, t, fields, batch, coverFile, slot = i)
                    .onSuccess { prepared += t to it }
                    .onFailure { failed++; com.glow.player.data.Diag.log("tags", "${t.fileName}: ${it.message}") }
            }
            if (prepared.isEmpty()) { _messages.tryEmit("Эти форматы не получилось изменить"); return@launch }
            val written = HashSet<Long>()
            val commit: suspend (Boolean) -> Unit = { granted ->
                if (!granted) _messages.tryEmit("Файлы не изменены")
                else {
                    prepared.filter { it.first.id !in written }.forEach { (t, f) ->
                        runCatching { com.glow.player.data.TagWriter.commit(app, t.uri, f) }
                            .onSuccess {
                                written += t.id
                                store.setTags(t.id, null)
                                runCatching { app.contentResolver.notifyChange(t.uri, null) }
                            }
                            .onFailure {
                                // Android 10 спрашивает о каждом файле отдельно — отдаём вопрос дальше.
                                if (needsConsent(it)) throw it
                                com.glow.player.data.Diag.log("tags", "запись ${t.fileName}: ${it.message}")
                            }
                    }
                    val ok = written.size
                    if (coverFile != null) com.glow.player.data.Artwork.invalidate(prepared.map { it.first.id })
                    _messages.tryEmit(
                        if (prepared.size == 1 && ok == 1) "Теги записаны в файл"
                        else "Записано файлов: $ok из ${targets.size}" + if (failed > 0) " · не поддерживается: $failed" else "",
                    )
                    kotlinx.coroutines.delay(1500)
                    loadLibrary(force = true)
                }
            }
            requestFileAccess(prepared.map { it.first.uri }, write = true, commit)
        }
    }

    /** Спрашивает у Android разрешение на файлы и выполняет [action]. */
    private suspend fun requestFileAccess(uris: List<Uri>, write: Boolean, action: suspend (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT >= 30) {
            pendingAction = action
            val req = if (write) MediaStore.createWriteRequest(app.contentResolver, uris) else MediaStore.createDeleteRequest(app.contentResolver, uris)
            writeRequests.tryEmit(req.intentSender)
        } else {
            runFileAction(action, true)
        }
    }

    /** Android 10: доступ к чужому файлу спрашивают отдельно для каждого файла. */
    private fun needsConsent(e: Throwable) = Build.VERSION.SDK_INT == 29 && e is android.app.RecoverableSecurityException

    private suspend fun runFileAction(action: suspend (Boolean) -> Unit, granted: Boolean) {
        try {
            action(granted)
        } catch (e: SecurityException) {
            if (needsConsent(e) && Build.VERSION.SDK_INT >= 29) {
                pendingAction = action
                writeRequests.tryEmit((e as android.app.RecoverableSecurityException).userAction.actionIntent.intentSender)
            } else _messages.tryEmit("Android не дал изменить файл")
        }
    }

    /** Вызывается после системного диалога разрешения. */
    fun onWritePermission(granted: Boolean) {
        val a = pendingAction ?: return
        pendingAction = null
        viewModelScope.launch { runCatching { runFileAction(a, granted) }.onFailure { _messages.tryEmit("Не получилось изменить файлы") } }
    }

    fun resetTags(track: Track) {
        store.setTags(track.id, null)
        byId = byId + (track.id.toString() to originalTrack(track))
        refreshQueueArtwork(setOf(track.id))
    }

    fun originalTrack(track: Track): Track = allTracks.value.firstOrNull { it.id == track.id } ?: track

    fun albumTracks(track: Track): List<Track> =
        if (track.albumId == 0L) listOf(track)
        else tracks.value.filter { it.albumId == track.albumId }.sortedWith(compareBy({ it.trackNumber }, { it.title }))

    /** Обновляем обложку в шторке и на экране блокировки, не прерывая музыку. */
    private fun refreshQueueArtwork(ids: Set<Long>) {
        val c = controller ?: return
        for (i in 0 until c.mediaItemCount) {
            val track = byId[c.getMediaItemAt(i).mediaId] ?: continue
            if (track.id in ids) c.replaceMediaItem(i, item(track))
        }
    }

    private suspend fun loadCustomCoverIds(): Set<Long> = withContext(Dispatchers.IO) {
        File(app.filesDir, "covers").list()
            ?.mapNotNull { it.removeSuffix(".jpg").toLongOrNull() }
            ?.toSet()
            ?: emptySet()
    }

    // ---------- Таймер сна ----------

    /** Таймер по времени: последние 30 секунд музыка плавно затихает. Считает и останавливает служба. */
    fun setSleepTimer(minutes: Int?) = SleepTimer.minutes(minutes)

    /** Остановиться в конце текущего трека или через N треков. */
    fun setSleepAfterTracks(count: Int) = SleepTimer.afterTracks(count)

    private fun sleepLabelFor(left: Int) = if (left <= 1) "до конца трека" else "ещё ${tracksWordShort(left)}"
    private fun tracksWordShort(n: Int): String {
        val m10 = n % 10
        val m100 = n % 100
        return "$n " + when {
            m10 == 1 && m100 != 11 -> "трек"
            m10 in 2..4 && m100 !in 12..14 -> "трека"
            else -> "треков"
        }
    }

    // ---------- Настройки ----------

    // ---------- M3U и синхронизация с ПК ----------

    private suspend fun readText(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching { app.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
    }

    private suspend fun writeText(uri: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null }.getOrDefault(false)
    }

    /** Плейлист (или очередь, если id = null) в файл .m3u8. */
    fun exportM3u(playlistId: String?, uri: Uri) {
        viewModelScope.launch {
            val byId = tracks.value.associateBy { it.id }
            val p = playlists.value.firstOrNull { it.id == playlistId }
            val list = p?.trackIds?.mapNotNull { byId[it] } ?: queueTracks()
            val ok = writeText(uri, com.glow.player.data.M3u.export(list, p?.name ?: "Очередь"))
            _messages.tryEmit(if (ok) "Плейлист сохранён · ${list.size}" else "Не получилось записать файл")
        }
    }

    fun importM3u(uri: Uri) {
        viewModelScope.launch {
            val text = readText(uri) ?: run { _messages.tryEmit("Не получилось прочитать файл"); return@launch }
            val (title, entries) = com.glow.player.data.M3u.parse(text)
            val matcher = com.glow.player.data.TrackMatcher(tracks.value)
            val ids = entries.mapNotNull { e -> matcher.find(e.title, e.artist, e.durationMs, e.path)?.id }
            if (ids.isEmpty()) { _messages.tryEmit("В медиатеке не нашлось треков из плейлиста"); return@launch }
            val fileName = androidx.documentfile.provider.DocumentFile.fromSingleUri(app, uri)?.name?.substringBeforeLast('.')
            val name = title ?: fileName ?: "Импорт"
            store.mergePlaylist(name, ids)
            val miss = entries.size - ids.size
            _messages.tryEmit("«$name»: ${ids.size} треков" + if (miss > 0) " · не найдено $miss" else "")
        }
    }

    fun exportSync(uri: Uri) {
        viewModelScope.launch {
            val json = withContext(Dispatchers.Default) {
                com.glow.player.data.SyncFile.export(tracks.value, playlists.value, settings.value.favorites, ratings.value, history.value)
            }
            _messages.tryEmit(if (writeText(uri, json)) "Файл синхронизации сохранён" else "Не получилось записать файл")
        }
    }

    fun importSync(uri: Uri) {
        viewModelScope.launch {
            val text = readText(uri) ?: run { _messages.tryEmit("Не получилось прочитать файл"); return@launch }
            _messages.tryEmit(applySync(text))
        }
    }

    /** Слияние данных из файла синхронизации (из файла или по Wi-Fi от ПК). Возвращает итог для показа. */
    suspend fun applySync(text: String): String {
        val r = withContext(Dispatchers.Default) {
            runCatching { com.glow.player.data.SyncFile.parse(text, tracks.value) }.getOrNull()
        } ?: return "Это не файл синхронизации Glow"
        store.ready()
        ratingStore.ready()
        return withContext(Dispatchers.Main) {
            var created = 0
            r.playlists.forEach { (name, ids) -> if (ids.isNotEmpty() && store.mergePlaylist(name, ids)) created++ }
            if (r.favorites.isNotEmpty()) updateSettings { s -> s.copy(favorites = s.favorites + r.favorites.map { it.toString() }) }
            // Оценку с другого устройства берём, только если здесь трек ещё не оценён.
            r.ratings.forEach { (id, stars) -> if ((ratings.value[id] ?: 0) == 0 && stars > 0) ratingStore.set(id, stars) }
            store.mergeHistory(r.plays)
            "Синхронизировано: плейлистов ${r.playlists.size} (новых $created), избранное ${r.favorites.size}, оценки ${r.ratings.size}"
        }
    }

    private suspend fun syncJson(): String = withContext(Dispatchers.Default) {
        com.glow.player.data.SyncFile.export(tracks.value, playlists.value, settings.value.favorites, ratings.value, history.value)
    }

    // ---------- Перевод текста ----------

    private val _translation = MutableStateFlow<List<String>?>(null)
    /** Перевод текущей песни: строки по порядку, как у текста. */
    val translation: StateFlow<List<String>?> = _translation

    private fun translationFile(id: Long) = java.io.File(java.io.File(app.filesDir, "translations").apply { mkdirs() }, "$id.txt")

    fun saveTranslation(track: Track, text: String) {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) { _messages.tryEmit("В буфере нет текста перевода"); return }
        viewModelScope.launch(Dispatchers.IO) { runCatching { translationFile(track.id).writeText(lines.joinToString("\n")) } }
        _translation.value = lines
        _messages.tryEmit("Перевод добавлен · ${lines.size} строк")
    }

    fun clearTranslation(track: Track) {
        viewModelScope.launch(Dispatchers.IO) { translationFile(track.id).delete() }
        _translation.value = null
    }

    // ---------- Дубликаты ----------

    /** Группы одинаковых треков: название и исполнитель совпадают (с учётом транслита), длительность ±3 с. */
    suspend fun findDuplicates(): List<List<Track>> = withContext(Dispatchers.Default) {
        tracks.value.filter { !it.isCue }
            .groupBy { com.glow.player.data.Fuzzy.norm(it.title) + "|" + com.glow.player.data.Fuzzy.norm(it.artist) }
            .values.filter { it.size > 1 }
            .flatMap { g ->
                val sorted = g.sortedBy { it.durationMs }
                val out = ArrayList<MutableList<Track>>()
                sorted.forEach { t ->
                    val last = out.lastOrNull()
                    if (last != null && kotlin.math.abs(last.last().durationMs - t.durationMs) <= 3000) last += t else out += mutableListOf(t)
                }
                out.filter { it.size > 1 }
            }
            .sortedBy { it.first().artist.lowercase() }
    }

    /** Удалить файлы с телефона (Android спросит подтверждение). Плейлисты и история переедут на оставшуюся копию. */
    fun deleteFiles(all: List<Track>, keepFor: Map<Long, Long> = emptyMap()) {
        // Треки из .cue — куски одного большого файла, их отсюда не удаляем.
        val list = all.filter { !it.isCue }.distinctBy { it.uri }
        if (list.isEmpty()) { if (all.isNotEmpty()) _messages.tryEmit("Треки из .cue так не удаляются"); return }
        viewModelScope.launch {
            requestFileAccess(list.map { it.uri }, write = false) { granted ->
                if (!granted) { _messages.tryEmit("Файлы не удалены"); return@requestFileAccess }
                if (Build.VERSION.SDK_INT < 30) {
                    withContext(Dispatchers.IO) { list.forEach { t -> app.contentResolver.delete(t.uri, null, null) } }
                }
                // Перенос плейлистов, истории и оценок на копию, которая осталась.
                keepFor.forEach { (gone, keep) ->
                    runCatching {
                        store.remap(gone, keep)
                        val stars = maxOf(ratings.value[gone] ?: 0, ratings.value[keep] ?: 0)
                        ratingStore.remove(gone)
                        if (stars > 0) ratingStore.set(keep, stars)
                    }
                }
                if (keepFor.isNotEmpty()) updateSettings { s ->
                    val moved = keepFor.filterKeys { it.toString() in s.favorites }
                    s.copy(favorites = s.favorites - moved.keys.map { it.toString() }.toSet() + moved.values.map { it.toString() })
                }
                // Удалённые насовсем: убрать из очереди, плейлистов, оценок и избранного,
                // чтобы они не всплыли в «Пропавших файлах».
                val gone = list.map { it.id }.toHashSet()
                forgetDeleted(gone, keepFor.keys)
                _messages.tryEmit("Удалено файлов: ${list.size}")
                kotlinx.coroutines.delay(800)
                loadLibrary(force = true)
            }
        }
    }

    /** Удалённые насовсем: убрать из очереди, плейлистов, оценок и избранного, чтобы не всплыли в «Пропавших». */
    private suspend fun forgetDeleted(gone: Set<Long>, moved: Set<Long> = emptySet()) {
        dropFromQueue(gone)
        val forgotten = gone.filter { it !in moved }
        forgotten.forEach { id ->
            runCatching { store.forget(id) }
            runCatching { ratingStore.remove(id) }
            runCatching { known.drop(id) }
        }
        if (forgotten.isNotEmpty()) {
            momentStore.forget(forgotten.toSet())
            val ids = forgotten.map { it.toString() }.toSet()
            updateSettings { s -> s.copy(favorites = s.favorites - ids) }
        }
    }

    // ---------- Обновления с GitHub ----------

    /** Обновление: последняя версия, её APK и записи «что нового» всех версий новее установленной (новые сверху). */
    data class UpdateInfo(val version: String, val notes: String, val page: String, val apk: String?, val entries: List<Pair<String, String>> = emptyList())

    private val _update = MutableStateFlow<UpdateInfo?>(null)
    val update: StateFlow<UpdateInfo?> = _update

    /** Окно «Доступна версия» уже закрывали в этом запуске. */
    private val _updateDismissed = MutableStateFlow(false)
    val updateDismissed: StateFlow<Boolean> = _updateDismissed
    fun dismissUpdate() { _updateDismissed.value = true }
    fun showUpdate() { _updateDismissed.value = false }

    val appVersion: String by lazy { runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "?" }

    /**
     * Проверка выпусков на GitHub. Берём список релизов, а не только последний:
     * если пропущено несколько версий, в окне видно, что нового в каждой.
     * Черновики и пре-релизы пропускаем; релиз без APK тоже показываем (ссылкой на страницу).
     */
    fun checkUpdates(manual: Boolean) {
        val repo = settings.value.look.updateRepo.trim().removePrefix("https://github.com/").trim('/')
        if (repo.count { it == '/' } != 1) { if (manual) _messages.tryEmit("Укажи репозиторий в виде «владелец/репозиторий»"); return }
        viewModelScope.launch {
            var error: String? = null
            val info = withContext(Dispatchers.IO) {
                runCatching {
                    val c = (java.net.URL("https://api.github.com/repos/$repo/releases?per_page=30").openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = 8000; readTimeout = 10000
                        setRequestProperty("Accept", "application/vnd.github+json")
                        setRequestProperty("User-Agent", "Glow/$appVersion")
                    }
                    val code = c.responseCode
                    if (code == 404) { error = "Репозиторий $repo не найден"; return@runCatching null }
                    if (code == 403 || code == 429 || code !in 200..299) {
                        // 1.14: лимит API (60 запросов в час на IP, мобильный NAT и VPN делят его с чужими) —
                        // молча идём запасным путём через страницу релизов, без API.
                        c.disconnect()
                        com.glow.player.data.Diag.log("update", "API $code — запасной путь releases.atom")
                        val fb = runCatching { updateFromAtom(repo) }.onFailure { com.glow.player.data.Diag.log("update", "atom: ${it.message}") }.getOrNull()
                        if (fb == null) error = if (code == 403 || code == 429) "GitHub временно ограничил проверки, попробуй позже" else "GitHub ответил $code"
                        return@runCatching fb
                    }
                    val text = c.inputStream.bufferedReader().use { it.readText() }
                    c.disconnect()
                    val arr = org.json.JSONArray(text)
                    val releases = (0 until arr.length()).map { arr.getJSONObject(it) }
                        .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") }
                        .map { o -> o to o.optString("tag_name").trim().removePrefix("v").removePrefix("V") }
                        .filter { (_, v) -> v.isNotBlank() && v.first().isDigit() }
                        .sortedWith { a, b -> if (newer(a.second, b.second)) -1 else if (newer(b.second, a.second)) 1 else 0 }
                    if (releases.isEmpty()) { error = "В репозитории пока нет выпусков"; return@runCatching null }
                    val (top, version) = releases.first()
                    val assets = top.optJSONArray("assets")
                    val apk = assets?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.firstOrNull { it.optString("name").endsWith(".apk", true) }?.optString("browser_download_url") }
                    val entries = releases.filter { (_, v) -> newer(v, appVersion) }.map { (o, v) -> v to o.optString("body").trim().ifBlank { "Без описания" } }
                    UpdateInfo(version, top.optString("body"), top.optString("html_url"), apk, entries)
                }.onFailure { com.glow.player.data.Diag.log("update", it.message ?: "ошибка") }.getOrNull()
            }
            // Не вышло само (нет сети) — попробуем при следующем запуске, а не через три дня.
            if (info != null || manual) updateLook { it.copy(lastUpdateCheck = System.currentTimeMillis()) }
            when {
                info == null -> if (manual) _messages.tryEmit(error ?: "Не получилось проверить обновления — нет интернета?")
                newer(info.version, appVersion) -> {
                    _update.value = info
                    if (manual) _updateDismissed.value = false
                    _messages.tryEmit("Доступна версия ${info.version}")
                }
                else -> { _update.value = null; if (manual) _messages.tryEmit("У тебя последняя версия ($appVersion)") }
            }
        }
    }

    /**
     * 1.14: запасная проверка без API — лента github.com/<repo>/releases.atom (лимит API на неё не действует).
     * Черновиков в ленте нет. APK — по имени, которое даёт сборка на GitHub: releases/download/<тег>/Glow-X.Y.Z.apk.
     */
    private fun updateFromAtom(repo: String): UpdateInfo? {
        val c = (java.net.URL("https://github.com/$repo/releases.atom").openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 10000
            setRequestProperty("User-Agent", "Glow/$appVersion")
        }
        if (c.responseCode !in 200..299) { c.disconnect(); return null }
        val xml = c.inputStream.bufferedReader().use { it.readText() }
        c.disconnect()
        val releases = Regex("<entry>([\\s\\S]*?)</entry>").findAll(xml).mapNotNull { m ->
            val e = m.groupValues[1]
            val page = Regex("<link[^>]*href=\"([^\"]+)\"").find(e)?.groupValues?.get(1) ?: return@mapNotNull null
            val tag = page.substringAfter("/releases/tag/", "").substringBefore('?').ifBlank { return@mapNotNull null }
            val version = java.net.URLDecoder.decode(tag, "UTF-8").trim().removePrefix("v").removePrefix("V")
            if (version.isBlank() || !version.first().isDigit()) return@mapNotNull null
            val html = Regex("<content[^>]*>([\\s\\S]*?)</content>").find(e)?.groupValues?.get(1).orEmpty()
            Triple(version, page, atomText(html)) to tag
        }.toList().sortedWith { a, b -> if (newer(a.first.first, b.first.first)) -1 else if (newer(b.first.first, a.first.first)) 1 else 0 }
            // 2.4: в ленте не видно, какой выпуск пробный. Это знает адрес /releases/latest: он ведёт на последний обычный.
            .let { all -> latestStable(repo).let { stable -> if (stable == null) all else all.filterNot { newer(it.first.first, stable) } } }
        if (releases.isEmpty()) return null
        val (top, tag) = releases.first()
        val apk = "https://github.com/$repo/releases/download/$tag/Glow-${top.first}.apk"
        val entries = releases.filter { newer(it.first.first, appVersion) }.map { it.first.first to it.first.third.ifBlank { "Без описания" } }
        return UpdateInfo(top.first, top.third, top.second, apk, entries)
    }

    /** Версия последнего обычного (не пробного) выпуска или null, если GitHub не ответил. */
    private fun latestStable(repo: String): String? = runCatching {
        val c = (java.net.URL("https://github.com/$repo/releases/latest").openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 10000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "Glow/$appVersion")
        }
        val to = c.getHeaderField("Location").orEmpty()
        c.disconnect()
        java.net.URLDecoder.decode(to.substringAfter("/releases/tag/", ""), "UTF-8").trim().removePrefix("v").removePrefix("V")
            .takeIf { it.isNotBlank() && it.first().isDigit() }
    }.getOrNull()

    /** Текст из HTML ленты: заголовки → «## », пункты → «- », остальные теги убираются. */
    private fun atomText(escaped: String): String {
        fun unescape(x: String) = x.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
        var h = unescape(escaped)
        h = h.replace(Regex("<h[1-6][^>]*>"), "\n## ").replace(Regex("<li[^>]*>"), "\n- ")
            .replace(Regex("<br\\s*/?>|</p>|</h[1-6]>|</li>"), "\n").replace(Regex("<[^>]+>"), "")
        return unescape(h).lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    private fun newer(remote: String, local: String): Boolean {
        val r = remote.split('.', '-').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val l = local.split('.', '-').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    // 1.14.1: APK качается внутри Glow, затем открывается системный установщик.
    /** null — не качаем; 0..1 — доля; -1 — размер неизвестен. */
    private val _apkProgress = MutableStateFlow<Float?>(null)
    val apkProgress: StateFlow<Float?> = _apkProgress
    /** Скачанный APK, который ждёт установки (например, пока пользователь даёт разрешение). */
    private val _apkReady = MutableStateFlow<java.io.File?>(null)
    val apkReady: StateFlow<java.io.File?> = _apkReady
    private var apkJob: kotlinx.coroutines.Job? = null

    fun downloadUpdate() {
        val u = _update.value ?: return
        _apkReady.value?.takeIf { it.exists() && it.name == "Glow-${u.version}.apk" }?.let { installApk(it); return }
        val url = u.apk ?: run { openUpdate(); return }
        if (apkJob?.isActive == true) return
        apkJob = viewModelScope.launch {
            _apkProgress.value = 0f
            val file = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = java.io.File(app.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                    val out = java.io.File(dir, "Glow-${u.version}.apk")
                    val c = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = 10000; readTimeout = 20000; instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "Glow/$appVersion")
                    }
                    if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
                    val total = c.contentLengthLong
                    var done = 0L
                    var shown = -1
                    c.inputStream.use { inp ->
                        out.outputStream().use { o ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = inp.read(buf)
                                if (n < 0) break
                                o.write(buf, 0, n)
                                done += n
                                if (total > 0) {
                                    val pct = (done * 100 / total).toInt()
                                    if (pct != shown) { shown = pct; _apkProgress.value = pct / 100f }
                                } else _apkProgress.value = -1f
                            }
                        }
                    }
                    c.disconnect()
                    if (total > 0 && done != total) error("оборвалось на $done из $total")
                    out
                }.onFailure { com.glow.player.data.Diag.log("update", "APK: ${it.message}") }.getOrNull()
            }
            _apkProgress.value = null
            if (file == null) {
                _messages.tryEmit("Не получилось скачать обновление — открываю страницу релиза")
                runCatching { app.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(u.page)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                return@launch
            }
            _apkReady.value = file
            installApk(file)
        }
    }

    private fun installApk(file: java.io.File) {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !app.packageManager.canRequestPackageInstalls()) {
            _messages.tryEmit("Разреши Glow устанавливать обновления, вернись и нажми «Установить»")
            runCatching {
                app.startActivity(
                    android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return
        }
        runCatching {
            val uri = androidx.core.content.FileProvider.getUriForFile(app, "${app.packageName}.files", file)
            app.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            com.glow.player.data.Diag.log("update", "установщик: ${it.message}")
            _messages.tryEmit("Не получилось открыть установщик")
        }
    }

    fun openUpdate() {
        val u = _update.value ?: return
        runCatching {
            app.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(u.apk ?: u.page)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    // ---------- Сеть: синхронизация по Wi-Fi и трансляция ----------

    val lanServer: com.glow.player.net.LocalServer by lazy {
        com.glow.player.net.LocalServer(
            app,
            trackById = { id -> byId[id.toString()] ?: allTracks.value.firstOrNull { it.id == id } },
            syncExport = { syncJson() },
            syncImport = { body ->
                val msg = applySync(body)
                _messages.tryEmit("ПК: $msg")
                org.json.JSONObject().put("ok", !msg.startsWith("Это не")).put("message", msg).toString()
            },
        )
    }
    val cast: com.glow.player.cast.CastManager by lazy { com.glow.player.cast.CastManager(app, lanServer) }

    private val _lanSync = MutableStateFlow(false)
    val lanSync: StateFlow<Boolean> = _lanSync

    fun setLanSync(on: Boolean) {
        if (on) {
            if (lanServer.start(advertise = true)) _lanSync.value = true
            else _messages.tryEmit("Не получилось открыть порт — проверь Wi-Fi")
        } else {
            _lanSync.value = false
            if (cast.state.value == null && !_syncOn.value) lanServer.stop()
        }
    }

    // ---------- Синхронизация 2.0: ПК ↔ телефон (протокол API 1) ----------

    val glowSync: com.glow.player.net.GlowSync by lazy {
        com.glow.player.net.GlowSync(
            context = app,
            scope = viewModelScope,
            version = { appVersion },
            port = { lanServer.port },
            localTracks = { tracks.value },
            onReceived = { viewModelScope.launch { reloadSoon() } },
            onDeleted = { ids -> viewModelScope.launch { forgetDeleted(ids); reloadSoon() } },
            askDelete = { list -> viewModelScope.launch { deleteFiles(list) } },
            dataExport = { kotlinx.coroutines.runBlocking { syncDataExport() } },
            dataImport = { body ->
                kotlinx.coroutines.runBlocking {
                    val n = syncDataImport(body)
                    _messages.tryEmit("Данные с ПК: ${n.second}")
                    n.first.toString()
                }
            },
            onPcReady = ::pcReady,
        )
    }

    private val _syncDataBusy = MutableStateFlow(false)
    val syncDataBusy: StateFlow<Boolean> = _syncDataBusy

    private suspend fun syncDataExport(): String = withContext(Dispatchers.Default) {
        com.glow.player.data.SyncData.build(tracks.value, settings.value.favorites, ratings.value, history.value, playlists.value).toString()
    }

    /** Слить документ другого устройства. Ничего не удаляется. Возвращает итог (JSON) и строку для человека. */
    private suspend fun syncDataImport(text: String): Pair<org.json.JSONObject, String> {
        val inc = withContext(Dispatchers.Default) { com.glow.player.data.SyncData.parse(text, tracks.value) }
        store.ready()
        ratingStore.ready()
        return withContext(Dispatchers.Main) {
            val favNow = settings.value.favorites
            val newFav = inc.favorites.map { it.toString() }.filter { it !in favNow }
            if (newFav.isNotEmpty()) updateSettings { s -> s.copy(favorites = s.favorites + newFav) }
            var rated = 0
            inc.ratings.forEach { (id, stars) -> if (stars > (ratings.value[id] ?: 0)) { ratingStore.set(id, stars); rated++ } }
            val before = history.value.size
            store.mergeHistory(inc.history)
            val addedHist = (history.value.size - before).coerceAtLeast(0)
            var plChanged = 0
            var plNew = 0
            inc.playlists.forEach { (name, ids) ->
                if (ids.isEmpty()) return@forEach
                val old = playlists.value.firstOrNull { it.name.equals(name, true) }
                if (store.mergePlaylist(name, ids)) plNew++
                else if (old != null && ids.any { it !in old.trackIds }) plChanged++
            }
            val parts = buildList {
                if (addedHist > 0) add("в историю +$addedHist")
                if (newFav.isNotEmpty()) add("в избранное +${newFav.size}")
                if (rated > 0) add("оценок $rated")
                if (plNew + plChanged > 0) add("плейлистов ${plNew + plChanged}")
            }
            val msg = if (parts.isEmpty()) "нового нет" else parts.joinToString(", ")
            org.json.JSONObject().put("ok", true).put("message", msg).put("matched", inc.matched)
                .put("history", addedHist).put("favorites", newFav.size).put("ratings", rated)
                .put("playlists", plChanged).put("newPlaylists", plNew) to msg
        }
    }

    /** Обмен в обе стороны: забрать данные ПК, слить, отдать свои. */
    fun syncExchangeData() {
        if (_syncDataBusy.value) return
        _syncDataBusy.value = true
        viewModelScope.launch {
            runCatching {
                val remote = withContext(Dispatchers.IO) { glowSync.pcData() }
                val (_, mine) = syncDataImport(remote)
                val doc = syncDataExport()
                val res = withContext(Dispatchers.IO) { glowSync.sendData(doc) }
                applyPcFlow(withContext(Dispatchers.IO) { glowSync.pcFlow() })
                checkPcTheme()
                refreshPcVideos()
                "Телефон: $mine. ПК: ${res.optString("message").ifBlank { "готово" }}"
            }.onSuccess { _messages.tryEmit(it) }
                .onFailure { _messages.tryEmit("Не удалось обменяться данными: ${it.message}") }
            _syncDataBusy.value = false
        }
    }

    private val _syncOn = MutableStateFlow(false)
    /** Сервер открыт для ПК (после первого входа на экран синхронизации). */
    val syncOn: StateFlow<Boolean> = _syncOn

    /** Общий список: ПК + телефон, с пометкой, где лежит каждый трек. */
    val syncItems: StateFlow<List<com.glow.player.data.SyncItem>?> by lazy {
        combine(tracks, glowSync.pcLibrary) { list, pc ->
            if (pc == null) null
            else {
                val phone = list.filter { !it.isCue && it.fileName.isNotBlank() }.map { com.glow.player.data.RTrack.of(it) }
                com.glow.player.data.SyncMatch.merge(pc, phone)
                    .sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.title.lowercase() }))
            }
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    }

    private var reloadJob: Job? = null
    /** Много файлов подряд — перечитываем медиатеку один раз, когда поток утихнет. */
    private fun reloadSoon() {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch { kotlinx.coroutines.delay(2500); loadLibrary(force = true) }
    }

    /** Открыть экран синхронизации: поднять сервер и сообщить ПК свой адрес. */
    fun syncOpen() {
        lanServer.glow = glowSync
        if (!lanServer.start()) { _messages.tryEmit("Не получилось открыть порт — проверь Wi-Fi"); return }
        _syncOn.value = true
        if (glowSync.peer.value != null) viewModelScope.launch { glowSync.connect() }
    }

    /** Закрыть телефон для ПК. */
    fun syncClose() {
        _syncOn.value = false
        lanServer.glow = null
        if (!_lanSync.value && cast.state.value == null) lanServer.stop()
    }

    fun syncRefresh() { viewModelScope.launch { glowSync.connect() } }

    /** Ссылка из QR-кода или вставленная вручную. */
    fun syncPair(link: String): Boolean {
        val p = com.glow.player.net.GlowSync.parseLink(link)
        if (p == null) { _messages.tryEmit("Это не ссылка Glow для ПК"); return false }
        glowSync.setPeer(p)
        glowSync.holdAuto = !hasOwnData()
        glowSync.lastData = 0L
        syncOpen()
        loadPcBackups()
        return true
    }

    fun syncForget() {
        glowSync.setPeer(null)
        _messages.tryEmit("ПК забыт")
    }

    // ---------- 1.13: фоновая синхронизация и резервная копия на ПК ----------

    /** Есть ли у телефона свои данные (не чистая установка). */
    private fun hasOwnData(): Boolean =
        history.value.isNotEmpty() || playlists.value.isNotEmpty() || settings.value.favorites.isNotEmpty()

    private val _pcBackups = MutableStateFlow<List<com.glow.player.net.PcBackup>?>(null)
    /** Копии на ПК (null — ещё не загружены). */
    val pcBackups: StateFlow<List<com.glow.player.net.PcBackup>?> = _pcBackups

    private val _restoreOffer = MutableStateFlow<com.glow.player.net.PcBackup?>(null)
    /** Чистый телефон, а на ПК есть копия — предложить восстановиться. */
    val restoreOffer: StateFlow<com.glow.player.net.PcBackup?> = _restoreOffer

    private val _backupBusy = MutableStateFlow(false)
    val backupBusy: StateFlow<Boolean> = _backupBusy

    /** Поднять сервер для ПК без открытия экрана синхронизации. */
    private fun ensureSyncServer(): Boolean {
        lanServer.glow = glowSync
        if (!lanServer.start()) return false
        _syncOn.value = true
        return true
    }

    /** Один проход: сказать ПК свой адрес, обменяться данными, отправить копию. Тихо, без ошибок на экране. */
    private suspend fun autoSyncOnce() {
        if (!settings.value.look.autoSync || glowSync.peer.value == null) return
        if (!ensureSyncServer()) return
        if (!withContext(Dispatchers.IO) { glowSync.ping() }) return
        // Чистый телефон: ждём решения о восстановлении (или выясняем, что копий нет).
        if (glowSync.holdAuto) { if (_restoreOffer.value == null) loadPcBackups(); return }
        val now = System.currentTimeMillis()
        if (tracks.value.isNotEmpty() && !_syncDataBusy.value && now - glowSync.lastData >= AUTO_SYNC_EVERY - 30_000) {
            _syncDataBusy.value = true
            runCatching {
                val remote = withContext(Dispatchers.IO) { glowSync.pcData() }
                val (_, mine) = syncDataImport(remote)
                withContext(Dispatchers.IO) { glowSync.sendData(syncDataExport()) }
                applyPcFlow(withContext(Dispatchers.IO) { glowSync.pcFlow() })
                checkPcTheme()
                refreshPcVideos()
                glowSync.lastData = now
                if (mine != "нового нет") _messages.tryEmit("С ПК: $mine")
            }.onFailure { com.glow.player.data.Diag.log("sync", "фоновый обмен: ${it.message}") }
            _syncDataBusy.value = false
        }
        if (hasOwnData() && now - glowSync.lastBackup >= 24 * 3600_000L) sendBackupToPc(manual = false)
    }

    /** Отправить резервную копию на ПК. Вручную — с сообщением, сама — тихо. */
    fun sendBackupToPc(manual: Boolean = true) {
        if (_backupBusy.value) return
        if (manual && !hasOwnData()) { _messages.tryEmit("На телефоне пока нечего сохранять"); return }
        _backupBusy.value = true
        viewModelScope.launch {
            val file = java.io.File(app.cacheDir, "pc-backup.zip")
            runCatching {
                if (!Backup.toFile(app, file)) throw java.io.IOException("Не получилось собрать копию")
                withContext(Dispatchers.IO) { glowSync.uploadBackup(file) }
                glowSync.lastBackup = System.currentTimeMillis()
                glowSync.holdAuto = false
            }.onSuccess {
                if (manual) _messages.tryEmit("Копия отправлена на ПК")
                com.glow.player.data.Diag.log("sync", "копия на ПК, ${file.length() / 1024} КБ")
                if (manual) loadPcBackups()
            }.onFailure {
                if (manual) _messages.tryEmit(it.message ?: "ПК не отвечает")
                com.glow.player.data.Diag.log("sync", "копия на ПК: ${it.message}")
            }
            runCatching { file.delete() }
            _backupBusy.value = false
        }
    }

    /** Список копий на ПК. Чистый телефон — сразу предложить восстановиться из подходящей. */
    fun loadPcBackups() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { glowSync.pcBackups() }.getOrNull() } ?: return@launch
            _pcBackups.value = list
            if (glowSync.holdAuto) {
                if (list.isEmpty()) glowSync.holdAuto = false
                else _restoreOffer.value = list.firstOrNull { it.device.equals(glowSync.phoneName, true) } ?: list.first()
            }
        }
    }

    /** Не восстанавливаться: дальше всё как обычно. */
    fun dismissRestore() {
        _restoreOffer.value = null
        glowSync.holdAuto = false
    }

    /** Восстановить телефон из копии на ПК. Glow перезапустится. */
    fun restoreFromPc(b: com.glow.player.net.PcBackup) {
        if (_backupBusy.value) return
        _backupBusy.value = true
        _restoreOffer.value = null
        viewModelScope.launch {
            val file = java.io.File(app.cacheDir, "pc-restore.zip")
            val ok = runCatching {
                withContext(Dispatchers.IO) { glowSync.downloadBackup(b.id, file) }
                Backup.fromFile(app, file)
            }.getOrElse { _messages.tryEmit(it.message ?: "ПК не отвечает"); false }
            runCatching { file.delete() }
            _backupBusy.value = false
            if (ok) {
                glowSync.holdAuto = false
                glowSync.lastBackup = System.currentTimeMillis()
                _messages.tryEmit("Копия восстановлена, Glow перезапускается")
                kotlinx.coroutines.delay(800)
                Backup.restartApp(app)
            } else _messages.tryEmit("Не получилось восстановить копию")
        }
    }

    private val AUTO_SYNC_EVERY = 15 * 60_000L

    init {
        // Если телефон сопряжён с ПК — синхронизация идёт сама, экран открывать не нужно.
        viewModelScope.launch {
            kotlinx.coroutines.delay(8_000)
            while (true) {
                runCatching { autoSyncOnce() }
                kotlinx.coroutines.delay(AUTO_SYNC_EVERY)
            }
        }
    }

    /** Скачать выбранное с ПК (то, чего нет на телефоне). */
    fun syncFetch(items: List<com.glow.player.data.SyncItem>) {
        val jobs = items.mapNotNull { it.pc?.takeIf { _ -> it.phone == null } }.map { r ->
            com.glow.player.net.SyncJob(kind = "fetch", title = r.title.ifBlank { r.name }, artist = r.artist, album = r.album, name = r.name, size = r.size, remoteId = r.id)
        }
        glowSync.enqueue(jobs)
        if (jobs.isNotEmpty()) _messages.tryEmit("На телефон: ${jobs.size}")
    }

    /** Отправить выбранное на ПК (то, чего там нет). */
    fun syncSend(items: List<com.glow.player.data.SyncItem>) {
        val jobs = items.mapNotNull { it.phone?.takeIf { _ -> it.pc == null } }.mapNotNull { r ->
            val id = r.id.toLongOrNull() ?: return@mapNotNull null
            com.glow.player.net.SyncJob(kind = "send", title = r.title.ifBlank { r.name }, artist = r.artist, album = r.album, name = r.name, size = r.size, trackId = id)
        }
        glowSync.enqueue(jobs)
        if (jobs.isNotEmpty()) _messages.tryEmit("На ПК: ${jobs.size}")
    }

    /** Удалить выбранное на ПК (в корзину Windows). */
    fun syncDeleteOnPc(items: List<com.glow.player.data.SyncItem>) {
        val ids = items.mapNotNull { it.pc?.id }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { glowSync.deleteOnPc(ids) } }
            res.onSuccess { r ->
                val n = r.optJSONArray("deleted")?.length() ?: 0
                _messages.tryEmit("Удалено на ПК: $n из ${ids.size}")
            }.onFailure { _messages.tryEmit(it.message ?: "ПК не отвечает") }
        }
    }

    /** Удалить выбранное с телефона (Android спросит подтверждение). */
    fun syncDeleteOnPhone(items: List<com.glow.player.data.SyncItem>) {
        val ids = items.mapNotNull { it.phone?.id?.toLongOrNull() }.toSet()
        val list = tracks.value.filter { it.id in ids }
        if (list.isNotEmpty()) deleteFiles(list)
    }

    /** Отправить текущую очередь на ТВ/колонку; на телефоне — пауза. */
    fun castTo(device: com.glow.player.cast.CastDevice) {
        val c = controller
        // Порядок тот же, в котором играет телефон (и при перемешивании); треки, которых уже нет, пропускаем.
        val order = c?.let { cc -> playOrder(cc).filter { byId[cc.getMediaItemAt(it).mediaId] != null } }.orEmpty()
        castOrder = order
        val list = if (c == null || order.isEmpty()) tracks.value else order.mapNotNull { byId[c.getMediaItemAt(it).mediaId] }
        val i = order.indexOf(c?.currentMediaItemIndex ?: -1).coerceAtLeast(0)
        val pos = c?.currentPosition ?: 0L
        c?.pause()
        cast.play(device, list, i, pos)
        com.glow.player.data.Diag.log("cast", "${device.kind} «${device.name}», треков ${list.size}")
    }

    /** Вернуть воспроизведение на телефон — с того же трека и места. */
    fun stopCast(resumeHere: Boolean) {
        val (i, pos) = cast.stop()
        if (!_lanSync.value && !_syncOn.value) lanServer.stop()
        val c = controller ?: return
        castOrder.getOrNull(i)?.takeIf { it in 0 until c.mediaItemCount }?.let { c.seekTo(it, pos) }
        wake(c)
        if (resumeHere) c.play()
    }

    /** Что ушло на ТВ: номер в списке трансляции → номер в очереди плеера. */
    private var castOrder: List<Int> = emptyList()

    /** Текущая очередь (вместе с играющим треком) в виде списка треков. */
    fun queueTracks(): List<Track> {
        val c = controller ?: return emptyList()
        // 2.2: общий byId — в нём и треки Яндекс Музыки.
        val byId = this.byId
        return (0 until c.mediaItemCount).mapNotNull { byId[c.getMediaItemAt(it).mediaId] }
    }

    fun saveQueueAsPlaylist(name: String? = null) {
        val list = queueTracks()
        if (list.isEmpty()) { _messages.tryEmit("Очередь пуста"); return }
        val title = name?.takeIf { it.isNotBlank() }
            ?: "Очередь " + java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
        createPlaylist(title, list)
        _messages.tryEmit("Сохранено: «$title» · ${list.size}")
    }

    fun rememberSearch(q: String) = updateSettings { st ->
        st.copy(searchHistory = (listOf(q) + st.searchHistory.filterNot { it.equals(q, true) || q.startsWith(it, true) }).take(12))
    }

    fun clearSearchHistory() = updateSettings { it.copy(searchHistory = emptyList()) }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            settingsRepo.update { old ->
                val n = transform(old)
                // Правки звука запоминаются за теми наушниками, у которых он свой, остальные — за общим.
                com.glow.player.playback.DeviceEq.edited(old, n, AudioRoute.current.value?.key)
            }
        }
    }

    // =====================================================================
    // 1.0 — звук, устройства и удобство
    // =====================================================================

    val outputs: StateFlow<List<OutputDevice>> = AudioRoute.available
    val currentOutput: StateFlow<OutputDevice?> = AudioRoute.current

    /** Выбор выхода звука (null — как решит система). */
    fun chooseOutput(id: Int?) {
        val c = controller ?: return
        c.sendCustomCommand(
            SessionCommand(PlaybackService.CMD_OUTPUT, android.os.Bundle.EMPTY),
            android.os.Bundle().apply { putInt("id", id ?: -1) },
        )
    }

    // ---------- Безопасное обновление библиотеки ----------

    private suspend fun checkMissing(list: List<Track>, announce: Boolean) {
        if (list.isEmpty()) return
        known.load()
        val present = list.map { it.id }.toHashSet()
        val inPlaylists = HashMap<Long, Int>()
        store.playlists.value.forEach { p -> p.trackIds.forEach { inPlaylists[it] = (inPlaylists[it] ?: 0) + 1 } }
        val plays = store.playCounts()
        val favs = settings.value.favorites.mapNotNull { it.toLongOrNull() }.toSet()
        val stars = ratings.value
        val referenced = inPlaylists.keys + plays.keys + favs + stars.keys + store.tags.value.keys
        val taken = HashSet<Long>()
        val result = referenced.filter { it !in present && it !in known.ignored }.mapNotNull { id ->
            val k = known[id] ?: return@mapNotNull null
            val uses = listOfNotNull(
                inPlaylists[id]?.let { "в плейлистах: $it" },
                if (id in favs) "в избранном" else null,
                plays[id]?.let { "прослушиваний: $it" },
                stars[id]?.let { "★".repeat(it) },
            ).joinToString(" · ")
            val cand = com.glow.player.data.KnownTracks.findCandidate(k, list, taken + present.filter { p -> p in referenced })
            cand?.let { taken += it.id }
            com.glow.player.data.MissingTrack(k, uses, cand)
        }
        _missing.value = result
        known.remember(list)
        if (announce && result.isNotEmpty()) {
            val found = result.count { it.candidate != null }
            _messages.tryEmit(
                if (found > 0) "Пропали треки: ${result.size}, нашёл, куда переехали: $found — Настройки → Пропавшие треки"
                else "Пропали треки: ${result.size} — посмотри в Настройках",
            )
        }
    }

    /** Перенести всё, что было у старого файла, на новый. */
    fun relink(m: com.glow.player.data.MissingTrack, target: Track) {
        val old = m.known.id
        val new = target.id
        viewModelScope.launch {
            store.remap(old, new)
            ratingStore.remap(old, new)
            momentStore.remap(old, new)
            updateSettings { s ->
                if (old.toString() in s.favorites) s.copy(favorites = s.favorites - old.toString() + new.toString()) else s
            }
            withContext(Dispatchers.IO) {
                CustomCovers.file(app, old).takeIf { it.exists() }?.renameTo(CustomCovers.file(app, new))
                val dir = java.io.File(app.filesDir, "lyrics")
                java.io.File(dir, "$old.lrc").takeIf { it.exists() }?.renameTo(java.io.File(dir, "$new.lrc"))
            }
            _customCovers.value = loadCustomCoverIds()
            known.drop(old)
            _missing.value = _missing.value.filter { it.known.id != old }
        }
    }

    fun relinkAll() {
        _missing.value.forEach { m -> m.candidate?.let { relink(m, it) } }
    }

    /** Трек удалён насовсем — убрать отовсюду. */
    fun forgetMissing(m: com.glow.player.data.MissingTrack) {
        val id = m.known.id
        viewModelScope.launch {
            store.forget(id)
            ratingStore.remove(id)
            updateSettings { s -> s.copy(favorites = s.favorites - id.toString()) }
            momentStore.forget(setOf(id))
            known.drop(id)
            _missing.value = _missing.value.filter { it.known.id != id }
        }
    }

    /** Оставить как есть и больше не спрашивать. */
    fun ignoreMissing(m: com.glow.player.data.MissingTrack) {
        viewModelScope.launch {
            known.ignore(m.known.id)
            _missing.value = _missing.value.filter { it.known.id != m.known.id }
        }
    }

    fun setRating(track: Track, stars: Int) {
        val cur = ratings.value[track.id] ?: 0
        // Повторное нажатие на ту же звезду снимает оценку.
        val next = if (cur == stars) 0 else stars
        viewModelScope.launch { ratingStore.set(track.id, next) }
    }

    /** Профиль AutoEQ из файла: ParametricEQ.txt → фильтры, GraphicEQ.txt → 10 полос. */
    fun importAutoEq(uri: Uri) {
        viewModelScope.launch {
            val (text, name) = withContext(Dispatchers.IO) {
                val txt = runCatching { app.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
                val n = runCatching {
                    app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull().orEmpty()
                txt to n
            }
            val parsed = text?.let { com.glow.player.ui.AutoEq.parse(it) }
            if (parsed == null) {
                _messages.tryEmit("Это не похоже на профиль AutoEQ")
                return@launch
            }
            val title = name.substringBeforeLast('.').replace(" ParametricEQ", "").replace(" GraphicEQ", "").trim()
            updateSettings { s ->
                if (parsed.filters != null) {
                    s.copy(parametric = true, peqFilters = parsed.filters, preampDb = parsed.preamp.coerceIn(-12f, 6f), peqName = title, eqEnabled = true)
                } else {
                    s.copy(parametric = false, eqBands = parsed.bands ?: s.eqBands, preampDb = parsed.preamp.coerceIn(-12f, 6f), eqPreset = title.ifBlank { "AutoEQ" }, eqEnabled = true)
                }
            }
            _messages.tryEmit("Профиль «${title.ifBlank { "AutoEQ" }}» загружен")
        }
    }

    fun notify(message: String) {
        _messages.tryEmit(message)
    }

    fun playPlaylist(id: String) {
        val p = store.playlists.value.firstOrNull { it.id == id } ?: return
        val list = tracksByIds(p.trackIds)
        if (list.isNotEmpty()) playPlaylistTracks(list, 0)
    }

    // ---------- Скорость и тон ----------

    fun setSpeed(speed: Float, pitch: Float) {
        val sp = speed.coerceIn(0.5f, 2.5f)
        val pi = pitch.coerceIn(0.5f, 2f)
        controller?.playbackParameters = PlaybackParameters(sp, pi)
        updateSettings { it.copy(speed = sp, pitch = pi) }
    }

    // ---------- Повтор отрезка A–B ----------

    /** Первое нажатие — точка A, второе — B (повтор пошёл), третье — сброс. */
    fun markAB() {
        val s = com.glow.player.playback.AbLoop.mark((controller ?: return).currentPosition)
        _messages.tryEmit(if (s.on) "Повтор A–B включён" else if (s.a != null) "Точка A поставлена — теперь отметь B" else "Повтор A–B выключен")
    }

    // ---------- Закладки и продолжение длинных треков ----------


    fun addBookmark() {
        val c = controller ?: return
        val id = c.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        val pos = c.currentPosition
        viewModelScope.launch { positions.addBookmark(id, pos) }
        _messages.tryEmit("Закладка на ${com.glow.player.ui.formatTime(pos)}")
    }

    fun removeBookmark(trackId: Long, ms: Long) {
        viewModelScope.launch { positions.removeBookmark(trackId, ms) }
    }

    private fun rememberLongPosition(c: MediaController) {
        if (!settings.value.resumeLong) return
        val id = c.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        val dur = c.duration
        if (dur < longTrackMs) return
        val pos = c.currentPosition
        positions.setResume(id, if (pos > dur - 30_000L || pos < 10_000L) null else pos)
    }

    private fun resumeLongTrack(c: MediaController) {
        if (!settings.value.resumeLong) return
        val id = c.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        val saved = positions.resume.value[id] ?: return
        viewModelScope.launch {
            // Длительность становится известна чуть позже перехода.
            delay(350)
            if (c.currentMediaItem?.mediaId != id.toString()) return@launch // уже переключили дальше
            val dur = c.duration
            if (dur >= longTrackMs && saved in 10_000L until dur - 30_000L && c.currentPosition < 5_000L) {
                c.seekTo(saved)
                _messages.tryEmit("Продолжаю с ${com.glow.player.ui.formatTime(saved)}")
            }
        }
    }

    // ---------- Голос: «включи … в Glow» ----------

    /** Поиск отдаём сессии — она ищет по медиатеке так же, как для Android Auto. */
    fun playFromSearch(query: String) {
        val c = controller ?: run {
            pendingSearch = query
            return
        }
        c.setMediaItem(
            MediaItem.Builder()
                .setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery(query).build())
                .build(),
        )
        c.prepare()
        c.play()
    }

    /**
     * 2.3: «Открыть с помощью Glow» для музыки. Файл из медиатеки играет вместе со своей папкой,
     * чужой (мессенджер, загрузки, облако) — один, с тегами из самого файла.
     */
    fun openExternal(uri: Uri, mime: String) {
        viewModelScope.launch {
            var waited = 0
            while (controller == null && waited < 60) {
                kotlinx.coroutines.delay(100)
                waited++
            }
            // Glow только что запустился: медиатека ещё читается, а нам нужна папка этого файла.
            waited = 0
            while (tracks.value.isEmpty() && waited < 30) {
                kotlinx.coroutines.delay(100)
                waited++
            }
            val ext = withContext(Dispatchers.IO) { externalTrack(uri, mime) }
            val lib = tracks.value
            val storeId = if (uri.authority == "media") runCatching { android.content.ContentUris.parseId(uri) }.getOrNull() else null
            val match = lib.firstOrNull { it.uri == uri }
                ?: storeId?.let { id -> lib.firstOrNull { it.id == id } }
                ?: lib.firstOrNull { ext.fileName.isNotBlank() && it.fileName.equals(ext.fileName, ignoreCase = true) && (ext.sizeBytes <= 0L || it.sizeBytes == ext.sizeBytes) }
            com.glow.player.data.Diag.log("открыть", "файл $mime, в медиатеке: ${match != null}")
            if (match != null) {
                val folder = lib.filter { it.folderPath == match.folderPath && !it.isCue }
                    .sortedWith(compareBy<Track>({ it.trackNumber }, { it.fileName.lowercase() }))
                play(folder, folder.indexOf(match).coerceAtLeast(0))
            } else {
                play(listOf(ext), 0)
            }
        }
    }

    private fun externalTrack(uri: Uri, mime: String): Track {
        var name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        var size = 0L
        runCatching {
            app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { name = it }
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        var title = name.substringBeforeLast('.').ifBlank { "Без названия" }
        var artist = ""
        var album = ""
        var duration = 0L
        runCatching {
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(app, uri)
                r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
                artist = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
                album = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
                duration = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally {
                r.release()
            }
        }
        // Свой диапазон id: не пересекается с MediaStore, CUE (< 0) и Яндексом (от 2^52).
        val id = EXTERNAL_BASE + (uri.toString().hashCode().toLong() and 0xFFFFFFFFL)
        return Track(
            id = id, uri = uri, title = title, artist = artist, album = album, albumId = 0L,
            durationMs = duration, dateAdded = System.currentTimeMillis() / 1000, folder = "Открыто с помощью Glow",
            sizeBytes = size, mime = mime, fileName = name,
        )
    }


    // ---------- Будильник ----------


    fun scheduleAlarm() {
        viewModelScope.launch { AlarmScheduler.schedule(app, settingsRepo.settings.first()) }
    }

    /** Окно открыли по будильнику. Обычно музыку уже включила служба; если нет — включаем отсюда. */
    fun startAlarm() {
        viewModelScope.launch {
            waitController()
            val ok = AlarmState.start?.invoke() ?: false
            if (!ok) com.glow.player.alarm.AlarmNotice.cancel(app)
        }
    }

    fun stopAlarm(snooze: Boolean = false) {
        com.glow.player.alarm.AlarmNotice.cancel(app)
        AlarmState.stop?.invoke()
        if (snooze) {
            AlarmScheduler.snooze(app, 10)
            _messages.tryEmit("Разбужу через 10 минут")
        }
    }

    // ---------- Профили оформления ----------


    fun saveProfile(name: String) {
        val n = name.trim().ifBlank { return }
        viewModelScope.launch {
            profiles.save(n, settingsRepo.settings.first())
            _messages.tryEmit("Профиль «$n» сохранён")
        }
    }

    fun applyProfile(name: String) = updateSettings { profiles.applyTo(name, it) }

    fun deleteProfile(name: String) {
        viewModelScope.launch { profiles.delete(name) }
    }

    // ---------- Резервная копия ----------

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            controller?.let { ResumeStore.save(app, it) }
            flushListening()
            _messages.tryEmit(if (Backup.export(app, uri)) "Копия сохранена" else "Не получилось сохранить копию")
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            if (Backup.import(app, uri)) {
                _messages.tryEmit("Восстановлено — перезапускаю")
                delay(900)
                Backup.restartApp(app)
            } else {
                _messages.tryEmit("Это не похоже на копию Glow")
            }
        }
    }

    fun setBackupFolder(uri: Uri) {
        runCatching {
            app.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        updateSettings { it.copy(backupFolder = uri.toString()) }
        AutoBackupWorker.schedule(app)
        backupNow(uri.toString())
    }

    fun clearBackupFolder() {
        updateSettings { it.copy(backupFolder = "") }
        AutoBackupWorker.cancel(app)
    }

    fun backupNow(folder: String = settings.value.backupFolder) {
        if (folder.isBlank()) return
        viewModelScope.launch {
            _messages.tryEmit(if (Backup.toFolder(app, folder)) "Копия в папке обновлена" else "Нет доступа к папке копий")
        }
    }

    // ---------- Свой шрифт ----------

    private val _fontVersion = MutableStateFlow(0)
    /** Растёт после загрузки нового файла шрифта — интерфейс перечитывает его. */
    val fontVersion: StateFlow<Int> = _fontVersion

    fun importFont(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val target = File(app.filesDir, "custom_font")
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        target.outputStream().use { input.copyTo(it) }
                    } != null
                }.getOrDefault(false)
            }
            if (ok) {
                _fontVersion.value = _fontVersion.value + 1
                settingsRepo.update { it.copy(font = com.glow.player.data.FontChoice.CUSTOM) }
            }
        }
    }

    // ---------- Звук ----------

    /** Живой предпросмотр эквалайзера во время перетаскивания, без записи в настройки. */
    fun previewEq(bands: List<Float>? = null, preamp: Float? = null, balance: Float? = null) {
        AudioFx.preview(bands = bands?.toFloatArray(), preamp = preamp, balance = balance)
    }

    /** Добавить в избранное сразу несколько (уже добавленные не трогаем). */
    fun addFavorites(list: List<Track>) {
        if (list.isEmpty()) return
        updateSettings { s -> s.copy(favorites = s.favorites + list.map { it.id.toString() }) }
    }

    fun toggleFavorite(track: Track) {
        if (track.id.toString() !in settings.value.favorites) com.glow.player.ui.LikePulse.mark()
        viewModelScope.launch { settingsRepo.toggleFavorite(track.id) }
    }

    fun clearHistory() = store.clearHistory()

    // ---------- Внутреннее ----------

    /** Трек засчитывается как прослушанный после 30 секунд (или половины, если он короче минуты). */
    private fun trackListening(c: MediaController) {
        listenedForCurrent += TICK_MS
        pendingListening += TICK_MS
        if (!countedCurrent) {
            val dur = c.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
            val need = minOf(30_000L, dur / 2)
            if (listenedForCurrent >= need) {
                countedCurrent = true
                c.currentMediaItem?.mediaId?.toLongOrNull()?.let(store::recordPlay)
            }
        }
    }

    private fun flushListening() {
        if (pendingListening > 0) {
            store.addListening(pendingListening)
            pendingListening = 0L
            store.flushListening()
        }
    }

    private fun trackOf(item: MediaItem): Track = byId[item.mediaId] ?: item.toFallbackTrack()

    private fun sync(rebuildQueue: Boolean = true) {
        val c = controller ?: return
        val timeline = c.currentTimeline
        val idx = c.currentMediaItemIndex
        // 2.1: раньше список обрезался на 300 треках — добавленное в конец длинной очереди было не видно.
        val upNext = if (!rebuildQueue) _player.value.upNext else ArrayList<QueueEntry>().also { list ->
        if (!timeline.isEmpty && idx in 0 until timeline.windowCount) {
            var i = timeline.getNextWindowIndex(idx, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
            while (i != C.INDEX_UNSET && list.size < 20_000) {
                val mi = c.getMediaItemAt(i)
                list += QueueEntry(i, trackOf(mi), mi.mediaId in pinned)
                i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
            }
        }
        }
        val next = _player.value.copy(
            current = c.currentMediaItem?.let(::trackOf),
            isPlaying = c.isPlaying,
            shuffle = c.shuffleModeEnabled,
            repeatMode = c.repeatMode,
            currentIndex = idx,
            queueSize = c.mediaItemCount,
            upNext = upNext,
        )
        // Не пересоздаём состояние, если ничего не поменялось, — меньше лишних перерисовок.
        if (next != _player.value) _player.value = next
        _position.value = Position(c.currentPosition, c.duration.coerceAtLeast(0L))
    }

    /**
     * «Продолжать похожими»: когда очередь кончается, добавляем 10 треков с наибольшим «баллом похожести».
     * Учитываются исполнитель, жанр, альбом, что ты слушал рядом с этим треком, избранное,
     * частота прослушиваний, пропуски и характер звука (энергия, яркость, темп).
     */
    /** Радио по треку: сам трек и бесконечное продолжение похожими. */
    fun startRadio(seed: Track) {
        // 2.2: радио по треку Яндекса — волна Яндекса по этому треку.
        if (com.glow.player.data.Yandex.isYm(seed)) return ymStartWave(seed)
        val c = controller ?: return
        val pool = tracks.value.filter { it.id != seed.id }
        c.shuffleModeEnabled = false
        c.repeatMode = Player.REPEAT_MODE_OFF
        play(listOf(seed) + rankSimilar(seed, pool, 24), 0)
        radio = true
        _messages.tryEmit("Радио: ${seed.title}")
    }

    /** 2.1: кнопка «Добавить ещё» в очереди — похожие треки сразу, без ожидания конца. */
    fun addMoreSimilar() {
        val before = controller?.mediaItemCount ?: return
        if (ymWave != null) {
            controller?.let { ymExtend(it, force = true) }
            _messages.tryEmit("Добавляю треки из волны")
            return
        }
        extendQueue(force = true)
        val added = (controller?.mediaItemCount ?: before) - before
        _messages.tryEmit(if (added > 0) "Добавлено похожих: $added" else "Похожих треков больше нет")
    }

    /** 2.1: «Весь плейлист» — очередь снова равна плейлисту, текущий трек играет дальше без паузы. */
    fun restoreWholePlaylist() {
        val c = controller ?: return
        val src = closedSource ?: return
        val curId = c.currentMediaItem?.mediaId
        val at = src.indexOfFirst { it.id.toString() == curId }
        pinned.clear()
        if (at < 0) {
            c.addMediaItems(c.currentMediaItemIndex + 1, src.map(::item))
        } else {
            val ci = c.currentMediaItemIndex
            if (ci + 1 < c.mediaItemCount) c.removeMediaItems(ci + 1, c.mediaItemCount)
            if (ci > 0) c.removeMediaItems(0, ci)
            if (at > 0) c.addMediaItems(0, src.subList(0, at).map(::item))
            if (at + 1 < src.size) c.addMediaItems(src.subList(at + 1, src.size).map(::item))
        }
        _messages.tryEmit("В очереди весь плейлист: ${src.size}")
    }

    private fun maybeExtendQueue() = extendQueue(force = false)

    private fun extendQueue(force: Boolean) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        // 2.2: очередь «Моей волны» продолжает сам Яндекс.
        if (ymWave != null) {
            ymExtend(c)
            return
        }
        if (!force) {
            if (closedQueue && !radio) return
            if (!(settings.value.autoContinue || radio) || c.repeatMode != Player.REPEAT_MODE_OFF) return
            if (c.hasNextMediaItem()) return
        }
        // Для «Добавить ещё» опираемся на последний трек очереди — продолжение идёт от него.
        val anchorItem = if (force) c.getMediaItemAt(c.mediaItemCount - 1) else c.currentMediaItem
        val current = anchorItem?.let { byId[it.mediaId] } ?: c.currentMediaItem?.let { byId[it.mediaId] } ?: return
        val inQueue = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }.toHashSet()
        var pool = tracks.value.filter { it.id.toString() !in inQueue }
        // «Не повторять трек N часов»: убираем недавно звучавшее, если останется из чего выбрать.
        val hours = settings.value.noRepeatHours
        if (hours > 0) {
            val since = System.currentTimeMillis() - hours * 3_600_000L
            val recent = history.value.asSequence().filter { it.at >= since }.map { it.trackId }.toHashSet()
            val filtered = pool.filter { it.id !in recent }
            if (filtered.size >= 10) pool = filtered
        }
        if (pool.isEmpty()) return

        // Слушали альбом целиком — продолжаем похожим альбомом.
        val queueItems = (0 until c.mediaItemCount).mapNotNull { byId[c.getMediaItemAt(it).mediaId] }
        val wasAlbum = current.albumId != 0L && queueItems.size >= 3 && queueItems.all { it.albumId == current.albumId }
        if (settings.value.continueAlbum && wasAlbum) {
            val next = pickNextAlbum(current, pool)
            if (next != null) {
                c.addMediaItems(next.map(::item))
                _messages.tryEmit("Дальше альбом «${next.first().album.ifBlank { "без названия" }}»")
                return
            }
        }
        // «Умный микс»: из похожих берём те, что ближе по темпу к играющему и друг к другу.
        val picks = if (settings.value.look.tempoMix) tempoOrder(rankSimilar(current, pool, 30), current).take(10)
        else rankSimilar(current, pool, 10)
        c.addMediaItems(picks.map(::item))
    }

    /** Похожий альбом: тот же исполнитель или жанр, похожий звук, давно не слушанный. */
    private fun pickNextAlbum(current: Track, pool: List<Track>): List<Track>? {
        val albums = pool.filter { it.albumId != 0L && it.albumId != current.albumId }.groupBy { it.albumId }
            .filterValues { it.size >= 3 }
        if (albums.isEmpty()) return null
        val feats = features.value
        val model = moodModel.value
        val cf = feats[current.id]
        val best = albums.values.maxByOrNull { tracks ->
            val first = tracks.first()
            var s = 0f
            if (first.artist == current.artist) s += 3f
            if (first.genre.isNotBlank() && first.genre.equals(current.genre, true)) s += 2f
            if (first.year > 0 && current.year > 0 && kotlin.math.abs(first.year - current.year) <= 3) s += 0.8f
            if (cf != null) {
                val sims = tracks.mapNotNull { t -> feats[t.id]?.let { model.similarity(cf, it) } }
                if (sims.isNotEmpty()) s += 3f * sims.average().toFloat()
            }
            s + kotlin.random.Random.nextFloat()
        } ?: return null
        return best.sortedWith(compareBy({ it.trackNumber }, { it.title }))
    }

    fun rankSimilar(current: Track, pool: List<Track>, count: Int): List<Track> {
        val counts = playCounts.value
        val skips = store.skips.value
        val favs = settings.value.favorites
        val stars = ratings.value
        val feats = features.value
        val model = moodModel.value
        val near = coListened(current.id)
        val cf = feats[current.id]
        val scored = pool.map { t ->
            var s = 0f
            if (t.artist == current.artist) s += 2.5f
            if (t.genre.isNotBlank() && t.genre.equals(current.genre, ignoreCase = true)) s += 2f
            if (t.album.isNotBlank() && t.album == current.album) s += 0.8f
            s += minOf(3f, (near[t.id] ?: 0) * 0.8f)
            if (t.id.toString() in favs) s += 1.5f
            // Оценки: 5★ — заметно чаще, 1★ — почти не попадается.
            when (stars[t.id] ?: 0) {
                5 -> s += 2.5f
                4 -> s += 1.4f
                3 -> s += 0.3f
                2 -> s -= 1.5f
                1 -> s -= 4f
            }
            s += minOf(1.5f, kotlin.math.ln(1f + (counts[t.id] ?: 0)) * 0.6f)
            s -= minOf(3f, (skips[t.id] ?: 0) * 0.7f)
            val tf = feats[t.id]
            if (cf != null && tf != null) s += 3f * model.similarity(cf, tf)
            s += kotlin.random.Random.nextFloat() * 1.5f
            t to s
        }.sortedByDescending { it.second }
        // Не больше 4 треков одного исполнителя подряд — чтобы не было однообразно.
        val perArtist = HashMap<String, Int>()
        val result = ArrayList<Track>()
        for ((t, _) in scored) {
            val n = perArtist[t.artist] ?: 0
            if (n >= 4) continue
            perArtist[t.artist] = n + 1
            result += t
            if (result.size >= count) break
        }
        return result
    }

    /** Какие треки ты слушал в пределах 15 минут от этого. */
    private fun coListened(trackId: Long): Map<Long, Int> {
        val h = history.value
        val times = h.filter { it.trackId == trackId }.map { it.at }
        if (times.isEmpty()) return emptyMap()
        val window = 15L * 60 * 1000
        val out = HashMap<Long, Int>()
        for (e in h) {
            if (e.trackId == trackId) continue
            if (times.any { kotlin.math.abs(it - e.at) < window }) out[e.trackId] = (out[e.trackId] ?: 0) + 1
        }
        return out
    }

    /** Восстанавливаем очередь и место прослушивания после перезапуска приложения. */
    private suspend fun restoreIfNeeded() {
        val c = controller ?: return
        if (restored || byId.isEmpty()) return
        restored = true
        if (c.mediaItemCount > 0) return
        val saved = ResumeStore.load(app) ?: return
        val tracks = saved.ids.mapNotNull { byId[it] }
        if (tracks.isEmpty()) return
        val (index, position) = ResumeStore.place(saved) { it in byId }
        // Тысячи элементов очереди собираем в фоне — запуск не подвисает.
        val items = withContext(Dispatchers.Default) { tracks.map(::item) }
        // Пока собирали, музыку уже могли включить (виджет, будильник, «Открыть с помощью Glow»).
        if (c.mediaItemCount > 0) return
        c.shuffleModeEnabled = saved.shuffle
        c.repeatMode = saved.repeat
        closedQueue = saved.closed
        c.setMediaItems(items, index, position)
        c.prepare()
    }

    // ---------- 1.14: Glow Flow (2.0: схемы из узлов, работа при закрытом Glow) ----------

    private val flowStore = com.glow.player.flow.FlowStore(app)
    val flowRules: StateFlow<List<com.glow.player.flow.FlowRule>> = flowStore.rules
    val flowGraphs: StateFlow<List<com.glow.player.flow.FlowGraph>> = flowStore.graphs
    private val flowEngine = com.glow.player.flow.FlowEngine(
        app, viewModelScope, { flowStore.rules.value }, { rule, _ -> runFlowRule(rule) },
        { flowStore.graphs.value }, { g, start, _ -> runFlowGraph(g, start) },
    )

    init {
        viewModelScope.launch {
            flowStore.load()
            flowEngine.start()
            flowEngine.event(com.glow.player.flow.FlowTrigger.APP_START)
        }
    }

    private fun flowChanged() {
        viewModelScope.launch(Dispatchers.IO) { com.glow.player.flow.FlowBackground.schedule(app) }
    }

    fun saveFlowRule(rule: com.glow.player.flow.FlowRule) {
        val list = flowStore.rules.value
        val next = if (list.any { it.id == rule.id }) list.map { if (it.id == rule.id) rule else it } else list + rule
        viewModelScope.launch { flowStore.set(next); flowChanged() }
    }

    fun deleteFlowRule(id: String) {
        viewModelScope.launch { flowStore.set(flowStore.rules.value.filterNot { it.id == id }); flowChanged() }
    }

    fun setFlowRuleEnabled(id: String, on: Boolean) {
        viewModelScope.launch { flowStore.set(flowStore.rules.value.map { if (it.id == id) it.copy(enabled = on) else it }); flowChanged() }
    }

    fun setFlowGraphEnabled(id: String, on: Boolean) {
        viewModelScope.launch { flowStore.setGraphs(flowStore.graphs.value.map { if (it.id == id) it.copy(enabled = on) else it }); flowChanged() }
    }

    fun deleteFlowGraph(id: String) {
        viewModelScope.launch { flowStore.setGraphs(flowStore.graphs.value.filterNot { it.id == id }); flowChanged() }
    }

    /** Файл .glowflow: правила добавляются, схемы с тем же id заменяются. */
    fun importFlow(uri: android.net.Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) { runCatching { app.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) } }.getOrNull() }
            val parsed = text?.let { t ->
                runCatching { com.glow.player.flow.FlowStore.parse(t) to com.glow.player.flow.FlowStore.parseGraphs(t) }.getOrNull()
            }
            if (parsed == null || (parsed.first.isEmpty() && parsed.second.isEmpty())) { _messages.tryEmit("Это не файл Glow Flow"); return@launch }
            val (rules, graphs) = parsed
            flowStore.set(flowStore.rules.value + rules.filter { r -> flowStore.rules.value.none { it.id == r.id } })
            val ids = graphs.map { it.id }.toSet()
            flowStore.setGraphs(flowStore.graphs.value.filterNot { it.id in ids } + graphs)
            flowChanged()
            val newer = runCatching { org.json.JSONObject(text).optInt("v", 1) }.getOrDefault(1) > com.glow.player.flow.FlowSpec.FORMAT
            _messages.tryEmit(if (newer) "Flow из новой версии Glow: часть правил может не работать" else "Добавлено: правил ${rules.size}, схем ${graphs.size}")
        }
    }

    /** Экспорт всех правил и схем в .glowflow. */
    fun exportFlow(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = runCatching {
                app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(com.glow.player.flow.FlowStore.encode(flowStore.rules.value, flowStore.graphs.value).toByteArray()) }
            }.isSuccess
            _messages.tryEmit(if (ok) "Glow Flow сохранён в файл" else "Не получилось сохранить файл")
        }
    }

    /** Синхронизация: схемы с ПК (src = pc) заменяются целиком. null — у ПК нет схем, ничего не меняем. */
    internal suspend fun applyPcFlow(text: String?) {
        text ?: return
        val graphs = runCatching { com.glow.player.flow.FlowStore.parseGraphs(text) }.getOrNull() ?: return
        val (old, mine) = flowStore.graphs.value.partition { it.src == "pc" }
        // 2.4: схему, выключенную на телефоне, обмен с ПК больше не включает обратно.
        val off = old.filter { !it.enabled }.map { it.id }.toSet()
        flowStore.setGraphs(mine + graphs.map { it.copy(src = "pc", enabled = it.enabled && it.id !in off) })
        flowChanged()
    }

    fun setFlowBackground(on: Boolean) {
        updateLook { it.copy(flowBackground = on) }
        viewModelScope.launch(Dispatchers.IO) { com.glow.player.flow.FlowBackground.setEnabled(app, on) }
    }

    /** Из уведомления фонового Flow: «r:<id>» или «g:<id>:<узел>». */
    fun runFlowRef(ref: String) {
        viewModelScope.launch {
            if (flowStore.rules.value.isEmpty() && flowStore.graphs.value.isEmpty()) flowStore.load()
            val p = ref.split(':')
            when (p.getOrNull(0)) {
                "r" -> flowStore.rules.value.firstOrNull { it.id == p.getOrNull(1) }?.let { runFlowRule(it) }
                "g" -> flowStore.graphs.value.firstOrNull { it.id == p.getOrNull(1) }?.let { g -> g.node(p.getOrNull(2).orEmpty())?.let { runFlowGraph(g, it) } }
            }
        }
    }

    private suspend fun waitController() {
        // Сразу после запуска плеер подключается не мгновенно.
        var waited = 0
        while (controller == null && waited < 50) { delay(100); waited++ }
    }

    /** Одно действие Flow (общая часть правил и схем). */
    private suspend fun doFlowAction(action: com.glow.player.flow.FlowAction, arg: String) {
        val video = com.glow.player.playback.VideoEngine
        when (action) {
            com.glow.player.flow.FlowAction.PLAY_PLAYLIST -> store.playlists.value.firstOrNull { it.id == arg || it.name.equals(arg.trim(), ignoreCase = true) }?.let { playPlaylist(it.id) }
            com.glow.player.flow.FlowAction.PLAY_SMART -> (runCatching { SmartKind.valueOf(arg) }.getOrNull() ?: SmartKind.entries.firstOrNull { it.title.equals(arg.trim(), ignoreCase = true) })
                ?.let { k -> smartTracks(k).takeIf { it.isNotEmpty() }?.let { play(it, 0) } }
            com.glow.player.flow.FlowAction.SHUFFLE_ALL -> shuffleAll(tracks.value)
            com.glow.player.flow.FlowAction.RESUME -> controller?.let { c ->
                if (c.mediaItemCount > 0) { c.prepare(); c.play() }
            }
            com.glow.player.flow.FlowAction.PAUSE -> { controller?.pause(); video.pause() }
            com.glow.player.flow.FlowAction.VIDEO_AUDIO_ONLY -> video.command(com.glow.player.playback.VideoCommand.AUDIO_ONLY)
            com.glow.player.flow.FlowAction.VIDEO_PIP -> video.command(com.glow.player.playback.VideoCommand.PIP)
            com.glow.player.flow.FlowAction.VIDEO_FULLSCREEN -> video.command(com.glow.player.playback.VideoCommand.FULLSCREEN)
            com.glow.player.flow.FlowAction.VIDEO_DIALOG -> video.setDialog(app, true)
            com.glow.player.flow.FlowAction.VIDEO_SPEED -> video.setSpeed((arg.trim().replace(',', '.').trimEnd('x', 'х', '×').toFloatOrNull() ?: 1f).coerceIn(0.5f, 3f))
            // Слова — те же, что понимает ПК.
            com.glow.player.flow.FlowAction.VIDEO_GLOW -> video.setGlow(app, if (Regex("выкл|off|нет").containsMatchIn(arg.lowercase())) 0 else if (Regex("мяг|soft").containsMatchIn(arg.lowercase())) 1 else 2)
            com.glow.player.flow.FlowAction.STYLE -> runCatching { com.glow.player.data.AppStyle.valueOf(arg) }.getOrNull()
                ?.let { st -> updateSettings { it.copy(style = st, look = it.look.copy(themeId = "")) } }
            com.glow.player.flow.FlowAction.VOLUME -> arg.toIntOrNull()?.let { p ->
                val am = app.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                runCatching { am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, (max * p.coerceIn(0, 100) + 50) / 100, 0) }
            }
            com.glow.player.flow.FlowAction.SLEEP -> arg.toIntOrNull()?.let { setSleepTimer(it) }
            com.glow.player.flow.FlowAction.NEXT -> next()
            com.glow.player.flow.FlowAction.PREV -> previous()
            com.glow.player.flow.FlowAction.NOTIFY -> _messages.tryEmit(arg.ifBlank { "Glow Flow" })
            com.glow.player.flow.FlowAction.THEME -> customThemes.value.firstOrNull { it.id == arg || it.name.equals(arg.trim(), ignoreCase = true) }?.let { applyTheme(it.id) }
            com.glow.player.flow.FlowAction.VIS_PRESET -> (com.glow.player.data.VisPreset.BUILT_IN).firstOrNull { it.name.equals(arg.trim(), ignoreCase = true) }
                ?.let { vp -> updateLook { vp.applyTo(it) } }
        }
    }

    /** Выполнить действия правила по порядку (и из движка, и по кнопке «Проверить»). */
    fun runFlowRule(rule: com.glow.player.flow.FlowRule) {
        if (rule.problem != null) { _messages.tryEmit("«${rule.name}»: ${rule.problem}"); return }
        viewModelScope.launch {
            waitController()
            for (s in rule.steps) {
                doFlowAction(s.action ?: continue, s.arg)
                delay(150)
            }
            _messages.tryEmit("Glow Flow: «${rule.name.ifBlank { "правило" }}»")
        }
    }

    /** 2.0: обход схемы от узла «Когда»: условия ветвят, паузы ждут, не больше 64 узлов, без повторов. */
    fun runFlowGraph(g: com.glow.player.flow.FlowGraph, start: com.glow.player.flow.FlowNode) {
        if (g.problem != null) { _messages.tryEmit("«${g.name}»: ${g.problem}"); return }
        viewModelScope.launch {
            waitController()
            val seen = HashSet<String>()
            val queue = ArrayDeque(g.next(start.id))
            var steps = 0
            while (queue.isNotEmpty() && steps < 64) {
                val n = queue.removeFirst()
                if (!seen.add(n.id)) continue
                steps++
                when (n.kind) {
                    "if" -> { queue.addAll(0, g.next(n.id, if (flowCondition(n.type, n.arg)) "yes" else "no")); continue }
                    "wait" -> delay((n.arg.toIntOrNull() ?: 1).coerceIn(1, 3600) * 1000L)
                    "do" -> runCatching { com.glow.player.flow.FlowAction.valueOf(n.type) }.getOrNull()?.let { doFlowAction(it, n.arg); delay(150) }
                }
                queue.addAll(0, g.next(n.id))
            }
            _messages.tryEmit("Glow Flow: «${g.name.ifBlank { "схема" }}»")
        }
    }

    private fun flowCondition(type: String, arg: String): Boolean {
        val c = java.util.Calendar.getInstance()
        val am = app.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
        val outs = runCatching { am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).toList() }.getOrDefault(emptyList())
        val battery = app.getSystemService(android.content.Context.BATTERY_SERVICE) as android.os.BatteryManager
        return when (runCatching { com.glow.player.flow.FlowCond.valueOf(type) }.getOrNull()) {
            com.glow.player.flow.FlowCond.TIME_BETWEEN -> {
                val p = arg.split('-')
                val from = com.glow.player.flow.FlowEngine.timeOf(p.getOrNull(0).orEmpty())
                val to = com.glow.player.flow.FlowEngine.timeOf(p.getOrNull(1).orEmpty())
                val now = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
                from >= 0 && to >= 0 && (if (from <= to) now in from..to else now >= from || now <= to)
            }
            com.glow.player.flow.FlowCond.DAYS -> (arg.toIntOrNull() ?: 127) and (1 shl ((c.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7)) != 0
            com.glow.player.flow.FlowCond.PLAYING -> controller?.isPlaying == true || com.glow.player.playback.VideoEngine.state.value.playing
            com.glow.player.flow.FlowCond.VIDEO_LONGER -> com.glow.player.playback.VideoEngine.state.value.let { it.item != null && maxOf(it.durationMs, it.item.durationMs) >= (arg.trim().replace(',', '.').toFloatOrNull() ?: 0f) * 60_000 }
            com.glow.player.flow.FlowCond.VIDEO_CHAPTERS -> com.glow.player.playback.VideoEngine.state.value.chapters.size > 1
            com.glow.player.flow.FlowCond.CHARGING -> battery.isCharging
            com.glow.player.flow.FlowCond.HEADPHONES -> outs.any {
                it.type in setOf(
                    android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET, android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, android.media.AudioDeviceInfo.TYPE_USB_HEADSET, 26, 27,
                )
            }
            com.glow.player.flow.FlowCond.DEVICE -> outs.any { it.productName?.toString().orEmpty().contains(arg.trim(), ignoreCase = true) }
            com.glow.player.flow.FlowCond.BATTERY_BELOW -> battery.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) < (arg.toIntOrNull() ?: 20)
            null -> false
        }
    }

    override fun onCleared() {
        com.glow.player.playback.VideoEngine.onClosed = null
        com.glow.player.playback.VideoEngine.onFlow = null
        cancelPcVideo()
        flowEngine.stop()
        mediaObserver?.let { runCatching { app.contentResolver.unregisterContentObserver(it) } }
        flushListening()
        // Музыка играет дальше: счёт текущего трека продолжит служба.
        ListenLog.handOff(controller?.currentMediaItem?.mediaId, listenedForCurrent, countedCurrent)
        ListenLog.uiAlive = false
        controller?.let { rememberLongPosition(it) }
        kotlinx.coroutines.runBlocking { positions.flushResume() }
        controller?.removeListener(listener)
        controller?.release()
        controller = null
        super.onCleared()
    }

    // ---------- 2.2: Яндекс Музыка (онлайн-дополнение по кнопке) ----------

    data class YmLogin(val code: String, val url: String, val note: String)

    private class YmWave(val session: String, @Volatile var batch: String, val ids: MutableSet<String>) {
        @Volatile var loading = false
    }

    val ymStatus: StateFlow<com.glow.player.data.Yandex.Status?> = com.glow.player.data.Yandex.status
    private val _ymLikes = MutableStateFlow<List<Track>?>(null)
    val ymLikes: StateFlow<List<Track>?> = _ymLikes
    private val _ymPlaylists = MutableStateFlow<List<com.glow.player.data.Yandex.Playlist>?>(null)
    val ymPlaylists: StateFlow<List<com.glow.player.data.Yandex.Playlist>?> = _ymPlaylists
    private val _ymLists = MutableStateFlow<Map<String, List<Track>>>(emptyMap())
    val ymLists: StateFlow<Map<String, List<Track>>> = _ymLists
    private val _ymError = MutableStateFlow("")
    val ymError: StateFlow<String> = _ymError
    private val _ymBusy = MutableStateFlow(false)
    val ymBusy: StateFlow<Boolean> = _ymBusy
    private val _ymLogin = MutableStateFlow<YmLogin?>(null)
    val ymLogin: StateFlow<YmLogin?> = _ymLogin
    private val _ymWaveOn = MutableStateFlow(false)
    val ymWaveOn: StateFlow<Boolean> = _ymWaveOn
    @Volatile private var ymWave: YmWave? = null
    private var ymPrev: String? = null
    private var ymLoginJob: kotlinx.coroutines.Job? = null
    private val ymLikeLock = kotlinx.coroutines.sync.Mutex()

    init {
        // Новые треки Яндекса (лайки, плейлисты, волна) — сразу в общий byId.
        viewModelScope.launch {
            withContext(Dispatchers.IO) { com.glow.player.data.Yandex.init(app) }
            com.glow.player.data.Yandex.version.collect { byId = byId }
        }
        // Прокси и качество действуют сразу, даже если плеер ещё не запущен.
        viewModelScope.launch {
            settingsRepo.settings.map { it.look.proxy to it.look.ymQuality }.distinctUntilChanged().collect { (proxy, q) ->
                com.glow.player.data.OnlineProxy.apply(proxy)
                com.glow.player.data.Yandex.quality = q
            }
        }
        // Сердечко на треке Яндекса = лайк в Яндексе (в том числе из уведомления, пока Glow был закрыт).
        viewModelScope.launch {
            withContext(Dispatchers.IO) { com.glow.player.data.Yandex.init(app) }
            settingsRepo.settings
                .map { s -> if (s.look.ymOn) s.favorites.filter(com.glow.player.data.Yandex::isYmId).toSet() else null }
                .distinctUntilChanged()
                .collect { local -> if (local != null) ymLikeLock.withLockCompat { ymPushLikes(local) } }
        }
    }

    private suspend inline fun <T> kotlinx.coroutines.sync.Mutex.withLockCompat(block: () -> T): T {
        lock()
        try {
            return block()
        } finally {
            unlock()
        }
    }

    /** Лайки, поставленные или снятые в Glow, — в аккаунт Яндекса. Вызывать под ymLikeLock. */
    private suspend fun ymPushLikes(local: Set<String>) {
        val y = com.glow.player.data.Yandex
        if (!y.signedIn) return
        val base = y.likedBase
        val add = local - base
        val rem = base - local
        if (add.isEmpty() && rem.isEmpty()) return
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                y.like(add, true)
                y.like(rem, false)
            }
        }
        ok.onFailure { e ->
            com.glow.player.data.Diag.log("yandex", "лайк: ${e.message}")
            _messages.tryEmit(e.message ?: "Яндекс Музыка не ответила")
            return
        }
        y.setLikedBase(base + add - rem)
        _ymLikes.value = _ymLikes.value?.let { l -> add.mapNotNull { byId[it] } + l.filter { it.id.toString() !in rem } }
        ymWave?.let { w ->
            add.filter { it in w.ids }.forEach { ymFeedback("like", byId[it]) }
            rem.filter { it in w.ids }.forEach { ymFeedback("unlike", byId[it]) }
        }
        if (add.size + rem.size == 1) _messages.tryEmit(if (add.isNotEmpty()) "Лайк в Яндекс Музыке" else "Лайк в Яндекс Музыке убран")
    }

    /** Включить или выключить раздел (выключение не выходит из аккаунта). */
    fun ymSetOn(on: Boolean) = updateLook { it.copy(ymOn = on) }

    fun ymLoad(what: String, key: String? = null) {
        if (_ymBusy.value) return
        val y = com.glow.player.data.Yandex
        if (!y.signedIn) return
        _ymBusy.value = true
        _ymError.value = ""
        viewModelScope.launch {
            try {
                when (what) {
                    "likes" -> ymLikeLock.withLockCompat {
                        // Сначала отправляем свои изменения, потом берём список из Яндекса.
                        ymPushLikes(settings.value.favorites.filter(y::isYmId).toSet())
                        val list = withContext(Dispatchers.IO) { y.likes() }
                        val ids = list.map { it.id.toString() }.toSet()
                        y.setLikedBase(ids)
                        settingsRepo.update { s -> s.copy(favorites = s.favorites.filterNot(y::isYmId).toSet() + ids) }
                        _ymLikes.value = list
                    }
                    "playlists" -> _ymPlaylists.value = withContext(Dispatchers.IO) { y.playlists() }
                    "list" -> {
                        val (uid, kind) = key.orEmpty().split(':').map { it.toLongOrNull() ?: 0L }.let { (it.getOrElse(0) { 0L }) to (it.getOrElse(1) { 0L }) }
                        val list = withContext(Dispatchers.IO) { y.playlist(uid, kind) }
                        _ymLists.value = _ymLists.value + (key.orEmpty() to list)
                    }
                }
            } catch (e: Exception) {
                com.glow.player.data.Diag.log("yandex", "$what: ${e.message}")
                _ymError.value = e.message ?: "Яндекс Музыка не ответила"
            } finally {
                _ymBusy.value = false
            }
        }
    }

    fun ymRetry() {
        _ymError.value = ""
        _ymPlaylists.value = null
        ymLoad("likes")
    }

    fun ymLoginStart() {
        ymLoginJob?.cancel()
        ymLoginJob = viewModelScope.launch {
            val y = com.glow.player.data.Yandex
            val code = try {
                withContext(Dispatchers.IO) { y.loginStart() }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _messages.tryEmit(e.message ?: "Не удалось начать вход")
                return@launch
            }
            _ymLogin.value = YmLogin(code.userCode, code.url, "Жду подтверждения…")
            val until = System.currentTimeMillis() + code.expiresIn * 1000L
            while (true) {
                kotlinx.coroutines.delay(code.interval * 1000L)
                if (System.currentTimeMillis() > until) {
                    _ymLogin.value = _ymLogin.value?.copy(note = "Код устарел — начни вход заново")
                    return@launch
                }
                val st = try {
                    withContext(Dispatchers.IO) { y.loginPoll(code.deviceCode) }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    _ymLogin.value = _ymLogin.value?.copy(note = e.message ?: "Вход не удался")
                    return@launch
                }
                if (st != null) {
                    _ymLogin.value = null
                    _ymLikes.value = null
                    _ymPlaylists.value = null
                    _ymLists.value = emptyMap()
                    _messages.tryEmit("Яндекс Музыка: вошёл как ${st.name.ifBlank { st.login }}")
                    ymLoad("likes")
                    return@launch
                }
            }
        }
    }

    fun ymLoginCancel() {
        ymLoginJob?.cancel()
        _ymLogin.value = null
    }

    fun ymLogout() {
        val y = com.glow.player.data.Yandex
        y.logout()
        _ymLikes.value = null
        _ymPlaylists.value = null
        _ymLists.value = emptyMap()
        ymWave = null
        _ymWaveOn.value = false
        // Сердечки треков Яндекса принадлежали аккаунту — убираем их из избранного Glow.
        updateSettings { s -> s.copy(favorites = s.favorites.filterNot(y::isYmId).toSet()) }
        _messages.tryEmit("Вышел из Яндекс Музыки")
    }

    /** «Моя волна»; с треком — волна по этому треку. */
    fun ymStartWave(seed: Track? = null) {
        val y = com.glow.player.data.Yandex
        if (!y.signedIn) {
            _messages.tryEmit("Войди в Яндекс Музыку")
            return
        }
        _messages.tryEmit(if (seed == null) "Запускаю «Мою волну»…" else "Волна по треку «${seed.title}»…")
        viewModelScope.launch {
            val b = try {
                withContext(Dispatchers.IO) { if (seed == null) y.waveStart() else y.waveStart("track:${y.ymId(seed)}") }
            } catch (e: Exception) {
                _messages.tryEmit(e.message ?: "Яндекс Музыка не ответила")
                return@launch
            }
            if (b.tracks.isEmpty()) {
                _messages.tryEmit("Волна пока пустая — попробуй позже")
                return@launch
            }
            controller?.let {
                it.shuffleModeEnabled = false
                it.repeatMode = Player.REPEAT_MODE_OFF
            }
            byId = byId
            playQueue(b.tracks, 0, closed = true)
            // playQueue сбрасывает волну — новая начинается здесь.
            val w = YmWave(b.session, b.batch, b.tracks.map { it.id.toString() }.toMutableSet())
            ymWave = w
            _ymWaveOn.value = true
            ymPrev = null
            ymFeedback("radioStarted", null)
            ymTrackChanged(b.tracks.first().id.toString(), 0L)
        }
    }

    private fun ymFeedback(kind: String, t: Track?, playedSec: Double? = null) {
        val w = ymWave ?: return
        val y = com.glow.player.data.Yandex
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { y.waveFeedback(w.session, w.batch, kind, t?.let(y::ymFullId), playedSec) }
        }
    }

    private fun ymTrackChanged(newId: String?, listenedMs: Long) {
        val w = ymWave
        if (w == null) {
            ymPrev = null
            return
        }
        val prev = ymPrev
        if (prev != null && prev != newId) {
            val t = byId[prev]
            val done = t != null && t.durationMs > 0 && listenedMs >= t.durationMs - 10_000L
            ymFeedback(if (done) "trackFinished" else "skip", t, listenedMs / 1000.0)
        }
        if (newId != null && newId in w.ids) {
            if (newId != prev) {
                ymFeedback("trackStarted", byId[newId])
                ymPrev = newId
            }
        } else ymPrev = null
    }

    /** Конец очереди волны близко — подгружаем следующую партию. */
    private fun ymExtend(c: MediaController, force: Boolean = false) {
        val w = ymWave ?: return
        if (w.loading || (!force && c.currentMediaItemIndex < c.mediaItemCount - 2)) return
        w.loading = true
        val y = com.glow.player.data.Yandex
        val queue = (maxOf(0, c.mediaItemCount - 20) until c.mediaItemCount)
            .mapNotNull { byId[c.getMediaItemAt(it).mediaId] }
            .filter(y::isYm)
            .map(y::ymFullId)
        viewModelScope.launch {
            val b = runCatching { withContext(Dispatchers.IO) { y.waveMore(w.session, queue) } }.getOrNull()
            w.loading = false
            if (b == null || ymWave !== w) return@launch
            if (b.batch.isNotBlank()) w.batch = b.batch
            val cc = controller ?: return@launch
            val have = (0 until cc.mediaItemCount).map { cc.getMediaItemAt(it).mediaId }.toHashSet()
            val add = b.tracks.filter { it.id.toString() !in have }
            if (add.isEmpty()) return@launch
            byId = byId
            add.forEach { w.ids += it.id.toString() }
            cc.addMediaItems(add.map(::item))
        }
    }

    private companion object {
        const val TICK_MS = 400L
        /** 2.3: треки, открытые «с помощью Glow» не из медиатеки. */
        const val EXTERNAL_BASE = 1L shl 50
    }
}
