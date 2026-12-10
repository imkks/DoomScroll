package com.evertrail.doomscroll

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.evertrail.doomscroll.blocking.BlockDecision
import com.evertrail.doomscroll.blocking.BlockEngine
import com.evertrail.doomscroll.blocking.BlockStatus
import com.evertrail.doomscroll.blocking.MediaSilencer
import com.evertrail.doomscroll.blocking.OverlayLaunchState
import com.evertrail.doomscroll.blocking.TargetExitHelper
import com.evertrail.doomscroll.core.data.db.AntiScrollDatabase
import com.evertrail.doomscroll.core.data.db.entity.LockScheduleEntity
import com.evertrail.doomscroll.core.data.db.entity.UserBlockingConfigEntity
import com.evertrail.doomscroll.core.data.repository.BlockingRepository
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import com.evertrail.doomscroll.core.permission.PermissionChecker
import com.evertrail.doomscroll.counter.AccessibilityActionBus
import com.evertrail.doomscroll.counter.fallback.AudioPlaybackReelExtractor
import com.evertrail.doomscroll.counter.fallback.FallbackReelsCounterService
import com.evertrail.doomscroll.counter.fallback.FallbackTierController
import com.evertrail.doomscroll.detector.BrowserReelsDetector
import com.evertrail.doomscroll.detector.TargetApps
import com.evertrail.doomscroll.lock.D1LockAlarmScheduler
import com.evertrail.doomscroll.lock.D1LockController
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BugFixRegressionsTest {

    private lateinit var context: Context
    private lateinit var db: AntiScrollDatabase
    private lateinit var blockingRepository: BlockingRepository
    private lateinit var reelsRepository: ReelsRepository
    private lateinit var blockEngine: BlockEngine
    private lateinit var alarmScheduler: D1LockAlarmScheduler

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AntiScrollDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        blockingRepository = BlockingRepository(db.blockingConfigDao())
        reelsRepository = ReelsRepository(
            database = db,
            reelsEventDao = db.reelsEventDao(),
            dailySplitDao = db.dailySplitDao(),
            hourlySplitDao = db.hourlySplitDao()
        )
        blockEngine = BlockEngine(
            blockingRepository = blockingRepository,
            reelsRepository = reelsRepository,
            reelsEventDao = db.reelsEventDao()
        )
        alarmScheduler = D1LockAlarmScheduler(context, db.lockScheduleDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun chillPreset15mCooldown_isPreservedByBlockingRepository() = runTest {
        blockingRepository.saveConfig(
            UserBlockingConfigEntity(
                isBlockEnabled = true,
                reelsAllowedCount = 35,
                reelsAllowedValidForMillis = 60 * 60_000L,
                cooldownTimeInMillis = 15 * 60_000L
            )
        )

        val saved = blockingRepository.getConfig()
        assertThat(saved.cooldownTimeInMillis).isEqualTo(15 * 60_000L)
        assertThat(saved.reelsAllowedCount).isEqualTo(35)
    }

    @Test
    fun pauseBlocking_duringCooldown_resumesRemainingCooldownAfterPauseExpires() = runTest {
        val baseMs = ZonedDateTime.of(2026, 12, 9, 12, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        reelsRepository.refreshCurrentDate(baseMs)
        blockingRepository.saveConfig(
            UserBlockingConfigEntity(
                isBlockEnabled = true,
                reelsAllowedCount = 2,
                reelsAllowedValidForMillis = 30 * 60_000L,
                cooldownTimeInMillis = 120 * 60_000L
            )
        )

        reelsRepository.recordReelEvent(TargetApps.INSTAGRAM, baseMs + 1_000L, 1_000L)
        reelsRepository.recordReelEvent(TargetApps.INSTAGRAM, baseMs + 2_000L, 1_000L)
        reelsRepository.refreshCurrentDate(baseMs)

        // Limit reached at +5s -> 120m cooldown starts
        val triggerTimeMs = baseMs + 5_000L
        val exhausted = blockEngine.checkAndEnforce(triggerTimeMs)
        assertThat(exhausted.uiState.status).isEqualTo(BlockStatus.REELS_EXHAUSTED)
        assertThat(exhausted.decision).isEqualTo(BlockDecision.SHOW_REELS_EXHAUSTED)

        // Earn a 5m temporary pause during cooldown
        val pauseStartMs = triggerTimeMs + 60_000L
        blockEngine.pauseBlocking(durationMs = 5 * 60_000L, nowMs = pauseStartMs)
        assertThat(blockEngine.checkAndEnforce(pauseStartMs + 60_000L).uiState.status)
            .isEqualTo(BlockStatus.PAUSED)

        // After the 5m pause expires, remaining ~114m cooldown must still enforce REELS_EXHAUSTED
        val afterPauseMs = pauseStartMs + 5 * 60_000L + 1_000L
        val resumedCooldown = blockEngine.checkAndEnforce(afterPauseMs)
        assertThat(resumedCooldown.uiState.status).isEqualTo(BlockStatus.REELS_EXHAUSTED)
        assertThat(resumedCooldown.decision).isEqualTo(BlockDecision.SHOW_REELS_EXHAUSTED)

        // Only after full 120m cooldown expires does fresh quota open
        val afterCooldownMs = triggerTimeMs + 120 * 60_000L + 1_000L
        val recovered = blockEngine.checkAndEnforce(afterCooldownMs)
        assertThat(recovered.uiState.status).isEqualTo(BlockStatus.REELS_ALLOWED)
        assertThat(recovered.decision).isNull()
    }

    @Test
    fun reelsRepository_refreshCurrentDate_rollsOverTodayFlowsAtMidnight() = runTest {
        val localZone = ZoneId.systemDefault()
        val day1Ms = ZonedDateTime.of(2026, 12, 9, 23, 55, 0, 0, localZone).toInstant().toEpochMilli()
        val day2Ms = ZonedDateTime.of(2026, 12, 10, 0, 2, 0, 0, localZone).toInstant().toEpochMilli()

        reelsRepository.recordReelEvent(TargetApps.YOUTUBE, day1Ms, 2_000L)
        reelsRepository.refreshCurrentDate(day1Ms)
        assertThat(reelsRepository.observeTodayTotalCount().first()).isEqualTo(1)
        assertThat(reelsRepository.observeTodayDailySplits().first()).hasSize(1)

        reelsRepository.refreshCurrentDate(day2Ms)
        assertThat(reelsRepository.observeTodayTotalCount().first()).isEqualTo(0)
        assertThat(reelsRepository.observeTodayDailySplits().first()).isEmpty()
    }

    @Test
    fun targetExitHelper_launchesHomeIntentInFallbackModeAndDebounceStaysArmed() {
        val launchState = OverlayLaunchState(debounceMs = 1_500L)
        launchState.markAttempt(nowElapsedMs = 1_000L)
        assertThat(launchState.isActiveOrRecentlyLaunched(nowElapsedMs = 2_000L)).isTrue()
        assertThat(launchState.isActiveOrRecentlyLaunched(nowElapsedMs = 2_600L)).isFalse()

        val bus = AccessibilityActionBus()
        val silencer = MediaSilencer()
        TargetExitHelper.exitToHome(
            context = context,
            accessibilityActionBus = bus,
            mediaSilencer = silencer,
            fromForegroundActivity = false
        )

        val homeIntent = shadowOf(context as Application).nextStartedActivity
        assertThat(homeIntent).isNotNull()
        assertThat(homeIntent.action).isEqualTo(Intent.ACTION_MAIN)
        assertThat(homeIntent.categories).contains(Intent.CATEGORY_HOME)
    }

    @Test
    fun audioExtractor_countsDeviceVolumeZeroWhileRejectingClientMutedPreloads() {
        val samples = listOf(
            AudioAttributes.USAGE_MEDIA to
                "AudioPlaybackConfiguration piid:401 type:android.media.AudioTrack u/pid:10100/1 state:started mutedState:clientVolume",
            AudioAttributes.USAGE_MEDIA to
                "AudioPlaybackConfiguration piid:402 type:android.media.AudioTrack u/pid:10100/1 state:started mutedState:appOps",
            AudioAttributes.USAGE_MEDIA to
                "AudioPlaybackConfiguration piid:403 type:android.media.AudioTrack u/pid:10100/1 state:started mutedState:streamVolume",
            AudioAttributes.USAGE_MEDIA to
                "AudioPlaybackConfiguration piid:404 type:android.media.AudioTrack u/pid:10100/1 state:started mutedState:streamMute"
        )

        val result = AudioPlaybackReelExtractor.inspectPlaybackSamples(samples, targetUid = 10100)
        assertThat(result.unmutedStartedPiids).containsExactly("403", "404")
    }

    @Test
    fun browserDetector_excludesTikTokProfilesSearchAndExploreWhileDetectingVideos() {
        assertThat(BrowserReelsDetector.matchShortFormUrl("https://www.tiktok.com/@creator/video/7281928")).isNotNull()
        assertThat(BrowserReelsDetector.matchShortFormUrl("https://www.tiktok.com/foryou")).isNotNull()
        assertThat(BrowserReelsDetector.matchShortFormUrl("https://www.tiktok.com/t/ZT8abc123/")).isNotNull()

        assertThat(BrowserReelsDetector.matchShortFormUrl("https://www.tiktok.com/@creator")).isNull()
        assertThat(BrowserReelsDetector.matchShortFormUrl("https://www.tiktok.com/search?q=cats")).isNull()
        assertThat(BrowserReelsDetector.matchShortFormUrl("https://www.tiktok.com/explore")).isNull()
        assertThat(BrowserReelsDetector.matchShortFormUrl("https://www.tiktok.com/messages")).isNull()
    }

    @Test
    fun d1LockAlarmScheduler_schedulesMidnightTransitionsForAllDaySchedules() {
        val utc = ZoneOffset.UTC
        val mondayOnlyAllDay = LockScheduleEntity(
            id = 7L,
            label = "Monday Detox",
            startMinuteOfDay = 0,
            endMinuteOfDay = 0,
            daysOfWeekMask = D1LockController.dayBitFor(1), // Monday only
            isEnabled = true
        )

        // Sunday 14:00 -> next boundary is Monday 00:00 (lock starts)
        val sun1400 = ZonedDateTime.of(2026, 12, 6, 14, 0, 0, 0, utc).toInstant().toEpochMilli()
        val mon0000 = ZonedDateTime.of(2026, 12, 7, 0, 0, 0, 0, utc).toInstant().toEpochMilli()
        assertThat(alarmScheduler.computeNextBoundaryMs(listOf(mondayOnlyAllDay), sun1400, utc))
            .isEqualTo(mon0000)

        // Monday 10:00 -> next boundary is Tuesday 00:00 (lock ends)
        val mon1000 = ZonedDateTime.of(2026, 12, 7, 10, 0, 0, 0, utc).toInstant().toEpochMilli()
        val tue0000 = ZonedDateTime.of(2026, 12, 8, 0, 0, 0, 0, utc).toInstant().toEpochMilli()
        assertThat(alarmScheduler.computeNextBoundaryMs(listOf(mondayOnlyAllDay), mon1000, utc))
            .isEqualTo(tue0000)
    }

    @Test
    fun fallbackTierController_suppressesRequeueExtraWhenScheduledFromHealthWorker() {
        val prefs = com.evertrail.doomscroll.core.data.prefs.AppPreferences(context)
        val checker = PermissionChecker(context)
        val controller = FallbackTierController(prefs, checker)
        shadowOf(context as Application).clearStartedServices()

        controller.startFallback(context, scheduleHealthCheckOnFailure = false)

        val serviceIntent = shadowOf(context as Application).nextStartedService
        assertThat(serviceIntent).isNotNull()
        assertThat(serviceIntent.component?.className)
            .isEqualTo(FallbackReelsCounterService::class.java.name)
        assertThat(
            serviceIntent.getBooleanExtra(
                FallbackReelsCounterService.EXTRA_TRIGGER_HEALTH_CHECK_ON_DEFER,
                true
            )
        ).isFalse()

        val usageIntent = checker.usageStatsSettingsIntent()
        assertThat(usageIntent.action).isEqualTo(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    }
}
