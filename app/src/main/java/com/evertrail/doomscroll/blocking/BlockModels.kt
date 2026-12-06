package com.evertrail.doomscroll.blocking

/**
 * Mirrors be.c in the decompiled APK.
 */
enum class BlockDecision {
    SHOW_BLOCK_ACTIVE,
    SHOW_REELS_EXHAUSTED,
    D1_LOCKED,
    D1_PAUSE
}

/**
 * Mirrors be.d in the decompiled APK.
 */
enum class BlockStatus {
    NOT_SETUP,
    BLOCK_ACTIVE,
    REELS_ALLOWED,
    REELS_LIMIT_REACHED,
    REELS_EXHAUSTED,
    PAUSED
}

/**
 * Mirrors be.e (BlockReelsUiModel) in the decompiled APK.
 */
data class BlockUiState(
    val status: BlockStatus = BlockStatus.NOT_SETUP,
    val reelsAllowedCount: Int = 20,
    val cooldownTimeInMillis: Long = 120 * 60_000L,
    val reelsAllowedValidForMillis: Long = 30 * 60_000L,
    val remainingReels: Int = 20,
    val cooldownExpiryTime: Long = 0L,
    val pauseExpiryTime: Long = 0L,
    val hardBlockValidTill: Long = 0L,
    val totalReelsToday: Int = 0,
    val isBlockEnabled: Boolean = false
)

data class EnforcementResult(
    val uiState: BlockUiState,
    val decision: BlockDecision? = null,
    val shouldWarnFiveReelsLeft: Boolean = false
)
