package com.evertrail.doomscroll.lock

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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.evertrail.doomscroll.core.config.BlockingDefaults
import com.evertrail.doomscroll.counter.AccessibilityAction
import com.evertrail.doomscroll.counter.AccessibilityActionBus
import com.evertrail.doomscroll.detector.TargetApps
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Full-screen translucent D1 schedule lock overlay mirroring D1LockOverlayActivity.
 */
@AndroidEntryPoint
class D1LockOverlayActivity : ComponentActivity() {

    @Inject
    lateinit var d1LockController: D1LockController

    @Inject
    lateinit var accessibilityActionBus: AccessibilityActionBus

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
            MaterialTheme {
                val appName = sourceAppIdState.value
                    .takeIf { it.isNotBlank() }
                    ?.let { TargetApps.displayNameFor(it) }
                    ?: "Reels"
                val endLabel = D1LockController.formatMinutes(endMinuteState.intValue)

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
                            Text(
                                text = scheduleLabelState.value,
                                style = MaterialTheme.typography.headlineSmall
                            )
                            Text(
                                text = "$appName locked until $endLabel",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = ::leaveApp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Leave $appName")
                            }
                            OutlinedButton(
                                onClick = ::pauseScheduleForTenMinutes,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Pause Lock ${BlockingDefaults.D1_LOCK_PAUSE_MINUTES} min")
                            }
                        }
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
    }

    override fun onStop() {
        super.onStop()
        isOverlayVisible = false
    }

    private fun applyIntent(intent: Intent?) {
        sourceAppIdState.value = intent?.getStringExtra(EXTRA_SOURCE_APP_ID).orEmpty()
        scheduleLabelState.value = intent?.getStringExtra(EXTRA_SCHEDULE_LABEL) ?: "Scheduled Lock"
        endMinuteState.intValue = intent?.getIntExtra(EXTRA_END_MINUTE, 0) ?: 0
        scheduleIdState.longValue = intent?.getLongExtra(EXTRA_SCHEDULE_ID, -1L) ?: -1L
    }

    private fun leaveApp() {
        accessibilityActionBus.emit(AccessibilityAction.PERFORM_BACK)
        finish()
    }

    private fun pauseScheduleForTenMinutes() {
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
