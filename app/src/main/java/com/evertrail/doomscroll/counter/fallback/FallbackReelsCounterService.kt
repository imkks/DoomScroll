package com.evertrail.doomscroll.counter.fallback

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.evertrail.doomscroll.DoomScrollApplication
import com.evertrail.doomscroll.MainActivity
import com.evertrail.doomscroll.R
import com.evertrail.doomscroll.blocking.BlockEngine
import com.evertrail.doomscroll.blocking.BlockOverlayLauncher
import com.evertrail.doomscroll.bubble.FloatingBubbleController
import com.evertrail.doomscroll.bubble.ReelsCounterFloatingService
import com.evertrail.doomscroll.core.config.BlockingDefaults
import com.evertrail.doomscroll.core.config.NotificationIds
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.core.permission.PermissionChecker
import com.evertrail.doomscroll.core.worker.PermissionHealthWorker
import com.evertrail.doomscroll.counter.ReelsAccessibilityService
import com.evertrail.doomscroll.counter.ReelsScrollManager
import com.evertrail.doomscroll.counter.TrackingTier
import com.evertrail.doomscroll.engagement.PaceNudgeEvaluator
import com.evertrail.doomscroll.engagement.ReelRecallOverlayActivity
import com.evertrail.doomscroll.lock.D1LockController
import com.evertrail.doomscroll.lock.D1LockDecision
import com.evertrail.doomscroll.lock.D1LockOverlayLauncher
import com.evertrail.doomscroll.widget.WidgetUpdater
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

internal data class PreEntryAudioCandidate(
    val piid: String,
    val uid: Int?,
    val timestampMs: Long
)

internal data class PlaybackTransition(
    val emittedVideoId: String? = null,
    val hasActivePlayback: Boolean = false
)

/**
 * Pure state machine correlating AudioPlaybackConfiguration `piid` transitions inside a foreground
 * target app, mirroring BrainPal's FallbackReelsCounterService:
 * - Bounded 128-entry `LinkedHashSet` seen-piid dedup
 * - Single-slot burst collapse (`lastOrNull()`) so multi-player preloads count at most 1 reel per tick
 * - 10s pre-entry audio candidate adoption (`H`) so reel #1 isn't missed when audio beats UsageEvents
 * - 15s quick-return suppression (with immediate bubble visibility)
 * - 30s no-playback bubble auto-hide + watch-time session finalization (with `isMusicActive` guard)
 * - Adaptive 1s -> 10s polling
 */
