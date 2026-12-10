package com.evertrail.doomscroll.bubble

import android.Manifest
import android.annotation.SuppressLint
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.evertrail.doomscroll.DoomScrollApplication
import com.evertrail.doomscroll.MainActivity
import com.evertrail.doomscroll.R
import com.evertrail.doomscroll.blocking.MediaSilencer
import com.evertrail.doomscroll.blocking.TargetExitHelper
import com.evertrail.doomscroll.core.config.BlockingDefaults
import com.evertrail.doomscroll.core.config.NotificationIds
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.core.data.repository.BlockingRepository
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import com.evertrail.doomscroll.core.notification.MascotNotificationHelper
import com.evertrail.doomscroll.counter.AccessibilityAction
import com.evertrail.doomscroll.counter.AccessibilityActionBus
import com.evertrail.doomscroll.counter.ReelsAccessibilityService
import com.evertrail.doomscroll.meme.MilestoneTrigger
import com.evertrail.doomscroll.meme.RoastMemeMediaCache
import com.evertrail.doomscroll.meme.RoastMemeSelector
import com.evertrail.doomscroll.meme.RoastMilestoneEvaluator
import com.evertrail.doomscroll.ui.components.MascotMood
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs

/**
 * Draggable on-screen Obsidian Mascot Counter Pill displayed while watching short-form reels.
 *
 * Implements BrainPal's exact decompiled milestone display pipeline (`ReelsCounterFloatingService.smali`):
 * 1. Mutex-guarded progressive milestone check (10, 20, 30, 50, 70, 90...) persisted across restarts.
 * 2. Night Receipt hijack once/day after 21:00 ("Xm lost today -> Y days/year at this pace").
 * 3. Peek -> 4000ms preload/decode gate while pill stays compact -> commit shown index ONLY on success
 *    (fallback to bundled offline animated mascot WebP so a blank black box never appears).
 * 4. Pause underlying Reel/Short (`MediaSilencer` + `PAUSE_MEDIA`) before popping the roast card;
 *    release focus on collapse so the roast lands as a genuine pattern-interrupt.
 * 5. Zero-decision expanded states:
 *    - `MILESTONE_ROAST`: Animated WebP + Caption + Exit App + quiet ✕ (no Hide 15m sabotage).
 *    - `NIGHT_RECEIPT`: Daily pace receipt + Close App & Rest + quiet ✕.
 *    - `MANUAL_MENU`: Only on deliberate pill tap -> Exit App + Hide 15m.
 */
@AndroidEntryPoint
class ReelsCounterFloatingService : Service() {

    private enum class ExpandedMode {
        NONE,
        MILESTONE_ROAST,
        NIGHT_RECEIPT,
        MANUAL_MENU
    }

    @Inject
    lateinit var reelsRepository: ReelsRepository

    @Inject
    lateinit var blockingRepository: BlockingRepository

    @Inject
    lateinit var appPreferences: AppPreferences

    @Inject
    lateinit var floatingBubbleController: FloatingBubbleController

    @Inject
    lateinit var accessibilityActionBus: AccessibilityActionBus

    @Inject
    lateinit var roastMemeSelector: RoastMemeSelector

    @Inject
    lateinit var roastMemeMediaCache: RoastMemeMediaCache

    @Inject
    lateinit var milestoneEvaluator: RoastMilestoneEvaluator

    @Inject
    lateinit var mediaSilencer: MediaSilencer

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val milestoneMutex = Mutex()
    private var dateTickReceiver: BroadcastReceiver? = null

