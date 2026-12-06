package com.evertrail.doomscroll.e2e

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.evertrail.doomscroll.bubble.FloatingBubbleController
import com.evertrail.doomscroll.core.data.db.AntiScrollDatabase
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.core.data.repository.BlockingRepository
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import com.evertrail.doomscroll.counter.AudioState
import com.evertrail.doomscroll.counter.AudioStateProvider
import com.evertrail.doomscroll.counter.ReelsScrollManager
import com.evertrail.doomscroll.counter.RoomReelEventRecorder
import com.evertrail.doomscroll.detector.InstagramTwoFieldStabilizer
import com.evertrail.doomscroll.detector.TargetApps
import com.evertrail.doomscroll.widget.WidgetSnapshotStore
import com.evertrail.doomscroll.widget.WidgetUpdater
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

/**
 * End-to-end pipeline test covering:
 * Detector stabilization -> ReelsScrollManager (750ms dwell + dedup + final dwell update)
 * -> real Room DB (reels_events + daily_reels_app_split + hourly_reels_split)
 * -> WidgetUpdater + WidgetSnapshotStore
 * -> FloatingBubbleController cooldown & overlay permission gating
 * -> Midnight date rollover widget reset.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CountingBubbleWidgetE2eTest {

    private lateinit var context: Context
    private lateinit var db: AntiScrollDatabase
    private lateinit var reelsRepository: ReelsRepository
    private lateinit var blockingRepository: BlockingRepository
    private lateinit var appPreferences: AppPreferences
    private lateinit var snapshotStore: WidgetSnapshotStore
    private lateinit var widgetUpdater: WidgetUpdater
    private lateinit var bubbleController: FloatingBubbleController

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
        appPreferences = AppPreferences(context)
        snapshotStore = WidgetSnapshotStore(context)
        widgetUpdater = WidgetUpdater(
            context = context,
            reelsRepository = reelsRepository,
            blockingRepository = blockingRepository,
            snapshotStore = snapshotStore
        )
        bubbleController = FloatingBubbleController(appPreferences)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun fullPipeline_detectCountPersistUpdateWidgetAndRolloverMidnight() = runTest {
        val baseTimeMs = 1_760_000_000_000L
        val clock = { baseTimeMs + testScheduler.currentTime }

        blockingRepository.updateConfig {
            it.copy(isBlockEnabled = true, reelsAllowedCount = 15)
        }

        val stabilizer = InstagramTwoFieldStabilizer(clockMs = clock)
        val recorder = RoomReelEventRecorder(reelsRepository)
        val scrollManager = ReelsScrollManager(
            recorder = recorder,
            audioStateProvider = object : AudioStateProvider {
                override fun currentAudioState() = AudioState.SOUND_ON
            },
            scope = this,
            clockMs = clock
        )

        // 1. User opens Instagram Reels: Reel #1 stabilizes and is watched for 65 seconds
        val reel1 = stabilizer.update("hash_1", "first viral clip")!!
        val videoId1 = "ig_${reel1.descHash}_${reel1.caption.take(20)}"
        assertThat(scrollManager.onReelSeen(videoId1, TargetApps.INSTAGRAM)).isTrue()

        // After 750ms it counts into Room
        advanceTimeBy(750L)
        runCurrent()
        assertThat(scrollManager.liveState.value.todayReelCount).isEqualTo(1)

        // Watch rest of 65s
        advanceTimeBy(64_250L)
        runCurrent()

        // 2. Async Instagram recycle: caption changes first, then hash catches up -> counts as ONLY 1 new reel
        val reel2a = stabilizer.update("hash_1", "second funny clip")!!
        val reel2b = stabilizer.update("hash_2", "second funny clip")!!
        assertThat(reel2b).isEqualTo(reel2a)

        val videoId2 = "ig_${reel2a.descHash}_${reel2a.caption.take(20)}"
        scrollManager.onReelSeen(videoId2, TargetApps.INSTAGRAM)

        // User scrolls away quickly (<750ms) -> Reel #2 must NOT be counted
        advanceTimeBy(300L)
        runCurrent()

        // 3. Switches to YouTube Shorts and watches for 60 seconds
        scrollManager.onReelSeen("yt_ch_creator_short", TargetApps.YOUTUBE)
        advanceTimeBy(60_000L)
        runCurrent()

        // 4. Leaves app -> ends session and finalizes dwell duration in Room
        val summary = scrollManager.endSession()
        assertThat(summary).isNotNull()
        assertThat(summary!!.totalReels).isEqualTo(2)
        assertThat(summary.apps).containsExactly(TargetApps.INSTAGRAM, TargetApps.YOUTUBE)

        // 5. Verify Room daily & hourly tables reflect exact counts & final watch duration
        val day1Date = ReelsRepository.todayDateString(baseTimeMs)
        val splits = reelsRepository.observeDailySplits(day1Date).first()
        assertThat(splits).hasSize(2)
        val igSplit = splits.first { it.appId == TargetApps.INSTAGRAM }
        val ytSplit = splits.first { it.appId == TargetApps.YOUTUBE }
        assertThat(igSplit.reelCount).isEqualTo(1)
        assertThat(igSplit.viewDurationMs).isEqualTo(65_000L)
        assertThat(ytSplit.reelCount).isEqualTo(1)
        assertThat(ytSplit.viewDurationMs).isEqualTo(60_000L)

        // 6. Refresh Glance widget snapshot and assert exact persisted values
        val day1Snapshot = widgetUpdater.refreshNow(nowMs = clock())
        assertThat(day1Snapshot.statsDate).isEqualTo(day1Date)
        assertThat(day1Snapshot.todayCount).isEqualTo(2)
        assertThat(day1Snapshot.todayWatchMinutes).isEqualTo(2) // (65s + 60s) = 125s -> 2 min
        assertThat(day1Snapshot.isBlockEnabled).isTrue()
        assertThat(day1Snapshot.allowedLimit).isEqualTo(15)
        assertThat(snapshotStore.read()).isEqualTo(day1Snapshot)

        // 7. Midnight rollover (+24h): widget resets to 0 for new date while day 1 data stays in Room
        val nextDayMs = baseTimeMs + 24 * 60 * 60_000L
        val day2Snapshot = widgetUpdater.refreshNow(nowMs = nextDayMs)
        assertThat(day2Snapshot.statsDate).isEqualTo(ReelsRepository.todayDateString(nextDayMs))
        assertThat(day2Snapshot.todayCount).isEqualTo(0)
        assertThat(day2Snapshot.todayWatchMinutes).isEqualTo(0)
        assertThat(reelsRepository.getTotalCountForDate(day1Date)).isEqualTo(2)
    }

    @Test
    fun floatingBubbleLifecycle_respectsOverlayPermissionToggleAndHideCooldown() {
        val now = 10_000_000L

        // Without overlay permission -> cannot show
        ShadowSettings.setCanDrawOverlays(false)
        assertThat(bubbleController.canShowNow(context, now)).isFalse()

        // Grant overlay permission -> can show
        ShadowSettings.setCanDrawOverlays(true)
        assertThat(bubbleController.canShowNow(context, now)).isTrue()

        // User disables bubble in settings -> cannot show
        appPreferences.floatingBubbleEnabled = false
        assertThat(bubbleController.canShowNow(context, now)).isFalse()
        appPreferences.floatingBubbleEnabled = true

        // User dismisses bubble for 30m cooldown -> blocked until cooldown expires
        bubbleController.dismissForCooldown(context, cooldownMs = 30 * 60_000L, nowMs = now)
        assertThat(bubbleController.canShowNow(context, now + 10 * 60_000L)).isFalse()
        assertThat(bubbleController.canShowNow(context, now + 30 * 60_000L)).isTrue()

        // Manual clear cooldown immediately restores eligibility
        bubbleController.dismissForCooldown(context, cooldownMs = 30 * 60_000L, nowMs = now)
        bubbleController.clearHideCooldown()
        assertThat(bubbleController.canShowNow(context, now + 1_000L)).isTrue()
    }
}
