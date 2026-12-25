package com.glow.player.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.glow.player.data.FeatureExtractor
import com.glow.player.data.FeatureStore
import com.glow.player.data.MusicRepository
import com.glow.player.data.SongMaps
import com.glow.player.data.TrackFeatures
import java.util.concurrent.TimeUnit

/**
 * Фоновый анализ медиатеки: пока телефон заряжается, «прослушивает» треки без звука
 * и запоминает их характер. Уже разобранные треки пропускает.
 */
class AnalysisWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        FeatureStore.ensureLoaded(ctx)
        val tracks = runCatching { MusicRepository(ctx).loadTracks() }.getOrDefault(emptyList())
        var processed = 0
        for (t in tracks) {
            if (isStopped) break
            if (t.id in FeatureStore.features.value) continue
            val f = FeatureExtractor.analyze(ctx, t.uri) ?: FAILED
            FeatureStore.put(t.id, f)
            processed++
            if (processed % 20 == 0) FeatureStore.save(ctx)
        }
        FeatureStore.save(ctx)
        // Glow X: карты треков. Система даёт фоновой задаче около десяти минут за раз, остальное — в следующий.
        for (t in tracks) {
            if (isStopped) break
            SongMaps.ensure(ctx, t)
        }
        return Result.success()
    }

    companion object {
        /** Отметка «не получилось разобрать» — чтобы не пытаться снова каждый раз. */
        val FAILED = TrackFeatures(-1f, 0f, 0f, 0f, 0f)

        private const val NAME = "glow-library-analysis"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<AnalysisWorker>(12, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiresCharging(true)
                        .setRequiresBatteryNotLow(true)
                        .build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NAME)
        }
    }
}
