package com.glow.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.PlayerUi

/**
 * Режим автомобиля: огромные кнопки, крупный текст, экран не гаснет.
 * Всё нажимается не глядя — по три зоны на ряд.
 */
@Composable
fun CarScreen(vm: MainViewModel, player: PlayerUi, onExit: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val pos by vm.position.collectAsStateWithLifecycle()
    val track = player.current
    val liked = track != null && track.id.toString() in settings.favorites
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Авто", color = Color.White.copy(alpha = 0.5f), fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Icon(
                    Icons.Rounded.Close, "Выйти из режима", tint = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(28.dp)).clickable(role = Role.Button, onClick = onExit).padding(14.dp),
                )
            }
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                CoverArt(track, Modifier.size(if (landscape) 160.dp else 120.dp), RoundedCornerShape(18.dp), size = 400)
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track?.title ?: "Ничего не играет", color = Color.White, fontSize = 30.sp, lineHeight = 34.sp,
                        fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Text(track?.artist.orEmpty(), color = Color.White.copy(alpha = 0.65f), fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.15f))) {
                        Box(Modifier.fillMaxWidth(pos.fraction).fillMaxHeight().background(ui.accent))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().weight(1.1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CarButton(Icons.Rounded.SkipPrevious, "Назад", Modifier.weight(1f), vm::previous)
                CarButton(if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Играть", Modifier.weight(1.3f), vm::togglePlay, primary = true)
                CarButton(Icons.Rounded.SkipNext, "Дальше", Modifier.weight(1f), vm::next)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().height(86.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CarButton(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Избранное", Modifier.weight(1f), { track?.let(vm::toggleFavorite) })
                CarButton(Icons.Rounded.Shuffle, "Перемешать", Modifier.weight(1f), vm::toggleShuffle, active = player.shuffle)
            }
        }
    }
}

@Composable
private fun CarButton(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit, primary: Boolean = false, active: Boolean = false) {
    val ui = LocalUi.current
    Box(
        modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(24.dp))
            .background(if (primary) ui.accent else Color.White.copy(alpha = if (active) 0.22f else 0.09f))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = if (primary) Color.Black else if (active) ui.accent else Color.White, modifier = Modifier.size(if (primary) 72.dp else 52.dp).likeBeat(icon))
    }
}
