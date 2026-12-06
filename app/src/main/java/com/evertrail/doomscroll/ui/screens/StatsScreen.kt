package com.evertrail.doomscroll.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.evertrail.doomscroll.core.data.db.entity.DailyReelsAppSplitEntity
import com.evertrail.doomscroll.engagement.WeeklyStats
import com.evertrail.doomscroll.ui.components.DoomMascotHero
import com.evertrail.doomscroll.ui.components.MascotMood
import com.evertrail.doomscroll.ui.components.ObsidianCard
import com.evertrail.doomscroll.ui.theme.ObsidianColors
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun StatsScreen(
    todayCount: Int,
    dailyGoal: Int,
    todaySplits: List<DailyReelsAppSplitEntity>,
    weeklyStats: WeeklyStats?
) {
    val context = LocalContext.current
    val rotScore = weeklyStats?.todayRotScore ?: 0
    val streakDays = weeklyStats?.limitStreakDays ?: 0
    val peakHour = weeklyStats?.todayPeakHour
    val mood = MascotMood.resolve(todayCount, dailyGoal)

    val shareText = buildString {
        append("My DoomScroll Reality Check:\n")
        append("• Brain Rot Score: $rotScore/100 (${mood.statusLabel})\n")
        append("• Limit Streak: ${streakDays}d under $dailyGoal reels\n")
        append("• Today: $todayCount reels")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 14.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header + Viral Share Card Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Reality Check",
                style = MaterialTheme.typography.headlineLarge,
                color = ObsidianColors.TextPrimary
            )
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(ObsidianColors.Surface1)
                    .border(1.dp, ObsidianColors.HairlineStrong, CircleShape)
                    .clickable {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Share Reality Check"))
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Share Card",
                    color = ObsidianColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Viral Shareable Brain Rot Score Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            mood.accentColor.copy(alpha = 0.16f),
                            ObsidianColors.Surface1,
                            ObsidianColors.Surface1
                        )
                    )
                )
                .border(1.dp, mood.accentColor.copy(alpha = 0.35f), RoundedCornerShape(26.dp))
                .padding(20.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DoomMascotHero(mood = mood, size = 48.dp)
                        Column {
                            Text(
                                text = mood.statusLabel,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = mood.accentColor
                            )
                            Text(
                                text = "Brain Rot Score",
                                fontSize = 13.sp,
                                color = ObsidianColors.TextSecondary
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(ObsidianColors.AmberDim)
                            .border(1.dp, ObsidianColors.Amber.copy(alpha = 0.4f), CircleShape)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "${streakDays}d Streak",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = ObsidianColors.Amber
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = rotScore.toString(),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 52.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = ObsidianColors.TextPrimary
                    )
                    Text(
                        text = "/ 100",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 16.sp,
                        color = ObsidianColors.TextMuted,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                }

                HorizontalDivider(color = ObsidianColors.Hairline)

                val total7d = weeklyStats?.totalReels7d ?: 0
                val avg7d = weeklyStats?.averageReelsPerDay ?: 0
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "$total7d reels this week · avg $avg7d/day",
                        fontSize = 13.sp,
                        color = ObsidianColors.TextSecondary
                    )
                    Text(
                        text = "DoomScroll",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = ObsidianColors.TextMuted
                    )
                }
            }
        }

        // 7-Day Reality Bar Chart
        ObsidianCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "7-Day Reality",
                        style = MaterialTheme.typography.titleLarge,
                        color = ObsidianColors.TextPrimary
                    )
                    Text(
                        text = "Limit: $dailyGoal reels / day",
                        fontSize = 12.sp,
                        color = ObsidianColors.TextSecondary
                    )
                }
                if (peakHour != null) {
                    val hourLabel = "%02d:00".format(peakHour)
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(ObsidianColors.AmberDim)
                            .border(1.dp, ObsidianColors.Amber.copy(alpha = 0.45f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Peak · $hourLabel",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = ObsidianColors.Amber
                        )
                    }
                }
            }

            val days = weeklyStats?.days.orEmpty()
            val maxVal = maxOf(dailyGoal, days.maxOfOrNull { it.totalReels } ?: dailyGoal, 1)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                days.forEachIndexed { index, day ->
                    val fraction = (day.totalReels.toFloat() / maxVal.toFloat()).coerceIn(0.06f, 1f)
                    val isToday = index == days.lastIndex
                    val exceeded = day.totalReels > dailyGoal
                    val barColor = when {
                        exceeded -> ObsidianColors.Amber
                        isToday -> ObsidianColors.Mint
                        else -> ObsidianColors.Mint.copy(alpha = 0.42f)
                    }
                    val dayLabel = runCatching {
                        LocalDate.parse(day.statsDate)
                            .dayOfWeek
                            .getDisplayName(TextStyle.SHORT, Locale.getDefault())
                    }.getOrDefault("")

                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.72f)
                                .height((96f * fraction).dp)
                                .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                                .background(barColor)
                        )
                        Text(
                            text = dayLabel,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = if (isToday) ObsidianColors.TextPrimary else ObsidianColors.TextMuted,
                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }
        }

        // Compact Platform Time Lost
        ObsidianCard {
            val totalMins = (todaySplits.sumOf { it.viewDurationMs } / 60_000L).toInt()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Where your time went",
                    style = MaterialTheme.typography.titleMedium,
                    color = ObsidianColors.TextPrimary
                )
                Text(
                    text = "Today · ${totalMins}m",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = ObsidianColors.TextMuted
                )
            }
            if (todaySplits.isEmpty()) {
                Text(
                    text = "Zero reels watched today. Clean record.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ObsidianColors.Mint
                )
            } else {
                todaySplits.forEach { split ->
                    val mins = (split.viewDurationMs / 60_000L).coerceAtLeast(0L)
                    val secRemainder = ((split.viewDurationMs % 60_000L) / 1_000L)
                    val dur = if (mins > 0) "${mins}m" else "${secRemainder}s"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(ObsidianColors.Surface2)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = split.displayName,
                            color = ObsidianColors.TextPrimary,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "${split.reelCount} reels · $dur",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = ObsidianColors.TextSecondary
                        )
                    }
                }
            }
        }
    }
}
