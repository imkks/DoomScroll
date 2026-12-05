package com.evertrail.doomscroll.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.evertrail.doomscroll.core.data.db.entity.HourlyReelsSplitEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface HourlySplitDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(split: HourlyReelsSplitEntity)

    @Query("SELECT * FROM hourly_reels_split WHERE statsDate = :statsDate AND hour = :hour AND appId = :appId LIMIT 1")
    suspend fun get(statsDate: String, hour: Int, appId: String): HourlyReelsSplitEntity?

    @Query("SELECT * FROM hourly_reels_split WHERE statsDate = :statsDate ORDER BY hour ASC")
    fun observeForDate(statsDate: String): Flow<List<HourlyReelsSplitEntity>>
}