internal class FallbackSignalTracker(
    private val quickReturnWindowMs: Long = QUICK_RETURN_WINDOW_MS,
    private val preEntryAdoptionWindowMs: Long = PRE_ENTRY_ADOPTION_WINDOW_MS,
    private val noPlaybackHideBubbleMs: Long = NO_PLAYBACK_HIDE_BUBBLE_MS,
    private val fastPollAfterEntryMs: Long = FAST_POLL_AFTER_ENTRY_MS,
    private val fastPollAfterAudioMs: Long = FAST_POLL_AFTER_AUDIO_MS,
    private val reusedPiidCooldownMs: Long = REUSED_PIID_COOLDOWN_MS,
    private val maxSeenPiids: Int = MAX_SEEN_PIIDS
) {
    private val recentPiidCountedAtMs = LinkedHashMap<String, Long>()
    private val activeStartedPiids = LinkedHashSet<String>()

    private var activeCountedPiid: String? = null
    private var pendingConcurrentPiid: String? = null
    private var transitionEpoch = 0L
    private var targetMediaPlaying = false
    private var enteredTargetAtMs = 0L
    private var lastPlaybackActivityAtMs = 0L
    private var lastExitedApp: String? = null
    private var lastExitedAtMs = 0L
    private var suppressNextAdoption = false
    private var silenceIdleDispatched = false
    private var preEntryCandidate: PreEntryAudioCandidate? = null

    @Synchronized
    fun onPreEntryPlayback(piid: String, uid: Int?, nowMs: Long) {
        preEntryCandidate = PreEntryAudioCandidate(piid = piid, uid = uid, timestampMs = nowMs)
    }

    @Synchronized
    fun onEnteredTargetApp(targetApp: String, nowMs: Long) {
        val isQuickReturn = lastExitedApp == targetApp &&
            lastExitedAtMs > 0L &&
            (nowMs - lastExitedAtMs) in 0L..quickReturnWindowMs
        recentPiidCountedAtMs.clear()
        activeStartedPiids.clear()
        activeCountedPiid = null
        pendingConcurrentPiid = null
        targetMediaPlaying = false
        enteredTargetAtMs = nowMs
        lastPlaybackActivityAtMs = nowMs
        suppressNextAdoption = isQuickReturn
        silenceIdleDispatched = false
    }

    @Synchronized
    fun onLeftTargetApp(targetApp: String, nowMs: Long) {
        lastExitedApp = targetApp
        lastExitedAtMs = nowMs
        recentPiidCountedAtMs.clear()
        activeStartedPiids.clear()
        activeCountedPiid = null
        pendingConcurrentPiid = null
        targetMediaPlaying = false
        enteredTargetAtMs = 0L
        suppressNextAdoption = false
        silenceIdleDispatched = false
    }

    @Synchronized
    fun onScreenOff() {
        reset()
    }

    @Synchronized
    fun onAudioHeartbeat(isMusicActive: Boolean, nowMs: Long) {
        if (isMusicActive) {
            lastPlaybackActivityAtMs = nowMs
            silenceIdleDispatched = false
        }
    }

    @Synchronized
    fun onPlaybackSnapshot(
        targetApp: String,
        result: PlaybackInspectionResult,
        nowMs: Long
    ): PlaybackTransition = evaluateActiveTick(
        targetApp = targetApp,
        livePiids = result.unmutedStartedPiids,
        pendingPiid = null,
        nowMs = nowMs
    )

    @Synchronized
    fun isCurrentActivePiid(piid: String): Boolean = piid == activeCountedPiid

    /**
     * Evaluates a 1,000ms active tick against the live `AudioManager.activePlaybackConfigurations`:
     * 1. Same player staying active OR pausing/resuming (`A -> empty -> A`) never recounts.
     * 2. Supports Instagram HeroPlayer's 2–3 `AudioTrack` pool (`A -> B -> A` after > 4s cooldown)
     *    so counting never hangs after 2–3 reels when pooled `piid`s recycle.
     * 3. If `activeCountedPiid` lingers alongside a new `piid`, requires 2 consecutive ticks of
     *    the new `piid` staying live before switching — blocking `< 1s` background preloads
     *    without deadlocking on lingering pooled tracks.
     * 4. Discards `< 1s` transient blips that are no longer live at the 1s tick.
     */
    @Synchronized
    fun evaluateActiveTick(
        targetApp: String,
        livePiids: Set<String>,
        pendingPiid: String?,
        nowMs: Long
    ): PlaybackTransition {
        val hasPlayback = livePiids.isNotEmpty()
        targetMediaPlaying = hasPlayback
        if (hasPlayback) {
            lastPlaybackActivityAtMs = nowMs
            silenceIdleDispatched = false
        }
        activeStartedPiids.clear()
        activeStartedPiids.addAll(livePiids)

        if (livePiids.isEmpty()) {
            // Keep activeCountedPiid across pause/buffer silence so resuming the same reel
            // (`A -> empty -> A`) never double-counts.
            pendingConcurrentPiid = null
            return PlaybackTransition(emittedVideoId = null, hasActivePlayback = false)
        }

        val currentActive = activeCountedPiid
        if (currentActive != null && currentActive in livePiids) {
            // Current player is still live. Check if a different player is ALSO live.
            val otherLive = pendingPiid?.takeIf {
                it != currentActive && it in livePiids && isEligibleSwitchLocked(it, nowMs)
            } ?: livePiids.lastOrNull {
                it != currentActive && isEligibleSwitchLocked(it, nowMs)
            }
            if (otherLive == null) {
                pendingConcurrentPiid = null
                return PlaybackTransition(emittedVideoId = null, hasActivePlayback = true)
            }
            // Require 2 consecutive 1s ticks for a concurrent player to supersede a lingering one:
            // ignores < 1s background preloads while preventing permanent hang on lingering pools.
            if (pendingConcurrentPiid != otherLive) {
                pendingConcurrentPiid = otherLive
                return PlaybackTransition(emittedVideoId = null, hasActivePlayback = true)
            }
            pendingConcurrentPiid = null
            return commitPiidLocked(targetApp, otherLive, nowMs)
        }

        pendingConcurrentPiid = null

        // Current player is no longer live (or none yet). Pick a live player that differs from
        // currentActive and passes the short oscillation cooldown.
        val chosenPiid = pendingPiid?.takeIf {
            it in livePiids && it != currentActive && isEligibleSwitchLocked(it, nowMs)
        } ?: livePiids.lastOrNull {
            it != currentActive && isEligibleSwitchLocked(it, nowMs)
        }

        if (chosenPiid == null) {
            return PlaybackTransition(emittedVideoId = null, hasActivePlayback = true)
        }
        return commitPiidLocked(targetApp, chosenPiid, nowMs)
    }

    @Synchronized
    fun adoptPreEntryCandidate(
        targetApp: String,
        targetUid: Int?,
        nowMs: Long
    ): PlaybackTransition {
        val candidate = preEntryCandidate
        preEntryCandidate = null
        if (candidate == null) return PlaybackTransition()
        val ageMs = nowMs - candidate.timestampMs
        if (ageMs !in 0L..preEntryAdoptionWindowMs) return PlaybackTransition()
        if (targetUid != null && candidate.uid != null && candidate.uid != targetUid) {
            return PlaybackTransition()
        }

        lastPlaybackActivityAtMs = nowMs
        silenceIdleDispatched = false
        if (candidate.piid == activeCountedPiid || !isEligibleSwitchLocked(candidate.piid, nowMs)) {
            activeCountedPiid = candidate.piid
            return PlaybackTransition(emittedVideoId = null, hasActivePlayback = true)
        }
        return commitPiidLocked(targetApp, candidate.piid, nowMs)
    }

    @Synchronized
    fun shouldAutoHideBubble(nowMs: Long, isMusicActive: Boolean = false): Boolean {
        if (targetMediaPlaying || isMusicActive) return false
        if (lastPlaybackActivityAtMs <= 0L) return false
        return (nowMs - lastPlaybackActivityAtMs) >= noPlaybackHideBubbleMs
    }

    @Synchronized
    fun consumeSilenceIdleEvent(nowMs: Long, isMusicActive: Boolean = false): Boolean {
        if (!shouldAutoHideBubble(nowMs, isMusicActive)) return false
        if (silenceIdleDispatched) return false
        silenceIdleDispatched = true
        activeCountedPiid = null
        pendingConcurrentPiid = null
        return true
    }

    @Synchronized
    fun isActivePollMode(hasActiveTarget: Boolean, nowMs: Long): Boolean {
        if (hasActiveTarget) {
            val inEntryWindow = enteredTargetAtMs > 0L &&
                (nowMs - enteredTargetAtMs) in 0L until fastPollAfterEntryMs
            val inAudioWindow = targetMediaPlaying ||
                (lastPlaybackActivityAtMs > 0L && (nowMs - lastPlaybackActivityAtMs) in 0L until noPlaybackHideBubbleMs)
            return inEntryWindow || inAudioWindow
        }
        val recentlyLeft = lastExitedAtMs > 0L &&
            (nowMs - lastExitedAtMs) in 0L until fastPollAfterAudioMs
        val recentPreEntry = preEntryCandidate != null &&
            (nowMs - (preEntryCandidate?.timestampMs ?: 0L)) in 0L until preEntryAdoptionWindowMs
        return recentlyLeft || recentPreEntry
    }

    @Synchronized
    fun computePollIntervalMs(hasActiveTarget: Boolean, nowMs: Long): Long {
        return if (isActivePollMode(hasActiveTarget, nowMs)) {
            ACTIVE_POLL_INTERVAL_MS
        } else {
            IDLE_POLL_INTERVAL_MS
        }
    }

    @Synchronized
    fun seenPiidCount(): Int = recentPiidCountedAtMs.size

    @Synchronized
    fun reset() {
        recentPiidCountedAtMs.clear()
        activeStartedPiids.clear()
        activeCountedPiid = null
        pendingConcurrentPiid = null
        targetMediaPlaying = false
        enteredTargetAtMs = 0L
        lastPlaybackActivityAtMs = 0L
        lastExitedApp = null
        lastExitedAtMs = 0L
        suppressNextAdoption = false
        silenceIdleDispatched = false
        preEntryCandidate = null
    }

    private fun isEligibleSwitchLocked(piid: String, nowMs: Long): Boolean {
        val lastCountedAt = recentPiidCountedAtMs[piid] ?: return true
        return (nowMs - lastCountedAt) >= reusedPiidCooldownMs
    }

    private fun commitPiidLocked(
        targetApp: String,
        piid: String,
        nowMs: Long
    ): PlaybackTransition {
        recordRecentPiidLocked(piid, nowMs)
        activeCountedPiid = piid
        preEntryCandidate = null
        if (suppressNextAdoption) {
            suppressNextAdoption = false
            return PlaybackTransition(emittedVideoId = null, hasActivePlayback = true)
        }
        transitionEpoch += 1L
        return PlaybackTransition(
            emittedVideoId = "audio_${targetApp}_${piid}_$transitionEpoch",
            hasActivePlayback = true
        )
    }

    private fun recordRecentPiidLocked(piid: String, nowMs: Long) {
        recentPiidCountedAtMs.remove(piid)
        recentPiidCountedAtMs[piid] = nowMs
        while (recentPiidCountedAtMs.size > maxSeenPiids) {
            val oldest = recentPiidCountedAtMs.keys.iterator().next()
            recentPiidCountedAtMs.remove(oldest)
        }
    }

    companion object {
        const val QUICK_RETURN_WINDOW_MS = 15_000L
        const val PRE_ENTRY_ADOPTION_WINDOW_MS = 10_000L
        const val NO_PLAYBACK_HIDE_BUBBLE_MS = 30_000L
        const val FAST_POLL_AFTER_ENTRY_MS = 30_000L
        const val FAST_POLL_AFTER_AUDIO_MS = 10_000L
        const val REUSED_PIID_COOLDOWN_MS = 4_000L
        const val ACTIVE_POLL_INTERVAL_MS = 1_000L
        const val IDLE_POLL_INTERVAL_MS = 30_000L
        const val MAX_SEEN_PIIDS = 128
    }
}

