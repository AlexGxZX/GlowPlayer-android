package com.glow.player.ui

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerInputScope
import com.glow.player.data.SongMaps
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

// Glow X: живые кнопки — громкость щёлкает, перемотка цепляется за припев, лайк бьётся.

object LiveButtons {
    @Volatile var on = true

    /** Кнопка громкости: щелчок на каждом делении, упор — в крайнем положении. */
    fun volumeKey(context: Context, event: KeyEvent) {
        if (!on || event.action != KeyEvent.ACTION_DOWN) return
        val up = when (event.keyCode) { KeyEvent.KEYCODE_VOLUME_UP -> true; KeyEvent.KEYCODE_VOLUME_DOWN -> false; else -> return }
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val now = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        // Громкость поменяется уже после нас. В упоре при удержании — один удар, а не дробь.
        if (now == if (up) max else 0) { if (event.repeatCount == 0) Buzz.play(Buzz.Touch.THUD) }
        else Buzz.play(Buzz.Touch.TICK, 0.35f + 0.65f * now / max.coerceAtLeast(1))
    }
}

/** Перемотка цепляется за начало припева: рядом с ним ручка сама встаёт точно и щёлкает. */
internal class ChorusSnap {
    private var held = -1f

    /** [f] — место пальца 0…1 на полосе шириной [width] точек экрана. */
    fun at(f: Float, width: Int, density: Float): Float {
        val map = SongMaps.current.value?.second
        if (!LiveButtons.on || map == null || map.duration <= 0f || width <= 0) return f
        val pull = 8f * density / width
        val hit = map.choruses.map { it / map.duration }.minByOrNull { abs(it - f) }?.takeIf { abs(it - f) < pull }
        if (hit != null && hit != held) Buzz.play(Buzz.Touch.SNAP)
        held = hit ?: -1f
        return hit ?: f
    }
}

/** Протяжка по полосе прогресса, которая перематывает сразу. */
internal suspend fun PointerInputScope.dragSeek(onSeek: (Float) -> Unit) {
    val snap = ChorusSnap()
    var last = -1f
    detectHorizontalDragGestures(onDragEnd = { last = -1f }, onDragCancel = { last = -1f }) { c, _ ->
        c.consume()
        val f = snap.at((c.position.x / size.width).coerceIn(0f, 1f), size.width, density)
        // Зацепились за припев: перематывать туда на каждое дрожание пальца незачем.
        if (f != last) onSeek(f)
        last = f
    }
}

/** Лайк, который поставил человек, а не смена трека. */
object LikePulse {
    @Volatile private var at = 0L
    @Volatile private var buzzed = 0L
    val fresh: Boolean get() = SystemClock.uptimeMillis() - at < 900

    fun mark() { at = SystemClock.uptimeMillis() }

    /** Два удара в ладонь. Обложка и кнопка могут попросить одновременно — бьётся один раз. */
    suspend fun beat() {
        val now = SystemClock.uptimeMillis()
        if (now - buzzed < 700) return
        buzzed = now
        Buzz.play(Buzz.Touch.THUD, 0.7f)
        if (!LiveButtons.on) return
        delay(170)
        Buzz.play(Buzz.Touch.THUD)
    }
}

/** Два толчка подряд, как у сердца: 0 — покой, 1 — вершина. */
internal fun heartCurve(p: Float): Float = when {
    p < 0.22f -> sin(p / 0.22f * PI).toFloat() * 0.8f
    p < 0.30f -> 0f
    p < 0.60f -> sin((p - 0.30f) / 0.30f * PI).toFloat()
    else -> 0f
}

/** Сердце на кнопке бьётся, когда песню добавили в избранное. */
@Composable
internal fun Modifier.likeBeat(icon: ImageVector): Modifier {
    val full = icon == Icons.Rounded.Favorite
    val was = remember { booleanArrayOf(full) }
    val p = remember { mutableFloatStateOf(0f) }
    val move = LocalUi.current.animations
    LaunchedEffect(full) {
        val turnedOn = full && !was[0]
        was[0] = full
        if (!turnedOn || !LikePulse.fresh || !LiveButtons.on) { p.floatValue = 0f; return@LaunchedEffect }
        coroutineScope {
            launch { LikePulse.beat() }
            if (move) animate(0f, 1f, animationSpec = tween(620)) { v, _ -> p.floatValue = v }
            p.floatValue = 0f
        }
    }
    return graphicsLayer {
        val s = 1f + 0.34f * heartCurve(p.floatValue)
        scaleX = s
        scaleY = s
    }
}
