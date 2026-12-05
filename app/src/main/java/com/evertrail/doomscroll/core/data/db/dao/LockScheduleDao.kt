package com.evertrail.doomscroll.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.evertrail.doomscroll.core.data.db.entity.LockScheduleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LockScheduleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(schedule: LockScheduleEntity): Long

    @Query("SELECT * FROM lock_schedules ORDER BY startMinuteOfDay ASC")
    fun observeAll(): Flow<List<LockScheduleEntity>>

    @Query("SELECT * FROM lock_schedules WHERE isEnabled = 1 ORDER BY startMinuteOfDay ASC")
    suspend fun getEnabled(): List<LockScheduleEntity>

    @Query("DELETE FROM lock_schedules WHERE id = :id")
    suspend fun deleteById(id: Long)
}