/**
 * Fallback foreground service mirroring com.brainrot.android.feature_fallback_counter.FallbackReelsCounterService.
 * Estimates reels from foreground UsageStats sessions + AudioPlaybackConfiguration `piid` changes
 * when AccessibilityService is unavailable.
 */
@AndroidEntryPoint
class FallbackReelsCounterService : Service() {

    @Inject
    lateinit var sessionDetector: FallbackSessionDetector

    @Inject
    lateinit var reelsScrollManager: ReelsScrollManager

    @Inject
    lateinit var d1LockController: D1LockController

    @Inject
    lateinit var d1LockOverlayLauncher: D1LockOverlayLauncher

    @Inject
    lateinit var blockEngine: BlockEngine

    @Inject
    lateinit var blockOverlayLauncher: BlockOverlayLauncher

    @Inject
    lateinit var floatingBubbleController: FloatingBubbleController

    @Inject
    lateinit var widgetUpdater: WidgetUpdater

    @Inject
    lateinit var paceNudgeEvaluator: PaceNudgeEvaluator

    @Inject
    lateinit var permissionChecker: PermissionChecker

    @Inject
    lateinit var appPreferences: AppPreferences

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stateMutex = Mutex()
    private val pendingAudioChannel = Channel<PreEntryAudioCandidate>(Channel.CONFLATED)
    private val wakeupChannel = Channel<Unit>(Channel.CONFLATED)
    private val screenStateChannel = Channel<Unit>(Channel.CONFLATED)

