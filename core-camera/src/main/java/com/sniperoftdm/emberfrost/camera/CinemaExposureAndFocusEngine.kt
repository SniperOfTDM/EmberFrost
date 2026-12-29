package com.sniperoftdm.emberfrost.camera

import android.graphics.Rect
import android.hardware.camera2.params.MeteringRectangle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// ---------------------------------------------------------------------------
// 1. Cinema Shutter-Angle + Mains Flicker-Safe + Handheld Gyro Blur Guard
// ---------------------------------------------------------------------------

enum class MainsFrequencyHz(val hz: Int, val label: String) {
    HZ_50(50, "50 Hz"),
    HZ_60(60, "60 Hz")
}

enum class ShutterAnglePreset(val degrees: Float, val label: String) {
    DEG_45(45f, "45°"),
    DEG_90(90f, "90°"),
    DEG_144(144f, "144°"),
    DEG_172_8(172.8f, "172.8°"),
    DEG_180(180f, "180°"),
    DEG_270(270f, "270°"),
    DEG_360(360f, "360°")
}

data class ShutterAngleEvaluation(
    val angleDeg: Float,
    val fps: Float,
    val exposureTimeNs: Long,
    val exposureFractionLabel: String,
    val isFlickerSafe: Boolean,
    val flickerHint: String?,
    val estimatedBlurPx: Float,
    val isHandheldBlurWarning: Boolean
)

object ShutterAngleController {

    /**
     * Maps cinema shutter angle (degrees) and frame rate to physical exposure time:
     *   t_exp = angleDeg / (360.0 * fps)
     * Evaluates indoor AC mains flicker alignment (integer half-cycles of 2 * mainsHz)
     * and handheld angular gyro blur (blur_px = focalPx * omegaRms * t_exp).
     */
    fun evaluate(
        angleDeg: Float,
        fps: Float = 24.0f,
        mainsHz: MainsFrequencyHz = MainsFrequencyHz.HZ_50,
        focalLengthPx: Float = 3000f,
        omegaRmsRadSec: Double = 0.0,
        minExposureNs: Long = 100_000L,
        maxExposureNs: Long = 30_000_000_000L,
        blurWarnPx: Float = 1.5f
    ): ShutterAngleEvaluation {
        val safeFps = fps.coerceIn(1f, 240f)
        val safeAngle = angleDeg.coerceIn(5f, 360f)
        val rawSec = safeAngle.toDouble() / (360.0 * safeFps.toDouble())
        val expNs = (rawSec * 1_000_000_000.0).roundToLong().coerceIn(minExposureNs, maxExposureNs)
        val clampedSec = expNs / 1_000_000_000.0

        // Indoor LED/fluorescent flicker period is 1 / (2 * mainsHz): 1/100s (50Hz) or 1/120s (60Hz)
        val halfCycleHz = mainsHz.hz * 2.0
        val cycles = clampedSec * halfCycleHz
        val nearestInt = max(1.0, cycles.roundToInt().toDouble())
        val relErr = abs(cycles - nearestInt) / nearestInt
        // Safe if exposure is >= 1/25s (averages many cycles) or within 3.5% of an integer half-cycle
        val flickerSafe = clampedSec >= 0.04 || relErr <= 0.035
        val flickerHint = if (!flickerSafe) {
            val recommendedAngle = ((nearestInt / halfCycleHz) * 360.0 * safeFps).coerceIn(5.0, 360.0)
            "Flicker risk (${mainsHz.label}): try %.1f° (1/%ds)".format(
                recommendedAngle,
                (halfCycleHz / nearestInt).roundToInt().coerceAtLeast(1)
            )
        } else null

        val blurPx = (focalLengthPx * omegaRmsRadSec * clampedSec).toFloat().coerceAtLeast(0f)
        val label = if (clampedSec >= 0.5) {
            "%.1fs".format(clampedSec)
        } else {
            "1/${(1.0 / clampedSec.coerceAtLeast(1e-6)).roundToInt()}s"
        }

        return ShutterAngleEvaluation(
            angleDeg = safeAngle,
            fps = safeFps,
            exposureTimeNs = expNs,
            exposureFractionLabel = label,
            isFlickerSafe = flickerSafe,
            flickerHint = flickerHint,
            estimatedBlurPx = blurPx,
            isHandheldBlurWarning = blurPx > blurWarnPx
        )
    }

