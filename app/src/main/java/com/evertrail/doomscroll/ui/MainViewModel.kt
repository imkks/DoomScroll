package com.evertrail.doomscroll.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.evertrail.doomscroll.blocking.BlockEngine
import com.evertrail.doomscroll.blocking.BlockUiState
import com.evertrail.doomscroll.bubble.FloatingBubbleController
import com.evertrail.doomscroll.core.config.DetectorRules
import com.evertrail.doomscroll.core.config.DetectorRulesStore
import com.evertrail.doomscroll.core.config.RemoteDetectorConfigFetcher
import com.evertrail.doomscroll.core.config.RemoteSyncResult
import com.evertrail.doomscroll.core.data.db.entity.DailyReelsAppSplitEntity
import com.evertrail.doomscroll.core.data.db.entity.LockScheduleEntity
import com.evertrail.doomscroll.core.data.db.entity.UserBlockingConfigEntity
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.core.data.repository.BlockingRepository
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import com.evertrail.doomscroll.core.permission.PermissionChecker
import com.evertrail.doomscroll.core.permission.PermissionSnapshot
import com.evertrail.doomscroll.counter.ReelsAccessibilityService
import com.evertrail.doomscroll.counter.fallback.FallbackReelsCounterService
import com.evertrail.doomscroll.counter.fallback.FallbackTierController
import com.evertrail.doomscroll.engagement.SealedGuessManager
import com.evertrail.doomscroll.engagement.StatsCalculator
import com.evertrail.doomscroll.engagement.WeeklyStats
import com.evertrail.doomscroll.lock.D1LockAlarmScheduler
import com.evertrail.doomscroll.lock.D1LockController
import com.evertrail.doomscroll.meme.MemeLanguage
import com.evertrail.doomscroll.meme.MemeLanguageState
import com.evertrail.doomscroll.meme.MemeLanguageVoter
import com.evertrail.doomscroll.meme.RoastMemeCatalog
import com.evertrail.doomscroll.meme.RoastMemeCatalogFetcher
import com.evertrail.doomscroll.meme.RoastMemeCatalogStore
import com.evertrail.doomscroll.meme.RoastMemeMediaCache
import com.evertrail.doomscroll.meme.RoastMemePick
import com.evertrail.doomscroll.meme.RoastMemeSelector
import com.evertrail.doomscroll.widget.WidgetUpdater
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    private val reelsRepository: ReelsRepository,
    private val blockingRepository: BlockingRepository,
    private val appPreferences: AppPreferences,
    private val widgetUpdater: WidgetUpdater,
    private val blockEngine: BlockEngine,
    private val d1LockController: D1LockController,
    private val d1LockAlarmScheduler: D1LockAlarmScheduler,
    private val statsCalculator: StatsCalculator,
    private val sealedGuessManager: SealedGuessManager,
    private val detectorRulesStore: DetectorRulesStore,
    private val remoteDetectorConfigFetcher: RemoteDetectorConfigFetcher,
    private val memeLanguageVoter: MemeLanguageVoter,
    private val roastMemeCatalogStore: RoastMemeCatalogStore,
    private val roastMemeSelector: RoastMemeSelector,
    private val roastMemeCatalogFetcher: RoastMemeCatalogFetcher,
    val roastMemeMediaCache: RoastMemeMediaCache,
    val floatingBubbleController: FloatingBubbleController,
    val fallbackTierController: FallbackTierController,
    val permissionChecker: PermissionChecker
) : ViewModel() {

    val lockSchedules: StateFlow<List<LockScheduleEntity>> = d1LockController.observeSchedules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val accessibilityConnected: StateFlow<Boolean> = ReelsAccessibilityService.isConnected

    val fallbackRunning: StateFlow<Boolean> = FallbackReelsCounterService.isRunning

    val detectorRules: StateFlow<DetectorRules> = detectorRulesStore.rules

    private val _remoteRulesUrl = MutableStateFlow(appPreferences.remoteRulesUrl)
    val remoteRulesUrl: StateFlow<String> = _remoteRulesUrl.asStateFlow()

    private val _remoteSyncStatus = MutableStateFlow("Up to date")
    val remoteSyncStatus: StateFlow<String> = _remoteSyncStatus.asStateFlow()

    val memeLanguageState: StateFlow<MemeLanguageState> = memeLanguageVoter.state
    val roastCatalog: StateFlow<RoastMemeCatalog> = roastMemeCatalogStore.catalog

    private val _remoteRoastUrl = MutableStateFlow(appPreferences.remoteRoastCatalogUrl)
    val remoteRoastUrl: StateFlow<String> = _remoteRoastUrl.asStateFlow()

    private val _remoteRoastSyncStatus = MutableStateFlow("Bundled")
    val remoteRoastSyncStatus: StateFlow<String> = _remoteRoastSyncStatus.asStateFlow()

    private val _roastRefreshTick = MutableStateFlow(0L)

    private val _dailyGoal = MutableStateFlow(appPreferences.dailyLimitGoal)
    val dailyGoal: StateFlow<Int> = _dailyGoal.asStateFlow()

    private val _bubbleEnabled = MutableStateFlow(appPreferences.floatingBubbleEnabled)
    val bubbleEnabled: StateFlow<Boolean> = _bubbleEnabled.asStateFlow()

    private val _nfcTagPreferred = MutableStateFlow(appPreferences.nfcTagPreferred)
    val nfcTagPreferred: StateFlow<Boolean> = _nfcTagPreferred.asStateFlow()

    private val _fallbackEnabled = MutableStateFlow(appPreferences.fallbackCounterEnabled)
    val fallbackEnabled: StateFlow<Boolean> = _fallbackEnabled.asStateFlow()

    private val _permissions = MutableStateFlow(permissionChecker.snapshot())
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    private val _onboardingCompleted = MutableStateFlow(appPreferences.hasCompletedOnboarding)
    val onboardingCompleted: StateFlow<Boolean> = _onboardingCompleted.asStateFlow()

    val todayCount: StateFlow<Int> = reelsRepository.observeTodayTotalCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val todaySplits: StateFlow<List<DailyReelsAppSplitEntity>> = reelsRepository.observeTodayDailySplits()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val todayWatchMinutes: StateFlow<Int> = todaySplits
        .map { splits -> (splits.sumOf { it.viewDurationMs } / 60_000L).toInt() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val blockingConfig: StateFlow<UserBlockingConfigEntity> = blockingRepository.observeConfig()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserBlockingConfigEntity())

    val blockUiState: StateFlow<BlockUiState> = combine(
        blockingRepository.observeConfig(),
        todayCount,
        reelsRepository.currentDate
    ) { _, _, _ ->
        blockEngine.currentUiState()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BlockUiState())

    val weeklyStats: StateFlow<WeeklyStats?> = combine(
        todayCount,
        blockingRepository.observeConfig(),
        _dailyGoal,
        reelsRepository.currentDate
    ) { _, _, _, _ ->
        statsCalculator.computeWeeklyStats()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val todayGuess = sealedGuessManager.observeTodayGuess()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val currentRoastPick: StateFlow<RoastMemePick> = combine(
        todayCount,
        memeLanguageVoter.state,
        roastMemeCatalogStore.catalog,
        _roastRefreshTick
    ) { count, _, _, _ ->
        roastMemeSelector.peekNext(count)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        roastMemeSelector.peekNext(0)
    )

    init {
        prewarmActiveLanguageRoasts()
    }

    private fun prewarmActiveLanguageRoasts() {
        viewModelScope.launch {
            val (_, pool) = roastMemeCatalogStore.current.poolFor(memeLanguageVoter.activeLanguage())
            roastMemeMediaCache.prewarm(pool, maxCount = 4)
        }
    }

    fun refreshPermissions() {
        _permissions.value = permissionChecker.snapshot()
        _fallbackEnabled.value = appPreferences.fallbackCounterEnabled
    }

    fun refreshCurrentDate() {
        reelsRepository.refreshCurrentDate()
    }

    fun completeOnboarding(dailyGoal: Int, sessionLimit: Int) {
        appPreferences.dailyLimitGoal = dailyGoal
        _dailyGoal.value = appPreferences.dailyLimitGoal
        appPreferences.hasCompletedOnboarding = true
        _onboardingCompleted.value = true
        viewModelScope.launch {
            blockingRepository.updateConfig {
                it.copy(
                    isBlockEnabled = true,
                    reelsAllowedCount = sessionLimit
                )
            }
            widgetUpdater.refreshNow()
        }
    }

    fun addCustomSchedule(label: String, startMinuteOfDay: Int, endMinuteOfDay: Int) {
        viewModelScope.launch {
            d1LockController.addSchedule(
                label = label.ifBlank { "Focus Lock" },
                startMinuteOfDay = startMinuteOfDay.coerceIn(0, 1439),
                endMinuteOfDay = endMinuteOfDay.coerceIn(0, 1439)
            )
            d1LockAlarmScheduler.rescheduleNextBoundary()
        }
    }

    fun toggleBlocking(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                blockingRepository.updateConfig { it.copy(isBlockEnabled = true) }
            } else {
                blockEngine.disableBlocking()
            }
            widgetUpdater.refreshNow()
        }
    }

    fun applyShieldMode(reelsAllowed: Int, windowMinutes: Long, cooldownMinutes: Long) {
        viewModelScope.launch {
            blockingRepository.updateConfig {
                it.copy(
                    isBlockEnabled = true,
                    reelsAllowedCount = reelsAllowed,
                    reelsAllowedValidForMillis = windowMinutes * 60_000L,
                    cooldownTimeInMillis = cooldownMinutes * 60_000L
                )
            }
            widgetUpdater.refreshNow()
        }
    }

    fun adjustAllowedReels(delta: Int) {
        viewModelScope.launch {
            blockingRepository.updateConfig {
                it.copy(reelsAllowedCount = it.reelsAllowedCount + delta)
            }
            widgetUpdater.refreshNow()
        }
    }

    fun adjustWindowMinutes(deltaMin: Long) {
        viewModelScope.launch {
            blockingRepository.updateConfig {
                it.copy(reelsAllowedValidForMillis = it.reelsAllowedValidForMillis + deltaMin * 60_000L)
            }
        }
    }

    fun adjustCooldownMinutes(deltaMin: Long) {
        viewModelScope.launch {
            blockingRepository.updateConfig {
                it.copy(cooldownTimeInMillis = it.cooldownTimeInMillis + deltaMin * 60_000L)
            }
        }
    }

    fun activateHardBlock(minutes: Long = 15L) {
        viewModelScope.launch {
            blockEngine.activateHardBlock(minutes * 60_000L)
            widgetUpdater.refreshNow()
        }
    }

    fun clearHardBlock() {
        viewModelScope.launch {
            blockEngine.clearHardBlock()
            widgetUpdater.refreshNow()
        }
    }

    fun setDailyGoal(goal: Int) {
        appPreferences.dailyLimitGoal = goal
        _dailyGoal.value = appPreferences.dailyLimitGoal
    }

    fun adjustDailyGoal(delta: Int) {
        appPreferences.dailyLimitGoal = appPreferences.dailyLimitGoal + delta
        _dailyGoal.value = appPreferences.dailyLimitGoal
    }

    fun toggleBubbleEnabled(enabled: Boolean) {
        appPreferences.floatingBubbleEnabled = enabled
        _bubbleEnabled.value = enabled
    }

    fun toggleNfcTagPreferred(enabled: Boolean) {
        appPreferences.nfcTagPreferred = enabled
        _nfcTagPreferred.value = enabled
    }

    fun toggleFallbackEnabled(context: Context, enabled: Boolean) {
        appPreferences.fallbackCounterEnabled = enabled
        _fallbackEnabled.value = enabled
        fallbackTierController.syncTierState(context)
    }

    fun addBedtimeSchedule() {
        viewModelScope.launch {
            d1LockController.addSchedule(
                label = "Sleep Lock",
                startMinuteOfDay = 22 * 60,
                endMinuteOfDay = 7 * 60
            )
            d1LockAlarmScheduler.rescheduleNextBoundary()
        }
    }

    fun addDeepWorkSchedule() {
        viewModelScope.launch {
            d1LockController.addSchedule(
                label = "Deep Work",
                startMinuteOfDay = 9 * 60,
                endMinuteOfDay = 12 * 60
            )
            d1LockAlarmScheduler.rescheduleNextBoundary()
        }
    }

    fun addActiveOneHourSchedule() {
        viewModelScope.launch {
            val now = ZonedDateTime.now()
            val startMin = now.hour * 60 + now.minute
            val endMin = (startMin + 60) % 1440
            d1LockController.addSchedule(
                label = "1h Focus Lock",
                startMinuteOfDay = startMin,
                endMinuteOfDay = endMin
            )
            d1LockAlarmScheduler.rescheduleNextBoundary()
        }
    }

    fun toggleLockSchedule(schedule: LockScheduleEntity, enabled: Boolean) {
        viewModelScope.launch {
            d1LockController.toggleSchedule(schedule, enabled)
            d1LockAlarmScheduler.rescheduleNextBoundary()
        }
    }

    fun deleteLockSchedule(id: Long) {
        viewModelScope.launch {
            d1LockController.deleteSchedule(id)
            d1LockAlarmScheduler.rescheduleNextBoundary()
        }
    }

    fun selectMemeLanguage(language: MemeLanguage) {
        memeLanguageVoter.selectLanguageManually(language)
        prewarmActiveLanguageRoasts()
    }

    fun resetMemeLanguageAutoDetect() {
        memeLanguageVoter.clearLockAndVotes()
    }

    fun nextRoastPreview() {
        roastMemeSelector.consumeNext(todayCount.value)
        _roastRefreshTick.value++
    }

    fun updateRemoteRulesUrl(url: String) {
        appPreferences.remoteRulesUrl = url
        _remoteRulesUrl.value = appPreferences.remoteRulesUrl
    }

    fun syncRemoteDetectorRules() {
        viewModelScope.launch {
            _remoteSyncStatus.value = "Syncing..."
            _remoteSyncStatus.value = when (val result = remoteDetectorConfigFetcher.sync()) {
                is RemoteSyncResult.Updated -> "Updated v${result.version}"
                RemoteSyncResult.NotModified -> "Up to date"
                RemoteSyncResult.SkippedNoUrl -> "No URL set"
                is RemoteSyncResult.Rejected -> "Rejected"
                is RemoteSyncResult.NetworkError -> "Offline"
            }
        }
    }

    fun updateRemoteRoastUrl(url: String) {
        appPreferences.remoteRoastCatalogUrl = url
        _remoteRoastUrl.value = appPreferences.remoteRoastCatalogUrl
    }

    fun syncRemoteRoastCatalog() {
        viewModelScope.launch {
            _remoteRoastSyncStatus.value = "Syncing..."
            _remoteRoastSyncStatus.value = when (val result = roastMemeCatalogFetcher.sync()) {
                is RemoteSyncResult.Updated -> "Updated v${result.version}"
                RemoteSyncResult.NotModified -> "Up to date"
                RemoteSyncResult.SkippedNoUrl -> "No URL set"
                is RemoteSyncResult.Rejected -> "Rejected"
                is RemoteSyncResult.NetworkError -> "Offline"
            }
        }
    }
}
