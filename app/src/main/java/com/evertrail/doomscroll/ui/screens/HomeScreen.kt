package com.evertrail.doomscroll.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.evertrail.doomscroll.blocking.BlockStatus
import com.evertrail.doomscroll.blocking.BlockUiState
import com.evertrail.doomscroll.core.data.db.entity.SealedGuessEntity
import com.evertrail.doomscroll.core.data.db.entity.UserBlockingConfigEntity
import com.evertrail.doomscroll.core.permission.PermissionSnapshot
import com.evertrail.doomscroll.engagement.WeeklyStats
import com.evertrail.doomscroll.meme.RoastMemeMediaCache
import com.evertrail.doomscroll.meme.RoastMemePick
import com.evertrail.doomscroll.ui.components.AnimatedRoastMedia
import com.evertrail.doomscroll.ui.components.DoomMascotHero
import com.evertrail.doomscroll.ui.components.MascotMood
import com.evertrail.doomscroll.ui.components.ObsidianCard
import com.evertrail.doomscroll.ui.components.StatusPill
import com.evertrail.doomscroll.ui.theme.ObsidianColors

@Composable
fun HomeScreen(
    todayCount: Int,
    todayWatchMinutes: Int,
    dailyGoal: Int,
    weeklyStats: WeeklyStats?,
    blockingConfig: UserBlockingConfigEntity,
    blockUiState: BlockUiState,
    roastPick: RoastMemePick,
    roastMemeMediaCache: RoastMemeMediaCache,
    todayGuess: SealedGuessEntity?,
    permissions: PermissionSnapshot,
    accessibilityConnected: Boolean,
    onOpenSettings: () -> Unit,
    onCycleRoast: () -> Unit,
    onLockAllNow: () -> Unit,
    onClearHardBlock: () -> Unit,
    onEnableShield: () -> Unit,
    onOpenSealedGuess: (Boolean) -> Unit
) {
    var showRoastGifDialog by remember { mutableStateOf(false) }
    val isHardBlocked = blockUiState.status == BlockStatus.BLOCK_ACTIVE
    val isTrackingReady = accessibilityConnected || permissions.usageStatsGranted
    val needsSetup = !isTrackingReady || !permissions.overlayGranted
    val mood = MascotMood.resolve(todayCount, dailyGoal, isHardBlocked)
    val streakDays = weeklyStats?.limitStreakDays ?: 0

    val heroHeadline = when {
        isHardBlocked -> "Locked in. Go live."
        todayCount == 0 -> "Clean slate. Don't ruin it."
        mood == MascotMood.FRESH -> "$todayCount reels. Stay sharp."
        mood == MascotMood.JUDGING -> "$todayCount reels. Your brain is melting."
        else -> "$todayCount reels. Put it down."
    }

    val statusLabel = when {
        needsSetup -> "Setup Needed"
        isHardBlocked -> "Hard Locked"
        blockingConfig.isBlockEnabled -> "Shield On"
        else -> "Shield Off"
    }
    val statusColor = when {
        needsSetup -> ObsidianColors.Amber
        isHardBlocked -> ObsidianColors.Crimson
        blockingConfig.isBlockEnabled -> ObsidianColors.Mint
        else -> ObsidianColors.TextMuted
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 12.dp, bottom = 108.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Minimal consumer top bar: Status Pill + quiet Gear button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusPill(
                label = statusLabel,
                accentColor = statusColor,
                onClick = if (needsSetup) onOpenSettings else null
            )
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(ObsidianColors.Surface1)
                    .border(1.dp, ObsidianColors.Hairline, CircleShape)
                    .clickable(onClick = onOpenSettings),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "⚙",
                    color = ObsidianColors.TextSecondary,
                    fontSize = 18.sp
                )
            }
        }

        // Hero Mascot Stage
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DoomMascotHero(mood = mood, size = 152.dp)

            Text(
                text = heroHeadline,
                style = MaterialTheme.typography.headlineLarge,
                color = ObsidianColors.TextPrimary,
                textAlign = TextAlign.Center
            )

            Text(
                text = roastPick.formattedCaption,
                style = MaterialTheme.typography.bodyLarge,
                color = ObsidianColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { showRoastGifDialog = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        // Tight 3-column obsidian metric strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(ObsidianColors.Surface1)
                .border(1.dp, ObsidianColors.Hairline, RoundedCornerShape(22.dp))
                .padding(vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeroMetric(
                value = todayCount.toString(),
                label = "REELS TODAY",
                valueColor = ObsidianColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(34.dp)
                    .background(ObsidianColors.Hairline)
            )
            HeroMetric(
                value = "${todayWatchMinutes}m",
                label = "TIME LOST",
                valueColor = ObsidianColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(34.dp)
                    .background(ObsidianColors.Hairline)
            )
            HeroMetric(
                value = "${streakDays}d",
                label = "STREAK",
                valueColor = ObsidianColors.Mint,
                modifier = Modifier.weight(1f)
            )
        }

        // Single primary action card
        ObsidianCard(
            accentBorder = if (isHardBlocked) ObsidianColors.Crimson.copy(alpha = 0.45f)
            else ObsidianColors.Hairline
        ) {
            when {
                isHardBlocked -> {
                    val minsLeft = ((blockUiState.hardBlockValidTill - System.currentTimeMillis()) / 60_000L)
                        .coerceAtLeast(1L)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Hard lock active",
                            color = ObsidianColors.Crimson,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "${minsLeft}m left",
                            fontFamily = FontFamily.Monospace,
                            color = ObsidianColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Button(
                        onClick = onClearHardBlock,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ObsidianColors.Surface2,
                            contentColor = ObsidianColors.TextSecondary
                        )
                    ) {
                        Text("Lift Lock Early", fontWeight = FontWeight.SemiBold)
                    }
                }
                blockingConfig.isBlockEnabled -> {
                    val allowed = blockingConfig.reelsAllowedCount.coerceAtLeast(1)
                    val remaining = blockUiState.remainingReels.coerceIn(0, allowed)
                    val used = (allowed - remaining).coerceIn(0, allowed)
                    val progress = (used.toFloat() / allowed.toFloat()).coerceIn(0f, 1f)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (remaining > 0) "$remaining reels left before auto-lock" else "Auto-lock armed",
                            color = ObsidianColors.TextSecondary,
                            fontSize = 13.sp
                        )
                        Text(
                            text = "$used / $allowed",
                            fontFamily = FontFamily.Monospace,
                            color = if (progress > 0.75f) ObsidianColors.Amber else ObsidianColors.Mint,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    // Luminous gradient quota bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(CircleShape)
                            .background(ObsidianColors.Surface2)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress.coerceAtLeast(0.04f))
                                .height(7.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            ObsidianColors.Mint,
                                            if (progress > 0.8f) ObsidianColors.Crimson else ObsidianColors.Amber
                                        )
                                    )
                                )
                        )
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    Button(
                        onClick = onLockAllNow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ObsidianColors.Mint,
                            contentColor = Color(0xFF041C11)
                        )
                    ) {
                        Text(
                            text = "Lock All Reels Now",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }
                else -> {
                    Text(
                        text = "Auto-blocking is off. Reels can run unchecked.",
                        color = ObsidianColors.TextSecondary,
                        fontSize = 13.sp
                    )
                    Button(
                        onClick = onEnableShield,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ObsidianColors.Mint,
                            contentColor = Color(0xFF041C11)
                        )
                    ) {
                        Text(
                            text = "Turn On Shield",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }
            }
        }

        // Single contextual prompt pill (Setup if missing permission, otherwise Sealed Guess)
        if (needsSetup) {
            ContextualPill(
                text = "Finish 1-tap shield permissions →",
                accent = ObsidianColors.Amber,
                onClick = onOpenSettings
            )
        } else {
            val hasGuess = todayGuess != null
            ContextualPill(
                text = if (hasGuess) {
                    "Reveal today's bet (${todayGuess!!.guessedCount} reels) →"
                } else {
                    "Bet how many reels you'll watch today →"
                },
                accent = ObsidianColors.Violet,
                onClick = { onOpenSealedGuess(hasGuess) }
            )
        }
    }

    if (showRoastGifDialog) {
        AlertDialog(
            onDismissRequest = { showRoastGifDialog = false },
            containerColor = ObsidianColors.Surface1,
            titleContentColor = ObsidianColors.TextPrimary,
            textContentColor = ObsidianColors.TextSecondary,
            title = {
                Text(
                    text = "ROAST · ${roastPick.language.nativeLabel}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = ObsidianColors.Violet
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AnimatedRoastMedia(
                        meme = roastPick.meme,
                        fallbackMood = mood,
                        mediaCache = roastMemeMediaCache,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp),
                        accentColor = ObsidianColors.Violet,
                        onClick = onCycleRoast
                    )
                    Text(
                        text = roastPick.formattedCaption,
                        style = MaterialTheme.typography.titleMedium,
                        color = ObsidianColors.TextPrimary,
                        textAlign = TextAlign.Center
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onCycleRoast) {
                    Text("Next GIF", color = ObsidianColors.Mint, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRoastGifDialog = false }) {
                    Text("Close", color = ObsidianColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun HeroMetric(
    value: String,
    label: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 24.sp,
            color = valueColor
        )
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            letterSpacing = 0.8.sp,
            color = ObsidianColors.TextMuted
        )
    }
}

@Composable
private fun ContextualPill(
    text: String,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.10f))
            .border(1.dp, accent.copy(alpha = 0.35f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = ObsidianColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
