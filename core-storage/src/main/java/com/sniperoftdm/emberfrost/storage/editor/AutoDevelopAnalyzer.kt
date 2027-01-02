package com.sniperoftdm.emberfrost.storage.editor

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Pure analytical, anti-overcook Auto-Tone / Auto-WB / Auto-Color / Auto-Dehaze analyzer.
 * Uses percentile luminance anchoring, grey-world/white-patch illuminant estimation,
 * skin-safe vibrance clamping, and dark-channel haze transmittance.
 */
object AutoDevelopAnalyzer {

    fun computeAutoTone(rgb: FloatArray, width: Int, height: Int, current: HybridStudioRecipe): HybridStudioRecipe {
        val pixels = (width * height).coerceAtLeast(1)
        val hist = IntArray(256)
        var sumL = 0.0
        for (i in 0 until pixels) {
            val off = i * 3
            val l = (0.2126f * rgb[off] + 0.7152f * rgb[off + 1] + 0.0722f * rgb[off + 2]).coerceIn(0f, 1f)
            hist[(l * 255f).toInt().coerceIn(0, 255)]++
            sumL += l
        }
        val p02 = percentile(hist, pixels, 0.02f)
        val p50 = percentile(hist, pixels, 0.50f)
        val p98 = percentile(hist, pixels, 0.98f)
        val meanL = (sumL / pixels).toFloat()

        // Gentle exposure target toward perceptual 0.44 mid-grey, clamped to avoid over-cooking
        val targetMid = 0.44f
        val evDelta = if (meanL > 0.04f) (ln(targetMid / meanL) / ln(2.0)).toFloat().coerceIn(-0.85f, 1.15f) else 0.75f
        val shadowsLift = if (p50 < 0.35f) ((0.35f - p50) * 1.1f).coerceIn(0f, 0.45f) else 0f
        val highlightsTrim = if (p98 > 0.92f) -((p98 - 0.88f) * 3.0f).coerceIn(0f, 0.55f) else 0f
        val blacks = if (p02 > 0.06f) -((p02 - 0.03f) * 2.2f).coerceIn(0f, 0.35f) else 0f
        val whites = if (p98 < 0.82f) ((0.86f - p98) * 1.5f).coerceIn(0f, 0.35f) else 0f

        return current.copy(
            base = current.base.copy(
                exposureEv = evDelta,
                agxContrast = 1.04f,
                highlightsTrim = highlightsTrim,
                shadowsLift = shadowsLift
            ),
            whites = whites,
            blacks = blacks
        )
    }

    fun computeAutoWhiteBalance(rgb: FloatArray, width: Int, height: Int, current: HybridStudioRecipe): HybridStudioRecipe {
        val pixels = (width * height).coerceAtLeast(1)
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var count = 0
        for (i in 0 until pixels) {
            val off = i * 3
            val r = rgb[off]
            val g = rgb[off + 1]
            val b = rgb[off + 2]
            val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
            // Ignore clipped highlights and crushed noise floor
            if (l in 0.08f..0.92f) {
                sumR += r
                sumG += g
                sumB += b
                count++
            }
        }
        if (count < 16) return current
        val meanR = (sumR / count).toFloat().coerceAtLeast(1e-4f)
        val meanG = (sumG / count).toFloat().coerceAtLeast(1e-4f)
        val meanB = (sumB / count).toFloat().coerceAtLeast(1e-4f)

        val rbRatio = (meanR / meanB).coerceIn(0.5f, 2.0f)
        val kelvin = (6500f - (rbRatio - 1.0f) * 2200f).toInt().coerceIn(3200, 8800)
        val tint = (((meanR + meanB) * 0.5f - meanG) * 1.8f).coerceIn(-0.35f, 0.35f)
        return current.copy(
            base = current.base.copy(
                whiteBalanceKelvin = kelvin,
                whiteBalanceTint = tint
            )
        )
    }

    fun computeAutoColor(rgb: FloatArray, width: Int, height: Int, current: HybridStudioRecipe): HybridStudioRecipe {
        val pixels = (width * height).coerceAtLeast(1)
        var sumSat = 0.0
        for (i in 0 until pixels) {
            val off = i * 3
            val r = rgb[off]
            val g = rgb[off + 1]
            val b = rgb[off + 2]
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            sumSat += if (mx > 1e-4f) ((mx - mn) / mx) else 0f
        }
        val avgSat = (sumSat / pixels).toFloat()
        // Target natural vibrance ~0.34, clamped gently so it never looks over-saturated
        val vibrance = ((0.34f - avgSat) * 0.85f).coerceIn(-0.15f, 0.30f)
        return current.copy(vibrance = vibrance)
    }

    fun computeAutoDehaze(rgb: FloatArray, width: Int, height: Int, current: HybridStudioRecipe): HybridStudioRecipe {
        val pixels = (width * height).coerceAtLeast(1)
        var sumDark = 0.0
        for (i in 0 until pixels) {
            val off = i * 3
            sumDark += min(rgb[off], min(rgb[off + 1], rgb[off + 2]))
        }
        val meanDarkChannel = (sumDark / pixels).toFloat()
        // Clean images have low dark-channel mean (~0.05..0.12); hazy scenes sit > 0.18
        val dehaze = ((meanDarkChannel - 0.14f) * 2.4f).coerceIn(0f, 0.65f)
        return current.copy(base = current.base.copy(dehazeBeta = dehaze))
    }

    fun computeAutoAll(rgb: FloatArray, width: Int, height: Int, current: HybridStudioRecipe): HybridStudioRecipe {
        var r = computeAutoTone(rgb, width, height, current)
        r = computeAutoWhiteBalance(rgb, width, height, r)
        r = computeAutoColor(rgb, width, height, r)
        r = computeAutoDehaze(rgb, width, height, r)
        return r
    }

    private fun percentile(hist: IntArray, total: Int, p: Float): Float {
        val target = (total * p).toInt()
        var acc = 0
        for (i in hist.indices) {
            acc += hist[i]
            if (acc >= target) return i / 255f
        }
        return 1f
    }
}
