package com.evertrail.doomscroll.bubble

import android.annotation.SuppressLint
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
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
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.evertrail.doomscroll.DoomScrollApplication
import com.evertrail.doomscroll.MainActivity
import com.evertrail.doomscroll.R
import com.evertrail.doomscroll.core.config.BlockingDefaults
import com.evertrail.doomscroll.core.config.NotificationIds
import com.evertrail.doomscroll.core.data.repository.BlockingRepository
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import com.evertrail.doomscroll.counter.AccessibilityAction
import com.evertrail.doomscroll.counter.AccessibilityActionBus
import com.evertrail.doomscroll.meme.RoastMemeSelector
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
 * Draggable overlay bubble showing live today reel count while inside a tracked short-form app.
 * Mirrors com.brainrot.android.floating_bubble.ReelsCounterFloatingService (minimal functional UI).
 */
@AndroidEntryPoint
class ReelsCounterFloatingService : Service() {

    @Inject
    lateinit var reelsRepository: ReelsRepository

    @Inject
    lateinit var blockingRepository: BlockingRepository

    @Inject
    lateinit var floatingBubbleController: FloatingBubbleController

    @Inject
    lateinit var accessibilityActionBus: AccessibilityActionBus

    @Inject
    lateinit var roastMemeSelector: RoastMemeSelector

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var windowManager: WindowManager? = null
    private var rootView: LinearLayout? = null
    private var countTextView: TextView? = null
    private var expandedPanel: LinearLayout? = null
    private var detailTextView: TextView? = null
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

        val notification = buildForegroundNotification()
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
        val initialCount = intent?.getIntExtra(EXTRA_INITIAL_COUNT, -1) ?: -1
        if (rootView == null) {
            attachBubbleView(initialCount.coerceAtLeast(0))
            observeLiveStats()
        } else if (initialCount >= 0) {
            countTextView?.text = initialCount.toString()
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
                countTextView?.text = todayCount.toString()
                val limitText = if (blockConfig.isBlockEnabled) {
                    "Limit: ${blockConfig.reelsAllowedCount} reels"
                } else {
                    "Blocking OFF"
                }
                detailTextView?.text = "Today: $todayCount reels\n$limitText"
                roastTextView?.text = roastMemeSelector.peekNext(todayCount).formattedCaption
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachBubbleView(initialCount: Int) {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val density = resources.displayMetrics.density
        val padH = (14 * density).toInt()
        val padV = (8 * density).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.argb(230, 20, 20, 24))
                cornerRadius = 24 * density
                setStroke((1.5f * density).toInt(), Color.argb(160, 255, 255, 255))
            }
            setPadding(padH, padV, padH, padV)
        }

        val countTv = TextView(this).apply {
            text = initialCount.toString()
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
        }
        countTextView = countTv
        container.addView(countTv)

        val detailTv = TextView(this).apply {
            text = "Today: $initialCount reels"
            setTextColor(Color.LTGRAY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, (6 * density).toInt(), 0, (4 * density).toInt())
        }
        detailTextView = detailTv

        val roastTv = TextView(this).apply {
            text = roastMemeSelector.peekNext(initialCount).formattedCaption
            setTextColor(Color.rgb(255, 214, 102))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxWidth = (220 * density).toInt()
            setPadding(0, 0, 0, (6 * density).toInt())
        }
        roastTextView = roastTv

        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val leaveBtn = Button(this@ReelsCounterFloatingService).apply {
                text = "Leave"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setOnClickListener {
                    accessibilityActionBus.emit(AccessibilityAction.PERFORM_BACK)
                    stopSelf()
                }
            }
            val hideBtn = Button(this@ReelsCounterFloatingService).apply {
                text = "Hide ${BlockingDefaults.BUBBLE_HIDE_COOLDOWN_MINUTES}m"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setOnClickListener {
                    floatingBubbleController.dismissForCooldown(this@ReelsCounterFloatingService)
                }
            }
            addView(leaveBtn)
            addView(hideBtn)
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(detailTv)
            addView(roastTv)
            addView(actionsRow)
        }
        expandedPanel = panel
        container.addView(panel)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16 * density).toInt()
            y = (160 * density).toInt()
        }
        layoutParams = params

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        val touchSlop = (10 * density).toInt()

        container.setOnTouchListener { _, event ->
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
                    runCatching { wm.updateViewLayout(container, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        toggleExpanded()
                    } else {
                        snapToHorizontalEdge(wm, container, params)
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            wm.addView(container, params)
            rootView = container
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
        val margin = (12 * resources.displayMetrics.density).toInt()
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
        countTextView = null
        expandedPanel = null
        detailTextView = null
        roastTextView = null
        layoutParams = null
    }

    private fun buildForegroundNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, DoomScrollApplication.CHANNEL_FOREGROUND)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Reel counter bubble active")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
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
