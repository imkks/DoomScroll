package com.evertrail.doomscroll.core.data.repository

import androidx.room.withTransaction
import com.evertrail.doomscroll.core.data.db.AntiScrollDatabase
import com.evertrail.doomscroll.core.data.db.dao.DailySplitDao
import com.evertrail.doomscroll.core.data.db.dao.HourlySplitDao
import com.evertrail.doomscroll.core.data.db.dao.ReelsEventDao
import com.evertrail.doomscroll.core.data.db.entity.DailyReelsAppSplitEntity
import com.evertrail.doomscroll.core.data.db.entity.HourlyReelsSplitEntity
import com.evertrail.doomscroll.core.data.db.entity.ReelsScrollEventEntity
import com.evertrail.doomscroll.detector.TargetApps
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReelsRepository @Inject constructor(
    private val database: AntiScrollDatabase,
    private val reelsEventDao: ReelsEventDao,
    private val dailySplitDao: DailySplitDao,
    private val hourlySplitDao: HourlySplitDao
) {
    private val _currentDate = MutableStateFlow(todayDateString())
    val currentDate: StateFlow<String> = _currentDate.asStateFlow()

    /**
     * Updates [currentDate] when the local calendar date changes (e.g., midnight rollover,
     * manual clock/timezone change, or activity/service resume).
     */
    fun refreshCurrentDate(nowMs: Long = System.currentTimeMillis()) {
        val latest = todayDateString(nowMs)
        if (_currentDate.value != latest) {
            _currentDate.value = latest
        }
    }

    /**
     * Inserts a counted reel event and atomically increments daily + hourly aggregates.
     * Returns the inserted event row ID for subsequent dwell-duration updates on reel exit.
     */
    suspend fun recordReelEvent(
        appId: String,
        eventTimestampMs: Long,
        initialDwellMs: Long
    ): Long {
        refreshCurrentDate()
        val zoned = Instant.ofEpochMilli(eventTimestampMs).atZone(ZoneId.systemDefault())
        val statsDate = DATE_FORMATTER.format(zoned)
        val hour = zoned.hour
        val now = System.currentTimeMillis()

        return database.withTransaction {
            val eventId = reelsEventDao.insert(
                ReelsScrollEventEntity(
                    appId = appId,
                    eventTimestamp = eventTimestampMs,
                    viewDurationMillis = initialDwellMs,
                    hourlyCounted = true
                )
            )

            val existingDaily = dailySplitDao.get(statsDate, appId)
            val updatedDaily = if (existingDaily != null) {
                existingDaily.copy(
                    reelCount = existingDaily.reelCount + 1,
                    viewDurationMs = existingDaily.viewDurationMs + initialDwellMs,
                    updatedAt = now
                )
            } else {
                DailyReelsAppSplitEntity(
                    statsDate = statsDate,
                    appId = appId,
                    displayName = TargetApps.displayNameFor(appId),
                    reelCount = 1,
                    viewDurationMs = initialDwellMs,
                    updatedAt = now
                )
            }
            dailySplitDao.upsert(updatedDaily)

            val existingHourly = hourlySplitDao.get(statsDate, hour, appId)
            val updatedHourly = if (existingHourly != null) {
                existingHourly.copy(
                    reelCount = existingHourly.reelCount + 1,
                    viewDurationMs = existingHourly.viewDurationMs + initialDwellMs,
                    updatedAt = now
                )
            } else {
                HourlyReelsSplitEntity(
                    statsDate = statsDate,
                    hour = hour,
                    appId = appId,
                    reelCount = 1,
                    viewDurationMs = initialDwellMs,
                    updatedAt = now
                )
            }
            hourlySplitDao.upsert(updatedHourly)

            eventId
        }
    }

    /**
     * Updates the final dwell duration of an already-counted reel when the user swipes away or exits.
     */
    suspend fun updateReelDuration(
        eventId: Long,
        appId: String,
        eventTimestampMs: Long,
        previousDwellMs: Long,
        finalDwellMs: Long
    ) {
        val deltaMs = (finalDwellMs - previousDwellMs).coerceAtLeast(0L)
        val zoned = Instant.ofEpochMilli(eventTimestampMs).atZone(ZoneId.systemDefault())
        val statsDate = DATE_FORMATTER.format(zoned)
        val hour = zoned.hour
        val now = System.currentTimeMillis()

        database.withTransaction {
            reelsEventDao.updateDuration(eventId, finalDwellMs)
            if (deltaMs > 0L) {
                dailySplitDao.get(statsDate, appId)?.let { existing ->
                    dailySplitDao.upsert(
                        existing.copy(
                            viewDurationMs = existing.viewDurationMs + deltaMs,
                            updatedAt = now
                        )
                    )
                }
                hourlySplitDao.get(statsDate, hour, appId)?.let { existing ->
                    hourlySplitDao.upsert(
                        existing.copy(
                            viewDurationMs = existing.viewDurationMs + deltaMs,
                            updatedAt = now
                        )
                    )
                }
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeTodayTotalCount(): Flow<Int> =
        _currentDate.flatMapLatest { date ->
            dailySplitDao.observeTotalCountForDate(date)
        }

    fun observeTotalCountForDate(statsDate: String = todayDateString()): Flow<Int> =
        dailySplitDao.observeTotalCountForDate(statsDate)

    suspend fun getTotalCountForDate(statsDate: String = todayDateString()): Int =
        dailySplitDao.getTotalCountForDate(statsDate)

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeTodayDailySplits(): Flow<List<DailyReelsAppSplitEntity>> =
        _currentDate.flatMapLatest { date ->
            dailySplitDao.observeForDate(date)
        }

    fun observeDailySplits(statsDate: String = todayDateString()): Flow<List<DailyReelsAppSplitEntity>> =
        dailySplitDao.observeForDate(statsDate)

    fun observeHourlySplits(statsDate: String = todayDateString()): Flow<List<HourlyReelsSplitEntity>> =
        hourlySplitDao.observeForDate(statsDate)

    fun observeSplitsBetween(startDate: String, endDate: String): Flow<List<DailyReelsAppSplitEntity>> =
        dailySplitDao.observeBetweenDates(startDate, endDate)

    suspend fun pruneEventsOlderThan(cutoffMs: Long): Int =
        reelsEventDao.pruneOlderThan(cutoffMs)

    companion object {
        private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

        fun todayDateString(nowMs: Long = System.currentTimeMillis()): String =
            DATE_FORMATTER.format(Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()))
    }
}
