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

private data class PermissionEntry(
    val title: String,
    val subtitle: String,
    val granted: Boolean,
    val onAction: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(
    permissions: PermissionSnapshot,
    bubbleEnabled: Boolean,
    nfcTagPreferred: Boolean,
    fallbackEnabled: Boolean = true,
    dailyGoal: Int,
    memeLanguageState: MemeLanguageState,
    remoteRulesUrl: String,
    remoteSyncStatus: String,
    remoteRoastUrl: String,
    remoteRoastSyncStatus: String,
    onDismiss: () -> Unit,
    onToggleBubble: (Boolean) -> Unit,
    onToggleNfcTagPreferred: (Boolean) -> Unit,
    onToggleFallback: (Boolean) -> Unit = {},
    onSetDailyGoal: (Int) -> Unit,
    onSelectLanguage: (MemeLanguage) -> Unit,
    onResetAutoLanguage: () -> Unit,
    onGrantAccessibility: () -> Unit,
    onGrantOverlay: () -> Unit,
    onGrantUsageStats: () -> Unit,
    onGrantNotifications: () -> Unit,
    onGrantBattery: () -> Unit,
    onUpdateRulesUrl: (String) -> Unit,
    onSyncRules: () -> Unit,
    onUpdateRoastUrl: (String) -> Unit,
    onSyncRoast: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showLanguagePicker by remember { mutableStateOf(false) }
    var showGrantedPermissions by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }

    val allPermissions = listOf(
        PermissionEntry(
            "Accessibility Service",
            "Detects & blocks Reels/Shorts strictly on-device",
            permissions.accessibilityEnabled,
            onGrantAccessibility
        ),
        PermissionEntry(
            "Draw Over Apps",
            "Live floating counter pill & lock overlays",
            permissions.overlayGranted,
            onGrantOverlay
        ),
        PermissionEntry(
            "Notifications",
            "Active shield status & binge alerts",
            permissions.notificationsGranted,
            onGrantNotifications
        ),
        PermissionEntry(
            "Battery Unrestricted",
            "Prevents OS from pausing scheduled locks",
            permissions.batteryOptimizationIgnored,
            onGrantBattery
        ),
        PermissionEntry(
            "Usage Access (Backup)",
            "Optional fallback counter when Accessibility is off",
            permissions.usageStatsGranted,
            onGrantUsageStats
        )
    )
    val missingPermissions = allPermissions.filter { !it.granted }
    val grantedCount = allPermissions.size - missingPermissions.size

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

            // 1. Core Preferences — minimal, 1-tap controls
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "PREFERENCES",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = ObsidianColors.TextMuted
                )

                SettingsToggleRow(
                    title = "On-Screen Mascot Counter",
                    subtitle = "Live reel pill & milestone roasts while scrolling",
                    checked = bubbleEnabled,
                    onCheckedChange = onToggleBubble
                )

                // 3 one-tap Daily Goal presets (instead of repeated -10/+10 clicks)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ObsidianColors.Surface2)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Daily Reel Goal", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        Text(
                            text = "$dailyGoal / day",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = ObsidianColors.Mint
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(15, 30, 50).forEach { goal ->
                            val selected = dailyGoal == goal
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .background(if (selected) ObsidianColors.MintDim else ObsidianColors.Surface1)
                                    .border(
                                        1.dp,
                                        if (selected) ObsidianColors.Mint else ObsidianColors.Hairline,
                                        CircleShape
                                    )
                                    .clickable { onSetDailyGoal(goal) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "$goal reels",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) ObsidianColors.Mint else ObsidianColors.TextSecondary
                                )
                            }
                        }
                    }
                }

                SettingsToggleRow(
                    title = "Use Physical NFC Tag",
                    subtitle = "Require NFC tap for unlock gate (off = auto physical challenge)",
                    checked = nfcTagPreferred,
                    onCheckedChange = onToggleNfcTagPreferred
                )

                SettingsToggleRow(
                    title = "Usage Access Backup Counter",
                    subtitle = "Keep counting & blocking via Usage Access when Accessibility is off",
                    checked = fallbackEnabled,
                    onCheckedChange = onToggleFallback
                )
            }

            // 2. Roast Language — single collapsed row, expands 13 languages only on demand
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val modePrefix = if (memeLanguageState.isManualOverride) "Manual" else "Auto"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ObsidianColors.Surface2)
                        .clickable { showLanguagePicker = !showLanguagePicker }
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Roast Language", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        Text(
                            text = "$modePrefix · ${memeLanguageState.activeLanguage.nativeLabel}",
                            fontSize = 12.sp,
                            color = ObsidianColors.Violet
                        )
                    }
                    Text(
                        text = if (showLanguagePicker) "Done" else "Change",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ObsidianColors.TextSecondary
                    )
                }

                if (showLanguagePicker) {
                    if (memeLanguageState.isManualOverride || memeLanguageState.isLocked) {
                        Text(
                            text = "↺ Reset to Auto-Detect",
                            fontSize = 12.sp,
                            color = ObsidianColors.Mint,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    onResetAutoLanguage()
                                    showLanguagePicker = false
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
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
                                    .background(if (active) ObsidianColors.MintDim else ObsidianColors.Surface2)
                                    .border(
                                        1.dp,
                                        if (active) ObsidianColors.Mint else ObsidianColors.Hairline,
                                        CircleShape
                                    )
                                    .clickable {
                                        onSelectLanguage(lang)
                                        showLanguagePicker = false
                                    }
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
            }

            // 3. Shield Health (Permissions) — surface ONLY missing ones; collapse active ones
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "SHIELD HEALTH",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = ObsidianColors.TextMuted
                )

                missingPermissions.forEach { perm ->
                    PermissionRowItem(perm.title, perm.subtitle, granted = false, onAction = perm.onAction)
                }

                if (grantedCount > 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(ObsidianColors.Surface2)
                            .clickable { showGrantedPermissions = !showGrantedPermissions }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (missingPermissions.isEmpty()) {
                                "All $grantedCount permissions active"
                            } else {
                                "$grantedCount / ${allPermissions.size} permissions active"
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = ObsidianColors.Mint
                        )
                        Text(
                            text = if (showGrantedPermissions) "Hide" else "View",
                            fontSize = 12.sp,
                            color = ObsidianColors.TextMuted
                        )
                    }

                    if (showGrantedPermissions) {
                        allPermissions.filter { it.granted }.forEach { perm ->
                            PermissionRowItem(perm.title, perm.subtitle, granted = true, onAction = perm.onAction)
                        }
                    }
                }
            }

            // 4. Legal & Privacy Policy
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "LEGAL",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = ObsidianColors.TextMuted
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianColors.Surface2)
                        .clickable(onClick = onOpenPrivacyPolicy)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Privacy Policy", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        Text(
                            text = "100% on-device · View policy ↗",
                            fontSize = 12.sp,
                            color = ObsidianColors.Mint
                        )
                    }
                    Text(
                        text = "OPEN",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = ObsidianColors.TextSecondary
                    )
                }
            }

            HorizontalDivider(color = ObsidianColors.Hairline)

            // 4. Discreet collapsed Advanced Sync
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
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ObsidianColors.Surface2)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 14.sp)
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = ObsidianColors.TextSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF041C11),
                checkedTrackColor = ObsidianColors.Mint,
                uncheckedThumbColor = ObsidianColors.TextSecondary,
                uncheckedTrackColor = ObsidianColors.Surface1
            )
        )
    }
}

@Composable
private fun PermissionRowItem(
    title: String,
    subtitle: String,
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
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontSize = 14.sp, color = ObsidianColors.TextPrimary)
            Text(subtitle, fontSize = 12.sp, color = ObsidianColors.TextSecondary)
        }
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
