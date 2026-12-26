package com.glow.player.playback

import android.content.Context
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * 2.3.2: то, что должно работать и после смахивания Glow из недавних.
 * Интерфейс (MainViewModel) при этом закрывается, а PlaybackService играет дальше,
 * поэтому таймер сна, место в очереди и учёт прослушанного живут здесь, на весь процесс.
 */

/** Таймер сна: по времени или через N треков. Исполняет PlaybackService, интерфейс только показывает. */
object SleepTimer {
    /** at — когда остановиться (мс, часы телефона); fadeMs — сколько перед этим затихать; tracksLeft — сколько треков осталось (0 — не по трекам). */
    data class State(val at: Long? = null, val fadeMs: Long = 0L, val tracksLeft: Int = 0) {
        val active get() = at != null || tracksLeft > 0
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    fun minutes(minutes: Int?) {
        val total = (minutes ?: 0) * 60_000L
        _state.value = if (total <= 0) State() else State(at = System.currentTimeMillis() + total, fadeMs = 30_000L.coerceAtMost(total / 2))
    }

    fun afterTracks(count: Int) {
        _state.value = State(tracksLeft = count.coerceAtLeast(1))
    }

    /** Трек закончился: осталось на один меньше. */
    fun trackFinished() {
        val s = _state.value
        if (s.tracksLeft > 1) _state.value = s.copy(tracksLeft = s.tracksLeft - 1)
    }

    fun clear() {
        _state.value = State()
    }

    /** Громкость в этот момент: 1 — обычная, к концу таймера плавно до 0. */
    fun gain(now: Long, s: State = _state.value): Float {
        val at = s.at ?: return 1f
        if (s.fadeMs <= 0) return 1f
        return ((at - now).toFloat() / s.fadeMs).coerceIn(0f, 1f)
    }
}

/**
 * Повтор отрезка A–B, мс от начала трека. С Glow X его держит служба: интерфейс можно закрыть, а отрезок
 * возвращается точно в срок, а не когда экран соберётся проверить.
 */
object AbLoop {
    data class State(val a: Long? = null, val b: Long? = null) {
        val on get() = a != null && b != null
    }

    /** Короче отрезок не ставится. */
    const val MIN_MS = 500L

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    /** Первое нажатие — точка A, второе — B (повтор пошёл), третье — сброс. */
    fun mark(pos: Long): State {
        val s = _state.value
        _state.value = when {
            s.a == null -> State(pos)
            s.b == null && pos > s.a + MIN_MS -> State(s.a, pos)
            else -> State()
        }
        return _state.value
    }

    /** Готовый отрезок: сохранённый момент. */
    fun set(a: Long, b: Long) {
        _state.value = if (b - a >= MIN_MS) State(a, b) else State()
    }

    fun clear() {
        _state.value = State()
    }
}

/** Сохранённая очередь: пишет служба, читают интерфейс при запуске и служба, когда её разбудили кнопкой. */
object ResumeStore {
    data class Saved(val ids: List<String>, val index: Int, val position: Long, val shuffle: Boolean, val repeat: Int, val closed: Boolean)

    /** Очередь — плейлист (не продолжать похожими). Знает только интерфейс. */
    @Volatile var closed = false

    /** Очередь поменялась и ещё не записана. */
    @Volatile private var dirty = true

    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("resume", Context.MODE_PRIVATE)
    private fun file(context: Context) = File(context.filesDir, "resume_queue.txt")

    fun queueChanged() {
        dirty = true
    }

    /** Список очереди (тысячи id) пишем, только когда он изменился; место в треке — каждый раз. */
    fun save(context: Context, p: Player) {
        val n = p.mediaItemCount
        if (n == 0) return
        if (dirty) {
            dirty = false
            val ids = (0 until n).joinToString(",") { p.getMediaItemAt(it).mediaId }
            io.launch {
                runCatching {
                    val f = file(context)
                    val tmp = File(f.parentFile, "resume_queue.tmp")
                    tmp.writeText(ids)
                    if (!tmp.renameTo(f)) f.writeText(ids)
                }
            }
        }
        prefs(context).edit()
            .remove("ids")
            .putInt("index", p.currentMediaItemIndex)
            .putLong("position", p.currentPosition)
            .putBoolean("shuffle", p.shuffleModeEnabled)
            .putBoolean("closed", closed)
            .putInt("repeat", p.repeatMode)
            .apply()
    }

