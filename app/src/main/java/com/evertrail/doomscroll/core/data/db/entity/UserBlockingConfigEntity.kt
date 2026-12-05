package com.evertrail.doomscroll.core.data.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.evertrail.doomscroll.core.config.BlockingDefaults

@Entity(tableName = "user_blocking_config")
data class UserBlockingConfigEntity(
    @PrimaryKey
    val id: Int = SINGLETON_ID,
    val isBlockEnabled: Boolean = false,
    val reelsAllowedCount: Int = BlockingDefaults.DEFAULT_ALLOWED_REELS,
    val reelsAllowedValidForMillis: Long = BlockingDefaults.DEFAULT_WINDOW_MINUTES * 60_000L,
    val cooldownTimeInMillis: Long = BlockingDefaults.DEFAULT_COOLDOWN_MINUTES * 60_000L,
    val blockStartTimestamp: Long? = null,
    val blockStartReelCount: Int? = null,
    val blockPauseExpiryTime: Long? = null,
    val hardBlockValidTill: Long? = null,
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}
