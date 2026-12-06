package com.evertrail.doomscroll.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.evertrail.doomscroll.bubble.FloatingBubbleController
import com.evertrail.doomscroll.bubble.ReelsCounterFloatingService
import com.evertrail.doomscroll.core.data.db.entity.DailyReelsAppSplitEntity
import com.evertrail.doomscroll.core.data.db.entity.UserBlockingConfigEntity
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.core.data.repository.BlockingRepository
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import com.evertrail.doomscroll.core.permission.PermissionChecker
import com.evertrail.doomscroll.core.permission.PermissionSnapshot
import com.evertrail.doomscroll.counter.ReelsAccessibilityService
import com.evertrail.doomscroll.counter.ReelsScrollManager
import com.evertrail.doomscroll.counter.ScrollLiveState
import com.evertrail.doomscroll.detector.TargetApps
import com.evertrail.doomscroll.widget.WidgetUpdater
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    private val reelsRepository: ReelsRepository,
    private val blockingRepository: BlockingRepository,
    private val reelsScrollManager: ReelsScrollManager,
    private val appPreferences: AppPreferences,
    private val widgetUpdater: WidgetUpdater,
    val floatingBubbleController: FloatingBubbleController,
    val permissionChecker: PermissionChecker
) : ViewModel() {

    val accessibilityConnected: StateFlow<Boolean> = ReelsAccessibilityService.isConnected
    val liveScrollState: StateFlow<ScrollLiveState> = reelsScrollManager.liveState
    val bubbleRunning: StateFlow<Boolean> = ReelsCounterFloatingService.isRunning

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
            blockingRepository.updateConfig { it.copy(isBlockEnabled = enabled) }
            widgetUpdater.refreshNow()
        }
    }

    fun toggleBubbleEnabled(enabled: Boolean) {
        appPreferences.floatingBubbleEnabled = enabled
        _bubbleEnabled.value = enabled
    }
}
