package com.sniperoftdm.emberfrost.storage.editor

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Bakes per-pixel color-only EditRecipe parameters (contrast, highlights/shadows, WB Kelvin/Tint,
 * Fritsch-Carlson tone curves, 3-way OKLab color wheels, 8-band OKLab HSL, and optional custom
 * 33³ LUT composition) into a single 33³ (35,937-sample) IEEE-754 RGBA16F 3D LUT.
 *
 * Used by both DarkroomGlGraph (Pass 6 M2 3D LUT) and the fast slider-preview LUT path so
 * slider changes bake at most 33³ samples once per edit instead of re-evaluating curves/HSL
 * per pixel on CPU.
 */
object DarkroomRecipeLutBaker {

    const val DEFAULT_LUT_SIZE = 33
    private const val HALF_ONE: Short = 0x3C00

    /**
     * Returns true when any color-grading LUT parameter in [recipe] is non-default.
     */
    fun needsColorLutBake(recipe: EditRecipe, customLutRgba16f: ShortArray? = null): Boolean {
        val s = recipe.sanitized()
        if (customLutRgba16f != null && s.lutStrength > 1e-4f) return true
        if (abs(s.agxContrast - 1.0f) > 1e-4f) return true
        if (abs(s.highlightsTrim) > 1e-4f || abs(s.shadowsLift) > 1e-4f) return true
        if (s.whiteBalanceKelvin != 6500 || abs(s.whiteBalanceTint) > 1e-4f) return true
        if (!s.toneCurves.isIdentity()) return true
        if (s.colorWheels != ThreeWayColorWheelsRecipe()) return true
        if (s.hslBins.values.any { abs(it.hueDeg) > 1e-3f || abs(it.saturation) > 1e-3f || abs(it.lightness) > 1e-3f }) return true
        return false
    }

