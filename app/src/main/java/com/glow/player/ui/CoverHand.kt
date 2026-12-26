package com.glow.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.data.LoopSpan
import com.glow.player.data.SongMap
import com.glow.player.data.SongMaps
import com.glow.player.data.Track
import com.glow.player.playback.Hand
import com.glow.player.playback.HandMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/*
 * Glow X, этап 2: песня в руках. Один обработчик жестов на обложки всех стилей:
 * по кругу у края — диск, бросок — дальше / назад / ещё раз / в плейлист, два пальца — slowed и nightcore,
 * удержание — петля в такт, двойное нажатие — в избранное.
 */

/** Что экран умеет делать с песней: бросок вниз и карточка из списка открывают окна, которые живут в App. */
class HandActions(
    val toPlaylist: (Track) -> Unit = {},
    val playNext: (Track) -> Unit = {},
    val toQueue: (Track) -> Unit = {},
)

val LocalHandActions = staticCompositionLocalOf { HandActions() }

enum class Throw { UP, DOWN, LEFT, RIGHT }

/** Решения о жесте отдельно от экрана: их можно проверить без телефона. Расстояния в dp, скорость в dp/с. */
internal object HandMath {
    /** Диск начинается у края: дальше этой доли радиуса. */
    private const val RIM = 0.58f

    /** Палец у края и едет вдоль него, а не к центру или наружу. [from] — от центра обложки. */
    fun discStart(from: Offset, move: Offset, half: Float): Boolean {
        val r = from.getDistance()
        if (r < half * RIM) return false
        val out = abs(move.x * from.x + move.y * from.y) / r
        val along = abs(move.y * from.x - move.x * from.y) / r
        return along > out * 1.3f
    }

    /** Куда бросили: далеко увели или коротко и быстро. Повёл обратно — передумал. */
    fun throwOf(move: Offset, speed: Offset): Throw? {
        val side = abs(move.x) >= abs(move.y)
        val d = if (side) move.x else move.y
        val v = if (side) speed.x else speed.y
        if (!side && abs(move.y) < abs(move.x) * 1.3f) return null
        val back = v * sign(d) < -500f
        val far = abs(d) >= if (side) 80f else 100f
        val quick = abs(d) >= 36f && v * sign(d) >= 1000f
        if (back || !far && !quick) return null
        return if (side) (if (d < 0) Throw.LEFT else Throw.RIGHT) else if (d < 0) Throw.UP else Throw.DOWN
    }

    /** Короткий прямой взмах, который начался у края: это бросок, а не диск. */
    fun straight(path: Float, straight: Float, ms: Long): Boolean = ms < 320 && straight > 0f && path < straight * 1.06f

    /** Длина петли: палец вправо — вдвое длиннее, влево — вдвое короче. */
    fun loopBeats(shift: Float): Int = 1 shl (2 + Math.round(shift / 48f)).coerceIn(0, 5)

    /** Растянул — медленнее и ниже, сжал — быстрее и выше. */
    fun rate(spread: Float): Double = spread.toDouble().pow(-0.6).coerceIn(0.55, 1.7)
}

/** То, что видно над обложкой во время жеста. Одно на приложение: палец один. */
object CoverHud {
    enum class Mode { NONE, DISC, STRETCH, LOOP, THROW }

    var mode by mutableStateOf(Mode.NONE)
    var aim by mutableStateOf<Throw?>(null)
    /** Место под пальцем, сек. */
    val sec = mutableDoubleStateOf(0.0)
    /** Диск без звука: трек из сети, bit-perfect или звук не успел распаковаться. */
    var silent by mutableStateOf(false)
    /** Короткий итог: «Следующий припев». */
    var note by mutableStateOf<String?>(null)
    /** Последняя петля: её ещё можно сохранить в «Моменты». */
    var offer by mutableStateOf<Offer?>(null)

    class Offer(val track: Track, val span: LoopSpan)

    /** Когда и каким касанием палец взял обложку: свайп за её пределами открывает очередь. */
    internal var touched = -1L
}

private class CoverCan(val on: Boolean, val disc: Boolean, val throws: Boolean, val stretch: Boolean, val loop: Boolean, val turnSec: Double, val moving: Boolean)

@Stable
private class CoverHand(private val scope: CoroutineScope) {
    lateinit var vm: MainViewModel
    lateinit var can: CoverCan
    lateinit var acts: HandActions
    var track: Track? = null
    var onQueue: () -> Unit = {}
    var coords: LayoutCoordinates? = null

