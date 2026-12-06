package com.evertrail.doomscroll.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.evertrail.doomscroll.core.data.db.entity.ReelsScrollEventEntity

@Dao
interface ReelsEventDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: ReelsScrollEventEntity): Long

    @Query("UPDATE reels_events SET viewDurationMillis = :durationMs WHERE id = :id")
    suspend fun updateDuration(id: Long, durationMs: Long)

    @Query("SELECT COUNT(*) FROM reels_events WHERE eventTimestamp BETWEEN :startMs AND :endMs")
    suspend fun countBetween(startMs: Long, endMs: Long): Int

    @Query("DELETE FROM reels_events WHERE eventTimestamp < :cutoffMs")
    suspend fun pruneOlderThan(cutoffMs: Long): Int
}
