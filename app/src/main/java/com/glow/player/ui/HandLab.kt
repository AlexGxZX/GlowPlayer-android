package com.glow.player.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.PlayerUi
import com.glow.player.data.PartKind
import com.glow.player.data.SongMap
import com.glow.player.data.SongMapper
import com.glow.player.data.SongMaps
import com.glow.player.playback.AudioRoute
import com.glow.player.playback.Hand
import com.glow.player.playback.HandMode
import com.glow.player.playback.StepProbe
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sign

/*
 * Glow X, этап 1: «Проба рук». Одна пластинка, на которой проверяются диск, сжатие и петля, и замеры:
 * по ним решаем, успевает ли звук за пальцем. Сами жесты переедут на обложки всех стилей на этапе 2.
 */

/** Где сейчас песня, секунды: между редкими сообщениями плеера время ведём сами, под пальцем — берём у «Руки». */
private class Playhead {
    val sec = mutableDoubleStateOf(0.0)
    var playing = false
    var known = 0.0
    var fresh = false

    fun frame(dt: Double) {
        Hand.positionMs?.let { sec.doubleValue = (it / 1000).coerceAtLeast(0.0); fresh = false; return }
        if (fresh) {
            fresh = false
            // Небольшое расхождение не показываем: диск не должен дёргаться.
            if (abs(known - sec.doubleValue) > 0.35) sec.doubleValue = known
            else sec.doubleValue += (known - sec.doubleValue) * 0.2
        }
        if (playing) sec.doubleValue += dt
    }
}

