package com.evertrail.doomscroll.engagement

import com.evertrail.doomscroll.core.data.db.dao.SealedGuessDao
import com.evertrail.doomscroll.core.data.db.entity.SealedGuessEntity
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import javax.inject.Inject
import javax.inject.Singleton

data class SealedGuessResult(
    val statsDate: String,
    val guessedCount: Int,
    val actualCount: Int
) {
    val beatGuess: Boolean get() = actualCount <= guessedCount
}

/**
 * Manages daily sealed predictions ("how many reels will I watch today?") mirroring uj.m / uj.n.
 */
@Singleton
class SealedGuessManager @Inject constructor(
    private val sealedGuessDao: SealedGuessDao,
    private val reelsRepository: ReelsRepository
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeTodayGuess(): Flow<SealedGuessEntity?> =
        reelsRepository.currentDate.flatMapLatest { date ->
            sealedGuessDao.observeForDate(date)
        }

    suspend fun getTodayGuess(nowMs: Long = System.currentTimeMillis()): SealedGuessEntity? =
        sealedGuessDao.getForDate(ReelsRepository.todayDateString(nowMs))

    suspend fun sealGuess(guessedCount: Int, nowMs: Long = System.currentTimeMillis()): SealedGuessEntity {
        val entity = SealedGuessEntity(
            statsDate = ReelsRepository.todayDateString(nowMs),
            guessedCount = guessedCount.coerceAtLeast(0),
            sealedAtMs = nowMs,
            revealedAtMs = null
        )
        sealedGuessDao.upsert(entity)
        return entity
    }

    suspend fun revealToday(nowMs: Long = System.currentTimeMillis()): SealedGuessResult? {
        val date = ReelsRepository.todayDateString(nowMs)
        val existing = sealedGuessDao.getForDate(date) ?: return null
        val actual = reelsRepository.getTotalCountForDate(date)
        sealedGuessDao.upsert(existing.copy(revealedAtMs = nowMs))
        return SealedGuessResult(
            statsDate = date,
            guessedCount = existing.guessedCount,
            actualCount = actual
        )
    }
}
