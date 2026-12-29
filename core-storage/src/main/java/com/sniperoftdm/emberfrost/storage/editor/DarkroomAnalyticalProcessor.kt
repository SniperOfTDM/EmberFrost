package com.sniperoftdm.emberfrost.storage.editor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure JVM-testable analytical evaluator for EmberFrost Darkroom v2 tools:
 *   - Fritsch-Carlson Monotone Cubic Hermite Spline Curves (zero overshoot)
 *   - Perceptual OKLab 3-Way Lift/Gamma/Gain Wheels
 *   - 8-Equal-Bin OKLab HSL / Point Color (0..315 deg in 45 deg increments)
 *   - Edge-Aware U-Point Control Points (radial Gaussian x OKLab similarity)
 *   - Linear-Light Double-Exposure Compositing
 *   - sRGB & Display-P3 Out-of-Gamut Soft-Proof Detection
 */
object DarkroomAnalyticalProcessor {

    private const val TWO_PI = (2.0 * PI).toFloat()
    private const val BIN_WIDTH_RAD = (PI / 4.0).toFloat()

    /** Evaluates Fritsch-Carlson monotone cubic Hermite spline into a 256-entry [0..1] LUT. */
    fun buildMonotoneCurveLut(nodes: List<ToneCurveNode>): FloatArray {
        val out = FloatArray(256)
        val sorted = nodes.map { ToneCurveNode(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) }
            .sortedBy { it.x }
        if (sorted.size < 2) {
            for (i in 0 until 256) out[i] = i / 255f
            return out
        }

        val clean = ArrayList<ToneCurveNode>(sorted.size)
        clean.add(sorted[0])
        for (i in 1 until sorted.size) {
            if (sorted[i].x - clean.last().x > 1e-4f) {
                clean.add(sorted[i])
            } else {
                clean[clean.lastIndex] = sorted[i]
            }
        }
        if (clean.size < 2) {
            out.fill(clean[0].y)
            return out
        }

        val n = clean.size
        val h = FloatArray(n - 1)
        val delta = FloatArray(n - 1)
        val m = FloatArray(n)
        for (i in 0 until n - 1) {
            h[i] = clean[i + 1].x - clean[i].x
            delta[i] = (clean[i + 1].y - clean[i].y) / h[i]
        }
        m[0] = delta[0]
        m[n - 1] = delta[n - 2]
        for (i in 1 until n - 1) {
            m[i] = if (delta[i - 1] * delta[i] <= 0f) 0f else 0.5f * (delta[i - 1] + delta[i])
        }
        for (i in 0 until n - 1) {
            if (abs(delta[i]) < 1e-7f) {
                m[i] = 0f
                m[i + 1] = 0f
            } else {
                val a = m[i] / delta[i]
                val b = m[i + 1] / delta[i]
                val sq = a * a + b * b
                if (sq > 9f) {
                    val tau = 3f / sqrt(sq)
                    m[i] = tau * a * delta[i]
                    m[i + 1] = tau * b * delta[i]
                }
            }
        }

        for (i in 0 until 256) {
            val x = i / 255f
            if (x <= clean.first().x) {
                out[i] = clean.first().y
                continue
            }
            if (x >= clean.last().x) {
                out[i] = clean.last().y
                continue
            }
            var seg = 0
            while (seg + 1 < n - 1 && x > clean[seg + 1].x) seg++
            val t = (x - clean[seg].x) / h[seg]
            val t2 = t * t
            val t3 = t2 * t
            val y = (2f * t3 - 3f * t2 + 1f) * clean[seg].y +
                (t3 - 2f * t2 + t) * h[seg] * m[seg] +
                (-2f * t3 + 3f * t2) * clean[seg + 1].y +
                (t3 - t2) * h[seg] * m[seg + 1]
            out[i] = y.coerceIn(0f, 1f)
        }
        return out
    }

