package com.evertrail.doomscroll.blocking

import com.evertrail.doomscroll.core.config.BlockingDefaults
import com.evertrail.doomscroll.core.data.db.dao.ReelsEventDao
import com.evertrail.doomscroll.core.data.db.entity.UserBlockingConfigEntity
import com.evertrail.doomscroll.core.data.repository.BlockingRepository
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Core quota / window / cooldown / hard-block / pause state machine.
 */
@Singleton
class BlockEngine @Inject constructor(
    private val blockingRepository: BlockingRepository,
    private val reelsRepository: ReelsRepository,
    private val reelsEventDao: ReelsEventDao
) {
    @Volatile
    private var lastWarnedCycleAnchorMs: Long = -1L

    /**
     * Pure evaluation of blocking state given config, counts, and current wall clock.
     */
    fun evaluate(
        config: UserBlockingConfigEntity,
        todayCount: Int,
        reelsInWindow: Int,
        nowMs: Long
    ): BlockUiState {
        if (!config.isBlockEnabled) {
            return BlockUiState(
                status = BlockStatus.NOT_SETUP,
                reelsAllowedCount = config.reelsAllowedCount,
                cooldownTimeInMillis = config.cooldownTimeInMillis,
                reelsAllowedValidForMillis = config.reelsAllowedValidForMillis,
                remainingReels = config.reelsAllowedCount,
                totalReelsToday = todayCount,
                isBlockEnabled = false
            )
        }

        val pauseExpiry = config.blockPauseExpiryTime ?: 0L
        if (pauseExpiry > nowMs) {
            return BlockUiState(
                status = BlockStatus.PAUSED,
                reelsAllowedCount = config.reelsAllowedCount,
                cooldownTimeInMillis = config.cooldownTimeInMillis,
                reelsAllowedValidForMillis = config.reelsAllowedValidForMillis,
                remainingReels = config.reelsAllowedCount,
                pauseExpiryTime = pauseExpiry,
                totalReelsToday = todayCount,
                isBlockEnabled = true
            )
        }

        val hardBlockTill = config.hardBlockValidTill ?: 0L
        if (hardBlockTill > nowMs) {
            return BlockUiState(
                status = BlockStatus.BLOCK_ACTIVE,
                reelsAllowedCount = config.reelsAllowedCount,
                cooldownTimeInMillis = config.cooldownTimeInMillis,
                reelsAllowedValidForMillis = config.reelsAllowedValidForMillis,
                remainingReels = 0,
                hardBlockValidTill = hardBlockTill,
                totalReelsToday = todayCount,
                isBlockEnabled = true
            )
        }

        val cooldownStart = config.blockStartTimestamp
        val cooldownExpiry = if (cooldownStart != null) cooldownStart + config.cooldownTimeInMillis else 0L
        if (cooldownStart != null && nowMs < cooldownExpiry) {
            return BlockUiState(
                status = BlockStatus.REELS_EXHAUSTED,
                reelsAllowedCount = config.reelsAllowedCount,
                cooldownTimeInMillis = config.cooldownTimeInMillis,
                reelsAllowedValidForMillis = config.reelsAllowedValidForMillis,
                remainingReels = 0,
                cooldownExpiryTime = cooldownExpiry,
                totalReelsToday = todayCount,
                isBlockEnabled = true
            )
        }

        val remaining = (config.reelsAllowedCount - reelsInWindow).coerceAtLeast(0)
        val status = if (remaining <= 0) BlockStatus.REELS_LIMIT_REACHED else BlockStatus.REELS_ALLOWED

        return BlockUiState(
            status = status,
            reelsAllowedCount = config.reelsAllowedCount,
            cooldownTimeInMillis = config.cooldownTimeInMillis,
            reelsAllowedValidForMillis = config.reelsAllowedValidForMillis,
            remainingReels = remaining,
            totalReelsToday = todayCount,
            isBlockEnabled = true
        )
    }

    /**
     * Evaluates live state against Room, atomically transitions REELS_LIMIT_REACHED -> REELS_EXHAUSTED
     * by persisting blockStartTimestamp, and determines whether an overlay or warning should fire.
     */
    suspend fun checkAndEnforce(nowMs: Long = System.currentTimeMillis()): EnforcementResult =
        blockingRepository.updateConfigWithResult { config ->
            val todayCount = reelsRepository.getTotalCountForDate(ReelsRepository.todayDateString(nowMs))
            val windowStart = computeEffectiveWindowStart(config, nowMs)
            val reelsInWindow = reelsEventDao.countBetween(windowStart, nowMs)

            val evaluated = evaluate(config, todayCount, reelsInWindow, nowMs)

            when (evaluated.status) {
                BlockStatus.BLOCK_ACTIVE -> null to EnforcementResult(
                    uiState = evaluated,
                    decision = BlockDecision.SHOW_BLOCK_ACTIVE
                )
                BlockStatus.REELS_EXHAUSTED -> null to EnforcementResult(
                    uiState = evaluated,
                    decision = BlockDecision.SHOW_REELS_EXHAUSTED
                )
                BlockStatus.REELS_LIMIT_REACHED -> {
                    // Persist cooldown start timestamp so REELS_EXHAUSTED persists across restarts
                    val updated = config.copy(
                        blockStartTimestamp = nowMs,
                        blockStartReelCount = todayCount
                    )
                    val exhaustedState = evaluated.copy(
                        status = BlockStatus.REELS_EXHAUSTED,
                        remainingReels = 0,
                        cooldownExpiryTime = nowMs + config.cooldownTimeInMillis
                    )
                    updated to EnforcementResult(
                        uiState = exhaustedState,
                        decision = BlockDecision.SHOW_REELS_EXHAUSTED
                    )
                }
                BlockStatus.REELS_ALLOWED -> {
                    val cycleAnchor = computeCycleAnchor(config, nowMs)
                    val warn = evaluated.reelsAllowedCount > BlockingDefaults.FIVE_REELS_WARNING_THRESHOLD &&
                        evaluated.remainingReels == BlockingDefaults.FIVE_REELS_WARNING_THRESHOLD &&
                        lastWarnedCycleAnchorMs != cycleAnchor
                    if (warn) {
                        lastWarnedCycleAnchorMs = cycleAnchor
                    }
                    null to EnforcementResult(
                        uiState = evaluated,
                        decision = null,
                        shouldWarnFiveReelsLeft = warn
                    )
                }
                BlockStatus.NOT_SETUP, BlockStatus.PAUSED -> null to EnforcementResult(
                    uiState = evaluated,
                    decision = null
                )
            }
        }

    suspend fun currentUiState(nowMs: Long = System.currentTimeMillis()): BlockUiState {
        val config = blockingRepository.getConfig()
        val todayCount = reelsRepository.getTotalCountForDate(ReelsRepository.todayDateString(nowMs))
        val windowStart = computeEffectiveWindowStart(config, nowMs)
        val reelsInWindow = reelsEventDao.countBetween(windowStart, nowMs)
        return evaluate(config, todayCount, reelsInWindow, nowMs)
    }

    suspend fun pauseBlocking(durationMs: Long, nowMs: Long = System.currentTimeMillis()) {
        // Keep blockStartTimestamp/blockStartReelCount intact so any remaining quota cooldown
        // resumes after the 5-minute pause expires rather than resetting to a fresh full quota.
        blockingRepository.updateConfig {
            it.copy(blockPauseExpiryTime = nowMs + durationMs)
        }
    }

    suspend fun activateHardBlock(durationMs: Long, nowMs: Long = System.currentTimeMillis()) {
        blockingRepository.updateConfig {
            it.copy(
                isBlockEnabled = true,
                hardBlockValidTill = nowMs + durationMs,
                blockPauseExpiryTime = null
            )
        }
    }

    suspend fun clearHardBlock() {
        blockingRepository.updateConfig {
            it.copy(hardBlockValidTill = null)
        }
    }

    suspend fun disableBlocking() {
        blockingRepository.updateConfig {
            it.copy(
                isBlockEnabled = false,
                blockStartTimestamp = null,
                blockStartReelCount = null,
                blockPauseExpiryTime = null,
                hardBlockValidTill = null
            )
        }
    }

    private fun computeEffectiveWindowStart(config: UserBlockingConfigEntity, nowMs: Long): Long {
        val rollingStart = (nowMs - config.reelsAllowedValidForMillis).coerceAtLeast(0L)
        val cycleAnchor = computeCycleAnchor(config, nowMs)
        return maxOf(rollingStart, cycleAnchor)
    }

    /**
     * Ensures a fresh quota window begins cleanly after a completed cooldown, pause, or hard block.
     */
    private fun computeCycleAnchor(config: UserBlockingConfigEntity, nowMs: Long): Long {
        val cooldownEnd = config.blockStartTimestamp
            ?.let { it + config.cooldownTimeInMillis }
            ?.takeIf { it <= nowMs }
            ?: 0L
        val pauseEnd = config.blockPauseExpiryTime?.takeIf { it <= nowMs } ?: 0L
        val hardBlockEnd = config.hardBlockValidTill?.takeIf { it <= nowMs } ?: 0L
        return maxOf(cooldownEnd, pauseEnd, hardBlockEnd)
    }
}
