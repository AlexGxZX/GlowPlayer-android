package com.glow.player.data

import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.Choreographer
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Журнал ошибок и подвисаний. Пишется только на устройство; наружу уходит,
 * только когда пользователь сам нажимает «Отправить журнал».
 *
 * - падения приложения (полный стек) — в logs/crash-*.txt;
 * - подвисания интерфейса дольше 250 мс — с экраном, на котором это случилось;
 * - важные события (ошибки воспроизведения, трансляции, синхронизации).
 */
object Diag {
    private const val MAX_LINES = 600
    private val lines = ArrayDeque<String>()
    private val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    private var dir: File? = null
    private var installed = false

    /** Текущий экран — чтобы в журнале было видно, где тормозило. */
    @Volatile var screen: String = "?"

    fun init(context: Context) {
        if (installed) return
        installed = true
        dir = File(context.filesDir, "logs").apply { mkdirs() }
        // Падения: сохраняем стек в файл, потом отдаём системе как обычно.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val f = File(dir, "crash-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".txt")
                f.writeText(buildString {
                    appendLine("Поток: ${thread.name}, экран: $screen")
                    appendLine(deviceInfo(context))
                    appendLine(e.stackTraceToString())
                    appendLine("--- последние события ---")
                    synchronized(lines) { lines.forEach { appendLine(it) } }
                })
                // Храним не больше 10 отчётов.
                dir?.listFiles { x -> x.name.startsWith("crash-") }?.sortedByDescending { it.lastModified() }?.drop(10)?.forEach { it.delete() }
            }
            previous?.uncaughtException(thread, e)
        }
    }

    fun log(tag: String, message: String) {
        val line = "${time.format(Date())} [$tag] $message"
        synchronized(lines) {
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
    }

    fun error(tag: String, e: Throwable) = log(tag, "${e.javaClass.simpleName}: ${e.message}")

    /** Следит за кадрами главного потока: пропуск дольше 250 мс записывается как подвисание. */
    fun startFrameMonitor() {
        val choreo = Choreographer.getInstance()
        var last = 0L
        val cb = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (last != 0L) {
                    val gap = (frameTimeNanos - last) / 1_000_000
                    // Большие разрывы (> 5 с) — это приложение было свёрнуто, а не подвисание.
                    if (gap in 250..5000) log("lag", "${gap} мс на экране $screen")
                }
                last = frameTimeNanos
                choreo.postFrameCallback(this)
            }
        }
        choreo.postFrameCallback(cb)
    }

    fun deviceInfo(context: Context): String {
        val v = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        val mem = Runtime.getRuntime()
        val debug = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return "Glow $v${if (debug) " (DEBUG — медленнее release)" else " (release)"} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL} · " +
            "память ${mem.totalMemory() / 1_048_576}/${mem.maxMemory() / 1_048_576} МБ"
    }

    /** Собирает журнал в zip и открывает «Поделиться». */
    fun share(context: Context, extra: String = "") {
        val out = File(File(context.cacheDir, "share").apply { mkdirs() }, "glow-log.zip")
        runCatching {
            ZipOutputStream(out.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("events.txt"))
                zip.write(buildString {
                    appendLine(deviceInfo(context))
                    if (extra.isNotBlank()) appendLine(extra)
                    appendLine()
                    appendLine("--- скорость в этот запуск ---")
                    appendLine(SpeedLog.summary())
                    synchronized(lines) { lines.forEach { appendLine(it) } }
                }.toByteArray())
                zip.closeEntry()
                dir?.listFiles()?.forEach { f ->
                    zip.putNextEntry(ZipEntry(f.name))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", out)
            val send = Intent(Intent.ACTION_SEND).setType("application/zip")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, "Журнал Glow")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, "Журнал Glow").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure { log("diag", "не удалось собрать журнал: ${it.message}") }
    }

    fun crashCount(): Int = dir?.listFiles { x -> x.name.startsWith("crash-") }?.size ?: 0

    fun clear() {
        synchronized(lines) { lines.clear() }
        SpeedLog.reset()
        dir?.listFiles()?.forEach { it.delete() }
    }
}
