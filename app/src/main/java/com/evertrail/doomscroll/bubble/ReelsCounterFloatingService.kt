package com.evertrail.doomscroll.bubble

import android.annotation.SuppressLint
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.evertrail.doomscroll.DoomScrollApplication
import com.evertrail.doomscroll.MainActivity
import com.evertrail.doomscroll.R
import com.evertrail.doomscroll.core.config.BlockingDefaults
import com.evertrail.doomscroll.core.config.NotificationIds
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.core.data.repository.BlockingRepository
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import com.evertrail.doomscroll.core.notification.MascotNotificationHelper
import com.evertrail.doomscroll.counter.AccessibilityAction
import com.evertrail.doomscroll.counter.AccessibilityActionBus
import com.evertrail.doomscroll.meme.RoastMemeSelector
import com.evertrail.doomscroll.ui.components.MascotMood
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.abs

/**
 * Draggable on-screen Obsidian Mascot Counter Pill displayed while watching short-form reels.
 * Compact pill shows the live mood-reactive mascot face + bold tabular count; tapping opens
 * a sharp roast popover with a high-contrast Exit App CTA and quiet Hide 15m link.
 */
@AndroidEntryPoint
class ReelsCounterFloatingService : Service() {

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

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var windowManager: WindowManager? = null
    private var rootView: LinearLayout? = null
    private var pillContainer: LinearLayout? = null
    private var mascotAvatarView: MascotProgressAvatarView? = null
    private var countTextView: TextView? = null
    private var expandedPanel: LinearLayout? = null
    private var roastTextView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isExpanded = false
    private var latestTodayCount = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "Overlay permission missing; stopping bubble service")
            stopSelf()
            return START_NOT_STICKY
        }

        val initialCount = (intent?.getIntExtra(EXTRA_INITIAL_COUNT, -1) ?: -1).coerceAtLeast(0)
        latestTodayCount = initialCount
        val initialMood = MascotMood.resolve(initialCount, appPreferences.dailyLimitGoal)
        val notification = buildForegroundNotification(initialCount, initialMood)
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
                Log.w(TAG, "Foreground promotion deferred by Android")
                stopSelf()
                return START_NOT_STICKY
            }
            throw e
        }

        _isRunning.value = true
        val initialLimit = appPreferences.dailyLimitGoal.coerceAtLeast(1)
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
        detachBubbleView()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun observeLiveStats() {
        serviceScope.launch {
            combine(
                reelsRepository.observeTotalCountForDate(),
                blockingRepository.observeConfig()
            ) { todayCount, blockConfig ->
                Pair(todayCount, blockConfig)
            }.collect { (todayCount, blockConfig) ->
                latestTodayCount = todayCount
                val limitRef = if (blockConfig.isBlockEnabled) {
                    blockConfig.reelsAllowedCount.coerceAtLeast(1)
                } else {
                    appPreferences.dailyLimitGoal
                }
                val mood = MascotMood.resolve(todayCount, limitRef)
                val progress = todayCount.toFloat() / limitRef.coerceAtLeast(1).toFloat()
                updatePillAppearance(todayCount, mood, progress)
                roastTextView?.text = roastMemeSelector.peekNext(todayCount).formattedCaption
                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(NOTIFICATION_ID, buildForegroundNotification(todayCount, mood))
            }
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
            setStroke((1.2f * density).toInt().coerceAtLeast(1), Color.argb(120, Color.red(accentArgb), Color.green(accentArgb), Color.blue(accentArgb)))
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachBubbleView(initialCount: Int, initialMood: MascotMood, initialProgress: Float) {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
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

        // Expanded obsidian glass popover: sharp roast + high-contrast white Exit App pill + quiet Hide 15m
        val roastTv = TextView(this).apply {
            text = roastMemeSelector.peekNext(initialCount).formattedCaption
            setTextColor(Color.parseColor("#F5F7FA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            maxWidth = dp(200)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(10))
        }
        roastTextView = roastTv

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
            )
            setOnClickListener {
                accessibilityActionBus.emit(AccessibilityAction.PERFORM_BACK)
                stopSelf()
            }
        }

        val hideLink = TextView(this).apply {
            text = "Hide ${BlockingDefaults.BUBBLE_HIDE_COOLDOWN_MINUTES}m"
            setTextColor(Color.parseColor("#8F98A8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(2))
            setOnClickListener {
                floatingBubbleController.dismissForCooldown(this@ReelsCounterFloatingService)
            }
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(Color.argb(242, 13, 16, 22))
                cornerRadius = 20f * density
                setStroke(dp(1).coerceAtLeast(1), Color.argb(42, 255, 255, 255))
            }
            setPadding(dp(16), dp(14), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
            addView(roastTv)
            addView(exitBtn)
            addView(hideLink)
        }
        expandedPanel = panel
        root.addView(panel)

        updatePillAppearance(initialCount, initialMood, initialProgress)

        val screenWidth = resources.displayMetrics.widthPixels
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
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
                        toggleExpanded()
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

    private fun toggleExpanded() {
        isExpanded = !isExpanded
        if (isExpanded) {
            roastTextView?.text = roastMemeSelector.consumeNext(latestTodayCount).formattedCaption
        }
        expandedPanel?.visibility = if (isExpanded) View.VISIBLE else View.GONE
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
        roastTextView = null
        layoutParams = null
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
        const val EXTRA_INITIAL_COUNT = "extra_initial_count"
        const val ACTION_STOP = "com.evertrail.doomscroll.bubble.STOP"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    }
}
