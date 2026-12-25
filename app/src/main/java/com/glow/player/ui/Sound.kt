package com.glow.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.playback.OutputDevice
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Скорость и тон — для подкастов и аудиокниг. */
@Composable
fun SpeedPanel(visible: Boolean, speed: Float, pitch: Float, onChange: (Float, Float) -> Unit, onDismiss: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    BottomPanel(visible, onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Скорость и тон", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Скорость", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("×${"%.2f".format(speed)}", color = ui.accentText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            AccentSlider(speed, 0.5f..2.5f) { onChange((it * 20).toInt() / 20f, pitch) }
            ChoiceChips(listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f), speed, { "×" + it.toString().removeSuffix(".0") }) { onChange(it, pitch) }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Тон", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(if (pitch == 1f) "Как в записи" else "×${"%.2f".format(pitch)}", color = ui.accentText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            AccentSlider(pitch, 0.5f..2f) { onChange(speed, (it * 20).toInt() / 20f) }
            Spacer(Modifier.height(6.dp))
            Text(
                "Сбросить",
                color = t.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onChange(1f, 1f) }.padding(vertical = 10.dp),
            )
        }
    }
}

/** Выбор выхода звука — в той мере, в какой это разрешает Android. */
@Composable
fun OutputPanel(
    visible: Boolean,
    outputs: List<OutputDevice>,
    current: OutputDevice?,
    onPick: (Int?) -> Unit,
    onOpenBluetooth: () -> Unit,
    onDismiss: () -> Unit,
    onCast: (() -> Unit)? = null,
) {
    val ui = LocalUi.current
    val t = ui.t
    BottomPanel(visible, onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Выход звука", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Text("Android позволяет выбрать только среди подключённых устройств", color = t.muted, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
        }
        MenuItem(Icons.Rounded.Headphones, "Автоматически", "Как решит система") { onPick(null); onDismiss() }
        outputs.forEach { d ->
            val icon = when (d.kind) {
                "Bluetooth" -> Icons.Rounded.Bluetooth
                "USB" -> Icons.Rounded.Usb
                "Динамик" -> Icons.Rounded.PhoneAndroid
                else -> Icons.Rounded.Headphones
            }
            MenuItem(icon, d.name + if (d.key == current?.key) "  ✓" else "", d.kind) { onPick(d.id); onDismiss() }
        }
        MenuItem(Icons.Rounded.Bluetooth, "Подключить наушники…", "Настройки Bluetooth") { onOpenBluetooth(); onDismiss() }
        if (onCast != null) MenuItem(Icons.Rounded.Speaker, "Трансляция на ТВ или колонку", "Chromecast и DLNA в сети Wi-Fi") { onDismiss(); onCast() }
    }
}

/** Закладки внутри длинного трека. */
@Composable
fun BookmarksPanel(
    visible: Boolean,
    marks: List<Long>,
    onAdd: () -> Unit,
    onSeek: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    BottomPanel(visible, onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Закладки", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Text("Отметь место в подкасте, книге или длинном миксе", color = t.muted, fontSize = 12.sp)
        }
        MenuItem(Icons.Rounded.BookmarkAdd, "Добавить закладку здесь") { onAdd() }
        if (marks.isEmpty()) {
            Text("Пока нет закладок", color = t.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
        }
        marks.forEach { ms ->
            Row(
                Modifier.fillMaxWidth().clickable { onSeek(ms); onDismiss() }.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(formatTime(ms), color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Icon(
                    Icons.Rounded.Close, contentDescription = "Удалить", tint = t.muted,
                    modifier = Modifier.size(32.dp).clip(CircleShape).clickable { onRemove(ms) }.padding(6.dp),
                )
            }
        }
    }
}

/** Экран будильника поверх всего: часы, «Выключить» и «Ещё 10 минут». */
@Composable
fun AlarmOverlay(visible: Boolean, title: String?, onStop: () -> Unit, onSnooze: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
        val time by produceState(now()) {
            while (true) {
                delay(1000)
                value = now()
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(lerpColor(t.bg, ui.accent, 0.45f), t.bg)))
                .pointerInput(Unit) { detectTapGestures { } },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                Text("Доброе утро", color = t.muted, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(time, color = t.text, fontSize = 88.sp, fontWeight = FontWeight.Black)
                if (title != null) Text(title, color = t.muted, fontSize = 15.sp, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(48.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .clip(RoundedCornerShape(32.dp))
                        .background(t.primaryButton)
                        .clickable(onClick = onStop),
                    contentAlignment = Alignment.Center,
                ) { Text("Выключить", color = t.onPrimaryButton, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold) }
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(t.surface)
                        .clickable(onClick = onSnooze),
                    contentAlignment = Alignment.Center,
                ) { Text("Ещё 10 минут", color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

private fun now(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

private fun lerpColor(a: Color, b: Color, f: Float) = androidx.compose.ui.graphics.lerp(a, b, f)

/** Низкий заряд (≤ 20% без зарядки) или включён системный режим экономии. */
@Composable
fun rememberLowPower(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    val state = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val pm = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
        fun check(battery: android.content.Intent?) {
            val level = battery?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = battery?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
            val status = battery?.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING || status == android.os.BatteryManager.BATTERY_STATUS_FULL
            val pct = if (level >= 0 && scale > 0) level * 100 / scale else 100
            state.value = pm.isPowerSaveMode || (!charging && pct <= 20)
        }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, i: android.content.Intent) {
                check(if (i.action == android.content.Intent.ACTION_BATTERY_CHANGED) i else c.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)))
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_BATTERY_CHANGED)
            addAction(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        val sticky = androidx.core.content.ContextCompat.registerReceiver(context, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        check(sticky)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    return state.value
}


/** Ряд из пяти звёзд. Нажатие на текущую оценку снимает её. */
@Composable
fun Stars(value: Int, onRate: (Int) -> Unit, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 30.dp, touch: androidx.compose.ui.unit.Dp = size + 10.dp) {
    val ui = LocalUi.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        for (i in 1..5) {
            Icon(
                if (i <= value) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                contentDescription = "$i из 5",
                tint = if (i <= value) ui.accentText else ui.t.muted.copy(alpha = 0.6f),
                modifier = Modifier
                    .size(touch)
                    .clip(CircleShape)
                    .clickable { onRate(i) }
                    .padding((touch - size) / 2),
            )
        }
    }
}

/** Звёзды на экране плеера: маленькие и спокойные, чтобы не спорить с обложкой, но нажимать удобно (2.5). */
@Composable
fun StarRow(vm: com.glow.player.MainViewModel, track: com.glow.player.data.Track?, modifier: Modifier = Modifier) {
    track ?: return
    val ratings by vm.ratings.collectAsStateWithLifecycle()
    Stars(ratings[track.id] ?: 0, { vm.setRating(track, it) }, modifier, size = 18.dp, touch = 38.dp)
}
