package com.evertrail.doomscroll.counter.fallback

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import com.evertrail.doomscroll.detector.TargetApps
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class ForegroundUsageEvent(
    val packageName: String,
    val eventType: Int,
    val timeStampMs: Long
)

/**
 * Queries UsageStatsManager.queryEvents() to detect when a supported short-form video
 * native app is currently in the foreground (Usage Access backup mode).
 */
@Singleton
class FallbackSessionDetector @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val usageStatsManager: UsageStatsManager?
        get() = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    private var lastForegroundPackage: String? = null

    fun pollForegroundTargetApp(nowMs: Long = System.currentTimeMillis()): String? {
        val manager = usageStatsManager ?: return null
        val eventsCursor = runCatching {
            manager.queryEvents(nowMs - LOOKBACK_WINDOW_MS, nowMs)
        }.getOrNull() ?: return lastForegroundPackage?.takeIf { it in TargetApps.ALL_PACKAGES }

        val event = UsageEvents.Event()
        val captured = ArrayList<ForegroundUsageEvent>()
        while (eventsCursor.hasNextEvent()) {
            eventsCursor.getNextEvent(event)
            val pkg = event.packageName ?: continue
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                event.eventType == UsageEvents.Event.ACTIVITY_PAUSED ||
                event.eventType == UsageEvents.Event.ACTIVITY_STOPPED
            ) {
                captured.add(ForegroundUsageEvent(pkg, event.eventType, event.timeStamp))
            }
        }

        lastForegroundPackage = reduceForegroundPackage(captured, lastForegroundPackage)
        return lastForegroundPackage?.takeIf { it in TargetApps.ALL_PACKAGES }
    }

    fun flushSession() {
        lastForegroundPackage = null
    }

    companion object {
        private const val LOOKBACK_WINDOW_MS = 15_000L

        internal fun reduceForegroundPackage(
            events: List<ForegroundUsageEvent>,
            previousPackage: String?
        ): String? {
            var currentPkg = previousPackage
            var lastStateTs = Long.MIN_VALUE

            for (event in events.sortedBy { it.timeStampMs }) {
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        if (event.timeStampMs >= lastStateTs) {
                            lastStateTs = event.timeStampMs
                            currentPkg = event.packageName
                        }
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.ACTIVITY_STOPPED -> {
                        if (event.timeStampMs > lastStateTs && event.packageName == currentPkg) {
                            lastStateTs = event.timeStampMs
                            currentPkg = null
                        }
                    }
                }
            }
            return currentPkg
        }
    }
}
