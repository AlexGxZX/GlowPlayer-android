package com.glow.player.playback

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.glow.player.data.Diag
import com.glow.player.data.FeatureStore
import com.glow.player.data.LoopSpan
import com.glow.player.data.PcmReader
import com.glow.player.data.SongMaps
import com.glow.player.data.Yandex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

enum class HandMode { NONE, DISC, STRETCH, LOOP }

/**
 * Glow X: песня в руках. Экран говорит, что делает палец, служба подменяет звук плеера своим быстрым и потом возвращает.
 * Всё вызывать из главного потока.
 */
object Hand {
    data class State(val mode: HandMode = HandMode.NONE, val loop: LoopSpan? = null)

    /** Замеры последнего касания: ради них и сделана «Проба рук». */
    data class Measures(
        /** Через сколько мс после касания место под пальцем было готово. */
        val tapeMs: Int = -1,
        /** Задержка вывода, мс. */
        val outMs: Int = -1,
        /** За сколько мс плеер вернулся после отпускания. */
        val returnMs: Int = -1,
        /** Насколько мс разошлись «Рука» и плеер в момент возврата. */
        val driftMs: Int = 0,
        val fast: Boolean = false,
        val underruns: Int = 0,
        val gaps: Int = 0,
        val touches: Int = 0,
    )

    internal val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    internal val _measures = MutableStateFlow(Measures())
    val measures: StateFlow<Measures> = _measures

    @Volatile internal var control: HandControl? = null

    val active: Boolean get() = control?.sounding == true

    /** Место, которое слышно сейчас, мс от начала трека. null — играет обычный плеер. */
    val positionMs: Double? get() = control?.takeIf { it.sounding }?.position

    /** Скорость, с которой песня едет под пальцем: 1 — обычная, меньше нуля — назад. */
    val velocity: Double get() = control?.takeIf { it.sounding }?.speed ?: 1.0

    /** Палец коснулся: готовим звук вокруг этого места. Возвращает причину, если с этим треком «Рука» не работает. */
    fun touch(): String? = control?.touch() ?: if (control == null) "Включи трек" else null

    /** Взяли пластинку. */
    fun hold() = control?.grab(HandMode.DISC)

    /** Пластинка сдвинулась под пальцем на [sec] и едет со скоростью [speed] (1 — как обычно, меньше нуля — назад). */
    fun turn(sec: Double, speed: Double) = control?.turn(sec, speed)

    /** Скорость для slowed (меньше 1) и nightcore (больше 1). */
    fun stretch(rate: Double) = control?.stretch(rate)

    /** Петля в [beats] долей вокруг текущего места. Повторный вызов меняет длину. */
    fun loop(beats: Int) = control?.loop(beats)

    /** Петля по готовому отрезку — сохранённый момент. */
    fun loop(span: LoopSpan) = control?.loop(span)

    /** Slowed и nightcore меняют только темп, голос не едет вверх и вниз. */
    @Volatile var keepVoice = true

    /** Отпустили. [chorus]: 1 — прыгнуть к следующему припеву, −1 — к прошлому. Возвращает, вышел ли прыжок. */
    fun release(chorus: Int = 0): Boolean = control?.release(chorus) == true

    fun clearMeasures() {
        _measures.value = Measures()
    }
}

