package com.sniperoftdm.emberfrost.field

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

data class DofCalculationResult(
    val hyperfocalMeters: Float,
    val nearFocusMeters: Float,
    val farFocusMeters: Float, // Float.POSITIVE_INFINITY when focused at or beyond hyperfocal
    val totalDofMeters: Float,
    val circleOfConfusionMm: Float
)

data class StarExposureResult(
    val rule500Seconds: Float,
    val npfRuleSeconds: Float,
    val equivalent35mmFocalMm: Float,
    val recommendedMaxSeconds: Float
)

/**
 * 100% Offline Optical Field Calculators driven by real probed Camera2 sensor geometry
 * (SENSOR_INFO_PHYSICAL_SIZE & SENSOR_INFO_PIXEL_ARRAY_SIZE).
 */
object OpticalFieldCalculators {

    /**
     * Computes Hyperfocal Distance, Near/Far Sharp Focus Limits, and Total Depth of Field.
     * Standard CoC = sensor diagonal / 1500.
     */
    fun calculateDof(
        focalLengthMm: Float,
        apertureFNumber: Float,
        subjectDistanceMeters: Float,
        sensorWidthMm: Float = 6.4f,
        sensorHeightMm: Float = 4.8f
    ): DofCalculationResult {
        val f = focalLengthMm.coerceIn(1.0f, 1200f)
        val n = apertureFNumber.coerceIn(0.7f, 64f)
        val sMm = (subjectDistanceMeters.coerceIn(0.05f, 5000f)) * 1000f
        val diagMm = sqrt(sensorWidthMm * sensorWidthMm + sensorHeightMm * sensorHeightMm).coerceAtLeast(1.0f)
        val cocMm = (diagMm / 1500f).coerceIn(0.002f, 0.05f)

        val hyperfocalMm = (f * f) / (n * cocMm) + f
        val nearMm = (hyperfocalMm * sMm) / (hyperfocalMm + (sMm - f)).coerceAtLeast(1f)
        val farDenom = hyperfocalMm - (sMm - f)
        val farMeters = if (farDenom <= 0f) Float.POSITIVE_INFINITY else ((hyperfocalMm * sMm) / farDenom) / 1000f
        val nearMeters = nearMm / 1000f
        val totalDof = if (farMeters.isInfinite()) Float.POSITIVE_INFINITY else (farMeters - nearMeters).coerceAtLeast(0f)

        return DofCalculationResult(
            hyperfocalMeters = hyperfocalMm / 1000f,
            nearFocusMeters = nearMeters,
            farFocusMeters = farMeters,
            totalDofMeters = totalDof,
            circleOfConfusionMm = cocMm
        )
    }

    /**
     * Computes Pinpoint Star Exposure ceiling using both the classic 500-Rule and the physically exact
     * NPF Rule (incorporating actual aperture, pixel pitch in micrometers, focal length, and sky declination):
     *   t_NPF = (35 * N + 30 * pixelPitchUm) / (f * cos(declination))
     */
    fun calculateStarExposure(
        focalLengthMm: Float,
        apertureFNumber: Float,
        pixelPitchMicrons: Float,
        sensorWidthMm: Float = 6.4f,
        sensorHeightMm: Float = 4.8f,
        targetDeclinationDeg: Float = 0f
    ): StarExposureResult {
        val f = focalLengthMm.coerceIn(1.0f, 600f)
        val n = apertureFNumber.coerceIn(0.7f, 22f)
        val pitch = pixelPitchMicrons.coerceIn(0.5f, 15f)
        val sensorDiag = sqrt(sensorWidthMm * sensorWidthMm + sensorHeightMm * sensorHeightMm).coerceAtLeast(1.0f)
        val fullFrameDiag = sqrt(36f * 36f + 24f * 24f)
        val cropFactor = fullFrameDiag / sensorDiag
        val eq35mm = f * cropFactor

        val rule500 = (500f / eq35mm.coerceAtLeast(1f)).coerceIn(0.5f, 60f)
        val cosDec = cos(targetDeclinationDeg.coerceIn(-80f, 80f) * (PI / 180.0)).toFloat().coerceAtLeast(0.18f)
        val npf = ((35f * n + 30f * pitch) / (f * cosDec)).coerceIn(0.5f, 60f)
        return StarExposureResult(
            rule500Seconds = rule500,
            npfRuleSeconds = npf,
            equivalent35mmFocalMm = eq35mm,
            recommendedMaxSeconds = minOf(rule500, npf)
        )
    }
}
