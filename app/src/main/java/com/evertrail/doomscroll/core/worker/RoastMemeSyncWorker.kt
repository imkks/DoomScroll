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
import com.evertrail.doomscroll.core.config.RemoteSyncResult
import com.evertrail.doomscroll.meme.MemeLanguageVoter
import com.evertrail.doomscroll.meme.RoastMemeCatalogFetcher
import com.evertrail.doomscroll.meme.RoastMemeCatalogStore
import com.evertrail.doomscroll.meme.RoastMemeMediaCache
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Daily background worker syncing optional HTTPS roast meme/GIF catalog updates
 * and pre-warming the next few animated GIF/WebP clips for instant zero-latency pop-ups.
 */
@HiltWorker
class RoastMemeSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val fetcher: RoastMemeCatalogFetcher,
    private val catalogStore: RoastMemeCatalogStore,
    private val languageVoter: MemeLanguageVoter,
    private val mediaCache: RoastMemeMediaCache
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return when (val result = fetcher.sync()) {
            is RemoteSyncResult.Updated -> {
                Log.i(TAG, "Updated roast meme catalog to v${result.version}")
                val (_, pool) = catalogStore.current.poolFor(languageVoter.activeLanguage())
                mediaCache.prewarm(pool)
                Result.success()
            }
            RemoteSyncResult.NotModified -> {
                val (_, pool) = catalogStore.current.poolFor(languageVoter.activeLanguage())
                mediaCache.prewarm(pool)
                Result.success()
            }
            RemoteSyncResult.SkippedNoUrl -> Result.success()
            is RemoteSyncResult.Rejected -> {
                Log.w(TAG, "Rejected roast meme catalog: ${result.reason}")
                Result.success()
            }
            is RemoteSyncResult.NetworkError -> {
                Log.w(TAG, "Roast meme catalog sync failed: ${result.reason}")
                Result.retry()
            }
        }
    }

    companion object {
        private const val TAG = "RoastMemeSyncWorker"
        private const val UNIQUE_WORK_NAME = "doomscroll_roast_meme_catalog_sync"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<RoastMemeSyncWorker>(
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
