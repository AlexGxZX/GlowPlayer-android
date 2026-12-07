package com.glow.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.roundToInt

/*
 * 1.11 — быстрая прокрутка по буквам: столбик букв справа, касание или ведение пальцем
 * переносит список к первой строке на эту букву. Показываются только буквы, которые есть в списке.
 */

/** Буква для строки: первая буква названия, цифры и знаки — «#». */
fun indexLetter(s: String): String {
    val c = s.trimStart().firstOrNull { it.isLetterOrDigit() } ?: return "#"
    return if (c.isLetter()) c.uppercaseChar().toString() else "#"
}

/**
 * keys — подписи строк в порядке списка; perRow — сколько строк в одном элементе (плитка/сетка);
 * список должен заканчиваться этими строками (шапка сверху допускается).
 */
@Composable
fun AlphabetRail(keys: List<String>, perRow: Int, state: LazyListState, modifier: Modifier) {
    val ui = LocalUi.current
    val t = ui.t
    val firsts = remember(keys) {
        val m = LinkedHashMap<String, Int>()
        keys.forEachIndexed { i, k -> m.putIfAbsent(indexLetter(k), i) }
        m.entries.map { it.key to it.value }
    }
    if (firsts.size < 3) return
    val scope = rememberCoroutineScope()
    var height by remember { mutableIntStateOf(1) }
    var active by remember { mutableStateOf<Int?>(null) }
    var bubbleY by remember { mutableStateOf(0f) }
    val rows = ceil(keys.size / perRow.toFloat()).toInt()

    fun jump(y: Float) {
        val i = ((y / height) * firsts.size).toInt().coerceIn(0, firsts.size - 1)
        bubbleY = y.coerceIn(0f, height.toFloat())
        if (active == i) return
        active = i
        val header = (state.layoutInfo.totalItemsCount - rows).coerceAtLeast(0)
        scope.launch { state.scrollToItem(header + firsts[i].second / perRow) }
    }

    val density = LocalDensity.current
    Box(modifier) {
        Column(
            Modifier
                .fillMaxHeight()
                .width(26.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(if (active != null) t.surface.copy(alpha = 0.85f) else androidx.compose.ui.graphics.Color.Transparent)
                .onSizeChanged { height = it.height.coerceAtLeast(1) }
                .pointerInput(firsts) { detectTapGestures(onPress = { o -> jump(o.y); tryAwaitRelease(); active = null }) }
                .pointerInput(firsts) {
                    detectVerticalDragGestures(
                        onDragStart = { o -> jump(o.y) },
                        onDragEnd = { active = null },
                        onDragCancel = { active = null },
                    ) { change, _ -> change.consume(); jump(change.position.y) }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
        ) {
            val small = firsts.size > 28
            firsts.forEachIndexed { i, (letter, _) ->
                Text(
                    letter,
                    color = if (active == i) ui.accentText else t.muted,
                    fontSize = if (small) 9.sp else 11.sp,
                    fontWeight = if (active == i) FontWeight.ExtraBold else FontWeight.Bold,
                )
            }
        }
        // Крупная буква рядом с пальцем.
        val a = active
        if (a != null) {
            val dy = with(density) { (bubbleY - 28.dp.toPx()).roundToInt() }
            Box(
                Modifier.offset { IntOffset(with(density) { (-72).dp.roundToPx() }, dy) }
                    .size(56.dp).clip(CircleShape).background(ui.accent),
                contentAlignment = Alignment.Center,
            ) {
                Text(firsts[a].first, color = androidx.compose.ui.graphics.Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

/** «9 ч 12 мин 5 с» или «35 мин 40 с». */
fun durationWord(ms: Long): String {
    val total = ms / 1000L
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return when {
        h > 0 -> "$h ч $m мин $s с"
        m > 0 -> "$m мин $s с"
        else -> "$s с"
    }
}
