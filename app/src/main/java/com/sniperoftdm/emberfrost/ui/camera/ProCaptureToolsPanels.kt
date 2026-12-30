package com.sniperoftdm.emberfrost.ui.camera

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.camera.AfRackFocusPreset
import com.sniperoftdm.emberfrost.camera.BracketRecipe
import com.sniperoftdm.emberfrost.camera.DarkFrameValidationStatus
import com.sniperoftdm.emberfrost.camera.LightTrailCompositeMode
import com.sniperoftdm.emberfrost.camera.MainsFrequencyHz
import com.sniperoftdm.emberfrost.camera.MeteringMode
import com.sniperoftdm.emberfrost.camera.RackFocusEasing
import com.sniperoftdm.emberfrost.camera.ShutterAngleEvaluation
import com.sniperoftdm.emberfrost.camera.ShutterAnglePreset
import com.sniperoftdm.emberfrost.gl.AspectRatioPreset
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors

/**
 * Spot / Center-Weighted / Matrix metering segmented control with live EV badge.
 */
@Composable
fun MeteringModeSegmentedControl(
    selectedMode: MeteringMode,
    onSelectMode: (MeteringMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(EmberfrostColors.SurfaceElevated)
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(8.dp))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        MeteringMode.entries.forEach { mode ->
            val active = mode == selectedMode
            Text(
                text = mode.shortLabel,
                color = if (active) Color.Black else EmberfrostColors.TextSecondary,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (active) EmberfrostColors.FrostCyan else Color.Transparent)
                    .clickable { onSelectMode(mode) }
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }
    }
}

/**
 * Cinema Shutter-Angle selector strip with 50/60 Hz mains flicker indicator and gyro blur alert.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShutterAngleSelectorBar(
    activeAngleDeg: Float?,
    evaluation: ShutterAngleEvaluation?,
    mainsHz: MainsFrequencyHz,
    onToggleMainsHz: () -> Unit,
    onSelectAngle: (Float?) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(EmberfrostColors.SurfaceDark)
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(10.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = evaluation?.let { "ANGLE %.1f° → %s".format(it.angleDeg, it.exposureFractionLabel) }
                    ?: "SHUTTER ANGLE (OFF · TIME MODE)",
                color = EmberfrostColors.EmberPrimary,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = mainsHz.label,
                color = EmberfrostColors.FrostCyan,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(EmberfrostColors.SurfaceElevated)
                    .clickable(onClick = onToggleMainsHz)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val isOff = activeAngleDeg == null
            Text(
                text = "TIME",
                color = if (isOff) Color.Black else EmberfrostColors.TextSecondary,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isOff) EmberfrostColors.TextPrimary else EmberfrostColors.SurfaceElevated)
                    .clickable { onSelectAngle(null) }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
            ShutterAnglePreset.entries.forEach { preset ->
                val sel = activeAngleDeg != null && kotlin.math.abs(activeAngleDeg - preset.degrees) < 0.5f
                Text(
                    text = preset.label,
                    color = if (sel) Color.Black else EmberfrostColors.TextSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (sel) EmberfrostColors.EmberPrimary else EmberfrostColors.SurfaceElevated)
                        .clickable { onSelectAngle(preset.degrees) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
        evaluation?.let { ev ->
            val hint = ev.flickerHint
            val warnText = when {
                hint != null -> hint
                ev.isHandheldBlurWarning -> "Gyro blur risk: %.1f px (brace or shorten angle)".format(ev.estimatedBlurPx)
                else -> "Flicker-safe (${mainsHz.label}) · Sharp handheld"
            }
            val warnColor = if (hint != null || ev.isHandheldBlurWarning) EmberfrostColors.AmberWarn else EmberfrostColors.EmeraldOk
            Text(text = warnText, color = warnColor, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

/**
 * AF Rack-Focus A <-> B pull control bar with Hermite/Linear curve selector and progress gauge.
 */
@Composable
fun AfRackFocusPullPanel(
    preset: AfRackFocusPreset,
    currentDiopters: Float,
    pullProgress: Float?,
    onSetPointA: (Float) -> Unit,
    onSetPointB: (Float) -> Unit,
    onUpdateDuration: (Float) -> Unit,
    onToggleEasing: () -> Unit,
    onTriggerPull: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(EmberfrostColors.SurfaceDark)
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(10.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("AF RACK-FOCUS A↔B", color = EmberfrostColors.FrostCyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            Text(
                text = "${preset.easing.label} · ${"%.1f".format(preset.durationSec)}s",
                color = EmberfrostColors.TextSecondary,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(EmberfrostColors.SurfaceElevated)
                    .clickable(onClick = onToggleEasing)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SET A (%.1fD)".format(preset.pointADiopters),
                color = EmberfrostColors.TextPrimary,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(EmberfrostColors.SurfaceElevated)
                    .clickable { onSetPointA(currentDiopters) }
                    .padding(vertical = 6.dp, horizontal = 6.dp)
            )
            Text(
                text = "SET B (%.1fD)".format(preset.pointBDiopters),
                color = EmberfrostColors.TextPrimary,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(EmberfrostColors.SurfaceElevated)
                    .clickable { onSetPointB(currentDiopters) }
                    .padding(vertical = 6.dp, horizontal = 6.dp)
            )
            Text(
                text = "PULL A→B",
                color = Color.Black,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(EmberfrostColors.EmberPrimary)
                    .clickable { onTriggerPull(true) }
                    .padding(vertical = 6.dp, horizontal = 10.dp)
            )
            Text(
                text = "B→A",
                color = Color.Black,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(EmberfrostColors.FrostCyan)
                    .clickable { onTriggerPull(false) }
                    .padding(vertical = 6.dp, horizontal = 8.dp)
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Pull Time", color = EmberfrostColors.TextMuted, fontSize = 9.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(56.dp))
            Slider(
                value = preset.durationSec,
                onValueChange = onUpdateDuration,
                valueRange = 0.5f..8.0f,
                colors = SliderDefaults.colors(thumbColor = EmberfrostColors.FrostCyan, activeTrackColor = EmberfrostColors.FrostCyan),
                modifier = Modifier.weight(1f).height(24.dp)
            )
        }
        if (pullProgress != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0xFF1E293B))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(pullProgress.coerceIn(0f, 1f))
                        .height(4.dp)
                        .background(EmberfrostColors.EmberPrimary)
                )
            }
        }
    }
}