    fun exposureToShutterAngle(exposureTimeNs: Long, fps: Float): Float {
        val sec = exposureTimeNs / 1_000_000_000.0
        return (sec * fps.coerceAtLeast(1f) * 360.0).toFloat().coerceIn(1f, 360f)
    }
}

// ---------------------------------------------------------------------------
// 2. Metering Mode Selector (Spot / Center-Weighted / Matrix -> CONTROL_AE_REGIONS)
// ---------------------------------------------------------------------------

enum class MeteringMode(val shortLabel: String, val displayName: String) {
    MATRIX("MTRX", "Matrix"),
    CENTER_WEIGHTED("CNTR", "Center"),
    SPOT("SPOT", "Spot")
}

data class NormalizedMeteringRegion(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val weight: Int
)

object MeteringRegionBuilder {

    /**
     * Pure JVM-testable normalized metering region layout for Spot, Center-Weighted, and Matrix modes.
     */
    fun buildNormalizedRegions(
        mode: MeteringMode,
        tapNormX: Float? = null,
        tapNormY: Float? = null
    ): List<NormalizedMeteringRegion> {
        val cx = (tapNormX ?: 0.5f).coerceIn(0.08f, 0.92f)
        val cy = (tapNormY ?: 0.5f).coerceIn(0.08f, 0.92f)
        return when (mode) {
            MeteringMode.SPOT -> {
                val half = 0.055f
                listOf(
                    NormalizedMeteringRegion(
                        left = (cx - half).coerceIn(0f, 1f),
                        top = (cy - half).coerceIn(0f, 1f),
                        right = (cx + half).coerceIn(0f, 1f),
                        bottom = (cy + half).coerceIn(0f, 1f),
                        weight = MeteringRectangle.METERING_WEIGHT_MAX
                    )
                )
            }
            MeteringMode.CENTER_WEIGHTED -> {
                listOf(
                    NormalizedMeteringRegion(0.25f, 0.25f, 0.75f, 0.75f, 750),
                    NormalizedMeteringRegion(0.05f, 0.05f, 0.95f, 0.95f, 250)
                )
            }
            MeteringMode.MATRIX -> {
                if (tapNormX != null && tapNormY != null) {
                    val half = 0.14f
                    listOf(
                        NormalizedMeteringRegion(
                            left = (cx - half).coerceIn(0f, 1f),
                            top = (cy - half).coerceIn(0f, 1f),
                            right = (cx + half).coerceIn(0f, 1f),
                            bottom = (cy + half).coerceIn(0f, 1f),
                            weight = 600
                        ),
                        NormalizedMeteringRegion(0.0f, 0.0f, 1.0f, 1.0f, 400)
                    )
                } else {
                    listOf(NormalizedMeteringRegion(0.0f, 0.0f, 1.0f, 1.0f, 1000))
                }
            }
        }
    }

    fun toCamera2MeteringRectangles(
        activeArray: Rect,
        mode: MeteringMode,
        tapNormX: Float? = null,
        tapNormY: Float? = null
    ): Array<MeteringRectangle> {
        val w = activeArray.width().coerceAtLeast(1)
        val h = activeArray.height().coerceAtLeast(1)
        return buildNormalizedRegions(mode, tapNormX, tapNormY).map { nr ->
            val l = (activeArray.left + nr.left * w).roundToInt().coerceIn(activeArray.left, activeArray.right - 2)
            val t = (activeArray.top + nr.top * h).roundToInt().coerceIn(activeArray.top, activeArray.bottom - 2)
            val r = (activeArray.left + nr.right * w).roundToInt().coerceIn(l + 1, activeArray.right)
            val b = (activeArray.top + nr.bottom * h).roundToInt().coerceIn(t + 1, activeArray.bottom)
            MeteringRectangle(Rect(l, t, r, b), nr.weight.coerceIn(1, MeteringRectangle.METERING_WEIGHT_MAX))
        }.toTypedArray()
    }
}

// ---------------------------------------------------------------------------
// 3. AF Rack-Focus A <-> B Pull Controller (Linear & Smooth Hermite S-Curve)
// ---------------------------------------------------------------------------

enum class RackFocusEasing(val label: String) {
    LINEAR("Linear"),
    SMOOTH_HERMITE("Smooth S")
}

