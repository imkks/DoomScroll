package com.evertrail.doomscroll.core.config

/**
 * Single source of truth for local blocking, overlay, bubble, and engagement defaults.
 * Mirrors rc_defaults.xml without requiring Firebase Remote Config.
 */
object BlockingDefaults {
    const val MIN_ALLOWED_REELS = 1
    const val MAX_ALLOWED_REELS = 50
    const val DEFAULT_ALLOWED_REELS = 20

    const val MIN_WINDOW_MINUTES = 5L
    const val MAX_WINDOW_MINUTES = 240L
    const val DEFAULT_WINDOW_MINUTES = 30L
    const val DEFAULT_WINDOW_MS = DEFAULT_WINDOW_MINUTES * 60_000L

    const val MIN_COOLDOWN_MINUTES = 15L
    const val MAX_COOLDOWN_MINUTES = 300L
    const val DEFAULT_COOLDOWN_MINUTES = 120L
    const val DEFAULT_COOLDOWN_MS = DEFAULT_COOLDOWN_MINUTES * 60_000L

    const val MIN_DAILY_GOAL = 5
    const val MAX_DAILY_GOAL = 500
    const val DEFAULT_DAILY_GOAL = 50

    const val MIN_DWELL_MS = 750L
    const val FIVE_REELS_WARNING_THRESHOLD = 5

    const val OVERLAY_LAUNCH_DEBOUNCE_MS = 1_500L
    const val BLOCK_TEMP_PAUSE_MINUTES = 5L
    const val BLOCK_TEMP_PAUSE_MS = BLOCK_TEMP_PAUSE_MINUTES * 60_000L
    const val D1_LOCK_PAUSE_MINUTES = 10L
    const val D1_LOCK_PAUSE_MS = D1_LOCK_PAUSE_MINUTES * 60_000L
    const val BUBBLE_HIDE_COOLDOWN_MINUTES = 30L
    const val BUBBLE_HIDE_COOLDOWN_MS = BUBBLE_HIDE_COOLDOWN_MINUTES * 60_000L
    const val REEL_RECALL_SESSION_THRESHOLD = 12
}

/**
 * Centralized notification IDs to prevent collisions across services, receivers, and workers.
 */
object NotificationIds {
    const val D1_LOCK_STATUS = 7360
    const val PACE_NUDGE = 7401
    const val PERMISSION_HEALTH = 9006
    const val FLOATING_BUBBLE_FGS = 9910
    const val FALLBACK_COUNTER_FGS = 9912
    const val BLOCK_FALLBACK_ALERT = 9914
    const val D1_LOCK_FALLBACK_ALERT = 9915
}

object LegalLinks {
    const val PRIVACY_POLICY_URL =
        "https://kharcha-evertraillabs.notion.site/Privacy-Policy-for-DoomScroll-42ef1fc5d33580ad9461f952a180d807"
}
