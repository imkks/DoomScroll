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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.evertrail.doomscroll.core.permission.PermissionSnapshot
import com.evertrail.doomscroll.ui.components.DoomMascotHero
import com.evertrail.doomscroll.ui.components.MascotMood
import com.evertrail.doomscroll.ui.theme.ObsidianColors

@Composable
fun OnboardingScreen(
    permissions: PermissionSnapshot,
    onGrantAccessibility: () -> Unit,
    onGrantOverlay: () -> Unit,
    onGrantNotifications: () -> Unit,
    onComplete: (dailyGoal: Int, sessionLimit: Int) -> Unit
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var chosenGoal by rememberSaveable { mutableIntStateOf(30) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianColors.Canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Minimal step progress dots
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(3) { idx ->
                Box(
                    modifier = Modifier
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(
                            if (idx <= step) ObsidianColors.Mint else ObsidianColors.Surface2
                        )
                        .padding(horizontal = if (idx == step) 18.dp else 8.dp)
                )
            }
        }

        when (step) {
            0 -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    DoomMascotHero(mood = MascotMood.MELTING, size = 180.dp)
                    Text(
                        text = "Stop donating hours\nto an algorithm.",
                        style = MaterialTheme.typography.headlineLarge,
                        color = ObsidianColors.TextPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "DoomScroll tracks Instagram Reels, YouTube Shorts & TikTok in real time — and cuts you off before your brain melts.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = ObsidianColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }

                Button(
                    onClick = { step = 1 },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ObsidianColors.Mint,
                        contentColor = Color(0xFF041C11)
                    )
                ) {
                    Text("Let's fix this →", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }

            1 -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    DoomMascotHero(mood = MascotMood.JUDGING, size = 132.dp)
                    Text(
                        text = "Where do we draw\nthe line?",
                        style = MaterialTheme.typography.headlineLarge,
                        color = ObsidianColors.TextPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Pick your daily reel cap. You can tighten it anytime.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ObsidianColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    val options = listOf(
                        Triple(15, "15 reels / day", "Strict · Monk mode"),
                        Triple(30, "30 reels / day", "Balanced · Recommended"),
                        Triple(50, "50 reels / day", "Starter · Gradual cutback")
                    )
                    options.forEach { (goal, title, subtitle) ->
                        val selected = chosenGoal == goal
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(if (selected) ObsidianColors.MintDim else ObsidianColors.Surface1)
                                .border(
                                    1.dp,
                                    if (selected) ObsidianColors.Mint else ObsidianColors.Hairline,
                                    RoundedCornerShape(18.dp)
                                )
                                .clickable { chosenGoal = goal }
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = title,
                                    color = ObsidianColors.TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = subtitle,
                                    color = if (selected) ObsidianColors.Mint else ObsidianColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            Text(
                                text = if (selected) "✓" else "",
                                color = ObsidianColors.Mint,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 18.sp
                            )
                        }
                    }
                }

                Button(
                    onClick = { step = 2 },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ObsidianColors.Mint,
                        contentColor = Color(0xFF041C11)
                    )
                ) {
                    Text("Lock in $chosenGoal reels →", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }

            else -> {
                val allReady = permissions.accessibilityEnabled &&
                    permissions.overlayGranted &&
                    permissions.notificationsGranted

                val (ctaLabel, ctaAction) = when {
                    !permissions.accessibilityEnabled -> "Enable Reel Detection →" to onGrantAccessibility
                    !permissions.overlayGranted -> "Allow Floating Mascot →" to onGrantOverlay
                    !permissions.notificationsGranted -> "Allow Binge Alerts →" to onGrantNotifications
                    else -> "Enter DoomScroll" to {
                        val sessionCap = (chosenGoal / 2).coerceIn(10, 30)
                        onComplete(chosenGoal, sessionCap)
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DoomMascotHero(
                        mood = if (allReady) MascotMood.FRESH else MascotMood.JUDGING,
                        size = 124.dp
                    )
                    Text(
                        text = if (allReady) "Shield armed." else "Arm your shield.",
                        style = MaterialTheme.typography.headlineLarge,
                        color = ObsidianColors.TextPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "100% on-device. No account, no cloud tracking.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ObsidianColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Live guided checklist — highlights the single next step
                    val nextIndex = when {
                        !permissions.accessibilityEnabled -> 0
                        !permissions.overlayGranted -> 1
                        !permissions.notificationsGranted -> 2
                        else -> 3
                    }

                    OnboardingStepRow(
                        title = "1. Reel Detection & Blocking",
                        subtitle = "Accessibility Service · On-device detection only",
                        granted = permissions.accessibilityEnabled,
                        isNext = nextIndex == 0,
                        onClick = onGrantAccessibility
                    )
                    OnboardingStepRow(
                        title = "2. Mascot Counter & Lock Screen",
                        subtitle = "Draw Over Apps · Floating counter & lock screen",
                        granted = permissions.overlayGranted,
                        isNext = nextIndex == 1,
                        onClick = onGrantOverlay
                    )
                    OnboardingStepRow(
                        title = "3. Binge Alerts",
                        subtitle = "Notifications · Active shield & binge alerts",
                        granted = permissions.notificationsGranted,
                        isNext = nextIndex == 2,
                        onClick = onGrantNotifications
                    )
                }

                // Single guided bottom CTA (no deciding which card to tap)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = ctaAction,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ObsidianColors.Mint,
                            contentColor = Color(0xFF041C11)
                        )
                    ) {
                        Text(
                            text = ctaLabel,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                    }

                    if (!allReady) {
                        Text(
                            text = "Skip for now",
                            fontSize = 12.sp,
                            color = ObsidianColors.TextMuted,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    val sessionCap = (chosenGoal / 2).coerceIn(10, 30)
                                    onComplete(chosenGoal, sessionCap)
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingStepRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    isNext: Boolean,
    onClick: () -> Unit
) {
    val borderColor = when {
        granted -> ObsidianColors.Mint.copy(alpha = 0.45f)
        isNext -> ObsidianColors.Amber.copy(alpha = 0.6f)
        else -> ObsidianColors.Hairline
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(ObsidianColors.Surface1)
            .border(1.dp, borderColor, RoundedCornerShape(18.dp))
            .clickable(enabled = !granted, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = ObsidianColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(subtitle, color = ObsidianColors.TextSecondary, fontSize = 12.sp)
        }
        Text(
            text = when {
                granted -> "✓"
                isNext -> "NEXT"
                else -> "PENDING"
            },
            fontFamily = FontFamily.Monospace,
            fontSize = if (granted) 16.sp else 10.sp,
            fontWeight = FontWeight.Bold,
            color = when {
                granted -> ObsidianColors.Mint
                isNext -> ObsidianColors.Amber
                else -> ObsidianColors.TextMuted
            }
        )
    }
}