    private var windowManager: WindowManager? = null
    private var rootView: LinearLayout? = null
    private var pillContainer: LinearLayout? = null
    private var mascotAvatarView: MascotProgressAvatarView? = null
    private var countTextView: TextView? = null
    private var expandedPanel: LinearLayout? = null
    private var headerRow: LinearLayout? = null
    private var badgeTextView: TextView? = null
    private var closeButtonView: TextView? = null
    private var roastGifView: ImageView? = null
    private var roastTextView: TextView? = null
    private var receiptSubtextView: TextView? = null
    private var exitButtonView: TextView? = null
    private var hideLinkView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var activeAnimatedDrawable: AnimatedImageDrawable? = null
    private var autoCollapseJob: Job? = null
    private var milestoneJob: Job? = null
    private var expandedMode: ExpandedMode = ExpandedMode.NONE
        set(value) {
            field = value
            _isExpanded.value = value != ExpandedMode.NONE
        }
    private var mediaPausedByPopover = false
    private var mediaPausedByFocus = false
    private var latestTodayCount = 0
    private var latestTodayWatchMinutes = 0
    private var latestMood: MascotMood = MascotMood.FRESH

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        reelsRepository.refreshCurrentDate()
        val initialCount = (intent?.getIntExtra(EXTRA_INITIAL_COUNT, -1) ?: -1).coerceAtLeast(0)
        val initialLimit = appPreferences.dailyLimitGoal.coerceAtLeast(1)
        val initialMood = MascotMood.resolve(initialCount, initialLimit)
        val notification = buildForegroundNotification(initialCount, initialMood)
        val skipForeground = intent?.getBooleanExtra(EXTRA_SKIP_FOREGROUND, false) == true

        // Promote to foreground BEFORE any early stopSelf() so startForegroundService() calls
        // never crash with ForegroundServiceDidNotStartInTimeException.
        if (!promoteForegroundIfNeeded(notification, skipForeground)) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (floatingBubbleController.accessibilityWindowManager == null && !Settings.canDrawOverlays(this)) {
            Log.w(TAG, "Neither Accessibility overlay nor SYSTEM_ALERT_WINDOW available; stopping bubble service")
            stopSelf()
            return START_NOT_STICKY
        }

        latestTodayCount = initialCount
        latestMood = initialMood
        registerDateTickReceiver()

        _isRunning.value = true
        val initialProgress = initialCount.toFloat() / initialLimit.toFloat()
        if (rootView == null) {
            attachBubbleView(initialCount, initialMood, initialProgress)
            observeLiveStats()
        } else {
            updatePillAppearance(initialCount, initialMood, initialProgress)
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        _isRunning.value = false
        _isExpanded.value = false
        unregisterDateTickReceiver()
        releaseMediaPauseIfHeld(resumePlayback = false)
        stopGifPlayback()
        autoCollapseJob?.cancel()
        milestoneJob?.cancel()
        detachBubbleView()
        runCatching {
            getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteForegroundIfNeeded(notification: Notification, skipForeground: Boolean): Boolean {
        if (skipForeground) {
            postNotificationIfAllowed(notification)
            return true
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                if (floatingBubbleController.accessibilityWindowManager != null) {
                    Log.w(TAG, "Foreground promotion deferred by Android; continuing with Accessibility overlay")
                    postNotificationIfAllowed(notification)
                    true
                } else {
                    Log.w(TAG, "Foreground promotion deferred by Android")
                    false
                }
            } else {
                throw e
            }
        }
    }

    private fun registerDateTickReceiver() {
        if (dateTickReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                reelsRepository.refreshCurrentDate()
            }
        }
        dateTickReceiver = receiver
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_TICK)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun unregisterDateTickReceiver() {
        dateTickReceiver?.let { runCatching { unregisterReceiver(it) } }
        dateTickReceiver = null
    }

