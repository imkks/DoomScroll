package com.evertrail.doomscroll.engagement

import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Counts consecutive past days where daily reels stayed <= dailyLimitGoal.
 */
@Singleton
class LimitStreakTracker @Inject constructor(
    private val reelsRepository: ReelsRepository,
    private val appPreferences: AppPreferences
) {
    suspend fun computeCurrentStreakDays(
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        lookbackDays: Long = 30L
    ): Int {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val yesterday = today.minusDays(1)
        val start = today.minusDays(lookbackDays)
        val startStr = DATE_FORMATTER.format(start)
        val yesterdayStr = DATE_FORMATTER.format(yesterday)

        val splits = reelsRepository.observeSplitsBetween(startStr, yesterdayStr).first()
        if (splits.isEmpty()) return 0

        val totalsByDate = splits
            .groupBy { it.statsDate }
            .mapValues { (_, list) -> list.sumOf { it.reelCount } }

        val earliestRecordedDate = totalsByDate.keys
            .minOrNull()
            ?.let { LocalDate.parse(it, DATE_FORMATTER) }
            ?: return 0

        val limit = appPreferences.dailyLimitGoal
        var streak = 0
        var cursor = yesterday

        while (!cursor.isBefore(earliestRecordedDate)) {
            val count = totalsByDate[DATE_FORMATTER.format(cursor)] ?: 0
            if (count <= limit) {
                streak += 1
                cursor = cursor.minusDays(1)
            } else {
                break
            }
        }
        return streak
    }

    companion object {
        private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    }
}
