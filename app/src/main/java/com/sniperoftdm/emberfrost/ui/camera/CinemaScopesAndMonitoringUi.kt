package com.sniperoftdm.emberfrost.ui.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.camera.FocusQualityReading
import com.sniperoftdm.emberfrost.gl.CinemaScopeAnalyzer
import com.sniperoftdm.emberfrost.gl.CinemaScopeSnapshot
import com.sniperoftdm.emberfrost.gl.ExposurePeakingConfig
import com.sniperoftdm.emberfrost.gl.FalseColorPalette
import com.sniperoftdm.emberfrost.gl.FocusPeakingColor
import com.sniperoftdm.emberfrost.gl.FocusPeakingTriggerMode
import com.sniperoftdm.emberfrost.gl.PreviewMonitorState
import com.sniperoftdm.emberfrost.gl.WaveformDisplayMode
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors

/**
 * Compact 64-column Luma Waveform / RGB Parade HUD monitor with IRE graticule and clip alarm.
 */
@Composable
fun CompactWaveformMonitorPanel(
    snapshot: CinemaScopeSnapshot,
    mode: WaveformDisplayMode,
    onToggleMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipAlarm = snapshot.peakIreFraction > 0.015f
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xCC06080D))
            .border(1.dp, if (clipAlarm) EmberfrostColors.CrimsonClip else EmberfrostColors.HairlineBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onToggleMode)
            .padding(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "WFM · ${mode.label}",
                color = EmberfrostColors.FrostCyan,
                fontSize = 8.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (clipAlarm) "CLIP ${(snapshot.peakIreFraction * 100).toInt()}%" else "0–100 IRE",
                color = if (clipAlarm) EmberfrostColors.CrimsonClip else EmberfrostColors.TextMuted,
                fontSize = 8.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        Canvas(modifier = Modifier.fillMaxWidth().height(54.dp)) {
            val w = size.width
            val h = size.height
            // 25 / 50 / 75 IRE reference lines
            listOf(0.25f, 0.50f, 0.75f).forEach { frac ->
                val y = h * (1f - frac)
                drawLine(Color(0x3394A3B8), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
            }
            val cols = snapshot.waveformCols
            val rows = snapshot.waveformRows
            val cellW = (w / cols.toFloat()).coerceAtLeast(1f)
            val cellH = (h / rows.toFloat()).coerceAtLeast(1f)

            val rP = snapshot.redParade
            val gP = snapshot.greenParade
            val bP = snapshot.blueParade
            if (mode == WaveformDisplayMode.RGB_PARADE && rP != null && gP != null && bP != null) {
                val thirdW = w / 3f
                val subColW = (thirdW / cols.toFloat()).coerceAtLeast(1f)
                listOf(
                    Triple(rP, 0f, Color(0xFFEF4444)),
                    Triple(gP, thirdW, Color(0xFF22C55E)),
                    Triple(bP, thirdW * 2f, Color(0xFF38BDF8))
                ).forEach { (grid, xOff, col) ->
                    for (c in 0 until cols step 2) {
                        for (r in 0 until rows) {
                            val d = grid[c * rows + r]
                            if (d > 0.12f) {
                                val y = h - (r + 1) * cellH
                                drawRect(col.copy(alpha = (d * 0.85f).coerceIn(0.15f, 0.95f)), Offset(xOff + c * subColW, y), Size(subColW * 2f, cellH))
                            }
                        }
                    }
                }
            } else {
                for (c in 0 until cols) {
                    for (r in 0 until rows) {
                        val d = snapshot.lumaWaveform[c * rows + r]
                        if (d > 0.10f) {
                            val y = h - (r + 1) * cellH
                            val tint = when {
                                r >= rows - 2 -> EmberfrostColors.CrimsonClip
                                r <= 1 -> EmberfrostColors.FrostCyan
                                else -> Color(0xFFE2E8F0)
                            }
                            drawRect(tint.copy(alpha = (d * 0.9f).coerceIn(0.18f, 0.95f)), Offset(c * cellW, y), Size(cellW, cellH))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact Circular Rec.709 Vectorscope with authentic 123° Skin-Tone I-Line and 6 broadcast target boxes.
 */
@Composable
fun CompactVectorscopePanel(
    snapshot: CinemaScopeSnapshot,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xCC06080D))
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(10.dp))
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "VEC · 123° I-LINE",
            color = EmberfrostColors.EmberPrimary,
            fontSize = 8.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(3.dp))
        Canvas(modifier = Modifier.size(54.dp)) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val rad = minOf(cx, cy) - 2f

            // Outer & 50% graticule circles + crosshairs
            drawCircle(Color(0x5594A3B8), radius = rad, center = Offset(cx, cy), style = Stroke(1f))
            drawCircle(Color(0x3394A3B8), radius = rad * 0.5f, center = Offset(cx, cy), style = Stroke(1f))
            drawLine(Color(0x3394A3B8), Offset(cx - rad, cy), Offset(cx + rad, cy), strokeWidth = 1f)
            drawLine(Color(0x3394A3B8), Offset(cx, cy - rad), Offset(cx, cy + rad), strokeWidth = 1f)

            // 123-degree Skin-Tone I-Line
            val (ix, iy) = CinemaScopeAnalyzer.skinToneILineVector()
            drawLine(
                color = EmberfrostColors.EmberPrimary.copy(alpha = 0.85f),
                start = Offset(cx, cy),
                end = Offset(cx + ix * rad, cy + iy * rad),
                strokeWidth = 1.6f
            )

            // Broadcast target boxes (R, Mg, B, Cy, G, Yl)
            CinemaScopeSnapshot.BROADCAST_TARGETS.forEach { (_, cb, cr) ->
                val tx = cx + cb * 1.65f * rad
                val ty = cy - cr * 1.65f * rad
                drawRect(Color(0x88CBD5E1), Offset(tx - 2f, ty - 2f), Size(4f, 4f), style = Stroke(1f))
            }

            // Chroma scatter points
            val dim = snapshot.vectorscopeSize
            val grid = snapshot.vectorscopeGrid
            for (vy in 0 until dim step 2) {
                for (vx in 0 until dim step 2) {
                    val v = grid[vy * dim + vx]
                    if (v > 0.14f) {
                        val nx = (vx / (dim - 1f)) * 2f - 1f
                        val ny = (vy / (dim - 1f)) * 2f - 1f
                        if (nx * nx + ny * ny <= 1.0f) {
                            drawCircle(
                                color = EmberfrostColors.FrostCyan.copy(alpha = (v * 0.9f).coerceIn(0.25f, 1f)),
                                radius = 1.6f,
                                center = Offset(cx + nx * rad, cy + ny * rad)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Live Focus-Quality / Contrast-AF sharpness bar graph peaking green at critical optical focus.
 */
@Composable
fun FocusQualityBarGraph(
    reading: FocusQualityReading,
    modifier: Modifier = Modifier
) {
    val barColor = if (reading.isAtPeakFocus) EmberfrostColors.EmeraldOk else EmberfrostColors.FrostCyan
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xCC06080D))
            .border(1.dp, if (reading.isAtPeakFocus) EmberfrostColors.EmeraldOk else EmberfrostColors.HairlineBorder, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = if (reading.isAtPeakFocus) "FOCUS PEAK" else "AF CONTRAST",
            color = barColor,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFF1E293B))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(reading.normalizedScore01.coerceIn(0.03f, 1f))
                    .height(6.dp)
                    .background(barColor, RoundedCornerShape(3.dp))
            )
        }
        Text(
            text = "${(reading.normalizedScore01 * 100).toInt()}%",
            color = EmberfrostColors.TextPrimary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}

/**
 * Combined 5-color Focus Peaking Trigger Sheet + Exposure Peaking + Editable False-Color Palette Sheet.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonitoringStudioSheet(
    monitorState: PreviewMonitorState,
    onUpdateState: (PreviewMonitorState) -> Unit,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(EmberfrostColors.SurfaceDark)
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Cinema Monitors & False-Color Presets", color = EmberfrostColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "DONE",
                color = EmberfrostColors.EmberPrimary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(onClick = onDismiss).padding(4.dp)
            )
        }

        // 5-Color Focus Peaking + Trigger Mode + Intensity (FlowRow prevents horizontal clipping)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("PEAKING", color = EmberfrostColors.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            FocusPeakingColor.entries.forEach { col ->
                val selected = monitorState.focusPeakingColor == col
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color(col.argbHex))
                        .border(if (selected) 2.5.dp else 1.dp, if (selected) Color.White else EmberfrostColors.HairlineBorder, CircleShape)
                        .clickable { onUpdateState(monitorState.copy(focusPeakingEnabled = true, focusPeakingColor = col)) }
                )
            }
            FocusPeakingTriggerMode.entries.forEach { trig ->
                val active = monitorState.focusPeakingTriggerMode == trig
                Text(
                    text = if (trig == FocusPeakingTriggerMode.ALWAYS) "Always" else "MF Drag",
                    color = if (active) EmberfrostColors.FrostCyan else EmberfrostColors.TextMuted,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) EmberfrostColors.FrostCyan.copy(alpha = 0.2f) else EmberfrostColors.SurfaceElevated)
                        .clickable { onUpdateState(monitorState.copy(focusPeakingTriggerMode = trig)) }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Peak Gain ${(monitorState.focusPeakingIntensity * 100).toInt()}%", color = EmberfrostColors.TextMuted, fontSize = 9.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(96.dp))
            Slider(
                value = monitorState.focusPeakingIntensity,
                onValueChange = { onUpdateState(monitorState.copy(focusPeakingIntensity = it)) },
                valueRange = 0.25f..1.0f,
                colors = SliderDefaults.colors(thumbColor = EmberfrostColors.EmberPrimary, activeTrackColor = EmberfrostColors.EmberPrimary),
                modifier = Modifier.weight(1f).height(26.dp)
            )
        }

        // Dedicated Exposure Peaking (distinct from Zebra)
        val ep = monitorState.exposurePeaking
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Exposure Peaking (${(ep.thresholdIre * 100).toInt()}% IRE)", color = EmberfrostColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text("Solid highlight clip paint + crushed shadow guard", color = EmberfrostColors.TextMuted, fontSize = 9.sp)
            }
            Switch(
                checked = ep.enabled,
                onCheckedChange = { onUpdateState(monitorState.copy(exposurePeaking = ep.copy(enabled = it))) }
            )
        }
        if (ep.enabled) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Clip IRE", color = EmberfrostColors.TextMuted, fontSize = 9.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(64.dp))
                Slider(
                    value = ep.thresholdIre,
                    onValueChange = { onUpdateState(monitorState.copy(exposurePeaking = ep.copy(thresholdIre = it))) },
                    valueRange = 0.80f..0.99f,
                    colors = SliderDefaults.colors(thumbColor = EmberfrostColors.CrimsonClip, activeTrackColor = EmberfrostColors.CrimsonClip),
                    modifier = Modifier.weight(1f).height(26.dp)
                )
            }
        }

        // Editable 11-Zone False-Color IRE Palette Selector + Zone Swatch Strip
        Text("False-Color IRE Palette (${monitorState.falseColorPalette.name})", color = EmberfrostColors.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FalseColorPalette.BUILT_IN_PRESETS.forEach { preset ->
                val active = monitorState.falseColorPalette.id == preset.id
                Text(
                    text = preset.name,
                    color = if (active) EmberfrostColors.EmberPrimary else EmberfrostColors.TextSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (active) EmberfrostColors.EmberPrimary.copy(alpha = 0.2f) else EmberfrostColors.SurfaceElevated)
                        .border(1.dp, if (active) EmberfrostColors.EmberPrimary else EmberfrostColors.HairlineBorder, RoundedCornerShape(7.dp))
                        .clickable { onUpdateState(monitorState.copy(falseColorEnabled = true, falseColorPalette = preset)) }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            monitorState.falseColorPalette.zones.reversed().forEach { zone ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(zone.argbHex))
                )
            }
        }
    }
}
