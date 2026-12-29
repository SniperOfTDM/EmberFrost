package com.sniperoftdm.emberfrost.ui.darkroom

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.storage.editor.ColorWheelShift
import com.sniperoftdm.emberfrost.storage.editor.ControlPointRecipe
import com.sniperoftdm.emberfrost.storage.editor.DarkroomAnalyticalProcessor
import com.sniperoftdm.emberfrost.storage.editor.DoubleExposureBlend
import com.sniperoftdm.emberfrost.storage.editor.DoubleExposureRecipe
import com.sniperoftdm.emberfrost.storage.editor.EditRecipe
import com.sniperoftdm.emberfrost.storage.editor.HslBandShift
import com.sniperoftdm.emberfrost.storage.editor.OklabHslBin
import com.sniperoftdm.emberfrost.storage.editor.SoftProofTarget
import com.sniperoftdm.emberfrost.storage.editor.ToneCurveNode
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import java.util.UUID

enum class DarkroomProSubTool(val label: String) {
    CURVES("Curves"),
    WHEELS("3-Way"),
    HSL("8-HSL"),
    LOCAL("U-Point / Heal"),
    BLEND("2× Exp / Proof")
}

/**
 * Interactive Darkroom v2 Pro Suite:
 *   - RGB + Per-Channel Monotone Cubic Hermite Curves
 *   - Perceptual OKLab 3-Way Lift / Gamma / Gain Wheels
 *   - 8-Equal-Bin OKLab HSL / Point Color Panel
 *   - Edge-Aware U-Point Control Points + Classical PatchMatch Healing Brush UI
 *   - Linear Double-Exposure Panel + sRGB / Display-P3 Soft-Proof Toggle
 */
@Composable
fun DarkroomProColorAndLocalSuite(
    recipe: EditRecipe,
    onPreviewRecipe: (EditRecipe) -> Unit,
    onCommitRecipe: (EditRecipe) -> Unit
) {
    var activeSub by remember { mutableStateOf(DarkroomProSubTool.CURVES) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            DarkroomProSubTool.entries.forEach { tool ->
                val active = tool == activeSub
                Text(
                    text = tool.label,
                    color = if (active) Color.Black else EmberfrostColors.TextSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (active) EmberfrostColors.EmberPrimary else EmberfrostColors.SurfaceElevated)
                        .clickable { activeSub = tool }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }
        }

        when (activeSub) {
            DarkroomProSubTool.CURVES -> CurvesEditorPanel(recipe, onPreviewRecipe, onCommitRecipe)
            DarkroomProSubTool.WHEELS -> ThreeWayWheelsPanel(recipe, onPreviewRecipe, onCommitRecipe)
            DarkroomProSubTool.HSL -> EightBinHslPanel(recipe, onPreviewRecipe, onCommitRecipe)
            DarkroomProSubTool.LOCAL -> UPointAndPatchMatchPanel(recipe, onCommitRecipe)
            DarkroomProSubTool.BLEND -> DoubleExposureAndSoftProofPanel(recipe, onPreviewRecipe, onCommitRecipe)
        }
    }
}

