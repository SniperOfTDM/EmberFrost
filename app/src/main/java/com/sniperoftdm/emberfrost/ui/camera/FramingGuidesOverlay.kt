package com.sniperoftdm.emberfrost.ui.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import kotlin.math.abs

enum class FramingGuideMode(val shortLabel: String) {
    NONE("Off"),
    RULE_OF_THIRDS("3×3"),
    GOLDEN_SPIRAL("Phi"),
    CINEMA_239("2.39:1"),
    CENTER_CROSS("Cross");

    fun next(): FramingGuideMode = entries[(ordinal + 1) % entries.size]
}

enum class ViewfinderHudDensity(val label: String) {
    MIRRORLESS_PRECISION("Mirrorless"),
    CINEMA_HUD_PRO("HUD Pro"),
    PURE_VIEWFINDER("Pure")
}

/**
 * Precision optical overlays drawn cleanly over the 60 FPS GLES viewfinder:
 *   - Selectable composition guides (3x3, Golden Ratio Phi, 2.39:1 Anamorphic letterbox, Crosshair)
 *   - N7 Dual-Axis Horizon Level Reticle (Cyan locked <= 0.5 deg, Ember warning > 0.5 deg)
 *   - Animated Tap-to-Focus / Spot Metering Reticle
 */
@Composable
fun ViewfinderOpticalOverlays(
    guideMode: FramingGuideMode,
    rollDeg: Double,
    isTiltedAlert: Boolean,
    tapFocusNormalized: Pair<Float, Float>?,
    aeLocked: Boolean,
    showFullGuides: Boolean,
    simpleHorizonTickOnly: Boolean = false,
    horizonTickEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val lineColor = Color.White.copy(alpha = 0.24f)
        val stroke = 1.dp.toPx()

        if (showFullGuides) {
            when (guideMode) {
                FramingGuideMode.NONE -> Unit
                FramingGuideMode.RULE_OF_THIRDS -> {
                    for (i in 1..2) {
                        val x = w * (i / 3f)
                        val y = h * (i / 3f)
                        drawLine(lineColor, Offset(x, 0f), Offset(x, h), stroke)
                        drawLine(lineColor, Offset(0f, y), Offset(w, y), stroke)
                    }
                }
                FramingGuideMode.GOLDEN_SPIRAL -> {
                    // Phi grid lines (0.382 and 0.618) + primary golden spiral arcs
                    val phiA = 0.381966f
                    val phiB = 0.618034f
                    drawLine(lineColor, Offset(w * phiA, 0f), Offset(w * phiA, h), stroke)
                    drawLine(lineColor, Offset(w * phiB, 0f), Offset(w * phiB, h), stroke)
                    drawLine(lineColor, Offset(0f, h * phiA), Offset(w, h * phiA), stroke)
                    drawLine(lineColor, Offset(0f, h * phiB), Offset(w, h * phiB), stroke)
                    drawArc(
                        color = EmberfrostColors.EmberPrimary.copy(alpha = 0.32f),
                        startAngle = 180f,
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = Offset(0f, h * 0.19f),
                        size = Size(w * phiB * 2f, h * phiB),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
                FramingGuideMode.CINEMA_239 -> {
                    val targetH = w / 2.39f
                    val maskH = ((h - targetH) * 0.5f).coerceAtLeast(0f)
                    if (maskH > 1f) {
                        drawRect(Color(0xA6000000), Offset(0f, 0f), Size(w, maskH))
                        drawRect(Color(0xA6000000), Offset(0f, h - maskH), Size(w, maskH))
                        drawLine(EmberfrostColors.EmberPrimary.copy(alpha = 0.45f), Offset(0f, maskH), Offset(w, maskH), stroke)
                        drawLine(EmberfrostColors.EmberPrimary.copy(alpha = 0.45f), Offset(0f, h - maskH), Offset(w, h - maskH), stroke)
                    }
                }
                FramingGuideMode.CENTER_CROSS -> {
                    val cx = w * 0.5f
                    val cy = h * 0.5f
                    val arm = 22.dp.toPx()
                    drawLine(lineColor, Offset(cx - arm, cy), Offset(cx + arm, cy), stroke * 1.4f)
                    drawLine(lineColor, Offset(cx, cy - arm), Offset(cx, cy + arm), stroke * 1.4f)
                }
            }
        }

        // N7 Horizon Level Reticle:
        // In Simple Mode, only show a subtle center tick when |roll| > 2 degrees (no permanent brackets).
        // In Studio Mode, show the full dual-axis precision horizon level.
        val cx = w * 0.5f
        val cy = h * 0.5f
        if (horizonTickEnabled) {
            if (simpleHorizonTickOnly) {
                if (abs(rollDeg) > 2.0) {
                    val subtleSpan = 28.dp.toPx()
                    rotate(degrees = (-rollDeg).toFloat().coerceIn(-45f, 45f), pivot = Offset(cx, cy)) {
                        drawLine(
                            color = EmberfrostColors.AmberWarn.copy(alpha = 0.78f),
                            start = Offset(cx - subtleSpan, cy),
                            end = Offset(cx + subtleSpan, cy),
                            strokeWidth = 2.dp.toPx()
                        )
                    }
                }
            } else {
                val halfSpan = 56.dp.toPx()
                val gap = 16.dp.toPx()
                val horizonColor = if (isTiltedAlert) EmberfrostColors.EmberPrimary else EmberfrostColors.FrostCyan

                // Fixed outer reference ticks
                drawLine(Color.White.copy(alpha = 0.45f), Offset(cx - halfSpan - 14.dp.toPx(), cy), Offset(cx - halfSpan, cy), 1.5.dp.toPx())
                drawLine(Color.White.copy(alpha = 0.45f), Offset(cx + halfSpan, cy), Offset(cx + halfSpan + 14.dp.toPx(), cy), 1.5.dp.toPx())

                // Rotating horizon indicator bar
                rotate(degrees = (-rollDeg).toFloat().coerceIn(-45f, 45f), pivot = Offset(cx, cy)) {
                    drawLine(horizonColor, Offset(cx - halfSpan + 4.dp.toPx(), cy), Offset(cx - gap, cy), 2.5.dp.toPx())
                    drawLine(horizonColor, Offset(cx + gap, cy), Offset(cx + halfSpan - 4.dp.toPx(), cy), 2.5.dp.toPx())
                    if (abs(rollDeg) <= 0.5) {
                        drawCircle(EmberfrostColors.FrostCyan, radius = 3.dp.toPx(), center = Offset(cx, cy))
                    }
                }
            }
        }

        // Tap-to-focus & spot metering reticle
        if (tapFocusNormalized != null && showFullGuides) {
            val fx = (tapFocusNormalized.first * w).coerceIn(36f, w - 36f)
            val fy = (tapFocusNormalized.second * h).coerceIn(36f, h - 36f)
            val boxR = 28.dp.toPx()
            val corner = 9.dp.toPx()
            val retColor = if (aeLocked) EmberfrostColors.AmberWarn else EmberfrostColors.EmberPrimary
            val sw = 2.dp.toPx()

            // Four precision corner brackets
            drawLine(retColor, Offset(fx - boxR, fy - boxR), Offset(fx - boxR + corner, fy - boxR), sw)
            drawLine(retColor, Offset(fx - boxR, fy - boxR), Offset(fx - boxR, fy - boxR + corner), sw)

            drawLine(retColor, Offset(fx + boxR, fy - boxR), Offset(fx + boxR - corner, fy - boxR), sw)
            drawLine(retColor, Offset(fx + boxR, fy - boxR), Offset(fx + boxR, fy - boxR + corner), sw)

            drawLine(retColor, Offset(fx - boxR, fy + boxR), Offset(fx - boxR + corner, fy + boxR), sw)
            drawLine(retColor, Offset(fx - boxR, fy + boxR), Offset(fx - boxR, fy + boxR - corner), sw)

            drawLine(retColor, Offset(fx + boxR, fy + boxR), Offset(fx + boxR - corner, fy + boxR), sw)
            drawLine(retColor, Offset(fx + boxR, fy + boxR), Offset(fx + boxR, fy + boxR - corner), sw)

            drawCircle(retColor.copy(alpha = 0.85f), radius = 2.5.dp.toPx(), center = Offset(fx, fy))
        }
    }
}
