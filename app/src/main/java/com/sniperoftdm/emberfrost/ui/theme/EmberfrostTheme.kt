package com.sniperoftdm.emberfrost.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * EmberFrost AMOLED Studio Precision Design System.
 * Pure deep obsidian surfaces minimize display light spill during night & astro photography,
 * paired with warm Ember (#E86A33) active accents and Frost (#38BDF8) telemetry indicators.
 */
object EmberfrostColors {
    val ObsidianBg = Color(0xFF06080D)
    val SurfaceDark = Color(0xFF0E131F)
    val SurfaceElevated = Color(0xFF161E2E)
    val SurfaceGlass = Color(0xCC0A0F1A)
    val HairlineBorder = Color(0x2E94A3B8)

    val EmberPrimary = Color(0xFFF27B43)
    val EmberGlow = Color(0xFFFF8C42)
    val FrostCyan = Color(0xFF38BDF8)
    val FrostDeep = Color(0xFF1D4ED8)
    val EmeraldOk = Color(0xFF22C55E)
    val AmberWarn = Color(0xFFF59E0B)
    val CrimsonClip = Color(0xFFEF4444)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFFCBD5E1)
    val TextMuted = Color(0xFF94A3B8)
}

private val EmberfrostDarkScheme = darkColorScheme(
    primary = EmberfrostColors.EmberPrimary,
    onPrimary = Color.Black,
    secondary = EmberfrostColors.FrostCyan,
    onSecondary = Color.Black,
    tertiary = EmberfrostColors.AmberWarn,
    background = EmberfrostColors.ObsidianBg,
    onBackground = EmberfrostColors.TextPrimary,
    surface = EmberfrostColors.SurfaceDark,
    onSurface = EmberfrostColors.TextPrimary,
    surfaceVariant = EmberfrostColors.SurfaceElevated,
    onSurfaceVariant = EmberfrostColors.TextSecondary,
    outline = EmberfrostColors.HairlineBorder,
    error = EmberfrostColors.CrimsonClip
)

val EmberfrostTypography = Typography(
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        letterSpacing = (-0.2).sp,
        color = EmberfrostColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        letterSpacing = 0.1.sp,
        color = EmberfrostColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = EmberfrostColors.TextSecondary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.4.sp,
        color = EmberfrostColors.TextSecondary
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        letterSpacing = 0.5.sp,
        color = EmberfrostColors.TextMuted
    )
)

@Composable
fun EmberfrostTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EmberfrostDarkScheme,
        typography = EmberfrostTypography,
        content = content
    )
}
