package com.evertrail.doomscroll.core.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.evertrail.doomscroll.core.config.BlockingDefaults
import com.evertrail.doomscroll.core.data.db.AntiScrollDatabase
import com.evertrail.doomscroll.core.data.db.entity.UserBlockingConfigEntity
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
class BlockingRepositoryTest {

    private lateinit var db: AntiScrollDatabase
    private lateinit var repository: BlockingRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AntiScrollDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = BlockingRepository(db.blockingConfigDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun saveConfig_clampsValuesToDefaults() = runTest {
        repository.saveConfig(
            UserBlockingConfigEntity(
                isBlockEnabled = true,
                reelsAllowedCount = 999,
                reelsAllowedValidForMillis = 1_000L,
                cooldownTimeInMillis = 999 * 60_000L
            )
        )

        val saved = repository.observeConfig().first()
        assertThat(saved.isBlockEnabled).isTrue()
        assertThat(saved.reelsAllowedCount).isEqualTo(BlockingDefaults.MAX_ALLOWED_REELS)
        assertThat(saved.reelsAllowedValidForMillis)
            .isEqualTo(BlockingDefaults.MIN_WINDOW_MINUTES * 60_000L)
        assertThat(saved.cooldownTimeInMillis)
            .isEqualTo(BlockingDefaults.MAX_COOLDOWN_MINUTES * 60_000L)
    }
}
