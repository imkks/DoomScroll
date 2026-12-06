package com.evertrail.doomscroll.detector

/**
 * Mirrors bm.f / bm.e / bm.d from the decompiled APK.
 *
 * Instagram recycles clips_video_container (descHash) and clips_caption_component (caption)
 * asynchronously during scroll animations. This 2-field stabilizer prevents false double-counts:
 * - Both changed -> emit new reel immediately (STABLE)
 * - Only caption changed -> emit new reel (CAPTION_LED), then absorb matching descHash update
 * - Only descHash changed -> require persistence >= 1000ms before emitting (DESC_CONFIRMED)
 */
class InstagramTwoFieldStabilizer(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val descConfirmWindowMs: Long = 1_000L
) {
    data class StableReel(val descHash: String, val caption: String)

    private enum class TransitionMode {
        STABLE,
        CAPTION_LED,
        DESC_CONFIRMED
    }

    private var lastDescHash: String? = null
    private var lastCaption: String? = null
    private var currentReel: StableReel? = null
    private var mode: TransitionMode = TransitionMode.STABLE
    private var pendingDescHash: String? = null
    private var pendingDescSinceMs: Long = 0L

    fun update(descHash: String, caption: String): StableReel? {
        val current = currentReel
        val sameDesc = descHash == lastDescHash
        val sameCaption = caption == lastCaption

        if (current == null || (!sameDesc && !sameCaption)) {
            return commit(descHash, caption, TransitionMode.STABLE)
        }

        if (sameDesc && sameCaption) {
            pendingDescHash = null
            pendingDescSinceMs = 0L
            return current
        }

        if (sameDesc) {
            // Only caption changed
            return if (mode == TransitionMode.DESC_CONFIRMED) {
                lastCaption = caption
                mode = TransitionMode.STABLE
                current
            } else {
                commit(descHash, caption, TransitionMode.CAPTION_LED)
            }
        } else {
            // Only descHash changed
            if (mode == TransitionMode.CAPTION_LED) {
                lastDescHash = descHash
                mode = TransitionMode.STABLE
                pendingDescHash = null
                pendingDescSinceMs = 0L
                return current
            }
            val now = clockMs()
            if (descHash != pendingDescHash) {
                pendingDescHash = descHash
                pendingDescSinceMs = now
                return null
            }
            return if (now - pendingDescSinceMs >= descConfirmWindowMs) {
                commit(descHash, caption, TransitionMode.DESC_CONFIRMED)
            } else {
                null
            }
        }
    }

    fun reset() {
        lastDescHash = null
        lastCaption = null
        currentReel = null
        mode = TransitionMode.STABLE
        pendingDescHash = null
        pendingDescSinceMs = 0L
    }

    private fun commit(descHash: String, caption: String, newMode: TransitionMode): StableReel {
        lastDescHash = descHash
        lastCaption = caption
        mode = newMode
        pendingDescHash = null
        pendingDescSinceMs = 0L
        val stable = StableReel(descHash, caption)
        currentReel = stable
        return stable
    }
}
