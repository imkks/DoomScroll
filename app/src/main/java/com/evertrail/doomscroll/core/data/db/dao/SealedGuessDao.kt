package com.evertrail.doomscroll.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.evertrail.doomscroll.core.data.db.entity.SealedGuessEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SealedGuessDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(guess: SealedGuessEntity)

    @Query("SELECT * FROM sealed_guesses WHERE statsDate = :statsDate LIMIT 1")
    fun observeForDate(statsDate: String): Flow<SealedGuessEntity?>

    @Query("SELECT * FROM sealed_guesses WHERE statsDate = :statsDate LIMIT 1")
    suspend fun getForDate(statsDate: String): SealedGuessEntity?
}
