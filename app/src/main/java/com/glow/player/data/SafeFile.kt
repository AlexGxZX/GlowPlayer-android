package com.glow.player.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 2.5: запись того, что нельзя потерять (плейлисты, история, оценки).
 *
 * Новое сначала целиком ложится на диск рядом, и только потом занимает место старого, а старое остаётся в «.bak».
 * Файл не прочитался — берём копию, а испорченный сохраняем как «.broken»: пустым он больше не перезапишется.
 */
object SafeFile {
    private val locks = ConcurrentHashMap<String, Any>()
    private fun lock(f: File): Any = locks.getOrPut(f.path) { Any() }

    private fun bak(f: File) = File(f.parentFile, f.name + ".bak")
    private fun broken(f: File) = File(f.parentFile, f.name + ".broken")

    /** Служебные копии: в резервную копию Glow не идут. */
    fun isService(f: File) = f.name.endsWith(".bak") || f.name.endsWith(".broken")

    fun write(file: File, text: String) {
        synchronized(lock(file)) {
            val tmp = File(file.parentFile, file.name + ".tmp")
            FileOutputStream(tmp).use {
                it.write(text.toByteArray())
                it.flush()
                // Без этого после внезапного выключения на месте файла может оказаться пустой.
                it.fd.sync()
            }
            if (file.exists()) file.renameTo(bak(file))
            if (!tmp.renameTo(file)) {
                file.writeText(text)
                tmp.delete()
            }
        }
    }

    /** null — файла ещё не было или не прочитались ни он, ни копия. */
    fun <T : Any> read(file: File, parse: (String) -> T): T? = synchronized(lock(file)) {
        val copy = bak(file)
        if (file.exists()) {
            runCatching { parse(file.readText()) }
                .onSuccess { return it }
                .onFailure { Diag.log("файлы", "${file.name} не прочитан: ${it.message}") }
            if (!file.renameTo(broken(file))) runCatching { file.copyTo(broken(file), overwrite = true) }
        }
        if (!copy.exists()) return null
        runCatching { parse(copy.readText()) }
            .onSuccess {
                Diag.log("файлы", "${file.name}: взята запасная копия")
                runCatching { copy.copyTo(file, overwrite = true) }
            }
            .getOrNull()
    }
}

/**
 * Очередь записи одного файла. Пока старое не прочитано ([ready]), ничего не пишет. Состояние берёт в момент записи,
 * поэтому сто правок подряд — это одна-две записи, и последняя всегда самая свежая.
 */
class Saver(private val file: File, private val delayMs: Long = 0L, private val encode: () -> String) {
    val ready = CompletableDeferred<Unit>()
    private val queued = AtomicBoolean(false)

    fun request() {
        if (!queued.compareAndSet(false, true)) return
        io.launch {
            ready.await()
            if (delayMs > 0) delay(delayMs)
            order.withLockFor(file) {
                queued.set(false)
                runCatching { SafeFile.write(file, encode()) }
                    .onFailure { Diag.log("файлы", "${file.name} не записан: ${it.message}") }
            }
        }
    }

    private companion object {
        val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val order = Order()
    }

    /** Две записи одного файла не должны поменяться местами: снимок делаем уже под замком. */
    private class Order {
        private val locks = ConcurrentHashMap<String, Any>()
        inline fun withLockFor(f: File, block: () -> Unit) = synchronized(locks.getOrPut(f.path) { Any() }) { block() }
    }
}
