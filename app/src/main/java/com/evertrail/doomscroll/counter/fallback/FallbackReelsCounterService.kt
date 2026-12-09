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
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.evertrail.doomscroll.DoomScrollApplication
import com.evertrail.doomscroll.MainActivity
import com.evertrail.doomscroll.R
import com.evertrail.doomscroll.blocking.BlockEngine
import com.evertrail.doomscroll.blocking.BlockOverlayLauncher
import com.evertrail.doomscroll.bubble.FloatingBubbleController
import com.evertrail.doomscroll.core.config.NotificationIds
import com.evertrail.doomscroll.core.notification.MascotNotificationHelper
import com.evertrail.doomscroll.core.worker.PermissionHealthWorker
import com.evertrail.doomscroll.counter.ReelsAccessibilityService
import com.evertrail.doomscroll.counter.ReelsScrollManager
import com.evertrail.doomscroll.counter.TrackingTier
import com.evertrail.doomscroll.engagement.PaceNudgeEvaluator
import com.evertrail.doomscroll.lock.D1LockController
import com.evertrail.doomscroll.lock.D1LockDecision
import com.evertrail.doomscroll.lock.D1LockOverlayLauncher
import com.evertrail.doomscroll.ui.components.MascotMood
import com.evertrail.doomscroll.widget.WidgetUpdater
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Pure state machine correlating audio playback configuration transitions and swipe motion
 * inside a foreground target app without leaking across sessions or double-counting.
 */
internal class FallbackSignalTracker(
    private val reusedPlayerGapMs: Long = REUSED_PLAYER_GAP_MS,
    private val recentMediaWindowMs: Long = RECENT_MEDIA_WINDOW_MS,
    private val motionAfterAudioCooldownMs: Long = MOTION_AFTER_AUDIO_COOLDOWN_MS
) {
    private val seenPiids = LinkedHashSet<String>()
    private val activeStartedPiids = LinkedHashSet<String>()
    private val stoppedPiidAtMs = LinkedHashMap<String, Long>()
    private val piidRestartEpochs = LinkedHashMap<String, Int>()

    private var targetMediaPlaying = false
    private var lastMediaActiveAtMs = 0L
    private var lastAudioTriggerAtMs = 0L
    private var motionSeq = 0L

    @Synchronized
    fun onPlaybackSnapshot(
        targetApp: String,
        result: PlaybackInspectionResult,
        nowMs: Long
    ): List<String> {
        targetMediaPlaying = result.anyTargetMediaStarted
        if (result.anyTargetMediaStarted) {
            lastMediaActiveAtMs = nowMs
        }

        for (previousPiid in activeStartedPiids) {
            if (previousPiid !in result.unmutedStartedPiids) {
                if (previousPiid in result.pausedTargetPiids) {
                    stoppedPiidAtMs.remove(previousPiid)
                } else {
                    stoppedPiidAtMs.putIfAbsent(previousPiid, nowMs)
                }
            }
        }

        val emitted = ArrayList<String>()
        for (piid in result.unmutedStartedPiids) {
            if (piid !in activeStartedPiids) {
                if (seenPiids.add(piid)) {
                    emitted.add("audio_${targetApp}_$piid")
                } else {
                    val stoppedAt = stoppedPiidAtMs[piid]
                    if (stoppedAt != null && (nowMs - stoppedAt) >= reusedPlayerGapMs) {
                        val nextEpoch = (piidRestartEpochs[piid] ?: 0) + 1
                        piidRestartEpochs[piid] = nextEpoch
                        emitted.add("audio_${targetApp}_${piid}_r$nextEpoch")
                    }
                }
            }
            stoppedPiidAtMs.remove(piid)
        }

        activeStartedPiids.clear()
        activeStartedPiids.addAll(result.unmutedStartedPiids)

        if (emitted.isNotEmpty()) {
            lastAudioTriggerAtMs = nowMs
        }
        return emitted
    }

    @Synchronized
    fun onMotionSwipe(targetApp: String, swipeTsMs: Long): String? {
        val mediaRecentlyActive = targetMediaPlaying ||
            (lastMediaActiveAtMs > 0L && (swipeTsMs - lastMediaActiveAtMs) <= recentMediaWindowMs)
        if (!mediaRecentlyActive) return null

        if (lastAudioTriggerAtMs > 0L && (swipeTsMs - lastAudioTriggerAtMs) < motionAfterAudioCooldownMs) {
            return null
        }

        motionSeq += 1
        return "motion_${targetApp}_$motionSeq"
    }

    @Synchronized
    fun reset() {
        seenPiids.clear()
        activeStartedPiids.clear()
        stoppedPiidAtMs.clear()
        piidRestartEpochs.clear()
        targetMediaPlaying = false
        lastMediaActiveAtMs = 0L
        lastAudioTriggerAtMs = 0L
    }

    companion object {
        const val REUSED_PLAYER_GAP_MS = 1_500L
        const val RECENT_MEDIA_WINDOW_MS = 5_000L
        const val MOTION_AFTER_AUDIO_COOLDOWN_MS = 3_000L
    }
}

