package com.evertrail.doomscroll.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.evertrail.doomscroll.R
import com.evertrail.doomscroll.ui.theme.ObsidianColors

enum class MascotMood(
    @DrawableRes val drawableRes: Int,
    val accentColor: Color,
    val statusLabel: String
) {
    FRESH(
        drawableRes = R.drawable.mascot_fresh,
        accentColor = ObsidianColors.Mint,
        statusLabel = "SHARP"
    ),
    JUDGING(
        drawableRes = R.drawable.mascot_judging,
        accentColor = ObsidianColors.Amber,
        statusLabel = "SLIPPING"
    ),
    MELTING(
        drawableRes = R.drawable.mascot_melting,
        accentColor = ObsidianColors.Crimson,
        statusLabel = "COOKED"
    );

    companion object {
        fun resolve(todayCount: Int, dailyGoal: Int, isLockedNow: Boolean = false): MascotMood {
            if (isLockedNow) return MELTING
            val safeGoal = dailyGoal.coerceAtLeast(1)
            val ratio = todayCount.toFloat() / safeGoal.toFloat()
            return when {
                ratio >= 0.85f -> MELTING
                ratio >= 0.40f -> JUDGING
                else -> FRESH
            }
        }
    }
}

@Composable
fun DoomMascotHero(
    mood: MascotMood,
    modifier: Modifier = Modifier,
    size: Dp = 156.dp
) {
    Box(
        modifier = modifier.size(size + 36.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(size + 32.dp)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            mood.accentColor.copy(alpha = 0.24f),
                            mood.accentColor.copy(alpha = 0.06f),
                            Color.Transparent
                        )
                    ),
                    shape = CircleShape
                )
        )
        Image(
            painter = painterResource(id = mood.drawableRes),
            contentDescription = "DoomScroll Mascot (${mood.statusLabel})",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
        )
    }
}

@Composable
fun ObsidianCard(
    modifier: Modifier = Modifier,
    accentBorder: Color = ObsidianColors.Hairline,
    backgroundColor: Color = ObsidianColors.Surface1,
    cornerRadius: Dp = 24.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = backgroundColor,
        border = BorderStroke(1.dp, accentBorder)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
fun StatusPill(
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val pillModifier = modifier
        .clip(CircleShape)
        .background(ObsidianColors.Surface1)
        .border(1.dp, accentColor.copy(alpha = 0.35f), CircleShape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .padding(horizontal = 12.dp, vertical = 7.dp)

    Row(
        modifier = pillModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(accentColor)
        )
        Text(
            text = label,
            color = ObsidianColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

enum class AppTab(val label: String) {
    HOME("Home"),
    BLOCK("Block"),
    STATS("Stats")
}

@Composable
fun FloatingBottomDock(
    selectedTab: AppTab,
    onSelect: (AppTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        shape = CircleShape,
        color = Color(0xEB10141C),
        border = BorderStroke(1.dp, ObsidianColors.HairlineStrong),
        shadowElevation = 12.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppTab.entries.forEach { tab ->
                val isSelected = tab == selectedTab
                val bg = if (isSelected) ObsidianColors.Mint else Color.Transparent
                val fg = if (isSelected) Color(0xFF041C11) else ObsidianColors.TextSecondary
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(bg)
                        .clickable { onSelect(tab) }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.label,
                        color = fg,
                        fontSize = 14.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}