    var mode by mutableStateOf(CoverHud.Mode.NONE)
    var off by mutableStateOf(Offset.Zero)
    val angle = mutableFloatStateOf(0f)
    val rate = mutableFloatStateOf(1f)
    val now = mutableDoubleStateOf(0.0)
    private var settle: Job? = null

    val map: SongMap? get() = SongMaps.current.value?.takeIf { it.first == track?.id }?.second

    fun set(m: CoverHud.Mode) {
        mode = m
        CoverHud.mode = m
    }

    fun grab() = settle?.cancel()

    /** Обложка улетает в сторону броска и возвращается уже с новой песней — или просто встаёт на место. */
    fun land(to: Throw?, size: Size) {
        val from = off
        settle = scope.launch {
            if (to != null && can.moving && to != Throw.DOWN) {
                val far = when (to) {
                    Throw.LEFT -> Offset(-size.width, from.y)
                    Throw.RIGHT -> Offset(size.width, from.y)
                    else -> Offset(from.x, -size.height)
                }
                animate(Offset.VectorConverter, from, far, animationSpec = tween(130)) { v, _ -> off = v }
                off = if (to == Throw.UP) Offset(0f, size.height * 0.2f) else Offset(-far.x * 0.25f, 0f)
            }
            animate(Offset.VectorConverter, off, Offset.Zero, animationSpec = tween(if (can.moving) 260 else 120)) { v, _ -> off = v }
        }
    }

    fun perform(to: Throw) {
        val t = track
        when (to) {
            Throw.LEFT -> vm.next()
            Throw.RIGHT -> vm.previous()
            Throw.UP -> if (!can.throws) onQueue() else if (t != null) vm.playAgainNext(t)
            Throw.DOWN -> if (t != null) acts.toPlaylist(t)
        }
    }
}

/** Все жесты обложки. Выключаются в настройках: «Песня в руках»; без них остаётся свайп вбок. */
@Composable
internal fun Modifier.coverHand(vm: MainViewModel, track: Track?, liked: Boolean, onQueue: () -> Unit): Modifier {
    val ui = LocalUi.current
    val look = ui.look
    val casting by remember(vm) { vm.cast.state.map { it != null }.distinctUntilChanged() }.collectAsStateWithLifecycle(false)
    val scope = rememberCoroutineScope()
    val h = remember { CoverHand(scope) }
    val on = ui.coverGestures
    h.vm = vm
    h.track = track
    h.onQueue = onQueue
    h.acts = LocalHandActions.current
    // Музыка играет на колонке или ТВ: своего звука у телефона сейчас нет.
    h.can = CoverCan(
        on, on && look.handDisc && !casting, on && look.handThrow, on && look.handStretch && !casting,
        on && look.handLoop && !casting, look.discTurn.toDouble(), ui.animations,
    )
    val burst = remember { mutableFloatStateOf(0f) }
    val likeIt by rememberUpdatedState { if (!liked) track?.let(vm::toggleFavorite) }
    LaunchedEffect(h) {
        // Кольцо следит за песней, только пока палец на обложке.
        snapshotFlow { h.mode }.collectLatest { m ->
            while (m == CoverHud.Mode.LOOP || m == CoverHud.Mode.DISC) withFrameNanos { Hand.positionMs?.let { h.now.doubleValue = it / 1000 } }
        }
    }
    val taps = if (!on) Modifier else Modifier.tourSpot("cover").pointerInput(Unit) {
        detectTapGestures(onDoubleTap = {
            likeIt()
            scope.launch {
                LikePulse.beat()
                animate(0.001f, 1f, animationSpec = tween(900)) { v, _ -> burst.floatValue = v }
                burst.floatValue = 0f
            }
        })
    }
    return this
        .then(taps)
        .onPlaced { h.coords = it }
        .pointerInput(Unit) { coverGestures(h) }
        .graphicsLayer {
            val o = h.off
            translationX = o.x
            translationY = o.y
            rotationZ = o.x / 60f
            alpha = 1f - (o.getDistance() / (size.minDimension * 1.1f)).coerceIn(0f, 1f) * 0.85f
            // Растянул — обложка шире, сжал — меньше; диск и петля чуть её приподнимают.
            val s = when (h.mode) {
                CoverHud.Mode.STRETCH -> h.rate.floatValue.pow(-0.22f)
                CoverHud.Mode.DISC, CoverHud.Mode.LOOP -> 0.97f
                else -> 1f
            }
            scaleX = s; scaleY = s
        }
        .drawWithContent {
            drawContent()
            drawRing(h, ui.accent)
            drawHeart(burst.floatValue)
        }
}

