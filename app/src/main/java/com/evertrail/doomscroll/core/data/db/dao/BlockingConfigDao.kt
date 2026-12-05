package com.evertrail.doomscroll.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.evertrail.doomscroll.core.data.db.entity.UserBlockingConfigEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BlockingConfigDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(config: UserBlockingConfigEntity)

    @Query("SELECT * FROM user_blocking_config WHERE id = 1 LIMIT 1")
    fun observeConfig(): Flow<UserBlockingConfigEntity?>

    @Query("SELECT * FROM user_blocking_config WHERE id = 1 LIMIT 1")
    suspend fun getConfig(): UserBlockingConfigEntity?
}
