package com.evertrail.doomscroll.core.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.evertrail.doomscroll.core.data.db.AntiScrollDatabase
import com.evertrail.doomscroll.detector.TargetApps
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReelsRepositoryTest {

    private lateinit var db: AntiScrollDatabase
    private lateinit var repository: ReelsRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AntiScrollDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ReelsRepository(
            database = db,
            reelsEventDao = db.reelsEventDao(),
            dailySplitDao = db.dailySplitDao(),
            hourlySplitDao = db.hourlySplitDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun recordAndUpdateDuration_aggregatesDailyAndHourlySplits() = runTest {
        val timestamp = 1_760_000_000_000L
        val date = ReelsRepository.todayDateString(timestamp)

        val eventId = repository.recordReelEvent(
            appId = TargetApps.INSTAGRAM,
            eventTimestampMs = timestamp,
            initialDwellMs = 750L
        )
        repository.recordReelEvent(
            appId = TargetApps.YOUTUBE,
            eventTimestampMs = timestamp + 5_000L,
            initialDwellMs = 2_000L
        )

        repository.updateReelDuration(
            eventId = eventId,
            appId = TargetApps.INSTAGRAM,
            eventTimestampMs = timestamp,
            previousDwellMs = 750L,
            finalDwellMs = 4_750L
        )

        val total = repository.getTotalCountForDate(date)
        assertThat(total).isEqualTo(2)

        val splits = repository.observeDailySplits(date).first()
        assertThat(splits).hasSize(2)
        val igSplit = splits.first { it.appId == TargetApps.INSTAGRAM }
        assertThat(igSplit.reelCount).isEqualTo(1)
        assertThat(igSplit.viewDurationMs).isEqualTo(4_750L)

        val hourly = repository.observeHourlySplits(date).first()
        assertThat(hourly).hasSize(2)
        val igHourly = hourly.first { it.appId == TargetApps.INSTAGRAM }
        assertThat(igHourly.viewDurationMs).isEqualTo(4_750L)
    }

    @Test
    fun pruneEventsOlderThan_deletesOnlyOldRows() = runTest {
        val oldTs = 1_000_000L
        val newTs = 5_000_000L
        repository.recordReelEvent(TargetApps.TIKTOK_MUSICAL, oldTs, 1_000L)
        repository.recordReelEvent(TargetApps.TIKTOK_MUSICAL, newTs, 1_000L)

        val deleted = repository.pruneEventsOlderThan(cutoffMs = 2_000_000L)
        assertThat(deleted).isEqualTo(1)
        assertThat(db.reelsEventDao().countBetween(0L, 10_000_000L)).isEqualTo(1)
    }
}
