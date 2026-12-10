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
    val timeStampMs: Long,
    val className: String? = null
)

internal data class ForegroundState(
    val packageName: String? = null,
    val className: String? = null,
    val lastEventTimestampMs: Long = Long.MIN_VALUE
)

/**
 * Queries UsageStatsManager.queryEvents() to detect when a supported short-form video
 * native app is currently in the foreground (Usage Access backup mode).
 *
 * Mirrors BrainPal's jw/q foreground reducer:
 * - Uses the 30-minute bootstrap lookback only once on first poll.
 * - Maintains a monotonic event high-watermark so SCREEN_OFF/idle never replays old sessions.
 * - Matches both packageName and className on ACTIVITY_PAUSED/STOPPED to prevent false drops
 *   during multi-Activity transitions inside Instagram/YouTube.
 */
@Singleton
class FallbackSessionDetector @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val usageStatsManager: UsageStatsManager?
        get() = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    private var state: ForegroundState = ForegroundState()
    private var lastPollTimestampMs: Long = Long.MIN_VALUE
    private var hasBootstrapped: Boolean = false

    fun pollForegroundTargetApp(nowMs: Long = System.currentTimeMillis()): String? {
        val manager = usageStatsManager ?: run {
            clearForegroundPreservingWatermark()
            return null
        }

        // Recover cleanly if system wall-clock stepped backward
        if (lastPollTimestampMs != Long.MIN_VALUE && nowMs < lastPollTimestampMs) {
            state = ForegroundState()
            lastPollTimestampMs = Long.MIN_VALUE
            hasBootstrapped = false
        }

        val queryStartMs = computeQueryStartMs(
            nowMs = nowMs,
            hasBootstrapped = hasBootstrapped,
            lastPollTimestampMs = lastPollTimestampMs,
            watermarkTimestampMs = state.lastEventTimestampMs
        )
        val eventsCursor = runCatching {
            manager.queryEvents(queryStartMs, nowMs)
        }.getOrNull() ?: run {
            clearForegroundPreservingWatermark()
            return null
        }

        val event = UsageEvents.Event()
        val captured = ArrayList<ForegroundUsageEvent>()
        while (eventsCursor.hasNextEvent()) {
            eventsCursor.getNextEvent(event)
            val pkg = event.packageName ?: continue
            if (TargetApps.isIgnoredSystemOrOverlayPackage(pkg)) continue
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                event.eventType == UsageEvents.Event.ACTIVITY_PAUSED
            ) {
                captured.add(
                    ForegroundUsageEvent(
                        packageName = pkg,
                        eventType = event.eventType,
                        timeStampMs = event.timeStamp,
                        className = event.className
                    )
                )
            }
        }

        hasBootstrapped = true
        lastPollTimestampMs = nowMs
        state = reduceForegroundState(captured, state)
        return state.packageName?.takeIf { it in TargetApps.ALL_PACKAGES }
    }

    fun flushSession() {
        // Advance watermark only 1ms past the last real UsageEvent (not System.currentTimeMillis()+1)
        // so pre-SCREEN_OFF events cannot replay while unlock ACTIVITY_RESUMED events are never skipped.
        val nextWatermark = if (state.lastEventTimestampMs != Long.MIN_VALUE) {
            state.lastEventTimestampMs + 1L
        } else {
            Long.MIN_VALUE
        }
        state = ForegroundState(
            packageName = null,
            className = null,
            lastEventTimestampMs = nextWatermark
        )
    }

    private fun clearForegroundPreservingWatermark() {
        state = state.copy(packageName = null, className = null)
    }

    companion object {
        internal const val QUERY_OVERLAP_MS = 10_000L
        internal const val BOOTSTRAP_LOOKBACK_WINDOW_MS = 30 * 60_000L

        internal fun computeQueryStartMs(
            nowMs: Long,
            hasBootstrapped: Boolean,
            lastPollTimestampMs: Long,
            watermarkTimestampMs: Long
        ): Long {
            val minBound = (nowMs - BOOTSTRAP_LOOKBACK_WINDOW_MS).coerceAtLeast(0L)
            if (!hasBootstrapped || lastPollTimestampMs == Long.MIN_VALUE) {
                return minBound
            }
            val overlapStart = (lastPollTimestampMs - QUERY_OVERLAP_MS).coerceAtLeast(minBound)
            val effectiveStart = if (watermarkTimestampMs > overlapStart && watermarkTimestampMs <= nowMs) {
                watermarkTimestampMs
            } else {
                overlapStart
            }
            return effectiveStart.coerceIn(0L, nowMs)
        }

        internal fun reduceForegroundPackage(
            events: List<ForegroundUsageEvent>,
            previousPackage: String?
        ): String? = reduceForegroundState(
            events = events,
            previousState = ForegroundState(packageName = previousPackage)
        ).packageName

        internal fun reduceForegroundState(
            events: List<ForegroundUsageEvent>,
            previousState: ForegroundState
        ): ForegroundState {
            var currentPkg = previousState.packageName
            var currentClass = previousState.className
            var watermarkTs = previousState.lastEventTimestampMs

            for (event in events.sortedBy { it.timeStampMs }) {
                if (event.timeStampMs < watermarkTs) continue
                if (TargetApps.isIgnoredSystemOrOverlayPackage(event.packageName)) continue
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        watermarkTs = event.timeStampMs
                        currentPkg = event.packageName
                        currentClass = event.className
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED -> {
                        watermarkTs = event.timeStampMs
                        val classMatches = currentClass == null ||
                            event.className == null ||
                            event.className == currentClass
                        if (event.packageName == currentPkg && classMatches) {
                            currentPkg = null
                            currentClass = null
                        }
                    }
                }
            }
            return ForegroundState(
                packageName = currentPkg,
                className = currentClass,
                lastEventTimestampMs = watermarkTs
            )
        }
    }
}