@OptIn(UnstableApi::class)
internal class HandControl(
    private val context: Context,
    private val p: ExoPlayer,
    private val handler: Handler,
    /** Громкость плеера: 0 — молчит, пока звучит «Рука»; переход за столько-то мс. */
    private val main: (Float, Long) -> Unit,
    private val focus: (Boolean) -> Boolean,
) {
    private var tape: HandTape? = null
    private var tapeKey: String? = null
    private var mixer: HandMixer? = null
    private var out: HandOutput? = null

    /** Начало трека внутри файла, сек (у треков из .cue). */
    private var offset = 0.0
    private var base = 1.0
    private var wasPlaying = false
    private var finger = 0.0
    private var touchedAt = 0L
    /** Что просят, пока звук ещё не готов. */
    private var wanted = HandMode.NONE
    private var wantedLoop = 0
    private var wantedSpan: LoopSpan? = null
    private var wantedRate = 1.0
    private var wantedSince = 0L
    /** Средняя задержка перемотки плеера, сек: на столько вперёд ставим его при возврате. */
    private var lead = 0.15

    var sounding = false
        private set
    private var returning = false

    val position: Double get() = ((mixer?.position ?: 0.0) - offset) * 1000.0

    val speed: Double get() = mixer?.velocity ?: 1.0

    private val item get() = p.currentMediaItem

    fun touch(): String? {
        val it = item ?: return "Включи трек"
        val uri = it.localConfiguration?.uri ?: return "Включи трек"
        if (it.mediaId.toLongOrNull()?.let(Yandex::isYm) == true || uri.scheme == Yandex.SCHEME) return "С треками из сети это не работает"
        if (AudioFx.bitPerfect) return "Выключи bit-perfect: он не пропускает другой звук"
        if (tapeKey != uri.toString() || tape?.broken == true && SystemClock.elapsedRealtime() - touchedAt > 5_000) {
            dropTape()
            tapeKey = uri.toString()
            val app = context.applicationContext
            tape = HandTape { PcmReader(app, uri) }
        }
        val t = tape!!
        if (t.broken) return "Этот файл телефон не умеет распаковать"
        offset = it.clippingConfiguration.startPositionMs / 1000.0
        handler.removeCallbacks(rest)
        handler.removeCallbacks(forget)
        touchedAt = SystemClock.elapsedRealtime()
        if (!sounding) t.aim(here())
        if (out == null || out!!.failed) {
            out?.close()
            val dev = AudioRoute.preferredId.value?.let { id ->
                (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { d -> d.id == id }
            }
            out = runCatching {
                HandOutput(context, dev) { pcm, n -> mixer?.render(pcm, n) ?: pcm.fill(0) }
            }.onFailure { e -> Diag.log("рука", e.message.orEmpty()) }.getOrNull() ?: return "Телефон не дал открыть звук"
            mixer = null
        }
        if (mixer == null || mixerTape !== t) {
            mixerTape = t
            mixer = HandMixer(t, out!!.rate)
        }
        measuring = true
        handler.removeCallbacks(tick)
        handler.post(tick)
        handler.postDelayed(rest, REST_MS)
        return null
    }

    private var mixerTape: HandTape? = null
    private var measuring = false

    /** Место плеера, сек файла. */
    private fun here() = offset + p.currentPosition / 1000.0

    fun grab(mode: HandMode) {
        if (tape == null || mixer == null) return
        handler.removeCallbacks(rest)
        wanted = mode
        wantedSince = SystemClock.elapsedRealtime()
        if (sounding) begin() else tryTake()
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private fun tryTake() {
        val t = tape ?: return
        val m = mixer ?: return
        if (wanted == HandMode.NONE || sounding) return
        if (t.broken || SystemClock.elapsedRealtime() - wantedSince > 3_000) {
            wanted = HandMode.NONE
            return
        }
        val at = here()
        t.aim(at)
        if (!t.has(at - 0.1, at + 0.4)) return
        wasPlaying = p.playWhenReady && p.playbackState != Player.STATE_ENDED
        base = p.playbackParameters.speed.toDouble()
        if (!wasPlaying && !focus(true)) { wanted = HandMode.NONE; return }
        sounding = true
        // Звук, который мы посчитаем сейчас, прозвучит чуть позже.
        val ahead = if (wasPlaying) (out?.latencyMs ?: 0).coerceIn(0, 80) / 1000.0 * base else 0.0
        m.place(at + ahead, if (wasPlaying) base else 0.0)
        out?.setVolume(volume)
        m.fade(1f, 12)
        main(0f, 0L)
        begin()
    }

    /** Звук уже наш — переходим к тому, что просит палец. */
    private fun begin() {
        val m = mixer ?: return
        returning = false
        m.unloop()
        m.keepVoice = wanted == HandMode.STRETCH && Hand.keepVoice
        finger = m.position
        when (wanted) {
            HandMode.DISC -> m.follow(finger, 0.0)
            HandMode.STRETCH -> m.run((if (wasPlaying) base else 1.0) * wantedRate)
            HandMode.LOOP -> setLoop(wantedLoop)
            HandMode.NONE -> Unit
        }
        if (wanted != HandMode.LOOP) Hand._state.value = Hand.State(wanted)
    }

    fun turn(sec: Double, speed: Double) {
        val m = mixer ?: return
        if (!sounding || wanted != HandMode.DISC) return
        val end = tape?.let { if (it.length > 0 && it.rate > 0) it.length.toDouble() / it.rate else null } ?: Double.MAX_VALUE
        val from = offset
        val to = item?.clippingConfiguration?.endPositionMs?.takeIf { it > 0 }?.let { it / 1000.0 } ?: end
        finger = (finger + sec).coerceIn(from, maxOf(from, to - 0.2))
        m.follow(finger, speed)
    }

    fun stretch(rate: Double) {
        wantedRate = rate.coerceIn(0.5, 2.0)
        if (wanted != HandMode.STRETCH) return grab(HandMode.STRETCH)
        if (sounding) mixer?.run((if (wasPlaying) base else 1.0) * wantedRate)
    }

    fun loop(beats: Int) {
        wantedLoop = beats
        wantedSpan = null
        if (wanted != HandMode.LOOP) return grab(HandMode.LOOP)
        if (sounding) setLoop(beats)
    }

    fun loop(span: LoopSpan) {
        wantedSpan = span
        if (wanted != HandMode.LOOP) return grab(HandMode.LOOP)
        if (sounding) setLoop(0)
    }

    private fun setLoop(beats: Int) {
        val m = mixer ?: return
        val now = m.position - offset
        wantedSpan?.let { s ->
            if (now * 1000 !in s.from - 20..s.to) {
                m.place(offset + s.from / 1000, if (wasPlaying) base else 1.0)
                tape?.aim(offset + s.from / 1000)
            }
            m.run(if (wasPlaying) base else 1.0)
            m.loop(offset + s.from / 1000, offset + s.to / 1000)
            Hand._state.value = Hand.State(HandMode.LOOP, s)
            return
        }
        val id = item?.mediaId?.toLongOrNull()
        val span = SongMaps.current.value?.takeIf { it.first == id }?.second?.loopAt(now, beats) ?: run {
            // Карты ещё нет: длину берём по темпу, если он известен.
            val bpm = FeatureStore.features.value[id]?.bpm?.takeIf { it in 60f..200f } ?: 120f
            LoopSpan(now * 1000, (now + beats * 60.0 / bpm) * 1000)
        }
        m.run(if (wasPlaying) base else 1.0)
        m.loop(offset + span.from / 1000, offset + span.to / 1000)
        Hand._state.value = Hand.State(HandMode.LOOP, span)
    }

    fun release(chorus: Int): Boolean {
        val m = mixer
        val had = wanted
        wanted = HandMode.NONE
        if (m == null || !sounding) {
            settle()
            return false
        }
        if (had == HandMode.NONE && returning) return false
        m.unloop()
        val now = (m.position - offset).toFloat()
        val to = if (chorus == 0) null else SongMaps.current.value
            ?.takeIf { it.first == item?.mediaId?.toLongOrNull() }?.second?.chorusFrom(now, chorus > 0)
        Hand._state.value = Hand.State()
        returning = true
        if (!wasPlaying) {
            m.fade(0f, 60)
            m.run(0.0)
            p.seekTo((((to?.toDouble()) ?: (m.position - offset)) * 1000).toLong().coerceAtLeast(0))
            handler.postDelayed({ if (returning && sounding) finish() }, 80)
            return to != null
        }
        m.run(base)
        val token = ++returnToken
        // После диска и сжатия скорость ещё едет к обычной: сначала выровняться, потом менять звук.
        val wait = if (to != null || abs(m.velocity - base) < 0.02) 0L else 260L
        handler.postDelayed({ if (token == returnToken && returning) bringBack(token, to) }, wait)
        return to != null
    }

    private var returnToken = 0

    private fun bringBack(token: Int, to: Float?) {
        val m = mixer ?: return
        val dst = to?.toDouble() ?: (m.position - offset - (out?.latencyMs ?: 0).coerceAtLeast(0) / 1000.0 + lead * base)
        val ms = (dst * 1000).toLong().coerceIn(0L, (p.duration - 300).coerceAtLeast(0L))
        val from = SystemClock.elapsedRealtime()
        p.seekTo(ms)
        val poll = object : Runnable {
            override fun run() {
                if (token != returnToken || !returning) return
                val spent = SystemClock.elapsedRealtime() - from
                val alive = p.isPlaying && p.currentPosition > ms + 2
                if (!alive && spent < 3_000) {
                    handler.postDelayed(this, 6L)
                    return
                }
                if (to == null && alive) {
                    val took = spent / 1000.0 - (p.currentPosition - ms) / 1000.0 / base
                    lead = (lead * 0.5 + took * 0.5).coerceIn(0.02, 0.8)
                    Hand._measures.value = Hand._measures.value.copy(
                        returnMs = spent.toInt(),
                        driftMs = (position - p.currentPosition).toInt() - (out?.latencyMs ?: 0).coerceAtLeast(0),
                    )
                }
                m.fade(0f, 50)
                main(1f, 50L)
                finish()
            }
        }
        handler.postDelayed(poll, 6L)
    }

    /** Звук снова у плеера. */
    private fun finish() {
        val paused = !wasPlaying
        sounding = false
        returning = false
        Hand._state.value = Hand.State()
        if (paused) {
            main(1f, 0L)
            focus(false)
        }
        settle()
        val s = Hand._measures.value
        Diag.log(
            "рука", "касание: место ${s.tapeMs} мс, вывод ${s.outMs} мс${if (s.fast) "" else " (обычный путь)"}, " +
                "возврат ${s.returnMs} мс, расхождение ${s.driftMs} мс, срывы ${s.underruns}, дырки ${s.gaps}",
        )
    }

    /** Трек сменился, музыку поставили на паузу, позвонили: отдать звук сразу. */
    fun drop() {
        returnToken++
        wanted = HandMode.NONE
        if (!sounding) return
        mixer?.unloop()
        mixer?.fade(0f, 25)
        main(1f, 0L)
        if (!wasPlaying) focus(false)
        sounding = false
        returning = false
        Hand._state.value = Hand.State()
        settle()
    }

    var volume = 1f
        set(v) {
            field = v
            if (sounding) out?.setVolume(v)
        }

    private val tick = object : Runnable {
        override fun run() {
            val t = tape ?: return
            val m = mixer ?: return
            if (measuring && t.has(here() - 0.1, here() + 0.4)) {
                measuring = false
                val s = Hand._measures.value
                Hand._measures.value = s.copy(tapeMs = (SystemClock.elapsedRealtime() - touchedAt).toInt(), touches = s.touches + 1)
            }
            if (!sounding) tryTake() else {
                t.aim(m.position)
                if (!returning) keepMain()
                out?.let { o ->
                    val s = Hand._measures.value
                    val n = s.copy(outMs = o.latencyMs, fast = o.fast, underruns = o.underruns, gaps = m.gaps)
                    if (n != s) Hand._measures.value = n
                }
            }
            if (sounding || wanted != HandMode.NONE || measuring && !t.broken) handler.postDelayed(this, if (sounding) 30L else 6L)
        }
    }

    /** Плеер под «Рукой» идёт дальше без звука: у конца трека отводим его назад, иначе включится следующий. */
    private fun keepMain() {
        val d = p.duration
        if (!wasPlaying || d <= 0 || d - p.currentPosition > 4_000) return
        p.seekTo(position.toLong().coerceIn(0L, (d - 12_000).coerceAtLeast(0L)))
    }

    /** Больше не трогают: через несколько секунд закрываем вывод, через минуту — забываем звук. */
    private fun settle() {
        handler.removeCallbacks(rest)
        handler.postDelayed(rest, REST_MS)
    }

    private val rest = Runnable {
        if (sounding || wanted != HandMode.NONE) return@Runnable
        measuring = false
        tape?.rest()
        out?.close()
        out = null
        mixer = null
        handler.postDelayed(forget, 60_000)
    }
    private val forget = Runnable { if (out == null) dropTape() }

    private fun dropTape() {
        handler.removeCallbacks(forget)
        tape?.close()
        tape = null
        tapeKey = null
    }

    fun close() {
        drop()
        out?.close()
        out = null
        mixer = null
        dropTape()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(rest)
    }

    private companion object {
        const val REST_MS = 4_000L
    }
}
