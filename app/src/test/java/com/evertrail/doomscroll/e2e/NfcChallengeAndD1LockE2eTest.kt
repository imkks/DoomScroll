package com.evertrail.doomscroll.e2e

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.evertrail.doomscroll.blocking.BlockDecision
import com.evertrail.doomscroll.blocking.BlockEngine
import com.evertrail.doomscroll.blocking.BlockStatus
import com.evertrail.doomscroll.blocking.challenge.ChallengeProgressEvaluator
import com.evertrail.doomscroll.blocking.challenge.DeviceChallengeCapabilities
import com.evertrail.doomscroll.blocking.challenge.UnlockChallenge
import com.evertrail.doomscroll.blocking.challenge.UnlockChallengeSelector
import com.evertrail.doomscroll.bubble.FloatingBubbleController
import com.evertrail.doomscroll.core.data.db.AntiScrollDatabase
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.core.data.repository.BlockingRepository
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import com.evertrail.doomscroll.detector.TargetApps
import com.evertrail.doomscroll.lock.D1LockAlarmScheduler
import com.evertrail.doomscroll.lock.D1LockController
import com.evertrail.doomscroll.lock.D1LockDecision
import com.evertrail.doomscroll.lock.D1LockOverlayActivity
import com.evertrail.doomscroll.lock.D1LockOverlayLauncher
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * End-to-end test covering Phase 5:
 * - D1 Lock schedules (daytime, overnight wrap-around, day-of-week mask, pause/re-lock)
 * - D1LockOverlayLauncher intent + debounce
 * - D1LockAlarmScheduler exact boundary computation & AlarmManager registration
 * - All 6 physical fallback unlock challenges gating BlockEngine pause/unlock.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NfcChallengeAndD1LockE2eTest {

    private lateinit var context: Context
    private lateinit var db: AntiScrollDatabase
    private lateinit var d1LockController: D1LockController
    private lateinit var alarmScheduler: D1LockAlarmScheduler
    private lateinit var d1OverlayLauncher: D1LockOverlayLauncher
    private lateinit var blockEngine: BlockEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AntiScrollDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        d1LockController = D1LockController(db.lockScheduleDao())
        alarmScheduler = D1LockAlarmScheduler(context, db.lockScheduleDao())
        d1OverlayLauncher = D1LockOverlayLauncher(
            floatingBubbleController = FloatingBubbleController(AppPreferences(context)),
            mediaSilencer = com.evertrail.doomscroll.blocking.MediaSilencer()
        )
        blockEngine = BlockEngine(
            blockingRepository = BlockingRepository(db.blockingConfigDao()),
            reelsRepository = ReelsRepository(
                database = db,
                reelsEventDao = db.reelsEventDao(),
                dailySplitDao = db.dailySplitDao(),
                hourlySplitDao = db.hourlySplitDao()
            ),
            reelsEventDao = db.reelsEventDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun d1LockOvernightSchedule_enforcesLaunchesOverlayPausesAndSchedulesAlarm() = runTest {
        val utc = ZoneOffset.UTC
        // Weekdays only (Mon=1 .. Fri=16 -> mask 0b0011111)
        val weekdaysMask = 0b0011111
        val scheduleId = d1LockController.addSchedule(
            label = "Bedtime Lock",
            startMinuteOfDay = 22 * 60,
            endMinuteOfDay = 7 * 60,
            daysOfWeekMask = weekdaysMask
        )

        // Monday 2026-12-07 21:59 UTC -> unlocked
        val mon2159 = ZonedDateTime.of(2026, 12, 7, 21, 59, 0, 0, utc).toInstant().toEpochMilli()
        assertThat(d1LockController.checkLock(mon2159, utc)).isEqualTo(D1LockDecision.Unlocked)

        // Alarm scheduler should schedule exact next boundary at Monday 22:00 UTC
        val mon2200 = ZonedDateTime.of(2026, 12, 7, 22, 0, 0, 0, utc).toInstant().toEpochMilli()
        val scheduledTrigger = alarmScheduler.rescheduleNextBoundary(mon2159, utc)
        assertThat(scheduledTrigger).isEqualTo(mon2200)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        assertThat(shadowOf(alarmManager).nextScheduledAlarm?.triggerAtTime).isEqualTo(mon2200)

        // Monday 22:30 UTC -> LOCKED
        val mon2230 = ZonedDateTime.of(2026, 12, 7, 22, 30, 0, 0, utc).toInstant().toEpochMilli()
        val lockedMon = d1LockController.checkLock(mon2230, utc)
        assertThat(lockedMon).isInstanceOf(D1LockDecision.Locked::class.java)

        // Launch D1 overlay & verify intent + debounce
        val schedule = (lockedMon as D1LockDecision.Locked).schedule
        val launched = d1OverlayLauncher.launch(
            context = context,
            sourceAppId = TargetApps.YOUTUBE,
            scheduleLabel = schedule.label,
            endMinuteOfDay = schedule.endMinuteOfDay,
            scheduleId = scheduleId
        )
        assertThat(launched).isTrue()
        val intent = shadowOf(context as Application).nextStartedActivity
        assertThat(intent.component?.className).isEqualTo(D1LockOverlayActivity::class.java.name)
        assertThat(intent.getStringExtra(D1LockOverlayActivity.EXTRA_SCHEDULE_LABEL))
            .isEqualTo("Bedtime Lock")
        assertThat(
            d1OverlayLauncher.launch(context, TargetApps.YOUTUBE, schedule.label, schedule.endMinuteOfDay, scheduleId)
        ).isFalse()

        // Tuesday 03:00 UTC (overnight carry-over from Monday) -> still LOCKED
        val tue0300 = ZonedDateTime.of(2026, 12, 8, 3, 0, 0, 0, utc).toInstant().toEpochMilli()
        assertThat(d1LockController.checkLock(tue0300, utc)).isInstanceOf(D1LockDecision.Locked::class.java)

        // Pause schedule for 10 min at Tuesday 03:00 -> UNLOCKED at 03:05, re-LOCKED at 03:11
        assertThat(d1LockController.pauseActiveSchedule(10 * 60_000L, tue0300, utc)).isTrue()
        assertThat(d1LockController.checkLock(tue0300 + 5 * 60_000L, utc)).isEqualTo(D1LockDecision.Unlocked)
        assertThat(d1LockController.checkLock(tue0300 + 11 * 60_000L, utc))
            .isInstanceOf(D1LockDecision.Locked::class.java)

        // Tuesday 07:00 UTC -> window ended -> UNLOCKED
        val tue0700 = ZonedDateTime.of(2026, 12, 8, 7, 0, 0, 0, utc).toInstant().toEpochMilli()
        assertThat(d1LockController.checkLock(tue0700, utc)).isEqualTo(D1LockDecision.Unlocked)

        // Saturday 2026-12-12 23:00 UTC -> weekend bit unset -> UNLOCKED
        val sat2300 = ZonedDateTime.of(2026, 12, 12, 23, 0, 0, 0, utc).toInstant().toEpochMilli()
        assertThat(d1LockController.checkLock(sat2300, utc)).isEqualTo(D1LockDecision.Unlocked)
    }

    @Test
    fun physicalUnlockChallenges_verifyAllSixAndUnlockHardBlock() = runTest {
        val now = 1_760_200_000_000L
        blockEngine.activateHardBlock(durationMs = 30 * 60_000L, nowMs = now)
        assertThat(blockEngine.checkAndEnforce(now).decision).isEqualTo(BlockDecision.SHOW_BLOCK_ACTIVE)

        // 1. PHONE_JAIL: face-down resets if lifted early, completes after continuous 10s
        val phoneJail = ChallengeProgressEvaluator(UnlockChallenge.PHONE_JAIL)
        phoneJail.onAccelerometerZ(-9.6f, now)
        assertThat(phoneJail.onAccelerometerZ(-9.6f, now + 5_000L).isCompleted).isFalse()
        // Pick up phone -> resets hold
        assertThat(phoneJail.onAccelerometerZ(0.5f, now + 6_000L).currentUnits).isEqualTo(0)
        // Put face-down for full 10s
        phoneJail.onAccelerometerZ(-9.4f, now + 7_000L)
        assertThat(phoneJail.onAccelerometerZ(-9.4f, now + 17_000L).isCompleted).isTrue()

        // 2. FOREHEAD_SCAN: proximity covered for 5s
        val proximity = ChallengeProgressEvaluator(UnlockChallenge.FOREHEAD_SCAN)
        proximity.onProximity(0f, 5f, now)
        assertThat(proximity.onProximity(0f, 5f, now + 5_000L).isCompleted).isTrue()

        // 3. WALK_STEPS: cumulative step counter delta of 15
        val walk = ChallengeProgressEvaluator(UnlockChallenge.WALK_STEPS)
        walk.onStepCounterTotal(1000f, now)
        assertThat(walk.onStepCounterTotal(1010f, now + 5_000L).isCompleted).isFalse()
        assertThat(walk.onStepCounterTotal(1015f, now + 8_000L).isCompleted).isTrue()

        // 4. JUMP_COUNT: rapid spikes within 400ms debounced, 5 spaced jumps complete
        val jump = ChallengeProgressEvaluator(UnlockChallenge.JUMP_COUNT)
        var t = now
        jump.onLinearAccelY(14f, t)
        jump.onLinearAccelY(15f, t + 100L) // debounced
        assertThat(jump.currentProgress(t + 100L).currentUnits).isEqualTo(1)
        repeat(4) {
            t += 500L
            jump.onLinearAccelY(14f, t)
        }
        assertThat(jump.currentProgress(t).isCompleted).isTrue()

        // 5. THUMB_DETOX: 10s continuous press
        val thumb = ChallengeProgressEvaluator(UnlockChallenge.THUMB_DETOX)
        thumb.onThumbHoldState(true, now)
        assertThat(thumb.currentProgress(now + 10_000L).isCompleted).isTrue()

        // 6. SCROLL: 20 manual friction steps
        val scroll = ChallengeProgressEvaluator(UnlockChallenge.SCROLL)
        repeat(19) { scroll.onManualStep(now) }
        assertThat(scroll.currentProgress(now).isCompleted).isFalse()
        val scrollDone = scroll.onManualStep(now)
        assertThat(scrollDone.isCompleted).isTrue()

        // Gate verified -> pause blocking in Room -> BlockEngine unlocks
        blockEngine.pauseBlocking(durationMs = 5 * 60_000L, nowMs = now)
        val afterGate = blockEngine.checkAndEnforce(now)
        assertThat(afterGate.uiState.status).isEqualTo(BlockStatus.PAUSED)
        assertThat(afterGate.decision).isNull()
    }

    @Test
    fun smartUnlockChallengeSelector_excludesNfcByDefaultFiltersSensorsQuietHoursAndNoRepeats() {
        val prefs = AppPreferences(context)
        prefs.lastUnlockChallengeKey = ""
        prefs.nfcTagPreferred = false
        val selector = UnlockChallengeSelector(prefs)

        // 1. Even with NFC hardware READY, nfcPreferred = false EXCLUDES NFC from auto-assignment
        val fullCapsNoNfcOptIn = DeviceChallengeCapabilities(
            hasAccelerometer = true,
            hasProximity = true,
            hasStepSensor = true,
            hasLinearAcceleration = true,
            nfcReady = true,
            nfcPreferred = false
        )
        val rng = kotlin.random.Random(42)
        var previous: UnlockChallenge? = null
        repeat(15) {
            val picked = selector.pickInitial(fullCapsNoNfcOptIn, hourOfDay = 14, random = rng)
            assertThat(picked).isNotEqualTo(UnlockChallenge.NFC)
            if (previous != null) {
                // Non-repeating across consecutive unlocks
                assertThat(picked).isNotEqualTo(previous)
            }
            previous = picked
        }

        // 2. Quiet hours (10 PM - 7 AM) never assign active movement challenges (Walk Steps / Jumps)
        val nightEligible = selector.eligiblePhysicalChallenges(fullCapsNoNfcOptIn, hourOfDay = 23)
        assertThat(nightEligible).doesNotContain(UnlockChallenge.WALK_STEPS)
        assertThat(nightEligible).doesNotContain(UnlockChallenge.JUMP_COUNT)
        assertThat(nightEligible).containsAtLeast(
            UnlockChallenge.THUMB_DETOX,
            UnlockChallenge.PHONE_JAIL,
            UnlockChallenge.FOREHEAD_SCAN,
            UnlockChallenge.SCROLL
        )

        // 3. Hardware-limited device only assigns sensor-free challenges (zero "Sensor unavailable" errors)
        val bareDeviceCaps = DeviceChallengeCapabilities(
            hasAccelerometer = false,
            hasProximity = false,
            hasStepSensor = false,
            hasLinearAcceleration = false,
            nfcReady = false,
            nfcPreferred = false
        )
        assertThat(selector.eligiblePhysicalChallenges(bareDeviceCaps, hourOfDay = 12))
            .containsExactly(UnlockChallenge.THUMB_DETOX, UnlockChallenge.SCROLL)

        // 4. Explicit NFC opt-in prioritizes NFC initially, and "Switch" swaps cleanly to physical fallback
        val nfcOptInCaps = fullCapsNoNfcOptIn.copy(nfcPreferred = true)
        val firstNfc = selector.pickInitial(nfcOptInCaps, hourOfDay = 14, random = rng)
        assertThat(firstNfc).isEqualTo(UnlockChallenge.NFC)
        val swapped = selector.pickAlternative(firstNfc, nfcOptInCaps, hourOfDay = 14, random = rng)
        assertThat(swapped).isNotEqualTo(UnlockChallenge.NFC)
    }
}