    suspend fun load(context: Context): Saved? = withContext(Dispatchers.IO) {
        val sp = prefs(context)
        val raw = runCatching { file(context).readText() }.getOrNull() ?: sp.getString("ids", null)
        val ids = raw?.split(',')?.filter { it.isNotBlank() }.orEmpty()
        if (ids.isEmpty()) null else Saved(
            ids, sp.getInt("index", 0), sp.getLong("position", 0L),
            sp.getBoolean("shuffle", false), sp.getInt("repeat", Player.REPEAT_MODE_OFF), sp.getBoolean("closed", false),
        )
    }

    /**
     * Где продолжить, если части файлов уже нет: номер среди оставшихся и место в треке.
     * Пропал сам текущий трек — следующий за ним с начала.
     */
    fun place(saved: Saved, exists: (String) -> Boolean): Pair<Int, Long> {
        val before = saved.ids.take(saved.index.coerceIn(0, saved.ids.size)).count(exists)
        val total = saved.ids.count(exists)
        val current = saved.ids.getOrNull(saved.index)
        val index = if (total == 0) 0 else before.coerceAtMost(total - 1)
        return index to if (current != null && exists(current)) saved.position else 0L
    }
}

/**
 * Учёт прослушанного, пока интерфейс закрыт. Служба дописывает строки в файл,
 * MainViewModel при следующем запуске переносит их в историю и статистику.
 */
object ListenLog {
    data class Pending(val plays: List<Pair<Long, Long>>, val listening: Map<String, Long>)

    /** Интерфейс жив и считает сам. */
    @Volatile var uiAlive = false

    // Счёт текущего трека передаётся между интерфейсом и службой, чтобы не засчитать его дважды.
    var mediaId: String? = null
    var listened = 0L
    var counted = false

    private var unsaved = 0L

    private fun file(context: Context) = File(context.filesDir, "pending_plays.txt")

    fun handOff(id: String?, listenedMs: Long, isCounted: Boolean) {
        mediaId = id
        listened = listenedMs
        counted = isCounted
    }

    /** Служба играла ещё stepMs. */
    fun tick(context: Context, id: String?, durationMs: Long, stepMs: Long) {
        if (id != mediaId) handOff(id, 0L, false)
        listened += stepMs
        unsaved += stepMs
        val need = minOf(30_000L, if (durationMs > 0) durationMs / 2 else 30_000L)
        val track = id?.toLongOrNull()
        if (!counted && listened >= need) {
            counted = true
            if (track != null) append(context, "p,$track,${System.currentTimeMillis()}\n")
        }
        if (unsaved >= 30_000L) flush(context)
    }

    fun flush(context: Context) {
        if (unsaved <= 0) return
        append(context, "l,${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())},$unsaved\n")
        unsaved = 0L
    }

    @Synchronized
    private fun append(context: Context, line: String) {
        runCatching { file(context).appendText(line) }
    }

    /** Забрать накопленное (файл после этого удаляется). */
    @Synchronized
    fun take(context: Context): Pending {
        val f = file(context)
        val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
        f.delete()
        return parse(lines)
    }

    fun parse(lines: List<String>): Pending {
        val plays = ArrayList<Pair<Long, Long>>()
        val days = HashMap<String, Long>()
        for (l in lines) {
            val p = l.split(',')
            if (p.size != 3) continue
            when (p[0]) {
                "p" -> { val id = p[1].toLongOrNull(); val at = p[2].toLongOrNull(); if (id != null && at != null) plays += id to at }
                "l" -> p[2].toLongOrNull()?.let { days[p[1]] = (days[p[1]] ?: 0L) + it }
            }
        }
        return Pending(plays, days)
    }
}

/** Будильник звонит. Включает и гасит служба, окно «Доброе утро» и уведомление смотрят сюда. */
object AlarmState {
    val ringing = MutableStateFlow(false)

    /** Задаёт служба, пока жива: включить музыку будильника (false — нечего играть) и выключить. */
    @Volatile var start: (suspend () -> Boolean)? = null
    @Volatile var stop: (() -> Unit)? = null
}

/** Короткие сообщения службы для человека — интерфейс показывает их плашкой. */
object PlaybackMessages {
    val flow = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 8)
}

/** Прямые просьбы к службе внутри приложения (задаёт сама служба, пока жива). */
object ServiceBridge {
    /** Поставить свой порядок перемешивания: трек перетащили в «Далее». */
    @Volatile var shuffleOrder: ((IntArray) -> Unit)? = null
    /** Остановить музыку: открыли видео. */
    @Volatile var pauseMusic: (() -> Unit)? = null
}