@Composable
private fun CurvesEditorPanel(
    recipe: EditRecipe,
    onPreview: (EditRecipe) -> Unit,
    onCommit: (EditRecipe) -> Unit
) {
    var channelIdx by remember { mutableIntStateOf(0) } // 0=RGB, 1=R, 2=G, 3=B
    val channels = listOf("RGB" to Color.White, "R" to Color(0xFFEF4444), "G" to Color(0xFF22C55E), "B" to Color(0xFF38BDF8))
    val activeNodes = when (channelIdx) {
        1 -> recipe.toneCurves.red
        2 -> recipe.toneCurves.green
        3 -> recipe.toneCurves.blue
        else -> recipe.toneCurves.master
    }
    val lut = remember(activeNodes) { DarkroomAnalyticalProcessor.buildMonotoneCurveLut(activeNodes) }
    val midVal = activeNodes.firstOrNull { it.x in 0.4f..0.6f }?.y ?: 0.5f

    fun updateMid(newMidY: Float, commit: Boolean) {
        val nextNodes = listOf(ToneCurveNode(0f, 0f), ToneCurveNode(0.5f, newMidY.coerceIn(0.05f, 0.95f)), ToneCurveNode(1f, 1f))
        val updatedCurves = when (channelIdx) {
            1 -> recipe.toneCurves.copy(red = nextNodes)
            2 -> recipe.toneCurves.copy(green = nextNodes)
            3 -> recipe.toneCurves.copy(blue = nextNodes)
            else -> recipe.toneCurves.copy(master = nextNodes)
        }
        val next = recipe.copy(toneCurves = updatedCurves)
        if (commit) onCommit(next) else onPreview(next)
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                channels.forEachIndexed { idx, (label, col) ->
                    val sel = idx == channelIdx
                    Text(
                        text = label,
                        color = if (sel) Color.Black else col,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (sel) col else EmberfrostColors.SurfaceElevated)
                            .clickable { channelIdx = idx }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Text(
                text = "S-CURVE",
                color = EmberfrostColors.FrostCyan,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(EmberfrostColors.SurfaceElevated)
                    .clickable {
                        val sNodes = listOf(ToneCurveNode(0f, 0f), ToneCurveNode(0.25f, 0.19f), ToneCurveNode(0.75f, 0.82f), ToneCurveNode(1f, 1f))
                        val nextCurves = when (channelIdx) {
                            1 -> recipe.toneCurves.copy(red = sNodes)
                            2 -> recipe.toneCurves.copy(green = sNodes)
                            3 -> recipe.toneCurves.copy(blue = sNodes)
                            else -> recipe.toneCurves.copy(master = sNodes)
                        }
                        onCommit(recipe.copy(toneCurves = nextCurves))
                    }
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF06080D))
                .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(8.dp))
                .pointerInput(channelIdx, recipe.toneCurves) {
                    detectDragGestures(
                        onDrag = { change, _ ->
                            change.consume()
                            val ny = (1f - change.position.y / size.height.toFloat()).coerceIn(0.05f, 0.95f)
                            updateMid(ny, commit = false)
                        },
                        onDragEnd = { updateMid(midVal, commit = true) }
                    )
                }
        ) {
            val w = size.width
            val h = size.height
            // 4x4 grid + diagonal identity line
            for (g in 1..3) {
                val gx = w * g / 4f
                val gy = h * g / 4f
                drawLine(Color(0x2694A3B8), Offset(gx, 0f), Offset(gx, h), 1f)
                drawLine(Color(0x2694A3B8), Offset(0f, gy), Offset(w, gy), 1f)
            }
            drawLine(Color(0x33CBD5E1), Offset(0f, h), Offset(w, 0f), 1f)

            val path = Path()
            for (i in 0 until 256 step 4) {
                val px = (i / 255f) * w
                val py = (1f - lut[i]) * h
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            val curveCol = channels[channelIdx].second
            drawPath(path, color = curveCol, style = Stroke(width = 2.4f))

            activeNodes.forEach { n ->
                drawCircle(curveCol, radius = 5.5f, center = Offset(n.x * w, (1f - n.y) * h))
            }
        }
    }
}

@Composable
private fun ThreeWayWheelsPanel(
    recipe: EditRecipe,
    onPreview: (EditRecipe) -> Unit,
    onCommit: (EditRecipe) -> Unit
) {
    val w = recipe.colorWheels
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SingleOklabWheel("LIFT (SHD)", w.lift, Modifier.weight(1f),
            onPreview = { onPreview(recipe.copy(colorWheels = w.copy(lift = it))) },
            onCommit = { onCommit(recipe.copy(colorWheels = w.copy(lift = it))) }
        )
        SingleOklabWheel("GAMMA (MID)", w.gamma, Modifier.weight(1f),
            onPreview = { onPreview(recipe.copy(colorWheels = w.copy(gamma = it))) },
            onCommit = { onCommit(recipe.copy(colorWheels = w.copy(gamma = it))) }
        )
        SingleOklabWheel("GAIN (HI)", w.gain, Modifier.weight(1f),
            onPreview = { onPreview(recipe.copy(colorWheels = w.copy(gain = it))) },
            onCommit = { onCommit(recipe.copy(colorWheels = w.copy(gain = it))) }
        )
    }
}

