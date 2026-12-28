package com.sniperoftdm.emberfrost.field

import kotlin.math.abs
import kotlin.math.atan2

data class HorizonTiltState(
    val rollDeg: Double,
    val isTiltedAlert: Boolean
)

/**
 * N7: Horizon Tilt Alert from TYPE_GRAVITY vector g = (gx, gy, gz),
 * adjusted for display rotation (0, 90, 180, 270 degrees).
 * Triggers HUD alert if |roll_deg| > 0.5 deg.
 */
object HorizonTiltCalculator {

    const val DEFAULT_TILT_ALERT_THRESHOLD_DEG = 0.5

    fun compute(
        gx: Float,
        gy: Float,
        gz: Float,
        displayRotationDegrees: Int = 0,
        thresholdDeg: Double = DEFAULT_TILT_ALERT_THRESHOLD_DEG
    ): HorizonTiltState {
        // Rotate gravity vector into display coordinates
        val (rx, ry) = when (((displayRotationDegrees % 360) + 360) % 360) {
            90 -> Pair(-gy.toDouble(), gx.toDouble())
            180 -> Pair(-gx.toDouble(), -gy.toDouble())
            270 -> Pair(gy.toDouble(), -gx.toDouble())
            else -> Pair(gx.toDouble(), gy.toDouble())
        }

        // If phone is pointed nearly straight up or down (|gz| dominates), roll is ill-defined -> 0
        val planarMag = rx * rx + ry * ry
        if (planarMag < 1e-4 && abs(gz) > 1.0f) {
            return HorizonTiltState(rollDeg = 0.0, isTiltedAlert = false)
        }

        val rollDeg = Math.toDegrees(atan2(rx, ry))
        return HorizonTiltState(
            rollDeg = rollDeg,
            isTiltedAlert = abs(rollDeg) > thresholdDeg
        )
    }
}

data class DepthCompositionReport(
    val nearFraction: Float,
    val midFraction: Float,
    val farFraction: Float,
    val hints: List<String>
)

/**
 * N7: 3-Layer Depth Composition Check from live relative inverse depth d in [0, 1].
 *   f_near = fraction(d > 0.66)
 *   f_mid  = fraction(0.33 <= d <= 0.66)
 *   f_far  = fraction(d < 0.33)
 */
object DepthCompositionAnalyzer {

    const val HINT_WEAK_FOREGROUND = "Weak foreground anchor - lower camera angle"
    const val HINT_NO_BACKGROUND = "No background separation"

    fun analyze(relativeDepth: FloatArray): DepthCompositionReport {
        if (relativeDepth.isEmpty()) {
            return DepthCompositionReport(0f, 0f, 0f, emptyList())
        }
        var nearCount = 0
        var midCount = 0
        var farCount = 0

        for (d in relativeDepth) {
            when {
                d > 0.66f -> nearCount++
                d < 0.33f -> farCount++
                else -> midCount++
            }
        }

        val invN = 1.0f / relativeDepth.size.toFloat()
        val fNear = nearCount * invN
        val fMid = midCount * invN
        val fFar = farCount * invN

        val hints = mutableListOf<String>()
        if (fNear < 0.08f) {
            hints += HINT_WEAK_FOREGROUND
        }
        if (fFar < 0.08f) {
            hints += HINT_NO_BACKGROUND
        }

        return DepthCompositionReport(
            nearFraction = fNear,
            midFraction = fMid,
            farFraction = fFar,
            hints = hints
        )
    }
}
