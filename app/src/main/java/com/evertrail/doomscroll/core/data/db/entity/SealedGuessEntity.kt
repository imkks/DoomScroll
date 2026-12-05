package com.evertrail.doomscroll.core.data.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "sealed_guesses")
data class SealedGuessEntity(
    @PrimaryKey
    val statsDate: String,
    val guessedCount: Int,
    val sealedAtMs: Long,
    val revealedAtMs: Long? = null
)
