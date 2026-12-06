package com.evertrail.doomscroll.detector

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class InstagramTwoFieldStabilizerTest {

    @Test
    fun bothFieldsChange_commitsImmediately() {
        var now = 1_000L
        val stabilizer = InstagramTwoFieldStabilizer(clockMs = { now })

        val first = stabilizer.update("hash1", "caption one")
        assertThat(first).isEqualTo(InstagramTwoFieldStabilizer.StableReel("hash1", "caption one"))

        val second = stabilizer.update("hash2", "caption two")
        assertThat(second).isEqualTo(InstagramTwoFieldStabilizer.StableReel("hash2", "caption two"))
    }

    @Test
    fun captionChangesFirst_absorbsDelayedDescHashUpdateWithoutDoubleCount() {
        var now = 1_000L
        val stabilizer = InstagramTwoFieldStabilizer(clockMs = { now })

        stabilizer.update("hash1", "caption one")

        // Caption updates before video container during swipe
        val afterCaption = stabilizer.update("hash1", "caption two")
        assertThat(afterCaption).isEqualTo(InstagramTwoFieldStabilizer.StableReel("hash1", "caption two"))

        // Video container catches up with new hash: should keep same StableReel (no new reel emitted)
        val afterDescCatchesUp = stabilizer.update("hash2", "caption two")
        assertThat(afterDescCatchesUp).isEqualTo(afterCaption)
    }

    @Test
    fun descHashChangesFirst_waits1000msBeforeCommitting() {
        var now = 1_000L
        val stabilizer = InstagramTwoFieldStabilizer(clockMs = { now }, descConfirmWindowMs = 1_000L)

        stabilizer.update("hash1", "caption one")

        // Desc changes alone at t=1000 -> pending, returns null
        assertThat(stabilizer.update("hash2", "caption one")).isNull()

        // Still < 1000ms at t=1800 -> still null
        now = 1_800L
        assertThat(stabilizer.update("hash2", "caption one")).isNull()

        // At t=2000 (>= 1000ms elapsed) -> commits
        now = 2_000L
        val committed = stabilizer.update("hash2", "caption one")
        assertThat(committed).isEqualTo(InstagramTwoFieldStabilizer.StableReel("hash2", "caption one"))
    }
}
