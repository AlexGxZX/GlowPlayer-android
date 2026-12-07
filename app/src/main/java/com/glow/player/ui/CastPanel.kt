package com.glow.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.cast.CastKind

/** Трансляция: список устройств в сети и пульт, пока музыка играет на ТВ/колонке. */
@Composable
fun CastPanel(vm: MainViewModel, visible: Boolean, onDismiss: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val devices by vm.cast.devices.collectAsStateWithLifecycle()
    val scanning by vm.cast.scanning.collectAsStateWithLifecycle()
    val state by vm.cast.state.collectAsStateWithLifecycle()
    if (visible) DisposableEffect(Unit) {
        vm.cast.startDiscovery()
        onDispose { vm.cast.stopDiscovery() }
    }
    BottomPanel(visible, onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Трансляция", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Text("Телевизоры, колонки и Chromecast в той же сети Wi-Fi", color = t.muted, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
        }
        val s = state
        if (s != null) {
            // Пульт.
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text("Играет на «${s.device.name}»", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(s.track?.let { "${it.artist} — ${it.title}" } ?: "—", color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                val dur = s.durationMs.coerceAtLeast(1)
                AccentSlider(s.positionMs.toFloat() / dur, 0f..1f, onValueChangeFinished = null) { f -> vm.cast.seek((f * dur).toLong()) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatTime(s.positionMs), color = t.muted, fontSize = 12.sp)
                    Text(formatTime(s.durationMs), color = t.muted, fontSize = 12.sp)
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.Rounded.SkipPrevious, "Предыдущий", vm.cast::previous, background = t.surface)
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(t.primaryButton).clickable { vm.cast.togglePlay() },
                        contentAlignment = Alignment.Center,
                    ) { Icon(if (s.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = t.onPrimaryButton, modifier = Modifier.size(34.dp)) }
                    RoundIconButton(Icons.Rounded.SkipNext, "Следующий", vm.cast::next, background = t.surface)
                }
            }
            MenuItem(Icons.Rounded.PhoneAndroid, "Продолжить на телефоне", "С того же места") { vm.stopCast(resumeHere = true); onDismiss() }
            MenuItem(Icons.Rounded.CastConnected, "Отключиться", "Остановить на устройстве") { vm.stopCast(resumeHere = false); onDismiss() }
            return@BottomPanel
        }
        devices.forEach { d ->
            MenuItem(
                if (d.kind == CastKind.CHROMECAST) Icons.Rounded.Cast else if (d.name.contains("tv", true) || d.name.contains("тв", true)) Icons.Rounded.Tv else Icons.Rounded.Speaker,
                d.name, d.kind.title,
            ) { vm.castTo(d) }
        }
        if (devices.isEmpty()) {
            Text(
                if (scanning) "Ищу устройства…" else "Ничего не нашлось. Проверь, что телефон и устройство в одной сети Wi-Fi и на ТВ включён DLNA / «Обмен контентом».",
                color = t.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
        MenuItem(Icons.Rounded.Refresh, if (scanning) "Поиск…" else "Искать ещё раз") { vm.cast.startDiscovery() }
    }
}

/** Полоска сверху, пока идёт трансляция. */
@Composable
fun CastBar(vm: MainViewModel, onOpen: () -> Unit) {
    val ui = LocalUi.current
    val state by vm.cast.state.collectAsStateWithLifecycle()
    val s = state ?: return
    Row(
        Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(16.dp))
            .background(ui.accent.copy(alpha = 0.9f)).clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.CastConnected, null, tint = ui.t.onPrimaryButton, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text("${s.device.name} · ${s.track?.title.orEmpty()}", color = ui.t.onPrimaryButton, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
