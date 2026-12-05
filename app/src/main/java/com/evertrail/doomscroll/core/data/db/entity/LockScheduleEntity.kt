package com.evertrail.doomscroll.core.data.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "lock_schedules")
data class LockScheduleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val label: String,
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
    val daysOfWeekMask: Int = ALL_DAYS_MASK,
    val isEnabled: Boolean = true,
    val pausedUntilMs: Long? = null
) {
    companion object {
        // Bitmask: Mon=1, Tue=2, Wed=4, Thu=8, Fri=16, Sat=32, Sun=64
        const val ALL_DAYS_MASK = 0b1111111
    }
}
