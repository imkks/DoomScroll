package com.evertrail.doomscroll.blocking

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
import androidx.lifecycle.lifecycleScope
import com.evertrail.doomscroll.blocking.challenge.ChallengeProgress
import com.evertrail.doomscroll.blocking.challenge.ChallengeProgressEvaluator
import com.evertrail.doomscroll.blocking.challenge.SensorChallengeTracker
import com.evertrail.doomscroll.blocking.challenge.UnlockChallenge
import com.evertrail.doomscroll.blocking.nfc.NfcGateEvent
import com.evertrail.doomscroll.blocking.nfc.NfcGateReader
import com.evertrail.doomscroll.blocking.nfc.NfcHardwareState
import com.evertrail.doomscroll.core.config.BlockingDefaults
import com.evertrail.doomscroll.counter.AccessibilityAction
import com.evertrail.doomscroll.counter.AccessibilityActionBus
import com.evertrail.doomscroll.detector.TargetApps
import com.evertrail.doomscroll.meme.RoastMemeMediaCache
import com.evertrail.doomscroll.meme.RoastMemePick
import com.evertrail.doomscroll.meme.RoastMemeSelector
import com.evertrail.doomscroll.ui.components.AnimatedRoastMedia
import com.evertrail.doomscroll.ui.components.MascotMood
import com.evertrail.doomscroll.ui.components.ObsidianCard
import com.evertrail.doomscroll.ui.theme.ObsidianColors
import com.evertrail.doomscroll.ui.theme.ObsidianTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

private enum class PendingGateAction {
    PAUSE_FIVE_MIN,
    DISABLE_BLOCKING
}

/**
 * Ruthless full-screen Obsidian Sanctuary blocking overlay with melting mascot hero,
 * language-matched roast, effortless Exit CTA, and high-friction NFC / physical unlock gate.
 */
@AndroidEntryPoint
class BlockReelsOverlayActivity : ComponentActivity() {

    @Inject
    lateinit var blockEngine: BlockEngine

    @Inject
    lateinit var accessibilityActionBus: AccessibilityActionBus

    @Inject
    lateinit var roastMemeSelector: RoastMemeSelector

    @Inject
    lateinit var roastMemeMediaCache: RoastMemeMediaCache

    @Inject
    lateinit var mediaSilencer: MediaSilencer

    private lateinit var nfcGateReader: NfcGateReader

    private val sourceAppIdState = mutableStateOf("")
    private val decisionState = mutableStateOf(BlockDecision.SHOW_REELS_EXHAUSTED)
    private val nfcHardwareState = mutableStateOf(NfcHardwareState.NO_HARDWARE)
    private val pendingGateAction = mutableStateOf<PendingGateAction?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyIntent(intent)