private fun DrawScope.drawRing(h: CoverHand, accent: Color) {
    val m = h.mode
    if (m != CoverHud.Mode.DISC && m != CoverHud.Mode.LOOP) return
    val w = 6.dp.toPx()
    val r = size.minDimension / 2 - w * 1.5f
    val at = Offset(center.x - r, center.y - r)
    val box = Size(r * 2, r * 2)
    // Тёмная подложка: кольцо видно и на светлой обложке.
    drawCircle(Color.Black.copy(alpha = 0.38f), r, style = Stroke(w * 2.2f))
    drawCircle(Color.White.copy(alpha = 0.28f), r, style = Stroke(w * 0.5f))
    if (m == CoverHud.Mode.LOOP) {
        val lp = Hand.state.value.loop ?: return
        val k = ((h.now.doubleValue * 1000 - lp.from) / (lp.to - lp.from)).coerceIn(0.0, 1.0).toFloat()
        drawArc(accent, -90f, 360f * k, false, at, box, style = Stroke(w, cap = StrokeCap.Round))
        return
    }
    val len = h.track?.durationMs?.takeIf { it > 0 } ?: 1L
    drawArc(accent, -90f, (h.now.doubleValue * 1000 / len * 360).coerceIn(0.0, 360.0).toFloat(), false, at, box, style = Stroke(w, cap = StrokeCap.Round))
    val a = h.angle.floatValue
    val knob = Offset(center.x + cos(a) * r, center.y + sin(a) * r)
    drawCircle(Color.White, w * 1.7f, knob)
    drawCircle(accent, w * 1.1f, knob)
}

/** Сердце бьётся дважды и тает. */
private fun DrawScope.drawHeart(p: Float) {
    if (p <= 0f) return
    val s = size.minDimension * 0.27f * (0.62f + 0.38f * heartCurve(p))
    val cx = size.width / 2f
    val cy = size.height / 2f
    val heart = Path().apply {
        moveTo(cx, cy + s * 0.9f)
        cubicTo(cx - s * 1.4f, cy + s * 0.1f, cx - s * 0.9f, cy - s * 1.1f, cx, cy - s * 0.4f)
        cubicTo(cx + s * 0.9f, cy - s * 1.1f, cx + s * 1.4f, cy + s * 0.1f, cx, cy + s * 0.9f)
        close()
    }
    drawPath(heart, Color.White.copy(alpha = 0.92f * if (p < 0.65f) 1f else (1f - (p - 0.65f) / 0.35f)))
}

private const val PREPARE_MS = 120L
private const val HOLD_MS = 350L
/** Оборотов в секунду, с которых отпущенный диск прыгает к припеву. */
private const val SPIN = 1.3

