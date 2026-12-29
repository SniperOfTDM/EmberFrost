package com.sniperoftdm.emberfrost.ui.astro

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.field.LunarAndMilkyWayCalculator
import com.sniperoftdm.emberfrost.field.OpticalFieldCalculators
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import java.time.Instant

/**
 * 100% Offline Optical & Night-Sky Field Calculators Card embedded inside AstroSunCompassScreen:
 *   - Meeus Lunar Phase, Illumination % & Galactic Core (Milky Way) Visibility
 *   - Depth-of-Field & Hyperfocal Distance Calculator
 *   - NPF-Rule & 500-Rule Pinpoint Star Exposure Calculator
 */
@Composable
fun OfflineOpticalAndNightCalculatorsCard(
    utcInstant: Instant,
    latitudeDeg: Double,
    longitudeDeg: Double,
    focalLengthMm: Float = 6.4f,
    apertureFNumber: Float = 1.6f,
    sensorWidthMm: Float = 8.0f,
    sensorHeightMm: Float = 6.0f,
    pixelPitchMicrons: Float = 1.6f
) {
    val moon = remember(utcInstant, latitudeDeg, longitudeDeg) {
        LunarAndMilkyWayCalculator.calculateMoon(utcInstant, latitudeDeg, longitudeDeg)
    }
    val milkyWay = remember(utcInstant, latitudeDeg, longitudeDeg) {
        LunarAndMilkyWayCalculator.calculateGalacticCore(utcInstant, latitudeDeg, longitudeDeg)
    }
    var subjectDistM by remember { mutableFloatStateOf(3.0f) }
    val dof = remember(subjectDistM, focalLengthMm, apertureFNumber) {
        OpticalFieldCalculators.calculateDof(focalLengthMm, apertureFNumber, subjectDistM, sensorWidthMm, sensorHeightMm)
    }
    val star = remember(focalLengthMm, apertureFNumber, pixelPitchMicrons) {
        OpticalFieldCalculators.calculateStarExposure(focalLengthMm, apertureFNumber, pixelPitchMicrons, sensorWidthMm, sensorHeightMm)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(EmberfrostColors.SurfaceDark)
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Offline Lunar, Milky Way & Optical Field Calculators", color = EmberfrostColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("MOON · ${moon.phaseName.uppercase()}", color = EmberfrostColors.FrostCyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                Text(
                    text = "Illum ${"%.0f".format(moon.illuminationPct)}% · Az ${"%.0f°".format(moon.azimuthDeg)} · El ${"%+.1f°".format(moon.elevationDeg)}",
                    color = EmberfrostColors.TextSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("GALACTIC CORE", color = EmberfrostColors.EmberPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                Text(
                    text = if (milkyWay.isPrimeDarkWindow) "PRIME DARK" else if (milkyWay.isAboveHorizon) "EL ${"%+.0f°".format(milkyWay.elevationDeg)}" else "BELOW HORIZON",
                    color = if (milkyWay.isPrimeDarkWindow) EmberfrostColors.EmeraldOk else EmberfrostColors.TextMuted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("DOF Subject: ${"%.1f".format(subjectDistM)} m", color = EmberfrostColors.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                Text("Hyperfocal: ${"%.2f".format(dof.hyperfocalMeters)} m", color = EmberfrostColors.FrostCyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            }
            Slider(
                value = subjectDistM,
                onValueChange = { subjectDistM = it },
                valueRange = 0.2f..25f,
                colors = SliderDefaults.colors(thumbColor = EmberfrostColors.FrostCyan, activeTrackColor = EmberfrostColors.FrostCyan),
                modifier = Modifier.height(26.dp)
            )
            val farStr = if (dof.farFocusMeters.isInfinite()) "∞" else "${"%.2f".format(dof.farFocusMeters)} m"
            Text(
                text = "Sharp Zone: ${"%.2f".format(dof.nearFocusMeters)} m → $farStr · CoC ${"%.4f".format(dof.circleOfConfusionMm)} mm",
                color = EmberfrostColors.TextMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        Text(
            text = "Star Max Shutter (Pinpoint): NPF ${"%.1f".format(star.npfRuleSeconds)}s · 500-Rule ${"%.1f".format(star.rule500Seconds)}s (Use ≤ ${"%.1f".format(star.recommendedMaxSeconds)}s)",
            color = EmberfrostColors.AmberWarn,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold
        )
    }
}