data class AfRackFocusPreset(
    val pointADiopters: Float = 0.0f,
    val pointBDiopters: Float = 3.5f,
    val durationSec: Float = 2.0f,
    val easing: RackFocusEasing = RackFocusEasing.SMOOTH_HERMITE
)

data class RackFocusSample(
    val diopters: Float,
    val normalizedProgress: Float,
    val completed: Boolean
)

object AfRackFocusController {

    fun samplePull(
        preset: AfRackFocusPreset,
        elapsedSec: Float,
        forwardAToB: Boolean = true,
        maxLensDiopters: Float = 10.0f
    ): RackFocusSample {
        val dur = preset.durationSec.coerceIn(0.25f, 10.0f)
        val rawT = (elapsedSec / dur).coerceIn(0f, 1f)
        val eased = when (preset.easing) {
            RackFocusEasing.LINEAR -> rawT
            RackFocusEasing.SMOOTH_HERMITE -> rawT * rawT * (3f - 2f * rawT)
        }
        val start = if (forwardAToB) preset.pointADiopters else preset.pointBDiopters
        val end = if (forwardAToB) preset.pointBDiopters else preset.pointADiopters
        val d = (start + (end - start) * eased).coerceIn(0f, maxLensDiopters.coerceAtLeast(0.1f))
        return RackFocusSample(
            diopters = d,
            normalizedProgress = rawT,
            completed = rawT >= 1.0f
        )
    }

    /** Generates focus-pull bracket diopters (A, Mid, B) for stills burst capture. */
    fun buildBurstDiopters(preset: AfRackFocusPreset, count: Int = 3, maxLensDiopters: Float = 10f): List<Float> {
        val n = count.coerceIn(2, 7)
        return (0 until n).map { i ->
            val t = i.toFloat() / (n - 1).toFloat()
            (preset.pointADiopters + (preset.pointBDiopters - preset.pointADiopters) * t)
                .coerceIn(0f, maxLensDiopters.coerceAtLeast(0.1f))
        }
    }
}

// ---------------------------------------------------------------------------
// 4. Long Exposure Ceiling, Dark-Frame Match Gate & Analytical Light-Trail Bulb
// ---------------------------------------------------------------------------

enum class DarkFrameValidationStatus(val message: String) {
    MATCHED("Dark frame matched (ISO, shutter & temp verified)"),
    ISO_MISMATCH("Dark frame skipped: ISO mismatch"),
    EXPOSURE_MISMATCH("Dark frame skipped: exposure time mismatch (> 1 frame)"),
    TEMPERATURE_MISMATCH("Dark frame skipped: sensor temp drifted >= 3.0°C")
}

data class DarkFrameCaptureMeta(
    val iso: Int,
    val exposureTimeNs: Long,
    val temperatureC: Float
)

enum class LightTrailCompositeMode(val label: String) {
    MAX_BRIGHTEN("Light Trails (Max)"),
    LINEAR_MEAN("Smooth Motion (Mean)")
}

object LongExposureEngine {

    /**
     * Strictly caps requested long exposure duration to the device's probed hardware ceiling
     * (SENSOR_INFO_EXPOSURE_TIME_RANGE.upper and SENSOR_INFO_MAX_FRAME_DURATION, max 60 s).
     */
    fun clampRequestedLongExposureNs(
        requestedSec: Float,
        hardwareExposureMaxNs: Long,
        hardwareMaxFrameDurationNs: Long
    ): Long {
        val hwCap = minOf(60_000_000_000L, hardwareExposureMaxNs, hardwareMaxFrameDurationNs)
            .coerceAtLeast(100_000_000L)
        val reqNs = (requestedSec.coerceIn(0.5f, 60f) * 1_000_000_000.0).roundToLong()
        return reqNs.coerceAtMost(hwCap)
    }

