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
        val anonymizedAosp = "AudioPlaybackConfiguration piid:204 type:unknown u/pid:-1/-1 state:started mutedState:none"
        val anonymizedOemZeroUid = "AudioPlaybackConfiguration piid:205 type:unknown u/pid:0/0 state:unknown mutedState:none"
        val systemUidUpdateState = "AudioPlaybackConfiguration piid:206 type:unknown u/pid:1000/0 state:device updated mutedState:streamVolume"
        val sonificationUiClick = "AudioPlaybackConfiguration piid:207 type:unknown u/pid:-1/-1 state:started attr:AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_SONIFICATION mutedState:none"

        assertThat(
            AudioPlaybackReelExtractor.extractUnmutedPiidFromString(AudioAttributes.USAGE_MEDIA, paused, targetUid = 10123)
        ).isNull()
        assertThat(
            AudioPlaybackReelExtractor.extractUnmutedPiidFromString(AudioAttributes.USAGE_MEDIA, startedOtherApp, targetUid = 10123)
        ).isNull()
        assertThat(
            AudioPlaybackReelExtractor.extractUnmutedPiidFromString(AudioAttributes.USAGE_MEDIA, startedTargetApp, targetUid = 10123)
        ).isEqualTo("203")
        assertThat(
            AudioPlaybackReelExtractor.extractUnmutedPiidFromString(AudioAttributes.USAGE_MEDIA, anonymizedAosp, targetUid = 10123)
        ).isEqualTo("204")
        assertThat(
            AudioPlaybackReelExtractor.extractUnmutedPiidFromString(AudioAttributes.USAGE_MEDIA, anonymizedOemZeroUid, targetUid = 10123)
        ).isEqualTo("205")
        assertThat(
            AudioPlaybackReelExtractor.extractUnmutedPiidFromString(AudioAttributes.USAGE_MEDIA, systemUidUpdateState, targetUid = 10123)
        ).isEqualTo("206")
        assertThat(
            AudioPlaybackReelExtractor.extractUnmutedPiidFromString(
                AudioAttributes.USAGE_MEDIA,
                sonificationUiClick,
                targetUid = 10123,
                contentType = AudioAttributes.CONTENT_TYPE_SONIFICATION
            )
        ).isNull()
        assertThat(
            AudioPlaybackReelExtractor.extractUnmutedPiidFromString(
                AudioAttributes.USAGE_MEDIA,
                sonificationUiClick,
                targetUid = 10123
            )
        ).isNull()
    }

    @Test
    fun sessionDetector_matchesClassNameAndMonotonicWatermarkAndTieBreaker() {
        // Multi-Activity transition inside Instagram: old Activity PAUSED arriving late must NOT clear foreground
        var state = FallbackSessionDetector.reduceForegroundState(
            events = listOf(
                ForegroundUsageEvent(
                    TargetApps.INSTAGRAM,
                    UsageEvents.Event.ACTIVITY_RESUMED,
                    1_000L,
                    className = "com.instagram.mainactivity.MainActivity"
                ),
                ForegroundUsageEvent(
                    TargetApps.INSTAGRAM,
                    UsageEvents.Event.ACTIVITY_RESUMED,
                    2_000L,
                    className = "com.instagram.reels.ReelsActivity"
                ),
                ForegroundUsageEvent(
                    TargetApps.INSTAGRAM,
                    UsageEvents.Event.ACTIVITY_PAUSED,
                    2_050L,
                    className = "com.instagram.mainactivity.MainActivity"
                )
            ),
            previousState = ForegroundState()
        )
        assertThat(state.packageName).isEqualTo(TargetApps.INSTAGRAM)
        assertThat(state.className).isEqualTo("com.instagram.reels.ReelsActivity")
        assertThat(state.lastEventTimestampMs).isEqualTo(2_050L)

        // Matching className PAUSED clears foreground
        state = FallbackSessionDetector.reduceForegroundState(
            events = listOf(
                ForegroundUsageEvent(
                    TargetApps.INSTAGRAM,
                    UsageEvents.Event.ACTIVITY_PAUSED,
                    5_000L,
                    className = "com.instagram.reels.ReelsActivity"
                )
            ),
            previousState = state
        )
        assertThat(state.packageName).isNull()
        assertThat(state.lastEventTimestampMs).isEqualTo(5_000L)

        // Old RESUMED event older than monotonic watermark (e.g. post-SCREEN_OFF replay) is ignored
        state = FallbackSessionDetector.reduceForegroundState(
            events = listOf(
                ForegroundUsageEvent(
                    TargetApps.INSTAGRAM,
                    UsageEvents.Event.ACTIVITY_RESUMED,
                    4_500L,
                    className = "com.instagram.reels.ReelsActivity"
                )
            ),
            previousState = state
        )
        assertThat(state.packageName).isNull()

        // Same-millisecond RESUMED then PAUSED clears cleanly
        state = FallbackSessionDetector.reduceForegroundState(
            events = listOf(
                ForegroundUsageEvent(TargetApps.YOUTUBE, UsageEvents.Event.ACTIVITY_RESUMED, 9_000L, "Main"),
                ForegroundUsageEvent(TargetApps.YOUTUBE, UsageEvents.Event.ACTIVITY_PAUSED, 9_000L, "Main")
            ),
            previousState = state
        )
        assertThat(state.packageName).isNull()

        // Delayed ACTIVITY_STOPPED must NOT clear active foreground session (BrainPal parity)
        state = FallbackSessionDetector.reduceForegroundState(
            events = listOf(
                ForegroundUsageEvent(TargetApps.INSTAGRAM, UsageEvents.Event.ACTIVITY_RESUMED, 10_000L, "Main"),
                ForegroundUsageEvent(TargetApps.INSTAGRAM, UsageEvents.Event.ACTIVITY_STOPPED, 11_500L, "Main")
            ),
            previousState = state
        )
        assertThat(state.packageName).isEqualTo(TargetApps.INSTAGRAM)
    }

    @Test
    fun sessionDetector_usesBootstrapWindowOnlyOnceThenOverlapOrWatermark() {
        val now = 3_600_000L
        // First poll -> 30m bootstrap lookback
        assertThat(
            FallbackSessionDetector.computeQueryStartMs(
                nowMs = now,
                hasBootstrapped = false,
                lastPollTimestampMs = Long.MIN_VALUE,
                watermarkTimestampMs = Long.MIN_VALUE
            )
        ).isEqualTo(now - FallbackSessionDetector.BOOTSTRAP_LOOKBACK_WINDOW_MS)

        // Subsequent idle poll -> 10s overlap from lastPoll (NOT 30m!)
        val lastPoll = now - 10_000L
        assertThat(
            FallbackSessionDetector.computeQueryStartMs(
                nowMs = now,
                hasBootstrapped = true,
                lastPollTimestampMs = lastPoll,
                watermarkTimestampMs = now - 60_000L
            )
        ).isEqualTo(lastPoll - FallbackSessionDetector.QUERY_OVERLAP_MS)

        // After flushSession(screenOff) watermark is newer than overlap -> starts at watermark
        val flushWatermark = now - 2_000L
        assertThat(
            FallbackSessionDetector.computeQueryStartMs(
                nowMs = now,
                hasBootstrapped = true,
                lastPollTimestampMs = now - 20_000L,
                watermarkTimestampMs = flushWatermark
            )
        ).isEqualTo(flushWatermark)
    }

    @Test
    fun signalTracker_neverDoubleCountsSamePiidAndSupportsQuickReturnAndIdleBubbleHide() {
        val tracker = FallbackSignalTracker()
        val app = TargetApps.INSTAGRAM

        tracker.onEnteredTargetApp(app, nowMs = 1_000L)

        // Reel #1 starts on piid 55
        val started55 = PlaybackInspectionResult(
            unmutedStartedPiids = setOf("55"),
            pausedTargetPiids = emptySet(),
            anyTargetMediaStarted = true
        )
        assertThat(tracker.onPlaybackSnapshot(app, started55, 2_000L))
            .isEqualTo(PlaybackTransition("audio_${app}_55_1", hasActivePlayback = true))

        // Repeated snapshot on same piid emits nothing
        assertThat(tracker.onPlaybackSnapshot(app, started55, 3_500L))
            .isEqualTo(PlaybackTransition(null, hasActivePlayback = true))

        // Same piid pauses or stops and restarts later -> activeCountedPiid is still 55, must NOT recount
        val stopped = PlaybackInspectionResult(
            unmutedStartedPiids = emptySet(),
            pausedTargetPiids = emptySet(),
            anyTargetMediaStarted = false
        )
        assertThat(tracker.onPlaybackSnapshot(app, stopped, 6_000L).emittedVideoId).isNull()
        assertThat(tracker.onPlaybackSnapshot(app, started55, 10_000L).emittedVideoId).isNull()

        // While piid "55" is STILL active, a 1-tick concurrent preload ("56", "57") is ignored
        val concurrentPreload = PlaybackInspectionResult(
            unmutedStartedPiids = linkedSetOf("55", "56", "57"),
            pausedTargetPiids = emptySet(),
            anyTargetMediaStarted = true
        )
        assertThat(tracker.onPlaybackSnapshot(app, concurrentPreload, 11_000L))
            .isEqualTo(PlaybackTransition(emittedVideoId = null, hasActivePlayback = true))

        // Once "55" leaves and a multi-player burst ("56", "57") is active, collapses to ONLY "57"
        val preloadBurst = PlaybackInspectionResult(
            unmutedStartedPiids = linkedSetOf("56", "57"),
            pausedTargetPiids = emptySet(),
            anyTargetMediaStarted = true
        )
        assertThat(tracker.onPlaybackSnapshot(app, preloadBurst, 12_000L))
            .isEqualTo(PlaybackTransition("audio_${app}_57_2", hasActivePlayback = true))

        // Quick return within 15s: suppresses first adopted count but keeps hasActivePlayback=true for bubble
        tracker.onLeftTargetApp(app, nowMs = 20_000L)
        tracker.onEnteredTargetApp(app, nowMs = 28_000L) // 8s later <= 15s
        val started57 = PlaybackInspectionResult(
            unmutedStartedPiids = setOf("57"),
            pausedTargetPiids = emptySet(),
            anyTargetMediaStarted = true
        )
        assertThat(tracker.onPlaybackSnapshot(app, started57, 28_500L))
            .isEqualTo(PlaybackTransition(emittedVideoId = null, hasActivePlayback = true))
        val started58 = PlaybackInspectionResult(
            unmutedStartedPiids = setOf("58"),
            pausedTargetPiids = emptySet(),
            anyTargetMediaStarted = true
        )
        assertThat(tracker.onPlaybackSnapshot(app, started58, 32_000L))
            .isEqualTo(PlaybackTransition("audio_${app}_58_3", hasActivePlayback = true))

        // After SCREEN_OFF, quick-return suppression is cleared so fresh session counts immediately
        tracker.onScreenOff()
        tracker.onEnteredTargetApp(app, nowMs = 35_000L)
        assertThat(tracker.onPlaybackSnapshot(app, started58, 35_500L))
            .isEqualTo(PlaybackTransition("audio_${app}_58_4", hasActivePlayback = true))

        // Long single video guarded by isMusicActive heartbeat does not trigger 30s silence hide
        assertThat(tracker.onPlaybackSnapshot(app, stopped, 36_000L).emittedVideoId).isNull()
        tracker.onAudioHeartbeat(isMusicActive = true, nowMs = 60_000L)
        assertThat(tracker.shouldAutoHideBubble(70_000L, isMusicActive = false)).isFalse()

        // >= 30s after last heartbeat (60_000 + 30_000 = 90_000) -> auto-hide & one-shot silence finalize
        assertThat(tracker.shouldAutoHideBubble(91_000L, isMusicActive = false)).isTrue()
        assertThat(tracker.consumeSilenceIdleEvent(91_000L, isMusicActive = false)).isTrue()
        assertThat(tracker.consumeSilenceIdleEvent(92_000L, isMusicActive = false)).isFalse()
        assertThat(tracker.computePollIntervalMs(hasActiveTarget = true, nowMs = 91_000L))
            .isEqualTo(FallbackSignalTracker.IDLE_POLL_INTERVAL_MS)
    }

    @Test
    fun signalTracker_handlesInstagramPoolRecyclingAndTwoTickConcurrentPromotion() {
        val tracker = FallbackSignalTracker()
        val app = TargetApps.INSTAGRAM

        // Pre-entry audio from another app (Spotify uid 20000) must NOT be adopted for Instagram (uid 10123)
        tracker.onPreEntryPlayback(piid = "300", uid = 20_000, nowMs = 5_000L)
        tracker.onEnteredTargetApp(app, nowMs = 6_000L)
        assertThat(tracker.adoptPreEntryCandidate(app, targetUid = 10_123, nowMs = 6_000L))
            .isEqualTo(PlaybackTransition(emittedVideoId = null, hasActivePlayback = false))

        // Pre-entry audio older than 10s must NOT be adopted
        tracker.onPreEntryPlayback(piid = "301", uid = 10_123, nowMs = 10_000L)
        tracker.onEnteredTargetApp(app, nowMs = 25_000L)
        assertThat(tracker.adoptPreEntryCandidate(app, targetUid = 10_123, nowMs = 25_000L).emittedVideoId)
            .isNull()

        // Matching UID within 10s IS adopted as the first reel
        tracker.onPreEntryPlayback(piid = "302", uid = 10_123, nowMs = 30_000L)
        tracker.onEnteredTargetApp(app, nowMs = 32_000L)
        assertThat(tracker.adoptPreEntryCandidate(app, targetUid = 10_123, nowMs = 32_000L).emittedVideoId)
            .startsWith("audio_${app}_302_")

        // seenPiids map is capped at 128 entries (FIFO eviction)
        for (i in 1..140) {
            val snap = PlaybackInspectionResult(
                unmutedStartedPiids = setOf("p_$i"),
                pausedTargetPiids = emptySet(),
                anyTargetMediaStarted = true
            )
            tracker.onPlaybackSnapshot(app, snap, 40_000L + i * 1_000L)
        }
        assertThat(tracker.seenPiidCount()).isEqualTo(FallbackSignalTracker.MAX_SEEN_PIIDS)

        // Instagram 2-player HeroPlayer pool (A -> B -> A):
        // 1. Quick-return adopts 900 without counting
        tracker.onLeftTargetApp(app, nowMs = 200_000L)
        tracker.onEnteredTargetApp(app, nowMs = 205_000L)
        assertThat(
            tracker.evaluateActiveTick(app, livePiids = setOf("900"), pendingPiid = "900", nowMs = 205_500L)
        ).isEqualTo(PlaybackTransition(emittedVideoId = null, hasActivePlayback = true))

        // 2. Lingering pooled player 900 stays live alongside new reel 901:
        //    - Tick 1: ignored (blocks < 1s background preload)
        assertThat(
            tracker.evaluateActiveTick(app, livePiids = linkedSetOf("900", "901"), pendingPiid = "901", nowMs = 206_500L)
        ).isEqualTo(PlaybackTransition(emittedVideoId = null, hasActivePlayback = true))
        //    - Tick 2: 901 is STILL live continuously -> promotes 901 so counter never hangs!
        val promoted901 = tracker.evaluateActiveTick(
            app,
            livePiids = linkedSetOf("900", "901"),
            pendingPiid = null,
            nowMs = 207_500L
        )
        assertThat(promoted901.emittedVideoId).startsWith("audio_${app}_901_")

        // 3. Rapid oscillation back to 900 within < 4s cooldown (205_500 -> 208_500 = 3s) is suppressed
        assertThat(
            tracker.evaluateActiveTick(app, livePiids = setOf("900"), pendingPiid = "900", nowMs = 208_500L)
        ).isEqualTo(PlaybackTransition(emittedVideoId = null, hasActivePlayback = true))

        // 4. Genuine next reel reusing pooled player 900 after >= 4s cooldown (210_500 - 205_500 = 5s) COUNTS!
        val recycled900 = tracker.evaluateActiveTick(
            app,
            livePiids = setOf("900"),
            pendingPiid = "900",
            nowMs = 210_500L
        )
        assertThat(recycled900.emittedVideoId).startsWith("audio_${app}_900_")

        // 5. Transient < 1s blip 902 that already died (not in livePiids) is discarded
        assertThat(
            tracker.evaluateActiveTick(app, livePiids = emptySet(), pendingPiid = "902", nowMs = 211_500L)
        ).isEqualTo(PlaybackTransition(emittedVideoId = null, hasActivePlayback = false))

        // 6. Idle polling kicks in 30s after playback stops
        assertThat(tracker.isActivePollMode(hasActiveTarget = true, nowMs = 212_000L)).isTrue()
        assertThat(tracker.isActivePollMode(hasActiveTarget = true, nowMs = 245_000L)).isFalse()
        assertThat(tracker.computePollIntervalMs(hasActiveTarget = true, nowMs = 245_000L))
            .isEqualTo(FallbackSignalTracker.IDLE_POLL_INTERVAL_MS)
    }

    @Test
    fun sessionDetector_ignoresTransientSystemUiAndImeOverlaysDuringActiveSession() {
        val pkgWithSystemUi = FallbackSessionDetector.reduceForegroundPackage(
            events = listOf(
                ForegroundUsageEvent(TargetApps.INSTAGRAM, UsageEvents.Event.ACTIVITY_RESUMED, 1_000L),
                ForegroundUsageEvent("com.android.systemui", UsageEvents.Event.ACTIVITY_RESUMED, 5_000L),
                ForegroundUsageEvent("com.android.systemui", UsageEvents.Event.ACTIVITY_PAUSED, 7_000L)
            ),
            previousPackage = null
        )
        assertThat(pkgWithSystemUi).isEqualTo(TargetApps.INSTAGRAM)

        val pkgWithIme = FallbackSessionDetector.reduceForegroundPackage(
            events = listOf(
                ForegroundUsageEvent(TargetApps.INSTAGRAM, UsageEvents.Event.ACTIVITY_RESUMED, 1_000L),
                ForegroundUsageEvent("com.google.android.inputmethod.latin", UsageEvents.Event.ACTIVITY_RESUMED, 5_000L)
            ),
            previousPackage = null
        )
        assertThat(pkgWithIme).isEqualTo(TargetApps.INSTAGRAM)
    }
}
