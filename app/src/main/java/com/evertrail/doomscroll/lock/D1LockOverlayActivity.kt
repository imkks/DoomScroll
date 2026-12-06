package com.evertrail.doomscroll.lock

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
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
import com.evertrail.doomscroll.blocking.MediaSilencer
import com.evertrail.doomscroll.core.config.BlockingDefaults
import com.evertrail.doomscroll.counter.AccessibilityAction
import com.evertrail.doomscroll.counter.AccessibilityActionBus
import com.evertrail.doomscroll.detector.TargetApps
import com.evertrail.doomscroll.ui.components.DoomMascotHero
import com.evertrail.doomscroll.ui.components.MascotMood
import com.evertrail.doomscroll.ui.theme.ObsidianColors
import com.evertrail.doomscroll.ui.theme.ObsidianTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Full-screen Obsidian Sanctuary scheduled lock overlay (D1LockOverlayActivity).
 */
@AndroidEntryPoint
class D1LockOverlayActivity : ComponentActivity() {

    @Inject
    lateinit var d1LockController: D1LockController

    @Inject
    lateinit var accessibilityActionBus: AccessibilityActionBus

    @Inject
    lateinit var mediaSilencer: MediaSilencer

    private val sourceAppIdState = mutableStateOf("")
    private val scheduleLabelState = mutableStateOf("Scheduled Lock")
    private val endMinuteState = mutableIntStateOf(0)
    private val scheduleIdState = mutableLongStateOf(-1L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyIntent(intent)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                leaveApp()
            }
        })

        setContent {
            ObsidianTheme {
                val appName = sourceAppIdState.value
                    .takeIf { it.isNotBlank() }
                    ?.let { TargetApps.displayNameFor(it) }
                    ?: "Reels"
                val endLabel = D1LockController.formatMinutes(endMinuteState.intValue)

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xF5050608))
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    ObsidianColors.Amber.copy(alpha = 0.16f),
                                    Color.Transparent,
                                    Color.Transparent
                                )
                            )
                        )
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 20.dp)
                ) {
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
                            DoomMascotHero(mood = MascotMood.JUDGING, size = 160.dp)

                            Text(
                                text = scheduleLabelState.value.uppercase(),
                                style = MaterialTheme.typography.headlineLarge,
                                color = ObsidianColors.TextPrimary,
                                textAlign = TextAlign.Center
                            )

                            Text(
                                text = "You set this rule yourself. Stick to it.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = ObsidianColors.TextSecondary,
                                textAlign = TextAlign.Center
                            )

                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(ObsidianColors.Surface1)
                                    .border(1.dp, ObsidianColors.Amber.copy(alpha = 0.45f), CircleShape)
                                    .padding(horizontal = 16.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    text = "LOCKED UNTIL $endLabel",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ObsidianColors.Amber
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            Button(
                                onClick = ::leaveApp,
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

                        Text(
                            text = "Break my rule (${BlockingDefaults.D1_LOCK_PAUSE_MINUTES}m pause)",
                            fontSize = 12.sp,
                            color = ObsidianColors.TextMuted,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = ::pauseScheduleForTenMinutes)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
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
        mediaSilencer.silenceAndHoldFocus(this)
    }

    override fun onStop() {
        super.onStop()
        isOverlayVisible = false
        mediaSilencer.releaseFocus(this)
    }

    private fun applyIntent(intent: Intent?) {
        sourceAppIdState.value = intent?.getStringExtra(EXTRA_SOURCE_APP_ID).orEmpty()
        scheduleLabelState.value = intent?.getStringExtra(EXTRA_SCHEDULE_LABEL) ?: "Scheduled Lock"
        endMinuteState.intValue = intent?.getIntExtra(EXTRA_END_MINUTE, 0) ?: 0
        scheduleIdState.longValue = intent?.getLongExtra(EXTRA_SCHEDULE_ID, -1L) ?: -1L
    }

    private fun leaveApp() {
        mediaSilencer.silenceAndHoldFocus(this)
        val src = sourceAppIdState.value
        if (src in TargetApps.YOUTUBE_PACKAGES || src in TargetApps.BROWSER_PACKAGES) {
            accessibilityActionBus.emit(AccessibilityAction.EXIT_TO_HOME)
        } else {
            accessibilityActionBus.emit(AccessibilityAction.PERFORM_BACK)
        }
        finish()
    }

    private fun pauseScheduleForTenMinutes() {
        mediaSilencer.releaseFocus(this)
        lifecycleScope.launch {
            val id = scheduleIdState.longValue
            if (id > 0L) {
                d1LockController.pauseSchedule(id, PAUSE_DURATION_MS)
            } else {
                d1LockController.pauseActiveSchedule(PAUSE_DURATION_MS)
            }
            accessibilityActionBus.emit(AccessibilityAction.PLAY_MEDIA)
            finish()
        }
    }

    companion object {
        const val EXTRA_SOURCE_APP_ID = "source_app_id"
        const val EXTRA_SCHEDULE_LABEL = "schedule_label"
        const val EXTRA_END_MINUTE = "end_minute"
        const val EXTRA_SCHEDULE_ID = "schedule_id"
        private const val LAUNCH_DEBOUNCE_MS = BlockingDefaults.OVERLAY_LAUNCH_DEBOUNCE_MS
        private const val PAUSE_DURATION_MS = BlockingDefaults.D1_LOCK_PAUSE_MS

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
