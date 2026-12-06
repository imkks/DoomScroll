package com.evertrail.doomscroll.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object ObsidianColors {
    val Canvas = Color(0xFF060709)
    val Surface1 = Color(0xFF0D1016)
    val Surface2 = Color(0xFF141923)
    val SurfaceElevated = Color(0xFF1A202D)
    val Hairline = Color(0x18FFFFFF)
    val HairlineStrong = Color(0x28FFFFFF)

    val TextPrimary = Color(0xFFF5F7FA)
    val TextSecondary = Color(0xFF8F98A8)
    val TextMuted = Color(0xFF565E6E)

    val Mint = Color(0xFF3CF2A4)
    val MintDim = Color(0x243CF2A4)
    val Amber = Color(0xFFFFB547)
    val AmberDim = Color(0x24FFB547)
    val Crimson = Color(0xFFFF4D6A)
    val CrimsonDim = Color(0x28FF4D6A)
    val Violet = Color(0xFF9B7BFF)
    val VioletDim = Color(0x249B7BFF)
}

private val ObsidianColorScheme = darkColorScheme(
    primary = ObsidianColors.Mint,
    onPrimary = Color(0xFF041C11),
    primaryContainer = Color(0xFF103324),
    onPrimaryContainer = ObsidianColors.Mint,
    secondary = ObsidianColors.Violet,
    onSecondary = Color(0xFF140736),
    secondaryContainer = Color(0xFF231845),
    onSecondaryContainer = Color(0xFFD6C7FF),
    tertiary = ObsidianColors.Amber,
    onTertiary = Color(0xFF261700),
    background = ObsidianColors.Canvas,
    onBackground = ObsidianColors.TextPrimary,
    surface = ObsidianColors.Surface1,
    onSurface = ObsidianColors.TextPrimary,
    surfaceVariant = ObsidianColors.Surface2,
    onSurfaceVariant = ObsidianColors.TextSecondary,
    outline = ObsidianColors.HairlineStrong,
    error = ObsidianColors.Crimson,
    onError = Color.White
)

private val ObsidianTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 48.sp,
        lineHeight = 52.sp,
        letterSpacing = (-1.5).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.8).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.4).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.8.sp
    )
)

@Composable
fun ObsidianTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ObsidianColorScheme,
        typography = ObsidianTypography,
        content = content
    )
}