/**
 * Fallback foreground service mirroring com.brainrot.android.feature_fallback_counter.FallbackReelsCounterService.
 * Estimates reels from foreground UsageStats sessions + AudioPlaybackConfiguration piid changes
 * + filtered gyroscope swipe impulses when AccessibilityService is unavailable.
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

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var audioManager: AudioManager? = null
    private var motionSwipeCounter: MotionSwipeCounter? = null
    private var pollingJob: Job? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var audioCallbackRegistered = false
    private val uidCache = LinkedHashMap<String, Int?>()

    @Volatile
    private var isScreenInteractive = true

    @Volatile
    private var currentTargetApp: String? = null

    private val signalTracker = FallbackSignalTracker()

    private val audioPlaybackCallback: AudioManager.AudioPlaybackCallback by lazy {
        object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
                val targetApp = currentTargetApp ?: return
                if (!isScreenInteractive || ReelsAccessibilityService.isConnected.value) return
                processPlaybackConfigs(targetApp, configs)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        motionSwipeCounter = MotionSwipeCounter(
            context = this,
            magnitudeThreshold = MOTION_SWIPE_THRESHOLD_RAD_S,
            debounceMs = MOTION_SWIPE_DEBOUNCE_MS
        ) { swipeTs ->
            val targetApp = currentTargetApp ?: return@MotionSwipeCounter
            if (!isScreenInteractive || ReelsAccessibilityService.isConnected.value) return@MotionSwipeCounter
            val videoId = signalTracker.onMotionSwipe(targetApp, swipeTs) ?: return@MotionSwipeCounter
            serviceScope.launch {
                handleFallbackReelDetected(targetApp, videoId)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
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
                runCatching { PermissionHealthWorker.triggerImmediateCheck(this) }
                stopSelf()
                return START_NOT_STICKY
            }
            throw e
        }

        if (intent?.action == ACTION_STOP || ReelsAccessibilityService.isConnected.value) {
            stopSelf()
            return START_NOT_STICKY
        }

        _isRunning.value = true
        if (pollingJob?.isActive == true) return START_STICKY

        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isScreenInteractive = pm?.isInteractive ?: true

        registerScreenReceiver()
        if (isScreenInteractive) {
            registerAudioAndMotion()
        }

        serviceScope.launch {
            reelsScrollManager.claimOwnership(TrackingTier.FALLBACK)
        }
        reelsScrollManager.onReelCounted = { appId, _ ->
            widgetUpdater.refreshAsync()
            serviceScope.launch {
                val enforcement = blockEngine.checkAndEnforce()
                if (enforcement.decision != null) {
                    blockOverlayLauncher.launch(
                        this@FallbackReelsCounterService,
                        appId,
                        enforcement.decision
                    )
                }
            }
        }

        reelsScrollManager.onSessionEnded = { summary ->
            paceNudgeEvaluator.evaluateAndNotify(summary)
        }

        startPollingLoop()
        return START_STICKY
    }

    override fun onDestroy() {
        _isRunning.value = false
        unregisterAudioAndMotion()
        unregisterScreenReceiver()
        pollingJob?.cancel()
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
                if (ReelsAccessibilityService.isConnected.value) {
                    Log.i(TAG, "Accessibility service connected; handing off and stopping fallback")
                    stopSelf()
                    break
                }

                if (isScreenInteractive) {
                    val fgTarget = sessionDetector.pollForegroundTargetApp()
                    if (fgTarget != currentTargetApp) {
                        if (currentTargetApp != null) {
                            handleLeftTargetApp()
                        }
                        if (fgTarget != null) {
                            currentTargetApp = fgTarget
                            enforceLocksIfNeeded(fgTarget)
                            seedActivePlayback(fgTarget)
                        }
                    } else if (fgTarget != null) {
                        enforceLocksIfNeeded(fgTarget)
                    }
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun seedActivePlayback(targetApp: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val configs = runCatching { audioManager?.activePlaybackConfigurations.orEmpty() }.getOrNull()
            ?: return
        processPlaybackConfigs(targetApp, configs)
    }

    private fun processPlaybackConfigs(
        targetApp: String,
        configs: List<AudioPlaybackConfiguration>
    ) {
        val targetUid = resolveTargetUid(targetApp)
        val snapshot = AudioPlaybackReelExtractor.inspectPlayback(configs, targetUid)
        val emitted = signalTracker.onPlaybackSnapshot(
            targetApp = targetApp,
            result = snapshot,
            nowMs = System.currentTimeMillis()
        )
        for (videoId in emitted) {
            serviceScope.launch {
                handleFallbackReelDetected(targetApp, videoId)
            }
        }
    }

    private fun resolveTargetUid(packageName: String): Int? = synchronized(uidCache) {
        if (uidCache.containsKey(packageName)) return uidCache[packageName]
        val uid = runCatching {
            @Suppress("DEPRECATION")
            packageManager.getApplicationInfo(packageName, 0).uid
        }.getOrNull()
        uidCache[packageName] = uid
        uid
    }

    private suspend fun handleFallbackReelDetected(appId: String, videoId: String) {
        if (ReelsAccessibilityService.isConnected.value) return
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

    private suspend fun enforceLocksIfNeeded(appId: String): Boolean {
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
        return false
    }

    private suspend fun handleLeftTargetApp() {
        currentTargetApp = null
        signalTracker.reset()
        reelsScrollManager.endSessionIfOwned(TrackingTier.FALLBACK)
        if (!ReelsAccessibilityService.isConnected.value) {
            floatingBubbleController.hide(this)
        }
    }

    private fun registerAudioAndMotion() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !audioCallbackRegistered) {
            audioManager?.registerAudioPlaybackCallback(audioPlaybackCallback, null)
            audioCallbackRegistered = true
        }
        motionSwipeCounter?.start()
    }

    private fun unregisterAudioAndMotion() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioCallbackRegistered) {
            audioManager?.unregisterAudioPlaybackCallback(audioPlaybackCallback)
            audioCallbackRegistered = false
        }
        motionSwipeCounter?.stop()
    }

    private fun registerScreenReceiver() {
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        isScreenInteractive = false
                        unregisterAudioAndMotion()
                        sessionDetector.flushSession()
                        serviceScope.launch { handleLeftTargetApp() }
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        isScreenInteractive = true
                        registerAudioAndMotion()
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
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, DoomScrollApplication.CHANNEL_FOREGROUND)
            .setContentTitle("DoomScroll backup shield active")
            .setContentText("Watching short-form feeds in the background")
            .setSmallIcon(R.drawable.ic_stat_mascot)
            .setLargeIcon(MascotNotificationHelper.largeIconForMood(this, MascotMood.FRESH))
            .setColor(MascotNotificationHelper.accentArgb(MascotMood.FRESH))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    companion object {
        private const val TAG = "FallbackCounter"
        private const val NOTIFICATION_ID = NotificationIds.FALLBACK_COUNTER_FGS
        private const val POLL_INTERVAL_MS = 1_000L
        private const val MOTION_SWIPE_THRESHOLD_RAD_S = 1.0
        private const val MOTION_SWIPE_DEBOUNCE_MS = 3_000L
        const val ACTION_STOP = "com.evertrail.doomscroll.fallback.STOP"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    }
}
