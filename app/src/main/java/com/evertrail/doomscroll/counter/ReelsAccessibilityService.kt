package com.evertrail.doomscroll.counter

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.evertrail.doomscroll.blocking.BlockEngine
import com.evertrail.doomscroll.blocking.BlockOverlayLauncher
import com.evertrail.doomscroll.blocking.BlockReelsOverlayActivity
import com.evertrail.doomscroll.blocking.MediaSilencer
import com.evertrail.doomscroll.bubble.FloatingBubbleController
import com.evertrail.doomscroll.core.config.BlockingDefaults
import com.evertrail.doomscroll.core.config.DetectorRulesStore
import com.evertrail.doomscroll.counter.fallback.FallbackTierController
import com.evertrail.doomscroll.detector.BrowserReelsDetector
import com.evertrail.doomscroll.detector.FacebookReelsDetector
import com.evertrail.doomscroll.detector.InstagramReelsDetector
import com.evertrail.doomscroll.detector.SnapchatSpotlightDetector
import com.evertrail.doomscroll.detector.TargetApps
import com.evertrail.doomscroll.detector.TikTokDetector
import com.evertrail.doomscroll.detector.YouTubeShortsDetector
import com.evertrail.doomscroll.engagement.PaceNudgeEvaluator
import com.evertrail.doomscroll.engagement.ReelRecallOverlayActivity
import com.evertrail.doomscroll.lock.D1LockController
import com.evertrail.doomscroll.lock.D1LockDecision
import com.evertrail.doomscroll.lock.D1LockOverlayActivity
import com.evertrail.doomscroll.lock.D1LockOverlayLauncher
import com.evertrail.doomscroll.meme.MemeLanguageVoter
import com.evertrail.doomscroll.widget.WidgetUpdater
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Core AccessibilityService mirroring com.brainrot.android.services.ReelsAccessibilityService.
 */
@AndroidEntryPoint
class ReelsAccessibilityService : AccessibilityService() {

    @Inject
    lateinit var reelsScrollManager: ReelsScrollManager

    @Inject
    lateinit var accessibilityActionBus: AccessibilityActionBus

    @Inject
    lateinit var floatingBubbleController: FloatingBubbleController

    @Inject
    lateinit var widgetUpdater: WidgetUpdater

    @Inject
    lateinit var blockEngine: BlockEngine

    @Inject
    lateinit var blockOverlayLauncher: BlockOverlayLauncher

    @Inject
    lateinit var d1LockController: D1LockController

    @Inject
    lateinit var d1LockOverlayLauncher: D1LockOverlayLauncher

    @Inject
    lateinit var fallbackTierController: FallbackTierController

    @Inject
    lateinit var paceNudgeEvaluator: PaceNudgeEvaluator

    @Inject
    lateinit var detectorRulesStore: DetectorRulesStore

    @Inject
    lateinit var memeLanguageVoter: MemeLanguageVoter

    @Inject
    lateinit var mediaSilencer: MediaSilencer

    private val mainHandler = Handler(Looper.getMainLooper())

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val targetEventChannel = Channel<String>(capacity = Channel.CONFLATED)
    private val restartTimestamps = ArrayDeque<Long>()

    private var detectionLoopJob: Job? = null
    private var actionBusJob: Job? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var lastTargetPackage: String? = null
    private var lastVotedVideoId: String? = null

    @Volatile
    private var isScreenInteractive: Boolean = true

    private val rulesProvider = { detectorRulesStore.current }
    private val instagramDetector = InstagramReelsDetector(rulesProvider = rulesProvider)
    private val youtubeDetector = YouTubeShortsDetector(rulesProvider = rulesProvider)
    private val tiktokDetector = TikTokDetector(rulesProvider = rulesProvider)
    private val snapchatDetector = SnapchatSpotlightDetector(rulesProvider = rulesProvider)
    private val facebookDetector = FacebookReelsDetector(rulesProvider = rulesProvider)
    private val browserDetector = BrowserReelsDetector(rulesProvider = rulesProvider)

