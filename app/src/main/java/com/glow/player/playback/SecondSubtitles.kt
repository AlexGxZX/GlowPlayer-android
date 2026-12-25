package com.glow.player.playback

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.text.TextRenderer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * 2.4: вторая дорожка субтитров под первой (перевод). ExoPlayer показывает только одну,
 * поэтому рядом идёт маленький плеер без звука и картинки: он читает из того же файла один текст
 * и держится за часами основного.
 */
@OptIn(UnstableApi::class)
internal class SecondSubtitles {
    private val _cues = MutableStateFlow<List<String>>(emptyList())
    val cues: StateFlow<List<String>> = _cues

    private val handler = Handler(Looper.getMainLooper())
    private var context: Context? = null
    private var main: ExoPlayer? = null
    private var text: ExoPlayer? = null

    private val follow = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = sync(force = true)
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) = sync(force = true)
        override fun onPlaybackParametersChanged(p: androidx.media3.common.PlaybackParameters) = sync(force = false)
    }

    private val drift = object : Runnable {
        override fun run() {
            sync(force = false)
            handler.postDelayed(this, 1_000L)
        }
    }

    fun attach(ctx: Context, player: ExoPlayer) {
        context = ctx
        main = player
        player.addListener(follow)
    }

    private fun sync(force: Boolean) {
        val m = main ?: return
        val t = text ?: return
        if (t.playbackParameters != m.playbackParameters) t.playbackParameters = m.playbackParameters
        if (force || abs(t.currentPosition - m.currentPosition) > 250) t.seekTo(m.currentPosition)
        t.playWhenReady = m.isPlaying
    }

    /** Показать дорожку [index] группы [group] этого же файла; null — убрать. */
    fun show(item: MediaItem?, group: TrackGroup?, index: Int) {
        handler.removeCallbacks(drift)
        text?.release()
        text = null
        _cues.value = emptyList()
        val ctx = context ?: return
        val m = main ?: return
        if (item == null || group == null) return
        val only = RenderersFactory { _, _, _, output, _ -> arrayOf(TextRenderer(output, Looper.getMainLooper())) }
        val load = DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 8_000, 250, 500).build()
        val t = ExoPlayer.Builder(ctx, only).setLoadControl(load).build()
        t.trackSelectionParameters = t.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group, index))
            .build()
        t.addListener(object : Player.Listener {
            override fun onCues(cueGroup: CueGroup) { _cues.value = plain(cueGroup) }
        })
        t.setMediaItem(item, m.currentPosition)
        t.prepare()
        text = t
        sync(force = false)
        handler.postDelayed(drift, 1_000L)
    }
}

/** Строки субтитров без разметки. */
internal fun plain(g: CueGroup): List<String> = g.cues.mapNotNull { it.text?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
