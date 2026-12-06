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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Translucent overlay mirroring SealedGuessActivity (seal morning prediction / reveal guess vs actual).
 */
@AndroidEntryPoint
class SealedGuessActivity : ComponentActivity() {

    @Inject
    lateinit var sealedGuessManager: SealedGuessManager

    private val modeState = mutableStateOf(MODE_SEAL)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        modeState.value = intent?.getStringExtra(EXTRA_MODE) ?: MODE_SEAL

        setContent {
            MaterialTheme {
                var guessValue by remember { mutableIntStateOf(20) }
                var revealResult by remember { mutableStateOf<SealedGuessResult?>(null) }

                LaunchedEffect(modeState.value) {
                    if (modeState.value == MODE_REVEAL) {
                        revealResult = sealedGuessManager.revealToday()
                    } else {
                        sealedGuessManager.getTodayGuess()?.let { guessValue = it.guessedCount }
                    }
                }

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
                            if (modeState.value == MODE_REVEAL) {
                                Text("Sealed Guess Reveal", style = MaterialTheme.typography.headlineSmall)
                                val res = revealResult
                                if (res == null) {
                                    Text("No guess sealed for today yet.")
                                } else {
                                    Text(
                                        "Your Guess: ${res.guessedCount} | Actual: ${res.actualCount}",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = if (res.beatGuess) {
                                            "You stayed under your guess!"
                                        } else {
                                            "You exceeded your guess by ${res.actualCount - res.guessedCount} reels."
                                        },
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                Button(onClick = ::finish, modifier = Modifier.fillMaxWidth()) {
                                    Text("Close")
                                }
                            } else {
                                Text("Seal Today's Reel Guess", style = MaterialTheme.typography.headlineSmall)
                                Text(
                                    "How many reels do you think you'll watch today?",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text("$guessValue reels", style = MaterialTheme.typography.headlineMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedButton(onClick = { guessValue = (guessValue - 5).coerceAtLeast(0) }) {
                                        Text("-5")
                                    }
                                    OutlinedButton(onClick = { guessValue += 5 }) {
                                        Text("+5")
                                    }
                                }
                                Button(
                                    onClick = {
                                        lifecycleScope.launch {
                                            sealedGuessManager.sealGuess(guessValue)
                                            finish()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Seal Guess")
                                }
                                TextButton(onClick = ::finish) { Text("Cancel") }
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
        modeState.value = intent.getStringExtra(EXTRA_MODE) ?: MODE_SEAL
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_SEAL = "seal"
        const val MODE_REVEAL = "reveal"

        fun createIntent(context: Context, mode: String = MODE_SEAL): Intent =
            Intent(context, SealedGuessActivity::class.java).putExtra(EXTRA_MODE, mode)
    }
}
