package com.evertrail.doomscroll.counter.fallback

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import com.evertrail.doomscroll.detector.TargetApps
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Detects foreground target short-form video apps using UsageStatsManager when
 * AccessibilityService is disabled. Mirrors mf.d in the decompiled APK.
 */
@Singleton
class FallbackSessionDetector @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val usageStatsManager: UsageStatsManager? =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    private var lastForegroundPackage: String? = null

    fun pollForegroundTargetApp(nowMs: Long = System.currentTimeMillis()): String? {
        val manager = usageStatsManager ?: return null
        val events = runCatching {
            manager.queryEvents(nowMs - LOOKBACK_WINDOW_MS, nowMs)
        }.getOrNull() ?: return lastForegroundPackage?.takeIf { it in TargetApps.ALL_PACKAGES }

        val event = UsageEvents.Event()
        var latestPkg: String? = null
        var latestTs = 0L

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED && event.timeStamp >= latestTs) {
                latestTs = event.timeStamp
                latestPkg = event.packageName
            }
        }

        if (latestPkg != null) {
            lastForegroundPackage = latestPkg
        }

        return lastForegroundPackage?.takeIf { it in TargetApps.ALL_PACKAGES }
    }

    fun flushSession() {
        lastForegroundPackage = null
    }

    companion object {
        private const val LOOKBACK_WINDOW_MS = 15_000L
    }
}
