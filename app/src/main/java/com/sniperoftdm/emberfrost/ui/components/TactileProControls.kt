package com.sniperoftdm.emberfrost.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.camera.LiveHistogramSnapshot
import com.sniperoftdm.emberfrost.gl.FalseColorIreZone
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import kotlin.math.roundToInt

/**
 * Tactile horizontal stepped ruler dial (Halide / Sony Mirrorless precision style).
 *
 * Uses rememberUpdatedState + stable pointerInput key so horizontal gliding NEVER cancels
 * mid-drag as steps cross. Fires crisp haptic ticks on each step; double-tap resets to Auto.
 */
@Composable
fun TactileSteppedRulerDial(
    label: String,
    formattedValue: String,
    isAuto: Boolean,
    stepLabels: List<String>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onResetAuto: () -> Unit,
    hapticsEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelectIndex)
    val currentOnReset by rememberUpdatedState(onResetAuto)
    val currentHaptics by rememberUpdatedState(hapticsEnabled)

    // Continuous fractional index for butter-smooth visual gliding between discrete ticks
    var fractionalIndex by remember(stepLabels.size) { mutableFloatStateOf(selectedIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    val displayPos = if (isDragging) fractionalIndex else selectedIndex.toFloat()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(EmberfrostColors.SurfaceGlass)
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label,
                    color = EmberfrostColors.TextMuted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = formattedValue,
                    color = if (isAuto) EmberfrostColors.FrostCyan else EmberfrostColors.EmberPrimary,
                    fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = if (isAuto) "SWIPE TO ADJUST" else "2× TAP AUTO",
                color = EmberfrostColors.TextMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .pointerInput(stepLabels.size) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (currentHaptics) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            currentOnReset()
                        },
                        onTap = { tapOffset ->
                            // Tapping left or right of center steps smoothly by +/- 1
                            if (stepLabels.isEmpty()) return@detectTapGestures
                            val delta = if (tapOffset.x < size.width * 0.45f) -1
                            else if (tapOffset.x > size.width * 0.55f) 1 else 0
                            if (delta != 0) {
                                val next = (currentSelected + delta).coerceIn(0, stepLabels.lastIndex)
                                if (next != currentSelected) {
                                    fractionalIndex = next.toFloat()
                                    if (currentHaptics) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentOnSelect(next)
                                }
                            }
                        }
                    )
                }
                .pointerInput(stepLabels.size) {
                    val pixelsPerStep = 28.dp.toPx().coerceAtLeast(36f)
                    detectHorizontalDragGestures(
                        onDragStart = {
                            isDragging = true
                            fractionalIndex = currentSelected.toFloat()
                        },
                        onDragEnd = {
                            isDragging = false
                            fractionalIndex = currentSelected.toFloat()
                        },
                        onDragCancel = {
                            isDragging = false
                            fractionalIndex = currentSelected.toFloat()
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            if (stepLabels.isEmpty()) return@detectHorizontalDragGestures
                            val nextFrac = (fractionalIndex - (dragAmount / pixelsPerStep))
                                .coerceIn(0f, stepLabels.lastIndex.toFloat())
                            fractionalIndex = nextFrac
                            val snapped = nextFrac.roundToInt().coerceIn(0, stepLabels.lastIndex)
                            if (snapped != currentSelected) {
                                if (currentHaptics) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                currentOnSelect(snapped)
                            }
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val centerX = size.width * 0.5f
                val spacing = 22.dp.toPx()
                val total = stepLabels.size.coerceAtLeast(1)

                for (i in 0 until total) {
                    val x = centerX + (i - displayPos) * spacing
                    if (x < -spacing || x > size.width + spacing) continue
                    val distFromCenter = kotlin.math.abs(i - displayPos)
                    val isCenter = distFromCenter < 0.5f
                    val isMajor = i % 3 == 0 || isCenter
                    val tickHeight = when {
                        isCenter -> size.height * 0.72f
                        isMajor -> size.height * 0.48f
                        else -> size.height * 0.28f
                    }

                    val alpha = (1.0f - (kotlin.math.abs(x - centerX) / (size.width * 0.55f))).coerceIn(0.18f, 1.0f)
                    val color = when {
                        isCenter -> if (isAuto) EmberfrostColors.FrostCyan else EmberfrostColors.EmberPrimary
                        isMajor -> EmberfrostColors.TextSecondary.copy(alpha = alpha)
                        else -> EmberfrostColors.TextMuted.copy(alpha = alpha * 0.75f)
                    }
                    drawLine(
                        color = color,
                        start = Offset(x, size.height - tickHeight),
                        end = Offset(x, size.height),
                        strokeWidth = if (isCenter) 3.dp.toPx() else 1.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Center pointer triangle
                val pointer = Path().apply {
                    moveTo(centerX, 0f)
                    lineTo(centerX - 6.dp.toPx(), 7.dp.toPx())
                    lineTo(centerX + 6.dp.toPx(), 7.dp.toPx())
                    close()
                }
                drawPath(pointer, color = if (isAuto) EmberfrostColors.FrostCyan else EmberfrostColors.EmberPrimary)
            }
        }
    }
}

/**
 * Live 256-bin Luma Histogram Canvas with real-time highlight clip (Crimson) and
 * shadow crush (Frost) LED indicators for the Cinema Pro HUD.
 */
@Composable
fun LiveHistogramCanvas(
    snapshot: LiveHistogramSnapshot?,
    modifier: Modifier = Modifier
) {
    val clipWarn = (snapshot?.clippedFraction ?: 0.0) > 0.015
    val crushWarn = (snapshot?.crushedFraction ?: 0.0) > 0.08

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xB806080D))
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (crushWarn) EmberfrostColors.FrostCyan else EmberfrostColors.TextMuted)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "SHD ${((snapshot?.crushedFraction ?: 0.0) * 100).roundToInt()}%",
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (crushWarn) EmberfrostColors.FrostCyan else EmberfrostColors.TextMuted
                )
            }
            Text(
                text = if (snapshot?.isRawDomain == true) "256-BIN RAW" else "256-BIN LUMA",
                fontSize = 8.sp,
                fontFamily = FontFamily.Monospace,
                color = if (snapshot?.isRawDomain == true) EmberfrostColors.EmberPrimary else EmberfrostColors.TextMuted
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "CLIP ${((snapshot?.clippedFraction ?: 0.0) * 100).roundToInt()}%",
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (clipWarn) EmberfrostColors.CrimsonClip else EmberfrostColors.TextMuted
                )
                Spacer(modifier = Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (clipWarn) EmberfrostColors.CrimsonClip else EmberfrostColors.TextMuted)
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
        ) {
            val bins = snapshot?.bins256
            for (q in 1..3) {
                val gx = size.width * (q / 4f)
                drawLine(Color(0x28FFFFFF), Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
            }
            if (bins == null || bins.size < 256) return@Canvas
            val maxC = (snapshot.maxBinCount.coerceAtLeast(1)).toFloat()
            val barW = size.width / 64f

            for (g in 0 until 64) {
                val sum = (bins[g * 4] + bins[g * 4 + 1] + bins[g * 4 + 2] + bins[g * 4 + 3]) * 0.25f
                val h = ((sum / maxC).coerceIn(0f, 1f)) * size.height
                val barColor = when {
                    g >= 61 -> EmberfrostColors.CrimsonClip
                    g <= 3 -> EmberfrostColors.FrostCyan
                    else -> Color(0xFFE2E8F0)
                }
                drawRect(
                    color = barColor.copy(alpha = 0.85f),
                    topLeft = Offset(g * barW, size.height - h),
                    size = Size(barW.coerceAtLeast(1f), h)
                )
            }
        }
    }
}