    /**
     * Enforces strict dark-frame calibration matching:
     *   - Exact ISO match
     *   - Exposure time within +/- 1 frame (default 33.3 ms)
     *   - Temperature delta strictly < 3.0°C
     */
    fun validateDarkFrameMatch(
        light: DarkFrameCaptureMeta,
        dark: DarkFrameCaptureMeta,
        exposureToleranceNs: Long = 33_333_333L,
        maxTempDeltaC: Float = 3.0f
    ): DarkFrameValidationStatus {
        if (light.iso <= 0 || light.iso != dark.iso) {
            return DarkFrameValidationStatus.ISO_MISMATCH
        }
        if (abs(light.exposureTimeNs - dark.exposureTimeNs) > exposureToleranceNs) {
            return DarkFrameValidationStatus.EXPOSURE_MISMATCH
        }
        val deltaT = abs(light.temperatureC - dark.temperatureC)
        if (deltaT.isNaN() || deltaT >= maxTempDeltaC) {
            return DarkFrameValidationStatus.TEMPERATURE_MISMATCH
        }
        return DarkFrameValidationStatus.MATCHED
    }
}

/**
 * Analytical real-time linear-light composite bulb accumulator for Light Trails (per-pixel Max)
 * or Silky Motion Blur (running linear Mean). 100% deterministic, zero generative fill.
 */
class LightTrailCompositeAccumulator(
    val width: Int,
    val height: Int,
    val mode: LightTrailCompositeMode = LightTrailCompositeMode.MAX_BRIGHTEN
) {
    private val accumRgb = FloatArray(width * height * 3)
    var frameCount: Int = 0
        private set

    fun pushLinearFrame(linearRgb: FloatArray) {
        require(linearRgb.size == accumRgb.size) {
            "Expected ${accumRgb.size} floats, got ${linearRgb.size}"
        }
        if (frameCount == 0) {
            System.arraycopy(linearRgb, 0, accumRgb, 0, accumRgb.size)
            frameCount = 1
            return
        }
        when (mode) {
            LightTrailCompositeMode.MAX_BRIGHTEN -> {
                for (i in accumRgb.indices) {
                    if (linearRgb[i] > accumRgb[i]) {
                        accumRgb[i] = linearRgb[i]
                    }
                }
            }
            LightTrailCompositeMode.LINEAR_MEAN -> {
                for (i in accumRgb.indices) {
                    accumRgb[i] += linearRgb[i]
                }
            }
        }
        frameCount++
    }

    fun snapshotLinearRgb(): FloatArray {
        val out = FloatArray(accumRgb.size)
        if (frameCount <= 0) return out
        if (mode == LightTrailCompositeMode.LINEAR_MEAN) {
            val inv = 1.0f / frameCount.toFloat()
            for (i in out.indices) out[i] = accumRgb[i] * inv
        } else {
            System.arraycopy(accumRgb, 0, out, 0, out.size)
        }
        return out
    }

    fun reset() {
        accumRgb.fill(0f)
        frameCount = 0
    }
}

// ---------------------------------------------------------------------------
// 5. Planckian Kelvin + Green-Magenta Duv Tint -> Camera2 Gains & Eyedropper
// ---------------------------------------------------------------------------

data class WhiteBalanceSolution(
    val kelvin: Int,
    val duvTint: Float, // -1.0 (green) .. +1.0 (magenta)
    val rggbGains: FloatArray
)

object PlanckianWhiteBalanceSolver {

    // Standard sRGB XYZ -> linear RGB matrix fallback when COLOR_CORRECTION_TRANSFORM is absent
    private val XYZ_TO_SRGB = floatArrayOf(
        3.2404542f, -1.5371385f, -0.4985314f,
        -0.9692660f, 1.8760108f, 0.0415560f,
        0.0556434f, -0.2040259f, 1.0572252f
    )

