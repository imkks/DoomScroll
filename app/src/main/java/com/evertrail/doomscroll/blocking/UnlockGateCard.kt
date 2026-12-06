package com.evertrail.doomscroll.blocking

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.evertrail.doomscroll.blocking.challenge.ChallengeProgress
import com.evertrail.doomscroll.blocking.challenge.ChallengeProgressEvaluator
import com.evertrail.doomscroll.blocking.challenge.DeviceChallengeCapabilities
import com.evertrail.doomscroll.blocking.challenge.SensorChallengeTracker
import com.evertrail.doomscroll.blocking.challenge.UnlockChallenge
import com.evertrail.doomscroll.blocking.challenge.UnlockChallengeSelector
import com.evertrail.doomscroll.blocking.nfc.NfcHardwareState
import com.evertrail.doomscroll.ui.components.ObsidianCard
import com.evertrail.doomscroll.ui.theme.ObsidianColors
import kotlinx.coroutines.delay

/**
 * Shared zero-decision Unlock Gate card used by both Cooldown Lock (`BlockReelsOverlayActivity`)
 * and Scheduled Lock (`D1LockOverlayActivity`).
 *
 * Automatically assigns ONE hardware-verified challenge immediately ready to perform,
 * eliminating the 7-chip choice wall, with a single quiet "Switch" fallback.
 */
@Composable
fun SmartUnlockGateCard(
    nfcState: NfcHardwareState,
    nfcPreferred: Boolean,
    challengeSelector: UnlockChallengeSelector,
    onVerified: () -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val capabilities = remember(nfcState, nfcPreferred) {
        DeviceChallengeCapabilities.inspect(context, nfcState, nfcPreferred)
    }
    var assigned by remember(capabilities) {
        mutableStateOf(challengeSelector.pickInitial(capabilities))
    }
    val evaluator = remember(assigned) { ChallengeProgressEvaluator(assigned) }
    var progress by remember(assigned) { mutableStateOf(ChallengeProgress(assigned)) }

    DisposableEffect(assigned) {
        val isSensorChallenge = assigned in setOf(
            UnlockChallenge.PHONE_JAIL,
            UnlockChallenge.FOREHEAD_SCAN,
            UnlockChallenge.WALK_STEPS,
            UnlockChallenge.JUMP_COUNT
        )
        if (!isSensorChallenge) {
            onDispose { }
        } else {
            val tracker = SensorChallengeTracker(
                context = context,
                challenge = assigned,
                evaluator = evaluator,
                onProgress = { progress = it }
            )
            val started = tracker.start()
            if (!started) {
                // Defensive guard: instantly swap away if sensor registration fails at runtime
                assigned = challengeSelector.pickAlternative(assigned, capabilities)
            }
            onDispose { tracker.stop() }
        }
    }

    LaunchedEffect(assigned) {
        while (true) {
            val updated = evaluator.currentProgress(System.currentTimeMillis())
            progress = updated
            if (updated.isCompleted) {
                onVerified()
                break
            }
            delay(120L)
        }
    }

    ObsidianCard(accentBorder = ObsidianColors.HairlineStrong) {
        Text(
            text = "PROVE YOU MEAN IT",
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            letterSpacing = 1.sp,
            color = ObsidianColors.Mint
        )

        Text(
            text = assigned.title,
            style = MaterialTheme.typography.headlineSmall,
            color = ObsidianColors.TextPrimary
        )

        Text(
            text = assigned.instructions,
            style = MaterialTheme.typography.bodyMedium,
            color = ObsidianColors.TextSecondary
        )

        when (assigned) {
            UnlockChallenge.THUMB_DETOX -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(144.dp)
                            .clip(CircleShape)
                            .background(ObsidianColors.Surface2)
                            .pointerInput(assigned) {
                                awaitPointerEventScope {
                                    while (true) {
                                        awaitFirstDown()
                                        evaluator.onThumbHoldState(true, System.currentTimeMillis())
                                        waitForUpOrCancellation()
                                        evaluator.onThumbHoldState(false, System.currentTimeMillis())
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            drawArc(
                                color = Color(0x22FFFFFF),
                                startAngle = -90f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
                            )
                            drawArc(
                                color = ObsidianColors.Mint,
                                startAngle = -90f,
                                sweepAngle = 360f * progress.fraction,
                                useCenter = false,
                                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "HOLD",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = ObsidianColors.Mint
                            )
                            Text(
                                text = "${progress.currentUnits}/${progress.targetUnits}s",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = ObsidianColors.TextSecondary
                            )
                        }
                    }
                }
            }

            UnlockChallenge.SCROLL -> {
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape),
                    color = ObsidianColors.Mint,
                    trackColor = ObsidianColors.Surface2
                )
                Button(
                    onClick = {
                        val updated = evaluator.onManualStep(System.currentTimeMillis())
                        progress = updated
                        if (updated.isCompleted) onVerified()
                    },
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
                        "Tap (${progress.currentUnits}/${progress.targetUnits})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }

            UnlockChallenge.NFC -> {
                Text(
                    text = "Hold phone near your NFC tag now…",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    color = ObsidianColors.Mint,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                )
            }

            else -> {
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape),
                    color = ObsidianColors.Mint,
                    trackColor = ObsidianColors.Surface2
                )
                Text(
                    text = "${progress.currentUnits} / ${progress.targetUnits}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = ObsidianColors.TextPrimary
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Can't do this now? Switch",
                fontSize = 12.sp,
                color = ObsidianColors.TextMuted,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable {
                        assigned = challengeSelector.pickAlternative(assigned, capabilities)
                    }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            )
            Text(
                text = "Go back",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = ObsidianColors.TextSecondary,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onCancel)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
    }
}
