package com.evertrail.doomscroll.core.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "reels_events",
    indices = [
        Index(value = ["eventTimestamp"]),
        Index(value = ["appId", "eventTimestamp"])
    ]
)
data class ReelsScrollEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val appId: String,
    val eventTimestamp: Long,
    val viewDurationMillis: Long,
    val hourlyCounted: Boolean = false
)