    /**
     * Converts CCT Kelvin (2000K..10000K) + Green-Magenta tint (-1..+1 -> duv in [-0.025, +0.025])
     * to CIE 1931 XYZ (Y = 1.0) using the Kang/Kim Planckian locus cubic approximation.
     */
    fun kelvinDuvToXyz(kelvin: Float, duvTint: Float = 0.0f): FloatArray {
        val t = kelvin.coerceIn(2000f, 10000f).toDouble()
        val xc = if (t <= 4000.0) {
            -0.2661239e9 / (t * t * t) - 0.2343589e6 / (t * t) + 0.8776956e3 / t + 0.179910
        } else {
            -3.0258469e9 / (t * t * t) + 2.1070379e6 / (t * t) + 0.2226347e3 / t + 0.240390
        }
        val yc = when {
            t <= 2222.0 -> -1.1063814 * xc.pow(3) - 1.34811020 * xc.pow(2) + 2.18555832 * xc - 0.20219683
            t <= 4000.0 -> -0.9549476 * xc.pow(3) - 1.37418593 * xc.pow(2) + 2.09137015 * xc - 0.16748867
            else -> 3.0817580 * xc.pow(3) - 5.87338670 * xc.pow(2) + 3.75112997 * xc - 0.37001483
        }

        // Apply green-magenta shift perpendicular to Planckian locus in CIE (x, y)
        // Positive tint = magenta (reduce green / shift y slightly down); negative = green (shift y up)
        val dy = -duvTint.coerceIn(-1f, 1f).toDouble() * 0.028
        val x = xc.coerceIn(0.15, 0.65)
        val y = (yc + dy).coerceIn(0.15, 0.65)
        val z = (1.0 - x - y).coerceAtLeast(0.01)
        return floatArrayOf((x / y).toFloat(), 1.0f, (z / y).toFloat())
    }

    /**
     * Converts Planckian (Kelvin, duvTint) -> CIE XYZ -> Camera RGB via COLOR_CORRECTION_TRANSFORM
     * (or sRGB fallback) and returns normalized Camera2 [R, G_even, G_odd, B] gains referenced to D65.
     */
    fun kelvinDuvToCameraRggbGains(
        kelvin: Float,
        duvTint: Float = 0.0f,
        colorCorrectionTransform3x3: FloatArray? = null
    ): FloatArray {
        val m = if (colorCorrectionTransform3x3 != null && colorCorrectionTransform3x3.size == 9) {
            colorCorrectionTransform3x3
        } else XYZ_TO_SRGB

        fun xyzToCamRgb(xyz: FloatArray): FloatArray {
            val r = (m[0] * xyz[0] + m[1] * xyz[1] + m[2] * xyz[2]).coerceAtLeast(1e-4f)
            val g = (m[3] * xyz[0] + m[4] * xyz[1] + m[5] * xyz[2]).coerceAtLeast(1e-4f)
            val b = (m[6] * xyz[0] + m[7] * xyz[1] + m[8] * xyz[2]).coerceAtLeast(1e-4f)
            return floatArrayOf(r, g, b)
        }

        val d65Rgb = xyzToCamRgb(kelvinDuvToXyz(6500f, 0f))
        val targetRgb = xyzToCamRgb(kelvinDuvToXyz(kelvin, duvTint))

        // White balance gain neutralizes the illuminant ratio relative to D65
        val rGain = ((d65Rgb[0] / targetRgb[0]) / (d65Rgb[1] / targetRgb[1])).coerceIn(0.45f, 4.5f)
        val bGain = ((d65Rgb[2] / targetRgb[2]) / (d65Rgb[1] / targetRgb[1])).coerceIn(0.45f, 4.5f)
        val gTint = (1.0f - duvTint.coerceIn(-1f, 1f) * 0.14f).coerceIn(0.75f, 1.25f)
        return floatArrayOf(rGain, gTint, gTint, bGain)
    }

    /**
     * WB Eyedropper Neutral Sampler: given a tapped linear or sRGB pixel patch (r, g, b) on a
     * neutral gray/white surface, solves the closest (Kelvin, duvTint) + Camera2 RGGB gains.
     */
    fun sampleNeutralPatch(
        sampleR: Float,
        sampleG: Float,
        sampleB: Float,
        colorCorrectionTransform3x3: FloatArray? = null
    ): WhiteBalanceSolution {
        val r = sampleR.coerceAtLeast(1e-3f)
        val g = sampleG.coerceAtLeast(1e-3f)
        val b = sampleB.coerceAtLeast(1e-3f)
        val targetRToG = g / r
        val targetBToG = g / b

        var bestK = 5500
        var bestTint = 0f
        var bestErr = Float.MAX_VALUE

        // Coarse search over 2000K..10000K in 200K steps and tint -0.8..+0.8
        for (k in 2000..10000 step 200) {
            for (ti in -8..8) {
                val tint = ti * 0.1f
                val gains = kelvinDuvToCameraRggbGains(k.toFloat(), tint, colorCorrectionTransform3x3)
                val dr = (gains[0] / gains[1]) - targetRToG
                val db = (gains[3] / gains[1]) - targetBToG
                val err = dr * dr + db * db
                if (err < bestErr) {
                    bestErr = err
                    bestK = k
                    bestTint = tint
                }
            }
        }

        // Fine refinement around bestK +/- 200K in 25K steps
        var refinedK = bestK
        var refinedTint = bestTint
        for (k in (bestK - 200).coerceAtLeast(2000)..(bestK + 200).coerceAtMost(10000) step 25) {
            for (ti in -4..4) {
                val tint = (bestTint + ti * 0.025f).coerceIn(-1f, 1f)
                val gains = kelvinDuvToCameraRggbGains(k.toFloat(), tint, colorCorrectionTransform3x3)
                val dr = (gains[0] / gains[1]) - targetRToG
                val db = (gains[3] / gains[1]) - targetBToG
                val err = dr * dr + db * db
                if (err < bestErr) {
                    bestErr = err
                    refinedK = k
                    refinedTint = tint
                }
            }
        }

        return WhiteBalanceSolution(
            kelvin = refinedK,
            duvTint = refinedTint,
            rggbGains = kelvinDuvToCameraRggbGains(refinedK.toFloat(), refinedTint, colorCorrectionTransform3x3)
        )
    }
}

