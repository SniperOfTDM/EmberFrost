package com.sniperoftdm.emberfrost.camera

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

data class LumaHistogramStats(
    val p05: Int,
    val p99: Int,
    val fClip: Double,
    val fCrush: Double,
    val meanY: Double
)

data class BracketRecipe(
    val evShort: Double,
    val evMid: Double,
    val evLong: Double,
    val maxSharpShutterSec: Double,
    val motionScore: Double,
    val histogram: LumaHistogramStats
)

/**
 * M1 Step 1: Pre-Shutter Bracket Planner (from 640x480 YUV + IMU + Motion).
 *
 * Formulas:
 *   f_clip  = count(Y >= 245) / N_pixels
 *   f_crush = count(Y <= 12)  / N_pixels
 *   M_scene = mean(|Y_t - Y_{t-1}|) inside subject ROI box
 *   t_max   = delta_px_max / (fx * max(omega_rms, 1e-4))
 *   EV_short = -clamp(ceil(f_clip * 8.0) + 1.0, 1.0, 4.0)  if f_clip > 0.01 else 0
 *   EV_mid   = 0.0
 *   EV_long  = +clamp(ceil(f_crush * 4.0), 0.0, 3.0)       capped by t_max and M_scene
 */
object PreShutterBracketPlanner {

    fun computeHistogramStats(yPlane: ByteArray): LumaHistogramStats {
        if (yPlane.isEmpty()) {
            return LumaHistogramStats(0, 0, 0.0, 0.0, 0.0)
        }
        val bins = IntArray(256)
        var sum = 0L
        var clipCount = 0
        var crushCount = 0

        for (b in yPlane) {
            val y = b.toInt() and 0xFF
            bins[y]++
            sum += y
            if (y >= 245) clipCount++
            if (y <= 12) crushCount++
        }

        val n = yPlane.size
        val target05 = (n * 0.05).toInt()
        val target99 = (n * 0.99).toInt()

        var acc = 0
        var p05 = 0
        var p99 = 255
        var found05 = false
        for (v in 0..255) {
            acc += bins[v]
            if (!found05 && acc >= target05) {
                p05 = v
                found05 = true
            }
            if (acc >= target99) {
                p99 = v
                break
            }
        }

        val invN = 1.0 / n.toDouble()
        return LumaHistogramStats(
            p05 = p05,
            p99 = p99,
            fClip = clipCount * invN,
            fCrush = crushCount * invN,
            meanY = sum * invN
        )
    }

    /**
     * Computes subject motion score M_scene = mean(|Y_t - Y_{t-1}|) inside ROI [x0, y0, x1, y1).
     */
    fun computeSubjectMotion(
        currY: ByteArray,
        prevY: ByteArray?,
        width: Int,
        height: Int,
        roiLeft: Int = width / 4,
        roiTop: Int = height / 4,
        roiRight: Int = (width * 3) / 4,
        roiBottom: Int = (height * 3) / 4
    ): Double {
        if (prevY == null || prevY.size != currY.size || width <= 0 || height <= 0) {
            return 0.0
        }
        val x0 = roiLeft.coerceIn(0, width - 1)
        val x1 = roiRight.coerceIn(x0 + 1, width)
        val y0 = roiTop.coerceIn(0, height - 1)
        val y1 = roiBottom.coerceIn(y0 + 1, height)

        var sumDiff = 0L
        var count = 0
        for (y in y0 until y1) {
            val rowOff = y * width
            for (x in x0 until x1) {
                val idx = rowOff + x
                val d = (currY[idx].toInt() and 0xFF) - (prevY[idx].toInt() and 0xFF)
                sumDiff += abs(d)
                count++
            }
        }
        return if (count > 0) sumDiff.toDouble() / count.toDouble() else 0.0
    }

    fun plan(
        histogram: LumaHistogramStats,
        baseShutterSec: Double,
        fxPx: Double,
        omegaRmsRadPerSec: Double,
        motionScore: Double,
        deltaPxMax: Double = 1.5
    ): BracketRecipe {
        val safeFx = max(fxPx, 100.0)
        val safeOmega = max(omegaRmsRadPerSec, 1e-4)
        val tMax = deltaPxMax / (safeFx * safeOmega)

        val evShort = if (histogram.fClip > 0.01) {
            -(ceil(histogram.fClip * 8.0) + 1.0).coerceIn(1.0, 4.0)
        } else {
            0.0
        }

        val rawEvLong = ceil(histogram.fCrush * 4.0).coerceIn(0.0, 3.0)

        // Cap EV_long so baseShutterSec * 2^(EV_long) <= tMax
        val maxEvFromShake = if (baseShutterSec > 1e-6 && tMax > baseShutterSec) {
            ln(tMax / baseShutterSec) / ln(2.0)
        } else {
            0.0
        }

        // Cap EV_long when subject motion M_scene is high (> 12 luma levels => cap to 0 EV)
        val maxEvFromMotion = when {
            motionScore >= 12.0 -> 0.0
            motionScore >= 6.0 -> 1.0
            motionScore >= 3.0 -> 2.0
            else -> 3.0
        }

        val evLong = min(rawEvLong, min(maxEvFromShake, maxEvFromMotion)).coerceIn(0.0, 3.0)

        return BracketRecipe(
            evShort = evShort,
            evMid = 0.0,
            evLong = evLong,
            maxSharpShutterSec = tMax,
            motionScore = motionScore,
            histogram = histogram
        )
    }
}
