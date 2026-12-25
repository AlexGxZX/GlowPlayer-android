package com.glow.player.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.data.AppSettings
import com.glow.player.playback.DeviceEq
import com.glow.player.playback.EqProfile
import com.glow.player.playback.OutputDevice

/** 2.5: чей звук сейчас настраиваем — общий или этих наушников. Сверху экрана эквалайзера. */
@Composable
fun DeviceEqCard(settings: AppSettings, device: OutputDevice?, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val own = DeviceEq.has(settings, device?.key)
    val others = DeviceEq.own(settings).filter { it != device?.key }
    var listOpen by remember { mutableStateOf(false) }
    Card {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Headphones, null, tint = if (own) ui.accentText else t.muted, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                RowTitle("Свой звук для этого устройства")
                Text(
                    when {
                        device == null -> "Включи музыку, и Glow увидит, на чём она играет"
                        own -> "«${device.name}»: всё ниже запоминается только для этого устройства"
                        others.isNotEmpty() -> "«${device.name}»: сейчас общий звук"
                        else -> "«${device.name}»: сейчас звук один на все устройства"
                    },
                    color = t.muted, fontSize = 12.sp,
                )
            }
            if (device != null) GlowSwitch(own, { on ->
                onChange { if (on) DeviceEq.enable(it, device.key) else DeviceEq.disable(it, device.key, current = true) }
            })
        }
        if (own && others.isNotEmpty()) {
            Divider()
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text("Взять звук от других", color = t.muted, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (listOf(DeviceEq.COMMON) + others).forEach { key ->
                        FilterChip(if (key == DeviceEq.COMMON) "Общий" else DeviceEq.nameOf(key), false) {
                            onChange { s -> s.deviceProfiles[key]?.let { EqProfile.apply(s, it) } ?: s }
                        }
                    }
                }
            }
        }
        if (others.isNotEmpty()) {
            Divider()
            LinkRow(if (listOpen) "Скрыть список" else "Другие наушники со своим звуком: ${others.size}", null) { listOpen = !listOpen }
            if (listOpen) others.forEach { key ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(DeviceEq.nameOf(key), color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    RoundIconButton(Icons.Rounded.Close, "Забыть", { onChange { DeviceEq.disable(it, key, current = false) } }, tint = t.muted, iconSize = 18.dp)
                }
            }
        }
    }
}
