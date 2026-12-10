package com.evertrail.doomscroll.core.data.repository

import com.evertrail.doomscroll.core.config.BlockingDefaults
import com.evertrail.doomscroll.core.data.db.dao.BlockingConfigDao
import com.evertrail.doomscroll.core.data.db.entity.UserBlockingConfigEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BlockingRepository @Inject constructor(
    private val blockingConfigDao: BlockingConfigDao
) {
    private val configMutex = Mutex()

    fun observeConfig(): Flow<UserBlockingConfigEntity> =
        blockingConfigDao.observeConfig().map { it ?: UserBlockingConfigEntity() }

    suspend fun getConfig(): UserBlockingConfigEntity =
        blockingConfigDao.getConfig() ?: UserBlockingConfigEntity()

    suspend fun saveConfig(config: UserBlockingConfigEntity) {
        configMutex.withLock {
            saveConfigUnlocked(config)
        }
    }

    suspend fun updateConfig(transform: (UserBlockingConfigEntity) -> UserBlockingConfigEntity) {
        configMutex.withLock {
            val current = getConfig()
            saveConfigUnlocked(transform(current))
        }
    }

    /**
     * Atomically reads the current config under [configMutex], computes a result and optional
     * config update, persists any update before releasing the lock, and returns the result.
     */
    suspend fun <T> updateConfigWithResult(
        block: suspend (UserBlockingConfigEntity) -> Pair<UserBlockingConfigEntity?, T>
    ): T = configMutex.withLock {
        val current = getConfig()
        val (updatedConfig, result) = block(current)
        if (updatedConfig != null) {
            saveConfigUnlocked(updatedConfig)
        }
        result
    }

    private suspend fun saveConfigUnlocked(config: UserBlockingConfigEntity) {
        val clamped = config.copy(
            id = UserBlockingConfigEntity.SINGLETON_ID,
            reelsAllowedCount = config.reelsAllowedCount.coerceIn(
                BlockingDefaults.MIN_ALLOWED_REELS,
                BlockingDefaults.MAX_ALLOWED_REELS
            ),
            reelsAllowedValidForMillis = config.reelsAllowedValidForMillis.coerceIn(
                BlockingDefaults.MIN_WINDOW_MINUTES * 60_000L,
                BlockingDefaults.MAX_WINDOW_MINUTES * 60_000L
            ),
            cooldownTimeInMillis = config.cooldownTimeInMillis.coerceIn(
                BlockingDefaults.MIN_COOLDOWN_MINUTES * 60_000L,
                BlockingDefaults.MAX_COOLDOWN_MINUTES * 60_000L
            ),
            updatedAt = System.currentTimeMillis()
        )
        blockingConfigDao.upsert(clamped)
    }
}