@Composable
fun HandLabScreen(vm: MainViewModel, player: PlayerUi, bitmap: ImageBitmap?, onBack: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val context = LocalContext.current
    val view = LocalView.current
    val pos by vm.position.collectAsStateWithLifecycle()
    val measures by Hand.measures.collectAsStateWithLifecycle()
    val hand by Hand.state.collectAsStateWithLifecycle()
    val maps by SongMaps.current.collectAsStateWithLifecycle()
    val map = maps?.takeIf { it.first == player.current?.id }?.second
    var turnSec by rememberSaveable { mutableIntStateOf(4) }
    var loopBeats by rememberSaveable { mutableIntStateOf(4) }
    var refusal by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }

    val head = remember { Playhead() }
    head.playing = player.isPlaying
    LaunchedEffect(pos) { head.known = pos.positionMs / 1000.0; head.fresh = true }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { n ->
            if (last != 0L) head.frame(((n - last) / 1e9).coerceAtMost(0.1))
            last = n
        }
    }
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false; Hand.release() }
    }

    Box(Modifier.fillMaxSize()) {
        AmbientBackdrop(ui.accent, ui.glow * 0.7f)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface)
                Text("Проба рук", color = t.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f).padding(start = 12.dp))
                RoundIconButton(
                    if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (player.isPlaying) "Пауза" else "Играть",
                    vm::togglePlay, background = t.surface,
                )
            }
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                    val side = minOf(maxWidth, 380.dp)
                    Record(
                        player, bitmap, map, head, turnSec, loopBeats, hand,
                        onTouch = { refusal = it; note = null },
                        onJump = { ok, forward -> note = if (ok) (if (forward) "Следующий припев" else "Прошлый припев") else "Припева в эту сторону нет" },
                        Modifier.size(side),
                    )
                }
                Status(player, hand, refusal, note, head)
                MapStrip(map, player, head) { vm.seekToMs((it * 1000).toLong()) }

                SectionLabel("Как пробовать")
                Card {
                    Column(Modifier.padding(16.dp)) {
                        Step("Диск", "Веди пластинку по кругу. Медленно — слышно каждый звук, резко крутани и отпусти — прыжок к припеву")
                        Step("Сжатие", "Разведи два пальца — slowed, сведи — nightcore. Отпустил — всё вернулось")
                        Step("Петля", "Удержи палец на месте — кусок повторяется ровно в такт")
                    }
                    Divider()
                    Column(Modifier.padding(16.dp)) {
                        Text("Оборот пластинки", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
                        ChoiceChips(listOf(2, 4, 8), turnSec, { "$it с" }) { turnSec = it }
                        Spacer(Modifier.height(12.dp))
                        Text("Длина петли", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
                        ChoiceChips(listOf(1, 2, 4, 8), loopBeats, { loopName(it) }) { loopBeats = it }
                    }
                }

                SectionLabel("Замеры")
                Card {
                    Column(Modifier.padding(16.dp)) {
                        Fact("Звук под пальцем готов", if (measures.tapeMs < 0) "—" else "${measures.tapeMs} мс")
                        Fact("Задержка вывода", if (measures.outMs < 0) "—" else "${measures.outMs} мс" + if (measures.fast) "" else " · обычный путь")
                        Fact("Возврат к плееру", if (measures.returnMs < 0) "—" else "${measures.returnMs} мс")
                        Fact("Срывы звука", "${measures.underruns + measures.gaps}")
                        Text(
                            "Коснись пластинки несколько раз. По Bluetooth звук всегда запаздывает, проверяй на динамике или в проводных.",
                            color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }

                BuzzCard()
                StepsCard(player.isPlaying)
                Spacer(Modifier.height(18.dp))
                TipButton("Отправить замеры", primary = true, Modifier.fillMaxWidth()) { share(context, report(map, vm.appVersion)) }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

private fun loopName(beats: Int) = when (beats) { 1 -> "1 доля"; 2 -> "2 доли"; 4 -> "Такт"; else -> "${beats / 4} такта" }

@Composable
private fun Step(title: String, text: String) {
    val t = LocalUi.current.t
    Text(title, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    Text(text, color = t.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))
}

@Composable
private fun Fact(name: String, value: String) {
    val t = LocalUi.current.t
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(name, color = t.muted, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Text(value, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
    }
}

@Composable
private fun Status(player: PlayerUi, hand: Hand.State, refusal: String?, note: String?, head: Playhead) {
    val ui = LocalUi.current
    var speed by remember { mutableDoubleStateOf(1.0) }
    LaunchedEffect(hand.mode) {
        // Скорость под пальцем меняется каждый кадр, глазу хватает десяти раз в секунду.
        while (hand.mode == HandMode.DISC || hand.mode == HandMode.STRETCH) {
            speed = Hand.velocity
            kotlinx.coroutines.delay(100)
        }
    }
    fun x(v: Double) = String.format(Locale.US, "%.2f×", v)
    val text = when {
        refusal != null -> refusal
        hand.mode == HandMode.DISC -> "${formatTime((head.sec.doubleValue * 10).toLong() * 100)} · ${x(speed)}"
        hand.mode == HandMode.STRETCH -> (if (speed < 0.97) "Slowed" else if (speed > 1.03) "Nightcore" else "Обычная скорость") + " · ${x(speed)}"
        hand.mode == HandMode.LOOP -> hand.loop?.let { I18n.tr("Петля") + " · " + String.format(Locale.US, "%.2f", (it.to - it.from) / 1000) + " " + I18n.tr("с") } ?: "Петля"
        note != null -> note
        player.current == null -> "Включи трек"
        else -> player.current.title
    }
    Text(
        text, color = if (refusal == null && hand.mode != HandMode.NONE) ui.accentText else ui.t.text, fontSize = 17.sp, fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 12.dp),
    )
}

// ---------------------------------------------------------------- Пластинка

@Composable
private fun Record(
    player: PlayerUi, bitmap: ImageBitmap?, map: SongMap?, head: Playhead, turnSec: Int, loopBeats: Int, hand: Hand.State,
    onTouch: (String?) -> Unit, onJump: (Boolean, Boolean) -> Unit, modifier: Modifier,
) {
    val ui = LocalUi.current
    val turn by rememberUpdatedState(turnSec.toDouble())
    val beats by rememberUpdatedState(loopBeats)
    val touched by rememberUpdatedState(onTouch)
    val jumped by rememberUpdatedState(onJump)
    val song by rememberUpdatedState(map)
    val rim = lerp(Color.Black, ui.accent, 0.10f)
    Box(
        modifier
            .semantics { contentDescription = I18n.tr("Пластинка") }
            .pointerInput(Unit) { recordGestures({ turn }, { beats }, { song }, { head.sec.doubleValue }, { touched(it) }, { ok, f -> jumped(ok, f) }) },
        contentAlignment = Alignment.Center,
    ) {
        // Винил крутится вместе с песней: один оборот — столько секунд, сколько выбрано, поэтому диск не выскальзывает из-под пальца.
        Box(
            Modifier.fillMaxSize().graphicsLayer { rotationZ = ((head.sec.doubleValue / turn) % 1.0 * 360.0).toFloat() },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.fillMaxSize().drawWithCache {
                    val r = size.minDimension / 2
                    val shine = Brush.sweepGradient(
                        0f to Color.White.copy(alpha = 0.02f), 0.12f to Color.White.copy(alpha = 0.16f), 0.24f to Color.White.copy(alpha = 0.02f),
                        0.5f to Color.White.copy(alpha = 0.02f), 0.62f to Color.White.copy(alpha = 0.13f), 0.76f to Color.White.copy(alpha = 0.02f), 1f to Color.White.copy(alpha = 0.02f),
                    )
                    onDrawBehind {
                        drawCircle(rim, r)
                        var k = 0.60f
                        while (k < 0.985f) {
                            drawCircle(Color.White.copy(alpha = if ((k * 1000).toInt() % 5 == 0) 0.10f else 0.045f), r * k, style = Stroke(1f))
                            k += 0.0125f
                        }
                        drawCircle(shine, r)
                        // Метка на краю: по ней видно, что пластинка едет за пальцем.
                        drawLine(ui.accent, Offset(center.x, center.y - r * 0.97f), Offset(center.x, center.y - r * 0.86f), 5.dp.toPx(), StrokeCap.Round)
                    }
                },
            )
            CoverArt(player.current, Modifier.fillMaxSize(0.58f), CircleShape, bitmap = bitmap)
            Box(Modifier.size(14.dp).drawBehind { drawCircle(Color.Black.copy(alpha = 0.55f)); drawCircle(Color.White.copy(alpha = 0.75f), size.minDimension * 0.28f) })
        }
        // Кольцо поверх: петля — дуга, по которой бежит точка; остальные жесты — просто свечение.
        Canvas(Modifier.fillMaxSize()) {
            if (hand.mode == HandMode.NONE) return@Canvas
            val w = 5.dp.toPx()
            val lp = hand.loop
            drawCircle(ui.accent.copy(alpha = if (lp == null) 0.85f else 0.25f), size.minDimension / 2 - w, style = Stroke(w))
            if (lp != null) {
                val k = ((head.sec.doubleValue * 1000 - lp.from) / (lp.to - lp.from)).coerceIn(0.0, 1.0).toFloat()
                drawArc(ui.accent, -90f, 360f * k, false, Offset(w, w), Size(size.width - 2 * w, size.height - 2 * w), style = Stroke(w, cap = StrokeCap.Round))
            }
        }
    }
}

/** Прошлая доля под пальцем: на каждой новой — щелчок. */
private class BeatTicks {
    private var last = Int.MIN_VALUE

    fun at(sec: Double, map: SongMap?, turn: Double) {
        val i = if (map != null && map.rhythmic) java.util.Arrays.binarySearch(map.beats, sec.toFloat()).let { if (it < 0) -it - 2 else it }
        else Math.floor(sec / turn * 8).toInt()
        if (last != Int.MIN_VALUE && i != last) Buzz.play(Buzz.Touch.TICK, if (map != null && map.rhythmic && Math.floorMod(i - map.bar, 4) == 0) 1f else 0.55f)
        last = i
    }
}

private suspend fun PointerInputScope.recordGestures(
    turn: () -> Double, beats: () -> Int, map: () -> SongMap?, place: () -> Double, onTouch: (String?) -> Unit, onJump: (Boolean, Boolean) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val center = Offset(size.width / 2f, size.height / 2f)
    val radius = minOf(size.width, size.height) / 2f
    if ((down.position - center).getDistance() > radius) return@awaitEachGesture
    down.consume()
    val refusal = Hand.touch()
    onTouch(refusal)
    if (refusal != null) return@awaitEachGesture

    var mode = HandMode.NONE
    var angle = 0f
    var time = down.uptimeMillis
    var speed = 0.0
    var span = 0f
    var step = 0
    var moved = Offset.Zero
    val ticks = BeatTicks()
    // Пружина от дрожи: жест начинается, когда палец сдвинулся по-настоящему.
    val slop = viewConfiguration.touchSlop * 0.6f
    fun angleOf(p: Offset) = atan2(p.y - center.y, p.x - center.x)
    angle = angleOf(down.position)

    while (true) {
        val e = if (mode == HandMode.NONE) {
            val left = down.uptimeMillis + HOLD_MS - time
            if (left <= 0) null else withTimeoutOrNull(left) { awaitPointerEvent() }
        } else awaitPointerEvent()
        if (e == null) {
            // Палец не двигается: петля.
            mode = HandMode.LOOP
            Hand.loop(beats())
            Buzz.play(Buzz.Touch.SNAP)
            continue
        }
        val on = e.changes.filter { it.pressed }
        time = e.changes.maxOf { it.uptimeMillis }.coerceAtLeast(time)
        if (on.isEmpty()) {
            e.changes.forEach { it.consume() }
            break
        }
        if (on.size >= 2) {
            val d = hypot(on[0].position.x - on[1].position.x, on[0].position.y - on[1].position.y).coerceAtLeast(1f)
            if (mode != HandMode.STRETCH) {
                mode = HandMode.STRETCH
                span = d
                step = 0
                Buzz.play(Buzz.Touch.CLICK)
            }
            // Растянул — медленнее и ниже, сжал — быстрее и выше.
            val rate = (d / span).toDouble().pow(-0.6).coerceIn(0.55, 1.7)
            Hand.stretch(rate)
            val now = Math.round(rate * 20).toInt()
            if (step != 0 && now != step) Buzz.play(Buzz.Touch.TICK, if (now == 20) 1f else 0.5f)
            step = now
        } else if (mode == HandMode.NONE || mode == HandMode.DISC) {
            val c = on[0]
            val was = angleOf(c.previousPosition)
            if (mode == HandMode.NONE) {
                moved = c.position - down.position
                if (moved.getDistance() > slop) {
                    mode = HandMode.DISC
                    Hand.hold()
                    Buzz.play(Buzz.Touch.CLICK, 0.7f)
                    angle = angleOf(c.position)
                }
            } else if ((c.position - center).getDistance() > radius * 0.12f) {
                var d = angleOf(c.position) - was
                if (d > PI) d -= (2 * PI).toFloat() else if (d < -PI) d += (2 * PI).toFloat()
                val dt = (c.uptimeMillis - c.previousUptimeMillis).coerceAtLeast(1L) / 1000.0
                val sec = d / (2 * PI) * turn()
                speed += (sec / dt - speed) * 0.5
                angle += d
                Hand.turn(sec, speed)
                ticks.at(place(), map(), turn())
            }
        }
        e.changes.forEach { it.consume() }
    }

    // Скорость в оборотах в секунду: резкий бросок — к припеву.
    val throwing = mode == HandMode.DISC && abs(speed) / turn() > THROW
    if (throwing) {
        val ok = Hand.release(sign(speed).toInt())
        Buzz.play(if (ok) Buzz.Touch.SNAP else Buzz.Touch.TICK)
        onJump(ok, speed > 0)
    } else Hand.release()
}

/** Столько держим палец на месте, чтобы началась петля. */
private const val HOLD_MS = 350L
/** Оборотов в секунду, с которых движение считается броском. */
private const val THROW = 1.3

// ---------------------------------------------------------------- Карта трека

private fun partColor(k: PartKind, accent: Color): Color = when (k) {
    PartKind.CHORUS -> accent
    PartKind.BUILD -> accent.copy(alpha = 0.65f)
    PartKind.VERSE -> accent.copy(alpha = 0.38f)
    PartKind.BREAK -> accent.copy(alpha = 0.18f)
    PartKind.INTRO, PartKind.OUTRO -> accent.copy(alpha = 0.26f)
}

@Composable
private fun MapStrip(map: SongMap?, player: PlayerUi, head: Playhead, onSeek: (Double) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val seek by rememberUpdatedState(onSeek)
    val m by rememberUpdatedState(map)
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(64.dp)
                .pointerInput(Unit) { detectTapGestures { p -> m?.let { seek((p.x / size.width * it.duration).toDouble()) } } }
                .drawWithCache {
                    val n = SongMapper.PRINT
                    val bars = map?.let { s ->
                        FloatArray(n) { i -> (0..2).maxOf { b -> (s.print[b * n + i].toInt() and 255) / 255f * (1f - b * 0.12f) } }
                    }
                    val hill = size.height - 10.dp.toPx()
                    val w = size.width / n
                    onDrawBehind {
                        if (map == null || bars == null) {
                            drawRoundRect(t.line, Offset(0f, hill / 2), Size(size.width, 3.dp.toPx()))
                            return@onDrawBehind
                        }
                        for (i in 0 until n) {
                            val part = map.partAt((i + 0.5f) / n * map.duration)
                            val c = part?.let { partColor(it.kind, ui.accent) } ?: ui.accent.copy(alpha = 0.4f)
                            val h = (bars[i] * hill).coerceAtLeast(2f)
                            drawRect(c, Offset(i * w, (hill - h) / 2), Size(w * 0.7f, h))
                        }
                        for (d in map.drops) if (d.power >= 0.4f) drawCircle(t.text, 2.5.dp.toPx(), Offset(d.at / map.duration * size.width, size.height - 4.dp.toPx()))
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val d = map?.duration ?: ((player.current?.durationMs ?: 0L) / 1000f)
                if (d <= 0f) return@Canvas
                val x = (head.sec.doubleValue / d).coerceIn(0.0, 1.0).toFloat() * size.width
                drawLine(t.text, Offset(x, 0f), Offset(x, size.height - 8.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
            }
        }
        val line = when {
            map == null && player.current == null -> ""
            map == null -> "Glow слушает трек и составляет карту. Обычно это несколько секунд"
            !map.rhythmic -> "Ровного ритма не слышно: петля будет без привязки к такту"
            else -> "${Math.round(map.bpm)} BPM · припевов ${map.parts.count { it.kind == PartKind.CHORUS }}" + (map.partAt(head.now().toFloat())?.let { " · " + I18n.tr(it.kind.title).lowercase() } ?: "")
        }
        Text(line, color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Место с точностью до секунды — чтобы подпись не перестраивалась каждый кадр. */
@Composable
private fun Playhead.now(): Int {
    val s by remember { androidx.compose.runtime.derivedStateOf { sec.doubleValue.toInt() } }
    return s
}

// ---------------------------------------------------------------- Вибрация и шаги

@Composable
private fun BuzzCard() {
    val t = LocalUi.current.t
    SectionLabel("Вибрация")
    Card {
        Column(Modifier.padding(16.dp)) {
            Text(Buzz.power.title, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(Buzz.power.about, color = t.muted, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            val all = listOf("Деление" to Buzz.Touch.TICK, "Кнопка" to Buzz.Touch.CLICK, "Встало" to Buzz.Touch.SNAP, "Удар" to Buzz.Touch.THUD)
            // По две в ряд: четыре не помещаются с крупным и пиксельным шрифтом.
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (pair in all.chunked(2)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((name, touch) in pair) TipButton(name, primary = false, Modifier.weight(1f)) { Buzz.play(touch) }
                }
            }
            Text("Все четыре должны отличаться. Сила и выключатель — «Вибрация и звук» в настройках", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun StepsCard(playing: Boolean) {
    val t = LocalUi.current.t
    val context = LocalContext.current
    val r by StepProbe.state.collectAsStateWithLifecycle()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { StepProbe.start(context) }
    SectionLabel("Шаги в кармане")
    Card {
        Column(Modifier.padding(16.dp)) {
            Text(
                "Включи музыку, нажми «Начать», погаси экран и пройди ровно 50 шагов с телефоном в кармане. Проба длится полторы минуты.",
                color = t.muted, fontSize = 13.sp,
            )
            r?.let { s ->
                Spacer(Modifier.height(8.dp))
                if (!s.hasSensor) Text("Датчика движения нет", color = t.text, fontSize = 14.sp) else {
                    if (s.running) Fact("Идёт проба", "${s.seconds} из ${StepProbe.LENGTH_SEC} с")
                    Fact("Экран был погашен", "${s.darkSeconds} с")
                    Fact("Датчик молчал дольше всего", "${s.silenceMs} мс")
                    Fact("Шагов насчитал Glow", "${s.motionSteps}")
                    Fact("Шагов насчитал телефон", if (s.phoneSteps < 0) "нет доступа" else "${s.phoneSteps}")
                }
            }
            Spacer(Modifier.height(12.dp))
            val running = r?.running == true
            TipButton(if (running) "Остановить" else if (playing) "Начать" else "Сначала включи музыку", primary = false, Modifier.fillMaxWidth()) {
                if (running) StepProbe.finish()
                else if (playing) {
                    if (Build.VERSION.SDK_INT >= 29 && !StepProbe.allowed(context)) ask.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                    else StepProbe.start(context)
                }
            }
        }
    }
}

private fun report(map: SongMap?, version: String): String = buildString {
    val m = Hand.measures.value
    appendLine("Glow $version · проба рук")
    appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
    appendLine("Выход: ${AudioRoute.current.value?.let { "${it.kind}, ${it.name}" } ?: "?"}")
    appendLine("Касаний ${m.touches}: звук готов ${m.tapeMs} мс, вывод ${m.outMs} мс (${if (m.fast) "быстрый" else "обычный"} путь), возврат ${m.returnMs} мс, расхождение ${m.driftMs} мс")
    appendLine("Срывы ${m.underruns}, дырки ${m.gaps}")
    SongMaps.lastCost?.let { (ms, len) -> appendLine("Карта: ${ms} мс на трек ${len / 1000} с") }
    map?.let { appendLine("${it.bpm} BPM, ровность ${it.steady}, частей ${it.parts.size}, дропов ${it.drops.size}") }
    appendLine("Вибрация: ${Buzz.power.title}")
    StepProbe.state.value?.let { appendLine("Шаги: погашен ${it.darkSeconds} с, молчание ${it.silenceMs} мс, Glow ${it.motionSteps}, телефон ${it.phoneSteps}") }
}

private fun share(context: Context, text: String) {
    com.glow.player.data.Diag.log("проба рук", text.replace('\n', ' '))
    runCatching {
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }
}
