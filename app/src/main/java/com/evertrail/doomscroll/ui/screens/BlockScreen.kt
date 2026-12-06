package com.evertrail.doomscroll.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import com.evertrail.doomscroll.blocking.BlockStatus
import com.evertrail.doomscroll.blocking.BlockUiState
import com.evertrail.doomscroll.core.data.db.entity.LockScheduleEntity
import com.evertrail.doomscroll.core.data.db.entity.UserBlockingConfigEntity
import com.evertrail.doomscroll.lock.D1LockController
import com.evertrail.doomscroll.ui.components.ObsidianCard
import com.evertrail.doomscroll.ui.theme.ObsidianColors

private data class ShieldPreset(
    val name: String,
    val subtitle: String,
    val reelsAllowed: Int,
    val windowMinutes: Long,
    val cooldownMinutes: Long
)

private val SHIELD_PRESETS = listOf(
    ShieldPreset("Strict", "10 reels · 30m lock", reelsAllowed = 10, windowMinutes = 30L, cooldownMinutes = 30L),
    ShieldPreset("Balanced", "20 reels · 30m lock", reelsAllowed = 20, windowMinutes = 60L, cooldownMinutes = 30L),
    ShieldPreset("Chill", "35 reels · 15m lock", reelsAllowed = 35, windowMinutes = 60L, cooldownMinutes = 15L)
)

