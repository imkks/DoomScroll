package com.evertrail.doomscroll.blocking

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.evertrail.doomscroll.core.config.BlockingDefaults
import com.evertrail.doomscroll.counter.AccessibilityAction
import com.evertrail.doomscroll.counter.AccessibilityActionBus
import com.evertrail.doomscroll.counter.ReelsAccessibilityService

/**
 * Shared debouncing and visibility state for lock/block overlay Activities so relaunch
 * guards behave identically across quota locks and D1 schedule locks.
 */
class OverlayLaunchState(
    private val debounceMs: Long = BlockingDefaults.OVERLAY_LAUNCH_DEBOUNCE_MS
) {
    @Volatile
    var isVisible: Boolean = false

    @Volatile
    private var lastLaunchAttemptElapsedMs: Long = 0L

    fun markAttempt(nowElapsedMs: Long = SystemClock.elapsedRealtime()) {
        lastLaunchAttemptElapsedMs = nowElapsedMs
    }

    fun clearAttempt() {
        lastLaunchAttemptElapsedMs = 0L
    }

    fun isActiveOrRecentlyLaunched(
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Boolean {
        if (isVisible) return true
        val last = lastLaunchAttemptElapsedMs
        return last > 0L && (nowElapsedMs - last) < debounceMs
    }
}

/**
 * Shared exit helper that routes the user back to Android Home across both
 * Accessibility mode and Usage-Access fallback mode without finish()/PERFORM_BACK races.
 */
object TargetExitHelper {

    fun createHomeIntent(): Intent =
        Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /**
     * Leaves the active short-form video app to the Home screen.
     *
     * Launches Android's Home Intent directly from foreground Activities (or from a Service
     * overlay when Accessibility is disconnected), dispatches [AccessibilityAction.EXIT_TO_HOME]
     * when Accessibility is connected, and holds AudioFocus briefly so video/PiP cannot resume
     * mid-transition.
     */
    fun exitToHome(
        context: Context,
        accessibilityActionBus: AccessibilityActionBus,
        mediaSilencer: MediaSilencer? = null,
        fromForegroundActivity: Boolean = true
    ) {
        val appContext = context.applicationContext ?: context
        mediaSilencer?.silenceAndHoldFocus(appContext)
        val accessibilityConnected = ReelsAccessibilityService.isConnected.value
        if (accessibilityConnected) {
            accessibilityActionBus.emit(AccessibilityAction.EXIT_TO_HOME)
        }
        if (fromForegroundActivity || !accessibilityConnected) {
            runCatching {
                context.startActivity(createHomeIntent())
            }
        }
        mediaSilencer?.releaseFocusDelayed(appContext)
    }
}
