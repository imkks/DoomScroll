package com.evertrail.doomscroll.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.evertrail.doomscroll.MainActivity
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import com.evertrail.doomscroll.ui.components.MascotMood

/**
 * Obsidian Sanctuary Glance home-screen widget featuring the live reactive Mascot
 * and crisp reel count / limit status.
 */
class ReelsCounterWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val raw = WidgetSnapshotStore(context).read()
        val today = ReelsRepository.todayDateString()
        val snapshot = if (raw.statsDate == today) {
            raw
        } else {
            raw.copy(statsDate = today, todayCount = 0, todayWatchMinutes = 0)
        }

        provideContent {
            WidgetContent(snapshot)
        }
    }

    @Composable
    private fun WidgetContent(snapshot: WidgetSnapshot) {
        val goalRef = if (snapshot.isBlockEnabled && snapshot.allowedLimit > 0) {
            snapshot.allowedLimit
        } else {
            30
        }
        val mood = MascotMood.resolve(snapshot.todayCount, goalRef)
        val accentColor = mood.accentColor
        val subLine = if (snapshot.isBlockEnabled) {
            "${snapshot.todayWatchMinutes}m · cap ${snapshot.allowedLimit}"
        } else {
            "${snapshot.todayWatchMinutes}m lost today"
        }

        Row(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(22.dp)
                .background(Color(0xFF0A0D12))
                .clickable(actionStartActivity<MainActivity>())
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                provider = ImageProvider(mood.drawableRes),
                contentDescription = "DoomScroll Mascot",
                modifier = GlanceModifier.size(52.dp)
            )
            Spacer(modifier = GlanceModifier.width(12.dp))
            Column(
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = mood.statusLabel,
                    style = TextStyle(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = ColorProvider(accentColor)
                    )
                )
                Text(
                    text = "${snapshot.todayCount} reels",
                    style = TextStyle(
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = ColorProvider(Color(0xFFF5F7FA))
                    )
                )
                Text(
                    text = subLine,
                    style = TextStyle(
                        fontSize = 11.sp,
                        color = ColorProvider(Color(0xFF8F98A8))
                    )
                )
            }
        }
    }
}