    private fun observeLiveStats() {
        serviceScope.launch {
            var initialized = false
            var lastDate = reelsRepository.currentDate.value
            combine(
                reelsRepository.observeTodayTotalCount(),
                reelsRepository.observeTodayDailySplits(),
                blockingRepository.observeConfig(),
                reelsRepository.currentDate
            ) { todayCount, splits, blockConfig, currentDate ->
                val watchMin = (splits.sumOf { it.viewDurationMs } / 60_000L).toInt()
                TupleStats(todayCount, watchMin, blockConfig, currentDate)
            }.collect { (todayCount, watchMin, blockConfig, currentDate) ->
                val rolledOver = initialized && currentDate != lastDate
                val countChanged = initialized && !rolledOver && todayCount != latestTodayCount
                lastDate = currentDate
                initialized = true
                latestTodayCount = todayCount
                latestTodayWatchMinutes = watchMin

                val limitRef = if (blockConfig.isBlockEnabled) {
                    blockConfig.reelsAllowedCount.coerceAtLeast(1)
                } else {
                    appPreferences.dailyLimitGoal
                }
                val mood = MascotMood.resolve(todayCount, limitRef)
                latestMood = mood
                val progress = todayCount.toFloat() / limitRef.coerceAtLeast(1).toFloat()
                updatePillAppearance(todayCount, mood, progress)

                postNotificationIfAllowed(buildForegroundNotification(todayCount, mood))

                if (countChanged) {
                    maybeLaunchMilestone(todayCount, watchMin, mood)
                }
            }
        }
    }

    private data class TupleStats(
        val todayCount: Int,
        val watchMinutes: Int,
        val blockConfig: com.evertrail.doomscroll.core.data.db.entity.UserBlockingConfigEntity,
        val currentDate: String
    )

    private fun maybeLaunchMilestone(todayCount: Int, watchMinutes: Int, mood: MascotMood) {
        serviceScope.launch {
            milestoneMutex.withLock {
                if (expandedMode != ExpandedMode.NONE || milestoneJob?.isActive == true) {
                    return@withLock
                }
                val trigger = milestoneEvaluator.peekPendingTrigger(todayCount)
                if (trigger is MilestoneTrigger.None) return@withLock

                milestoneJob = serviceScope.launch {
                    when (trigger) {
                        is MilestoneTrigger.ShowRoastGif -> {
                            runPreloadedRoastMilestone(trigger.milestone, todayCount, mood)
                        }
                        is MilestoneTrigger.ShowNightReceipt -> {
                            runNightReceiptMilestone(trigger.milestone, todayCount, watchMinutes, mood)
                        }
                        MilestoneTrigger.None -> Unit
                    }
                }
            }
        }
    }

    private suspend fun runPreloadedRoastMilestone(
        milestone: Int,
        todayCount: Int,
        mood: MascotMood
    ) {
        // 1. Peek without incrementing shown count (mirrors sj.x.b)
        val pick = roastMemeSelector.peekNext(todayCount)

        // 2. Preload & decode with 4000ms timeout while pill remains compact (mirrors ReelsCounterFloatingService.m)
        val strictDrawable = withTimeoutOrNull(GIF_PRELOAD_TIMEOUT_MS) {
            roastMemeMediaCache.loadMemeDrawableStrict(pick.meme)
        }

        // Guard against user opening manual menu while preloading before committing peeked count
        if (expandedMode != ExpandedMode.NONE) return

        val finalDrawable = if (strictDrawable != null) {
            // Commit shown count ONLY after real WebP decoded cleanly and card will display
            roastMemeSelector.commitPeeked()
            strictDrawable
        } else {
            Log.w(TAG, "Roast GIF not loaded in ${GIF_PRELOAD_TIMEOUT_MS}ms: ${pick.meme.id}")
            roastMemeMediaCache.loadFallbackDrawable(mood)
        }

        // 3. Persist daily milestone & pause underlying Reel/Short (mirrors ReelsCounterFloatingService.q)
        milestoneEvaluator.markCelebrated(milestone = milestone, isNightReceipt = false)
        pauseUnderlyingMediaForPopover()

        // 4. Expand focused milestone roast card (no Hide 15m sabotage, no meme-cycle tap loop)
        showMilestoneRoastCard(
            caption = pick.formattedCaption,
            drawable = finalDrawable,
            milestone = milestone
        )
    }