    override fun onServiceConnected() {
        super.onServiceConnected()
        _isConnected.value = true
        floatingBubbleController.accessibilityWindowManager =
            getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        fallbackTierController.stopFallback(this)

        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isScreenInteractive = powerManager?.isInteractive ?: true

        registerScreenReceiver()
        startActionCollector()
        reelsScrollManager.onReelCounted = { appId, _ ->
            widgetUpdater.refreshAsync()
            serviceScope.launch {
                val enforcement = blockEngine.checkAndEnforce()
                if (enforcement.decision != null) {
                    val activePkg = lastTargetPackage ?: appId
                    prepareForBlockingLaunch(activePkg)
                    blockOverlayLauncher.launch(this@ReelsAccessibilityService, activePkg, enforcement.decision)
                } else if (enforcement.shouldWarnFiveReelsLeft) {
                    mainHandler.post {
                        Toast.makeText(
                            this@ReelsAccessibilityService,
                            "5 reels left. Wrap it up.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }
        reelsScrollManager.onSessionEnded = { summary ->
            paceNudgeEvaluator.evaluateAndNotify(summary)
            if (summary.totalReels >= BlockingDefaults.REEL_RECALL_SESSION_THRESHOLD &&
                !ReelRecallOverlayActivity.isOverlayVisible
            ) {
                mainHandler.post {
                    runCatching {
                        startActivity(
                            ReelRecallOverlayActivity.createIntent(this@ReelsAccessibilityService)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            }
        }
        widgetUpdater.refreshAsync()
        startDetectionLoop()

        Log.i(TAG, "ReelsAccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !_isConnected.value || !isScreenInteractive) return
        val pkg = event.packageName?.toString() ?: return

        if (pkg in TargetApps.IGNORED_SYSTEM_PACKAGES) return

        // If a lock screen is visible and YouTube tries to play in a floating PiP mini-window,
        // immediately re-silence audio focus so PiP cannot play over the lock screen.
        if ((BlockReelsOverlayActivity.isOverlayVisible || D1LockOverlayActivity.isOverlayVisible) &&
            pkg in TargetApps.YOUTUBE_PACKAGES
        ) {
            mediaSilencer.silenceAndHoldFocus(this)
            return
        }

        _foregroundPackage.value = pkg

        if (pkg in TargetApps.ALL_MONITORED_PACKAGES) {
            lastTargetPackage = pkg
            targetEventChannel.trySend(pkg)
        } else if (lastTargetPackage != null && pkg != packageName) {
            // User switched away from a tracked short-form video app
            lastTargetPackage = null
            instagramDetector.reset()
            floatingBubbleController.hide(this)
            serviceScope.launch {
                reelsScrollManager.endSession()
            }
        }
    }

    override fun onInterrupt() {
        // Required override; no-op
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Log.w(TAG, "ReelsAccessibilityService unbound")
        _isConnected.value = false
        floatingBubbleController.accessibilityWindowManager = null
        detectionLoopJob?.cancel()
        actionBusJob?.cancel()
        fallbackTierController.syncTierState(this, accessibilityConnected = false)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _isConnected.value = false
        floatingBubbleController.accessibilityWindowManager = null
        reelsScrollManager.onReelCounted = null
        floatingBubbleController.hide(this)
        unregisterScreenReceiver()
        serviceScope.launch {
            reelsScrollManager.endSession()
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startDetectionLoop() {
        detectionLoopJob?.cancel()
        detectionLoopJob = serviceScope.launch {
            try {
                for (pkg in targetEventChannel) {
                    if (!_isConnected.value || !isScreenInteractive) continue
                    inspectCurrentWindow(pkg)
                    delay(DETECTION_THROTTLE_MS)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.e(TAG, "Detection loop error", t)
                handleWatchdogRestart()
            }
        }
    }

    private suspend fun inspectCurrentWindow(pkg: String) {
        val root = rootInActiveWindow ?: return
        val screenWidthPx = resources.displayMetrics.widthPixels

        val detection = when {
            pkg == TargetApps.INSTAGRAM || pkg == TargetApps.INSTAGRAM_LITE ->
                instagramDetector.detect(root, pkg, screenWidthPx)
            pkg in TargetApps.YOUTUBE_PACKAGES ->
                youtubeDetector.detect(root, pkg, screenWidthPx)
            pkg == TargetApps.TIKTOK_MUSICAL || pkg == TargetApps.TIKTOK_TRILL ->
                tiktokDetector.detect(root, pkg, screenWidthPx)
            pkg == TargetApps.SNAPCHAT || pkg == TargetApps.SNAPCHAT_ALT ->
                snapchatDetector.detect(root, pkg, screenWidthPx)
            pkg == TargetApps.FACEBOOK || pkg == TargetApps.FACEBOOK_LITE ->
                facebookDetector.detect(root, pkg, screenWidthPx)
            pkg in TargetApps.BROWSER_PACKAGES ->
                browserDetector.detect(root, pkg, screenWidthPx)
            else -> return
        }

        if (detection.isPanelOpen) {
            // Comments or bottom sheet is open: pause counting without ending session
            return
        }

        val videoId = detection.videoIdentifier
        val logicalAppId = detection.logicalAppId ?: pkg
        if (detection.isDetected && !videoId.isNullOrBlank()) {
            if (videoId != lastVotedVideoId) {
                lastVotedVideoId = videoId
                memeLanguageVoter.recordCaption(detection.caption)
            }
            // Check D1 schedule lock BEFORE quota blocking (matches BrainPal precedence)
            val d1Decision = d1LockController.checkLock()
            if (d1Decision is D1LockDecision.Locked) {
                prepareForBlockingLaunch(pkg)
                d1LockOverlayLauncher.launch(
                    context = this,
                    sourceAppId = pkg,
                    scheduleLabel = d1Decision.schedule.label,
                    endMinuteOfDay = d1Decision.schedule.endMinuteOfDay,
                    scheduleId = d1Decision.schedule.id
                )
                return
            }

            val enforcement = blockEngine.checkAndEnforce()
            if (enforcement.decision != null) {
                prepareForBlockingLaunch(pkg)
                blockOverlayLauncher.launch(this, pkg, enforcement.decision)
                return
            }
            floatingBubbleController.showIfEligible(
                context = this,
                initialCount = reelsScrollManager.liveState.value.todayReelCount
            )
            reelsScrollManager.onReelSeen(videoId = videoId, appId = logicalAppId)
        } else if (!detection.isDetected && reelsScrollManager.hasActiveSession()) {
            // Still in app/browser (e.g., YouTube Home, IG Feed, or normal web page), no longer on Reels/Shorts
            instagramDetector.reset()
            floatingBubbleController.hide(this)
            reelsScrollManager.endSession()
        }
    }

    /**
     * Ported from Regain Focus (FocusAccessibilityService):
     * - For YouTube & native video apps: silences audio focus, closes YouTube mini-player if visible,
     *   then executes BACK (140ms) -> BACK (120ms) -> HOME (120ms) BEFORE launching the lock Activity
     *   so YouTube is already paused and off-screen before onUserLeaveHint() can trigger PiP.
     * - For web browsers: silences HTML5 media and performs 4-stage covered website exit (BACK +
     *   clear browser URL bar via ACTION_SET_TEXT + 4-stage poll -> HOME fallback) so the browser tab
     *   actually leaves the blocked Shorts/Reels page.
     */
    private suspend fun prepareForBlockingLaunch(sourcePackage: String) {
        mediaSilencer.silenceAndHoldFocus(this)

        if (sourcePackage in TargetApps.BROWSER_PACKAGES) {
            performCoveredWebsiteExit(sourcePackage)
            return
        }

        if (sourcePackage in TargetApps.YOUTUBE_PACKAGES) {
            closeYouTubeMiniPlayerIfVisible()
        }

        performGlobalAction(GLOBAL_ACTION_BACK)
        delay(140L)
        performGlobalAction(GLOBAL_ACTION_BACK)
        delay(120L)
        performGlobalAction(GLOBAL_ACTION_HOME)
        delay(120L)

        if (sourcePackage in TargetApps.YOUTUBE_PACKAGES && isFloatingPipWindowVisible(sourcePackage)) {
            mediaSilencer.silenceAndHoldFocus(this)
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    private fun closeYouTubeMiniPlayerIfVisible() {
        runCatching {
            val root = rootInActiveWindow ?: return
            val closeBtn = YOUTUBE_MINI_PLAYER_CLOSE_IDS.firstNotNullOfOrNull { id ->
                root.findAccessibilityNodeInfosByViewId(id).orEmpty().firstOrNull()
            }
            closeBtn?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
    }

    private suspend fun performCoveredWebsiteExit(browserPackage: String) {
        performGlobalAction(GLOBAL_ACTION_BACK)
        runCatching {
            val bar = browserDetector.findUrlBarNode(rootInActiveWindow, browserPackage)
            if (bar != null) {
                bar.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
                }
                bar.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
        }
        val screenWidthPx = resources.displayMetrics.widthPixels
        for (waitMs in COVERED_EXIT_STAGE_DELAYS_MS) {
            delay(waitMs)
            val root = rootInActiveWindow ?: continue
            val stillShortForm = browserDetector.detect(root, browserPackage, screenWidthPx).isDetected
            if (!stillShortForm) return
        }
        performGlobalAction(GLOBAL_ACTION_HOME)
        delay(120L)
    }

    private fun isFloatingPipWindowVisible(targetPackage: String): Boolean {
        val dm = resources.displayMetrics
        val rect = Rect()
        return runCatching {
            windows.orEmpty().any { window ->
                if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) return@any false
                val rootPkg = window.root?.packageName?.toString()
                if (rootPkg != targetPackage) return@any false
                window.getBoundsInScreen(rect)
                val w = rect.width()
                val h = rect.height()
                w > 0 && h > 0 &&
                    w < dm.widthPixels * FLOATING_WINDOW_THRESHOLD &&
                    h < dm.heightPixels * FLOATING_WINDOW_THRESHOLD
            }
        }.getOrDefault(false)
    }

    private suspend fun handleWatchdogRestart() {
        val now = SystemClock.elapsedRealtime()
        while (restartTimestamps.isNotEmpty() && now - restartTimestamps.first() > WATCHDOG_WINDOW_MS) {
            restartTimestamps.removeFirst()
        }
        if (restartTimestamps.size >= MAX_RESTARTS_PER_WINDOW) {
            Log.w(TAG, "Detection loop failed $MAX_RESTARTS_PER_WINDOW times in 10m; not restarting")
            return
        }
        restartTimestamps.addLast(now)
        delay(RESTART_BACKOFF_MS)
        if (_isConnected.value) {
            startDetectionLoop()
        }
    }

    private fun startActionCollector() {
        actionBusJob?.cancel()
        actionBusJob = serviceScope.launch {
            accessibilityActionBus.actions.collect { action ->
                when (action) {
                    AccessibilityAction.PERFORM_BACK -> {
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    }
                    AccessibilityAction.EXIT_TO_HOME -> {
                        mediaSilencer.silenceAndHoldFocus(this@ReelsAccessibilityService)
                        performGlobalAction(GLOBAL_ACTION_HOME)
                    }
                    AccessibilityAction.PAUSE_MEDIA -> {
                        mediaSilencer.silenceAndHoldFocus(this@ReelsAccessibilityService)
                    }
                    AccessibilityAction.PLAY_MEDIA -> {
                        mediaSilencer.releaseFocus(this@ReelsAccessibilityService)
                        val audio = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                        audio?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
                        audio?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
                    }
                }
            }
        }
    }

    private fun registerScreenReceiver() {
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        isScreenInteractive = false
                        lastTargetPackage = null
                        instagramDetector.reset()
                        floatingBubbleController.hide(this@ReelsAccessibilityService)
                        serviceScope.launch { reelsScrollManager.endSession() }
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        isScreenInteractive = true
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
        screenReceiver?.let {
            runCatching { unregisterReceiver(it) }
        }
        screenReceiver = null
    }

    companion object {
        private const val TAG = "ReelsA11yService"
        private const val DETECTION_THROTTLE_MS = 180L
        private const val FLOATING_WINDOW_THRESHOLD = 0.85f
        private const val WATCHDOG_WINDOW_MS = 600_000L
        private const val MAX_RESTARTS_PER_WINDOW = 5
        private const val RESTART_BACKOFF_MS = 1_000L
        private val COVERED_EXIT_STAGE_DELAYS_MS = longArrayOf(180L, 220L, 260L, 300L)
        private val YOUTUBE_MINI_PLAYER_CLOSE_IDS = listOf(
            "com.google.android.youtube:id/floaty_close_button",
            "com.google.android.youtube:id/modern_miniplayer_close"
        )

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _foregroundPackage = MutableStateFlow<String?>(null)
        val foregroundPackage: StateFlow<String?> = _foregroundPackage.asStateFlow()
    }
}
