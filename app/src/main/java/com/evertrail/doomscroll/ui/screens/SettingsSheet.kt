package com.evertrail.doomscroll.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.evertrail.doomscroll.core.permission.PermissionSnapshot
import com.evertrail.doomscroll.meme.MemeLanguage
import com.evertrail.doomscroll.meme.MemeLanguageState
import com.evertrail.doomscroll.ui.theme.ObsidianColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(
    permissions: PermissionSnapshot,
    bubbleEnabled: Boolean,
    dailyGoal: Int,
    memeLanguageState: MemeLanguageState,
    remoteRulesUrl: String,
    remoteSyncStatus: String,
    remoteRoastUrl: String,
    remoteRoastSyncStatus: String,
    onDismiss: () -> Unit,
    onToggleBubble: (Boolean) -> Unit,
    onAdjustDailyGoal: (Int) -> Unit,
    onSelectLanguage: (MemeLanguage) -> Unit,
    onResetAutoLanguage: () -> Unit,
    onGrantAccessibility: () -> Unit,
    onGrantOverlay: () -> Unit,
    onGrantUsageStats: () -> Unit,
    onGrantNotifications: () -> Unit,
    onGrantBattery: () -> Unit,
    onGrantActivityRecognition: () -> Unit,
    onUpdateRulesUrl: (String) -> Unit,
    onSyncRules: () -> Unit,
    onUpdateRoastUrl: (String) -> Unit,
    onSyncRoast: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showAdvanced by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianColors.Surface1,
        contentColor = ObsidianColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                color = ObsidianColors.TextPrimary
            )

            // 1. On-screen counter & daily goal
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "PREFERENCES",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = ObsidianColors.TextMuted
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ObsidianColors.Surface2)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("On-Screen Mascot Counter", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        Text(
                            "Live reel pill while scrolling",
                            fontSize = 12.sp,
                            color = ObsidianColors.TextSecondary
                        )
                    }
                    Switch(
                        checked = bubbleEnabled,
                        onCheckedChange = onToggleBubble,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF041C11),
                            checkedTrackColor = ObsidianColors.Mint,
                            uncheckedThumbColor = ObsidianColors.TextSecondary,
                            uncheckedTrackColor = ObsidianColors.Surface1
                        )
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ObsidianColors.Surface2)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Daily Reel Goal", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SmallPillAction("−10") { onAdjustDailyGoal(-10) }
                        Text(
                            text = "$dailyGoal",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = ObsidianColors.Mint
                        )
                        SmallPillAction("+10") { onAdjustDailyGoal(+10) }
                    }
                }
            }

            // 2. Roast Language
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val modeTag = if (memeLanguageState.isManualOverride) "Manual" else "Auto-Detected"
                    Text(
                        text = "ROAST LANGUAGE · $modeTag",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = ObsidianColors.Violet
                    )
                    if (memeLanguageState.isLocked || memeLanguageState.isManualOverride) {
                        Text(
                            text = "Auto",
                            fontSize = 12.sp,
                            color = ObsidianColors.TextSecondary,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onResetAutoLanguage)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MemeLanguage.entries.forEach { lang ->
                        val active = memeLanguageState.activeLanguage == lang
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (active) ObsidianColors.MintDim else ObsidianColors.Surface2
                                )
                                .border(
                                    1.dp,
                                    if (active) ObsidianColors.Mint else ObsidianColors.Hairline,
                                    CircleShape
                                )
                                .clickable { onSelectLanguage(lang) }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = lang.nativeLabel,
                                fontSize = 13.sp,
                                color = if (active) ObsidianColors.Mint else ObsidianColors.TextPrimary,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            // 3. Shield Permissions
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "SHIELD PERMISSIONS",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = ObsidianColors.TextMuted
                )
                PermissionRowItem("Accessibility Service", permissions.accessibilityEnabled, onGrantAccessibility)
                PermissionRowItem("Draw Over Apps", permissions.overlayGranted, onGrantOverlay)
                PermissionRowItem("Notifications", permissions.notificationsGranted, onGrantNotifications)
                PermissionRowItem("Battery Unrestricted", permissions.batteryOptimizationIgnored, onGrantBattery)
                PermissionRowItem("Usage Access (Backup)", permissions.usageStatsGranted, onGrantUsageStats)
                PermissionRowItem("Walk Gate Sensor", permissions.activityRecognitionGranted, onGrantActivityRecognition)
            }

            HorizontalDivider(color = ObsidianColors.Hairline)

            // 4. Discreet collapsed Advanced Sync (kept out of everyday consumer view)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showAdvanced = !showAdvanced }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Advanced Sync",
                    fontSize = 13.sp,
                    color = ObsidianColors.TextMuted
                )
                Text(
                    text = if (showAdvanced) "Hide" else "Show",
                    fontSize = 12.sp,
                    color = ObsidianColors.TextMuted
                )
            }

            if (showAdvanced) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = remoteRulesUrl,
                        onValueChange = onUpdateRulesUrl,
                        label = { Text("Detector Rules HTTPS URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(remoteSyncStatus, fontSize = 12.sp, color = ObsidianColors.TextSecondary)
                        TextButton(onClick = onSyncRules) { Text("Sync Rules") }
                    }
                    OutlinedTextField(
                        value = remoteRoastUrl,
                        onValueChange = onUpdateRoastUrl,
                        label = { Text("Roast Catalog HTTPS URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(remoteRoastSyncStatus, fontSize = 12.sp, color = ObsidianColors.TextSecondary)
                        TextButton(onClick = onSyncRoast) { Text("Sync Roasts") }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PermissionRowItem(
    title: String,
    granted: Boolean,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianColors.Surface2)
            .clickable(enabled = !granted, onClick = onAction)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 14.sp, color = ObsidianColors.TextPrimary)
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(if (granted) ObsidianColors.MintDim else ObsidianColors.AmberDim)
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(
                text = if (granted) "ACTIVE" else "ENABLE",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (granted) ObsidianColors.Mint else ObsidianColors.Amber
            )
        }
    }
}

@Composable
private fun SmallPillAction(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(ObsidianColors.Surface1)
            .border(1.dp, ObsidianColors.HairlineStrong, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            color = ObsidianColors.TextPrimary
        )
    }
}
