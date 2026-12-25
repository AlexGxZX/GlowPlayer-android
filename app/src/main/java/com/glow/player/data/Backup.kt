package com.glow.player.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Резервная копия всего, что Glow хранит у себя: плейлисты, история и статистика,
 * свои обложки, тексты песен, теги, шрифт, профили оформления и все настройки.
 * Сами музыкальные файлы не копируются — они и так лежат на телефоне.
 */
object Backup {
    const val FILE_NAME = "Glow-backup.zip"

    /** Что не нужно класть в копию: кэши и временные файлы. */
    // 2.3.2: вход в Яндекс Музыку (токен) в копию не кладём — архив могут переслать или выложить.
    // Glow X: карты треков считаются заново, а весят больше всего остального.
    private fun skip(f: File) = f.name.endsWith(".tmp") || SafeFile.isService(f) || f.name == "yandex.json" || f.parentFile?.name == SongMaps.DIR || f.path.contains("/cache/")

    suspend fun export(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { write(context, it) } ?: return@runCatching false
            true
        }.getOrDefault(false)
    }

    private fun write(context: Context, out: OutputStream) {
        val root = context.filesDir
        ZipOutputStream(out.buffered()).use { zip ->
            root.walkTopDown().filter { it.isFile && !skip(it) }.forEach { f ->
                zip.putNextEntry(ZipEntry(f.relativeTo(root).path.replace('\\', '/')))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /** Восстановление: файлы раскладываются обратно, затем приложение перезапускается. */
    suspend fun import(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { read(context, it) } ?: false
        }.getOrDefault(false)
    }

    private fun read(context: Context, input: InputStream): Boolean {
        val root = context.filesDir.canonicalFile
        var count = 0
        var older = false
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val target = File(root, e.name).canonicalFile
                // Защита от путей вида ../../ — пишем только внутрь своей папки.
                if (!target.path.startsWith(root.path + File.separator)) continue
                if (e.name == "plays_old.json") older = true
                if (e.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                    count++
                }
            }
        }
        // В копии до 2.5 старых счётчиков нет: оставить нынешние — значит посчитать прослушивания дважды.
        if (count > 0 && !older) listOf("plays_old.json", "plays_old.json.bak").forEach { File(root, it).delete() }
        return count > 0
    }

    /** 1.13: копия во временный файл — для отправки на ПК. */
    suspend fun toFile(context: Context, file: File): Boolean = withContext(Dispatchers.IO) {
        runCatching { file.outputStream().use { write(context, it) }; file.length() > 0 }.getOrDefault(false)
    }

    /** 1.13: восстановление из файла (копия, скачанная с ПК). */
    suspend fun fromFile(context: Context, file: File): Boolean = withContext(Dispatchers.IO) {
        runCatching { file.inputStream().use { read(context, it) } }.getOrDefault(false)
    }

    /** Копия в выбранную папку (автокопия раз в сутки или вручную). */
    suspend fun toFolder(context: Context, folder: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(folder)) ?: return@runCatching false
            val doc = tree.findFile(FILE_NAME) ?: tree.createFile("application/zip", FILE_NAME) ?: return@runCatching false
            context.contentResolver.openOutputStream(doc.uri, "wt")?.use { write(context, it) } ?: return@runCatching false
            true
        }.getOrDefault(false)
    }

    fun restartApp(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        context.startActivity(android.content.Intent.makeRestartActivityTask(intent.component))
        Runtime.getRuntime().exit(0)
    }
}

class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val folder = SettingsRepository(applicationContext).settings.first().backupFolder
        if (folder.isBlank()) return Result.success()
        return if (Backup.toFolder(applicationContext, folder)) Result.success() else Result.retry()
    }

    companion object {
        private const val NAME = "glow-auto-backup"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(1, TimeUnit.DAYS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NAME)
        }
    }
}
