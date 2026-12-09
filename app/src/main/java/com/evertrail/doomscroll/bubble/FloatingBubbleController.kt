package com.evertrail.doomscroll.bubble

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.evertrail.doomscroll.core.config.BlockingDefaults
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates showing/hiding the floating reel counter bubble when inside supported apps.
 * Uses AccessibilityService's WindowManager (TYPE_ACCESSIBILITY_OVERLAY) when connected —
 * higher Z-order above PiP and works even without SYSTEM_ALERT_WINDOW — falling back to
 * TYPE_APPLICATION_OVERLAY otherwise.
 */
@Singleton
class FloatingBubbleController @Inject constructor(
    private val appPreferences: AppPreferences
) {
    @Volatile
    var accessibilityWindowManager: WindowManager? = null

    fun canShowNow(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!appPreferences.floatingBubbleEnabled) return false
        if (nowMs < appPreferences.counterHiddenUntilMs) return false
        return accessibilityWindowManager != null || Settings.canDrawOverlays(context)
    }

    fun showIfEligible(
        context: Context,
        initialCount: Int? = null,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!canShowNow(context, nowMs)) return false
        if (ReelsCounterFloatingService.isRunning.value) return true

        val intent = Intent(context, ReelsCounterFloatingService::class.java).apply {
            if (initialCount != null) {
                putExtra(ReelsCounterFloatingService.EXTRA_INITIAL_COUNT, initialCount)
            }
        }
        val fgsStarted = runCatching {
            ContextCompat.startForegroundService(context, intent)
            true
        }.onFailure { err ->
            Log.w(TAG, "Failed to start floating bubble foreground service: ${err.message}")
        }.getOrDefault(false)
        if (fgsStarted) return true

        if (accessibilityWindowManager != null) {
            val fallbackIntent = Intent(intent).putExtra(
                ReelsCounterFloatingService.EXTRA_SKIP_FOREGROUND,
                true
            )
            return runCatching {
                context.startService(fallbackIntent)
                true
            }.onFailure { err ->
                Log.w(TAG, "Failed to start floating bubble fallback service: ${err.message}")
            }.getOrDefault(false)
        }
        return false
    }

    fun hide(context: Context) {
        if (!ReelsCounterFloatingService.isRunning.value) return
        runCatching {
            context.stopService(Intent(context, ReelsCounterFloatingService::class.java))
        }
    }

    fun dismissForCooldown(
        context: Context,
        cooldownMs: Long = DEFAULT_HIDE_COOLDOWN_MS,
        nowMs: Long = System.currentTimeMillis()
    ) {
        appPreferences.counterHiddenUntilMs = nowMs + cooldownMs
        hide(context)
    }

    fun clearHideCooldown() {
        appPreferences.counterHiddenUntilMs = 0L
    }

    companion object {
        private const val TAG = "FloatingBubbleCtrl"
        const val DEFAULT_HIDE_COOLDOWN_MS = BlockingDefaults.BUBBLE_HIDE_COOLDOWN_MS
    }
}
