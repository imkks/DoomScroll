package com.evertrail.doomscroll.e2e

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.evertrail.doomscroll.blocking.BlockDecision
import com.evertrail.doomscroll.blocking.BlockEngine
import com.evertrail.doomscroll.blocking.BlockOverlayLauncher
import com.evertrail.doomscroll.blocking.BlockReelsOverlayActivity
import com.evertrail.doomscroll.blocking.BlockStatus
import com.evertrail.doomscroll.bubble.FloatingBubbleController
import com.evertrail.doomscroll.core.data.db.AntiScrollDatabase
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.core.data.repository.BlockingRepository
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import com.evertrail.doomscroll.counter.AudioState
import com.evertrail.doomscroll.counter.AudioStateProvider
import com.evertrail.doomscroll.counter.ReelsScrollManager
import com.evertrail.doomscroll.counter.RoomReelEventRecorder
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
 * End-to-end test covering the full blocking enforcement lifecycle:
 * Counting via ReelsScrollManager -> 5-reels-left warning (once per cycle)
 * -> hitting quota -> Room cooldown persistence -> BlockOverlayLauncher & launch debounce
 * -> cooldown expiry fresh window -> hard block -> temporary pause -> expiry.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BlockingEnforcementE2eTest {

    private lateinit var context: Context
    private lateinit var db: AntiScrollDatabase
    private lateinit var reelsRepository: ReelsRepository
    private lateinit var blockingRepository: BlockingRepository
    private lateinit var blockEngine: BlockEngine
    private lateinit var overlayLauncher: BlockOverlayLauncher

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
        overlayLauncher = BlockOverlayLauncher(
            floatingBubbleController = FloatingBubbleController(AppPreferences(context)),
            mediaSilencer = com.evertrail.doomscroll.blocking.MediaSilencer()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun fullBlockingLifecycle_warningQuotaCooldownHardBlockPauseAndOverlayLaunch() = runTest {
        val baseTimeMs = 1_760_100_000_000L
        val clock = { baseTimeMs + testScheduler.currentTime }

        // Configure blocking: 6 reels allowed / 30m window / 120m cooldown
        blockingRepository.updateConfig {
            it.copy(
                isBlockEnabled = true,
                reelsAllowedCount = 6,
                reelsAllowedValidForMillis = 30 * 60_000L,
                cooldownTimeInMillis = 120 * 60_000L
            )
        }

        val scrollManager = ReelsScrollManager(
            recorder = RoomReelEventRecorder(reelsRepository),
            audioStateProvider = object : AudioStateProvider {
                override fun currentAudioState() = AudioState.SOUND_ON
            },
            scope = this,
            clockMs = clock
        )

        // 1. Watch Reel #1 (750ms dwell) -> 5 remaining -> triggers 5-reels-left warning ONCE
        scrollManager.onReelSeen("ig_1", TargetApps.INSTAGRAM)
        advanceTimeBy(1_000L)
        runCurrent()

        val afterReel1 = blockEngine.checkAndEnforce(clock())
        assertThat(afterReel1.uiState.status).isEqualTo(BlockStatus.REELS_ALLOWED)
        assertThat(afterReel1.uiState.remainingReels).isEqualTo(5)
        assertThat(afterReel1.decision).isNull()
        assertThat(afterReel1.shouldWarnFiveReelsLeft).isTrue()

        // Second check in same cycle must NOT re-trigger warning
        val repeatCheck = blockEngine.checkAndEnforce(clock())
        assertThat(repeatCheck.shouldWarnFiveReelsLeft).isFalse()

        // 2. Watch Reels #2..#6 -> hits limit of 6
        for (i in 2..6) {
            scrollManager.onReelSeen("ig_$i", TargetApps.INSTAGRAM)
            advanceTimeBy(1_000L)
            runCurrent()
        }

        val atLimit = blockEngine.checkAndEnforce(clock())
        assertThat(atLimit.uiState.status).isEqualTo(BlockStatus.REELS_EXHAUSTED)
        assertThat(atLimit.decision).isEqualTo(BlockDecision.SHOW_REELS_EXHAUSTED)
        assertThat(blockingRepository.getConfig().blockStartTimestamp).isEqualTo(clock())

        // 3. Launch overlay and verify intent + 1500ms debounce prevents duplicate launches
        val launchedFirst = overlayLauncher.launch(context, TargetApps.INSTAGRAM, atLimit.decision!!)
        assertThat(launchedFirst).isTrue()

        val startedIntent = shadowOf(context as Application).nextStartedActivity
        assertThat(startedIntent.component?.className)
            .isEqualTo(BlockReelsOverlayActivity::class.java.name)
        assertThat(startedIntent.getStringExtra(BlockReelsOverlayActivity.EXTRA_SOURCE_APP_ID))
            .isEqualTo(TargetApps.INSTAGRAM)
        assertThat(startedIntent.getStringExtra(BlockReelsOverlayActivity.EXTRA_DECISION))
            .isEqualTo(BlockDecision.SHOW_REELS_EXHAUSTED.name)

        // Immediate retry is debounced
        assertThat(overlayLauncher.launch(context, TargetApps.INSTAGRAM, atLimit.decision!!)).isFalse()

        // 4. Mid-cooldown (+30m) -> still exhausted & blocked
        advanceTimeBy(30 * 60_000L)
        val midCooldown = blockEngine.checkAndEnforce(clock())
        assertThat(midCooldown.uiState.status).isEqualTo(BlockStatus.REELS_EXHAUSTED)
        assertThat(midCooldown.decision).isEqualTo(BlockDecision.SHOW_REELS_EXHAUSTED)

        // 5. Cooldown expires (+90m more = 120m total) -> fresh quota window opens
        advanceTimeBy(90 * 60_000L)
        val afterCooldown = blockEngine.checkAndEnforce(clock())
        assertThat(afterCooldown.uiState.status).isEqualTo(BlockStatus.REELS_ALLOWED)
        assertThat(afterCooldown.uiState.remainingReels).isEqualTo(6)
        assertThat(afterCooldown.decision).isNull()

        // 6. Hard block overrides allowed quota immediately
        blockEngine.activateHardBlock(durationMs = 15 * 60_000L, nowMs = clock())
        val duringHardBlock = blockEngine.checkAndEnforce(clock())
        assertThat(duringHardBlock.uiState.status).isEqualTo(BlockStatus.BLOCK_ACTIVE)
        assertThat(duringHardBlock.decision).isEqualTo(BlockDecision.SHOW_BLOCK_ACTIVE)

        // 7. Temporary pause (5m) overrides block, then expires cleanly
        blockEngine.pauseBlocking(durationMs = 5 * 60_000L, nowMs = clock())
        val duringPause = blockEngine.checkAndEnforce(clock())
        assertThat(duringPause.uiState.status).isEqualTo(BlockStatus.PAUSED)
        assertThat(duringPause.decision).isNull()

        // After 5m pause expires, remaining 10m of hard block resumes
        advanceTimeBy(5 * 60_000L)
        val afterPause = blockEngine.checkAndEnforce(clock())
        assertThat(afterPause.uiState.status).isEqualTo(BlockStatus.BLOCK_ACTIVE)
        assertThat(afterPause.decision).isEqualTo(BlockDecision.SHOW_BLOCK_ACTIVE)

        // 8. Disabling blocking clears all enforcement
        blockEngine.disableBlocking()
        val afterDisable = blockEngine.checkAndEnforce(clock())
        assertThat(afterDisable.uiState.status).isEqualTo(BlockStatus.NOT_SETUP)
        assertThat(afterDisable.decision).isNull()
    }
}
