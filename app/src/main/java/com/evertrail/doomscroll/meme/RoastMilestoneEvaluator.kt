package com.evertrail.doomscroll.meme

/**
 * Decides when the on-screen floating mascot pill should automatically pop open
 * an animated roast GIF card mid-scroll (e.g., every 10 reels: 10, 20, 30...).
 */
class RoastMilestoneEvaluator(
    private val interval: Int = DEFAULT_MILESTONE_INTERVAL
) {
    private var lastTriggeredCount: Int = 0

    fun onCountObserved(todayCount: Int): Boolean {
        if (todayCount < lastTriggeredCount) {
            // New day or count reset
            lastTriggeredCount = 0
        }
        if (todayCount <= 0 || interval <= 0) return false
        if (todayCount % interval == 0 && todayCount > lastTriggeredCount) {
            lastTriggeredCount = todayCount
            return true
        }
        return false
    }

    fun reset() {
        lastTriggeredCount = 0
    }

    companion object {
        const val DEFAULT_MILESTONE_INTERVAL = 10
    }
}
