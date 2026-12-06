package com.evertrail.doomscroll.counter.fallback

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import com.evertrail.doomscroll.detector.TargetApps
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class FallbackAppSession(
    val packageName: String,
    val startedAtMs: Long,
    val lastSeenAtMs: Long
)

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

    private var activeSession: FallbackAppSession? = null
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
            val isForegroundEvent =
                event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                    event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            if (isForegroundEvent && event.timeStamp >= latestTs) {
                latestTs = event.timeStamp
                latestPkg = event.packageName
            }
        }

        if (latestPkg != null) {
            lastForegroundPackage = latestPkg
        }

        val currentPkg = lastForegroundPackage
        if (currentPkg != null && currentPkg in TargetApps.ALL_PACKAGES) {
            val existing = activeSession
            activeSession = if (existing != null && existing.packageName == currentPkg) {
                existing.copy(lastSeenAtMs = nowMs)
            } else {
                FallbackAppSession(currentPkg, nowMs, nowMs)
            }
            return currentPkg
        }

        activeSession = null
        return null
    }

    fun flushSession(): FallbackAppSession? {
        val ended = activeSession
        activeSession = null
        lastForegroundPackage = null
        return ended
    }

    companion object {
        private const val LOOKBACK_WINDOW_MS = 15_000L
    }
}
