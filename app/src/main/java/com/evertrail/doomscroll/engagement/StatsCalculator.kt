package com.evertrail.doomscroll.engagement

import com.evertrail.doomscroll.core.data.db.entity.DailyReelsAppSplitEntity
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

data class DailySummary(
    val statsDate: String,
    val totalReels: Int,
    val totalWatchMs: Long,
    val rotScore: Int,
    val peakHour: Int?,
    val perAppSplits: List<DailyReelsAppSplitEntity>
)

data class WeeklyStats(
    val days: List<DailySummary>,
    val totalReels7d: Int,
    val totalWatchMs7d: Long,
    val averageReelsPerDay: Int,
    val todayRotScore: Int,
    val todayPeakHour: Int?,
    val limitStreakDays: Int
)

/**
 * Computes local daily/weekly aggregates, peak scrolling hour, and Rot Score (0..100).
 */
@Singleton
class StatsCalculator @Inject constructor(
    private val reelsRepository: ReelsRepository,
    private val appPreferences: AppPreferences,
    private val limitStreakTracker: LimitStreakTracker
) {
    fun computeRotScore(reelCount: Int, dailyGoal: Int = appPreferences.dailyLimitGoal): Int {
        val safeGoal = dailyGoal.coerceAtLeast(1)
        return ((reelCount.toFloat() / safeGoal) * 100f).toInt().coerceIn(0, 100)
    }

    suspend fun computeWeeklyStats(
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): WeeklyStats {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val startDate = today.minusDays(6)
        val startStr = DATE_FORMATTER.format(startDate)
        val endStr = DATE_FORMATTER.format(today)
        val dailyGoal = appPreferences.dailyLimitGoal

        val allSplits = reelsRepository.observeSplitsBetween(startStr, endStr).first()
        val splitsByDate = allSplits.groupBy { it.statsDate }

        val todayHourly = reelsRepository.observeHourlySplits(endStr).first()
        val todayPeakHour = todayHourly
            .groupBy { it.hour }
            .mapValues { (_, list) -> list.sumOf { it.reelCount } }
            .maxByOrNull { it.value }
            ?.takeIf { it.value > 0 }
            ?.key

        val days = (0L..6L).map { offset ->
            val dateStr = DATE_FORMATTER.format(startDate.plusDays(offset))
            val splits = splitsByDate[dateStr].orEmpty()
            val totalReels = splits.sumOf { it.reelCount }
            val totalWatchMs = splits.sumOf { it.viewDurationMs }
            DailySummary(
                statsDate = dateStr,
                totalReels = totalReels,
                totalWatchMs = totalWatchMs,
                rotScore = computeRotScore(totalReels, dailyGoal),
                peakHour = if (dateStr == endStr) todayPeakHour else null,
                perAppSplits = splits
            )
        }

        val total7d = days.sumOf { it.totalReels }
        val watch7d = days.sumOf { it.totalWatchMs }
        val todaySummary = days.last()
        val streak = limitStreakTracker.computeCurrentStreakDays(nowMs, zoneId)

        return WeeklyStats(
            days = days,
            totalReels7d = total7d,
            totalWatchMs7d = watch7d,
            averageReelsPerDay = total7d / 7,
            todayRotScore = todaySummary.rotScore,
            todayPeakHour = todayPeakHour,
            limitStreakDays = streak
        )
    }

    companion object {
        private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    }
}
