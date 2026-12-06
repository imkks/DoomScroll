package com.evertrail.doomscroll.e2e

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.evertrail.doomscroll.core.data.db.AntiScrollDatabase
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import com.evertrail.doomscroll.counter.AudioState
import com.evertrail.doomscroll.counter.SessionSummary
import com.evertrail.doomscroll.detector.TargetApps
import com.evertrail.doomscroll.engagement.LimitStreakTracker
import com.evertrail.doomscroll.engagement.PaceNudgeEvaluator
import com.evertrail.doomscroll.engagement.SealedGuessManager
import com.evertrail.doomscroll.engagement.StatsCalculator
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * End-to-end test covering Phase 7:
 * - Multi-day StatsCalculator (7d totals, Rot Score, peak scrolling hour)
 * - LimitStreakTracker consecutive under-limit days & break on over-limit day
 * - PaceNudgeEvaluator velocity trigger & 30m anti-spam cooldown
 * - SealedGuessManager seal -> reveal -> beatGuess persistence
 * - 30-day raw reels_events pruning preserving historical daily splits.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StatsStreakEngagementE2eTest {

    private lateinit var context: Context
    private lateinit var db: AntiScrollDatabase
    private lateinit var reelsRepository: ReelsRepository
    private lateinit var appPreferences: AppPreferences
    private lateinit var streakTracker: LimitStreakTracker
    private lateinit var statsCalculator: StatsCalculator
    private lateinit var paceNudgeEvaluator: PaceNudgeEvaluator
    private lateinit var sealedGuessManager: SealedGuessManager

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
        appPreferences = AppPreferences(context)
        streakTracker = LimitStreakTracker(reelsRepository, appPreferences)
        statsCalculator = StatsCalculator(reelsRepository, appPreferences, streakTracker)
        paceNudgeEvaluator = PaceNudgeEvaluator(context)
        sealedGuessManager = SealedGuessManager(db.sealedGuessDao(), reelsRepository)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun fullStatsStreakSealedGuessAndPruneFlow_worksEndToEnd() = runTest {
        val zone = java.time.ZoneId.systemDefault()
        appPreferences.dailyLimitGoal = 10

        val todayNoon = ZonedDateTime.of(2026, 12, 6, 14, 0, 0, 0, zone)
        val todayEvening = ZonedDateTime.of(2026, 12, 6, 21, 15, 0, 0, zone)
        val dayMinus1 = todayNoon.minusDays(1)
        val dayMinus2 = todayNoon.minusDays(2)
        val dayMinus3 = todayNoon.minusDays(3)
        val dayMinus40 = todayNoon.minusDays(40)

        // Day -40: 2 old reels (raw events will be pruned, daily split remains!)
        repeat(2) {
            reelsRepository.recordReelEvent(
                TargetApps.TIKTOK_MUSICAL,
                dayMinus40.toInstant().toEpochMilli() + it * 1_000L,
                5_000L
            )
        }

        // Day -3: 12 reels (> goal 10 -> breaks streak before Day -2)
        repeat(12) {
            reelsRepository.recordReelEvent(
                TargetApps.INSTAGRAM,
                dayMinus3.toInstant().toEpochMilli() + it * 1_000L,
                3_000L
            )
        }

        // Day -2: 6 reels (<= 10 -> streak day 1)
        repeat(6) {
            reelsRepository.recordReelEvent(
                TargetApps.YOUTUBE,
                dayMinus2.toInstant().toEpochMilli() + it * 1_000L,
                4_000L
            )
        }

        // Day -1: 8 reels (<= 10 -> streak day 2)
        repeat(8) {
            reelsRepository.recordReelEvent(
                TargetApps.INSTAGRAM,
                dayMinus1.toInstant().toEpochMilli() + it * 1_000L,
                4_000L
            )
        }

        // Today: 2 reels at 14:00 + 5 reels at 21:15 = 7 reels (peak hour = 21, Rot Score = 70)
        repeat(2) {
            reelsRepository.recordReelEvent(
                TargetApps.YOUTUBE,
                todayNoon.toInstant().toEpochMilli() + it * 1_000L,
                10_000L
            )
        }
        repeat(5) {
            reelsRepository.recordReelEvent(
                TargetApps.INSTAGRAM,
                todayEvening.toInstant().toEpochMilli() + it * 1_000L,
                10_000L
            )
        }

        val nowMs = todayEvening.plusMinutes(5).toInstant().toEpochMilli()

        // 1. Verify StatsCalculator & LimitStreakTracker
        val weekly = statsCalculator.computeWeeklyStats(nowMs = nowMs, zoneId = zone)
        assertThat(weekly.totalReels7d).isEqualTo(12 + 6 + 8 + 7)
        assertThat(weekly.todayRotScore).isEqualTo(70)
        assertThat(weekly.todayPeakHour).isEqualTo(21)
        assertThat(weekly.limitStreakDays).isEqualTo(2)

        // 2. Verify Sealed Guess seal -> reveal -> beatGuess
        sealedGuessManager.sealGuess(guessedCount = 10, nowMs = todayNoon.toInstant().toEpochMilli())
        val revealed = sealedGuessManager.revealToday(nowMs = nowMs)
        assertThat(revealed).isNotNull()
        assertThat(revealed!!.guessedCount).isEqualTo(10)
        assertThat(revealed.actualCount).isEqualTo(7)
        assertThat(revealed.beatGuess).isTrue()
        assertThat(sealedGuessManager.getTodayGuess(nowMs)?.revealedAtMs).isEqualTo(nowMs)

        // 3. Verify 30-day event pruning deletes Day -40 raw events while keeping daily splits
        val cutoff = nowMs - TimeUnit.DAYS.toMillis(30L)
        val pruned = reelsRepository.pruneEventsOlderThan(cutoff)
        assertThat(pruned).isEqualTo(2)
        val oldDate = ReelsRepository.todayDateString(dayMinus40.toInstant().toEpochMilli())
        assertThat(reelsRepository.getTotalCountForDate(oldDate)).isEqualTo(2)
    }

    @Test
    fun paceNudgeEvaluator_triggersOnFastOrLongSessionAndRespectsCooldown() {
        val t0 = 1_760_400_000_000L

        // Short calm session -> no nudge
        val calm = SessionSummary(
            totalReels = 4,
            sessionStartMs = t0 - 3 * 60_000L,
            sessionDurationMs = 3 * 60_000L,
            apps = setOf(TargetApps.YOUTUBE),
            audioCounts = mapOf(AudioState.SOUND_ON to 4)
        )
        assertThat(paceNudgeEvaluator.evaluate(calm, t0).shouldNotify).isFalse()

        // Fast pace session (12 reels in 5 minutes) -> triggers nudge
        val fast = SessionSummary(
            totalReels = 12,
            sessionStartMs = t0 - 5 * 60_000L,
            sessionDurationMs = 5 * 60_000L,
            apps = setOf(TargetApps.INSTAGRAM),
            audioCounts = mapOf(AudioState.SOUND_ON to 12)
        )
        val firstNudge = paceNudgeEvaluator.evaluate(fast, t0)
        assertThat(firstNudge.shouldNotify).isTrue()
        assertThat(firstNudge.message).contains("12 reels")

        // Another binge 10 minutes later -> suppressed by 30m cooldown
        assertThat(paceNudgeEvaluator.evaluate(fast, t0 + 10 * 60_000L).shouldNotify).isFalse()

        // After 31 minutes -> cooldown expired -> triggers again
        assertThat(paceNudgeEvaluator.evaluate(fast, t0 + 31 * 60_000L).shouldNotify).isTrue()
    }
}