    private suspend fun runNightReceiptMilestone(
        milestone: Int,
        todayCount: Int,
        watchMinutes: Int,
        mood: MascotMood
    ) {
        val effectiveMinutes = watchMinutes.coerceAtLeast(((todayCount * 22) / 60).coerceAtLeast(1))
        val daysPerYear = RoastMilestoneEvaluator.projectedDaysPerYear(effectiveMinutes)
        val fallbackAnim = roastMemeMediaCache.loadFallbackDrawable(mood)

        if (expandedMode != ExpandedMode.NONE) return

        milestoneEvaluator.markCelebrated(milestone = milestone, isNightReceipt = true)
        pauseUnderlyingMediaForPopover()

        showNightReceiptCard(
            todayCount = todayCount,
            watchMinutes = effectiveMinutes,
            daysPerYear = daysPerYear,
            drawable = fallbackAnim
        )
    }

    private suspend fun pauseUnderlyingMediaForPopover() {
        if (ReelsAccessibilityService.isConnected.value) {
            // Mirrors BrainPal's ReelsCounterFloatingService.q(): dispatch center-tap pause via
            // AccessibilityService and await completion BEFORE expanding the floating popover.
            // Does NOT steal AudioFocus (which cuts audio while video keeps looping).
            mediaPausedByPopover = accessibilityActionBus.requestPauseMedia(timeoutMs = 800L)
        } else {
            // Backup mode has no Accessibility collector: avoid an 800ms timeout stall and
            // pause playback cleanly via AudioFocus while the roast card is open.
            mediaSilencer.silenceAndHoldFocus(this)
            mediaPausedByFocus = true
        }
    }

    private fun releaseMediaPauseIfHeld(resumePlayback: Boolean) {
        if (mediaPausedByPopover) {
            mediaPausedByPopover = false
            if (resumePlayback) {
                accessibilityActionBus.emit(AccessibilityAction.PLAY_MEDIA)
            }
        }
        if (mediaPausedByFocus) {
            mediaPausedByFocus = false
            mediaSilencer.releaseFocus(this)
        }
    }