    /** Exact Bjorn Ottosson linear sRGB -> OKLab transform. */
    fun linearSrgbToOklab(r: Float, g: Float, b: Float): FloatArray {
        val lr = r.coerceAtLeast(0f).toDouble()
        val lg = g.coerceAtLeast(0f).toDouble()
        val lb = b.coerceAtLeast(0f).toDouble()
        val l = cbrt(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb)
        val m = cbrt(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb)
        val s = cbrt(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb)
        val capL = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
        val a = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
        val bb = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
        return floatArrayOf(capL.toFloat(), a.toFloat(), bb.toFloat())
    }

    /** Inverse OKLab -> linear sRGB (unclamped so soft-proof gamut detector can spot out-of-gamut colors!). */
    fun oklabToLinearSrgbUnclamped(L: Float, a: Float, b: Float): FloatArray {
        val l_ = L + 0.3963377774 * a + 0.2158037573 * b
        val m_ = L - 0.1055613458 * a - 0.0638541728 * b
        val s_ = L - 0.0894841775 * a - 1.2914855480 * b
        val l = l_ * l_ * l_
        val m = m_ * m_ * m_
        val s = s_ * s_ * s_
        val r = 4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s
        val g = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s
        val bb = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
        return floatArrayOf(r.toFloat(), g.toFloat(), bb.toFloat())
    }

    /**
     * Checks whether a linear sRGB/working-space color falls outside the target gamut (sRGB or Display P3)
     * for the Darkroom Soft-Proof Out-of-Gamut warning overlay.
     */
    fun isOutOfGamut(linearR: Float, linearG: Float, linearB: Float, target: SoftProofTarget): Boolean {
        return when (target) {
            SoftProofTarget.OFF -> false
            SoftProofTarget.SRGB -> {
                linearR < -0.002f || linearG < -0.002f || linearB < -0.002f ||
                    linearR > 1.002f || linearG > 1.002f || linearB > 1.002f
            }
            SoftProofTarget.DISPLAY_P3 -> {
                // Linear sRGB -> Linear Display-P3 conversion matrix
                val p3R = 0.8224621f * linearR + 0.1775380f * linearG + 0.0000000f * linearB
                val p3G = 0.0331942f * linearR + 0.9668058f * linearG + 0.0000000f * linearB
                val p3B = 0.0170826f * linearR + 0.0723974f * linearG + 0.9105200f * linearB
                p3R < -0.002f || p3G < -0.002f || p3B < -0.002f ||
                    p3R > 1.002f || p3G > 1.002f || p3B > 1.002f
            }
        }
    }

    /** Applies 3-Way OKLab Lift/Gamma/Gain + 8-equal-bin OKLab HSL to a single linear sRGB pixel. */
    fun gradePixelOklab(
        linearR: Float,
        linearG: Float,
        linearB: Float,
        wheels: ThreeWayColorWheelsRecipe,
        hslBins: Map<OklabHslBin, HslBandShift>
    ): FloatArray {
        val lab = linearSrgbToOklab(linearR, linearG, linearB)
        var L = lab[0]
        var a = lab[1]
        var b = lab[2]

        val lNorm = L.coerceIn(0f, 1f)
        val wShadow = 1f - smoothstep(0.08f, 0.52f, lNorm)
        val wHigh = smoothstep(0.48f, 0.92f, lNorm)
        val wMid = max(0f, 1f - wShadow - wHigh)

        L = max(0f, L + wShadow * wheels.lift.lShift + wMid * wheels.gamma.lShift + wHigh * wheels.gain.lShift)
        a += wShadow * wheels.lift.aShift + wMid * wheels.gamma.aShift + wHigh * wheels.gain.aShift
        b += wShadow * wheels.lift.bShift + wMid * wheels.gamma.bShift + wHigh * wheels.gain.bShift

        if (hslBins.isNotEmpty()) {
            val chroma = sqrt(a * a + b * b)
            if (chroma > 1e-4f) {
                val hue = atan2(b, a)
                var dHue = 0f
                var dSat = 0f
                var dLum = 0f
                for ((bin, adj) in hslBins) {
                    val centerRad = bin.binIndex * BIN_WIDTH_RAD
                    val diff = abs(wrapAngleDiffRad(hue, centerRad))
                    if (diff < BIN_WIDTH_RAD) {
                        val w = 0.5f * (1f + cos(PI.toFloat() * (diff / BIN_WIDTH_RAD)))
                        dHue += w * adj.hueDeg
                        dSat += w * adj.saturation
                        dLum += w * adj.lightness
                    }
                }
                val newHue = hue + dHue * (PI.toFloat() / 180f)
                val newChroma = max(0f, chroma * (1f + dSat))
                a = newChroma * cos(newHue)
                b = newChroma * sin(newHue)
                L = max(0f, L + dLum * min(1f, chroma * 6f))
            }
        }
        return oklabToLinearSrgbUnclamped(L, a, b)
    }

