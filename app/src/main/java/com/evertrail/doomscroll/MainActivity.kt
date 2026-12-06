package com.evertrail.doomscroll

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.evertrail.doomscroll.blocking.BlockDecision
import com.evertrail.doomscroll.detector.TargetApps
import com.evertrail.doomscroll.engagement.ReelRecallOverlayActivity
import com.evertrail.doomscroll.engagement.SealedGuessActivity
import com.evertrail.doomscroll.lock.D1LockController
import com.evertrail.doomscroll.meme.MemeLanguage
import com.evertrail.doomscroll.ui.MainViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                FunctionalShellScreen()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FunctionalShellScreen(
    viewModel: MainViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val todayCount by viewModel.todayCount.collectAsStateWithLifecycle()
    val todaySplits by viewModel.todaySplits.collectAsStateWithLifecycle()
    val blockingConfig by viewModel.blockingConfig.collectAsStateWithLifecycle()
    val blockUiState by viewModel.blockUiState.collectAsStateWithLifecycle()
    val accessibilityConnected by viewModel.accessibilityConnected.collectAsStateWithLifecycle()
    val foregroundPackage by viewModel.foregroundPackage.collectAsStateWithLifecycle()
    val liveScrollState by viewModel.liveScrollState.collectAsStateWithLifecycle()
    val bubbleRunning by viewModel.bubbleRunning.collectAsStateWithLifecycle()
    val bubbleEnabled by viewModel.bubbleEnabled.collectAsStateWithLifecycle()
    val fallbackRunning by viewModel.fallbackRunning.collectAsStateWithLifecycle()
    val fallbackEnabled by viewModel.fallbackEnabled.collectAsStateWithLifecycle()
    val lockSchedules by viewModel.lockSchedules.collectAsStateWithLifecycle()
    val weeklyStats by viewModel.weeklyStats.collectAsStateWithLifecycle()
    val todayGuess by viewModel.todayGuess.collectAsStateWithLifecycle()
    val dailyGoal by viewModel.dailyGoal.collectAsStateWithLifecycle()
    val detectorRules by viewModel.detectorRules.collectAsStateWithLifecycle()
    val remoteRulesUrl by viewModel.remoteRulesUrl.collectAsStateWithLifecycle()
    val remoteSyncStatus by viewModel.remoteSyncStatus.collectAsStateWithLifecycle()
    val memeLanguageState by viewModel.memeLanguageState.collectAsStateWithLifecycle()
    val roastCatalog by viewModel.roastCatalog.collectAsStateWithLifecycle()
    val currentRoastPick by viewModel.currentRoastPick.collectAsStateWithLifecycle()
    val remoteRoastUrl by viewModel.remoteRoastUrl.collectAsStateWithLifecycle()
    val remoteRoastSyncStatus by viewModel.remoteRoastSyncStatus.collectAsStateWithLifecycle()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "DoomScroll — Functional Shell (Complete)",
                style = MaterialTheme.typography.titleLarge
            )

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Accessibility Service: ${if (accessibilityConnected) "CONNECTED" else "DISCONNECTED"}",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Active App: ${liveScrollState.activeAppId ?: "none"} | FG: ${foregroundPackage ?: "-"} | Session: ${liveScrollState.sessionReelCount}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "Video ID: ${liveScrollState.activeVideoId ?: "-"} | Audio: ${liveScrollState.lastAudioState ?: "-"}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Today's Reels: $todayCount",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    if (todaySplits.isEmpty()) {
                        Text("No reels recorded yet today.")
                    } else {
                        todaySplits.forEach { split ->
                            Text("${split.displayName}: ${split.reelCount} (${split.viewDurationMs / 1000}s)")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { viewModel.simulateReel(TargetApps.INSTAGRAM) }) {
                            Text("+1 IG Reel")
                        }
                        OutlinedButton(onClick = { viewModel.simulateReel(TargetApps.YOUTUBE) }) {
                            Text("+1 YT Short")
                        }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Blocking Engine", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "State: ${blockUiState.status} • Remaining: ${blockUiState.remainingReels}/${blockingConfig.reelsAllowedCount}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                "Window: ${blockingConfig.reelsAllowedValidForMillis / 60_000}m • Cooldown: ${blockingConfig.cooldownTimeInMillis / 60_000}m",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = blockingConfig.isBlockEnabled,
                            onCheckedChange = viewModel::toggleBlocking
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { viewModel.adjustAllowedReels(-5) }) { Text("-5 Limit") }
                        OutlinedButton(onClick = { viewModel.adjustAllowedReels(+5) }) { Text("+5 Limit") }
                        OutlinedButton(onClick = { viewModel.adjustWindowMinutes(15) }) { Text("+15m Win") }
                        OutlinedButton(onClick = { viewModel.adjustCooldownMinutes(30) }) { Text("+30m CD") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { viewModel.activateHardBlock(15L) }) { Text("Hard Block") }
                        OutlinedButton(onClick = viewModel::clearHardBlock) { Text("Clear HB") }
                        OutlinedButton(onClick = { viewModel.pauseBlocking(5L) }) { Text("Pause 5m") }
                        OutlinedButton(
                            onClick = {
                                viewModel.blockOverlayLauncher.launch(
                                    context,
                                    TargetApps.INSTAGRAM,
                                    BlockDecision.SHOW_REELS_EXHAUSTED
                                )
                            }
                        ) { Text("Overlay") }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Floating Bubble", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (bubbleRunning) "Status: ACTIVE" else "Status: STOPPED",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = bubbleEnabled,
                            onCheckedChange = viewModel::toggleBubbleEnabled
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                viewModel.floatingBubbleController.clearHideCooldown()
                                viewModel.floatingBubbleController.showIfEligible(context, todayCount)
                            }
                        ) {
                            Text("Show Bubble")
                        }
                        OutlinedButton(
                            onClick = { viewModel.floatingBubbleController.hide(context) }
                        ) {
                            Text("Hide")
                        }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("D1 Scheduled Locks", style = MaterialTheme.typography.titleMedium)
                    if (lockSchedules.isEmpty()) {
                        Text("No scheduled locks configured.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        lockSchedules.forEach { schedule ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(schedule.label, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "${D1LockController.formatMinutes(schedule.startMinuteOfDay)} - ${D1LockController.formatMinutes(schedule.endMinuteOfDay)}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Switch(
                                        checked = schedule.isEnabled,
                                        onCheckedChange = { viewModel.toggleLockSchedule(schedule, it) }
                                    )
                                    OutlinedButton(onClick = { viewModel.deleteLockSchedule(schedule.id) }) {
                                        Text("Del")
                                    }
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = viewModel::addActiveOneHourSchedule) { Text("+1h Now") }
                        OutlinedButton(onClick = viewModel::addBedtimeSchedule) { Text("+Bedtime") }
                        OutlinedButton(
                            onClick = {
                                viewModel.d1LockOverlayLauncher.launch(
                                    context = context,
                                    sourceAppId = TargetApps.INSTAGRAM,
                                    scheduleLabel = "Test Lock",
                                    endMinuteOfDay = 23 * 60,
                                    scheduleId = -1L
                                )
                            }
                        ) { Text("Test D1") }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Fallback Counter (No-A11y)", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (fallbackRunning) "Status: ACTIVE" else "Status: STOPPED",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = fallbackEnabled,
                            onCheckedChange = { enabled ->
                                viewModel.toggleFallbackEnabled(enabled)
                                viewModel.fallbackTierController.syncTierState(context)
                            }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { viewModel.fallbackTierController.syncTierState(context) }) {
                            Text("Sync Tier")
                        }
                        OutlinedButton(onClick = { viewModel.fallbackTierController.stopFallback(context) }) {
                            Text("Stop Fallback")
                        }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Stats, Streak & Engagement", style = MaterialTheme.typography.titleMedium)
                    val stats = weeklyStats
                    if (stats != null) {
                        val peak = stats.todayPeakHour?.let { "%02d:00".format(it) } ?: "-"
                        Text(
                            "Rot Score: ${stats.todayRotScore}/100 • Streak: ${stats.limitStreakDays}d",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "7d Total: ${stats.totalReels7d} reels (avg ${stats.averageReelsPerDay}/day) • Peak Hour: $peak",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(
                        "Daily Goal: $dailyGoal reels",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { viewModel.adjustDailyGoal(-10) }) { Text("-10 Goal") }
                        OutlinedButton(onClick = { viewModel.adjustDailyGoal(+10) }) { Text("+10 Goal") }
                    }
                    val guessInfo = todayGuess?.let { "Today's Guess: ${it.guessedCount} reels" }
                        ?: "No guess sealed today"
                    Text(guessInfo, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                context.startActivity(
                                    SealedGuessActivity.createIntent(context, SealedGuessActivity.MODE_SEAL)
                                )
                            }
                        ) { Text("Seal Guess") }
                        OutlinedButton(
                            onClick = {
                                context.startActivity(
                                    SealedGuessActivity.createIntent(context, SealedGuessActivity.MODE_REVEAL)
                                )
                            }
                        ) { Text("Reveal") }
                        OutlinedButton(
                            onClick = {
                                context.startActivity(ReelRecallOverlayActivity.createIntent(context))
                            }
                        ) { Text("Reel Recall") }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Remote Detector Rules (HTTPS)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Active: v${detectorRules.version} (${detectorRules.updatedAt}) • $remoteSyncStatus",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = remoteRulesUrl,
                        onValueChange = viewModel::updateRemoteRulesUrl,
                        label = { Text("Rules JSON URL (https://...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = viewModel::syncRemoteDetectorRules) {
                            Text("Sync Rules")
                        }
                        OutlinedButton(onClick = viewModel::resetDetectorRulesToBundled) {
                            Text("Reset Defaults")
                        }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val lockMode = when {
                        memeLanguageState.isManualOverride -> "Manual"
                        memeLanguageState.isLocked -> "Auto-locked"
                        else -> "Auto-detecting (${memeLanguageState.votes.values.sum()} votes)"
                    }
                    Text("Meme & Language", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Active: ${memeLanguageState.activeLanguage.nativeLabel} (${memeLanguageState.activeLanguage.code}) • $lockMode",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "Catalog: v${roastCatalog.version} (${roastCatalog.totalMemeCount} memes) • $remoteRoastSyncStatus",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "\"${currentRoastPick.formattedCaption}\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        MemeLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = memeLanguageState.activeLanguage == lang,
                                onClick = { viewModel.selectMemeLanguage(lang) },
                                label = { Text(lang.nativeLabel) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = viewModel::nextRoastPreview) {
                            Text("Next Roast")
                        }
                        OutlinedButton(onClick = viewModel::resetMemeLanguageAutoDetect) {
                            Text("Auto-Detect")
                        }
                    }
                    OutlinedTextField(
                        value = remoteRoastUrl,
                        onValueChange = viewModel::updateRemoteRoastUrl,
                        label = { Text("Roast Catalog URL (https://...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = viewModel::syncRemoteRoastCatalog) {
                            Text("Sync Catalog")
                        }
                        OutlinedButton(onClick = viewModel::resetRoastCatalogToBundled) {
                            Text("Reset Catalog")
                        }
                    }
                }
            }

            Text("Permissions", style = MaterialTheme.typography.titleMedium)

            PermissionRow(
                title = "Accessibility Service",
                granted = permissions.accessibilityEnabled,
                onAction = { context.startActivity(viewModel.permissionChecker.accessibilitySettingsIntent()) }
            )
            HorizontalDivider()
            PermissionRow(
                title = "Draw Over Other Apps",
                granted = permissions.overlayGranted,
                onAction = { context.startActivity(viewModel.permissionChecker.overlaySettingsIntent()) }
            )
            HorizontalDivider()
            PermissionRow(
                title = "Usage Access (Fallback)",
                granted = permissions.usageStatsGranted,
                onAction = { context.startActivity(viewModel.permissionChecker.usageStatsSettingsIntent()) }
            )
            HorizontalDivider()
            PermissionRow(
                title = "Notifications",
                granted = permissions.notificationsGranted,
                onAction = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        runtimePermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            )
            HorizontalDivider()
            PermissionRow(
                title = "Ignore Battery Optimizations",
                granted = permissions.batteryOptimizationIgnored,
                onAction = { context.startActivity(viewModel.permissionChecker.batteryOptimizationIntent()) }
            )
            HorizontalDivider()
            PermissionRow(
                title = "Activity Recognition (Walk Gate)",
                granted = permissions.activityRecognitionGranted,
                onAction = {
                    runtimePermissionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                }
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = if (granted) "GRANTED" else "MISSING",
                style = MaterialTheme.typography.labelSmall
            )
        }
        OutlinedButton(onClick = onAction, enabled = !granted) {
            Text(if (granted) "OK" else "Grant")
        }
    }
}