    /**
     * Deterministically bakes [recipe] into a packed RGBA16F 3D LUT (size^3 * 4 shorts, R-fastest).
     * If [includeExposureInLut] is true (fast LUT-only preview), exposureEv is also baked into the LUT;
     * when feeding DarkroomGlGraph (where Pass 5 AgX already applies exposureEv), pass false.
     */
    fun bakeRecipeLutRgba16f(
        recipe: EditRecipe,
        lutSize: Int = DEFAULT_LUT_SIZE,
        includeExposureInLut: Boolean = false,
        baseCustomLutRgba16f: ShortArray? = null,
        baseCustomLutSize: Int = DEFAULT_LUT_SIZE
    ): ShortArray {
        val size = lutSize.coerceIn(2, 65)
        val s = recipe.sanitized()
        val total = size * size * size
        val out = ShortArray(total * 4)

        val masterCurve = DarkroomAnalyticalProcessor.buildMonotoneCurveLut(s.toneCurves.master)
        val redCurve = DarkroomAnalyticalProcessor.buildMonotoneCurveLut(s.toneCurves.red)
        val greenCurve = DarkroomAnalyticalProcessor.buildMonotoneCurveLut(s.toneCurves.green)
        val blueCurve = DarkroomAnalyticalProcessor.buildMonotoneCurveLut(s.toneCurves.blue)
        val hasCurves = !s.toneCurves.isIdentity()
        val hasWheelsOrHsl = s.colorWheels != ThreeWayColorWheelsRecipe() ||
            s.hslBins.values.any { abs(it.hueDeg) > 1e-3f || abs(it.saturation) > 1e-3f || abs(it.lightness) > 1e-3f }

        val expGain = if (includeExposureInLut) 2.0.pow(s.exposureEv.toDouble()).toFloat() else 1.0f
        val wbNorm = ((s.whiteBalanceKelvin - 6500) / 4500f).coerceIn(-0.65f, 0.65f)
        val wbR = (1.0f + 0.25f * wbNorm).coerceIn(0.45f, 1.8f)
        val wbG = (1.0f + 0.16f * s.whiteBalanceTint).coerceIn(0.6f, 1.5f)
        val wbB = (1.0f - 0.25f * wbNorm).coerceIn(0.45f, 1.8f)
        val contrast = s.agxContrast
        val highTrim = s.highlightsTrim
        val shadLift = s.shadowsLift
        val hasCustomLut = baseCustomLutRgba16f != null &&
            baseCustomLutRgba16f.size == baseCustomLutSize * baseCustomLutSize * baseCustomLutSize * 4 &&
            s.lutStrength > 1e-4f

        val invMax = 1.0f / (size - 1).toFloat()
        var dst = 0

        for (bi in 0 until size) {
            val b0 = bi * invMax
            for (gi in 0 until size) {
                val g0 = gi * invMax
                for (ri in 0 until size) {
                    val r0 = ri * invMax

                    // sRGB -> linear
                    var lr = srgbToLinear(r0) * expGain * wbR
                    var lg = srgbToLinear(g0) * expGain * wbG
                    var lb = srgbToLinear(b0) * expGain * wbB

                    // Highlights & shadows analytical lift/trim in linear space
                    if (abs(highTrim) > 1e-4f || abs(shadLift) > 1e-4f) {
                        val lum = (0.2126f * lr + 0.7152f * lg + 0.0722f * lb).coerceIn(0f, 4f)
                        val shadWeight = (1f - min(1f, lum * 2.5f)).let { it * it }
                        val highWeight = max(0f, (lum - 0.45f) / 0.55f).coerceIn(0f, 1f)
                        val gain = 2.0.pow((shadLift * 0.85 * shadWeight + highTrim * 0.85 * highWeight)).toFloat()
                        lr *= gain; lg *= gain; lb *= gain
                    }

                    // 3-Way OKLab wheels & 8-band OKLab HSL
                    if (hasWheelsOrHsl) {
                        val graded = DarkroomAnalyticalProcessor.gradePixelOklab(
                            lr.coerceIn(0f, 4f),
                            lg.coerceIn(0f, 4f),
                            lb.coerceIn(0f, 4f),
                            s.colorWheels,
                            s.hslBins
                        )
                        lr = graded[0]
                        lg = graded[1]
                        lb = graded[2]
                    }

                    // Back to sRGB for contrast pivot + Fritsch-Carlson curves
                    var sr = linearToSrgb(lr.coerceIn(0f, 1f))
                    var sg = linearToSrgb(lg.coerceIn(0f, 1f))
                    var sb = linearToSrgb(lb.coerceIn(0f, 1f))

                    if (abs(contrast - 1.0f) > 1e-4f) {
                        sr = ((sr - 0.5f) * contrast + 0.5f).coerceIn(0f, 1f)
                        sg = ((sg - 0.5f) * contrast + 0.5f).coerceIn(0f, 1f)
                        sb = ((sb - 0.5f) * contrast + 0.5f).coerceIn(0f, 1f)
                    }

                    if (hasCurves) {
                        sr = sampleCurve256(redCurve, sampleCurve256(masterCurve, sr))
                        sg = sampleCurve256(greenCurve, sampleCurve256(masterCurve, sg))
                        sb = sampleCurve256(blueCurve, sampleCurve256(masterCurve, sb))
                    }

                    // Optional composition with custom 33^3 Reinhard / Look DNA 3D LUT
                    if (hasCustomLut && baseCustomLutRgba16f != null) {
                        val sampled = sampleTrilinearRgba16f(baseCustomLutRgba16f, baseCustomLutSize, sr, sg, sb)
                        val t = s.lutStrength
                        sr = sr * (1f - t) + sampled[0] * t
                        sg = sg * (1f - t) + sampled[1] * t
                        sb = sb * (1f - t) + sampled[2] * t
                    }

                    out[dst++] = float32ToHalf(sr.coerceIn(0f, 1f))
                    out[dst++] = float32ToHalf(sg.coerceIn(0f, 1f))
                    out[dst++] = float32ToHalf(sb.coerceIn(0f, 1f))
                    out[dst++] = HALF_ONE
                }
            }
        }
        return out
    }

