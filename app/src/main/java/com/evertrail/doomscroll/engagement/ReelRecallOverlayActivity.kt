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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.evertrail.doomscroll.blocking.TargetExitHelper
import com.evertrail.doomscroll.counter.AccessibilityActionBus
import com.evertrail.doomscroll.ui.components.DoomMascotHero
import com.evertrail.doomscroll.ui.components.MascotMood
import com.evertrail.doomscroll.ui.components.ObsidianCard
import com.evertrail.doomscroll.ui.theme.ObsidianColors
import com.evertrail.doomscroll.ui.theme.ObsidianTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Post-binge Reel Recall reality-check overlay in Obsidian Sanctuary style.
 */
@AndroidEntryPoint
class ReelRecallOverlayActivity : ComponentActivity() {

    @Inject
    lateinit var accessibilityActionBus: AccessibilityActionBus

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(false)

        setContent {
            ObsidianTheme {
                var rememberedCount by remember { mutableIntStateOf(-1) }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xEB050608))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ObsidianCard(accentBorder = ObsidianColors.Amber.copy(alpha = 0.4f)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            DoomMascotHero(
                                mood = if (rememberedCount == 0) MascotMood.MELTING else MascotMood.JUDGING,
                                size = 96.dp
                            )
                            Text(
                                text = "Be honest.",
                                style = MaterialTheme.typography.headlineSmall,
                                color = ObsidianColors.TextPrimary
                            )
                            Text(
                                text = "How many of your last 3 reels can you actually remember right now?",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ObsidianColors.TextSecondary,
                                textAlign = TextAlign.Center
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                (0..3).forEach { count ->
                                    val selected = rememberedCount == count
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (selected) ObsidianColors.Amber else ObsidianColors.Surface2
                                            )
                                            .border(
                                                1.dp,
                                                if (selected) ObsidianColors.Amber else ObsidianColors.HairlineStrong,
                                                CircleShape
                                            )
                                            .clickable { rememberedCount = count },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = count.toString(),
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 16.sp,
                                            color = if (selected) Color(0xFF1F1200) else ObsidianColors.TextPrimary
                                        )
                                    }
                                }
                            }

                            if (rememberedCount >= 0) {
                                val reflection = when (rememberedCount) {
                                    0 -> "Pure autopilot. Your brain is already checked out."
                                    1 -> "Two vanished instantly. Was it worth the time?"
                                    2 -> "Still a blur. Good moment to walk away."
                                    else -> "Rare sharp memory — still time to close it."
                                }
                                Text(
                                    text = reflection,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ObsidianColors.Amber,
                                    textAlign = TextAlign.Center
                                )
                            }

                            Button(
                                onClick = {
                                    TargetExitHelper.exitToHome(
                                        context = this@ReelRecallOverlayActivity,
                                        accessibilityActionBus = accessibilityActionBus,
                                        fromForegroundActivity = true
                                    )
                                    finish()
                                },
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFF5F7FA),
                                    contentColor = Color(0xFF060709)
                                )
                            ) {
                                Text("← Leave Reels", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }

                            Text(
                                text = "Keep scrolling anyway",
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