@Composable
fun BlockScreen(
    blockingConfig: UserBlockingConfigEntity,
    blockUiState: BlockUiState,
    lockSchedules: List<LockScheduleEntity>,
    onToggleBlocking: (Boolean) -> Unit,
    onApplyShieldMode: (reelsAllowed: Int, windowMinutes: Long, cooldownMinutes: Long) -> Unit,
    onAdjustAllowedReels: (Int) -> Unit,
    onAdjustWindowMinutes: (Long) -> Unit,
    onAdjustCooldownMinutes: (Long) -> Unit,
    onActivateHardBlock: (Long) -> Unit,
    onClearHardBlock: () -> Unit,
    onAddBedtimeSchedule: () -> Unit,
    onAddDeepWorkSchedule: () -> Unit,
    onAddOneHourSchedule: () -> Unit,
    onAddCustomSchedule: (String, Int, Int) -> Unit,
    onToggleSchedule: (LockScheduleEntity, Boolean) -> Unit,
    onDeleteSchedule: (Long) -> Unit
) {
    var selectedHardBlockMin by remember { mutableLongStateOf(30L) }
    var showCustomRules by remember { mutableStateOf(false) }
    var showAddScheduleDialog by remember { mutableStateOf(false) }
    val isHardBlocked = blockUiState.status == BlockStatus.BLOCK_ACTIVE

    val currentWindowMin = blockingConfig.reelsAllowedValidForMillis / 60_000L
    val currentCooldownMin = blockingConfig.cooldownTimeInMillis / 60_000L

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 14.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header + Master Guard Switch
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Block",
                style = MaterialTheme.typography.headlineLarge,
                color = ObsidianColors.TextPrimary
            )
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(ObsidianColors.Surface1)
                    .border(1.dp, ObsidianColors.Hairline, CircleShape)
                    .padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (blockingConfig.isBlockEnabled) "Guard On" else "Guard Off",
                    color = if (blockingConfig.isBlockEnabled) ObsidianColors.Mint else ObsidianColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Switch(
                    checked = blockingConfig.isBlockEnabled,
                    onCheckedChange = onToggleBlocking,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF041C11),
                        checkedTrackColor = ObsidianColors.Mint,
                        uncheckedThumbColor = ObsidianColors.TextSecondary,
                        uncheckedTrackColor = ObsidianColors.Surface2
                    )
                )
            }
        }

        // Instant Hard Lock Card — 3 crisp choices (30m default, 1h, 2h)
        ObsidianCard(
            accentBorder = ObsidianColors.Crimson.copy(alpha = 0.42f),
            backgroundColor = Color(0xFF140D11)
        ) {
            Text(
                text = "Instant Hard Lock",
                style = MaterialTheme.typography.titleLarge,
                color = ObsidianColors.TextPrimary
            )
            Text(
                text = "Cut off Instagram, YouTube Shorts, TikTok & browser reels right now.",
                style = MaterialTheme.typography.bodyMedium,
                color = ObsidianColors.TextSecondary
            )

            if (isHardBlocked) {
                val minsLeft = ((blockUiState.hardBlockValidTill - System.currentTimeMillis()) / 60_000L)
                    .coerceAtLeast(1L)
                Text(
                    text = "ACTIVE · ${minsLeft}m remaining",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = ObsidianColors.Crimson,
                    fontSize = 13.sp
                )
                Button(
                    onClick = onClearHardBlock,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ObsidianColors.Surface2,
                        contentColor = ObsidianColors.TextPrimary
                    )
                ) {
                    Text("End Hard Lock", fontWeight = FontWeight.SemiBold)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(30L to "30m", 60L to "1h", 120L to "2h").forEach { (mins, label) ->
                        val selected = selectedHardBlockMin == mins
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .background(
                                    if (selected) ObsidianColors.Crimson.copy(alpha = 0.22f)
                                    else ObsidianColors.Surface2
                                )
                                .border(
                                    1.dp,
                                    if (selected) ObsidianColors.Crimson else ObsidianColors.Hairline,
                                    CircleShape
                                )
                                .clickable { selectedHardBlockMin = mins }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) ObsidianColors.TextPrimary else ObsidianColors.TextSecondary
                            )
                        }
                    }
                }

                Button(
                    onClick = { onActivateHardBlock(selectedHardBlockMin) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ObsidianColors.Crimson,
                        contentColor = Color.White
                    )
                ) {
                    val label = if (selectedHardBlockMin >= 60L) "${selectedHardBlockMin / 60}h" else "${selectedHardBlockMin}m"
                    Text("Lock All Reels · $label", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
            }
        }

        // Auto-Limit — 3 one-tap Shield Modes (replaces 6 manual stepper buttons)
        ObsidianCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Shield Intensity",
                    style = MaterialTheme.typography.titleLarge,
                    color = ObsidianColors.TextPrimary
                )
                Text(
                    text = if (showCustomRules) "Hide custom" else "Custom ▾",
                    fontSize = 12.sp,
                    color = ObsidianColors.TextSecondary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { showCustomRules = !showCustomRules }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SHIELD_PRESETS.forEach { preset ->
                    val isSelected = blockingConfig.reelsAllowedCount == preset.reelsAllowed &&
                        currentWindowMin == preset.windowMinutes &&
                        currentCooldownMin == preset.cooldownMinutes
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isSelected) ObsidianColors.MintDim else ObsidianColors.Surface2)
                            .border(
                                1.dp,
                                if (isSelected) ObsidianColors.Mint else ObsidianColors.Hairline,
                                RoundedCornerShape(16.dp)
                            )
                            .clickable {
                                onApplyShieldMode(
                                    preset.reelsAllowed,
                                    preset.windowMinutes,
                                    preset.cooldownMinutes
                                )
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = preset.name,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = ObsidianColors.TextPrimary
                            )
                            Text(
                                text = preset.subtitle,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = if (isSelected) ObsidianColors.Mint else ObsidianColors.TextSecondary
                            )
                        }
                        if (isSelected) {
                            Text(
                                text = "ACTIVE",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = ObsidianColors.Mint
                            )
                        }
                    }
                }
            }

            if (showCustomRules) {
                HorizontalDivider(color = ObsidianColors.Hairline)
                StepperRow(
                    title = "Block after",
                    valueText = "${blockingConfig.reelsAllowedCount} reels",
                    onDecrement = { onAdjustAllowedReels(-5) },
                    onIncrement = { onAdjustAllowedReels(+5) }
                )
                StepperRow(
                    title = "Rolling window",
                    valueText = "${currentWindowMin}m",
                    onDecrement = { onAdjustWindowMinutes(-15L) },
                    onIncrement = { onAdjustWindowMinutes(+15L) }
                )
                StepperRow(
                    title = "Cooldown lock",
                    valueText = "${currentCooldownMin}m",
                    onDecrement = { onAdjustCooldownMinutes(-15L) },
                    onIncrement = { onAdjustCooldownMinutes(+15L) }
                )
            }
        }

        // Scheduled Locks
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Scheduled Locks",
                style = MaterialTheme.typography.titleLarge,
                color = ObsidianColors.TextPrimary
            )
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(ObsidianColors.Mint)
                    .clickable { showAddScheduleDialog = true }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    text = "+ Add",
                    color = Color(0xFF041C11),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (lockSchedules.isEmpty()) {
            ObsidianCard {
                Text(
                    text = "No schedules yet. Lock reels automatically during sleep or deep work.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ObsidianColors.TextSecondary
                )
            }
        } else {
            lockSchedules.forEach { schedule ->
                ObsidianCard(cornerRadius = 20.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = schedule.label,
                                style = MaterialTheme.typography.titleMedium,
                                color = ObsidianColors.TextPrimary
                            )
                            Text(
                                text = "${D1LockController.formatMinutes(schedule.startMinuteOfDay)} – ${D1LockController.formatMinutes(schedule.endMinuteOfDay)}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = ObsidianColors.TextSecondary
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Switch(
                                checked = schedule.isEnabled,
                                onCheckedChange = { onToggleSchedule(schedule, it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color(0xFF041C11),
                                    checkedTrackColor = ObsidianColors.Mint,
                                    uncheckedThumbColor = ObsidianColors.TextSecondary,
                                    uncheckedTrackColor = ObsidianColors.Surface2
                                )
                            )
                            Text(
                                text = "✕",
                                color = ObsidianColors.TextMuted,
                                fontSize = 16.sp,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { onDeleteSchedule(schedule.id) }
                                    .padding(6.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddScheduleDialog) {
        var showCustomForm by remember { mutableStateOf(false) }
        var customLabel by remember { mutableStateOf("Study Lock") }
        var startHour by remember { mutableIntStateOf(21) }
        var endHour by remember { mutableIntStateOf(23) }

        AlertDialog(
            onDismissRequest = { showAddScheduleDialog = false },
            containerColor = ObsidianColors.Surface1,
            titleContentColor = ObsidianColors.TextPrimary,
            textContentColor = ObsidianColors.TextSecondary,
            title = { Text("Add Scheduled Lock", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SchedulePresetRow("Sleep Lock", "22:00 – 07:00") {
                        onAddBedtimeSchedule()
                        showAddScheduleDialog = false
                    }
                    SchedulePresetRow("Deep Work", "09:00 – 12:00") {
                        onAddDeepWorkSchedule()
                        showAddScheduleDialog = false
                    }
                    SchedulePresetRow("1h Focus Lock", "Starts right now") {
                        onAddOneHourSchedule()
                        showAddScheduleDialog = false
                    }

                    Text(
                        text = if (showCustomForm) "Hide custom hours" else "+ Custom hours",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ObsidianColors.Mint,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { showCustomForm = !showCustomForm }
                            .padding(vertical = 6.dp)
                    )

                    if (showCustomForm) {
                        HorizontalDivider(color = ObsidianColors.Hairline)
                        OutlinedTextField(
                            value = customLabel,
                            onValueChange = { customLabel = it },
                            label = { Text("Label") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        StepperRow(
                            title = "Start",
                            valueText = "%02d:00".format(startHour),
                            onDecrement = { startHour = (startHour + 23) % 24 },
                            onIncrement = { startHour = (startHour + 1) % 24 }
                        )
                        StepperRow(
                            title = "End",
                            valueText = "%02d:00".format(endHour),
                            onDecrement = { endHour = (endHour + 23) % 24 },
                            onIncrement = { endHour = (endHour + 1) % 24 }
                        )
                        Button(
                            onClick = {
                                onAddCustomSchedule(customLabel.trim(), startHour * 60, endHour * 60)
                                showAddScheduleDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ObsidianColors.Mint,
                                contentColor = Color(0xFF041C11)
                            )
                        ) {
                            Text("Save Custom Lock", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showAddScheduleDialog = false }) {
                    Text("Cancel", color = ObsidianColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun StepperRow(
    title: String,
    valueText: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ObsidianColors.Surface2)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = ObsidianColors.TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircleStepButton("−", onDecrement)
            Text(
                text = valueText,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = ObsidianColors.TextPrimary
            )
            CircleStepButton("+", onIncrement)
        }
    }
}

@Composable
private fun CircleStepButton(symbol: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(ObsidianColors.Surface1)
            .border(1.dp, ObsidianColors.HairlineStrong, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            color = ObsidianColors.TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp
        )
    }
}

@Composable
private fun SchedulePresetRow(title: String, hours: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianColors.Surface2)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = ObsidianColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Text(hours, fontFamily = FontFamily.Monospace, color = ObsidianColors.Mint, fontSize = 12.sp)
    }
}
