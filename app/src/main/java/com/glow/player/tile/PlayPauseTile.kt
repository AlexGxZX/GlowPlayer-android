package com.glow.player.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.glow.player.MainActivity
import com.glow.player.playback.PlaybackService
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

/**
 * Плитка «Glow» в шторке быстрых настроек.
 * Тап — пауза/продолжить, подпись — текущий трек, долгий тап — открыть приложение.
 */
class PlayPauseTile : TileService() {

    private val scope = MainScope()
    private var controller: MediaController? = null
    private var connectJob: kotlinx.coroutines.Job? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    override fun onStartListening() {
        super.onStartListening()
        connectJob?.cancel()
        connectJob = scope.launch {
            runCatching {
                val token = SessionToken(this@PlayPauseTile, ComponentName(this@PlayPauseTile, PlaybackService::class.java))
                val future = MediaController.Builder(this@PlayPauseTile, token).buildAsync()
                val c = try {
                    future.await()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    // Шторку закрыли раньше, чем подключились: иначе соединение осталось бы висеть.
                    MediaController.releaseFuture(future)
                    throw e
                }
                controller?.release()
                controller = c
                c.addListener(listener)
            }
            refresh()
        }
    }

    override fun onStopListening() {
        connectJob?.cancel()
        controller?.removeListener(listener)
        controller?.release()
        controller = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val c = controller
        if (c == null || c.mediaItemCount == 0) {
            openApp()
            return
        }
        if (c.isPlaying) c.pause() else {
            c.prepare()
            c.play()
        }
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val c = controller
        val title = c?.mediaMetadata?.title?.toString()
        tile.label = "Glow"
        tile.state = if (c?.isPlaying == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                title.isNullOrBlank() -> "Нет трека"
                else -> title
            }
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