private suspend fun PointerInputScope.coverGestures(h: CoverHand) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val can = h.can
    if (can.on) CoverHud.touched = down.uptimeMillis
    h.grab()
    // Слой обложки может качаться и крутиться вместе с музыкой, поэтому считаем в координатах экрана.
    fun real(p: Offset) = h.coords?.takeIf { it.isAttached }?.localToRoot(p) ?: p
    val center = real(Offset(size.width / 2f, size.height / 2f))
    val half = minOf(size.width, size.height) / 2f
    val start = real(down.position)
    val slop = viewConfiguration.touchSlop
    val speedOf = VelocityTracker().apply { addPosition(down.uptimeMillis, start) }
    fun angleOf(p: Offset) = atan2(p.y - center.y, p.x - center.x)

    var mode = CoverHud.Mode.NONE
    var time = down.uptimeMillis
    var last = start
    var path = 0f
    var ready = false
    var refused = false
    var noLoop = false
    // Диск
    var from = 0.0
    var turned = 0.0
    var spin = 0.0
    // Сжатие
    var spread = 0f
    var step = 0
    // Петля
    var loopX = 0f
    var beats = 4
    var span: LoopSpan? = null
    val ticks = BeatTicks()

    fun prepare() {
        if (ready) return
        ready = true
        refused = Hand.touch() != null
    }

    fun begin(m: CoverHud.Mode) {
        mode = m
        CoverHud.note = null
        CoverHud.offer = null
        CoverHud.aim = null
        h.set(m)
    }

    var finished = false
    try {
        while (true) {
            // Пока палец стоит: сначала готовим звук, потом включаем петлю. Для простого нажатия и свайпа ничего не распаковываем.
            val left = when {
                mode != CoverHud.Mode.NONE || !can.loop || noLoop -> null
                !ready -> down.uptimeMillis + PREPARE_MS - time
                else -> down.uptimeMillis + HOLD_MS - time
            }
            val e = if (left == null) awaitPointerEvent() else if (left <= 0) null else withTimeoutOrNull(left) { awaitPointerEvent() }
            if (e == null) {
                if (!ready) {
                    prepare()
                    time = maxOf(time, down.uptimeMillis + PREPARE_MS)
                    continue
                }
                if (refused) {
                    // Трек из сети или bit-perfect: петли не будет, но свайп из этого касания ещё возможен.
                    noLoop = true
                    CoverHud.note = Hand.touch()
                    continue
                }
                begin(CoverHud.Mode.LOOP)
                loopX = last.x
                Hand.loop(beats)
                Buzz.play(Buzz.Touch.SNAP)
                continue
            }
            val live = e.changes.filter { it.pressed }
            time = e.changes.maxOf { it.uptimeMillis }.coerceAtLeast(time)
            if (live.isEmpty()) {
                finished = true
                if (mode != CoverHud.Mode.NONE) e.changes.forEach { it.consume() }
                break
            }
            if (live.size >= 2 && can.stretch) {
                val d = hypot(live[0].position.x - live[1].position.x, live[0].position.y - live[1].position.y).coerceAtLeast(1f)
                if (mode != CoverHud.Mode.STRETCH) {
                    prepare()
                    if (refused) {
                        CoverHud.note = Hand.touch()
                        // Второй палец здесь ничего не меняет — ждём, пока уберут оба.
                        e.changes.forEach { it.consume() }
                        while (awaitPointerEvent().also { x -> x.changes.forEach { it.consume() } }.changes.any { it.pressed }) Unit
                        break
                    }
                    h.off = Offset.Zero
                    begin(CoverHud.Mode.STRETCH)
                    spread = d
                    Buzz.play(Buzz.Touch.CLICK)
                }
                val rate = HandMath.rate(d / spread)
                h.rate.floatValue = rate.toFloat()
                Hand.stretch(rate)
                val now = Math.round(rate * 20).toInt()
                if (step != 0 && now != step) Buzz.play(Buzz.Touch.TICK, if (now == 20) 1f else 0.5f)
                step = now
                e.changes.forEach { it.consume() }
                continue
            }
            val c = live[0]
            val p = real(c.position)
            speedOf.addPosition(c.uptimeMillis, p)
            path += (p - last).getDistance()
            val move = p - start
            if (mode == CoverHud.Mode.NONE) {
                val disc = can.disc && HandMath.discStart(start - center, move, half)
                if (move.getDistance() > if (disc) slop * 0.7f else slop) {
                    if (disc) {
                        prepare()
                        begin(CoverHud.Mode.DISC)
                        from = h.vm.position.value.positionMs / 1000.0
                        h.now.doubleValue = from
                        h.angle.floatValue = angleOf(p)
                        CoverHud.silent = refused
                        CoverHud.sec.doubleValue = from
                        if (!refused) Hand.hold()
                        Buzz.play(Buzz.Touch.CLICK, 0.7f)
                    } else {
                        val upright = abs(move.y) > abs(move.x)
                        // Без жестов остаётся только свайп вбок; вниз без броска обложка не идёт.
                        if (upright && (!can.on || !can.throws && move.y > 0)) return@awaitEachGesture
                        begin(CoverHud.Mode.THROW)
                    }
                }
            } else if (mode == CoverHud.Mode.DISC) {
                if ((p - center).getDistance() > half * 0.12f) {
                    var d = angleOf(p) - angleOf(last)
                    if (d > PI) d -= (2 * PI).toFloat() else if (d < -PI) d += (2 * PI).toFloat()
                    val dt = (c.uptimeMillis - c.previousUptimeMillis).coerceAtLeast(1L) / 1000.0
                    val sec = d / (2 * PI) * can.turnSec
                    val end = (h.track?.durationMs ?: 0L) / 1000.0
                    turned = (from + turned + sec).coerceIn(0.0, maxOf(0.0, end - 0.5)) - from
                    spin += (sec / dt - spin) * 0.5
                    h.angle.floatValue = angleOf(p)
                    if (!refused) Hand.turn(sec, spin)
                    val at = Hand.positionMs?.let { it / 1000 } ?: (from + turned)
                    h.now.doubleValue = at
                    CoverHud.sec.doubleValue = at
                    ticks.at(at, h.map, can.turnSec)
                }
            } else if (mode == CoverHud.Mode.LOOP) {
                val n = HandMath.loopBeats((p.x - loopX) / density)
                if (n != beats) {
                    beats = n
                    Hand.loop(n)
                    Buzz.play(Buzz.Touch.CLICK, 0.7f)
                }
                span = Hand.state.value.loop ?: span
            } else if (mode == CoverHud.Mode.THROW) {
                // Вниз и вверх без бросков обложка идёт туго: там только очередь.
                h.off = Offset(move.x, if (can.throws) move.y else if (can.on) move.y * 0.4f else 0f)
                val aim = HandMath.throwOf(move / density, Offset.Zero)?.takeIf { allowed(it, can) }
                if (aim != CoverHud.aim) {
                    CoverHud.aim = aim
                    if (aim != null) Buzz.play(Buzz.Touch.CLICK, 0.7f)
                }
            }
            last = p
            if (mode != CoverHud.Mode.NONE) e.changes.forEach { it.consume() }
        }
        if (!finished) return@awaitEachGesture

        val v = speedOf.calculateVelocity().let { Offset(it.x, it.y) } / density
        val move = (last - start) / density
        when (mode) {
            CoverHud.Mode.THROW -> {
                val to = HandMath.throwOf(move, v)?.takeIf { allowed(it, can) }
                if (to != null) h.perform(to)
                h.land(to, Size(size.width.toFloat(), size.height.toFloat()))
            }
            CoverHud.Mode.DISC -> {
                val quick = HandMath.straight(path, (last - start).getDistance(), time - down.uptimeMillis)
                val to = if (quick) HandMath.throwOf(move, v)?.takeIf { allowed(it, can) } else null
                if (to != null) {
                    Hand.release()
                    h.perform(to)
                } else leaveDisc(h, spin / can.turnSec, from + turned)
            }
            CoverHud.Mode.LOOP -> {
                val s = Hand.state.value.loop ?: span
                Hand.release()
                h.track?.let { t -> if (s != null) CoverHud.offer = CoverHud.Offer(t, s) }
            }
            else -> Unit
        }
    } finally {
        // Сюда попадаем и когда экран закрыли под пальцем: звук обязан вернуться плееру.
        if (mode != CoverHud.Mode.NONE) {
            h.set(CoverHud.Mode.NONE)
            CoverHud.aim = null
            h.rate.floatValue = 1f
            if (Hand.state.value.mode != HandMode.NONE || mode == CoverHud.Mode.STRETCH) Hand.release()
            if (!finished) h.off = Offset.Zero
        }
    }
}

