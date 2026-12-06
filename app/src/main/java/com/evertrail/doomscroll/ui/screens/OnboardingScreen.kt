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
                val coreReady = permissions.accessibilityEnabled && permissions.overlayGranted
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DoomMascotHero(
                        mood = if (coreReady) MascotMood.FRESH else MascotMood.JUDGING,
                        size = 124.dp
                    )
                    Text(
                        text = if (coreReady) "Shield armed." else "Arm your shield.",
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

                    OnboardingPermCard(
                        title = "Reel Detection & Blocking",
                        subtitle = "Enable Accessibility Service",
                        granted = permissions.accessibilityEnabled,
                        onClick = onGrantAccessibility
                    )
                    OnboardingPermCard(
                        title = "Mascot Counter & Lock Screen",
                        subtitle = "Allow Draw Over Apps",
                        granted = permissions.overlayGranted,
                        onClick = onGrantOverlay
                    )
                    OnboardingPermCard(
                        title = "Binge Alerts",
                        subtitle = "Allow Notifications",
                        granted = permissions.notificationsGranted,
                        onClick = onGrantNotifications
                    )
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val sessionCap = (chosenGoal / 2).coerceIn(10, 30)
                            onComplete(chosenGoal, sessionCap)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (coreReady) ObsidianColors.Mint else Color(0xFFF5F7FA),
                            contentColor = Color(0xFF041C11)
                        )
                    ) {
                        Text(
                            text = if (coreReady) "Enter DoomScroll" else "Continue to App",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingPermCard(
    title: String,
    subtitle: String,
    granted: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(ObsidianColors.Surface1)
            .border(
                1.dp,
                if (granted) ObsidianColors.Mint.copy(alpha = 0.45f) else ObsidianColors.Hairline,
                RoundedCornerShape(18.dp)
            )
            .clickable(enabled = !granted, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = ObsidianColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(subtitle, color = ObsidianColors.TextSecondary, fontSize = 12.sp)
        }
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(if (granted) ObsidianColors.MintDim else ObsidianColors.AmberDim)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = if (granted) "ARMED" else "ENABLE",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (granted) ObsidianColors.Mint else ObsidianColors.Amber
            )
        }
    }
}
