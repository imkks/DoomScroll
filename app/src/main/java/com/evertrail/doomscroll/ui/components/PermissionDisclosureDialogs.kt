package com.evertrail.doomscroll.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.evertrail.doomscroll.ui.theme.ObsidianColors

@Composable
fun AccessibilityDisclosureDialog(
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit
) {
    DisclosureDialogShell(
        badge = "PROMINENT DISCLOSURE",
        title = "Accessibility Service Disclosure",
        onDismiss = onDecline,
        onOpenPrivacyPolicy = onOpenPrivacyPolicy,
        onAccept = onAccept,
        onDecline = onDecline
    ) {
        DisclosurePoint(
            heading = "Why it's needed",
            body = "DoomScroll uses Android's AccessibilityService API to detect when you enter and scroll short-form video feeds (Instagram Reels, YouTube Shorts, TikTok, Snapchat Spotlight, Facebook Reels, and mobile browser short-form pages)."
        )
        DisclosurePoint(
            heading = "What it accesses",
            body = "In real time, it reads active window UI structure and short-form video URLs or captions to count reels, show the live floating counter, and pause or exit feeds when your self-imposed limit or lock schedule is reached."
        )
        DisclosurePoint(
            heading = "100% On-Device Privacy",
            body = "All Accessibility data is processed strictly in device memory and immediately discarded. DoomScroll never collects, logs, records, uploads, or shares screen content, messages, keystrokes, or browsing history. You can disable it anytime in Android Settings → Accessibility → DoomScroll."
        )
    }
}

@Composable
fun UsageAccessDisclosureDialog(
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit
) {
    DisclosureDialogShell(
        badge = "OPTIONAL BACKUP PERMISSION",
        title = "Usage Access Disclosure",
        onDismiss = onDecline,
        onOpenPrivacyPolicy = onOpenPrivacyPolicy,
        onAccept = onAccept,
        onDecline = onDecline
    ) {
        DisclosurePoint(
            heading = "Why it's needed",
            body = "DoomScroll optionally uses Android's Usage Access permission (PACKAGE_USAGE_STATS) strictly as an on-device backup counter when Accessibility Service is turned off."
        )
        DisclosurePoint(
            heading = "100% On-Device Privacy",
            body = "It checks which supported video app is in the foreground to estimate reels and enforce your limits. No app usage history leaves your device, and you can revoke this anytime in Android Settings."
        )
    }
}

@Composable
private fun DisclosureDialogShell(
    badge: String,
    title: String,
    onDismiss: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    content: @Composable () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, ObsidianColors.HairlineStrong, RoundedCornerShape(24.dp)),
            shape = RoundedCornerShape(24.dp),
            color = ObsidianColors.Surface1,
            contentColor = ObsidianColors.TextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = badge,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    color = ObsidianColors.Mint
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = ObsidianColors.TextPrimary
                )

                content()

                Text(
                    text = "Read Privacy Policy ↗",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ObsidianColors.Mint,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenPrivacyPolicy)
                        .padding(vertical = 4.dp)
                )

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDecline,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = ObsidianColors.TextSecondary
                        )
                    ) {
                        Text("Decline", fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = onAccept,
                        modifier = Modifier
                            .weight(1.4f)
                            .height(48.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ObsidianColors.Mint,
                            contentColor = Color(0xFF041C11)
                        )
                    ) {
                        Text("Agree & Continue", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun DisclosurePoint(
    heading: String,
    body: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianColors.Surface2)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = heading,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = ObsidianColors.TextPrimary
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = ObsidianColors.TextSecondary
        )
    }
}
