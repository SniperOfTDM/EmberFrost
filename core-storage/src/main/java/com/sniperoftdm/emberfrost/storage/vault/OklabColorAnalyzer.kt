package com.sniperoftdm.emberfrost.storage.vault

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Perceptual OKLab Dominant Color & Scene Signature Analyzer using exact Bjorn Ottosson matrices
 * (matching Spec M2). Runs 100% offline with zero ML/LLM requirement so even Tier 1 (4-6 GB)
 * devices get instant natural color search ("Blue", "Ember", "Green", "Monochrome", etc.).
 */
object OklabColorAnalyzer {

    private const val CHROMA_NEUTRAL_THRESHOLD = 0.032f

    /**
     * Analyzes an ARGB8888 thumbnail pixel buffer (e.g., 64x64 or 128x128) in linear light -> OKLab.
     */
    fun analyzeArgbPixels(pixels: IntArray, width: Int, height: Int): OklabColorProfile {
        if (pixels.isEmpty() || width <= 0 || height <= 0) return OklabColorProfile()

        val n = pixels.size
        val bucketWeightSum = FloatArray(OklabColorTag.entries.size)
        val bucketR = DoubleArray(OklabColorTag.entries.size)
        val bucketG = DoubleArray(OklabColorTag.entries.size)
        val bucketB = DoubleArray(OklabColorTag.entries.size)
        val bucketPixelCount = IntArray(OklabColorTag.entries.size)

        var sumL = 0.0
        var sumChroma = 0.0
        var neutralPixels = 0
        var skinPixels = 0
        var extremeLumaPixels = 0
        var totalChromaticWeight = 0.0

        val topLimitY = (height * 0.35f).toInt().coerceAtLeast(1)
        var topPixelTotal = 0
        var topSkyBluePixels = 0
        var topSkyWarmPixels = 0
        var bottomPixelTotal = 0
        var bottomNaturePixels = 0

        val lumaBuf = FloatArray(n)

        for (i in 0 until n) {
            val rowY = i / width
            val inTopBand = rowY < topLimitY
            if (inTopBand) topPixelTotal++ else bottomPixelTotal++

            val px = pixels[i]
            val r8 = (px ushr 16) and 0xFF
            val g8 = (px ushr 8) and 0xFF
            val b8 = px and 0xFF

            val rLin = srgbToLinear(r8 / 255.0)
            val gLin = srgbToLinear(g8 / 255.0)
            val bLin = srgbToLinear(b8 / 255.0)

            // Exact Bjorn Ottosson sRGB linear -> LMS -> OKLab
            val l = 0.4122214708 * rLin + 0.5363325363 * gLin + 0.0514459929 * bLin
            val m = 0.2119034982 * rLin + 0.6806995451 * gLin + 0.1073969566 * bLin
            val s = 0.0883024619 * rLin + 0.2817188376 * gLin + 0.6299787005 * bLin

            val lCube = cbrt(l.coerceAtLeast(0.0))
            val mCube = cbrt(m.coerceAtLeast(0.0))
            val sCube = cbrt(s.coerceAtLeast(0.0))

            val okL = (0.2104542553 * lCube + 0.7936177850 * mCube - 0.0040720468 * sCube).toFloat()
            val okA = (1.9779984951 * lCube - 2.4285922050 * mCube + 0.4505937099 * sCube).toFloat()
            val okB = (0.0259040371 * lCube + 0.7827717662 * mCube - 0.8086757660 * sCube).toFloat()

            lumaBuf[i] = okL
            sumL += okL
            if (okL < 0.12f || okL > 0.90f) extremeLumaPixels++

            val chroma = sqrt(okA * okA + okB * okB)
            sumChroma += chroma

            if (chroma < CHROMA_NEUTRAL_THRESHOLD) {
                neutralPixels++
                val monoIdx = OklabColorTag.MONOCHROME.ordinal
                bucketWeightSum[monoIdx] += 1.0f
                bucketR[monoIdx] += r8
                bucketG[monoIdx] += g8
                bucketB[monoIdx] += b8
                bucketPixelCount[monoIdx]++
            } else {
                var hueDeg = Math.toDegrees(atan2(okB.toDouble(), okA.toDouble()))
                if (hueDeg < 0.0) hueDeg += 360.0

                // Perceptual skin tone cluster in OKLab: L in [0.35, 0.85], hue 32..68 deg, moderate chroma
                if (okL in 0.35f..0.86f && hueDeg in 30.0..70.0 && chroma in 0.04f..0.16f) {
                    skinPixels++
                }

                val tag = classifyHueDegrees(hueDeg)
                if (inTopBand) {
                    if ((tag == OklabColorTag.BLUE || tag == OklabColorTag.CYAN_TEAL) && okL in 0.20f..0.92f) {
                        topSkyBluePixels++
                    } else if ((tag == OklabColorTag.EMBER_ORANGE || tag == OklabColorTag.GOLD_YELLOW) && okL in 0.28f..0.88f) {
                        topSkyWarmPixels++
                    }
                } else {
                    if (tag == OklabColorTag.GREEN || tag == OklabColorTag.CYAN_TEAL ||
                        (tag == OklabColorTag.BLUE && okL < 0.65f) ||
                        (tag == OklabColorTag.GOLD_YELLOW && okL in 0.22f..0.62f)
                    ) {
                        bottomNaturePixels++
                    }
                }
                val idx = tag.ordinal
                // Weight by saturation strength + pixel area so vibrant blue ranks higher than muddy tint
                val w = (0.35f + (chroma / 0.16f).coerceIn(0f, 1.4f))
                bucketWeightSum[idx] += w
                totalChromaticWeight += w
                bucketR[idx] += r8
                bucketG[idx] += g8
                bucketB[idx] += b8
                bucketPixelCount[idx]++
            }
        }

        // Measure flat UI/screenshot area fraction (consecutive identical/near-identical neighbors)
        var flatCount = 0
        var neighborChecks = 0
        for (y in 0 until height) {
            val rowOff = y * width
            for (x in 1 until width) {
                val idx = rowOff + x
                if (idx < n) {
                    val diff = kotlin.math.abs(lumaBuf[idx] - lumaBuf[idx - 1])
                    if (diff < 0.004f) flatCount++
                    neighborChecks++
                }
            }
        }

        val invN = 1.0 / n.toDouble()
        val monoFraction = (neutralPixels * invN).toFloat()
        val chromaticFraction = (1.0f - monoFraction).coerceIn(0f, 1f)

        val scores = LinkedHashMap<OklabColorTag, Float>()
        for (tag in OklabColorTag.entries) {
            val raw = if (tag == OklabColorTag.MONOCHROME) {
                monoFraction
            } else if (totalChromaticWeight > 1e-6) {
                val shareOfChroma = (bucketWeightSum[tag.ordinal] / totalChromaticWeight).toFloat()
                // Combine share of chromatic area AND overall presence in frame
                val areaShare = (bucketPixelCount[tag.ordinal] * invN).toFloat()
                ((shareOfChroma * chromaticFraction * 0.7f) + (areaShare * 0.3f)).coerceIn(0f, 1f)
            } else {
                0.0f
            }
            scores[tag] = raw
        }

        val dominant = scores.entries
            .filter { (tag, score) ->
                if (tag == OklabColorTag.MONOCHROME) score >= 0.78f else score >= 0.12f
            }
            .sortedByDescending { it.value }
            .take(3)
            .map { it.key }

        val swatches = dominant.map { tag ->
            val idx = tag.ordinal
            val cnt = bucketPixelCount[idx].coerceAtLeast(1)
            val r = (bucketR[idx] / cnt).toInt().coerceIn(0, 255)
            val g = (bucketG[idx] / cnt).toInt().coerceIn(0, 255)
            val b = (bucketB[idx] / cnt).toInt().coerceIn(0, 255)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        return OklabColorProfile(
            meanL = (sumL * invN).toFloat(),
            meanChroma = (sumChroma * invN).toFloat(),
            colorScores = scores,
            dominantColors = dominant,
            dominantSwatchesRgb = swatches,
            edgeBimodalScore = (extremeLumaPixels * invN).toFloat(),
            flatAreaFraction = if (neighborChecks > 0) flatCount.toFloat() / neighborChecks.toFloat() else 0f,
            skinToneFraction = (skinPixels * invN).toFloat(),
            topSkyBlueFraction = if (topPixelTotal > 0) topSkyBluePixels.toFloat() / topPixelTotal.toFloat() else 0f,
            topSkyWarmFraction = if (topPixelTotal > 0) topSkyWarmPixels.toFloat() / topPixelTotal.toFloat() else 0f,
            bottomNatureFraction = if (bottomPixelTotal > 0) bottomNaturePixels.toFloat() / bottomPixelTotal.toFloat() else 0f
        )
    }

    fun classifyHueDegrees(hueDeg: Double): OklabColorTag {
        val h = ((hueDeg % 360.0) + 360.0) % 360.0
        return when {
            h < 40.0 || h >= 346.0 -> OklabColorTag.RED
            h < 78.0 -> OklabColorTag.EMBER_ORANGE
            h < 122.0 -> OklabColorTag.GOLD_YELLOW
            h < 175.0 -> OklabColorTag.GREEN
            h < 220.0 -> OklabColorTag.CYAN_TEAL
            h < 285.0 -> OklabColorTag.BLUE
            h < 320.0 -> OklabColorTag.PURPLE
            else -> OklabColorTag.PINK_MAGENTA
        }
    }

    private fun srgbToLinear(c: Double): Double =
        if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
}