    /** Trilinearly samples an RGBA16F 3D LUT at normalized (r, g, b) in [0..1]. */
    fun sampleTrilinearRgba16f(lut: ShortArray, size: Int, r: Float, g: Float, b: Float): FloatArray {
        val maxIdx = (size - 1).toFloat()
        val rf = r.coerceIn(0f, 1f) * maxIdx
        val gf = g.coerceIn(0f, 1f) * maxIdx
        val bf = b.coerceIn(0f, 1f) * maxIdx

        val r0 = rf.toInt().coerceIn(0, size - 1)
        val g0 = gf.toInt().coerceIn(0, size - 1)
        val b0 = bf.toInt().coerceIn(0, size - 1)
        val r1 = (r0 + 1).coerceAtMost(size - 1)
        val g1 = (g0 + 1).coerceAtMost(size - 1)
        val b1 = (b0 + 1).coerceAtMost(size - 1)

        val dr = rf - r0
        val dg = gf - g0
        val db = bf - b0

        fun fetch(ri: Int, gi: Int, bi: Int, ch: Int): Float {
            val base = ((bi * size + gi) * size + ri) * 4 + ch
            return halfToFloat32(lut[base])
        }

        val res = FloatArray(3)
        for (ch in 0 until 3) {
            val c000 = fetch(r0, g0, b0, ch)
            val c100 = fetch(r1, g0, b0, ch)
            val c010 = fetch(r0, g1, b0, ch)
            val c110 = fetch(r1, g1, b0, ch)
            val c001 = fetch(r0, g0, b1, ch)
            val c101 = fetch(r1, g0, b1, ch)
            val c011 = fetch(r0, g1, b1, ch)
            val c111 = fetch(r1, g1, b1, ch)

            val c00 = c000 + (c100 - c000) * dr
            val c10 = c010 + (c110 - c010) * dr
            val c01 = c001 + (c101 - c001) * dr
            val c11 = c011 + (c111 - c011) * dr
            val c0 = c00 + (c10 - c00) * dg
            val c1 = c01 + (c11 - c01) * dg
            res[ch] = c0 + (c1 - c0) * db
        }
        return res
    }

    private fun sampleCurve256(lut: FloatArray, x: Float): Float {
        val pos = x.coerceIn(0f, 1f) * 255f
        val i0 = pos.toInt().coerceIn(0, 255)
        val i1 = (i0 + 1).coerceAtMost(255)
        val frac = pos - i0
        return lut[i0] * (1f - frac) + lut[i1] * frac
    }

    fun srgbToLinear(c: Float): Float {
        val v = c.coerceIn(0f, 1f)
        return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()
    }

    fun linearToSrgb(c: Float): Float {
        val v = c.coerceIn(0f, 1f)
        return if (v <= 0.0031308f) 12.92f * v else (1.055f * v.toDouble().pow(1.0 / 2.4).toFloat() - 0.055f)
    }

    /** Exact IEEE-754 float32 -> binary16 encoder (JVM portable, zero native dependency). */
    fun float32ToHalf(value: Float): Short {
        val bits = java.lang.Float.floatToRawIntBits(value)
        val sign = (bits ushr 16) and 0x8000
        var exp = ((bits ushr 23) and 0xFF) - 127 + 15
        var mant = bits and 0x007FFFFF
        return when {
            exp <= 0 -> {
                if (exp < -10) sign.toShort()
                else {
                    mant = (mant or 0x00800000) ushr (1 - exp)
                    (sign or ((mant + 0x00001000) ushr 13)).toShort()
                }
            }
            exp >= 31 -> (sign or 0x7C00).toShort()
            else -> (sign or (exp shl 10) or ((mant + 0x00001000) ushr 13)).toShort()
        }
    }

    /** Exact IEEE-754 binary16 -> float32 decoder (JVM portable). */
    fun halfToFloat32(half: Short): Float {
        val h = half.toInt() and 0xFFFF
        val sign = (h and 0x8000) shl 16
        val exp = (h ushr 10) and 0x1F
        val mant = h and 0x03FF
        val bits = when (exp) {
            0 -> {
                if (mant == 0) sign
                else {
                    var e = -14
                    var m = mant
                    while ((m and 0x0400) == 0) {
                        m = m shl 1
                        e--
                    }
                    m = m and 0x03FF
                    sign or ((e + 127) shl 23) or (m shl 13)
                }
            }
            31 -> sign or 0x7F800000 or (mant shl 13)
            else -> sign or ((exp - 15 + 127) shl 23) or (mant shl 13)
        }
        return java.lang.Float.intBitsToFloat(bits)
    }
}
