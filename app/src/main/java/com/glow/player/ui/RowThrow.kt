package com.glow.player.ui

import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.data.Track

/*
 * Glow X: бросок песни из списка. Удержал строку — карточка поднялась; вверх — в конец очереди, вниз — в плейлист,
 * вбок — следующей. Отпустил на месте — обычное меню.
 */
internal object RowThrow {
    class Held(val track: Track, val from: Rect)

    var held by mutableStateOf<Held?>(null)
    var move by mutableStateOf(Offset.Zero)
    var aim by mutableStateOf<Throw?>(null)
    /** Уже отпустили: карточка улетает (или возвращается, если null). */
    var gone by mutableStateOf<Throw?>(null)
    var flying by mutableStateOf(false)

    /** Дальше этого от места, где подняли, — человек передумал, и меню уже не нужно. */
    const val STILL_DP = 24f
}

/** Нажатие и удержание строки трека во всех списках. [selecting] — идёт выбор галочками, бросать нечего. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.trackPress(track: Track, onLongClick: (() -> Unit)?, selecting: Boolean, onClick: () -> Unit): Modifier {
    if (onLongClick == null || selecting || !LocalUi.current.look.listThrow) return combinedClickable(onLongClick = onLongClick, onClick = onClick)
    val menu by rememberUpdatedState(onLongClick)
    val song by rememberUpdatedState(track)
    val acts by rememberUpdatedState(LocalHandActions.current)
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return this
        .clickable(onClick = onClick)
        .semantics { onLongClick { menu(); true } }
        .onPlaced { place[0] = it }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val start = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                val box = place[0]?.takeIf { it.isAttached }?.boundsInRoot() ?: return@awaitEachGesture
                Buzz.play(Buzz.Touch.THUD, 0.7f)
                RowThrow.move = Offset.Zero
                RowThrow.aim = null
                RowThrow.gone = null
                RowThrow.flying = false
                val mine = RowThrow.Held(song, box)
                RowThrow.held = mine
                val speed = VelocityTracker()
                var move = Offset.Zero
                var done = false
                try {
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        // Палец забрала ручка перестановки внутри строки.
                        if (c.isConsumed && c.pressed) break
                        speed.addPosition(c.uptimeMillis, c.position)
                        move = c.position - start.position
                        RowThrow.move = move
                        c.consume()
                        if (!c.pressed) { done = true; break }
                        val aim = HandMath.throwOf(move / density, Offset.Zero)
                        if (aim != RowThrow.aim) {
                            RowThrow.aim = aim
                            if (aim != null) Buzz.play(Buzz.Touch.CLICK, 0.7f)
                        }
                    }
                } finally {
                    if (!done && RowThrow.held === mine) RowThrow.held = null
                }
                if (!done) return@awaitEachGesture
                val v = speed.calculateVelocity().let { Offset(it.x, it.y) } / density
                val to = HandMath.throwOf(move / density, v)
                RowThrow.aim = null
                RowThrow.gone = to
                RowThrow.flying = true
                when (to) {
                    Throw.UP -> acts.toQueue(mine.track)
                    Throw.DOWN -> acts.toPlaylist(mine.track)
                    Throw.LEFT, Throw.RIGHT -> acts.playNext(mine.track)
                    null -> if (move.getDistance() / density < RowThrow.STILL_DP) {
                        RowThrow.held = null
                        menu()
                    }
                }
            }
        }
}

/** Поднятая карточка поверх всего экрана. Касаний не берёт: палец всё ещё держит строку под ней. */
@Composable
internal fun ThrowLayer() {
    val held = RowThrow.held ?: return
    val ui = LocalUi.current
    val t = ui.t
    val density = LocalDensity.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(Offset(1f, 1f)) }
    LaunchedEffect(held, RowThrow.flying) {
        if (!RowThrow.flying) return@LaunchedEffect
        val from = RowThrow.move
        val far = when (RowThrow.gone) {
            Throw.UP -> Offset(from.x, -size.y)
            Throw.DOWN -> Offset(from.x, size.y)
            Throw.LEFT -> Offset(-size.x, from.y)
            Throw.RIGHT -> Offset(size.x, from.y)
            null -> Offset.Zero
        }
        animate(Offset.VectorConverter, from, far, animationSpec = tween(if (ui.animations) 200 else 1)) { v, _ -> RowThrow.move = v }
        if (RowThrow.held === held) RowThrow.held = null
    }
    Box(
        Modifier.fillMaxSize().onGloballyPositioned {
            origin = it.positionInRoot()
            size = Offset(it.size.width.toFloat(), it.size.height.toFloat())
        },
    ) {
        if (!RowThrow.flying) {
            // Куда можно бросить: подсказка с нужной стороны, выбранная — акцентом.
            Target("В конец очереди", RowThrow.aim == Throw.UP, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 14.dp))
            Target("В плейлист", RowThrow.aim == Throw.DOWN, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 18.dp))
        }
        val shape = RoundedCornerShape(if (t.square) 0.dp else 18.dp)
        val wide = with(density) { held.from.width.toDp() }.coerceAtMost(420.dp)
        Column(
            Modifier
                .offset { IntOffset((held.from.left - origin.x).toInt(), (held.from.top - origin.y).toInt()) }
                .width(wide)
                .graphicsLayer {
                    translationX = RowThrow.move.x
                    translationY = RowThrow.move.y
                    rotationZ = (RowThrow.move.x / 90f).coerceIn(-8f, 8f)
                    scaleX = 1.03f
                    scaleY = 1.03f
                },
        ) {
            Row(Modifier.panelSurface(shape).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                CoverArt(held.track, Modifier.size(48.dp), RoundedCornerShape(if (t.square) 0.dp else 12.dp), size = 144)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(held.track.title, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val side = RowThrow.aim == Throw.LEFT || RowThrow.aim == Throw.RIGHT
                    Text(
                        if (side) "Сыграет следующей" else "Вбок — сыграет следующей", color = if (side) ui.accentText else t.muted,
                        fontSize = 13.sp, fontWeight = if (side) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun Target(name: String, on: Boolean, modifier: Modifier) {
    val ui = LocalUi.current
    Box(modifier.panelSurface(RoundedCornerShape(if (ui.t.square) 0.dp else 20.dp)).padding(horizontal = 18.dp, vertical = 11.dp)) {
        Text(name, color = if (on) ui.accentText else ui.t.muted, fontSize = 14.sp, fontWeight = if (on) FontWeight.ExtraBold else FontWeight.SemiBold)
    }
}
