package com.evertrail.doomscroll.blocking.challenge

/**
 * Mirrors nfc_unlock_challenge_options from rc_defaults.xml:
 * thumb_detox,nfc,forehead_scan,phone_jail,walk_steps,jump_count,scroll
 */
enum class UnlockChallenge(
    val key: String,
    val title: String,
    val instructions: String,
    val targetUnits: Int
) {
    NFC(
        key = "nfc",
        title = "Tap NFC Tag",
        instructions = "Hold your phone against any physical NFC tag to unlock.",
        targetUnits = 1
    ),
    THUMB_DETOX(
        key = "thumb_detox",
        title = "Thumb Detox",
        instructions = "Press and hold the button continuously for 10 seconds without lifting.",
        targetUnits = 10_000
    ),
    PHONE_JAIL(
        key = "phone_jail",
        title = "Phone Face Down",
        instructions = "Place your phone face-down on a flat surface for 10 seconds.",
        targetUnits = 10_000
    ),
    FOREHEAD_SCAN(
        key = "forehead_scan",
        title = "Proximity Hold",
        instructions = "Cover the top proximity sensor continuously for 5 seconds.",
        targetUnits = 5_000
    ),
    WALK_STEPS(
        key = "walk_steps",
        title = "Walk 15 Steps",
        instructions = "Stand up and walk 15 steps to unlock.",
        targetUnits = 15
    ),
    JUMP_COUNT(
        key = "jump_count",
        title = "5 Jumps",
        instructions = "Do 5 jumps while holding your phone.",
        targetUnits = 5
    ),
    SCROLL(
        key = "scroll",
        title = "Mindful Taps",
        instructions = "Tap the friction button 20 times to confirm you really want to unlock.",
        targetUnits = 20
    );

    companion object {
        val PHYSICAL_FALLBACKS: List<UnlockChallenge> = listOf(
            THUMB_DETOX,
            PHONE_JAIL,
            FOREHEAD_SCAN,
            WALK_STEPS,
            JUMP_COUNT,
            SCROLL
        )
    }
}

data class ChallengeProgress(
    val challenge: UnlockChallenge,
    val currentUnits: Int = 0,
    val targetUnits: Int = challenge.targetUnits,
    val isCompleted: Boolean = false
) {
    val fraction: Float
        get() = if (targetUnits <= 0) 1f else (currentUnits.toFloat() / targetUnits).coerceIn(0f, 1f)
}
