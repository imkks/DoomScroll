package com.evertrail.doomscroll.counter.fallback

import android.app.usage.UsageEvents
import android.media.AudioAttributes
import com.evertrail.doomscroll.detector.TargetApps
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FallbackCounterFixesTest {

    @Test
    fun sessionDetector_clearsTargetOnPauseAndSupportsDirectAppSwitch() {
        // User enters Instagram
        var pkg = FallbackSessionDetector.reduceForegroundPackage(
            events = listOf(
                ForegroundUsageEvent(TargetApps.INSTAGRAM, UsageEvents.Event.ACTIVITY_RESUMED, 1_000L)
            ),
            previousPackage = null
        )
        assertThat(pkg).isEqualTo(TargetApps.INSTAGRAM)

        // > 15s later: no recent events -> stays on Instagram
        pkg = FallbackSessionDetector.reduceForegroundPackage(
            events = emptyList(),
            previousPackage = pkg
        )
        assertThat(pkg).isEqualTo(TargetApps.INSTAGRAM)

        // User leaves via Home/screen lock -> only PAUSED fires, no new RESUMED -> must clear
        pkg = FallbackSessionDetector.reduceForegroundPackage(
            events = listOf(
                ForegroundUsageEvent(TargetApps.INSTAGRAM, UsageEvents.Event.ACTIVITY_PAUSED, 25_000L)
            ),
            previousPackage = pkg
        )
        assertThat(pkg).isNull()

        // Screen rotation PAUSED followed immediately by RESUMED keeps app active
        pkg = FallbackSessionDetector.reduceForegroundPackage(
            events = listOf(
                ForegroundUsageEvent(TargetApps.YOUTUBE, UsageEvents.Event.ACTIVITY_PAUSED, 30_000L),
                ForegroundUsageEvent(TargetApps.YOUTUBE, UsageEvents.Event.ACTIVITY_RESUMED, 30_020L)
            ),
            previousPackage = TargetApps.YOUTUBE
        )
        assertThat(pkg).isEqualTo(TargetApps.YOUTUBE)

        // Direct switch from YouTube -> Instagram
        pkg = FallbackSessionDetector.reduceForegroundPackage(
            events = listOf(
                ForegroundUsageEvent(TargetApps.YOUTUBE, UsageEvents.Event.ACTIVITY_PAUSED, 40_000L),
                ForegroundUsageEvent(TargetApps.INSTAGRAM, UsageEvents.Event.ACTIVITY_RESUMED, 40_010L)
            ),
            previousPackage = pkg
        )
        assertThat(pkg).isEqualTo(TargetApps.INSTAGRAM)
    }

    @Test
    fun audioExtractor_rejectsPausedPlayersAndOtherUids() {
        val paused = "AudioPlaybackConfiguration piid:201 type:android.media.AudioTrack u/pid:10123/456 state:paused mutedState:none"
        val startedOtherApp = "AudioPlaybackConfiguration piid:202 type:android.media.AudioTrack u/pid:10999/789 state:started mutedState:none"
        val startedTargetApp = "AudioPlaybackConfiguration piid:203 type:android.media.AudioTrack u/pid:10123/456 state:started mutedState:none"

        assertThat(
            AudioPlaybackReelExtractor.extractUnmutedPiidFromString(AudioAttributes.USAGE_MEDIA, paused, targetUid = 10123)
        ).isNull()
        assertThat(
            AudioPlaybackReelExtractor.extractUnmutedPiidFromString(AudioAttributes.USAGE_MEDIA, startedOtherApp, targetUid = 10123)
        ).isNull()
        assertThat(
            AudioPlaybackReelExtractor.extractUnmutedPiidFromString(AudioAttributes.USAGE_MEDIA, startedTargetApp, targetUid = 10123)
        ).isEqualTo("203")
    }

    @Test
    fun signalTracker_preventsSameReelOvercountAndCatchesReusedPlayerAfterStop() {
        val tracker = FallbackSignalTracker()
        val app = TargetApps.INSTAGRAM

        // No media playing (e.g. DMs/Feed) -> hand movement must NOT count
        assertThat(tracker.onMotionSwipe(app, 1_000L)).isNull()

        // Reel #1 starts on piid 55
        val started55 = PlaybackInspectionResult(
            unmutedStartedPiids = setOf("55"),
            pausedTargetPiids = emptySet(),
            anyTargetMediaStarted = true
        )
        assertThat(tracker.onPlaybackSnapshot(app, started55, 2_000L))
            .containsExactly("audio_${app}_55")

        // Repeated snapshot on same piid emits nothing
        assertThat(tracker.onPlaybackSnapshot(app, started55, 3_500L)).isEmpty()

        // Slight motion within 3s cooldown after audio count is suppressed (no double-count)
        assertThat(tracker.onMotionSwipe(app, 3_600L)).isNull()

        // User pauses same reel, then resumes -> must NOT recount piid 55
        val paused55 = PlaybackInspectionResult(
            unmutedStartedPiids = emptySet(),
            pausedTargetPiids = setOf("55"),
            anyTargetMediaStarted = false
        )
        assertThat(tracker.onPlaybackSnapshot(app, paused55, 6_000L)).isEmpty()
        assertThat(tracker.onPlaybackSnapshot(app, started55, 9_000L)).isEmpty()

        // Reused player stops/resets for >= 1500ms and starts next reel on same piid 55 -> counts epoch r1
        val stopped = PlaybackInspectionResult(
            unmutedStartedPiids = emptySet(),
            pausedTargetPiids = emptySet(),
            anyTargetMediaStarted = false
        )
        assertThat(tracker.onPlaybackSnapshot(app, stopped, 12_000L)).isEmpty()
        assertThat(tracker.onPlaybackSnapshot(app, started55, 13_700L))
            .containsExactly("audio_${app}_55_r1")
    }
}
