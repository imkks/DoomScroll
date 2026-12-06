package com.evertrail.doomscroll.blocking

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
import com.evertrail.doomscroll.meme.RoastMemePick
import com.evertrail.doomscroll.meme.RoastMemeSelector
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

private enum class PendingGateAction {
    PAUSE_FIVE_MIN,
    DISABLE_BLOCKING
}

/**
 * Full-screen translucent blocking overlay mirroring BlockReelsOverlayActivity,
 * with integrated NFC tag reader (de.c) and 6 physical fallback unlock challenges.
 */
@AndroidEntryPoint
class BlockReelsOverlayActivity : ComponentActivity() {

    @Inject
    lateinit var blockEngine: BlockEngine

    @Inject
    lateinit var accessibilityActionBus: AccessibilityActionBus

    @Inject
    lateinit var roastMemeSelector: RoastMemeSelector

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
            MaterialTheme {
                BlockOverlayContent(
                    sourceAppId = sourceAppIdState.value,
                    decision = decisionState.value,
                    nfcState = nfcHardwareState.value,
                    pendingGateAction = pendingGateAction.value,
                    blockEngine = blockEngine,
                    roastMemeSelector = roastMemeSelector,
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
    }

    override fun onStop() {
        super.onStop()
        isOverlayVisible = false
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
        accessibilityActionBus.emit(AccessibilityAction.PERFORM_BACK)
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
    val title = when (decision) {
        BlockDecision.SHOW_BLOCK_ACTIVE -> "Hard Block Active"
        BlockDecision.SHOW_REELS_EXHAUSTED -> "Reels Limit Reached"
        BlockDecision.D1_LOCKED -> "Scheduled Lock Active"
        BlockDecision.D1_PAUSE -> "Take a Pause"
    }

    val expiryTarget = maxOf(uiState.cooldownExpiryTime, uiState.hardBlockValidTill)
    val remainingSec = ((expiryTarget - nowMs) / 1_000L).coerceAtLeast(0L)
    val mins = remainingSec / 60
    val secs = remainingSec % 60

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xE60D0D0D))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            if (pendingGateAction != null) {
                UnlockGatePanel(
                    nfcState = nfcState,
                    onVerified = { onGateVerified(pendingGateAction) },
                    onCancel = onCancelGate
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(text = title, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        text = "$appName blocked • Today: ${uiState.totalReelsToday} reels",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    roastPick?.let { pick ->
                        Text(
                            text = "\"${pick.formattedCaption}\"",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (remainingSec > 0L) {
                        Text(
                            text = "Unlocks in %02d:%02d".format(mins, secs),
                            style = MaterialTheme.typography.titleLarge
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Button(
                        onClick = onLeaveApp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Leave $appName")
                    }

                    OutlinedButton(
                        onClick = { onRequestGate(PendingGateAction.PAUSE_FIVE_MIN) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Pause ${BlockingDefaults.BLOCK_TEMP_PAUSE_MINUTES} min (Unlock Gate)")
                    }

                    TextButton(onClick = { onRequestGate(PendingGateAction.DISABLE_BLOCKING) }) {
                        Text("Turn Off Blocking (Unlock Gate)")
                    }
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

    // Bind hardware sensor tracker for sensor-backed challenges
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

    // Periodic progress ticker for hold-based challenges (THUMB_DETOX, PHONE_JAIL, FOREHEAD_SCAN)
    LaunchedEffect(selected) {
        while (true) {
            val updated = evaluator.currentProgress(System.currentTimeMillis())
            progress = updated
            if (updated.isCompleted) {
                onVerified()
                break
            }
            delay(150L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Turn-Off Unlock Gate", style = MaterialTheme.typography.titleLarge)
        Text(
            text = "NFC Status: $nfcState",
            style = MaterialTheme.typography.labelSmall
        )

        val availableOptions = if (nfcState == NfcHardwareState.READY) {
            UnlockChallenge.entries
        } else {
            UnlockChallenge.PHYSICAL_FALLBACKS
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            availableOptions.forEach { option ->
                FilterChip(
                    selected = selected == option,
                    onClick = { selected = option },
                    label = { Text(option.title) }
                )
            }
        }

        Text(selected.instructions, style = MaterialTheme.typography.bodyMedium)
        if (!sensorAvailable) {
            Text(
                "Required sensor not available on this device. Choose another challenge.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        if (selected != UnlockChallenge.NFC) {
            LinearProgressIndicator(
                progress = { progress.fraction },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = "Progress: ${progress.currentUnits} / ${progress.targetUnits}",
                style = MaterialTheme.typography.labelMedium
            )
        }

        when (selected) {
            UnlockChallenge.THUMB_DETOX -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer)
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
                    Text("HOLD HERE (10s)")
                }
            }
            UnlockChallenge.SCROLL -> {
                Button(
                    onClick = {
                        val updated = evaluator.onManualStep(System.currentTimeMillis())
                        progress = updated
                        if (updated.isCompleted) onVerified()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Tap (${progress.currentUnits}/${progress.targetUnits})")
                }
            }
            else -> Unit
        }

        TextButton(
            onClick = onCancel,
            modifier = Modifier.align(Alignment.End)
        ) {
            Text("Cancel")
        }
    }
}
