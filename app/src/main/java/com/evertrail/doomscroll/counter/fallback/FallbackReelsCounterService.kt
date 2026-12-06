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
import com.evertrail.doomscroll.core.config.NotificationIds
import com.evertrail.doomscroll.core.notification.MascotNotificationHelper
import com.evertrail.doomscroll.ui.components.MascotMood
import com.evertrail.doomscroll.blocking.BlockEngine
import com.evertrail.doomscroll.blocking.BlockOverlayLauncher
import com.evertrail.doomscroll.bubble.FloatingBubbleController
import com.evertrail.doomscroll.counter.ReelsAccessibilityService
import com.evertrail.doomscroll.counter.ReelsScrollManager
import com.evertrail.doomscroll.engagement.PaceNudgeEvaluator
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Fallback foreground service mirroring com.brainrot.android.feature_fallback_counter.FallbackReelsCounterService.
 * Estimates reels from foreground UsageStats sessions + AudioPlaybackConfiguration piid changes
 * + gyroscope motion swipes when AccessibilityService is unavailable.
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

    @Volatile
    private var isScreenInteractive = true

    @Volatile
    private var currentTargetApp: String? = null

    private val seenPiidsLock = Any()
    private val seenPiids = LinkedHashSet<String>()

    private val audioPlaybackCallback: AudioManager.AudioPlaybackCallback by lazy {
        object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
                val targetApp = currentTargetApp ?: return
                if (!isScreenInteractive || ReelsAccessibilityService.isConnected.value) return

                val activePiids = AudioPlaybackReelExtractor.extractUnmutedPiids(configs)
                val newPiids = synchronized(seenPiidsLock) {
                    activePiids.filter { seenPiids.add(it) }
                }
                for (piid in newPiids) {
                    serviceScope.launch {
                        handleFallbackReelDetected(targetApp, "audio_${targetApp}_$piid")
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        motionSwipeCounter = MotionSwipeCounter(context = this) { swipeTs ->
            val targetApp = currentTargetApp ?: return@MotionSwipeCounter
            if (!isScreenInteractive || ReelsAccessibilityService.isConnected.value) return@MotionSwipeCounter
            // Motion-assisted swipe fallback when audio stays on a single piid
            serviceScope.launch {
                val bucket = swipeTs / MOTION_BUCKET_MS
                handleFallbackReelDetected(targetApp, "motion_${targetApp}_$bucket")
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || ReelsAccessibilityService.isConnected.value) {
            stopSelf()
            return START_NOT_STICKY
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
                stopSelf()
                return START_NOT_STICKY
            }
            throw e
        }

        _isRunning.value = true
        if (pollingJob?.isActive == true) return START_STICKY

        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isScreenInteractive = pm?.isInteractive ?: true

        registerScreenReceiver()
        if (isScreenInteractive) {
            registerAudioAndMotion()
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
        floatingBubbleController.hide(this)
        serviceScope.launch { reelsScrollManager.endSession() }
        serviceScope.cancel()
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
                    if (fgTarget != null) {
                        currentTargetApp = fgTarget
                        enforceLocksIfNeeded(fgTarget)
                    } else if (currentTargetApp != null) {
                        handleLeftTargetApp()
                    }
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private suspend fun handleFallbackReelDetected(appId: String, videoId: String) {
        if (enforceLocksIfNeeded(appId)) return
        floatingBubbleController.showIfEligible(
            context = this,
            initialCount = reelsScrollManager.liveState.value.todayReelCount
        )
        reelsScrollManager.onReelSeen(videoId = videoId, appId = appId)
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
        synchronized(seenPiidsLock) { seenPiids.clear() }
        reelsScrollManager.endSession()
        floatingBubbleController.hide(this)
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
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    companion object {
        private const val TAG = "FallbackCounter"
        private const val NOTIFICATION_ID = NotificationIds.FALLBACK_COUNTER_FGS
        private const val POLL_INTERVAL_MS = 1_500L
        private const val MOTION_BUCKET_MS = 4_000L
        const val ACTION_STOP = "com.evertrail.doomscroll.fallback.STOP"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    }
}