private fun allowed(to: Throw, can: CoverCan) = when (to) {
    Throw.LEFT, Throw.RIGHT -> true
    Throw.UP -> can.on
    Throw.DOWN -> can.throws
}

/** Отпустили диск: сильный рывок — к припеву, иначе играем с места под пальцем. [at] — это место, если звук так и не включился. */
private fun leaveDisc(h: CoverHand, turns: Double, at: Double) {
    val sounded = Hand.active
    val jump = abs(turns) > SPIN
    val forward = turns > 0
    val ok: Boolean
    if (sounded) ok = Hand.release(if (jump) sign(turns).toInt() else 0)
    else {
        Hand.release()
        val to = if (jump) h.map?.chorusFrom(at.toFloat(), forward) else null
        ok = to != null
        h.vm.seekToMs(((to?.toDouble() ?: at) * 1000).toLong())
    }
    if (!jump) return
    Buzz.play(if (ok) Buzz.Touch.SNAP else Buzz.Touch.TICK)
    CoverHud.note = if (ok) (if (forward) "Следующий припев" else "Прошлый припев") else "Припева в эту сторону нет"
}

/** Очередь: свайп вверх ниже обложки. Кнопки и полосы прокрутки под пальцем забирают касание себе. */
internal fun Modifier.queueSwipe(on: Boolean, onQueue: () -> Unit): Modifier = if (!on) this else pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        // Обложка получает касание раньше экрана и успевает себя отметить.
        if (CoverHud.touched == down.uptimeMillis || down.position.y < size.height * 0.35f) return@awaitEachGesture
        val slop = viewConfiguration.touchSlop
        var mine = false
        var up = 0f
        while (true) {
            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!mine && c.isConsumed) break
            val d = c.position - down.position
            if (!c.pressed) {
                if (mine && up < -90.dp.toPx()) onQueue()
                break
            }
            if (!mine) {
                if (abs(d.x) > slop && abs(d.x) >= abs(d.y) || d.y > slop) break
                if (d.y < -slop && -d.y > abs(d.x) * 1.5f) mine = true
            }
            if (mine) {
                up = d.y
                c.consume()
            }
        }
    }
}

