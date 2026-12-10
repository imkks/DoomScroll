package com.evertrail.doomscroll

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.evertrail.doomscroll.core.config.LegalLinks
import com.evertrail.doomscroll.engagement.SealedGuessActivity
import com.evertrail.doomscroll.ui.MainViewModel
import com.evertrail.doomscroll.ui.components.AccessibilityDisclosureDialog
import com.evertrail.doomscroll.ui.components.AppTab
import com.evertrail.doomscroll.ui.components.FloatingBottomDock
import com.evertrail.doomscroll.ui.components.UsageAccessDisclosureDialog
import com.evertrail.doomscroll.ui.screens.BlockScreen
import com.evertrail.doomscroll.ui.screens.HomeScreen
import com.evertrail.doomscroll.ui.screens.OnboardingScreen
import com.evertrail.doomscroll.ui.screens.SettingsSheet
import com.evertrail.doomscroll.ui.screens.StatsScreen
import com.evertrail.doomscroll.ui.theme.ObsidianColors
import com.evertrail.doomscroll.ui.theme.ObsidianTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ObsidianTheme {
                DoomScrollApp()
            }
        }
    }
}

@Composable
private fun DoomScrollApp(
    viewModel: MainViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedTab by rememberSaveable { mutableStateOf(AppTab.HOME) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showAccessibilityDisclosure by rememberSaveable { mutableStateOf(false) }
    var showUsageAccessDisclosure by rememberSaveable { mutableStateOf(false) }

    val openPrivacyPolicy = {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(LegalLinks.PRIVACY_POLICY_URL))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
        Unit
    }

    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val onboardingCompleted by viewModel.onboardingCompleted.collectAsStateWithLifecycle()
    val todayCount by viewModel.todayCount.collectAsStateWithLifecycle()
    val todayWatchMinutes by viewModel.todayWatchMinutes.collectAsStateWithLifecycle()
    val todaySplits by viewModel.todaySplits.collectAsStateWithLifecycle()
    val blockingConfig by viewModel.blockingConfig.collectAsStateWithLifecycle()
    val blockUiState by viewModel.blockUiState.collectAsStateWithLifecycle()
    val accessibilityConnected by viewModel.accessibilityConnected.collectAsStateWithLifecycle()
    val fallbackRunning by viewModel.fallbackRunning.collectAsStateWithLifecycle()
    val bubbleEnabled by viewModel.bubbleEnabled.collectAsStateWithLifecycle()
    val nfcTagPreferred by viewModel.nfcTagPreferred.collectAsStateWithLifecycle()
    val fallbackEnabled by viewModel.fallbackEnabled.collectAsStateWithLifecycle()
    val lockSchedules by viewModel.lockSchedules.collectAsStateWithLifecycle()
    val weeklyStats by viewModel.weeklyStats.collectAsStateWithLifecycle()
    val todayGuess by viewModel.todayGuess.collectAsStateWithLifecycle()
    val dailyGoal by viewModel.dailyGoal.collectAsStateWithLifecycle()
    val memeLanguageState by viewModel.memeLanguageState.collectAsStateWithLifecycle()
    val remoteRulesUrl by viewModel.remoteRulesUrl.collectAsStateWithLifecycle()
    val remoteSyncStatus by viewModel.remoteSyncStatus.collectAsStateWithLifecycle()
    val remoteRoastUrl by viewModel.remoteRoastUrl.collectAsStateWithLifecycle()
    val remoteRoastSyncStatus by viewModel.remoteRoastSyncStatus.collectAsStateWithLifecycle()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshCurrentDate()
                viewModel.refreshPermissions()
                viewModel.fallbackTierController.syncTierState(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissions()
        if (!granted) {
            runCatching {
                context.startActivity(viewModel.permissionChecker.notificationSettingsIntent())
            }
        }
    }

    val requestNotificationsPermission: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasRuntimeGrant = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (hasRuntimeGrant) {
                runCatching {
                    context.startActivity(viewModel.permissionChecker.notificationSettingsIntent())
                }
            } else {
                runtimePermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            runCatching {
                context.startActivity(viewModel.permissionChecker.notificationSettingsIntent())
            }
        }
    }

    if (!onboardingCompleted) {
        OnboardingScreen(
            permissions = permissions,
            onGrantAccessibility = { showAccessibilityDisclosure = true },
            onGrantOverlay = {
                context.startActivity(viewModel.permissionChecker.overlaySettingsIntent())
            },
            onGrantNotifications = requestNotificationsPermission,
            onComplete = viewModel::completeOnboarding
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianColors.Canvas)
                .statusBarsPadding()
        ) {
            when (selectedTab) {
                AppTab.HOME -> HomeScreen(
                    todayCount = todayCount,
                    todayWatchMinutes = todayWatchMinutes,
                    dailyGoal = dailyGoal,
                    weeklyStats = weeklyStats,
                    blockingConfig = blockingConfig,
                    blockUiState = blockUiState,
                    todayGuess = todayGuess,
                    permissions = permissions,
                    accessibilityConnected = accessibilityConnected,
                    fallbackRunning = fallbackRunning,
                    fallbackEnabled = fallbackEnabled,
                    onOpenSettings = { showSettings = true },
                    onLockAllNow = { viewModel.activateHardBlock(30L) },
                    onClearHardBlock = viewModel::clearHardBlock,
                    onEnableShield = { viewModel.toggleBlocking(true) },
                    onOpenSealedGuess = { hasGuess ->
                        val mode = if (hasGuess) SealedGuessActivity.MODE_REVEAL else SealedGuessActivity.MODE_SEAL
                        context.startActivity(SealedGuessActivity.createIntent(context, mode))
                    }
                )
                AppTab.BLOCK -> BlockScreen(
                    blockingConfig = blockingConfig,
                    blockUiState = blockUiState,
                    lockSchedules = lockSchedules,
                    onToggleBlocking = viewModel::toggleBlocking,
                    onApplyShieldMode = viewModel::applyShieldMode,
                    onAdjustAllowedReels = viewModel::adjustAllowedReels,
                    onAdjustWindowMinutes = viewModel::adjustWindowMinutes,
                    onAdjustCooldownMinutes = viewModel::adjustCooldownMinutes,
                    onActivateHardBlock = viewModel::activateHardBlock,
                    onClearHardBlock = viewModel::clearHardBlock,
                    onAddBedtimeSchedule = viewModel::addBedtimeSchedule,
                    onAddDeepWorkSchedule = viewModel::addDeepWorkSchedule,
                    onAddOneHourSchedule = viewModel::addActiveOneHourSchedule,
                    onAddCustomSchedule = viewModel::addCustomSchedule,
                    onToggleSchedule = viewModel::toggleLockSchedule,
                    onDeleteSchedule = viewModel::deleteLockSchedule
                )
                AppTab.STATS -> StatsScreen(
                    todayCount = todayCount,
                    dailyGoal = dailyGoal,
                    todaySplits = todaySplits,
                    weeklyStats = weeklyStats
                )
            }

            FloatingBottomDock(
                selectedTab = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
            )
        }

        if (showSettings) {
            SettingsSheet(
                permissions = permissions,
                bubbleEnabled = bubbleEnabled,
                nfcTagPreferred = nfcTagPreferred,
                fallbackEnabled = fallbackEnabled,
                dailyGoal = dailyGoal,
                memeLanguageState = memeLanguageState,
                remoteRulesUrl = remoteRulesUrl,
                remoteSyncStatus = remoteSyncStatus,
                remoteRoastUrl = remoteRoastUrl,
                remoteRoastSyncStatus = remoteRoastSyncStatus,
                onDismiss = { showSettings = false },
                onToggleBubble = viewModel::toggleBubbleEnabled,
                onToggleNfcTagPreferred = viewModel::toggleNfcTagPreferred,
                onToggleFallback = { enabled ->
                    viewModel.toggleFallbackEnabled(context, enabled)
                    if (enabled && !permissions.usageStatsGranted) {
                        showUsageAccessDisclosure = true
                    }
                },
                onSetDailyGoal = viewModel::setDailyGoal,
                onSelectLanguage = viewModel::selectMemeLanguage,
                onResetAutoLanguage = viewModel::resetMemeLanguageAutoDetect,
                onGrantAccessibility = { showAccessibilityDisclosure = true },
                onGrantOverlay = {
                    context.startActivity(viewModel.permissionChecker.overlaySettingsIntent())
                },
                onGrantUsageStats = { showUsageAccessDisclosure = true },
                onGrantNotifications = requestNotificationsPermission,
                onGrantBattery = {
                    context.startActivity(viewModel.permissionChecker.batteryOptimizationIntent())
                },
                onUpdateRulesUrl = viewModel::updateRemoteRulesUrl,
                onSyncRules = viewModel::syncRemoteDetectorRules,
                onUpdateRoastUrl = viewModel::updateRemoteRoastUrl,
                onSyncRoast = viewModel::syncRemoteRoastCatalog,
                onOpenPrivacyPolicy = openPrivacyPolicy
            )
        }
    }

    if (showAccessibilityDisclosure) {
        AccessibilityDisclosureDialog(
            onAccept = {
                showAccessibilityDisclosure = false
                context.startActivity(viewModel.permissionChecker.accessibilitySettingsIntent())
            },
            onDecline = { showAccessibilityDisclosure = false },
            onOpenPrivacyPolicy = openPrivacyPolicy
        )
    }

    if (showUsageAccessDisclosure) {
        UsageAccessDisclosureDialog(
            onAccept = {
                showUsageAccessDisclosure = false
                context.startActivity(viewModel.permissionChecker.usageStatsSettingsIntent())
            },
            onDecline = { showUsageAccessDisclosure = false },
            onOpenPrivacyPolicy = openPrivacyPolicy
        )
    }
}
