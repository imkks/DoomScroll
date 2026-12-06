package com.evertrail.doomscroll.core.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.evertrail.doomscroll.core.config.RemoteDetectorConfigFetcher
import com.evertrail.doomscroll.core.config.RemoteSyncResult
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Daily background worker fetching read-only detector view-ID/keyword JSON updates
 * over HTTPS so broken Instagram/YouTube/TikTok selectors can be hot-fixed without an APK release.
 */
@HiltWorker
class RemoteDetectorConfigSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val fetcher: RemoteDetectorConfigFetcher
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return when (val result = fetcher.sync()) {
            is RemoteSyncResult.Updated -> {
                Log.i(TAG, "Updated remote detector rules to v${result.version}")
                Result.success()
            }
            RemoteSyncResult.NotModified,
            RemoteSyncResult.SkippedNoUrl -> Result.success()
            is RemoteSyncResult.Rejected -> {
                Log.w(TAG, "Rejected remote detector rules: ${result.reason}")
                Result.success()
            }
            is RemoteSyncResult.NetworkError -> {
                Log.w(TAG, "Remote detector rules sync failed: ${result.reason}")
                Result.retry()
            }
        }
    }

    companion object {
        private const val TAG = "RemoteConfigSyncWorker"
        private const val UNIQUE_WORK_NAME = "doomscroll_remote_detector_rules_sync"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<RemoteDetectorConfigSyncWorker>(
                24L, TimeUnit.HOURS
            )
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
