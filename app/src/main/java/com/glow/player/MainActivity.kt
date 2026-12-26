package com.glow.player

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.glow.player.alarm.AlarmScheduler
import com.glow.player.ui.GlowApp
import kotlinx.coroutines.flow.MutableStateFlow

/** Интенты извне (будильник, голосовой поиск, виджеты) — их разбирает интерфейс. */
object IntentBus {
    val pending = MutableStateFlow<Intent?>(null)
    const val EXTRA_PLAYLIST = "glow_playlist"
    const val EXTRA_OPEN_PLAYER = "glow_open_player"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Журнал ошибок и подвисаний (хранится только на телефоне).
        com.glow.player.data.Diag.init(applicationContext)
        com.glow.player.data.Diag.startFrameMonitor()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        // Окно пересоздали или открыли из недавних: Android повторно отдаёт старый интент —
        // будильник или «Открыть с помощью» не должны сработать второй раз.
        val replay = savedInstanceState != null || (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (!replay) handle(intent)
        // 2.3: видео в окне «картинка в картинке».
        com.glow.player.playback.VideoEngine.enterPip = { enterVideoPip() }
        addOnPictureInPictureModeChangedListener { info ->
            com.glow.player.playback.VideoEngine.inPip.value = info.isInPictureInPictureMode
        }
        setContent { GlowApp() }
        com.glow.player.data.SpeedLog.attach(this)
    }

    override fun onStop() {
        com.glow.player.data.SpeedLog.save(this)
        super.onStop()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val v = com.glow.player.playback.VideoEngine
        if (v.screenVisible && v.state.value.playing && !v.state.value.audioOnly && v.autoPip(this)) enterVideoPip()
    }

    override fun onDestroy() {
        com.glow.player.data.SpeedLog.detach(this)
        com.glow.player.playback.VideoEngine.enterPip = null
        super.onDestroy()
    }

    private fun enterVideoPip() {
        if (Build.VERSION.SDK_INT < 26) return
        val st = com.glow.player.playback.VideoEngine.state.value
        val w = if (st.width > 0) (st.width * st.pixelRatio).toInt().coerceAtLeast(1) else 16
        val h = if (st.height > 0) st.height else 9
        // Android принимает соотношение сторон только от 1:2.39 до 2.39:1.
        val ratio = (w.toFloat() / h).coerceIn(1f / 2.39f, 2.39f)
        val params = android.app.PictureInPictureParams.Builder()
            .setAspectRatio(android.util.Rational((ratio * 1000).toInt(), 1000))
            .build()
        runCatching { enterPictureInPictureMode(params) }
            .onFailure { com.glow.player.data.Diag.log("видео", "PiP: ${it.message}") }
    }

    /** Glow X: щелчки на делениях громкости. Саму громкость меняет система, как и раньше. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        com.glow.player.ui.LiveButtons.volumeKey(this, event)
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        if (intent.getBooleanExtra(AlarmScheduler.EXTRA_ALARM, false)) {
            // Будильник: показываемся поверх экрана блокировки и включаем экран.
            if (Build.VERSION.SDK_INT >= 27) {
                setShowWhenLocked(true)
                setTurnScreenOn(true)
            } else {
                @Suppress("DEPRECATION")
                window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
            }
        }
        val interesting = intent.getBooleanExtra(AlarmScheduler.EXTRA_ALARM, false) ||
            intent.action == android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH ||
            intent.hasExtra(IntentBus.EXTRA_PLAYLIST) ||
            intent.hasExtra(com.glow.player.flow.FlowBackground.EXTRA_FLOW) ||
            intent.getBooleanExtra(IntentBus.EXTRA_OPEN_PLAYER, false) ||
            // 2.3: «Музыка под погоду» из NovaPrism.
            intent.getBooleanExtra(com.glow.player.data.NovaWeather.EXTRA_WEATHER_MIX, false) ||
            // 2.3: уведомление видео и «Открыть с помощью Glow» (музыка и видео).
            intent.getBooleanExtra(com.glow.player.playback.VideoEngine.EXTRA_OPEN_VIDEO, false) ||
            (intent.action == Intent.ACTION_VIEW && intent.data != null) ||
            intent.data?.scheme == "glow"
        if (interesting) IntentBus.pending.value = intent
    }
}