    private fun updatePillAppearance(count: Int, mood: MascotMood, progress: Float) {
        val density = resources.displayMetrics.density
        val accentArgb = MascotNotificationHelper.accentArgb(mood)
        countTextView?.text = count.toString()
        mascotAvatarView?.bind(mood, progress)
        pillContainer?.background = GradientDrawable().apply {
            setColor(Color.argb(238, 13, 16, 22))
            cornerRadius = 999f
            setStroke(
                (1.2f * density).toInt().coerceAtLeast(1),
                Color.argb(120, Color.red(accentArgb), Color.green(accentArgb), Color.blue(accentArgb))
            )
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachBubbleView(initialCount: Int, initialMood: MascotMood, initialProgress: Float) {
        val a11yWm = floatingBubbleController.accessibilityWindowManager
        val wm = a11yWm ?: (getSystemService(WINDOW_SERVICE) as WindowManager)
        val overlayWindowType = if (a11yWm != null) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }
        windowManager = wm

        val density = resources.displayMetrics.density
        val dp = { value: Int -> (value * density).toInt() }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }

        // Compact obsidian pill: [Reactive Mascot Avatar w/ Quota Progress Ring] [27]
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(5), dp(14), dp(5))
            elevation = 10f * density
        }
        pillContainer = pill

        val mascotAvatar = MascotProgressAvatarView(this).apply {
            bind(initialMood, initialProgress)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                marginEnd = dp(8)
            }
        }
        mascotAvatarView = mascotAvatar
        pill.addView(mascotAvatar)

        val countTv = TextView(this).apply {
            text = initialCount.toString()
            setTextColor(Color.parseColor("#F5F7FA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
        }
        countTextView = countTv
        pill.addView(countTv)
        root.addView(pill)

        // Expanded Card Header: [MILESTONE / NIGHT RECEIPT badge]   [✕]
        val badgeTv = TextView(this).apply {
            setTextColor(Color.parseColor("#2EE59D"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        badgeTextView = badgeTv

        val closeBtn = TextView(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#8F98A8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(8), dp(2), dp(2), dp(2))
            setOnClickListener { collapsePopover(resumePlayback = true) }
        }
        closeButtonView = closeBtn

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
            addView(badgeTv)
            addView(closeBtn)
        }
        headerRow = header

        // Animated Roast WebP view (visible in MILESTONE_ROAST & NIGHT_RECEIPT, hidden in MANUAL_MENU)
        val screenWidth = resources.displayMetrics.widthPixels
        val memeWidthPx = minOf(dp(264), (screenWidth - dp(48)).coerceAtLeast(dp(220)))
        val gifRadius = 16f * density
        val gifView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            setBackgroundColor(Color.parseColor("#0A0D12"))
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, gifRadius)
                }
            }
            layoutParams = LinearLayout.LayoutParams(memeWidthPx, dp(212)).apply {
                bottomMargin = dp(10)
            }
        }
        roastGifView = gifView

        val roastTv = TextView(this).apply {
            setTextColor(Color.parseColor("#F5F7FA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            maxWidth = memeWidthPx
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(6))
        }
        roastTextView = roastTv

        val subtextTv = TextView(this).apply {
            setTextColor(Color.parseColor("#A7B0C0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            maxWidth = memeWidthPx
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, 0, 0, dp(10))
        }
        receiptSubtextView = subtextTv

        val exitBtn = TextView(this).apply {
            text = "Exit App"
            setTextColor(Color.parseColor("#060709"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F5F7FA"))
                cornerRadius = 999f
            }
            setPadding(dp(18), dp(10), dp(18), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
            }
            setOnClickListener {
                releaseMediaPauseIfHeld(resumePlayback = false)
                TargetExitHelper.exitToHome(
                    context = this@ReelsCounterFloatingService,
                    accessibilityActionBus = accessibilityActionBus,
                    mediaSilencer = mediaSilencer,
                    fromForegroundActivity = false
                )
                stopSelf()
            }
        }
        exitButtonView = exitBtn

        // Hide 15m is ONLY shown in MANUAL_MENU (never shown during a milestone roast)
        val hideLink = TextView(this).apply {
            text = "Hide ${BlockingDefaults.BUBBLE_HIDE_COOLDOWN_MINUTES}m"
            setTextColor(Color.parseColor("#8F98A8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(2))
            setOnClickListener {
                releaseMediaPauseIfHeld(resumePlayback = false)
                floatingBubbleController.dismissForCooldown(this@ReelsCounterFloatingService)
            }
        }
        hideLinkView = hideLink

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(Color.argb(246, 13, 16, 22))
                cornerRadius = 22f * density
                setStroke(dp(1).coerceAtLeast(1), Color.argb(46, 255, 255, 255))
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
            addView(header)
            addView(gifView)
            addView(roastTv)
            addView(subtextTv)
            addView(exitBtn)
            addView(hideLink)
        }
        expandedPanel = panel
        root.addView(panel)

        updatePillAppearance(initialCount, initialMood, initialProgress)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenWidth - dp(96)).coerceAtLeast(dp(12))
            y = dp(180)
        }
        layoutParams = params

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        val touchSlop = dp(10)

        pill.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        moved = true
                    }
                    params.x = initialX + dx
                    params.y = initialY + dy
                    runCatching { wm.updateViewLayout(root, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        if (expandedMode != ExpandedMode.NONE) {
                            collapsePopover(resumePlayback = true)
                        } else {
                            openManualUtilityMenu()
                        }
                    } else {
                        snapToHorizontalEdge(wm, root, params)
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            wm.addView(root, params)
            rootView = root
        }.onFailure { err ->
            Log.e(TAG, "Failed to attach floating bubble", err)
            stopSelf()
        }
    }

    private fun showMilestoneRoastCard(
        caption: String,
        drawable: Drawable?,
        milestone: Int
    ) {
        expandedMode = ExpandedMode.MILESTONE_ROAST
        autoCollapseJob?.cancel()

        headerRow?.visibility = View.VISIBLE
        badgeTextView?.text = "$milestone REELS"
        badgeTextView?.setTextColor(Color.parseColor("#FFB020"))
        roastGifView?.visibility = View.VISIBLE
        roastTextView?.visibility = View.VISIBLE
        roastTextView?.text = caption
        receiptSubtextView?.visibility = View.GONE
        exitButtonView?.text = "Exit App"
        hideLinkView?.visibility = View.GONE

        expandedPanel?.visibility = View.VISIBLE
        bindGifDrawable(drawable)
        refreshOverlayLayout()

        scheduleAutoCollapse(MILESTONE_AUTO_COLLAPSE_MS)
    }

    private fun showNightReceiptCard(
        todayCount: Int,
        watchMinutes: Int,
        daysPerYear: Double,
        drawable: Drawable?
    ) {
        expandedMode = ExpandedMode.NIGHT_RECEIPT
        autoCollapseJob?.cancel()

        headerRow?.visibility = View.VISIBLE
        badgeTextView?.text = "TONIGHT'S RECEIPT"
        badgeTextView?.setTextColor(Color.parseColor("#FF4D6D"))
        roastGifView?.visibility = if (drawable != null) View.VISIBLE else View.GONE
        roastTextView?.visibility = View.VISIBLE
        roastTextView?.text = "${watchMinutes}m lost · $todayCount reels today"
        receiptSubtextView?.visibility = View.VISIBLE
        receiptSubtextView?.text = String.format(
            Locale.US,
            "At this pace: %.1f days/year gone.",
            daysPerYear
        )
        exitButtonView?.text = "Close App & Rest"
        hideLinkView?.visibility = View.GONE

        expandedPanel?.visibility = View.VISIBLE
        bindGifDrawable(drawable)
        refreshOverlayLayout()

        scheduleAutoCollapse(RECEIPT_AUTO_COLLAPSE_MS)
    }

    private fun openManualUtilityMenu() {
        expandedMode = ExpandedMode.MANUAL_MENU
        autoCollapseJob?.cancel()
        stopGifPlayback()

        headerRow?.visibility = View.VISIBLE
        badgeTextView?.text = "$latestTodayCount REELS TODAY"
        badgeTextView?.setTextColor(Color.parseColor("#2EE59D"))
        roastGifView?.visibility = View.GONE
        roastTextView?.visibility = View.GONE
        receiptSubtextView?.visibility = View.GONE
        exitButtonView?.text = "Exit App"
        hideLinkView?.visibility = View.VISIBLE

        expandedPanel?.visibility = View.VISIBLE
        refreshOverlayLayout()

        scheduleAutoCollapse(MANUAL_MENU_AUTO_COLLAPSE_MS)
    }

    private fun scheduleAutoCollapse(durationMs: Long) {
        autoCollapseJob?.cancel()
        autoCollapseJob = serviceScope.launch {
            delay(durationMs)
            collapsePopover(resumePlayback = true)
        }
    }

    private fun collapsePopover(resumePlayback: Boolean) {
        val wasMilestone = expandedMode == ExpandedMode.MILESTONE_ROAST ||
            expandedMode == ExpandedMode.NIGHT_RECEIPT
        expandedMode = ExpandedMode.NONE
        autoCollapseJob?.cancel()
        stopGifPlayback()
        expandedPanel?.visibility = View.GONE
        refreshOverlayLayout()
        if (wasMilestone) {
            releaseMediaPauseIfHeld(resumePlayback = resumePlayback)
        }
    }

    private fun refreshOverlayLayout() {
        val view = rootView ?: return
        val wm = windowManager ?: return
        val params = layoutParams ?: return
        if (expandedMode != ExpandedMode.NONE) {
            val density = resources.displayMetrics.density
            val screenWidth = resources.displayMetrics.widthPixels
            val margin = (12 * density).toInt()
            val expectedCardWidth = minOf((288 * density).toInt(), screenWidth - margin * 2)
            val maxX = (screenWidth - expectedCardWidth - margin).coerceAtLeast(margin)
            if (params.x > maxX) {
                params.x = maxX
            } else if (params.x < margin) {
                params.x = margin
            }
        }
        view.requestLayout()
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun bindGifDrawable(drawable: Drawable?) {
        stopGifPlayback()
        val gifView = roastGifView ?: return
        if (drawable == null) return

        // Dynamically match GIF aspect ratio within generous bounds so tall/wide memes never crop
        val density = resources.displayMetrics.density
        val iw = drawable.intrinsicWidth
        val ih = drawable.intrinsicHeight
        val lp = gifView.layoutParams
        if (iw > 0 && ih > 0 && lp != null && lp.width > 0) {
            val naturalHeight = (lp.width.toFloat() * ih.toFloat() / iw.toFloat()).toInt()
            val minH = (172 * density).toInt()
            val maxH = (268 * density).toInt()
            val targetH = naturalHeight.coerceIn(minH, maxH)
            if (lp.height != targetH) {
                lp.height = targetH
                gifView.layoutParams = lp
            }
        }

        gifView.setImageDrawable(drawable)
        val anim = drawable as? AnimatedImageDrawable
        activeAnimatedDrawable = anim
        if (anim != null) {
            anim.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
            gifView.post {
                if (expandedMode != ExpandedMode.NONE && activeAnimatedDrawable === anim) {
                    anim.start()
                    gifView.invalidate()
                }
            }
        }
    }

    private fun stopGifPlayback() {
        activeAnimatedDrawable?.stop()
        activeAnimatedDrawable = null
    }

    private fun snapToHorizontalEdge(
        wm: WindowManager,
        view: View,
        params: WindowManager.LayoutParams
    ) {
        val screenWidth = resources.displayMetrics.widthPixels
        val margin = (10 * resources.displayMetrics.density).toInt()
        val center = params.x + view.width / 2
        params.x = if (center < screenWidth / 2) {
            margin
        } else {
            (screenWidth - view.width - margin).coerceAtLeast(margin)
        }
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun detachBubbleView() {
        val view = rootView
        val wm = windowManager
        if (view != null && wm != null) {
            runCatching { wm.removeView(view) }
        }
        rootView = null
        pillContainer = null
        mascotAvatarView = null
        countTextView = null
        expandedPanel = null
        headerRow = null
        badgeTextView = null
        closeButtonView = null
        roastGifView = null
        roastTextView = null
        receiptSubtextView = null
        exitButtonView = null
        hideLinkView = null
        layoutParams = null
    }

    private fun postNotificationIfAllowed(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun buildForegroundNotification(count: Int, mood: MascotMood): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = when (mood) {
            MascotMood.FRESH -> "Shield active · $count reels today"
            MascotMood.JUDGING -> "$count reels. Easy on the thumb."
            MascotMood.MELTING -> "$count reels. Close the app."
        }
        return NotificationCompat.Builder(this, DoomScrollApplication.CHANNEL_FOREGROUND)
            .setContentTitle(title)
            .setContentText("Tap to open DoomScroll or lock feeds")
            .setSmallIcon(R.drawable.ic_stat_mascot)
            .setLargeIcon(MascotNotificationHelper.largeIconForMood(this, mood))
            .setColor(MascotNotificationHelper.accentArgb(mood))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pendingIntent)
            .addAction(
                R.drawable.ic_stat_mascot,
                "Lock Now (15m)",
                MascotNotificationHelper.lockNowPendingIntent(this, 15L)
            )
            .build()
    }

    companion object {
        private const val TAG = "ReelsBubbleService"
        private const val NOTIFICATION_ID = NotificationIds.FLOATING_BUBBLE_FGS
        private const val GIF_PRELOAD_TIMEOUT_MS = 4_000L
        private const val MILESTONE_AUTO_COLLAPSE_MS = 9_000L
        private const val RECEIPT_AUTO_COLLAPSE_MS = 11_000L
        private const val MANUAL_MENU_AUTO_COLLAPSE_MS = 6_000L
        const val EXTRA_INITIAL_COUNT = "extra_initial_count"
        const val EXTRA_SKIP_FOREGROUND = "extra_skip_foreground"
        const val ACTION_STOP = "com.evertrail.doomscroll.bubble.STOP"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _isExpanded = MutableStateFlow(false)
        val isExpanded: StateFlow<Boolean> = _isExpanded.asStateFlow()
    }
}
