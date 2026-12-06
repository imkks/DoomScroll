package com.evertrail.doomscroll.engagement

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.evertrail.doomscroll.ui.components.DoomMascotHero
import com.evertrail.doomscroll.ui.components.MascotMood
import com.evertrail.doomscroll.ui.components.ObsidianCard
import com.evertrail.doomscroll.ui.theme.ObsidianColors
import com.evertrail.doomscroll.ui.theme.ObsidianTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Obsidian Sanctuary overlay for Sealed Daily Guess (bet your reel count & reveal damage).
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
            ObsidianTheme {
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
                        .background(Color(0xEB050608))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ObsidianCard(accentBorder = ObsidianColors.Violet.copy(alpha = 0.45f)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (modeState.value == MODE_REVEAL) {
                                val res = revealResult
                                val mood = if (res == null || res.beatGuess) MascotMood.FRESH else MascotMood.MELTING
                                DoomMascotHero(mood = mood, size = 96.dp)
                                Text(
                                    text = if (res == null) "No Bet Yet"
                                    else if (res.beatGuess) "You beat your bet."
                                    else "Cooked.",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = ObsidianColors.TextPrimary
                                )
                                if (res != null) {
                                    Text(
                                        text = "Bet: ${res.guessedCount}  ·  Actual: ${res.actualCount}",
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        color = if (res.beatGuess) ObsidianColors.Mint else ObsidianColors.Crimson
                                    )
                                    Text(
                                        text = if (res.beatGuess) {
                                            "Rare discipline. Keep the streak alive."
                                        } else {
                                            "You blew past your guess by ${res.actualCount - res.guessedCount} reels."
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = ObsidianColors.TextSecondary,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                Button(
                                    onClick = ::finish,
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFF5F7FA),
                                        contentColor = Color(0xFF060709)
                                    )
                                ) {
                                    Text("Done", fontWeight = FontWeight.Bold)
                                }
                            } else {
                                DoomMascotHero(mood = MascotMood.JUDGING, size = 96.dp)
                                Text(
                                    text = "Bet Today's Doomscroll",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = ObsidianColors.TextPrimary
                                )
                                Text(
                                    text = "How many reels will you cave to today?",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ObsidianColors.TextSecondary,
                                    textAlign = TextAlign.Center
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                                ) {
                                    StepCircle("−5") { guessValue = (guessValue - 5).coerceAtLeast(0) }
                                    Text(
                                        text = "$guessValue",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 42.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = ObsidianColors.Violet
                                    )
                                    StepCircle("+5") { guessValue += 5 }
                                }
                                Button(
                                    onClick = {
                                        lifecycleScope.launch {
                                            sealedGuessManager.sealGuess(guessValue)
                                            finish()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(52.dp),
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ObsidianColors.Violet,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Text("Lock In Bet", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                }
                                Text(
                                    text = "Not now",
                                    fontSize = 12.sp,
                                    color = ObsidianColors.TextMuted,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(onClick = ::finish)
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                )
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

@androidx.compose.runtime.Composable
private fun StepCircle(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(ObsidianColors.Surface2)
            .border(1.dp, ObsidianColors.HairlineStrong, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = ObsidianColors.TextPrimary,
            fontSize = 13.sp
        )
    }
}
