package com.evertrail.doomscroll.core.data.db.entity

import androidx.room.Entity

@Entity(
    tableName = "daily_reels_app_split",
    primaryKeys = ["statsDate", "appId"]
)
data class DailyReelsAppSplitEntity(
    val statsDate: String,
    val appId: String,
    val displayName: String,
    val reelCount: Int,
    val viewDurationMs: Long,
    val updatedAt: Long
)