    /** Evaluates edge-aware U-Point weight for pixel (px, py) given anchor color and control point. */
    fun evaluateUPointWeight(
        pxNormX: Float,
        pxNormY: Float,
        pixelOklab: FloatArray,
        anchorOklab: FloatArray,
        cp: ControlPointRecipe
    ): Float {
        val dx = pxNormX - cp.normX
        val dy = pxNormY - cp.normY
        val rad = cp.radius.coerceIn(0.03f, 0.8f)
        val d2 = (dx * dx + dy * dy) / (rad * rad)
        if (d2 > 4.0f) return 0f
        val dL = pixelOklab[0] - anchorOklab[0]
        val da = pixelOklab[1] - anchorOklab[1]
        val db = pixelOklab[2] - anchorOklab[2]
        val colorD2 = dL * dL + 4f * (da * da + db * db)
        val sigmaC2 = 0.015f + 0.08f * cp.feather.coerceIn(0f, 1f)
        return (exp(-0.5f * d2) * exp(-colorD2 / sigmaC2)).coerceIn(0f, 1f)
    }

    /** Blends a single channel in linear space for the Double-Exposure Compositor. */
    fun blendDoubleExposureChannel(base: Float, overlay: Float, mode: DoubleExposureBlend, opacity: Float): Float {
        val a = base.coerceAtLeast(0f)
        val b = overlay.coerceAtLeast(0f)
        val blended = when (mode) {
            DoubleExposureBlend.SCREEN -> 1f - (1f - a.coerceAtMost(1f)) * (1f - b.coerceAtMost(1f))
            DoubleExposureBlend.LIGHTEN -> max(a, b)
            DoubleExposureBlend.MULTIPLY -> a * b
            DoubleExposureBlend.OVERLAY -> if (a < 0.5f) 2f * a * b else 1f - 2f * (1f - a.coerceAtMost(1f)) * (1f - b.coerceAtMost(1f))
            DoubleExposureBlend.LINEAR_ADD -> a + b
        }
        return a + opacity.coerceIn(0f, 1f) * (blended - a)
    }

    /** Maps a sampled pixel's OKLab hue to the nearest of the 8 equal OKLab HSL bins. */
    fun nearestHslBinForRgb(linearR: Float, linearG: Float, linearB: Float): OklabHslBin {
        val lab = linearSrgbToOklab(linearR, linearG, linearB)
        var deg = Math.toDegrees(atan2(lab[2].toDouble(), lab[1].toDouble())).toFloat()
        if (deg < 0f) deg += 360f
        val idx = (((deg + 22.5f) % 360f) / 45f).toInt().coerceIn(0, 7)
        return OklabHslBin.entries[idx]
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(1e-6f)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun wrapAngleDiffRad(a: Float, b: Float): Float {
        var d = a - b
        while (d > PI.toFloat()) d -= TWO_PI
        while (d < -PI.toFloat()) d += TWO_PI
        return d
    }
}
