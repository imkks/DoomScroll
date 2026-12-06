package com.evertrail.doomscroll.blocking

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.evertrail.doomscroll.blocking.challenge.UnlockChallengeSelector
import com.evertrail.doomscroll.blocking.nfc.NfcGateEvent
import com.evertrail.doomscroll.blocking.nfc.NfcGateReader
import com.evertrail.doomscroll.blocking.nfc.NfcHardwareState
import com.evertrail.doomscroll.core.config.BlockingDefaults
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.counter.AccessibilityAction
import com.evertrail.doomscroll.counter.AccessibilityActionBus
import com.evertrail.doomscroll.detector.TargetApps
import com.evertrail.doomscroll.meme.RoastMemeMediaCache
import com.evertrail.doomscroll.meme.RoastMemePick
import com.evertrail.doomscroll.meme.RoastMemeSelector
import com.evertrail.doomscroll.ui.components.AnimatedRoastMedia
import com.evertrail.doomscroll.ui.components.MascotMood
import com.evertrail.doomscroll.ui.theme.ObsidianColors
import com.evertrail.doomscroll.ui.theme.ObsidianTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Ruthless full-screen Obsidian Sanctuary blocking overlay:
 * - Animated roast WebP + countdown timer
 * - Single effortless primary exit CTA ("← Leave Instagram / YouTube")
 * - Single low-prominence "Need 5 more minutes?" link opening a zero-decision,
 *   auto-assigned Unlock Gate (never dumps a 7-chip wall or a "Turn off shield" sabotage button).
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

    @Inject
    lateinit var challengeSelector: UnlockChallengeSelector

    @Inject
    lateinit var appPreferences: AppPreferences

    private lateinit var nfcGateReader: NfcGateReader

    private val sourceAppIdState = mutableStateOf("")
    private val decisionState = mutableStateOf(BlockDecision.SHOW_REELS_EXHAUSTED)
    private val nfcHardwareState = mutableStateOf(NfcHardwareState.NO_HARDWARE)
    private val showUnlockGateState = mutableStateOf(false)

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
                            if (showUnlockGateState.value && appPreferences.nfcTagPreferred) {
                                grantTemporaryPause()
                            }
                        }
                    }
                }
            }
        )

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (showUnlockGateState.value) {
                    showUnlockGateState.value = false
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
                    nfcPreferred = appPreferences.nfcTagPreferred,
                    showUnlockGate = showUnlockGateState.value,
                    blockEngine = blockEngine,
                    roastMemeSelector = roastMemeSelector,
                    roastMemeMediaCache = roastMemeMediaCache,
                    challengeSelector = challengeSelector,
                    onLeaveApp = ::leaveTargetApp,
                    onRequestPauseGate = { showUnlockGateState.value = true },
                    onCancelGate = { showUnlockGateState.value = false },
                    onGateVerified = ::grantTemporaryPause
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

    private fun grantTemporaryPause() {
        showUnlockGateState.value = false
        mediaSilencer.releaseFocus(this)
        lifecycleScope.launch {
            blockEngine.pauseBlocking(TEMP_PAUSE_DURATION_MS)
            accessibilityActionBus.emit(AccessibilityAction.PLAY_MEDIA)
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
    nfcPreferred: Boolean,
    showUnlockGate: Boolean,
    blockEngine: BlockEngine,
    roastMemeSelector: RoastMemeSelector,
    roastMemeMediaCache: RoastMemeMediaCache,
    challengeSelector: UnlockChallengeSelector,
    onLeaveApp: () -> Unit,
    onRequestPauseGate: () -> Unit,
    onCancelGate: () -> Unit,
    onGateVerified: () -> Unit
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
        if (showUnlockGate) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                SmartUnlockGateCard(
                    nfcState = nfcState,
                    nfcPreferred = nfcPreferred,
                    challengeSelector = challengeSelector,
                    onVerified = onGateVerified,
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(248.dp),
                        accentColor = ObsidianColors.Crimson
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

                // Single quiet bypass link — no "Turn off shield" sabotage button
                Text(
                    text = "Need ${BlockingDefaults.BLOCK_TEMP_PAUSE_MINUTES} more minutes?",
                    fontSize = 12.sp,
                    color = ObsidianColors.TextMuted,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onRequestPauseGate)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
    }
}