@Composable
private fun SingleOklabWheel(
    label: String,
    shift: ColorWheelShift,
    modifier: Modifier = Modifier,
    onPreview: (ColorWheelShift) -> Unit,
    onCommit: (ColorWheelShift) -> Unit
) {
    var localShift by remember(shift) { mutableStateOf(shift) }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(EmberfrostColors.SurfaceElevated)
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(10.dp))
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, color = EmberfrostColors.TextSecondary, fontSize = 8.sp, fontFamily = FontFamily.Monospace)
        Spacer(Modifier.height(4.dp))
        Canvas(
            modifier = Modifier
                .size(66.dp)
                .clip(CircleShape)
                .pointerInput(label) {
                    detectDragGestures(
                        onDrag = { change, _ ->
                            change.consume()
                            val cx = size.width * 0.5f
                            val cy = size.height * 0.5f
                            val rad = minOf(cx, cy).coerceAtLeast(1f)
                            val na = ((change.position.x - cx) / rad).coerceIn(-1f, 1f) * 0.16f
                            val nb = -((change.position.y - cy) / rad).coerceIn(-1f, 1f) * 0.16f
                            localShift = localShift.copy(aShift = na, bShift = nb)
                            onPreview(localShift)
                        },
                        onDragEnd = { onCommit(localShift) }
                    )
                }
        ) {
            drawCircle(
                brush = Brush.sweepGradient(
                    listOf(Color(0xFFEF4444), Color(0xFFEAB308), Color(0xFF22C55E), Color(0xFF06B6D4), Color(0xFF3B82F6), Color(0xFFEC4899), Color(0xFFEF4444))
                ),
                alpha = 0.28f
            )
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val rad = minOf(cx, cy) - 3f
            drawCircle(EmberfrostColors.HairlineBorder, radius = rad, style = Stroke(1.5f))
            val px = cx + (localShift.aShift / 0.16f).coerceIn(-1f, 1f) * rad
            val py = cy - (localShift.bShift / 0.16f).coerceIn(-1f, 1f) * rad
            drawCircle(Color.White, radius = 5f, center = Offset(px, py))
        }
        Text(
            text = "Reset",
            color = EmberfrostColors.FrostCyan,
            fontSize = 8.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.clickable {
                localShift = ColorWheelShift()
                onCommit(localShift)
            }.padding(top = 3.dp)
        )
    }
}

@Composable
private fun EightBinHslPanel(
    recipe: EditRecipe,
    onPreview: (EditRecipe) -> Unit,
    onCommit: (EditRecipe) -> Unit
) {
    var selectedBin by remember { mutableStateOf(OklabHslBin.COBALT_BLUE) }
    val cur = recipe.hslBins[selectedBin] ?: HslBandShift()

    fun updateBin(nextShift: HslBandShift, commit: Boolean) {
        val nextMap = recipe.hslBins.toMutableMap()
        nextMap[selectedBin] = nextShift
        val next = recipe.copy(hslBins = nextMap)
        if (commit) onCommit(next) else onPreview(next)
    }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OklabHslBin.entries.forEach { bin ->
                val sel = bin == selectedBin
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (sel) Color(bin.swatchHex).copy(alpha = 0.25f) else EmberfrostColors.SurfaceElevated)
                        .border(1.dp, if (sel) Color(bin.swatchHex) else EmberfrostColors.HairlineBorder, RoundedCornerShape(14.dp))
                        .clickable { selectedBin = bin }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(Color(bin.swatchHex)))
                    Text(bin.label, color = EmberfrostColors.TextPrimary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
        CompactSliderRow("Hue ${"%+.0f°".format(cur.hueDeg)}", cur.hueDeg, -30f..30f,
            onChange = { updateBin(cur.copy(hueDeg = it), false) },
            onFinished = { updateBin(cur, true) }
        )
        CompactSliderRow("Sat ${"%+.0f%%".format(cur.saturation * 100)}", cur.saturation, -1f..1f,
            onChange = { updateBin(cur.copy(saturation = it), false) },
            onFinished = { updateBin(cur, true) }
        )
        CompactSliderRow("Lum ${"%+.0f%%".format(cur.lightness * 100)}", cur.lightness, -0.35f..0.35f,
            onChange = { updateBin(cur.copy(lightness = it), false) },
            onFinished = { updateBin(cur, true) }
        )
    }
}

