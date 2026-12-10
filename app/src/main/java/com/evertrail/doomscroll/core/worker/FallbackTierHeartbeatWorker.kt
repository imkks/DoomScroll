package com.evertrail.doomscroll.core.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.evertrail.doomscroll.counter.fallback.FallbackTierController
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * 15-minute periodic heartbeat worker mirroring BrainPal's FallbackTierHeartbeatWorker
 * (`"fallback_tier_heartbeat"`). Re-evaluates tier handoff and revives FallbackReelsCounterService
 * if it was deferred or killed by OEM battery management.
 */
@HiltWorker
class FallbackTierHeartbeatWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val fallbackTierController: FallbackTierController
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        fallbackTierController.syncTierState(
            context = applicationContext,
            scheduleHealthCheckOnFailure = true
        )
        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "doomscroll_fallback_tier_heartbeat"
        const val HEARTBEAT_INTERVAL_MINUTES = 15L

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<FallbackTierHeartbeatWorker>(
                HEARTBEAT_INTERVAL_MINUTES,
                TimeUnit.MINUTES
            ).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
