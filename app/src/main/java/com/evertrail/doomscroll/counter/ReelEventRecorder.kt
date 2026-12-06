package com.evertrail.doomscroll.counter

import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import javax.inject.Inject
import javax.inject.Singleton

interface ReelEventRecorder {
    suspend fun recordReelEvent(appId: String, eventTimestampMs: Long, initialDwellMs: Long): Long
    suspend fun updateReelDuration(
        eventId: Long,
        appId: String,
        eventTimestampMs: Long,
        previousDwellMs: Long,
        finalDwellMs: Long
    )
    suspend fun getTodayTotalCount(nowMs: Long): Int
}

@Singleton
class RoomReelEventRecorder @Inject constructor(
    private val reelsRepository: ReelsRepository
) : ReelEventRecorder {
    override suspend fun recordReelEvent(
        appId: String,
        eventTimestampMs: Long,
        initialDwellMs: Long
    ): Long = reelsRepository.recordReelEvent(appId, eventTimestampMs, initialDwellMs)

    override suspend fun updateReelDuration(
        eventId: Long,
        appId: String,
        eventTimestampMs: Long,
        previousDwellMs: Long,
        finalDwellMs: Long
    ) = reelsRepository.updateReelDuration(
        eventId = eventId,
        appId = appId,
        eventTimestampMs = eventTimestampMs,
        previousDwellMs = previousDwellMs,
        finalDwellMs = finalDwellMs
    )

    override suspend fun getTodayTotalCount(nowMs: Long): Int =
        reelsRepository.getTotalCountForDate(ReelsRepository.todayDateString(nowMs))
}