/**
 * Bipolar Green-Magenta Tint slider + WB Eyedropper + Auto Scene solar chip embedded in White Balance panel/sheet.
 */
@Composable
fun WbTintAndEyedropperBar(
    tint: Float,
    eyedropperActive: Boolean,
    onTintChange: (Float) -> Unit,
    onResetTint: () -> Unit,
    onToggleEyedropper: () -> Unit,
    autoSceneLabel: String? = null,
    onAutoSceneClick: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(EmberfrostColors.SurfaceDark)
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (autoSceneLabel != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = autoSceneLabel,
                    color = EmberfrostColors.AmberWarn,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(EmberfrostColors.AmberWarn.copy(alpha = 0.15f))
                        .border(1.dp, EmberfrostColors.AmberWarn.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .semantics { contentDescription = "$autoSceneLabel, open sun compass" }
                        .then(if (onAutoSceneClick != null) Modifier.clickable(role = Role.Button, onClick = onAutoSceneClick) else Modifier)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
                Text(
                    text = if (eyedropperActive) "Tap Gray" else "Pick WB",
                    color = if (eyedropperActive) Color.Black else EmberfrostColors.FrostCyan,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (eyedropperActive) EmberfrostColors.FrostCyan else EmberfrostColors.SurfaceElevated)
                        .semantics { contentDescription = if (eyedropperActive) "Tap neutral gray surface to sample white balance" else "Pick white balance from preview" }
                        .clickable(role = Role.Button, onClick = onToggleEyedropper)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (autoSceneLabel == null) {
                Text(
                    text = if (eyedropperActive) "TAP GRAY" else "PICK WB",
                    color = if (eyedropperActive) Color.Black else EmberfrostColors.FrostCyan,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (eyedropperActive) EmberfrostColors.FrostCyan else EmberfrostColors.SurfaceElevated)
                        .clickable(onClick = onToggleEyedropper)
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                )
            }
            Text(
                text = "G",
                color = Color(0xFF22C55E),
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            Slider(
                value = tint,
                onValueChange = onTintChange,
                valueRange = -1.0f..1.0f,
                colors = SliderDefaults.colors(
                    thumbColor = if (tint >= 0f) Color(0xFFEC4899) else Color(0xFF22C55E),
                    activeTrackColor = Color(0xFFEC4899)
                ),
                modifier = Modifier.weight(1f).height(24.dp)
            )
            Text(
                text = "M %+.2f".format(tint),
                color = Color(0xFFEC4899),
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.clickable(onClick = onResetTint)
            )
        }
    }
}

/**
 * Custom aspect-ratio preset bar + Bracket Metadata Inspector + Long-Exposure / Dark-Frame status strip.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AspectRatioAndBracketStrip(
    selectedAspect: AspectRatioPreset,
    onSelectAspect: (AspectRatioPreset) -> Unit,
    bracketRecipe: BracketRecipe?,
    darkFrameStatus: DarkFrameValidationStatus?,
    lightTrailMode: LightTrailCompositeMode?,
    onToggleLightTrailMode: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            AspectRatioPreset.entries.forEach { ar ->
                val active = ar == selectedAspect
                Text(
                    text = ar.label,
                    color = if (active) Color.Black else EmberfrostColors.TextSecondary,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) EmberfrostColors.EmberPrimary else EmberfrostColors.SurfaceElevated)
                        .clickable { onSelectAspect(ar) }
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
            Text(
                text = lightTrailMode?.label ?: "Trails: Off",
                color = if (lightTrailMode != null) Color.Black else EmberfrostColors.FrostCyan,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (lightTrailMode != null) EmberfrostColors.FrostCyan else EmberfrostColors.SurfaceElevated)
                    .clickable(onClick = onToggleLightTrailMode)
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            )
        }
        if (bracketRecipe != null || darkFrameStatus != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                bracketRecipe?.let { r ->
                    Text(
                        text = "BRACKET: Short %.1f EV · Mid 0.0 · Long %+.1f EV".format(r.evShort, r.evLong),
                        color = EmberfrostColors.TextMuted,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                darkFrameStatus?.let { st ->
                    val ok = st == DarkFrameValidationStatus.MATCHED
                    Text(
                        text = if (ok) "DF OK" else "DF SKIP",
                        color = if (ok) EmberfrostColors.EmeraldOk else EmberfrostColors.AmberWarn,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
