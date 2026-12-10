package com.evertrail.doomscroll.e2e

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.media.AudioAttributes
import android.os.Process
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.evertrail.doomscroll.blocking.BlockDecision
import com.evertrail.doomscroll.blocking.BlockEngine
import com.evertrail.doomscroll.blocking.BlockStatus
import com.evertrail.doomscroll.core.data.db.AntiScrollDatabase
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.core.data.repository.BlockingRepository
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import com.evertrail.doomscroll.core.permission.PermissionChecker
import com.evertrail.doomscroll.core.permission.PermissionSnapshot
import com.evertrail.doomscroll.core.worker.PermissionHealthEvaluator
import com.evertrail.doomscroll.core.worker.PermissionHealthStatus
import com.evertrail.doomscroll.counter.AudioState
import com.evertrail.doomscroll.counter.AudioStateProvider
import com.evertrail.doomscroll.counter.ReelsAccessibilityService
import com.evertrail.doomscroll.counter.ReelsScrollManager
import com.evertrail.doomscroll.counter.RoomReelEventRecorder
import com.evertrail.doomscroll.counter.fallback.AudioPlaybackReelExtractor
import com.evertrail.doomscroll.counter.fallback.FallbackTierController
import com.evertrail.doomscroll.counter.fallback.MotionSwipeCounter
import com.evertrail.doomscroll.detector.TargetApps
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * End-to-end test covering Phase 6:
 * - AudioPlaybackConfiguration piid + mutedState extraction -> ReelsScrollManager -> Room -> BlockEngine
 * - Gyroscope MotionSwipeCounter debounce and handling-noise burst rejection
 * - Accessibility <-> Fallback tier handoff & PermissionHealthEvaluator states.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FallbackCounterAndHealthE2eTest {

    private lateinit var context: Context
    private lateinit var db: AntiScrollDatabase
    private lateinit var reelsRepository: ReelsRepository
    private lateinit var blockingRepository: BlockingRepository
    private lateinit var blockEngine: BlockEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AntiScrollDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        reelsRepository = ReelsRepository(
            database = db,
            reelsEventDao = db.reelsEventDao(),
            dailySplitDao = db.dailySplitDao(),
            hourlySplitDao = db.hourlySplitDao()
        )
        blockingRepository = BlockingRepository(db.blockingConfigDao())
        blockEngine = BlockEngine(
            blockingRepository = blockingRepository,
            reelsRepository = reelsRepository,
            reelsEventDao = db.reelsEventDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun fallbackAudioPiidPipeline_countsUnmutedMediaReelsAndTriggersBlocking() = runTest {
        val baseTimeMs = 1_760_300_000_000L
        val clock = { baseTimeMs + testScheduler.currentTime }

        blockingRepository.updateConfig {
            it.copy(isBlockEnabled = true, reelsAllowedCount = 2)
        }

        val scrollManager = ReelsScrollManager(
            recorder = RoomReelEventRecorder(reelsRepository),
            audioStateProvider = object : AudioStateProvider {
                override fun currentAudioState() = AudioState.SOUND_ON
            },
            scope = this,
            clockMs = clock
        )

        val playbackSamples = listOf(
            // Non-media notification -> ignored
            Pair(
                AudioAttributes.USAGE_NOTIFICATION,
                "AudioPlaybackConfiguration piid:101 type:android.media.AudioTrack mutedState:none"
            ),
            // Muted media track -> ignored
            Pair(
                AudioAttributes.USAGE_MEDIA,
                "AudioPlaybackConfiguration piid:102 type:android.media.AudioTrack mutedState:clientVolume"
            ),
            // Valid unmuted media reel #1
            Pair(
                AudioAttributes.USAGE_MEDIA,
                "AudioPlaybackConfiguration piid:103 type:android.media.AudioTrack mutedState:none"
            ),
            // Valid unmuted media reel #2 (no mutedState field on older API strings)
            Pair(
                AudioAttributes.USAGE_MEDIA,
                "AudioPlaybackConfiguration piid:104 type:android.media.AudioTrack"
            )
        )

        val extractedPiids = playbackSamples.mapNotNull { (usage, raw) ->
            AudioPlaybackReelExtractor.extractUnmutedPiidFromString(usage, raw)
        }
        assertThat(extractedPiids).containsExactly("103", "104").inOrder()

        for (piid in extractedPiids) {
            scrollManager.onReelSeen("audio_${TargetApps.INSTAGRAM}_$piid", TargetApps.INSTAGRAM)
            advanceTimeBy(1_000L)
            runCurrent()
        }

        val todayCount = reelsRepository.getTotalCountForDate(ReelsRepository.todayDateString(baseTimeMs))
        assertThat(todayCount).isEqualTo(2)

        val enforcement = blockEngine.checkAndEnforce(clock())
        assertThat(enforcement.uiState.status).isEqualTo(BlockStatus.REELS_EXHAUSTED)
        assertThat(enforcement.decision).isEqualTo(BlockDecision.SHOW_REELS_EXHAUSTED)
    }

    @Test
    fun motionSwipeCounter_filtersLowNoiseDebouncesAndRejectsHandlingBursts() {
        val counter = MotionSwipeCounter()
        var now = 10_000L

        // Below 0.25 threshold -> ignored
        assertThat(counter.onGyroSample(0.05f, 0.05f, 0.05f, now)).isFalse()

        // Spike #1 accepted
        assertThat(counter.onGyroSample(0.4f, 0f, 0f, now)).isTrue()

        // Within 1500ms debounce -> ignored
        assertThat(counter.onGyroSample(0.5f, 0f, 0f, now + 800L)).isFalse()

        // Spikes #2, #3, #4 spaced by 1600ms -> all accepted (<= 4 in 8000ms window)
        now += 1_600L
        assertThat(counter.onGyroSample(0.4f, 0f, 0f, now)).isTrue()
        now += 1_600L
        assertThat(counter.onGyroSample(0.4f, 0f, 0f, now)).isTrue()
        now += 1_600L
        assertThat(counter.onGyroSample(0.4f, 0f, 0f, now)).isTrue()

        // Spike #5 within 8000ms window -> >4 spikes -> handling burst rejected!
        now += 1_600L
        assertThat(counter.onGyroSample(0.6f, 0f, 0f, now)).isFalse()

        // After 9000ms quiet period -> window clears, next genuine swipe accepted again
        now += 9_000L
        assertThat(counter.onGyroSample(0.4f, 0f, 0f, now)).isTrue()
    }

    @Test
    fun tierHandoffAndPermissionHealth_evaluatesAllStatesCleanly() {
        val prefs = AppPreferences(context)
        val controller = FallbackTierController(prefs, PermissionChecker(context))

        // Accessibility connected -> fallback must NEVER run
        assertThat(controller.shouldRunFallback(accessibilityConnected = true)).isFalse()

        // Fallback disabled -> must not run
        prefs.fallbackCounterEnabled = false
        assertThat(controller.shouldRunFallback(accessibilityConnected = false)).isFalse()
        prefs.fallbackCounterEnabled = true

        // Health evaluator transitions
        val healthy = PermissionSnapshot(
            accessibilityEnabled = true,
            overlayGranted = true,
            usageStatsGranted = true,
            notificationsGranted = true,
            batteryOptimizationIgnored = true
        )
        assertThat(PermissionHealthEvaluator.evaluate(healthy, accessibilityConnected = true))
            .isEqualTo(PermissionHealthStatus.HEALTHY)

        // OS killed Accessibility while UsageStats is granted -> FALLBACK_ONLY
        assertThat(PermissionHealthEvaluator.evaluate(healthy, accessibilityConnected = false))
            .isEqualTo(PermissionHealthStatus.FALLBACK_ONLY)

        // Neither Accessibility nor UsageStats -> NO_TRACKING_PERMISSION
        val degraded = healthy.copy(accessibilityEnabled = false, usageStatsGranted = false)
        assertThat(PermissionHealthEvaluator.evaluate(degraded, accessibilityConnected = false))
            .isEqualTo(PermissionHealthStatus.NO_TRACKING_PERMISSION)

        // Cold-start 6s grace period when Accessibility is enabled in Settings but not yet bound
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        shadowOf(appOps).setMode(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
            AppOpsManager.MODE_ALLOWED
        )
        val serviceComponent = ComponentName(context, ReelsAccessibilityService::class.java).flattenToString()
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            serviceComponent
        )
        assertThat(
            controller.shouldRunFallback(
                accessibilityConnected = false,
                elapsedRealtimeMs = 10_000L,
                processStartElapsedMs = 8_000L // 2s < 6s grace
            )
        ).isFalse()
        assertThat(
            controller.shouldRunFallback(
                accessibilityConnected = false,
                elapsedRealtimeMs = 15_000L,
                processStartElapsedMs = 8_000L // 7s >= 6s grace
            )
        ).isTrue()
    }
}
