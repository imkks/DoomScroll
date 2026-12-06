package com.evertrail.doomscroll.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.evertrail.doomscroll.blocking.BlockEngine
import com.evertrail.doomscroll.blocking.BlockOverlayLauncher
import com.evertrail.doomscroll.blocking.BlockUiState
import com.evertrail.doomscroll.bubble.FloatingBubbleController
import com.evertrail.doomscroll.bubble.ReelsCounterFloatingService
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
import com.evertrail.doomscroll.counter.ReelsScrollManager
import com.evertrail.doomscroll.counter.ScrollLiveState
import com.evertrail.doomscroll.counter.fallback.FallbackReelsCounterService
import com.evertrail.doomscroll.counter.fallback.FallbackTierController
import com.evertrail.doomscroll.detector.TargetApps
import com.evertrail.doomscroll.engagement.SealedGuessManager
import com.evertrail.doomscroll.engagement.StatsCalculator
import com.evertrail.doomscroll.engagement.WeeklyStats
import com.evertrail.doomscroll.lock.D1LockAlarmScheduler
import com.evertrail.doomscroll.lock.D1LockController
import com.evertrail.doomscroll.lock.D1LockOverlayLauncher
import com.evertrail.doomscroll.meme.MemeLanguage
import com.evertrail.doomscroll.meme.MemeLanguageState
import com.evertrail.doomscroll.meme.MemeLanguageVoter
import com.evertrail.doomscroll.meme.RoastMemeCatalog
import com.evertrail.doomscroll.meme.RoastMemeCatalogFetcher
import com.evertrail.doomscroll.meme.RoastMemeCatalogStore
import com.evertrail.doomscroll.meme.RoastMemePick
import com.evertrail.doomscroll.meme.RoastMemeSelector
import com.evertrail.doomscroll.widget.WidgetUpdater
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    private val reelsRepository: ReelsRepository,
    private val blockingRepository: BlockingRepository,
    private val reelsScrollManager: ReelsScrollManager,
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
    val d1LockOverlayLauncher: D1LockOverlayLauncher,
    val blockOverlayLauncher: BlockOverlayLauncher,
    val floatingBubbleController: FloatingBubbleController,
    val fallbackTierController: FallbackTierController,
    val permissionChecker: PermissionChecker
) : ViewModel() {

    val lockSchedules: StateFlow<List<LockScheduleEntity>> = d1LockController.observeSchedules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val accessibilityConnected: StateFlow<Boolean> = ReelsAccessibilityService.isConnected
    val foregroundPackage: StateFlow<String?> = ReelsAccessibilityService.foregroundPackage
    val liveScrollState: StateFlow<ScrollLiveState> = reelsScrollManager.liveState
    val bubbleRunning: StateFlow<Boolean> = ReelsCounterFloatingService.isRunning
    val fallbackRunning: StateFlow<Boolean> = FallbackReelsCounterService.isRunning

    val detectorRules: StateFlow<DetectorRules> = detectorRulesStore.rules

    private val _remoteRulesUrl = MutableStateFlow(appPreferences.remoteRulesUrl)
    val remoteRulesUrl: StateFlow<String> = _remoteRulesUrl.asStateFlow()

    private val _remoteSyncStatus = MutableStateFlow("Idle")
    val remoteSyncStatus: StateFlow<String> = _remoteSyncStatus.asStateFlow()

    val memeLanguageState: StateFlow<MemeLanguageState> = memeLanguageVoter.state
    val roastCatalog: StateFlow<RoastMemeCatalog> = roastMemeCatalogStore.catalog

    private val _remoteRoastUrl = MutableStateFlow(appPreferences.remoteRoastCatalogUrl)
    val remoteRoastUrl: StateFlow<String> = _remoteRoastUrl.asStateFlow()

    private val _remoteRoastSyncStatus = MutableStateFlow("Idle")
    val remoteRoastSyncStatus: StateFlow<String> = _remoteRoastSyncStatus.asStateFlow()

    private val _roastRefreshTick = MutableStateFlow(0L)

    private val _dailyGoal = MutableStateFlow(appPreferences.dailyLimitGoal)
    val dailyGoal: StateFlow<Int> = _dailyGoal.asStateFlow()

    private val _fallbackEnabled = MutableStateFlow(appPreferences.fallbackCounterEnabled)
    val fallbackEnabled: StateFlow<Boolean> = _fallbackEnabled.asStateFlow()

    private val _bubbleEnabled = MutableStateFlow(appPreferences.floatingBubbleEnabled)
    val bubbleEnabled: StateFlow<Boolean> = _bubbleEnabled.asStateFlow()

    private val _permissions = MutableStateFlow(permissionChecker.snapshot())
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    val todayCount: StateFlow<Int> = reelsRepository.observeTotalCountForDate()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val todaySplits: StateFlow<List<DailyReelsAppSplitEntity>> = reelsRepository.observeDailySplits()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val blockingConfig: StateFlow<UserBlockingConfigEntity> = blockingRepository.observeConfig()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserBlockingConfigEntity())

    val blockUiState: StateFlow<BlockUiState> = combine(
        blockingRepository.observeConfig(),
        reelsRepository.observeTotalCountForDate()
    ) { _, _ ->
        blockEngine.currentUiState()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BlockUiState())

    val weeklyStats: StateFlow<WeeklyStats?> = combine(
        reelsRepository.observeTotalCountForDate(),
        blockingRepository.observeConfig(),
        _dailyGoal
    ) { _, _, _ ->
        statsCalculator.computeWeeklyStats()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val todayGuess = sealedGuessManager.observeTodayGuess()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val currentRoastPick: StateFlow<RoastMemePick> = combine(
        reelsRepository.observeTotalCountForDate(),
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

    fun refreshPermissions() {
        _permissions.value = permissionChecker.snapshot()
    }

    fun simulateReel(appId: String = TargetApps.INSTAGRAM) {
        viewModelScope.launch {
            reelsRepository.recordReelEvent(
                appId = appId,
                eventTimestampMs = System.currentTimeMillis(),
                initialDwellMs = 3_000L
            )
            widgetUpdater.refreshNow()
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

    fun adjustDailyGoal(delta: Int) {
        appPreferences.dailyLimitGoal = appPreferences.dailyLimitGoal + delta
        _dailyGoal.value = appPreferences.dailyLimitGoal
    }

    fun pauseBlocking(minutes: Long = 5L) {
        viewModelScope.launch {
            blockEngine.pauseBlocking(minutes * 60_000L)
            widgetUpdater.refreshNow()
        }
    }

    fun toggleBubbleEnabled(enabled: Boolean) {
        appPreferences.floatingBubbleEnabled = enabled
        _bubbleEnabled.value = enabled
    }

    fun toggleFallbackEnabled(enabled: Boolean) {
        appPreferences.fallbackCounterEnabled = enabled
        _fallbackEnabled.value = enabled
    }

    fun addBedtimeSchedule() {
        viewModelScope.launch {
            d1LockController.addSchedule(
                label = "Bedtime Lock",
                startMinuteOfDay = 22 * 60,
                endMinuteOfDay = 7 * 60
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
                label = "Focus Lock (1h)",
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

    fun updateRemoteRulesUrl(url: String) {
        appPreferences.remoteRulesUrl = url
        _remoteRulesUrl.value = appPreferences.remoteRulesUrl
    }

    fun syncRemoteDetectorRules() {
        viewModelScope.launch {
            _remoteSyncStatus.value = "Syncing..."
            _remoteSyncStatus.value = when (val result = remoteDetectorConfigFetcher.sync()) {
                is RemoteSyncResult.Updated -> "Updated to v${result.version}"
                RemoteSyncResult.NotModified -> "Up to date (304)"
                RemoteSyncResult.SkippedNoUrl -> "No HTTPS URL configured"
                is RemoteSyncResult.Rejected -> "Rejected: ${result.reason}"
                is RemoteSyncResult.NetworkError -> "Error: ${result.reason}"
            }
        }
    }

    fun resetDetectorRulesToBundled() {
        val bundled = detectorRulesStore.resetToBundled()
        _remoteSyncStatus.value = "Reset to bundled v${bundled.version}"
    }

    fun selectMemeLanguage(language: MemeLanguage) {
        memeLanguageVoter.selectLanguageManually(language)
    }

    fun resetMemeLanguageAutoDetect() {
        memeLanguageVoter.clearLockAndVotes()
    }

    fun nextRoastPreview() {
        roastMemeSelector.consumeNext(todayCount.value)
        _roastRefreshTick.value++
    }

    fun updateRemoteRoastUrl(url: String) {
        appPreferences.remoteRoastCatalogUrl = url
        _remoteRoastUrl.value = appPreferences.remoteRoastCatalogUrl
    }

    fun syncRemoteRoastCatalog() {
        viewModelScope.launch {
            _remoteRoastSyncStatus.value = "Syncing..."
            _remoteRoastSyncStatus.value = when (val result = roastMemeCatalogFetcher.sync()) {
                is RemoteSyncResult.Updated -> "Updated to v${result.version}"
                RemoteSyncResult.NotModified -> "Up to date (304)"
                RemoteSyncResult.SkippedNoUrl -> "No HTTPS URL configured"
                is RemoteSyncResult.Rejected -> "Rejected: ${result.reason}"
                is RemoteSyncResult.NetworkError -> "Error: ${result.reason}"
            }
        }
    }

    fun resetRoastCatalogToBundled() {
        val bundled = roastMemeCatalogStore.resetToBundled()
        _remoteRoastSyncStatus.value = "Reset to bundled v${bundled.version}"
    }
}
