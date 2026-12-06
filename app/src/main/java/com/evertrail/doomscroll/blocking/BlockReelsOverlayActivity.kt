package com.evertrail.doomscroll.blocking

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.evertrail.doomscroll.counter.AccessibilityAction
import com.evertrail.doomscroll.counter.AccessibilityActionBus
import com.evertrail.doomscroll.detector.TargetApps
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Full-screen translucent blocking overlay mirroring BlockReelsOverlayActivity.
 * Minimal functional UI; NFC & physical unlock gates plug in during Phase 5.
 */
@AndroidEntryPoint
class BlockReelsOverlayActivity : ComponentActivity() {

    @Inject
    lateinit var blockEngine: BlockEngine

    @Inject
    lateinit var accessibilityActionBus: AccessibilityActionBus

    private val sourceAppIdState = mutableStateOf("")
    private val decisionState = mutableStateOf(BlockDecision.SHOW_REELS_EXHAUSTED)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyIntent(intent)

        // Prevent bypassing the block screen with system Back
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                leaveTargetApp()
            }
        })

        setContent {
            MaterialTheme {
                BlockOverlayContent(
                    sourceAppId = sourceAppIdState.value,
                    decision = decisionState.value,
                    blockEngine = blockEngine,
                    onLeaveApp = ::leaveTargetApp,
                    onTemporaryPause = {
                        lifecycleScope.launch {
                            blockEngine.pauseBlocking(TEMP_PAUSE_DURATION_MS)
                            accessibilityActionBus.emit(AccessibilityAction.PLAY_MEDIA)
                            finish()
                        }
                    },
                    onDisableBlocking = {
                        lifecycleScope.launch {
                            blockEngine.disableBlocking()
                            finish()
                        }
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIntent(intent)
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

    private fun leaveTargetApp() {
        accessibilityActionBus.emit(AccessibilityAction.PERFORM_BACK)
        finish()
    }

    companion object {
        const val EXTRA_SOURCE_APP_ID = "source_app_id"
        const val EXTRA_DECISION = "block_decision"
        private const val LAUNCH_DEBOUNCE_MS = 1_500L
        private const val TEMP_PAUSE_DURATION_MS = 5 * 60_000L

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
    blockEngine: BlockEngine,
    onLeaveApp: () -> Unit,
    onTemporaryPause: () -> Unit,
    onDisableBlocking: () -> Unit
) {
    var uiState by remember { mutableStateOf(BlockUiState()) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(sourceAppId, decision) {
        while (true) {
            nowMs = System.currentTimeMillis()
            uiState = blockEngine.currentUiState(nowMs)
            delay(1_000L)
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
                    onClick = onTemporaryPause,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Pause 5 min")
                }

                TextButton(onClick = onDisableBlocking) {
                    Text("Turn Off Blocking")
                }
            }
        }
    }
}
