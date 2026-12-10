package com.evertrail.doomscroll.counter.fallback

import android.content.Context
import android.content.Intent
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.core.permission.PermissionChecker
import com.evertrail.doomscroll.core.worker.PermissionHealthWorker
import com.evertrail.doomscroll.counter.ReelsAccessibilityService
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates automatic handoff between Accessibility tier and Fallback tier.
 * FallbackReelsCounterService runs ONLY when Accessibility is disconnected, fallback is enabled,
 * and UsageStats permission is granted.
 */
@Singleton
class FallbackTierController @Inject constructor(
    private val appPreferences: AppPreferences,
    private val permissionChecker: PermissionChecker
) {
    fun shouldRunFallback(
        accessibilityConnected: Boolean = ReelsAccessibilityService.isConnected.value,
        elapsedRealtimeMs: Long = SystemClock.elapsedRealtime(),
        processStartElapsedMs: Long = Process.getStartElapsedRealtime()
    ): Boolean {
        if (accessibilityConnected) return false
        if (!appPreferences.fallbackCounterEnabled) return false
        if (!permissionChecker.isUsageStatsGranted()) return false
        if (isWithinAccessibilityBindGrace(elapsedRealtimeMs, processStartElapsedMs)) {
            return false
        }
        return true
    }

    fun isWithinAccessibilityBindGrace(
        elapsedRealtimeMs: Long = SystemClock.elapsedRealtime(),
        processStartElapsedMs: Long = Process.getStartElapsedRealtime()
    ): Boolean {
        if (!permissionChecker.isAccessibilityServiceEnabled()) return false
        val uptimeMs = elapsedRealtimeMs - processStartElapsedMs
        return uptimeMs in 0L until ACCESSIBILITY_BIND_GRACE_MS
    }

    fun syncTierState(
        context: Context,
        accessibilityConnected: Boolean = ReelsAccessibilityService.isConnected.value,
        scheduleHealthCheckOnFailure: Boolean = true
    ): Boolean {
        return if (shouldRunFallback(accessibilityConnected)) {
            startFallback(context, scheduleHealthCheckOnFailure)
        } else {
            stopFallback(context)
            false
        }
    }

    fun startFallback(
        context: Context,
        scheduleHealthCheckOnFailure: Boolean = true
    ): Boolean {
        if (FallbackReelsCounterService.isRunning.value) return true
        val intent = Intent(context, FallbackReelsCounterService::class.java).apply {
            putExtra(
                FallbackReelsCounterService.EXTRA_TRIGGER_HEALTH_CHECK_ON_DEFER,
                scheduleHealthCheckOnFailure
            )
        }
        val started = runCatching {
            ContextCompat.startForegroundService(context, intent)
            true
        }.onFailure { err ->
            Log.w(TAG, "Unable to start fallback counter service: ${err.message}")
        }.getOrDefault(false)

        if (!started && scheduleHealthCheckOnFailure) {
            runCatching { PermissionHealthWorker.triggerImmediateCheck(context) }
        }
        return started
    }

    fun stopFallback(context: Context) {
        runCatching {
            context.stopService(Intent(context, FallbackReelsCounterService::class.java))
        }
    }

    companion object {
        private const val TAG = "FallbackTierCtrl"
        const val ACCESSIBILITY_BIND_GRACE_MS = 6_000L
    }
}
