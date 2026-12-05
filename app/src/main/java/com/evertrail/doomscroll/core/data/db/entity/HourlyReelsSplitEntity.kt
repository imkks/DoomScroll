package com.evertrail.doomscroll.core.data.db.entity

import androidx.room.Entity

@Entity(
    tableName = "hourly_reels_split",
    primaryKeys = ["statsDate", "hour", "appId"]
)
data class HourlyReelsSplitEntity(
    val statsDate: String,
    val hour: Int,
    val appId: String,
    val reelCount: Int,
    val viewDurationMs: Long,
    val updatedAt: Long
)