/**
 * Compact 11-zone False Color IRE scale legend shown whenever False Color monitor is active.
 */
@Composable
fun FalseColorIreLegendBar(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xCC06080D))
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FalseColorIreZone.entries.reversed().forEach { zone ->
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(zone.argbHex))
                )
                Text(
                    text = zone.ireLabel.substringBefore("–").substringBefore("-"),
                    fontSize = 7.sp,
                    fontFamily = FontFamily.Monospace,
                    color = EmberfrostColors.TextSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Precision Split-Curtain Before/After Comparison Overlay shared by both Gallery Companion
 * and Darkroom Studio (Q6-C Hybrid).
 */
@Composable
fun SplitCurtainHandleOverlay(
    splitFraction: Float,
    onSplitChange: (Float) -> Unit,
    beforeLabel: String = "LINEAR / ORIGINAL",
    afterLabel: String = "AGX / GRADED",
    modifier: Modifier = Modifier
) {
    val currentOnSplit by rememberUpdatedState(onSplitChange)
    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val next = (change.position.x / size.width.toFloat()).coerceIn(0.05f, 0.95f)
                    currentOnSplit(next)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val splitX = size.width * splitFraction
            drawLine(
                color = Color.White,
                start = Offset(splitX, 0f),
                end = Offset(splitX, size.height),
                strokeWidth = 2.dp.toPx()
            )
            val cy = size.height * 0.5f
            drawCircle(
                color = EmberfrostColors.ObsidianBg.copy(alpha = 0.85f),
                radius = 18.dp.toPx(),
                center = Offset(splitX, cy)
            )
            drawCircle(
                color = EmberfrostColors.EmberPrimary,
                radius = 18.dp.toPx(),
                center = Offset(splitX, cy),
                style = Stroke(width = 2.dp.toPx())
            )
            drawLine(Color.White, Offset(splitX - 8.dp.toPx(), cy), Offset(splitX - 3.dp.toPx(), cy - 5.dp.toPx()), 2.dp.toPx())
            drawLine(Color.White, Offset(splitX - 8.dp.toPx(), cy), Offset(splitX - 3.dp.toPx(), cy + 5.dp.toPx()), 2.dp.toPx())
            drawLine(Color.White, Offset(splitX + 8.dp.toPx(), cy), Offset(splitX + 3.dp.toPx(), cy - 5.dp.toPx()), 2.dp.toPx())
            drawLine(Color.White, Offset(splitX + 8.dp.toPx(), cy), Offset(splitX + 3.dp.toPx(), cy + 5.dp.toPx()), 2.dp.toPx())
        }

        Text(
            text = beforeLabel,
            color = EmberfrostColors.TextPrimary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xAA06080D))
                .padding(horizontal = 6.dp, vertical = 3.dp)
        )
        Text(
            text = afterLabel,
            color = EmberfrostColors.EmberPrimary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xAA06080D))
                .padding(horizontal = 6.dp, vertical = 3.dp)
        )
    }
}