        nfcGateReader = NfcGateReader(
            activity = this,
            onEvent = { event ->
                runOnUiThread {
                    when (event) {
                        is NfcGateEvent.StateChanged -> nfcHardwareState.value = event.state
                        NfcGateEvent.TagDiscovered -> {
                            pendingGateAction.value?.let { executeGateAction(it) }
                        }
                    }
                }
            }
        )

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (pendingGateAction.value != null) {
                    pendingGateAction.value = null
                } else {
                    leaveTargetApp()
                }
            }
        })

        setContent {
            ObsidianTheme {
                BlockOverlayContent(
                    sourceAppId = sourceAppIdState.value,
                    decision = decisionState.value,
                    nfcState = nfcHardwareState.value,
                    pendingGateAction = pendingGateAction.value,
                    blockEngine = blockEngine,
                    roastMemeSelector = roastMemeSelector,
                    roastMemeMediaCache = roastMemeMediaCache,
                    onLeaveApp = ::leaveTargetApp,
                    onRequestGate = { action -> pendingGateAction.value = action },
                    onCancelGate = { pendingGateAction.value = null },
                    onGateVerified = { action -> executeGateAction(action) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        nfcGateReader.start()
    }

    override fun onPause() {
        nfcGateReader.stop()
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        isOverlayVisible = true
        lastLaunchAttemptElapsedMs = 0L
        mediaSilencer.silenceAndHoldFocus(this)
    }

    override fun onStop() {
        super.onStop()
        isOverlayVisible = false
        mediaSilencer.releaseFocus(this)
    }

    private fun applyIntent(intent: Intent?) {
        sourceAppIdState.value = intent?.getStringExtra(EXTRA_SOURCE_APP_ID).orEmpty()
        val decisionName = intent?.getStringExtra(EXTRA_DECISION)
        decisionState.value = decisionName
            ?.let { runCatching { BlockDecision.valueOf(it) }.getOrNull() }
            ?: BlockDecision.SHOW_REELS_EXHAUSTED
    }

    private fun executeGateAction(action: PendingGateAction) {
        pendingGateAction.value = null
        mediaSilencer.releaseFocus(this)
        lifecycleScope.launch {
            when (action) {
                PendingGateAction.PAUSE_FIVE_MIN -> {
                    blockEngine.pauseBlocking(TEMP_PAUSE_DURATION_MS)
                    accessibilityActionBus.emit(AccessibilityAction.PLAY_MEDIA)
                }
                PendingGateAction.DISABLE_BLOCKING -> {
                    blockEngine.disableBlocking()
                }
            }
            finish()
        }
    }

    private fun leaveTargetApp() {
        mediaSilencer.silenceAndHoldFocus(this)
        val src = sourceAppIdState.value
        if (src in TargetApps.YOUTUBE_PACKAGES || src in TargetApps.BROWSER_PACKAGES) {
            accessibilityActionBus.emit(AccessibilityAction.EXIT_TO_HOME)
        } else {
            accessibilityActionBus.emit(AccessibilityAction.PERFORM_BACK)
        }
        finish()
    }

    companion object {
        const val EXTRA_SOURCE_APP_ID = "source_app_id"
        const val EXTRA_DECISION = "block_decision"
        private const val LAUNCH_DEBOUNCE_MS = BlockingDefaults.OVERLAY_LAUNCH_DEBOUNCE_MS
        private const val TEMP_PAUSE_DURATION_MS = BlockingDefaults.BLOCK_TEMP_PAUSE_MS

        @Volatile
        var isOverlayVisible: Boolean = false
            private set

        @Volatile
        private var lastLaunchAttemptElapsedMs: Long = 0L

        fun markLaunchAttempt() {
            lastLaunchAttemptElapsedMs = SystemClock.elapsedRealtime()
        }

        fun isOverlayActiveOrRecentlyLaunched(
            nowElapsedMs: Long = SystemClock.elapsedRealtime()
        ): Boolean {
            if (isOverlayVisible) return true
            val last = lastLaunchAttemptElapsedMs
            return last > 0L && (nowElapsedMs - last) < LAUNCH_DEBOUNCE_MS
        }
    }
}

@Composable
private fun BlockOverlayContent(
    sourceAppId: String,
    decision: BlockDecision,
    nfcState: NfcHardwareState,
    pendingGateAction: PendingGateAction?,
    blockEngine: BlockEngine,
    roastMemeSelector: RoastMemeSelector,
    roastMemeMediaCache: RoastMemeMediaCache,
    onLeaveApp: () -> Unit,
    onRequestGate: (PendingGateAction) -> Unit,
    onCancelGate: () -> Unit,
    onGateVerified: (PendingGateAction) -> Unit
) {
    var uiState by remember { mutableStateOf(BlockUiState()) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var roastPick by remember { mutableStateOf<RoastMemePick?>(null) }

    LaunchedEffect(sourceAppId, decision) {
        val initialNow = System.currentTimeMillis()
        val initialState = blockEngine.currentUiState(initialNow)
        nowMs = initialNow
        uiState = initialState
        roastPick = roastMemeSelector.consumeNext(initialState.totalReelsToday)

        while (true) {
            delay(1_000L)
            nowMs = System.currentTimeMillis()
            uiState = blockEngine.currentUiState(nowMs)
        }
    }

    val appName = if (sourceAppId.isNotBlank()) TargetApps.displayNameFor(sourceAppId) else "Reels"
    val expiryTarget = maxOf(uiState.cooldownExpiryTime, uiState.hardBlockValidTill)
    val remainingSec = ((expiryTarget - nowMs) / 1_000L).coerceAtLeast(0L)
    val mins = remainingSec / 60
    val secs = remainingSec % 60

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xF5050608))
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        ObsidianColors.Crimson.copy(alpha = 0.18f),
                        Color.Transparent,
                        Color.Transparent
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp)
    ) {
        if (pendingGateAction != null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                UnlockGatePanel(
                    nfcState = nfcState,
                    onVerified = { onGateVerified(pendingGateAction) },
                    onCancel = onCancelGate
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Spacer(modifier = Modifier.height(12.dp))

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    AnimatedRoastMedia(
                        meme = roastPick?.meme,
                        fallbackMood = MascotMood.MELTING,
                        mediaCache = roastMemeMediaCache,
                        modifier = Modifier.size(width = 236.dp, height = 186.dp),
                        accentColor = ObsidianColors.Crimson,
                        onClick = {
                            roastPick = roastMemeSelector.consumeNext(uiState.totalReelsToday)
                        }
                    )

                    Text(
                        text = "STOP SCROLLING.",
                        style = MaterialTheme.typography.displayLarge.copy(fontSize = 34.sp),
                        color = ObsidianColors.TextPrimary,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = roastPick?.formattedCaption
                            ?: "${uiState.totalReelsToday} reels. You won't remember a single one tomorrow.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = ObsidianColors.TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )

                    if (remainingSec > 0L) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(ObsidianColors.Surface1)
                                .border(1.dp, ObsidianColors.Crimson.copy(alpha = 0.45f), CircleShape)
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(ObsidianColors.Crimson)
                            )
                            Text(
                                text = "LOCKED FOR %02d:%02d".format(mins, secs),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = ObsidianColors.TextPrimary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Effortless high-contrast primary exit CTA
                    Button(
                        onClick = onLeaveApp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFF5F7FA),
                            contentColor = Color(0xFF060709)
                        )
                    ) {
                        Text(
                            text = "← Leave $appName",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Deliberately low-prominence emergency unlock links
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "I'm weak — pause ${BlockingDefaults.BLOCK_TEMP_PAUSE_MINUTES}m (unlock gate)",
                        fontSize = 12.sp,
                        color = ObsidianColors.TextMuted,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onRequestGate(PendingGateAction.PAUSE_FIVE_MIN) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                    Text(
                        text = "Turn off shield",
                        fontSize = 11.sp,
                        color = ObsidianColors.TextMuted.copy(alpha = 0.65f),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onRequestGate(PendingGateAction.DISABLE_BLOCKING) }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnlockGatePanel(
    nfcState: NfcHardwareState,
    onVerified: () -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val defaultChallenge = if (nfcState == NfcHardwareState.READY) {
        UnlockChallenge.NFC
    } else {
        UnlockChallenge.THUMB_DETOX
    }
    var selected by remember(nfcState) { mutableStateOf(defaultChallenge) }
    val evaluator = remember(selected) { ChallengeProgressEvaluator(selected) }
    var progress by remember(selected) { mutableStateOf(ChallengeProgress(selected)) }
    var sensorAvailable by remember(selected) { mutableStateOf(true) }

    DisposableEffect(selected) {
        val isSensorChallenge = selected in setOf(
            UnlockChallenge.PHONE_JAIL,
            UnlockChallenge.FOREHEAD_SCAN,
            UnlockChallenge.WALK_STEPS,
            UnlockChallenge.JUMP_COUNT
        )
        if (!isSensorChallenge) {
            sensorAvailable = true
            onDispose { }
        } else {
            val tracker = SensorChallengeTracker(
                context = context,
                challenge = selected,
                evaluator = evaluator,
                onProgress = { progress = it }
            )
            sensorAvailable = tracker.start()
            onDispose { tracker.stop() }
        }
    }

    LaunchedEffect(selected) {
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
            text = "Unlock Gate",
            style = MaterialTheme.typography.titleLarge,
            color = ObsidianColors.TextPrimary
        )

        val availableOptions = if (nfcState == NfcHardwareState.READY) {
            UnlockChallenge.entries
        } else {
            UnlockChallenge.PHYSICAL_FALLBACKS
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            availableOptions.forEach { option ->
                val isSelected = selected == option
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isSelected) ObsidianColors.Mint else ObsidianColors.Surface2)
                        .border(
                            1.dp,
                            if (isSelected) ObsidianColors.Mint else ObsidianColors.Hairline,
                            CircleShape
                        )
                        .clickable { selected = option }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = option.title,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isSelected) Color(0xFF041C11) else ObsidianColors.TextSecondary
                    )
                }
            }
        }

        Text(
            text = selected.instructions,
            style = MaterialTheme.typography.bodyMedium,
            color = ObsidianColors.TextSecondary
        )

        if (!sensorAvailable) {
            Text(
                text = "Sensor unavailable on this device. Pick another gate.",
                style = MaterialTheme.typography.bodyMedium,
                color = ObsidianColors.Crimson
            )
        }

        when (selected) {
            UnlockChallenge.THUMB_DETOX -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(136.dp)
                            .clip(CircleShape)
                            .background(ObsidianColors.Surface2)
                            .pointerInput(selected) {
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
                                fontSize = 13.sp,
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
                    modifier = Modifier.fillMaxWidth().clip(CircleShape),
                    color = ObsidianColors.Mint,
                    trackColor = ObsidianColors.Surface2
                )
                Button(
                    onClick = {
                        val updated = evaluator.onManualStep(System.currentTimeMillis())
                        progress = updated
                        if (updated.isCompleted) onVerified()
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ObsidianColors.Mint,
                        contentColor = Color(0xFF041C11)
                    )
                ) {
                    Text(
                        "Tap (${progress.currentUnits}/${progress.targetUnits})",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            UnlockChallenge.NFC -> {
                Text(
                    text = "NFC Status: $nfcState • Tap your physical tag now",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = ObsidianColors.Mint
                )
            }
            else -> {
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier.fillMaxWidth().clip(CircleShape),
                    color = ObsidianColors.Mint,
                    trackColor = ObsidianColors.Surface2
                )
                Text(
                    text = "${progress.currentUnits} / ${progress.targetUnits}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = ObsidianColors.TextSecondary
                )
            }
        }

        TextButton(
            onClick = onCancel,
            modifier = Modifier.align(Alignment.End)
        ) {
            Text("Go back", color = ObsidianColors.TextSecondary)
        }
    }
}
