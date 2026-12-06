package com.evertrail.doomscroll.engagement

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.evertrail.doomscroll.counter.AccessibilityAction
import com.evertrail.doomscroll.counter.AccessibilityActionBus
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Mindfulness check-in overlay mirroring ReelRecallOverlayActivity:
 * asks the user how many of their last 3 reels they actually remember.
 */
@AndroidEntryPoint
class ReelRecallOverlayActivity : ComponentActivity() {

    @Inject
    lateinit var accessibilityActionBus: AccessibilityActionBus

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(false)

        setContent {
            MaterialTheme {
                var rememberedCount by remember { mutableIntStateOf(-1) }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xD90D0D0D))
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
                            Text("Reel Recall Check-In", style = MaterialTheme.typography.headlineSmall)
                            Text(
                                "How many of the last 3 reels you watched can you remember right now?",
                                style = MaterialTheme.typography.bodyMedium
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                (0..3).forEach { count ->
                                    FilterChip(
                                        selected = rememberedCount == count,
                                        onClick = { rememberedCount = count },
                                        label = { Text(count.toString()) }
                                    )
                                }
                            }

                            if (rememberedCount >= 0) {
                                val reflection = when (rememberedCount) {
                                    0 -> "Autopilot scrolling! Good moment to put the phone down."
                                    1 -> "Most of those reels already vanished."
                                    2 -> "Moderate recall — stay intentional."
                                    else -> "Sharp memory — still worth checking your timer."
                                }
                                Text(reflection, style = MaterialTheme.typography.bodySmall)
                            }

                            Button(
                                onClick = {
                                    accessibilityActionBus.emit(AccessibilityAction.PERFORM_BACK)
                                    finish()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Leave Reels")
                            }

                            OutlinedButton(
                                onClick = ::finish,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Continue")
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        isOverlayVisible = true
    }

    override fun onStop() {
        super.onStop()
        isOverlayVisible = false
    }

    companion object {
        @Volatile
        var isOverlayVisible: Boolean = false
            private set

        fun createIntent(context: Context): Intent =
            Intent(context, ReelRecallOverlayActivity::class.java)
    }
}
