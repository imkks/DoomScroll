package com.evertrail.doomscroll.lock

import com.evertrail.doomscroll.core.data.db.dao.LockScheduleDao
import com.evertrail.doomscroll.core.data.db.entity.LockScheduleEntity
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

sealed interface D1LockDecision {
    data object Unlocked : D1LockDecision
    data class Locked(val schedule: LockScheduleEntity) : D1LockDecision
}

/**
 * Schedule-based D1 lock controller mirroring uc.t0 in the decompiled APK.
 * Checked before quota blocking in both ReelsAccessibilityService and FallbackReelsCounterService.
 */
@Singleton
class D1LockController @Inject constructor(
    private val lockScheduleDao: LockScheduleDao
) {
    fun observeSchedules(): Flow<List<LockScheduleEntity>> = lockScheduleDao.observeAll()

    suspend fun checkLock(
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): D1LockDecision {
        val enabled = lockScheduleDao.getEnabled()
        if (enabled.isEmpty()) return D1LockDecision.Unlocked

        val nowZoned = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        val activeSchedule = enabled.firstOrNull { schedule ->
            val pausedUntil = schedule.pausedUntilMs
            val isPaused = pausedUntil != null && nowMs < pausedUntil
            !isPaused && isScheduleActiveAt(schedule, nowZoned)
        }
        return if (activeSchedule != null) {
            D1LockDecision.Locked(activeSchedule)
        } else {
            D1LockDecision.Unlocked
        }
    }

    suspend fun addSchedule(
        label: String,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        daysOfWeekMask: Int = LockScheduleEntity.ALL_DAYS_MASK
    ): Long {
        val safeStart = startMinuteOfDay.coerceIn(0, 1439)
        val safeEnd = endMinuteOfDay.coerceIn(0, 1439)
        return lockScheduleDao.upsert(
            LockScheduleEntity(
                label = label.ifBlank { "Scheduled Lock" },
                startMinuteOfDay = safeStart,
                endMinuteOfDay = safeEnd,
                daysOfWeekMask = daysOfWeekMask,
                isEnabled = true
            )
        )
    }

    suspend fun toggleSchedule(schedule: LockScheduleEntity, enabled: Boolean) {
        lockScheduleDao.upsert(
            schedule.copy(
                isEnabled = enabled,
                pausedUntilMs = if (!enabled) null else schedule.pausedUntilMs
            )
        )
    }

    suspend fun deleteSchedule(id: Long) {
        lockScheduleDao.deleteById(id)
    }

    suspend fun pauseSchedule(
        scheduleId: Long,
        durationMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val enabled = lockScheduleDao.getEnabled()
        val target = enabled.firstOrNull { it.id == scheduleId } ?: return
        lockScheduleDao.upsert(target.copy(pausedUntilMs = nowMs + durationMs))
    }

    suspend fun pauseActiveSchedule(
        durationMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        val decision = checkLock(nowMs, zoneId)
        if (decision !is D1LockDecision.Locked) return false
        lockScheduleDao.upsert(decision.schedule.copy(pausedUntilMs = nowMs + durationMs))
        return true
    }

    fun isScheduleActiveAt(schedule: LockScheduleEntity, zoned: ZonedDateTime): Boolean {
        val todayBit = dayBitFor(zoned.dayOfWeek.value)
        val yesterdayBit = dayBitFor(zoned.minusDays(1).dayOfWeek.value)
        val minuteOfDay = zoned.hour * 60 + zoned.minute

        val start = schedule.startMinuteOfDay
        val end = schedule.endMinuteOfDay

        return when {
            start == end -> (schedule.daysOfWeekMask and todayBit) != 0
            start < end -> {
                (schedule.daysOfWeekMask and todayBit) != 0 &&
                    minuteOfDay >= start && minuteOfDay < end
            }
            else -> {
                // Overnight wrap-around window (e.g., 22:00 -> 07:00)
                val lateTonight = (schedule.daysOfWeekMask and todayBit) != 0 && minuteOfDay >= start
                val earlyMorningFromYesterday =
                    (schedule.daysOfWeekMask and yesterdayBit) != 0 && minuteOfDay < end
                lateTonight || earlyMorningFromYesterday
            }
        }
    }

    companion object {
        /** ISO DayOfWeek (1=Mon .. 7=Sun) -> bitmask (1, 2, 4, 8, 16, 32, 64). */
        fun dayBitFor(isoDayOfWeek: Int): Int = 1 shl ((isoDayOfWeek - 1).coerceIn(0, 6))

        fun formatMinutes(minuteOfDay: Int): String {
            val clamped = minuteOfDay.coerceIn(0, 1439)
            return "%02d:%02d".format(clamped / 60, clamped % 60)
        }
    }
}
