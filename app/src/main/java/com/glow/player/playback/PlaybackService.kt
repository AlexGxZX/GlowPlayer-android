package com.glow.player.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import androidx.media3.common.MediaItem
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.glow.player.R
import com.glow.player.data.AppSettings
import com.glow.player.data.FeatureStore
import com.glow.player.data.SongMaps
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.guava.future
import com.glow.player.MainActivity
import com.glow.player.data.HeadsetAction
import com.glow.player.data.SettingsRepository
import com.glow.player.widget.GlowWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

/**
 * Фоновое воспроизведение. Media3 сам показывает уведомление с кнопками,
 * управление на экране блокировки и в шторке, кнопки гарнитуры и Bluetooth.
 * ExoPlayer играет без пауз между треками (gapless) и поддерживает
 * FLAC, MP3, WAV, OGG, OPUS, M4A/AAC.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    private var session: MediaLibrarySession? = null
    private lateinit var library: ServiceLibrary
    private var latest: AppSettings? = null
    private lateinit var settingsRepo: SettingsRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        com.glow.player.data.Diag.init(applicationContext)

        // Свой обработчик звука: эквалайзер, усиление, баланс, ReplayGain и анализ бита.
        com.glow.player.data.Yandex.init(applicationContext)
        val player = ExoPlayer.Builder(this, renderers(analysis = true))
            .setMediaSourceFactory(mediaSources())
            // Аудиофокус ведём сами: поведение при звонках и уведомлениях настраивается.
            .setAudioAttributes(musicAttributes, /* handleAudioFocus = */ false)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        // 2.1.2: добавленное при перемешивании встаёт в конец (или сразу за текущим), а не в случайное место.
        player.setShuffleOrder(GlowShuffleOrder())
        mainPlayer = player
        // 2.3.2: порядок, который собрали руками в «Далее».
        ServiceBridge.pauseMusic = { player.pause() }
        ServiceBridge.shuffleOrder = { order -> if (order.size == player.mediaItemCount) player.setShuffleOrder(GlowShuffleOrder.of(order)) }
        hand = HandControl(
            this, player, handler,
            main = { v, ms -> if (v == 0f) stopGhost(player); fade(FADE_HAND, gains[FADE_HAND], v, ms) },
            focus = { on -> if (on) requestFocus() else { abandonFocus(); true } },
        ).also { Hand.control = it }
        AlarmState.start = { ringAlarm() }
        AlarmState.stop = { stopAlarm() }
        // Частота нового трека могла смениться — перенастраиваем ЦАП.
        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) = applyBitPerfect()
        })
        handler.post(crossfadeTick)

        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                readStreamInfo(player, tracks)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                hand?.drop()
                if (playWhenReady) {
                    resumeOnGain = false
                    if (!requestFocus()) {
                        player.pause()
                        return
                    }
                    // Фокус снова наш: приглушение от прошлого уведомления не должно остаться.
                    ducked = false
                    fade(FADE_DUCK, 1f, 1f, 0L)
                } else if (focusPause) {
                    // 2.3.2: паузу поставили мы сами из-за звонка — фокус не отдаём, иначе система
                    // не скажет, что звонок закончился, и музыка не продолжится.
                    focusPause = false
                } else {
                    resumeOnGain = false
                    abandonFocus()
                    if (AlarmState.ringing.value) stopAlarm()
                    if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) SleepTimer.clear()
                }
                if (!playWhenReady) {
                    stopGhost(player)
                } else if (AudioFx.fadeIn && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST && ghost == null) {
                    // Плавный старт: музыка не обрушивается сразу на полной громкости.
                    fade(FADE_MAIN, 0f, 1f, 900L)
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                hand?.drop()
                AbLoop.clear()
                mapCurrent()
                // Кроссфейд переключает трек сам, раньше конца, — для таймера «через N треков» это тоже конец трека.
                if (crossfading || reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                    SleepTimer.trackFinished()
                }
                // Треки Яндекса идут по сети: без этого Wi-Fi засыпает вместе с экраном.
                val online = mediaItem?.localConfiguration?.uri?.scheme == com.glow.player.data.Yandex.SCHEME
                player.setWakeMode(if (online) C.WAKE_MODE_NETWORK else C.WAKE_MODE_LOCAL)
            }

            override fun onPlaybackStateChanged(state: Int) {
                // Очередь кончилась раньше, чем таймер «через N треков».
                if (state == Player.STATE_ENDED && SleepTimer.state.value.tracksLeft > 0) SleepTimer.clear()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    failures = 0
                } else {
                    ResumeStore.save(this@PlaybackService, player)
                    ListenLog.flush(this@PlaybackService)
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) = skipBroken(player, error)

            override fun onEvents(p: Player, events: Player.Events) {
                if (events.contains(Player.EVENT_TIMELINE_CHANGED)) ResumeStore.queueChanged()
                // Перемешали или собрали новую очередь: играющий трек — первый в порядке,
                // иначе всё, что выпало раньше него, не прозвучало бы.
                val turnedOn = events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED) && p.shuffleModeEnabled
                val fresh = events.contains(Player.EVENT_TIMELINE_CHANGED) && GlowShuffleOrder.fresh
                if (turnedOn || fresh) {
                    GlowShuffleOrder.fresh = false
                    if (p.mediaItemCount > 1) player.setShuffleOrder(freshOrder(p))
                }
                if (events.containsAny(
                        Player.EVENT_TIMELINE_CHANGED,
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                        Player.EVENT_REPEAT_MODE_CHANGED,
                    )
                ) saveSoon()
                if (events.containsAny(
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_IS_PLAYING_CHANGED,
                        Player.EVENT_MEDIA_METADATA_CHANGED,
                    )
                ) publishNowPlaying(player)
                if (events.containsAny(
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                        Player.EVENT_REPEAT_MODE_CHANGED,
                    )
                ) updateButtons(player)
            }
        })

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        library = ServiceLibrary(this)
        settingsRepo = SettingsRepository(this)
        session = MediaLibrarySession.Builder(this, player, callback)
            .setSessionActivity(openApp)
            .build()

        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        audioManager?.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
        updateRoute()

        // Настройки звука читаем здесь же — работают, даже если интерфейс закрыт.
        scope.launch {
            settingsRepo.settings.collect {
                latest = it
                AudioFx.apply(it)
                // 2.2: прокси и качество Яндекс Музыки — и при закрытом интерфейсе.
                com.glow.player.data.OnlineProxy.apply(it.look.proxy)
                com.glow.player.data.Yandex.quality = it.look.ymQuality
                applyBitPerfect()
                AudioFx.hasReplayGain = trackHasGain && AudioFx.replayGainEnabled
                // 2.1: пропуск тишины — силами Media3 (сокращает паузы, тишину в начале и в конце).
                player.skipSilenceEnabled = it.trimSilence && !AudioFx.bitPerfect
                applyAutoGain(player)
                updateButtons(player)
            }
        }
        // 2.3.2: «до конца трека» останавливает сам плеер — ровно на границе, следующий трек не успевает начаться.
        scope.launch { SleepTimer.state.collect { player.pauseAtEndOfMediaItems = it.tracksLeft == 1 } }
        // Если анализ громкости закончился во время трека — подхватываем.
        scope.launch { FeatureStore.ensureLoaded(this@PlaybackService) }
        scope.launch {
            com.glow.player.data.R128Store.ensureLoaded(this@PlaybackService)
            applyAutoGain(player)
        }
        scope.launch { FeatureStore.features.collect { applyAutoGain(player) } }
    }

    // ---------- Сессия: Android Auto, часы, голос, свои кнопки в уведомлении ----------

    private val cmdLike = SessionCommand(CMD_LIKE, android.os.Bundle.EMPTY)
    private val cmdShuffle = SessionCommand(CMD_SHUFFLE, android.os.Bundle.EMPTY)
    private val cmdRepeat = SessionCommand(CMD_REPEAT, android.os.Bundle.EMPTY)
    private val cmdOutput = SessionCommand(CMD_OUTPUT, android.os.Bundle.EMPTY)

    private val callback = object : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val base = super.onConnect(session, controller)
            val cmds = base.availableSessionCommands.buildUpon()
                .add(cmdLike).add(cmdShuffle).add(cmdRepeat).add(cmdOutput)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(cmds)
                .setAvailablePlayerCommands(base.availablePlayerCommands)
                .build()
        }

        override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
            updateButtons(session.player)
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: android.os.Bundle,
        ): ListenableFuture<SessionResult> {
            val p = session.player
            when (customCommand.customAction) {
                CMD_LIKE -> p.currentMediaItem?.mediaId?.toLongOrNull()?.let { id ->
                    scope.launch { settingsRepo.toggleFavorite(id) }
                }
                CMD_SHUFFLE -> p.shuffleModeEnabled = !p.shuffleModeEnabled
                CMD_REPEAT -> p.repeatMode = when (p.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                CMD_OUTPUT -> setOutput(args.getInt("id", -1))
            }
            updateButtons(p)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent,
        ): Boolean = handleMediaButton(intent)

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(LibraryResult.ofItem(library.root, params))

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val all = library.children(parentId)
            val from = (page * pageSize).coerceAtMost(all.size)
            val to = (from + pageSize).coerceAtMost(all.size)
            LibraryResult.ofItemList(ImmutableList.copyOf(all.subList(from, to)), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            library.item(mediaId)?.let { LibraryResult.ofItem(it, null) }
                ?: LibraryResult.ofError<MediaItem>(LibraryResult.RESULT_ERROR_BAD_VALUE)
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = scope.future {
            val n = library.search(query).size
            session.notifySearchResultChanged(browser, query, n, params)
            LibraryResult.ofVoid()
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val all = library.search(query).map(library::playable)
            val from = (page * pageSize).coerceAtMost(all.size)
            val to = (from + pageSize).coerceAtMost(all.size)
            LibraryResult.ofItemList(ImmutableList.copyOf(all.subList(from, to)), params)
        }

        /** 2.3.2: «Играть» в виджете или на гарнитуре, когда Glow выгружен: продолжаем сохранённую очередь. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            savedQueue() ?: throw UnsupportedOperationException("нет сохранённой очереди")
        }

        // Голос («Окей, Google, включи … в Glow») и Android Auto присылают треки без адреса файла.
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = scope.future {
            library.resolve(mediaItems).toMutableList()
        }
    }

    /** Очередь, которая играла в прошлый раз (файлы, которых уже нет, пропускаем). */
    private suspend fun savedQueue(): MediaSession.MediaItemsWithStartPosition? {
        val saved = ResumeStore.load(this) ?: return null
        val byId = HashMap<String, com.glow.player.data.Track>()
        library.tracks().forEach { byId[it.id.toString()] = it }
        byId.putAll(com.glow.player.data.Yandex.knownTracks())
        val items = saved.ids.mapNotNull { byId[it] }.map(library::playable)
        if (items.isEmpty()) return null
        val (index, position) = ResumeStore.place(saved) { it in byId }
        mainPlayer?.let {
            it.shuffleModeEnabled = saved.shuffle
            it.repeatMode = saved.repeat
        }
        ResumeStore.closed = saved.closed
        return MediaSession.MediaItemsWithStartPosition(items, index, position)
    }

    // ---------- Битые файлы ----------

    private var failures = 0

    /** Файл не открылся: идём дальше (и при закрытом интерфейсе), но не бесконечно. Само ничего не включаем. */
    private fun skipBroken(p: Player, error: androidx.media3.common.PlaybackException) {
        val title = p.currentMediaItem?.mediaMetadata?.title ?: "трек"
        com.glow.player.data.Diag.log("play", "«$title»: ${error.errorCodeName} ${error.cause?.message.orEmpty()}")
        if (!p.playWhenReady) return
        if (++failures > MAX_FAILURES || !p.hasNextMediaItem()) {
            failures = 0
            p.pause()
            PlaybackMessages.flow.tryEmit("Не получилось воспроизвести «$title»")
            return
        }
        PlaybackMessages.flow.tryEmit("Не получилось воспроизвести «$title» — пропускаю")
        p.seekToNextMediaItem()
        p.prepare()
    }

    // ---------- Glow X: песня в руках ----------

    private var hand: HandControl? = null
    private var mapJob: kotlinx.coroutines.Job? = null

    /** Карта играющего трека. Ждём несколько секунд: при быстром пролистывании слушать каждый трек незачем. */
    private fun mapCurrent() {
        mapJob?.cancel()
        SongMaps.current.value = null
        val id = mainPlayer?.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        mapJob = scope.launch {
            val t = library.tracks().firstOrNull { it.id == id } ?: return@launch
            SongMaps.cached(this@PlaybackService, t)?.let { SongMaps.current.value = id to it; return@launch }
            delay(4_000)
            // Сменили трек — задача отменится посреди файла, недослушанное выбрасывается.
            SongMaps.ensure(this@PlaybackService, t)?.let { SongMaps.current.value = id to it }
        }
    }

    /** Повтор A–B: в последние мгновения отрезка ждём ровно столько, сколько осталось. */
    private fun checkAB(p: ExoPlayer) {
        val s = AbLoop.state.value
        val a = s.a ?: return
        val b = s.b ?: return
        if (!p.isPlaying || hand?.sounding == true) return
        val left = ((b - p.currentPosition) / p.playbackParameters.speed).toLong()
        if (left > 110) return
        handler.removeCallbacks(loopBack)
        if (left <= 0) p.seekTo(a) else handler.postDelayed(loopBack, left)
    }

    private val loopBack = Runnable {
        val s = AbLoop.state.value
        val p = mainPlayer
        if (p != null && s.on && p.isPlaying && p.currentPosition >= s.b!! - 40) p.seekTo(s.a!!)
    }

    // ---------- Место в очереди ----------

    private val saveNow = Runnable { mainPlayer?.let { ResumeStore.save(this, it) } }

    private fun saveSoon() {
        handler.removeCallbacks(saveNow)
        handler.postDelayed(saveNow, 700L)
    }

    // ---------- Будильник ----------

    private var alarmFrom = 0L
    private var alarmRampMs = 0L

    /** Включить музыку будильника. false — играть нечего. */
    private suspend fun ringAlarm(): Boolean {
        val p = mainPlayer ?: return false
        if (AlarmState.ringing.value && p.playWhenReady) return true
        val st = settingsRepo.settings.first()
        val list = library.alarmTracks(st)
        if (list.isEmpty()) return false
        SleepTimer.clear()
        alarmRampMs = st.alarmRampSec.coerceAtLeast(5) * 1000L
        alarmFrom = android.os.SystemClock.uptimeMillis()
        AlarmState.ringing.value = true
        ResumeStore.closed = false
        p.shuffleModeEnabled = false
        updateVolume()
        p.setMediaItems(list.map(library::playable), 0, 0L)
        p.prepare()
        p.play()
        return p.playWhenReady
    }

    private fun stopAlarm() {
        alarmFrom = 0L
        AlarmState.ringing.value = false
        mainPlayer?.pause()
        com.glow.player.alarm.AlarmNotice.cancel(this)
    }

    /** Кнопки в уведомлении: лайк, перемешивание, повтор. */
    private fun updateButtons(p: Player) {
        val s = session ?: return
        val st = latest
        if (st != null && !st.notifButtons) {
            s.setCustomLayout(ImmutableList.of())
            return
        }
        val liked = p.currentMediaItem?.mediaId?.let { id -> st?.favorites?.contains(id) } == true
        val like = CommandButton.Builder()
            .setDisplayName(if (liked) "Убрать из избранного" else "В избранное")
            .setIconResId(if (liked) R.drawable.ic_n_heart_on else R.drawable.ic_n_heart)
            .setSessionCommand(cmdLike)
            .build()
        val shuffle = CommandButton.Builder()
            .setDisplayName("Перемешать")
            .setIconResId(if (p.shuffleModeEnabled) R.drawable.ic_n_shuffle_on else R.drawable.ic_n_shuffle)
            .setSessionCommand(cmdShuffle)
            .build()
        val repeat = CommandButton.Builder()
            .setDisplayName("Повтор")
            .setIconResId(
                when (p.repeatMode) {
                    Player.REPEAT_MODE_ONE -> R.drawable.ic_n_repeat_one
                    Player.REPEAT_MODE_ALL -> R.drawable.ic_n_repeat_on
                    else -> R.drawable.ic_n_repeat
                },
            )
            .setSessionCommand(cmdRepeat)
            .build()
        // Набор кнопок выбирается в Настройках → Уведомление.
        val look = st?.look
        val buttons = listOfNotNull(
            like.takeIf { look?.notifLike != false },
            shuffle.takeIf { look?.notifShuffle != false },
            repeat.takeIf { look?.notifRepeat != false },
        )
        s.setCustomLayout(ImmutableList.copyOf(buttons))
    }

    // ---------- Выход звука и эквалайзер для каждого устройства ----------

    private fun kindOf(type: Int): String? = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Проводные"
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> "USB"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Динамик"
        else -> if (Build.VERSION.SDK_INT >= 31 && (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)) "Bluetooth" else null
    }

    private fun rank(kind: String) = when (kind) {
        "Bluetooth" -> 4
        "USB" -> 3
        "Проводные" -> 2
        else -> 1
    }

    private fun updateRoute() {
        val am = audioManager ?: return
        val outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { d ->
            val kind = kindOf(d.type) ?: return@mapNotNull null
            val name = if (kind == "Динамик") "Динамик телефона" else d.productName?.toString()?.ifBlank { null } ?: kind
            OutputDevice(key = "$kind:$name", name = name, kind = kind, id = d.id)
        }.distinctBy { it.key }
        AudioRoute.available.value = outs
        val pref = AudioRoute.preferredId.value
        val cur = outs.firstOrNull { it.id == pref } ?: outs.maxByOrNull { rank(it.kind) }
        val prevKey = AudioRoute.current.value?.key
        AudioRoute.current.value = cur
        if (cur != null && cur.key != prevKey) applyDeviceProfile(cur, announce = prevKey != null)
        applyBitPerfect()
    }

    // ---------- Bit-perfect на USB-ЦАП (Android 14+) ----------

    private var bitPerfectDevice: android.media.AudioDeviceInfo? = null
    private var bitPerfectRate = 0

    private fun applyBitPerfect() {
        if (Build.VERSION.SDK_INT < 34) return
        val am = audioManager ?: return
        val attrs = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build()
        val usb = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == android.media.AudioDeviceInfo.TYPE_USB_DEVICE || it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
        }
        val want = latest?.look?.bitPerfect == true && usb != null
        if (!want) {
            bitPerfectDevice?.let { d -> runCatching { am.clearPreferredMixerAttributes(attrs, d) } }
            bitPerfectDevice = null
            bitPerfectRate = 0
            AudioFx.bitPerfect = false
            AudioFx.bitPerfectInfo.value = null
            return
        }
        val rate = mainPlayer?.audioFormat?.sampleRate?.takeIf { it > 0 } ?: 44100
        if (bitPerfectDevice?.id == usb!!.id && bitPerfectRate == rate) return
        val pick = runCatching { am.getSupportedMixerAttributes(usb) }.getOrDefault(emptyList())
            .filter { it.mixerBehavior == android.media.AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
            // Ровно та частота, что у трека, и 16 бит — именно столько отдаёт декодер.
            .sortedWith(compareBy({ kotlin.math.abs(it.format.sampleRate - rate) }, { if (it.format.encoding == android.media.AudioFormat.ENCODING_PCM_16BIT) 0 else 1 }))
            .firstOrNull()
        if (pick == null) {
            com.glow.player.data.Diag.log("bitperfect", "ЦАП ${usb.productName} не поддерживает bit-perfect")
            AudioFx.bitPerfect = false
            AudioFx.bitPerfectInfo.value = "ЦАП не поддерживает bit-perfect"
            return
        }
        val ok = runCatching { am.setPreferredMixerAttributes(attrs, usb, pick) }.getOrDefault(false)
        bitPerfectDevice = if (ok) usb else null
        bitPerfectRate = if (ok) rate else 0
        AudioFx.bitPerfect = ok && pick.format.sampleRate == rate
        AudioFx.bitPerfectInfo.value = if (ok) "${usb.productName}: ${pick.format.sampleRate} Гц" + if (pick.format.sampleRate != rate) " (трек $rate Гц — с пересчётом)" else "" else "Android не включил bit-perfect"
    }

    /** 2.5: у наушников свой звук — включаем его; у остальных устройств играет общий. */
    private fun applyDeviceProfile(device: OutputDevice, announce: Boolean) {
        scope.launch {
            var own = false
            settingsRepo.update { st ->
                // Пока ждали записи, могли переключиться ещё раз.
                if (AudioRoute.current.value?.key != device.key) return@update st
                own = DeviceEq.has(st, device.key)
                DeviceEq.onConnect(st, device.key) ?: st
            }
            if (own && announce) PlaybackMessages.flow.tryEmit("Включён эквалайзер для «${device.name}»")
        }
    }

    private fun setOutput(id: Int) {
        val p = mainPlayer ?: return
        val dev = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull { it.id == id }
        p.setPreferredAudioDevice(dev)
        ghost?.setPreferredAudioDevice(dev)
        AudioRoute.preferredId.value = dev?.id
        updateRoute()
    }

    /**
     * Нормализация без тегов. 2.1: по EBU R128 (цель −18 LUFS, трек меряется в фоне один раз);
     * пока замера нет — подтягиваем громкость к средней по медиатеке.
     */
    private fun applyAutoGain(player: Player) {
        val id = player.currentMediaItem?.mediaId?.toLongOrNull()
        if (!AudioFx.autoLoudness || id == null || AudioFx.hasReplayGain) {
            AudioFx.autoGainDb = 0f
            AudioFx.r128Known = false
            return
        }
        val r128 = com.glow.player.data.R128Store.gainDb(id)
        if (r128 != null) {
            AudioFx.autoGainDb = r128
            AudioFx.r128Known = true
            measureR128(player)
            return
        }
        AudioFx.r128Known = false
        val feats = FeatureStore.features.value
        val f = feats[id]
        AudioFx.autoGainDb = if (f == null || f.energy <= 1e-4f) 0f else {
            val energies = feats.values.map { it.energy }.filter { it > 1e-4f }.sorted()
            val median = energies.getOrNull(energies.size / 2) ?: f.energy
            (20f * kotlin.math.log10(median / f.energy)).coerceIn(-8f, 6f)
        }
        measureR128(player)
    }

    /** Порядок для включённого перемешивания: случайный или, с «Умным миксом», по темпу. Играющий трек — первый. */
    private fun freshOrder(p: Player): GlowShuffleOrder {
        val n = p.mediaItemCount
        val feats = FeatureStore.features.value
        if (latest?.look?.tempoMix != true || feats.isEmpty()) return GlowShuffleOrder.startingWith(n, p.currentMediaItemIndex)
        return GlowShuffleOrder.of(
            com.glow.player.data.SmartMix.order(n, p.currentMediaItemIndex, { i ->
                val m = p.getMediaItemAt(i)
                val f = m.mediaId.toLongOrNull()?.let(feats::get)
                com.glow.player.data.SmartMix.Song(f?.bpm ?: 0f, f?.energy ?: 0f, m.mediaMetadata.artist?.toString().orEmpty())
            }),
        )
    }

    private var r128Job: kotlinx.coroutines.Job? = null

    /** Меряем текущий и следующий трек (по одному, в фоне); готово — применяем к текущему. */
    private fun measureR128(player: Player) {
        if (r128Job?.isActive == true) return
        val store = com.glow.player.data.R128Store
        val todo = listOfNotNull(
            player.currentMediaItem,
            player.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { player.getMediaItemAt(it) },
        ).mapNotNull { item ->
            val id = item.mediaId.toLongOrNull() ?: return@mapNotNull null
            // 2.2: треки Яндекса не меряем — файла на телефоне нет.
            if (com.glow.player.data.Yandex.isYm(id)) return@mapNotNull null
            val uri = item.localConfiguration?.uri ?: return@mapNotNull null
            (id to uri).takeIf { store.needs(id) }
        }
        if (todo.isEmpty()) return
        r128Job = scope.launch {
            for ((id, uri) in todo) store.ensure(this@PlaybackService, id, uri)
            // Пока мерили, трек мог смениться — применяем замер и, если нужно, меряем уже новый.
            r128Job = null
            applyAutoGain(player)
        }
    }

    private val musicAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    /**
     * 2.2: адрес `ym://track/<id>` (Яндекс Музыка) при открытии подменяется прямой ссылкой на файл.
     * ExoPlayer качает его потоком в память — на диск музыка не пишется. Остальные адреса как раньше.
     */
    private fun mediaSources(): DefaultMediaSourceFactory {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("Glow")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(20_000)
        val upstream = DefaultDataSource.Factory(this, http)
        val resolving = ResolvingDataSource.Factory(upstream) { spec ->
            if (spec.uri.scheme == com.glow.player.data.Yandex.SCHEME) {
                spec.withUri(Uri.parse(com.glow.player.data.Yandex.streamUrl(spec.uri)))
            } else spec
        }
        return DefaultMediaSourceFactory(resolving, GlowExtractors(this))
    }

    private fun renderers(analysis: Boolean) = object : DefaultRenderersFactory(this) {
        init {
            // FFmpeg подключается, только когда встроенный декодер телефона не справляется (ALAC, AC3, DTS, APE…).
            setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
        }

        // 2.4: песни концерта — это звук видеофайла; картинку и субтитры служба не декодирует.
        override fun buildVideoRenderers(
            context: Context, extensionRendererMode: Int, mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
            enableDecoderFallback: Boolean, eventHandler: Handler, eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
            allowedVideoJoiningTimeMs: Long, out: ArrayList<androidx.media3.exoplayer.Renderer>,
        ) = Unit

        override fun buildTextRenderers(
            context: Context, output: androidx.media3.exoplayer.text.TextOutput, outputLooper: android.os.Looper,
            extensionRendererMode: Int, out: ArrayList<androidx.media3.exoplayer.Renderer>,
        ) = Unit

        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean,
        ): AudioSink = DefaultAudioSink.Builder(context)
            // 1.11: отвод для визуализатора стоит первым — до эквалайзера; у «призрака» кроссфейда его нет.
            .setAudioProcessors(if (analysis) arrayOf<AudioProcessor>(PcmTapProcessor(), GlowAudioProcessor(analysis)) else arrayOf<AudioProcessor>(GlowAudioProcessor(analysis)))
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
    }

    // ---------- Кроссфейд ----------
    //
    // За N секунд до конца трека запускаем «призрачный» второй плеер с хвостом текущего трека,
    // а основной переключаем на следующий. Призрак затихает, основной нарастает.
    // Уведомление и управление остаются на основном плеере.

    private var mainPlayer: ExoPlayer? = null
    private var ghost: ExoPlayer? = null
    private var crossfading = false
    private var ticks = 0L

    private val crossfadeTick = object : Runnable {
        override fun run() {
            mainPlayer?.let { p ->
                checkSleep(p)
                checkAB(p)
                updateVolume()
                checkCrossfade(p)
                ticks++
                if (p.isPlaying) {
                    if (ticks % 10 == 0L && !ListenLog.uiAlive) {
                        ListenLog.tick(this@PlaybackService, p.currentMediaItem?.mediaId, p.duration, 1000L)
                    }
                    if (ticks % 50 == 0L) ResumeStore.save(this@PlaybackService, p)
                }
            }
            handler.postDelayed(this, 100L)
        }
    }

    /** Время таймера сна вышло. */
    private fun checkSleep(p: ExoPlayer) {
        val at = SleepTimer.state.value.at ?: return
        if (System.currentTimeMillis() < at) return
        p.pause()
        SleepTimer.clear()
    }

    private fun checkCrossfade(p: ExoPlayer) {
        val sec = AudioFx.crossfadeSec
        // Этот трек по таймеру сна последний — следующий не подмешиваем.
        if (SleepTimer.state.value.tracksLeft == 1) return
        // Песня в руках или повторяется отрезок — следующий трек сейчас не нужен.
        if (hand?.sounding == true || AbLoop.state.value.on) return
        if (sec <= 0 || ghost != null || !p.isPlaying || !p.hasNextMediaItem()) return
        if (p.repeatMode == Player.REPEAT_MODE_ONE) return
        val dur = p.duration
        if (dur <= 0 || dur < sec * 3000L) return
        val remain = dur - p.currentPosition
        if (remain > sec * 1000L || remain < 300L) return
        val cur = p.currentMediaItem ?: return
        if (!AudioFx.crossfadeInAlbum) {
            val next = p.getMediaItemAt(p.nextMediaItemIndex)
            val a = cur.mediaMetadata.albumTitle?.toString().orEmpty()
            val b = next.mediaMetadata.albumTitle?.toString().orEmpty()
            if (a.isNotBlank() && a == b) return // внутри альбома — gapless без кроссфейда
        }
        val fadeMs = remain.coerceAtMost(sec * 1000L)
        val g = ExoPlayer.Builder(this, renderers(analysis = false))
            .setMediaSourceFactory(mediaSources())
            .setAudioAttributes(musicAttributes, /* handleAudioFocus = */ false)
            .build()
        g.setMediaItem(cur, p.currentPosition)
        g.playbackParameters = p.playbackParameters
        audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull { it.id == AudioRoute.preferredId.value }
            ?.let { g.setPreferredAudioDevice(it) }
        ghost = g
        gains[FADE_GHOST] = gains[FADE_MAIN]
        updateVolume()
        g.prepare()
        g.play()
        gains[FADE_MAIN] = 0f
        updateVolume()
        crossfading = true
        p.seekToNextMediaItem()
        crossfading = false
        fade(FADE_GHOST, 1f, 0f, fadeMs)
        fade(FADE_MAIN, 0f, 1f, fadeMs, onEnd = { stopGhost(p) })
    }

    private fun stopGhost(p: ExoPlayer) {
        ghost?.let {
            it.stop()
            it.release()
        }
        ghost = null
        fade(FADE_MAIN, 1f, 1f, 0L)
    }

    // ---------- Громкость ----------
    //
    // Плавный старт, кроссфейд, приглушение, таймер сна и будильник меняют громкость независимо:
    // у каждого свой множитель, плеер получает произведение — они не перебивают друг друга.

    private val gains = floatArrayOf(1f, 1f, 1f, 1f)
    private val fadeTokens = IntArray(4)

    private fun updateVolume() {
        val p = mainPlayer ?: return
        val alarm = if (alarmFrom == 0L) 1f else {
            val t = ((android.os.SystemClock.uptimeMillis() - alarmFrom).toFloat() / alarmRampMs).coerceIn(0f, 1f)
            if (t >= 1f) alarmFrom = 0L
            t * t
        }
        val common = gains[FADE_DUCK] * SleepTimer.gain(System.currentTimeMillis()) * alarm
        hand?.volume = common
        val main = gains[FADE_MAIN] * gains[FADE_HAND] * common
        if (p.volume != main) p.volume = main
        ghost?.let { it.volume = gains[FADE_GHOST] * common }
    }

    /** Плавно изменить один множитель громкости. Новое изменение того же множителя отменяет прошлое. */
    private fun fade(slot: Int, from: Float, to: Float, durationMs: Long, onEnd: () -> Unit = {}) {
        val token = ++fadeTokens[slot]
        gains[slot] = if (durationMs <= 0) to else from
        updateVolume()
        if (durationMs <= 0) return
        val start = android.os.SystemClock.uptimeMillis()
        val step = object : Runnable {
            override fun run() {
                if (token != fadeTokens[slot]) return
                val t = ((android.os.SystemClock.uptimeMillis() - start).toFloat() / durationMs).coerceIn(0f, 1f)
                // Мягкая кривая: ухо воспринимает громкость нелинейно.
                val eased = t * t * (3f - 2f * t)
                gains[slot] = from + (to - from) * eased
                updateVolume()
                if (t < 1f) handler.postDelayed(this, 30L) else onEnd()
            }
        }
        handler.post(step)
    }

    // ---------- Кнопка гарнитуры: 1, 2 и 3 нажатия ----------

    private val handler = Handler(Looper.getMainLooper())
    private var presses = 0
    private val resolvePresses = Runnable {
        val p = session?.player
        val count = presses
        presses = 0
        if (p == null) return@Runnable
        when (count) {
            1 -> when {
                p.isPlaying -> p.pause()
                p.mediaItemCount == 0 -> scope.launch {
                    val q = savedQueue() ?: return@launch
                    p.setMediaItems(q.mediaItems, q.startIndex, q.startPositionMs)
                    p.prepare()
                    p.play()
                }
                else -> {
                    p.prepare()
                    p.play()
                }
            }
            2 -> runAction(p, AudioFx.headsetDouble)
            else -> runAction(p, AudioFx.headsetTriple)
        }
    }

    private fun handleMediaButton(intent: Intent): Boolean {
        val event: KeyEvent = (if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
        }) ?: return false
        val code = event.keyCode
        if (code != KeyEvent.KEYCODE_HEADSETHOOK && code != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            presses++
            handler.removeCallbacks(resolvePresses)
            handler.postDelayed(resolvePresses, if (presses >= 3) 0L else 420L)
        }
        return true
    }

    private fun runAction(p: Player, action: HeadsetAction) {
        when (action) {
            HeadsetAction.NEXT -> p.seekToNext()
            HeadsetAction.PREVIOUS -> p.seekToPrevious()
            HeadsetAction.FORWARD -> p.seekTo((p.currentPosition + 10_000).let { if (p.duration > 0) it.coerceAtMost(p.duration) else it })
            HeadsetAction.REWIND -> p.seekTo((p.currentPosition - 10_000).coerceAtLeast(0))
            HeadsetAction.NOTHING -> Unit
        }
    }

    // ---------- Наушники подключили — продолжаем ----------

    private var audioManager: AudioManager? = null
    private val headphoneTypes = setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        26, // TYPE_BLE_HEADSET (Android 12+): наушники с Bluetooth LE Audio
    )
    private var deviceCallbackReady = false
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            if (removedDevices.any { it.id == AudioRoute.preferredId.value }) {
                AudioRoute.preferredId.value = null
                mainPlayer?.setPreferredAudioDevice(null)
            }
            updateRoute()
        }

        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            // Первый вызов приходит сразу при регистрации со списком уже подключённых — его пропускаем.
            updateRoute()
            if (!deviceCallbackReady) {
                deviceCallbackReady = true
                return
            }
            if (!AudioFx.resumeOnConnect) return
            if (addedDevices.none { it.isSink && it.type in headphoneTypes }) return
            val p = session?.player ?: return
            if (p.mediaItemCount == 0 || p.isPlaying) return
            // Небольшая пауза: Bluetooth-маршрут звука переключается не мгновенно.
            handler.postDelayed({
                p.prepare()
                p.play()
            }, 900L)
        }
    }

    /** В самом файле есть тег ReplayGain. */
    private var trackHasGain = false

    private fun readStreamInfo(player: Player, tracks: Tracks) {
        var info: StreamInfo? = null
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO || !group.isSelected) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSelected(i)) continue
                val f = group.getTrackFormat(i)
                var rg: Float? = null
                var lyrics: String? = null
                f.metadata?.let { m ->
                    for (j in 0 until m.length()) {
                        when (val e = m.get(j)) {
                            is androidx.media3.extractor.metadata.id3.BinaryFrame ->
                                if (e.id == "USLT" || e.id == "SYLT") lyrics = lyrics ?: decodeUslt(e.data)
                            is VorbisComment -> {
                                if (e.key.equals("REPLAYGAIN_TRACK_GAIN", ignoreCase = true)) rg = parseGain(e.value)
                                if (e.key.equals("LYRICS", true) || e.key.equals("UNSYNCEDLYRICS", true)) lyrics = lyrics ?: e.value
                            }
                            is TextInformationFrame ->
                                if (e.id == "TXXX" && e.description.equals("REPLAYGAIN_TRACK_GAIN", ignoreCase = true)) {
                                    rg = parseGain(e.values.firstOrNull())
                                }
                        }
                    }
                }
                val mid = player.currentMediaItem?.mediaId.orEmpty()
                LyricsBus.embedded.value = lyrics?.takeIf { it.isNotBlank() }?.let { EmbeddedLyrics(mid, it) }
                info = StreamInfo(
                    mediaId = player.currentMediaItem?.mediaId.orEmpty(),
                    mime = f.sampleMimeType,
                    sampleRate = f.sampleRate,
                    channels = f.channelCount,
                    bitrate = f.bitrate,
                    replayGainDb = rg,
                )
            }
        }
        AudioFx.replayGainDb = info?.replayGainDb?.coerceIn(-15f, 10f) ?: 0f
        trackHasGain = info?.replayGainDb != null
        AudioFx.hasReplayGain = info?.replayGainDb != null && AudioFx.replayGainEnabled
        AudioFx.setStreamInfo(info)
        applyAutoGain(player)
    }

    /** Кадр ID3 USLT: кодировка (1 байт), язык (3), описание до нуля, дальше текст. */
    private fun decodeUslt(data: ByteArray): String? {
        if (data.size < 5) return null
        val charset = when (data[0].toInt()) {
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.ISO_8859_1
        }
        val wide = data[0].toInt() == 1 || data[0].toInt() == 2
        var i = 4
        if (wide) {
            while (i + 1 < data.size && !(data[i].toInt() == 0 && data[i + 1].toInt() == 0)) i += 2
            i += 2
        } else {
            while (i < data.size && data[i].toInt() != 0) i++
            i += 1
        }
        if (i >= data.size) return null
        return runCatching { String(data, i, data.size - i, charset).trim('\u0000', ' ', '\n') }.getOrNull()
    }

    private fun parseGain(text: String?): Float? =
        text?.trim()?.removeSuffix("dB")?.removeSuffix("db")?.trim()?.replace(',', '.')?.toFloatOrNull()

    private fun publishNowPlaying(player: Player) {
        val item = player.currentMediaItem
        NowPlaying.state.value = item?.let {
            NowPlayingInfo(
                trackId = it.mediaId.toLongOrNull() ?: 0L,
                uri = it.localConfiguration?.uri ?: Uri.EMPTY,
                title = it.mediaMetadata.title?.toString() ?: "",
                artist = it.mediaMetadata.artist?.toString() ?: "",
                isPlaying = player.isPlaying,
            )
        }
        scope.launch { runCatching { GlowWidget.refresh(this@PlaybackService) } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    companion object {
        const val CMD_LIKE = "glow.like"
        const val CMD_SHUFFLE = "glow.shuffle"
        const val CMD_REPEAT = "glow.repeat"
        const val CMD_OUTPUT = "glow.output"

        /** Столько файлов подряд не открылось — останавливаемся. */
        private const val MAX_FAILURES = 10

        // Множители громкости: основной плеер, хвост прошлого трека при кроссфейде, приглушение.
        private const val FADE_MAIN = 0
        private const val FADE_GHOST = 1
        private const val FADE_DUCK = 2
        /** Плеер молчит, пока звучит «Рука». */
        private const val FADE_HAND = 3
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    // ---------- Аудиофокус: звонки, уведомления, другие плееры ----------

    private var focusRequest: android.media.AudioFocusRequest? = null
    private var resumeOnGain = false
    private var ducked = false
    /** Пауза, которую ставим мы сами из-за потери фокуса (а не человек). */
    private var focusPause = false

    /** Пауза на время звонка: фокус держим, чтобы узнать, когда звонок закончится. */
    private fun pauseForFocus(p: ExoPlayer) {
        if (!p.playWhenReady) return
        focusPause = true
        p.pause()
        resumeOnGain = true
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change -> handler.post { onFocusChange(change) } }

    private fun requestFocus(): Boolean {
        val am = audioManager ?: return true
        // «Играть вместе с другими»: фокус не забираем.
        if (latest?.mixWithOthers == true) return true
        val req = focusRequest ?: android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            // Приглушение делаем сами — так его можно заменить паузой или выключить.
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(focusListener, handler)
            .build()
            .also { focusRequest = it }
        return am.requestAudioFocus(req) != AudioManager.AUDIOFOCUS_REQUEST_FAILED
    }

    private fun abandonFocus() {
        val req = focusRequest ?: return
        audioManager?.abandonAudioFocusRequest(req)
    }

    private fun onFocusChange(change: Int) {
        val p = mainPlayer ?: return
        val st = latest
        when (change) {
            // Другое приложение начало играть музыку надолго.
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnGain = false
                hand?.drop()
                p.pause()
            }
            // Звонок, голосовой помощник, запись голосового.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hand?.drop()
                if (st?.callAction == com.glow.player.data.CallAction.PAUSE) p.pause() else pauseForFocus(p)
            }
            // Уведомление, навигатор.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> when (st?.duckAction) {
                com.glow.player.data.DuckAction.PAUSE -> pauseForFocus(p)
                com.glow.player.data.DuckAction.IGNORE -> Unit
                else -> {
                    ducked = true
                    fade(FADE_DUCK, 0.25f, 0.25f, 0L)
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (ducked) {
                    ducked = false
                    fade(FADE_DUCK, gains[FADE_DUCK], 1f, 400L)
                }
                if (resumeOnGain) {
                    resumeOnGain = false
                    p.play()
                }
            }
        }
    }

    override fun onDestroy() {
        Hand.control = null
        hand?.close()
        hand = null
        SongMaps.current.value = null
        AbLoop.clear()
        ServiceBridge.shuffleOrder = null
        ServiceBridge.pauseMusic = null
        AlarmState.start = null
        AlarmState.stop = null
        AlarmState.ringing.value = false
        SleepTimer.clear()
        abandonFocus()
        ListenLog.flush(this)
        mainPlayer?.let { ResumeStore.save(this, it) }
        mainPlayer?.let { stopGhost(it) }
        mainPlayer = null
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        audioManager?.unregisterAudioDeviceCallback(deviceCallback)
        session?.run {
            player.release()
            release()
        }
        session = null
        NowPlaying.state.value = null
        super.onDestroy()
    }
}
