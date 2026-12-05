package com.evertrail.doomscroll.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.evertrail.doomscroll.core.data.db.entity.DailyReelsAppSplitEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DailySplitDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(split: DailyReelsAppSplitEntity)

    @Query("SELECT * FROM daily_reels_app_split WHERE statsDate = :statsDate AND appId = :appId LIMIT 1")
    suspend fun get(statsDate: String, appId: String): DailyReelsAppSplitEntity?

    @Query("SELECT * FROM daily_reels_app_split WHERE statsDate = :statsDate ORDER BY reelCount DESC")
    fun observeForDate(statsDate: String): Flow<List<DailyReelsAppSplitEntity>>

    @Query("SELECT COALESCE(SUM(reelCount), 0) FROM daily_reels_app_split WHERE statsDate = :statsDate")
    fun observeTotalCountForDate(statsDate: String): Flow<Int>

    @Query("SELECT COALESCE(SUM(reelCount), 0) FROM daily_reels_app_split WHERE statsDate = :statsDate")
    suspend fun getTotalCountForDate(statsDate: String): Int

    @Query("SELECT * FROM daily_reels_app_split WHERE statsDate BETWEEN :startDate AND :endDate ORDER BY statsDate ASC")
    fun observeBetweenDates(startDate: String, endDate: String): Flow<List<DailyReelsAppSplitEntity>>
}