// ---------------------------------------------------------------------------
// 6. Focus-Quality / Contrast-AF Live Sharpness Meter
// ---------------------------------------------------------------------------

data class FocusQualityReading(
    val rawLaplacianVariance: Float = 0f,
    val normalizedScore01: Float = 0f,
    val peakVariance: Float = 0f,
    val isAtPeakFocus: Boolean = false
)

class ContrastAfQualityMeter {
    private var rollingPeak = 1e-4f

    fun resetPeak() {
        rollingPeak = 1e-4f
    }

    /**
     * Evaluates Laplacian variance inside a centered or tapped ROI on the 8-bit preview luma plane.
     * Peaking near 1.0 indicates critical optical focus as the user racks manual focus.
     */
    fun analyzeLumaRoi(
        luma: ByteArray,
        width: Int,
        height: Int,
        roiCenterNormX: Float = 0.5f,
        roiCenterNormY: Float = 0.5f,
        roiFraction: Float = 0.22f
    ): FocusQualityReading {
        if (width < 8 || height < 8 || luma.size < width * height) {
            return FocusQualityReading()
        }
        val halfW = ((width * roiFraction) * 0.5f).roundToInt().coerceAtLeast(4)
        val halfH = ((height * roiFraction) * 0.5f).roundToInt().coerceAtLeast(4)
        val cx = (roiCenterNormX.coerceIn(0.1f, 0.9f) * width).roundToInt()
        val cy = (roiCenterNormY.coerceIn(0.1f, 0.9f) * height).roundToInt()

        val x0 = (cx - halfW).coerceIn(1, width - 3)
        val x1 = (cx + halfW).coerceIn(x0 + 1, width - 2)
        val y0 = (cy - halfH).coerceIn(1, height - 3)
        val y1 = (cy + halfH).coerceIn(y0 + 1, height - 2)

        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (y in y0..y1 step 2) {
            val row = y * width
            val rowUp = (y - 1) * width
            val rowDn = (y + 1) * width
            for (x in x0..x1 step 2) {
                val c = (luma[row + x].toInt() and 0xFF)
                val lap = 4 * c -
                    (luma[row + x - 1].toInt() and 0xFF) -
                    (luma[row + x + 1].toInt() and 0xFF) -
                    (luma[rowUp + x].toInt() and 0xFF) -
                    (luma[rowDn + x].toInt() and 0xFF)
                val d = lap.toDouble()
                sum += d
                sumSq += d * d
                n++
            }
        }
        if (n <= 1) return FocusQualityReading()
        val mean = sum / n
        val variance = ((sumSq / n) - (mean * mean)).coerceAtLeast(0.0).toFloat()

        // Slowly decay peak so moving the camera doesn't permanently pin the scale
        rollingPeak = max(variance, rollingPeak * 0.992f).coerceAtLeast(15.0f)
        val norm = (variance / rollingPeak).coerceIn(0f, 1f)
        return FocusQualityReading(
            rawLaplacianVariance = variance,
            normalizedScore01 = norm,
            peakVariance = rollingPeak,
            isAtPeakFocus = norm >= 0.90f && variance >= 45f
        )
    }
}
