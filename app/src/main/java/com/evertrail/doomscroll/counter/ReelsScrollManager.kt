package com.evertrail.doomscroll.counter

import com.evertrail.doomscroll.core.config.BlockingDefaults
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

data class ScrollLiveState(
    val activeAppId: String? = null,
    val activeVideoId: String? = null,
    val sessionReelCount: Int = 0,
    val todayReelCount: Int = 0,
    val lastAudioState: AudioState? = null,
    val lastCountedTimestampMs: Long = 0L
)

data class SessionSummary(
    val totalReels: Int,
    val sessionStartMs: Long,
    val sessionDurationMs: Long,
    val apps: Set<String>,
    val audioCounts: Map<AudioState, Int>
)

enum class TrackingTier {
    ACCESSIBILITY,
    FALLBACK
}

/**
 * Core reel counting & session manager mirroring am.p0 in the decompiled APK.
 *
 * Key mechanics:
 * - Mutex-protected state transitions
 * - 750ms minimum dwell threshold (counts at 750ms via timer, or on exit if dwell >= 750ms)
 * - Updates final viewDurationMillis in Room when user swipes away from an already-counted reel
 * - Per-video deduplication with rolling 5-minute TTL to prevent revisit double-counts
 */
@Singleton
class ReelsScrollManager(
    private val recorder: ReelEventRecorder,
    private val audioStateProvider: AudioStateProvider,
    private val scope: CoroutineScope,
    private val clockMs: () -> Long,
    private val minDwellMs: Long = BlockingDefaults.MIN_DWELL_MS,
    private val dedupTtlMs: Long = DEFAULT_DEDUP_TTL_MS
) {
    @Inject
    constructor(
        recorder: RoomReelEventRecorder,
        audioStateClassifier: AudioStateClassifier
    ) : this(
        recorder = recorder,
        audioStateProvider = audioStateClassifier,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        clockMs = { System.currentTimeMillis() }
    )

    private val mutex = Mutex()
    private val _liveState = MutableStateFlow(ScrollLiveState())
    val liveState: StateFlow<ScrollLiveState> = _liveState.asStateFlow()

    private var activeAppId: String? = null
    private var activeVideoId: String? = null
    private var activeKey: String? = null
    private var activeStartMs: Long? = null
    private var activeCounted: Boolean = false
    private var activeEventId: Long? = null
    private var activeRecordedDwellMs: Long = 0L
    private var activeOwner: TrackingTier? = null
    private var dwellTimerJob: Job? = null

    private val seenVideos = LinkedHashMap<String, Long>()
    private val sessionAudioCounts = LinkedHashMap<AudioState, Int>()
    private val sessionApps = LinkedHashSet<String>()
    private var sessionStartMs: Long? = null
    private var sessionReelCount: Int = 0
    private var cachedTodayCount: Int = 0

    var onReelCounted: ((appId: String, todayTotal: Int) -> Unit)? = null
    var onSessionEnded: ((SessionSummary) -> Unit)? = null

    /**
     * Called when a platform detector identifies a reel on screen.
     * Returns true if this is a brand-new (non-duplicate) reel that started tracking.
     */
    suspend fun onReelSeen(
        videoId: String,
        appId: String,
        owner: TrackingTier? = null
    ): Boolean = mutex.withLock {
        val now = clockMs()
        val key = "$appId|$videoId"
        if (owner != null) {
            activeOwner = owner
        }

        // Same reel currently being tracked -> keep existing dwell timer running
        if (activeAppId == appId && activeVideoId == videoId) {
            return@withLock false
        }

        pruneSeenVideos(now)
        if (seenVideos.containsKey(key)) {
            // Revisited reel within TTL: finalize previous reel but don't double-count this one
            finalizeActiveReelLocked(now)
            activeAppId = appId
            activeVideoId = videoId
            activeKey = key
            activeStartMs = null
            activeCounted = true
            activeEventId = null
            activeRecordedDwellMs = 0L
            publishLiveStateLocked()
            return@withLock false
        }

        // New reel! Finalize previous reel first
        finalizeActiveReelLocked(now)

        activeAppId = appId
        activeVideoId = videoId
        activeKey = key
        activeStartMs = now
        activeCounted = false
        activeEventId = null
        activeRecordedDwellMs = 0L

        if (sessionStartMs == null) {
            sessionStartMs = now
        }

        dwellTimerJob?.cancel()
        dwellTimerJob = scope.launch {
            delay(minDwellMs)
            countActiveReelIfEligible(expectedAppId = appId, expectedVideoId = videoId)
        }

        publishLiveStateLocked()
        true
    }

    /**
     * Called when the user leaves a supported reel app or turns the screen off.
     */
    suspend fun endSession(): SessionSummary? = mutex.withLock {
        endSessionLocked(clockMs())
    }

    suspend fun endSessionIfOwned(owner: TrackingTier): SessionSummary? = mutex.withLock {
        if (activeOwner != null && activeOwner != owner) {
            return@withLock null
        }
        val summary = endSessionLocked(clockMs())
        if (activeOwner == owner) {
            activeOwner = null
        }
        summary
    }

    suspend fun clearCallbacksIfOwned(owner: TrackingTier): Unit = mutex.withLock {
        if (activeOwner == null || activeOwner == owner) {
            onReelCounted = null
            onSessionEnded = null
        }
    }

    private suspend fun endSessionLocked(now: Long): SessionSummary? {
        finalizeActiveReelLocked(now)

        val startMs = sessionStartMs
        val summary = if (sessionReelCount > 0 && startMs != null) {
            SessionSummary(
                totalReels = sessionReelCount,
                sessionStartMs = startMs,
                sessionDurationMs = (now - startMs).coerceAtLeast(0L),
                apps = sessionApps.toSet(),
                audioCounts = sessionAudioCounts.toMap()
            )
        } else {
            null
        }

        sessionAudioCounts.clear()
        sessionApps.clear()
        sessionStartMs = null
        sessionReelCount = 0
        publishLiveStateLocked()

        if (summary != null) {
            onSessionEnded?.invoke(summary)
        }
        return summary
    }

    suspend fun claimOwnership(tier: TrackingTier): Unit = mutex.withLock {
        activeOwner = tier
    }

    suspend fun hasActiveSession(): Boolean = mutex.withLock {
        activeAppId != null || activeStartMs != null
    }

    private suspend fun countActiveReelIfEligible(expectedAppId: String, expectedVideoId: String) {
        mutex.withLock {
            if (activeAppId != expectedAppId || activeVideoId != expectedVideoId) return
            val startMs = activeStartMs ?: return
            if (activeCounted) return
            val now = clockMs()
            val dwell = now - startMs
            if (dwell < minDwellMs) return

            val eventId = recorder.recordReelEvent(
                appId = expectedAppId,
                eventTimestampMs = startMs,
                initialDwellMs = dwell
            )
            activeKey?.let { seenVideos[it] = now }
            activeCounted = true
            activeEventId = eventId
            activeRecordedDwellMs = dwell
            recordCountSideEffectsLocked(expectedAppId, now)
        }
    }

    private suspend fun finalizeActiveReelLocked(now: Long) {
        dwellTimerJob?.cancel()
        dwellTimerJob = null

        val appId = activeAppId
        val key = activeKey
        val startMs = activeStartMs
        val wasCounted = activeCounted
        val eventId = activeEventId
        val recordedDwell = activeRecordedDwellMs

        activeAppId = null
        activeVideoId = null
        activeKey = null
        activeStartMs = null
        activeCounted = false
        activeEventId = null
        activeRecordedDwellMs = 0L

        if (appId == null || startMs == null) return
        val finalDwell = (now - startMs).coerceAtLeast(0L)

        if (wasCounted && eventId != null) {
            recorder.updateReelDuration(
                eventId = eventId,
                appId = appId,
                eventTimestampMs = startMs,
                previousDwellMs = recordedDwell,
                finalDwellMs = finalDwell
            )
        } else if (!wasCounted && finalDwell >= minDwellMs) {
            recorder.recordReelEvent(
                appId = appId,
                eventTimestampMs = startMs,
                initialDwellMs = finalDwell
            )
            if (key != null) {
                seenVideos[key] = now
            }
            recordCountSideEffectsLocked(appId, now)
        }
    }

    private suspend fun recordCountSideEffectsLocked(appId: String, now: Long) {
        val audioState = audioStateProvider.currentAudioState()
        sessionAudioCounts[audioState] = (sessionAudioCounts[audioState] ?: 0) + 1
        sessionApps.add(appId)
        sessionReelCount += 1
        cachedTodayCount = recorder.getTodayTotalCount(now)
        _liveState.value = ScrollLiveState(
            activeAppId = activeAppId,
            activeVideoId = activeVideoId,
            sessionReelCount = sessionReelCount,
            todayReelCount = cachedTodayCount,
            lastAudioState = audioState,
            lastCountedTimestampMs = now
        )
        onReelCounted?.invoke(appId, cachedTodayCount)
    }

    private fun publishLiveStateLocked() {
        _liveState.value = _liveState.value.copy(
            activeAppId = activeAppId,
            activeVideoId = activeVideoId,
            sessionReelCount = sessionReelCount,
            todayReelCount = cachedTodayCount
        )
    }

    private fun pruneSeenVideos(now: Long) {
        val iterator = seenVideos.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value > dedupTtlMs) {
                iterator.remove()
            }
        }
    }

    companion object {
        private const val DEFAULT_DEDUP_TTL_MS = 5 * 60_000L
    }
}
