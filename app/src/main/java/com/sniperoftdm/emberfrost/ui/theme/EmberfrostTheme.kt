package com.sniperoftdm.emberfrost.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * EmberFrost Obsidian Studio Precision Design System (v3).
 *
 * Designed around true OLED obsidian canvases and layered carbon-graphite tonal fills rather than
 * harsh wireframe borders. Active controls use confident filled capsules with crisp ink contrast,
 * paired with warm Ember (#FF7038) active accents and Frost (#38C8FF) optical telemetry accents.
 */
object EmberfrostColors {
    // Deep OLED obsidian & layered carbon-graphite tonal hierarchy
    val ObsidianBg = Color(0xFF050609)
    val SurfaceDark = Color(0xFF0E1118)
    val SurfaceCard = Color(0xFF131722)
    val SurfaceElevated = Color(0xFF1A1F2E)
    val SurfacePill = Color(0xFF22283A)
    val SurfaceGlass = Color(0xD90A0D14)
    val SurfaceGlassLight = Color(0xB8141926)

    // Whisper-subtle luminance borders (never harsh boxy wireframes)
    val HairlineBorder = Color(0x18FFFFFF)
    val BorderSubtle = Color(0x10FFFFFF)
    val BorderTopLit = Color(0x28FFFFFF)

    // High-contrast studio accents
    val EmberPrimary = Color(0xFFFF7038)
    val EmberGlow = Color(0xFFFF9259)
    val EmberSoftFill = Color(0x29FF7038)
    val FrostCyan = Color(0xFF38C8FF)
    val FrostDeep = Color(0xFF2563EB)
    val FrostSoftFill = Color(0x2638C8FF)
    val EmeraldOk = Color(0xFF22C55E)
    val AmberWarn = Color(0xFFFBBF24)
    val CrimsonClip = Color(0xFFF43F5E)

    // Ink hierarchy
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFFB8C4D4)
    val TextMuted = Color(0xFF7B879B)
    val TextOnAccent = Color(0xFF07080D)

    /** Subtle top-lit metallic edge gradient for floating sheets and cards. */
    val CardRimBrush: Brush
        get() = Brush.verticalGradient(
            colors = listOf(BorderTopLit, BorderSubtle)
        )

    /** Soft top-to-bottom surface sheen for elevated cards. */
    val CardFillBrush: Brush
        get() = Brush.verticalGradient(
            colors = listOf(SurfaceElevated, SurfaceCard)
        )

    /** Translucent obsidian scrim for camera overlay controls. */
    val SheetFillBrush: Brush
        get() = Brush.verticalGradient(
            colors = listOf(Color(0xF5151A27), Color(0xFA0C0F17))
        )
}

private val EmberfrostDarkScheme = darkColorScheme(
    primary = EmberfrostColors.EmberPrimary,
    onPrimary = EmberfrostColors.TextOnAccent,
    secondary = EmberfrostColors.FrostCyan,
    onSecondary = EmberfrostColors.TextOnAccent,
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
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        letterSpacing = (-0.3).sp,
        color = EmberfrostColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        letterSpacing = (-0.1).sp,
        color = EmberfrostColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        color = EmberfrostColors.TextSecondary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        letterSpacing = 0.35.sp,
        color = EmberfrostColors.TextSecondary
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        letterSpacing = 0.4.sp,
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
