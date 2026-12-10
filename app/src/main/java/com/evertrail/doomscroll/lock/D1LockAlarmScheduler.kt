package com.evertrail.doomscroll.lock

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.evertrail.doomscroll.core.data.db.dao.LockScheduleDao
import com.evertrail.doomscroll.core.data.db.entity.LockScheduleEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Schedules the next D1 lock boundary alarm (start or end of any enabled schedule)
 * so notifications and widgets update right on time and survive reboots.
 */
@Singleton
class D1LockAlarmScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val lockScheduleDao: LockScheduleDao
) {
    suspend fun rescheduleNextBoundary(
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? {
        val enabled = lockScheduleDao.getEnabled()
        val nextTriggerMs = computeNextBoundaryMs(enabled, nowMs, zoneId)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return nextTriggerMs

        val pendingIntent = buildAlarmPendingIntent()
        if (nextTriggerMs == null) {
            alarmManager.cancel(pendingIntent)
            return null
        }

        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            nextTriggerMs,
            pendingIntent
        )
        return nextTriggerMs
    }

    fun computeNextBoundaryMs(
        schedules: List<LockScheduleEntity>,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? {
        if (schedules.isEmpty()) return null
        val nowZoned = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        var earliest: Long? = null

        for (dayOffset in 0L..7L) {
            val day = nowZoned.toLocalDate().plusDays(dayOffset)
            val dayBit = D1LockController.dayBitFor(day.dayOfWeek.value)
            val prevDayBit = D1LockController.dayBitFor(day.minusDays(1).dayOfWeek.value)

            for (schedule in schedules) {
                if (!schedule.isEnabled) continue

                if (schedule.startMinuteOfDay == schedule.endMinuteOfDay) {
                    val todayActive = (schedule.daysOfWeekMask and dayBit) != 0
                    val prevActive = (schedule.daysOfWeekMask and prevDayBit) != 0
                    if (todayActive != prevActive) {
                        val midnightMs = day.atStartOfDay(zoneId).toInstant().toEpochMilli()
                        if (midnightMs > nowMs && (earliest == null || midnightMs < earliest)) {
                            earliest = midnightMs
                        }
                    }
                    continue
                }

                if ((schedule.daysOfWeekMask and dayBit) != 0) {
                    val startMs = day.atStartOfDay(zoneId)
                        .plusMinutes(schedule.startMinuteOfDay.toLong())
                        .toInstant()
                        .toEpochMilli()
                    if (startMs > nowMs && (earliest == null || startMs < earliest)) {
                        earliest = startMs
                    }
                    if (schedule.startMinuteOfDay < schedule.endMinuteOfDay) {
                        val endMs = day.atStartOfDay(zoneId)
                            .plusMinutes(schedule.endMinuteOfDay.toLong())
                            .toInstant()
                            .toEpochMilli()
                        if (endMs > nowMs && (earliest == null || endMs < earliest)) {
                            earliest = endMs
                        }
                    }
                }

                // Overnight wrap-around ends on the morning of `day` if yesterday's bit was set
                if (schedule.startMinuteOfDay > schedule.endMinuteOfDay &&
                    (schedule.daysOfWeekMask and prevDayBit) != 0
                ) {
                    val morningEndMs = day.atStartOfDay(zoneId)
                        .plusMinutes(schedule.endMinuteOfDay.toLong())
                        .toInstant()
                        .toEpochMilli()
                    if (morningEndMs > nowMs && (earliest == null || morningEndMs < earliest)) {
                        earliest = morningEndMs
                    }
                }
            }
        }
        return earliest
    }

    private fun buildAlarmPendingIntent(): PendingIntent {
        val intent = Intent(context, D1LockAlarmReceiver::class.java).apply {
            action = D1LockAlarmReceiver.ACTION_LOCK_BOUNDARY
        }
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        private const val ALARM_REQUEST_CODE = 7360
    }
}
