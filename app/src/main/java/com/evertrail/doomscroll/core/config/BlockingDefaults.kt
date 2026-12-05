package com.evertrail.doomscroll.core.config

/**
 * Local defaults mirroring the original rc_defaults.xml blocking constraints.
 */
object BlockingDefaults {
    const val MIN_ALLOWED_REELS = 1
    const val MAX_ALLOWED_REELS = 50
    const val DEFAULT_ALLOWED_REELS = 20

    const val MIN_WINDOW_MINUTES = 5L
    const val MAX_WINDOW_MINUTES = 240L
    const val DEFAULT_WINDOW_MINUTES = 30L

    const val MIN_COOLDOWN_MINUTES = 30L
    const val MAX_COOLDOWN_MINUTES = 300L
    const val DEFAULT_COOLDOWN_MINUTES = 120L

    const val MIN_DWELL_MS = 750L
    const val FIVE_REELS_WARNING_THRESHOLD = 5

    val DEFAULT_UNLOCK_CHALLENGES = listOf(
        "thumb_detox",
        "nfc",
        "forehead_scan",
        "phone_jail",
        "walk_steps",
        "jump_count",
        "scroll"
    )
}
