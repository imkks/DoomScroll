package com.evertrail.doomscroll.meme

import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

sealed interface MilestoneTrigger {
    data object None : MilestoneTrigger
    data class ShowRoastGif(val milestone: Int) : MilestoneTrigger
    data class ShowNightReceipt(val milestone: Int) : MilestoneTrigger
}

/**
 * Mirrors BrainPal's persisted milestone gate + 9 PM Night Receipt hijack
 * (`ReelsCounterFloatingService.smali` + `N()`), upgraded with progressive cadence:
 * 10, 20, 30, then every 20 reels (50, 70, 90...).
 *
 * Persisting `(day, lastMilestone)` prevents duplicate pop-ups when the floating service
 * stops and restarts between Instagram/YouTube sessions on the same day.
 */
@Singleton
class RoastMilestoneEvaluator @Inject constructor(
    private val appPreferences: AppPreferences
) {

    fun peekPendingTrigger(
        todayCount: Int,
        dateKey: String = LocalDate.now().toString(),
        hourOfDay: Int = LocalTime.now().hour
    ): MilestoneTrigger {
        val milestone = milestoneForCount(todayCount)
        if (milestone <= 0) return MilestoneTrigger.None

        val savedDay = appPreferences.lastCelebratedMilestoneDay
        val lastCelebrated = if (savedDay == dateKey) appPreferences.lastCelebratedMilestone else 0
        if (milestone <= lastCelebrated) return MilestoneTrigger.None

        val receiptAlreadyShownToday = appPreferences.lastReceiptShownDay == dateKey
        return if (hourOfDay >= NIGHT_RECEIPT_START_HOUR && !receiptAlreadyShownToday) {
            MilestoneTrigger.ShowNightReceipt(milestone)
        } else {
            MilestoneTrigger.ShowRoastGif(milestone)
        }
    }

    fun markCelebrated(
        milestone: Int,
        isNightReceipt: Boolean = false,
        dateKey: String = LocalDate.now().toString()
    ) {
        appPreferences.lastCelebratedMilestoneDay = dateKey
        appPreferences.lastCelebratedMilestone = milestone
        if (isNightReceipt) {
            appPreferences.lastReceiptShownDay = dateKey
        }
    }

    fun reset() {
        appPreferences.lastCelebratedMilestoneDay = ""
        appPreferences.lastCelebratedMilestone = 0
        appPreferences.lastReceiptShownDay = ""
    }

    companion object {
        const val NIGHT_RECEIPT_START_HOUR = 21 // 9:00 PM

        /**
         * Progressive cadence:
         * - 10, 20, 30 (early high-impact interrupts)
         * - 50, 70, 90, 110... (every 20 reels thereafter so heavy days aren't spammed)
         */
        fun milestoneForCount(todayCount: Int): Int = when {
            todayCount < 10 -> 0
            todayCount < 30 -> (todayCount / 10) * 10
            todayCount < 50 -> 30
            else -> 50 + ((todayCount - 50) / 20) * 20
        }

        /**
         * BrainPal-style annual time-loss projection from today's watch minutes.
         */
        fun projectedDaysPerYear(todayWatchMinutes: Int): Double {
            if (todayWatchMinutes <= 0) return 0.0
            return (todayWatchMinutes.toDouble() * 365.0) / (60.0 * 24.0)
        }
    }
}
