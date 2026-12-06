package com.evertrail.doomscroll.widget

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import com.evertrail.doomscroll.core.data.repository.BlockingRepository
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Refreshes the Glance home-screen widget whenever a reel is counted, blocking config changes,
 * or the date rolls over at midnight.
 */
@Singleton
class WidgetUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
    private val reelsRepository: ReelsRepository,
    private val blockingRepository: BlockingRepository,
    private val snapshotStore: WidgetSnapshotStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun refreshAsync(nowMs: Long = System.currentTimeMillis()) {
        scope.launch {
            refreshNow(nowMs)
        }
    }

    suspend fun refreshNow(nowMs: Long = System.currentTimeMillis()): WidgetSnapshot {
        val date = ReelsRepository.todayDateString(nowMs)
        val splits = reelsRepository.observeDailySplits(date).first()
        val totalCount = splits.sumOf { it.reelCount }
        val totalWatchMinutes = (splits.sumOf { it.viewDurationMs } / 60_000L).toInt()
        val blockConfig = blockingRepository.getConfig()

        val snapshot = WidgetSnapshot(
            statsDate = date,
            todayCount = totalCount,
            todayWatchMinutes = totalWatchMinutes,
            isBlockEnabled = blockConfig.isBlockEnabled,
            allowedLimit = blockConfig.reelsAllowedCount,
            updatedAtMs = nowMs
        )
        snapshotStore.save(snapshot)

        runCatching {
            ReelsCounterWidget().updateAll(context)
        }.onFailure { err ->
            Log.w(TAG, "Glance widget update skipped/failed: ${err.message}")
        }
        return snapshot
    }

    companion object {
        private const val TAG = "WidgetUpdater"
    }
}
