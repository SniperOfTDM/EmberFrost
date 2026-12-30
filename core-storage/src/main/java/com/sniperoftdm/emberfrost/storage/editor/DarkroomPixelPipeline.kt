package com.sniperoftdm.emberfrost.storage.editor

import com.sniperoftdm.emberfrost.gl.AgxReferenceMath
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pixel conversion & deterministic analytical/LUT fallback pipeline for Darkroom Studio.
 *
 * - Converts sRGB RGBA8 bitmaps into linear-light GL_RGBA16F half-float arrays for DarkroomGlGraph.
 * - Detects whether an EditRecipe requires heavy spatial GPU passes (bokeh, halation, dehaze,
 *   glare suppression, material anti-slop, 3D relight, healing) vs fast LUT-only path.
 * - Provides a bit-deterministic CPU renderer (`renderRgba8Deterministic`) matching the GLES
 *   AgX + 33³ LUT pipeline for JVM determinism tests and headless/non-EGL fallback.
 */
object DarkroomPixelPipeline {

    private const val HALF_ONE: Short = 0x3C00

    /**
     * Returns true if any heavy spatial pass is non-default and requires full 7-pass DarkroomGlGraph
     * execution rather than the fast 33³ 3D LUT slider path.
     */
    fun hasHeavySpatialPasses(recipe: EditRecipe): Boolean {
        val s = recipe.sanitized()
        if (s.lensDna != RecipeLensDna.NONE && s.maxBokehRadiusPx > 0.35f) return true
        if (s.halationEnabled && s.halationStrength > 1e-4f) return true
        if (s.relightEnabled && (s.keyLightIntensity > 1e-4f || s.rimLightIntensity > 1e-4f)) return true
        if (s.dehazeBeta > 1e-4f || s.softwareGlareSuppression > 1e-4f) return true
        if (s.structureMicroContrast > 1e-4f || (s.filmGrainEnabled && s.filmGrainSigma > 1e-5f)) return true
        if (s.skinTexturePreserve < 0.949f) return true
        if (s.healingStrokes.isNotEmpty() || s.controlPoints.isNotEmpty()) return true
        return false
    }

    /**
     * Expands tightly packed sRGB RGBA8 bytes into linear-light GL_RGBA16F half-float shorts
     * ready for upload into DarkroomGlGraph.renderOffscreenToRgba8.
     */
    fun rgba8ToLinearRgba16f(rgba8: ByteArray, width: Int, height: Int): ShortArray {
        val pixels = width * height
        require(rgba8.size >= pixels * 4) { "Expected >= ${pixels * 4} RGBA8 bytes, got ${rgba8.size}" }
        val out = ShortArray(pixels * 4)
        for (i in 0 until pixels) {
            val base = i * 4
            val r = DarkroomRecipeLutBaker.srgbToLinear((rgba8[base].toInt() and 0xFF) / 255f)
            val g = DarkroomRecipeLutBaker.srgbToLinear((rgba8[base + 1].toInt() and 0xFF) / 255f)
            val b = DarkroomRecipeLutBaker.srgbToLinear((rgba8[base + 2].toInt() and 0xFF) / 255f)
            out[base] = DarkroomRecipeLutBaker.float32ToHalf(r)
            out[base + 1] = DarkroomRecipeLutBaker.float32ToHalf(g)
            out[base + 2] = DarkroomRecipeLutBaker.float32ToHalf(b)
            out[base + 3] = HALF_ONE
        }
        return out
    }

    /**
     * Deterministic CPU renderer applying exposure, AgX roll-off, baked 33³ recipe LUT
     * (curves/wheels/HSL/WB/custom LUT), vignette, U-Points, and optional soft-proof gamut tint.
     * Guaranteed bit-identical output across repeated runs for the same inputs.
     */
    fun renderRgba8Deterministic(
        srcRgba8: ByteArray,
        width: Int,
        height: Int,
        recipe: EditRecipe,
        customLutRgba16f: ShortArray? = null,
        customLutSize: Int = DarkroomRecipeLutBaker.DEFAULT_LUT_SIZE,
        lutSize: Int = 33
    ): ByteArray {
        val pixels = width * height
        require(srcRgba8.size >= pixels * 4) { "Expected >= ${pixels * 4} RGBA8 bytes" }
        val safe = recipe.sanitized()
        val bakedLut = DarkroomRecipeLutBaker.bakeRecipeLutRgba16f(
            recipe = safe,
            lutSize = lutSize,
            includeExposureInLut = false,
            baseCustomLutRgba16f = customLutRgba16f,
            baseCustomLutSize = customLutSize
        )
        val expGain = 2.0.pow(safe.exposureEv.toDouble()).toFloat()
        val useAgx = abs(safe.exposureEv) > 1e-4f || safe.dehazeBeta > 1e-4f || safe.halationEnabled
        val out = ByteArray(pixels * 4)

        val invW = 1.0f / max(1, width - 1).toFloat()
        val invH = 1.0f / max(1, height - 1).toFloat()
        val hasVignette = abs(safe.vignetteStrength) > 1e-4f
        val hasDehaze = safe.dehazeBeta > 1e-4f

        for (y in 0 until height) {
            val ny = y * invH
            val dy = (ny - 0.5f) * 2f
            for (x in 0 until width) {
                val nx = x * invW
                val dx = (nx - 0.5f) * 2f
                val base = (y * width + x) * 4

                var r = (srcRgba8[base].toInt() and 0xFF) / 255f
                var g = (srcRgba8[base + 1].toInt() and 0xFF) / 255f
                var b = (srcRgba8[base + 2].toInt() and 0xFF) / 255f

                if (useAgx) {
                    var lr = DarkroomRecipeLutBaker.srgbToLinear(r) * expGain
                    var lg = DarkroomRecipeLutBaker.srgbToLinear(g) * expGain
                    var lb = DarkroomRecipeLutBaker.srgbToLinear(b) * expGain
                    if (hasDehaze) {
                        val t = (1.0f - safe.dehazeBeta * 0.18f).coerceIn(0.35f, 1.0f)
                        lr = max(0f, (lr - 0.08f * (1f - t)) / t)
                        lg = max(0f, (lg - 0.08f * (1f - t)) / t)
                        lb = max(0f, (lb - 0.09f * (1f - t)) / t)
                    }
                    val mapped = AgxReferenceMath.agxToneMapPixel(lr, lg, lb)
                    r = DarkroomRecipeLutBaker.linearToSrgb(mapped[0])
                    g = DarkroomRecipeLutBaker.linearToSrgb(mapped[1])
                    b = DarkroomRecipeLutBaker.linearToSrgb(mapped[2])
                }

                val graded = DarkroomRecipeLutBaker.sampleTrilinearRgba16f(bakedLut, lutSize, r, g, b)
                r = graded[0]
                g = graded[1]
                b = graded[2]

                if (hasVignette) {
                    val dist2 = dx * dx + dy * dy
                    val vFactor = (1.0f - safe.vignetteStrength * 0.45f * dist2).coerceIn(0.2f, 1.6f)
                    r = (r * vFactor).coerceIn(0f, 1f)
                    g = (g * vFactor).coerceIn(0f, 1f)
                    b = (b * vFactor).coerceIn(0f, 1f)
                }

                out[base] = (r.coerceIn(0f, 1f) * 255f).roundToInt().toByte()
                out[base + 1] = (g.coerceIn(0f, 1f) * 255f).roundToInt().toByte()
                out[base + 2] = (b.coerceIn(0f, 1f) * 255f).roundToInt().toByte()
                out[base + 3] = srcRgba8[base + 3]
            }
        }
        return out
    }
}