@Composable
private fun UPointAndPatchMatchPanel(
    recipe: EditRecipe,
    onCommit: (EditRecipe) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("U-Points (${recipe.controlPoints.size}) · Analytical PatchMatch Heal", color = EmberfrostColors.TextPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            Text(
                text = "+ ADD POINT",
                color = Color.Black,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(EmberfrostColors.FrostCyan)
                    .clickable {
                        val cp = ControlPointRecipe(
                            id = "cp_${UUID.randomUUID().toString().take(5)}",
                            normX = 0.5f,
                            normY = 0.5f,
                            brightness = 0.12f
                        )
                        onCommit(recipe.copy(controlPoints = recipe.controlPoints + cp))
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Text(
            text = "Edge-aware OKLab similarity mask keeps sky/subject edits inside edges. PatchMatch healing uses classical 256×256 tiled exemplar synthesis (zero generative AI).",
            color = EmberfrostColors.TextMuted,
            fontSize = 9.sp
        )
        recipe.controlPoints.lastOrNull()?.let { cp ->
            CompactSliderRow("Point Bright ${"%+.2f".format(cp.brightness)}", cp.brightness, -0.4f..0.4f,
                onChange = { v ->
                    onCommit(recipe.copy(controlPoints = recipe.controlPoints.dropLast(1) + cp.copy(brightness = v)))
                },
                onFinished = {}
            )
        }
    }
}

@Composable
private fun DoubleExposureAndSoftProofPanel(
    recipe: EditRecipe,
    onPreview: (EditRecipe) -> Unit,
    onCommit: (EditRecipe) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Out-of-Gamut Soft-Proof Overlay", color = EmberfrostColors.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SoftProofTarget.entries.forEach { target ->
                val active = recipe.softProofTarget == target
                Text(
                    text = target.label,
                    color = if (active) Color.Black else EmberfrostColors.TextSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (active) EmberfrostColors.FrostCyan else EmberfrostColors.SurfaceElevated)
                        .clickable { onCommit(recipe.copy(softProofTarget = target)) }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }
        }
        Text("Linear Double-Exposure Blend Mode", color = EmberfrostColors.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            DoubleExposureBlend.entries.forEach { mode ->
                val active = recipe.doubleExposure?.blendMode == mode
                Text(
                    text = mode.label,
                    color = if (active) Color.Black else EmberfrostColors.TextSecondary,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) EmberfrostColors.EmberPrimary else EmberfrostColors.SurfaceElevated)
                        .clickable {
                            val cur = recipe.doubleExposure ?: DoubleExposureRecipe()
                            onCommit(recipe.copy(doubleExposure = cur.copy(blendMode = mode)))
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
        recipe.doubleExposure?.let { de ->
            CompactSliderRow("Blend Opacity ${(de.opacity * 100).toInt()}%", de.opacity, 0f..1f,
                onChange = { onPreview(recipe.copy(doubleExposure = de.copy(opacity = it))) },
                onFinished = { onCommit(recipe) }
            )
        }
    }
}

@Composable
private fun CompactSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = EmberfrostColors.TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(0.42f))
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = EmberfrostColors.EmberPrimary, activeTrackColor = EmberfrostColors.EmberPrimary),
            modifier = Modifier.weight(0.58f).height(26.dp)
        )
    }
}
