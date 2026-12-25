package com.glow.player.data

import android.content.Context
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.Collections

/**
 * Glow X: карты треков. Каждая — свой файл на 2–4 КБ, в памяти только последние. Считаются для играющего трека
 * и всей медиатеки на зарядке ([com.glow.player.work.AnalysisWorker]); всё остаётся на телефоне.
 */
object SongMaps {
    const val DIR = "songmaps"
    private const val VERSION = 1
    /** Дольше — миксы и аудиокниги: доли там не нужны, а слушать пришлось бы минуты. */
    private const val MAX_MS = 40 * 60_000L

    /** Карта трека, который играет сейчас, вместе с его id. */
    val current = MutableStateFlow<Pair<Long, SongMap>?>(null)

    private val _count = MutableStateFlow(0)
    /** Сколько карт готово. */
    val count: StateFlow<Int> = _count

    /** Сколько мс ушло на последнюю карту и какой длины был трек — для «Пробы рук». */
    @Volatile var lastCost: Pair<Long, Long>? = null
        private set

    private val memory: MutableMap<Long, SongMap> = Collections.synchronizedMap(object : LinkedHashMap<Long, SongMap>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, SongMap>?) = size > 12
    })
    private val failed: MutableSet<Long> = Collections.synchronizedSet(HashSet())
    /** Один трек за раз: декодирование целиком нагружает процессор. */
    private val busy = Mutex()

    private fun dir(context: Context) = File(context.filesDir, DIR)
    private fun file(context: Context, id: Long) = File(dir(context), "$id.map")

    /** По id MediaStore после переустановки карты могла бы достаться чужому файлу — сверяем размер и длину. */
    private fun stamp(t: Track) = t.sizeBytes * 31 + t.durationMs + t.clipStartMs * 7

    fun suits(t: Track): Boolean = !Yandex.isYm(t.id) && t.uri != Uri.EMPTY && t.durationMs in 8_000L..MAX_MS && t.id !in failed

    suspend fun recount(context: Context) = withContext(Dispatchers.IO) { _count.value = dir(context).list()?.size ?: 0 }

    /** Готовая карта или null. */
    suspend fun cached(context: Context, t: Track): SongMap? = memory[t.id] ?: withContext(Dispatchers.IO) {
        runCatching {
            val f = file(context, t.id)
            if (!f.exists()) return@runCatching null
            DataInputStream(f.inputStream().buffered()).use {
                if (it.readInt() != VERSION || it.readLong() != stamp(t)) null else SongMap.decode(it.readBytes())
            }
        }.getOrNull()?.also { memory[t.id] = it }
    }

    /** Из кэша или послушать файл. null — не вышло или трек не подходит. */
    suspend fun ensure(context: Context, t: Track): SongMap? {
        if (!suits(t)) return null
        cached(context, t)?.let { return it }
        return busy.withLock {
            cached(context, t) ?: listen(context, t)?.also { m ->
                memory[t.id] = m
                withContext(Dispatchers.IO) { runCatching { save(context, t, m) } }
            }
        }
    }

    private fun save(context: Context, t: Track, m: SongMap) {
        dir(context).mkdirs()
        val f = file(context, t.id)
        val fresh = !f.exists()
        val tmp = File(f.path + ".tmp")
        DataOutputStream(tmp.outputStream().buffered()).use {
            it.writeInt(VERSION)
            it.writeLong(stamp(t))
            it.write(m.encode())
        }
        if (tmp.renameTo(f) && fresh) _count.value++
    }

    private suspend fun listen(context: Context, t: Track): SongMap? = withContext(Dispatchers.IO) {
        val from = SystemClock.elapsedRealtime()
        val tid = Process.myTid()
        val old = Process.getThreadPriority(tid)
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        try {
            PcmReader(context, t.uri).use { r ->
                // Трек из .cue — отрезок большого файла.
                if (t.clipStartMs > 0) r.seek(t.clipStartMs * 1000)
                var mapper: SongMapper? = null
                var mono = FloatArray(0)
                while (true) {
                    ensureActive()
                    val b = r.next() ?: break
                    val start = t.clipStartMs * r.rate / 1000
                    val end = if (t.clipEndMs > t.clipStartMs) t.clipEndMs * r.rate / 1000 else Long.MAX_VALUE
                    if (b.at >= end) break
                    val a = (start - b.at).coerceIn(0L, b.frames.toLong()).toInt()
                    val e = (end - b.at).coerceAtMost(b.frames.toLong()).toInt()
                    if (e <= a) continue
                    if (mono.size < e - a) mono = FloatArray(e - a)
                    for (i in a until e) mono[i - a] = (b.data[i * 2] + b.data[i * 2 + 1]) / 65536f
                    val m = mapper ?: SongMapper(r.rate).also { mapper = it }
                    m.feed(mono, e - a)
                }
                mapper?.finish().also { lastCost = (SystemClock.elapsedRealtime() - from) to t.durationMs }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Diag.log("карта", "«${t.title}»: ${e.message ?: e.javaClass.simpleName}")
            failed += t.id
            null
        } finally {
            Process.setThreadPriority(tid, old)
        }
    }

    suspend fun clear(context: Context) = withContext(Dispatchers.IO) {
        memory.clear()
        failed.clear()
        dir(context).deleteRecursively()
        _count.value = 0
    }
}
