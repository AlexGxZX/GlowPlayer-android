package com.glow.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Готовые цвета: много фиолетового и розового, плюс неон и спокойные. */
val ACCENT_SWATCHES: List<Int> = listOf(
    0xFF9B5CFF, 0xFF7C5CFF, 0xFFC15CFF, 0xFFE05CFF,
    0xFFFF5CC8, 0xFFFF4D8D, 0xFFFF5C7A, 0xFFFF6B3D,
    0xFFFFC43D, 0xFFB8F23A, 0xFF2EE6A8, 0xFF2EC4FF,
    0xFF3F6BFF, 0xFFE2B857, 0xFFF4F4F6,
).map { it.toInt() }

private val HUES = listOf(
    Color(0xFFFF0000), Color(0xFFFFFF00), Color(0xFF00FF00), Color(0xFF00FFFF),
    Color(0xFF0000FF), Color(0xFFFF00FF), Color(0xFFFF0000),
)

fun Int.toHex(): String = "%06X".format(this and 0xFFFFFF)

/** Сетка свотчей + плитка «Палитра», которая открывает полный выбор цвета. */
@Composable
fun SwatchGrid(selected: Int, onSelect: (Int) -> Unit, onOpenPicker: () -> Unit) {
    val ui = LocalUi.current
    val square = ui.t.radius == 0.dp
    val items = ACCENT_SWATCHES.map<Int, Int?> { it } + listOf(null)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(8).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { c ->
                    val shape = if (square) RoundedCornerShape(0.dp) else CircleShape
                    val isSel = c != null && (c or 0xFF000000.toInt()) == (selected or 0xFF000000.toInt())
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .clip(shape)
                            .background(
                                if (c == null) Brush.sweepGradient(HUES) else SolidColor(Color(c))
                            )
                            .border(2.dp, if (isSel) ui.t.text else Color.Transparent, shape)
                            .clickable(role = Role.RadioButton) { if (c == null) onOpenPicker() else onSelect(c) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSel) {
                            val col = Color(c!!)
                            Icon(Icons.Rounded.Check, contentDescription = "Выбран", tint = if (col.luminance() > 0.5f) Color.Black else Color.White, modifier = Modifier.size(16.dp))
                        }
                        if (c == null) Text("+", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
                    }
                }
                repeat(8 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Полная палитра: квадрат насыщенности/яркости, полоса оттенка и ввод HEX. */
@Composable
fun ColorPickerPanel(visible: Boolean, initial: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val hsv0 = remember(visible, initial) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) }
    }
    var hue by remember(visible, initial) { mutableFloatStateOf(hsv0[0]) }
    var sat by remember(visible, initial) { mutableFloatStateOf(hsv0[1]) }
    var value by remember(visible, initial) { mutableFloatStateOf(hsv0[2]) }
    val color = Color.hsv(hue, sat.coerceIn(0f, 1f), value.coerceIn(0f, 1f))
    var hex by remember(visible, initial) { mutableStateOf(initial.toHex()) }
    val shape = if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp)

    fun setFrom(c: Color) {
        val arr = FloatArray(3)
        android.graphics.Color.colorToHSV(c.toArgb(), arr)
        hue = arr[0]; sat = arr[1]; value = arr[2]
    }

    BottomPanel(visible = visible, onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp)) {
                    Canvas(Modifier.size(56.dp)) {
                        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.6f), Color.Transparent)), radius = size.minDimension * 0.75f)
                        drawCircle(color, radius = size.minDimension * 0.36f)
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Свой цвет", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("#", color = t.muted, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        BasicTextField(
                            value = hex,
                            onValueChange = { input ->
                                val clean = input.uppercase().filter { it in "0123456789ABCDEF" }.take(6)
                                hex = clean
                                if (clean.length == 6) setFrom(Color(0xFF000000.toInt() or clean.toInt(16)))
                            },
                            singleLine = true,
                            textStyle = TextStyle(color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                            cursorBrush = SolidColor(ui.accent),
                            modifier = Modifier.width(120.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            // Насыщенность ↔, яркость ↕
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(shape)
                    .pointerInput(Unit) {
                        detectTapGestures { o ->
                            sat = (o.x / size.width).coerceIn(0f, 1f)
                            value = 1f - (o.y / size.height).coerceIn(0f, 1f)
                            hex = Color.hsv(hue, sat, value).toArgb().toHex()
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            sat = (change.position.x / size.width).coerceIn(0f, 1f)
                            value = 1f - (change.position.y / size.height).coerceIn(0f, 1f)
                            hex = Color.hsv(hue, sat, value).toArgb().toHex()
                        }
                    }
            ) {
                Canvas(Modifier.matchParentSize()) {
                    drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue, 1f, 1f))))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val c = Offset(sat * size.width, (1f - value) * size.height)
                    drawCircle(Color.Black.copy(alpha = 0.35f), 13.dp.toPx(), c, style = Stroke(4.dp.toPx()))
                    drawCircle(Color.White, 11.dp.toPx(), c, style = Stroke(3.dp.toPx()))
                }
            }

            Spacer(Modifier.height(14.dp))
            // Оттенок
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(30.dp)
                    .clip(if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(15.dp))
                    .pointerInput(Unit) {
                        detectTapGestures { o ->
                            hue = (o.x / size.width).coerceIn(0f, 1f) * 360f
                            hex = Color.hsv(hue, sat, value).toArgb().toHex()
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            hue = (change.position.x / size.width).coerceIn(0f, 1f) * 360f
                            hex = Color.hsv(hue, sat, value).toArgb().toHex()
                        }
                    }
            ) {
                Canvas(Modifier.matchParentSize()) {
                    drawRect(Brush.horizontalGradient(HUES))
                    val x = hue / 360f * size.width
                    drawCircle(Color.White, size.height * 0.42f, Offset(x.coerceIn(size.height / 2, size.width - size.height / 2), size.height / 2), style = Stroke(3.dp.toPx()))
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(24.dp))
                        .background(t.surface)
                        .clickable(role = Role.Button, onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) { Text("Отмена", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(24.dp))
                        .background(color)
                        .clickable(role = Role.Button) {
                            onPick(color.toArgb())
                            onDismiss()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Выбрать", color = if (color.luminance() > 0.5f) Color.Black else Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}
