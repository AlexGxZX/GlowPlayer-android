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
        handle(intent)
        setContent { GlowApp() }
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
            intent.data?.scheme == "glow"
        if (interesting) IntentBus.pending.value = intent
    }
}
