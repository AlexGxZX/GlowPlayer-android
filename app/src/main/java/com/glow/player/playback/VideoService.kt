package com.glow.player.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.glow.player.R

/**
 * 2.3: служба видео — уведомление, кнопки гарнитуры и работа в фоне («Только звук»).
 * Плеер живёт в [VideoEngine], у службы своя сессия (id «glow_video») и своё уведомление,
 * чтобы не мешать музыкальной сессии [PlaybackService].
 */
@OptIn(UnstableApi::class)
class VideoService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(NOTIFICATION_ID)
                .setChannelId(CHANNEL_ID)
                .setChannelName(R.string.video_channel)
                .build(),
        )
        val player = VideoEngine.current()
        if (player == null) {
            stopSelf()
            return
        }
        val open = PendingIntent.getActivity(
            this,
            2,
            VideoEngine.openIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val s = MediaSession.Builder(this, player)
            .setId(SESSION_ID)
            .setSessionActivity(open)
            .build()
        session = s
        addSession(s)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // На всякий случай: сессия всегда ведёт текущий плеер видео.
        val p = VideoEngine.current()
        val s = session
        if (p != null && s != null && s.player !== p) s.player = p
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Смахнули Glow из недавних: видео на паузе — закрываемся, играет «Только звук» — играем дальше.
        val p = session?.player
        if (p == null || !p.playWhenReady) {
            VideoEngine.close(this)
        }
    }

    override fun onDestroy() {
        session?.let {
            removeSession(it)
            it.release()
        }
        session = null
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 2302
        private const val CHANNEL_ID = "glow_video"
        private const val SESSION_ID = "glow_video"

        fun start(context: Context) {
            runCatching { context.startService(Intent(context, VideoService::class.java)) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, VideoService::class.java)) }
        }
    }
}