/** Прошлая доля под пальцем: на каждой новой — щелчок. */
internal class BeatTicks {
    private var last = Int.MIN_VALUE

    fun at(sec: Double, map: SongMap?, turn: Double) {
        val i = if (map != null && map.rhythmic) java.util.Arrays.binarySearch(map.beats, sec.toFloat()).let { if (it < 0) -it - 2 else it }
        else Math.floor(sec / turn * 8).toInt()
        if (last != Int.MIN_VALUE && i != last) Buzz.play(Buzz.Touch.TICK, if (map != null && map.rhythmic && Math.floorMod(i - map.bar, 4) == 0) 1f else 0.55f)
        last = i
    }
}

internal fun loopName(beats: Int) = when (beats) { 1 -> "1 доля"; 2 -> "2 доли"; 4 -> "Такт"; else -> "${beats / 4} такта" }

/** Подпись жеста над обложкой и кнопка «В Моменты». */
@Composable
internal fun HandHud(vm: MainViewModel, modifier: Modifier) {
    val ui = LocalUi.current
    val t = ui.t
    val hand by Hand.state.collectAsState()
    val mode = CoverHud.mode
    val aim = CoverHud.aim
    val note = CoverHud.note
    val offer = CoverHud.offer
    var speed by remember { mutableDoubleStateOf(1.0) }
    LaunchedEffect(mode) {
        while (mode == CoverHud.Mode.DISC || mode == CoverHud.Mode.STRETCH) {
            speed = Hand.velocity
            delay(100)
        }
    }
    LaunchedEffect(note) { if (note != null) { delay(1800); CoverHud.note = null } }
    LaunchedEffect(offer) { if (offer != null) { delay(7000); if (CoverHud.offer === offer) CoverHud.offer = null } }
    val span = hand.loop.takeIf { mode == CoverHud.Mode.LOOP } ?: offer?.span
    val title = when {
        mode == CoverHud.Mode.DISC -> formatTime((CoverHud.sec.doubleValue * 1000).toLong())
        mode == CoverHud.Mode.STRETCH -> if (speed < 0.97) "Slowed" else if (speed > 1.03) "Nightcore" else "Обычная скорость"
        mode == CoverHud.Mode.THROW -> when (aim) {
            Throw.LEFT -> "Дальше"
            Throw.RIGHT -> "Назад"
            Throw.UP -> if (ui.look.handThrow) "Ещё раз" else "Очередь"
            Throw.DOWN -> "В плейлист"
            null -> null
        }
        span != null -> "Петля"
        else -> note
    }
    val detail = when {
        mode == CoverHud.Mode.DISC -> if (CoverHud.silent) "без звука" else String.format(Locale.US, "%.1f×", speed)
        mode == CoverHud.Mode.STRETCH -> String.format(Locale.US, "%.2f×", speed)
        mode != CoverHud.Mode.THROW && span != null -> String.format(Locale.US, "%.1f", (span.to - span.from) / 1000) + " " + I18n.tr("с")
        else -> null
    }
    // Пока подпись тает, показываем прошлый текст, а не пустоту.
    val held = remember { arrayOfNulls<String>(2) }
    if (title != null) { held[0] = title; held[1] = detail }
    AnimatedVisibility(title != null, modifier, enter = fadeIn(tween(90)), exit = fadeOut(tween(160))) {
        Row(
            Modifier.padding(horizontal = 16.dp).widthIn(max = 420.dp).panelSurface(RoundedCornerShape(if (t.square) 0.dp else 20.dp))
                .padding(start = 16.dp, end = if (span != null) 6.dp else 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f, fill = false).padding(vertical = 4.dp)) {
                Text(held[0].orEmpty(), color = t.text, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                held[1]?.let { Text(it, color = t.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
            if (span != null && mode != CoverHud.Mode.THROW) Box(Modifier.padding(start = 14.dp)) {
                TipButton("В Моменты", primary = true) {
                    val tr = offer?.track ?: vm.player.value.current
                    if (tr != null) vm.saveMoment(tr, span)
                    CoverHud.offer = null
                }
            }
        }
    }
}
