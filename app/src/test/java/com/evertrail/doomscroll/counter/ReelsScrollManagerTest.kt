package com.evertrail.doomscroll.counter

import com.evertrail.doomscroll.detector.TargetApps
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReelsScrollManagerTest {

    private class FakeRecorder : ReelEventRecorder {
        data class RecordedEvent(
            val id: Long,
            val appId: String,
            val timestampMs: Long,
            var dwellMs: Long
        )

        val events = mutableListOf<RecordedEvent>()

        override suspend fun recordReelEvent(
            appId: String,
            eventTimestampMs: Long,
            initialDwellMs: Long
        ): Long {
            val id = (events.size + 1).toLong()
            events.add(RecordedEvent(id, appId, eventTimestampMs, initialDwellMs))
            return id
        }

        override suspend fun updateReelDuration(
            eventId: Long,
            appId: String,
            eventTimestampMs: Long,
            previousDwellMs: Long,
            finalDwellMs: Long
        ) {
            events.firstOrNull { it.id == eventId }?.dwellMs = finalDwellMs
        }

        override suspend fun getTodayTotalCount(nowMs: Long): Int = events.size
    }

    private val fakeAudio = object : AudioStateProvider {
        override fun currentAudioState(): AudioState = AudioState.SOUND_ON
    }

    @Test
    fun quickSwipeUnder750ms_isNotCounted() = runTest {
        val recorder = FakeRecorder()
        val manager = ReelsScrollManager(
            recorder = recorder,
            audioStateProvider = fakeAudio,
            scope = this,
            clockMs = { testScheduler.currentTime }
        )

        manager.onReelSeen("ig_1", TargetApps.INSTAGRAM)
        advanceTimeBy(400L)
        runCurrent()

        // Swipe to next reel before 750ms
        manager.onReelSeen("ig_2", TargetApps.INSTAGRAM)
        assertThat(recorder.events).isEmpty()

        // Watch second reel for 800ms -> should count
        advanceTimeBy(800L)
        runCurrent()
        assertThat(recorder.events).hasSize(1)
        assertThat(recorder.events.first().appId).isEqualTo(TargetApps.INSTAGRAM)
    }

    @Test
    fun countedReel_updatesFinalDwellDurationOnExit() = runTest {
        val recorder = FakeRecorder()
        val manager = ReelsScrollManager(
            recorder = recorder,
            audioStateProvider = fakeAudio,
            scope = this,
            clockMs = { testScheduler.currentTime }
        )

        manager.onReelSeen("yt_1", TargetApps.YOUTUBE)
        advanceTimeBy(750L)
        runCurrent()
        assertThat(recorder.events).hasSize(1)
        assertThat(recorder.events.first().dwellMs).isEqualTo(750L)

        // Keep watching until 5000ms, then end session
        advanceTimeBy(4_250L)
        runCurrent()
        val summary = manager.endSession()

        assertThat(recorder.events).hasSize(1)
        assertThat(recorder.events.first().dwellMs).isEqualTo(5_000L)
        assertThat(summary?.totalReels).isEqualTo(1)
        assertThat(summary?.audioCounts?.get(AudioState.SOUND_ON)).isEqualTo(1)
    }

    @Test
    fun revisitedReelWithinTtl_doesNotDoubleCount() = runTest {
        val recorder = FakeRecorder()
        val manager = ReelsScrollManager(
            recorder = recorder,
            audioStateProvider = fakeAudio,
            scope = this,
            clockMs = { testScheduler.currentTime }
        )

        manager.onReelSeen("ig_same", TargetApps.INSTAGRAM)
        advanceTimeBy(1_000L)
        runCurrent()
        assertThat(recorder.events).hasSize(1)

        // Swipe to another reel, then back to ig_same
        manager.onReelSeen("ig_other", TargetApps.INSTAGRAM)
        advanceTimeBy(1_000L)
        runCurrent()
        assertThat(recorder.events).hasSize(2)

        val trackedAgain = manager.onReelSeen("ig_same", TargetApps.INSTAGRAM)
        advanceTimeBy(2_000L)
        runCurrent()

        assertThat(trackedAgain).isFalse()
        assertThat(recorder.events).hasSize(2)
    }

    @Test
    fun quickSwipeUnder750ms_revisitedAndWatched_stillCountsOnce() = runTest {
        val recorder = FakeRecorder()
        val manager = ReelsScrollManager(
            recorder = recorder,
            audioStateProvider = fakeAudio,
            scope = this,
            clockMs = { testScheduler.currentTime }
        )

        manager.onReelSeen("ig_preview", TargetApps.INSTAGRAM)
        advanceTimeBy(300L)
        runCurrent()

        // Swipe away before 750ms -> not counted yet
        manager.onReelSeen("ig_second", TargetApps.INSTAGRAM)
        advanceTimeBy(800L)
        runCurrent()
        assertThat(recorder.events).hasSize(1)

        // Scroll back to ig_preview and watch >= 750ms -> should count once
        assertThat(manager.onReelSeen("ig_preview", TargetApps.INSTAGRAM)).isTrue()
        advanceTimeBy(800L)
        runCurrent()
        assertThat(recorder.events).hasSize(2)

        // Third revisit within TTL must not double-count
        assertThat(manager.onReelSeen("ig_second", TargetApps.INSTAGRAM)).isFalse()
        assertThat(manager.onReelSeen("ig_preview", TargetApps.INSTAGRAM)).isFalse()
        assertThat(recorder.events).hasSize(2)
    }

    @Test
    fun tierHandoff_outgoingTierOnDestroyDoesNotEndIncomingSession() = runTest {
        val recorder = FakeRecorder()
        val manager = ReelsScrollManager(
            recorder = recorder,
            audioStateProvider = fakeAudio,
            scope = this,
            clockMs = { testScheduler.currentTime }
        )

        manager.claimOwnership(TrackingTier.ACCESSIBILITY)
        manager.onReelSeen("ig_live", TargetApps.INSTAGRAM, owner = TrackingTier.ACCESSIBILITY)
        advanceTimeBy(800L)
        runCurrent()

        // Stale Fallback onDestroy ends session for FALLBACK -> must be ignored while ACCESSIBILITY owns session
        val staleSummary = manager.endSessionIfOwned(TrackingTier.FALLBACK)
        assertThat(staleSummary).isNull()
        assertThat(manager.hasActiveSession()).isTrue()

        // Owner ending session works cleanly
        val a11ySummary = manager.endSessionIfOwned(TrackingTier.ACCESSIBILITY)
        assertThat(a11ySummary?.totalReels).isEqualTo(1)
        assertThat(manager.hasActiveSession()).isFalse()
    }
}