    private var audioManager: AudioManager? = null
    private var pollingJob: Job? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var audioCallbackRegistered = false
    private val uidCache = LinkedHashMap<String, Int>()
    private var lastPermissionCheckAtMs = 0L
    private var lastPeriodicLockCheckAtMs = 0L

    @Volatile
    private var isScreenInteractive = true

    @Volatile
    private var currentTargetApp: String? = null

    private val signalTracker = FallbackSignalTracker()

    private val audioPlaybackCallback: AudioManager.AudioPlaybackCallback by lazy {
        object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
                if (!isScreenInteractive || ReelsAccessibilityService.isConnected.value) return
                val callbackNowMs = System.currentTimeMillis()
                val activeConfigs = AudioPlaybackReelExtractor.extractUnmutedStartedConfigs(configs)
                val latest = activeConfigs.lastOrNull { !signalTracker.isCurrentActivePiid(it.piid) }
                    ?: return
                pendingAudioChannel.trySend(
                    PreEntryAudioCandidate(
                        piid = latest.piid,
                        uid = latest.uid,
                        timestampMs = callbackNowMs
                    )
                )
                // Wakes the loop immediately ONLY when idle; during active 1s ticks,
                // pendingAudioChannel coalesces multi-player bursts so ReelsScrollManager's
                // 750ms dwell timer completes uninterrupted.
                wakeupChannel.trySend(Unit)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE_BACKUP -> {
                Log.i(TAG, "Backup shield paused from notification action")
                appPreferences.fallbackCounterEnabled = false
                if (_isRunning.value) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                }
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                if (_isRunning.value) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                }
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                Log.w(TAG, "Fallback foreground promotion deferred by Android")
                val triggerHealthCheck = intent?.getBooleanExtra(
                    EXTRA_TRIGGER_HEALTH_CHECK_ON_DEFER,
                    true
                ) ?: true
                if (triggerHealthCheck) {
                    runCatching { PermissionHealthWorker.triggerImmediateCheck(this) }
                } else {
                    runCatching { PermissionHealthWorker.postBackupPausedAlert(this) }
                }
                stopSelf()
                return START_NOT_STICKY
            }
            throw e
        }

        if (ReelsAccessibilityService.isConnected.value ||
            !appPreferences.fallbackCounterEnabled ||
            !permissionChecker.isUsageStatsGranted()
        ) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        _isRunning.value = true
        wakeupChannel.trySend(Unit)
        if (pollingJob?.isActive == true) return START_STICKY

        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isScreenInteractive = pm?.isInteractive ?: true

        registerScreenReceiver()
        if (isScreenInteractive) {
            registerAudioCallback()
        }

        serviceScope.launch {
            reelsScrollManager.claimOwnership(TrackingTier.FALLBACK)
        }
        reelsScrollManager.onReelCounted = { appId, _ ->
            widgetUpdater.refreshAsync()
            serviceScope.launch {
                stateMutex.withLock {
                    if (currentTargetApp == appId) {
                        enforceLocksIfNeeded(appId, showWarningToast = true)
                    }
                }
            }
        }

        reelsScrollManager.onSessionEnded = { summary ->
            paceNudgeEvaluator.evaluateAndNotify(summary)
            if (summary.totalReels >= BlockingDefaults.REEL_RECALL_SESSION_THRESHOLD &&
                !ReelRecallOverlayActivity.isOverlayVisible &&
                Settings.canDrawOverlays(this@FallbackReelsCounterService)
            ) {
                mainHandler.post {
                    runCatching {
                        startActivity(
                            ReelRecallOverlayActivity.createIntent(this@FallbackReelsCounterService)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            }
        }

        startPollingLoop()
        return START_STICKY
    }

    override fun onDestroy() {
        _isRunning.value = false
        unregisterAudioCallback()
        unregisterScreenReceiver()
        pollingJob?.cancel()
        pendingAudioChannel.close()
        wakeupChannel.close()
        screenStateChannel.close()
        if (!ReelsAccessibilityService.isConnected.value) {
            floatingBubbleController.hide(this)
        }
        serviceScope.launch {
            reelsScrollManager.clearCallbacksIfOwned(TrackingTier.FALLBACK)
            reelsScrollManager.endSessionIfOwned(TrackingTier.FALLBACK)
        }.invokeOnCompletion {
            serviceScope.cancel()
        }
        super.onDestroy()
    }

    private fun startPollingLoop() {
        pollingJob?.cancel()
        pollingJob = serviceScope.launch {
            while (isActive) {
                val shouldStop = stateMutex.withLock {
                    val nowMs = System.currentTimeMillis()
                    val usageStatsRevoked = if (
                        lastPermissionCheckAtMs == 0L ||
                        (nowMs - lastPermissionCheckAtMs) >= PERMISSION_RECHECK_INTERVAL_MS
                    ) {
                        lastPermissionCheckAtMs = nowMs
                        !permissionChecker.isUsageStatsGranted()
                    } else {
                        false
                    }
                    if (ReelsAccessibilityService.isConnected.value ||
                        !appPreferences.fallbackCounterEnabled ||
                        usageStatsRevoked
                    ) {
                        Log.i(TAG, "Stopping fallback counter (Accessibility active or backup disabled/revoked)")
                        sessionDetector.flushSession()
                        handleScreenOffLocked()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        return@withLock true
                    }

                    if (isScreenInteractive) {
                        val fgTarget = sessionDetector.pollForegroundTargetApp(nowMs)
                        if (fgTarget != currentTargetApp) {
                            if (currentTargetApp != null) {
                                handleLeftTargetAppLocked(nowMs)
                            }
                            if (fgTarget != null && !enforceLocksIfNeeded(fgTarget)) {
                                // Drain any pre-entry audio candidate queued just before UsageEvents caught up
                                pendingAudioChannel.tryReceive().getOrNull()?.let { pre ->
                                    signalTracker.onPreEntryPlayback(pre.piid, pre.uid, pre.timestampMs)
                                }
                                currentTargetApp = fgTarget
                                signalTracker.onEnteredTargetApp(fgTarget, nowMs)
                                seedActivePlaybackLocked(fgTarget, nowMs)
                            }
                        } else if (fgTarget == null) {
                            // Outside target app: keep latest audio candidate for 10s first-reel adoption
                            pendingAudioChannel.tryReceive().getOrNull()?.let { pre ->
                                signalTracker.onPreEntryPlayback(pre.piid, pre.uid, pre.timestampMs)
                            }
                        } else {
                            // Inside target app: validate pending audio against live players at
                            // the 1,000ms tick so concurrent preloads (while current reel is still
                            // active) and < 1s transient blips are never counted.
                            val pending = pendingAudioChannel.tryReceive().getOrNull()
                            val targetUid = resolveTargetUid(fgTarget)
                            val validPendingPiid = pending?.takeIf {
                                targetUid == null || it.uid == null || it.uid == targetUid
                            }?.piid
                            val liveConfigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                runCatching { audioManager?.activePlaybackConfigurations.orEmpty() }
                                    .getOrDefault(emptyList())
                            } else {
                                emptyList()
                            }
                            val livePiids = AudioPlaybackReelExtractor
                                .inspectPlayback(liveConfigs, targetUid)
                                .unmutedStartedPiids
                            val transition = signalTracker.evaluateActiveTick(
                                targetApp = fgTarget,
                                livePiids = livePiids,
                                pendingPiid = validPendingPiid,
                                nowMs = nowMs
                            )
                            if (transition.emittedVideoId != null) {
                                Log.d(
                                    TAG,
                                    "Backup tick emit app=$fgTarget id=${transition.emittedVideoId} live=$livePiids pending=$validPendingPiid"
                                )
                            } else if (validPendingPiid != null) {
                                Log.d(
                                    TAG,
                                    "Backup tick ignored pending=$validPendingPiid app=$fgTarget live=$livePiids"
                                )
                            }
                            handlePlaybackTransitionLocked(fgTarget, transition)
                            val isMusicActive = runCatching { audioManager?.isMusicActive == true }
                                .getOrDefault(false)
                            signalTracker.onAudioHeartbeat(isMusicActive, nowMs)
                            val shouldCheckLocks = (nowMs - lastPeriodicLockCheckAtMs) >= LOCK_RECHECK_INTERVAL_MS
                            if (shouldCheckLocks) {
                                lastPeriodicLockCheckAtMs = nowMs
                            }
                            if (shouldCheckLocks && enforceLocksIfNeeded(fgTarget)) {
                                handleLeftTargetAppLocked(nowMs)
                            } else if (signalTracker.consumeSilenceIdleEvent(nowMs, isMusicActive)) {
                                // Finalize watch-time session on 30s silence so sitting in DMs/Home
                                // doesn't inflate the last reel's viewDurationMs.
                                reelsScrollManager.endSessionIfOwned(TrackingTier.FALLBACK)
                                if (ReelsCounterFloatingService.isRunning.value &&
                                    !ReelsCounterFloatingService.isExpanded.value
                                ) {
                                    floatingBubbleController.hide(this@FallbackReelsCounterService)
                                }
                            } else if (
                                ReelsCounterFloatingService.isRunning.value &&
                                !ReelsCounterFloatingService.isExpanded.value &&
                                signalTracker.shouldAutoHideBubble(nowMs, isMusicActive)
                            ) {
                                floatingBubbleController.hide(this@FallbackReelsCounterService)
                            }
                        }
                    }
                    false
                }

                if (shouldStop) break

                if (!isScreenInteractive) {
                    runCatching { screenStateChannel.receive() }
                } else {
                    val nowMs = System.currentTimeMillis()
                    val isActiveMode = signalTracker.isActivePollMode(
                        hasActiveTarget = currentTargetApp != null,
                        nowMs = nowMs
                    )
                    if (isActiveMode) {
                        // BrainPal parity (lf/d case 0): sleep a full 1,000ms active tick
                        // (waking only on screen-off) so multi-player bursts coalesce and
                        // ReelsScrollManager's 750ms dwell timer completes uninterrupted.
                        withTimeoutOrNull(FallbackSignalTracker.ACTIVE_POLL_INTERVAL_MS) {
                            screenStateChannel.receive()
                        }
                    } else {
                        // BrainPal parity (lf/d case 1): idle 30s sleep with instant wakeup on audio/screen.
                        withTimeoutOrNull(FallbackSignalTracker.IDLE_POLL_INTERVAL_MS) {
                            wakeupChannel.receive()
                        }
                    }
                }
            }
        }
    }

    private suspend fun seedActivePlaybackLocked(targetApp: String, nowMs: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val configs = runCatching { audioManager?.activePlaybackConfigurations.orEmpty() }.getOrNull()
            ?: return
        val targetUid = resolveTargetUid(targetApp)
        val snapshot = AudioPlaybackReelExtractor.inspectPlayback(configs, targetUid)
        val transition = signalTracker.onPlaybackSnapshot(
            targetApp = targetApp,
            result = snapshot,
            nowMs = nowMs
        )
        if (transition.hasActivePlayback) {
            handlePlaybackTransitionLocked(targetApp, transition)
        } else {
            val adopted = signalTracker.adoptPreEntryCandidate(targetApp, targetUid, nowMs)
            handlePlaybackTransitionLocked(targetApp, adopted)
        }
    }

    private suspend fun handlePlaybackTransitionLocked(
        appId: String,
        transition: PlaybackTransition
    ) {
        if (currentTargetApp != appId || !isScreenInteractive || ReelsAccessibilityService.isConnected.value) {
            return
        }
        if (transition.emittedVideoId != null) {
            handleFallbackReelDetectedLocked(appId, transition.emittedVideoId)
        } else if (transition.hasActivePlayback && !ReelsCounterFloatingService.isRunning.value) {
            if (!enforceLocksIfNeeded(appId)) {
                floatingBubbleController.showIfEligible(
                    context = this,
                    initialCount = reelsScrollManager.liveState.value.todayReelCount
                )
            }
        }
    }

    private fun resolveTargetUid(packageName: String): Int? = synchronized(uidCache) {
        uidCache[packageName]?.let { return it }
        val uid = runCatching {
            @Suppress("DEPRECATION")
            packageManager.getApplicationInfo(packageName, 0).uid
        }.getOrNull()
        if (uid != null) {
            uidCache[packageName] = uid
        }
        uid
    }

    private suspend fun handleFallbackReelDetectedLocked(appId: String, videoId: String) {
        if (currentTargetApp != appId || !isScreenInteractive || ReelsAccessibilityService.isConnected.value) {
            return
        }
        if (enforceLocksIfNeeded(appId)) return
        floatingBubbleController.showIfEligible(
            context = this,
            initialCount = reelsScrollManager.liveState.value.todayReelCount
        )
        reelsScrollManager.onReelSeen(
            videoId = videoId,
            appId = appId,
            owner = TrackingTier.FALLBACK
        )
    }

    private suspend fun enforceLocksIfNeeded(
        appId: String,
        showWarningToast: Boolean = false
    ): Boolean {
        val d1Decision = d1LockController.checkLock()
        if (d1Decision is D1LockDecision.Locked) {
            d1LockOverlayLauncher.launch(
                context = this,
                sourceAppId = appId,
                scheduleLabel = d1Decision.schedule.label,
                endMinuteOfDay = d1Decision.schedule.endMinuteOfDay,
                scheduleId = d1Decision.schedule.id
            )
            return true
        }

        val enforcement = blockEngine.checkAndEnforce()
        if (enforcement.decision != null) {
            blockOverlayLauncher.launch(this, appId, enforcement.decision)
            return true
        }
        if (showWarningToast && enforcement.shouldWarnFiveReelsLeft) {
            mainHandler.post {
                Toast.makeText(
                    this@FallbackReelsCounterService,
                    "5 reels left. Wrap it up.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        return false
    }

    private suspend fun handleLeftTargetAppLocked(nowMs: Long) {
        val exitedApp = currentTargetApp
        currentTargetApp = null
        if (exitedApp != null) {
            signalTracker.onLeftTargetApp(exitedApp, nowMs)
        } else {
            signalTracker.reset()
        }
        reelsScrollManager.endSessionIfOwned(TrackingTier.FALLBACK)
        if (!ReelsAccessibilityService.isConnected.value &&
            !ReelsCounterFloatingService.isExpanded.value
        ) {
            floatingBubbleController.hide(this)
        }
    }

    private suspend fun handleScreenOffLocked() {
        currentTargetApp = null
        signalTracker.onScreenOff()
        reelsScrollManager.endSessionIfOwned(TrackingTier.FALLBACK)
        if (!ReelsAccessibilityService.isConnected.value &&
            !ReelsCounterFloatingService.isExpanded.value
        ) {
            floatingBubbleController.hide(this)
        }
    }

    private fun registerAudioCallback() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !audioCallbackRegistered) {
            audioManager?.registerAudioPlaybackCallback(audioPlaybackCallback, null)
            audioCallbackRegistered = true
        }
    }

    private fun unregisterAudioCallback() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioCallbackRegistered) {
            audioManager?.unregisterAudioPlaybackCallback(audioPlaybackCallback)
            audioCallbackRegistered = false
        }
    }

    private fun registerScreenReceiver() {
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        isScreenInteractive = false
                        unregisterAudioCallback()
                        sessionDetector.flushSession()
                        pendingAudioChannel.tryReceive()
                        screenStateChannel.trySend(Unit)
                        wakeupChannel.trySend(Unit)
                        serviceScope.launch {
                            stateMutex.withLock {
                                handleScreenOffLocked()
                            }
                        }
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        isScreenInteractive = true
                        registerAudioCallback()
                        screenStateChannel.trySend(Unit)
                        wakeupChannel.trySend(Unit)
                    }
                }
            }
        }
        screenReceiver = receiver
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun unregisterScreenReceiver() {
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
    }

    private fun buildNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java)
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseIntent = Intent(this, FallbackReelsCounterService::class.java).apply {
            action = ACTION_PAUSE_BACKUP
        }
        val pausePendingIntent = PendingIntent.getService(
            this,
            1,
            pauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, DoomScrollApplication.CHANNEL_FALLBACK_COUNTER)
            .setContentTitle("Backup shield active")
            .setContentText("Watching short-form feeds while Accessibility is off")
            .setSmallIcon(R.drawable.ic_stat_mascot)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setShowWhen(false)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openPendingIntent)
            .addAction(0, "Pause", pausePendingIntent)
            .build()
    }

    companion object {
        private const val TAG = "FallbackCounter"
        private const val NOTIFICATION_ID = NotificationIds.FALLBACK_COUNTER_FGS
        private const val PERMISSION_RECHECK_INTERVAL_MS = 15_000L
        private const val LOCK_RECHECK_INTERVAL_MS = 5_000L
        const val ACTION_STOP = "com.evertrail.doomscroll.fallback.STOP"
        const val ACTION_PAUSE_BACKUP = "com.evertrail.doomscroll.fallback.PAUSE_BACKUP"
        const val EXTRA_TRIGGER_HEALTH_CHECK_ON_DEFER = "extra_trigger_health_check_on_defer"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    }
}
