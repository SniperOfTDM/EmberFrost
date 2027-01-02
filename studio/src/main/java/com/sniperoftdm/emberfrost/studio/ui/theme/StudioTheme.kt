package com.sniperoftdm.emberfrost.studio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object StudioColors {
    val ObsidianBg = Color(0xFF050609)
    val SurfaceDark = Color(0xFF0E1118)
    val SurfaceCard = Color(0xFF131722)
    val SurfaceElevated = Color(0xFF1A1F2E)
    val SurfacePill = Color(0xFF22283A)
    val HairlineBorder = Color(0x18FFFFFF)

    val EmberPrimary = Color(0xFFFF7038)
    val FrostCyan = Color(0xFF38C8FF)
    val EmeraldOk = Color(0xFF22C55E)
    val AmberWarn = Color(0xFFFBBF24)
    val CrimsonClip = Color(0xFFF43F5E)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFFB8C4D4)
    val TextMuted = Color(0xFF7B879B)
    val TextOnAccent = Color(0xFF07080D)
}

private val StudioDarkScheme = darkColorScheme(
    primary = StudioColors.EmberPrimary,
    onPrimary = StudioColors.TextOnAccent,
    secondary = StudioColors.FrostCyan,
    onSecondary = StudioColors.TextOnAccent,
    tertiary = StudioColors.AmberWarn,
    background = StudioColors.ObsidianBg,
    onBackground = StudioColors.TextPrimary,
    surface = StudioColors.SurfaceDark,
    onSurface = StudioColors.TextPrimary,
    surfaceVariant = StudioColors.SurfaceElevated,
    onSurfaceVariant = StudioColors.TextSecondary,
    outline = StudioColors.HairlineBorder,
    error = StudioColors.CrimsonClip
)

private val StudioTypography = Typography(
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        letterSpacing = (-0.3).sp,
        color = StudioColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        letterSpacing = (-0.1).sp,
        color = StudioColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        color = StudioColors.TextSecondary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        color = StudioColors.TextSecondary
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        color = StudioColors.TextMuted
    )
)

@Composable
fun StudioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StudioDarkScheme,
        typography = StudioTypography,
        content = content
    )
}
