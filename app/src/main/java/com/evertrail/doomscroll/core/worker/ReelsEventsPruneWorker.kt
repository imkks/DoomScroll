package com.evertrail.doomscroll.core.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Daily housekeeping worker mirroring core.worker.ReelsEventsPruneWorker.
 * Prunes raw reels_events rows older than 30 days while preserving daily/hourly aggregates.
 */
@HiltWorker
class ReelsEventsPruneWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val reelsRepository: ReelsRepository
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val cutoffMs = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(RETENTION_DAYS)
        val deleted = reelsRepository.pruneEventsOlderThan(cutoffMs)
        Log.i(TAG, "Pruned $deleted raw reels_events rows older than $RETENTION_DAYS days")
        return Result.success()
    }

    companion object {
        private const val TAG = "ReelsEventsPruneWorker"
        private const val UNIQUE_WORK_NAME = "doomscroll_reels_events_prune"
        const val RETENTION_DAYS = 30L

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<ReelsEventsPruneWorker>(
                24L, TimeUnit.HOURS
            ).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
