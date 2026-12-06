package com.evertrail.doomscroll.blocking.challenge

import kotlin.math.abs

/**
 * Pure, deterministic evaluator for all physical fallback unlock challenges.
 * Driven by SensorChallengeTracker on real devices and directly in E2E tests.
 */
class ChallengeProgressEvaluator(
    private val challenge: UnlockChallenge
) {
    private var holdStartMs: Long? = null
    private var count: Int = 0
    private var lastJumpPeakMs: Long = 0L
    private var stepBaseline: Float? = null
    private var completed: Boolean = false

    fun currentProgress(nowMs: Long = System.currentTimeMillis()): ChallengeProgress {
        if (completed) {
            return ChallengeProgress(challenge, challenge.targetUnits, challenge.targetUnits, true)
        }
        val units = when (challenge) {
            UnlockChallenge.PHONE_JAIL,
            UnlockChallenge.FOREHEAD_SCAN,
            UnlockChallenge.THUMB_DETOX -> {
                val start = holdStartMs
                if (start != null) (nowMs - start).toInt().coerceAtLeast(0) else 0
            }
            else -> count
        }
        if (units >= challenge.targetUnits) {
            completed = true
            return ChallengeProgress(challenge, challenge.targetUnits, challenge.targetUnits, true)
        }
        return ChallengeProgress(challenge, units, challenge.targetUnits, false)
    }

    /** Accelerometer Z-axis sample for PHONE_JAIL (face-down when z < -8.5 m/s^2). */
    fun onAccelerometerZ(zAxisMs2: Float, nowMs: Long): ChallengeProgress {
        if (challenge != UnlockChallenge.PHONE_JAIL || completed) return currentProgress(nowMs)
        if (zAxisMs2 < FACE_DOWN_Z_THRESHOLD) {
            if (holdStartMs == null) holdStartMs = nowMs
        } else {
            holdStartMs = null
        }
        return currentProgress(nowMs)
    }

    /** Proximity sensor reading for FOREHEAD_SCAN (covered when distance < maxRange). */
    fun onProximity(distanceCm: Float, maxRangeCm: Float, nowMs: Long): ChallengeProgress {
        if (challenge != UnlockChallenge.FOREHEAD_SCAN || completed) return currentProgress(nowMs)
        val threshold = maxRangeCm.coerceAtMost(PROXIMITY_MAX_TRIGGER_CM)
        if (distanceCm < threshold) {
            if (holdStartMs == null) holdStartMs = nowMs
        } else {
            holdStartMs = null
        }
        return currentProgress(nowMs)
    }

    /** Step detector event (+1 step) for WALK_STEPS. */
    fun onStepDetected(nowMs: Long): ChallengeProgress {
        if (challenge != UnlockChallenge.WALK_STEPS || completed) return currentProgress(nowMs)
        count += 1
        return currentProgress(nowMs)
    }

    /** Cumulative step counter sample for WALK_STEPS. */
    fun onStepCounterTotal(totalStepsSinceBoot: Float, nowMs: Long): ChallengeProgress {
        if (challenge != UnlockChallenge.WALK_STEPS || completed) return currentProgress(nowMs)
        val base = stepBaseline
        if (base == null) {
            stepBaseline = totalStepsSinceBoot
        } else {
            count = (totalStepsSinceBoot - base).toInt().coerceAtLeast(0)
        }
        return currentProgress(nowMs)
    }

    /** Linear acceleration Y-axis sample for JUMP_COUNT (|y| > 12 m/s^2, 400ms debounce). */
    fun onLinearAccelY(yAxisMs2: Float, nowMs: Long): ChallengeProgress {
        if (challenge != UnlockChallenge.JUMP_COUNT || completed) return currentProgress(nowMs)
        if (abs(yAxisMs2) >= JUMP_ACCEL_THRESHOLD && nowMs - lastJumpPeakMs >= JUMP_DEBOUNCE_MS) {
            lastJumpPeakMs = nowMs
            count += 1
        }
        return currentProgress(nowMs)
    }

    /** Continuous press-and-hold state for THUMB_DETOX. */
    fun onThumbHoldState(isPressed: Boolean, nowMs: Long): ChallengeProgress {
        if (challenge != UnlockChallenge.THUMB_DETOX || completed) return currentProgress(nowMs)
        if (isPressed) {
            if (holdStartMs == null) holdStartMs = nowMs
        } else {
            holdStartMs = null
        }
        return currentProgress(nowMs)
    }

    /** Manual friction increment for SCROLL / mindful taps. */
    fun onManualStep(nowMs: Long): ChallengeProgress {
        if (challenge != UnlockChallenge.SCROLL || completed) return currentProgress(nowMs)
        count += 1
        return currentProgress(nowMs)
    }

    fun reset() {
        holdStartMs = null
        count = 0
        lastJumpPeakMs = 0L
        stepBaseline = null
        completed = false
    }

    companion object {
        const val FACE_DOWN_Z_THRESHOLD = -8.5f
        const val PROXIMITY_MAX_TRIGGER_CM = 5.0f
        const val JUMP_ACCEL_THRESHOLD = 12.0f
        const val JUMP_DEBOUNCE_MS = 400L
    }
}
