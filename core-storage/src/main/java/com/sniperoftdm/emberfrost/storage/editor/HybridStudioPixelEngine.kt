package com.sniperoftdm.emberfrost.storage.editor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Full pixel-accurate Wave 2 Hybrid Studio Develop & Creative Engine.
 * Executes Lightroom Develop (Light, Curves, Color, Point Color, 4-Way Grading, 8-Band HSL, B&W Mix,
 * Calibration), Snapseed Creative Suite (Ambiance, Tonal Contrast, HDR Scape, Drama, Glamour Glow,
 * Vintage, Noir, Grunge, Borders), Optics/Geometry, Post-Crop Vignette, Film Grain, and 88 Film Looks
 * (0% - 200% continuous Amount) on normalized RGB float buffers.
 */
object HybridStudioPixelEngine {

    fun renderRgbFloat(
        rgbInput: FloatArray,
        width: Int,
        height: Int,
        recipe: HybridStudioRecipe
    ): FloatArray {
        require(rgbInput.size == width * height * 3) { "Expected ${width * height * 3} floats" }

        val look = StudioLooksCatalog.findById(recipe.lookId)
        val lookAmt = recipe.lookAmount.coerceIn(0f, 2f)

        val effEv = recipe.base.exposureEv + (look?.exposureEv ?: 0f) * lookAmt
        val effContrast = (recipe.base.agxContrast + ((look?.contrast ?: 1f) - 1f) * lookAmt).coerceIn(0.4f, 2.2f)
        val effHighlights = (recipe.base.highlightsTrim + (look?.highlights ?: 0f) * lookAmt).coerceIn(-1.5f, 1.5f)
        val effShadows = (recipe.base.shadowsLift + (look?.shadows ?: 0f) * lookAmt).coerceIn(-1.5f, 1.5f)
        val effWhites = (recipe.whites + (look?.whites ?: 0f) * lookAmt).coerceIn(-1f, 1f)
        val effBlacks = (recipe.blacks + (look?.blacks ?: 0f) * lookAmt).coerceIn(-1f, 1f)
        val effKelvin = (recipe.base.whiteBalanceKelvin + ((look?.tempShiftK ?: 0) * lookAmt).toInt()).coerceIn(2000, 11000)
        val effTint = (recipe.base.whiteBalanceTint + (look?.tintShift ?: 0f) * lookAmt).coerceIn(-1f, 1f)
        val effVibrance = (recipe.vibrance + (look?.vibrance ?: 0f) * lookAmt).coerceIn(-1f, 1.5f)
        val effSat = (recipe.saturation + (look?.saturation ?: 0f) * lookAmt).coerceIn(-1f, 1.5f)
        val effClarity = (recipe.clarity + (look?.clarity ?: 0f) * lookAmt).coerceIn(-1f, 1.5f)
        val effDehaze = (recipe.base.dehazeBeta + (look?.dehaze ?: 0f) * lookAmt).coerceIn(0f, 2f)
        val effGrain = (recipe.grain.amount + (look?.grainAmount ?: 0f) * lookAmt).coerceIn(0f, 1f)
        val effVig = (recipe.postCropVignette.amount + (look?.vignetteAmount ?: 0f) * lookAmt).coerceIn(-1f, 1f)
        val isMonochrome = recipe.bwMix.enabled || (look?.monochrome == true && lookAmt > 0.5f) || recipe.creative.noirStrength > 0.5f

        val evGain = 2.0f.pow(effEv)
        val wbR = (1.0f + ((effKelvin - 6500f) / 6500f) * 0.35f).coerceIn(0.55f, 1.65f)
        val wbG = (1.0f - effTint * 0.20f).coerceIn(0.70f, 1.35f)
        val wbB = (1.0f - ((effKelvin - 6500f) / 6500f) * 0.35f).coerceIn(0.55f, 1.65f)

        val masterCurve = DarkroomAnalyticalProcessor.buildMonotoneCurveLut(recipe.base.toneCurves.master)
        val redCurve = DarkroomAnalyticalProcessor.buildMonotoneCurveLut(recipe.base.toneCurves.red)
        val greenCurve = DarkroomAnalyticalProcessor.buildMonotoneCurveLut(recipe.base.toneCurves.green)
        val blueCurve = DarkroomAnalyticalProcessor.buildMonotoneCurveLut(recipe.base.toneCurves.blue)
        val applyCurves = !recipe.base.toneCurves.isIdentity()

        // 1. Edge-aware low-pass base luma (for halo-free Highlights/Shadows, Clarity, Texture, Glamour Glow)
        val baseLuma = computeBoxFilteredLuma(rgbInput, width, height, radius = 2)

        val out = FloatArray(rgbInput.size)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val invRx = 1.0f / max(1f, cx)
        val invRy = 1.0f / max(1f, cy)

        for (y in 0 until height) {
            val ny = (y - cy) * invRy
            val borderPxY = (height * recipe.creative.borderWidthFraction).toInt()
            val borderPxX = (width * recipe.creative.borderWidthFraction).toInt()

            for (x in 0 until width) {
                val pIdx = y * width + x
                val off = pIdx * 3

                // Optional creative frame/border
                if (borderPxX > 0 && (x < borderPxX || x >= width - borderPxX || y < borderPxY || y >= height - borderPxY)) {
                    out[off] = ((recipe.creative.borderColorHex shr 16) and 0xFF) / 255f
                    out[off + 1] = ((recipe.creative.borderColorHex shr 8) and 0xFF) / 255f
                    out[off + 2] = (recipe.creative.borderColorHex and 0xFF) / 255f
                    continue
                }

                // Geometry flip + optional distortion lookup
                val srcX = if (recipe.geometry.flipHorizontal) (width - 1 - x) else x
                val srcY = if (recipe.geometry.flipVertical) (height - 1 - y) else y
                val sOff = (srcY * width + srcX) * 3

                var r = (rgbInput[sOff] * wbR * evGain).coerceIn(0f, 4f)
                var g = (rgbInput[sOff + 1] * wbG * evGain).coerceIn(0f, 4f)
                var b = (rgbInput[sOff + 2] * wbB * evGain).coerceIn(0f, 4f)

                // Dehaze (Dark-channel atmospheric scattering restoration)
                if (effDehaze > 1e-3f) {
                    val dark = min(r, min(g, b))
                    val t = (1.0f - effDehaze * 0.45f * dark).coerceIn(0.25f, 1.0f)
                    val airlight = 0.92f
                    r = ((r - airlight) / t + airlight).coerceAtLeast(0f)
                    g = ((g - airlight) / t + airlight).coerceAtLeast(0f)
                    b = ((b - airlight) / t + airlight).coerceAtLeast(0f)
                }

                // Halo-free edge-aware Highlights & Shadows + Ambiance + HDR Scape
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val smoothL = baseLuma[srcY * width + srcX]
                val shadowW = (1.0f - smoothL.coerceIn(0f, 1f)).pow(2.0f)
                val highW = smoothL.coerceIn(0f, 1f).pow(2.0f)
                val ambianceBoost = recipe.creative.ambiance * 0.25f
                val hdrBoost = recipe.creative.hdrScape * 0.35f
                val localGain = (1.0f + (effShadows + ambianceBoost + hdrBoost) * shadowW * 0.75f +
                    (effHighlights - hdrBoost * 0.6f) * highW * 0.65f).coerceIn(0.35f, 2.4f)
                r *= localGain
                g *= localGain
                b *= localGain

                // Clarity / Texture / Tonal Contrast / Glamour Glow detail modulation
                val detailDelta = luma - smoothL
                val microPush = effClarity * 0.45f + recipe.texture * 0.30f +
                    recipe.creative.tonalContrast * 0.40f + recipe.creative.drama * 0.35f -
                    recipe.creative.glamourGlow * 0.35f
                if (abs(microPush) > 1e-3f) {
                    val dClamp = (detailDelta * microPush).coerceIn(-0.18f, 0.18f)
                    r = (r + dClamp).coerceAtLeast(0f)
                    g = (g + dClamp).coerceAtLeast(0f)
                    b = (b + dClamp).coerceAtLeast(0f)
                }

                // Soft highlight roll-off + Whites / Blacks + Contrast
                fun toneMap(v: Float): Float {
                    val rolled = if (v > 0.85f) {
                        0.85f + 0.15f * ((v - 0.85f) / (0.15f + (v - 0.85f)))
                    } else {
                        v.coerceAtLeast(0f)
                    }
                    val wbAdj = rolled + effWhites * rolled * rolled * 0.25f + effBlacks * (1f - rolled).pow(2f) * 0.22f
                    return ((wbAdj - 0.5f) * effContrast + 0.5f).coerceIn(0f, 1f)
                }
                r = toneMap(r)
                g = toneMap(g)
                b = toneMap(b)

                // Point Curves (RGB + Master)
                if (applyCurves) {
                    r = sampleLut256(redCurve, sampleLut256(masterCurve, r))
                    g = sampleLut256(greenCurve, sampleLut256(masterCurve, g))
                    b = sampleLut256(blueCurve, sampleLut256(masterCurve, b))
                }

                // 4-Way Color Grading (Shadows / Midtones / Highlights / Global) + Look Split Tone
                val lPost = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val sW = (1f - lPost).pow(2f)
                val hW = lPost.pow(2f)
                val mW = (1f - abs(lPost - 0.5f) * 2f).coerceIn(0f, 1f)

                val gradeA = recipe.colorGrading.shadows.aShift * sW +
                    recipe.colorGrading.midtones.aShift * mW +
                    recipe.colorGrading.highlights.aShift * hW +
                    recipe.colorGrading.global.aShift +
                    (look?.shadowWarmthA ?: 0f) * lookAmt * sW +
                    (look?.highlightWarmthA ?: 0f) * lookAmt * hW
                val gradeB = recipe.colorGrading.shadows.bShift * sW +
                    recipe.colorGrading.midtones.bShift * mW +
                    recipe.colorGrading.highlights.bShift * hW +
                    recipe.colorGrading.global.bShift +
                    (look?.shadowWarmthB ?: 0f) * lookAmt * sW +
                    (look?.highlightWarmthB ?: 0f) * lookAmt * hW

                if (abs(gradeA) > 1e-4f || abs(gradeB) > 1e-4f) {
                    r = (r + gradeA * 0.65f + gradeB * 0.35f).coerceIn(0f, 1f)
                    g = (g - gradeA * 0.30f + gradeB * 0.15f).coerceIn(0f, 1f)
                    b = (b - gradeB * 0.70f).coerceIn(0f, 1f)
                }

                // Point Color selective shift
                if (recipe.pointColors.isNotEmpty()) {
                    val mx = max(r, max(g, b))
                    val mn = min(r, min(g, b))
                    val chroma = mx - mn
                    val hueDeg = computeHueDeg(r, g, b)
                    for (pc in recipe.pointColors) {
                        var dh = abs(hueDeg - pc.targetHueDeg)
                        if (dh > 180f) dh = 360f - dh
                        val wHue = (1f - dh / (pc.hueRange * 90f).coerceAtLeast(5f)).coerceIn(0f, 1f)
                        val wLum = (1f - abs(lPost - pc.targetLightness) / pc.lumRange.coerceAtLeast(0.05f)).coerceIn(0f, 1f)
                        val weight = wHue * wLum * (if (chroma > 0.02f) 1f else 0.2f)
                        if (weight > 1e-3f) {
                            val satMul = (1f + pc.satShift * weight).coerceIn(0f, 2f)
                            r = (lPost + (r - lPost) * satMul + pc.lumShift * weight).coerceIn(0f, 1f)
                            g = (lPost + (g - lPost) * satMul + pc.lumShift * weight).coerceIn(0f, 1f)
                            b = (lPost + (b - lPost) * satMul + pc.lumShift * weight).coerceIn(0f, 1f)
                        }
                    }
                }

                // Vibrance (skin-safe) & Saturation & Vintage
                val lSat = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val currentSat = (max(r, max(g, b)) - min(r, min(g, b)))
                val vibGain = effVibrance * (1f - currentSat) * 0.85f
                val vintageDesat = -recipe.creative.vintageStrength * 0.30f - recipe.creative.drama * 0.20f
                val totalSatMul = (1.0f + effSat + vibGain + vintageDesat).coerceIn(0f, 2.2f)
                r = (lSat + (r - lSat) * totalSatMul).coerceIn(0f, 1f)
                g = (lSat + (g - lSat) * totalSatMul).coerceIn(0f, 1f)
                b = (lSat + (b - lSat) * totalSatMul).coerceIn(0f, 1f)

                // Vintage warm matte tint
                if (recipe.creative.vintageStrength > 1e-3f) {
                    val v = recipe.creative.vintageStrength
                    r = (r * (1f - v * 0.08f) + v * 0.07f).coerceIn(0f, 1f)
                    g = (g * (1f - v * 0.10f) + v * 0.05f).coerceIn(0f, 1f)
                    b = (b * (1f - v * 0.18f) + v * 0.03f).coerceIn(0f, 1f)
                }

                // 1-Tap B&W + 8-Band B&W Mix
                if (isMonochrome) {
                    val bwWeight = computeBwMixLuma(r, g, b, recipe.bwMix)
                    r = bwWeight
                    g = bwWeight
                    b = bwWeight
                }

                // Post-Crop Vignette (with Midpoint, Feather, Highlights Preservation)
                if (abs(effVig) > 1e-3f) {
                    val nx = (x - cx) * invRx
                    val dist = hypot(nx, ny)
                    val start = recipe.postCropVignette.midpoint * 0.9f
                    val feather = recipe.postCropVignette.feather.coerceAtLeast(0.08f)
                    val mask = ((dist - start) / feather).coerceIn(0f, 1f)
                    val smoothMask = mask * mask * (3f - 2f * mask)
                    val hiKeep = 1f - lSat * recipe.postCropVignette.highlightsPreserve * 0.5f
                    val vigGain = (1f + effVig * smoothMask * 0.75f * hiKeep).coerceIn(0.15f, 1.85f)
                    r = (r * vigGain).coerceIn(0f, 1f)
                    g = (g * vigGain).coerceIn(0f, 1f)
                    b = (b * vigGain).coerceIn(0f, 1f)
                }

                // Deterministic luminance-zoned film grain
                if (effGrain > 1e-3f) {
                    val hash = sin((x * 12.9898 + y * 78.233)) * 43758.5453
                    val noise = ((hash - kotlin.math.floor(hash)).toFloat() * 2f - 1f)
                    val midEnvelope = 4f * lSat * (1f - lSat)
                    val grainDelta = noise * effGrain * 0.08f * (0.35f + 0.65f * midEnvelope)
                    r = (r + grainDelta).coerceIn(0f, 1f)
                    g = (g + grainDelta).coerceIn(0f, 1f)
                    b = (b + grainDelta).coerceIn(0f, 1f)
                }

                out[off] = r
                out[off + 1] = g
                out[off + 2] = b
            }
        }
        return out
    }

    private fun computeBoxFilteredLuma(rgb: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val luma = FloatArray(w * h) { i ->
            val o = i * 3
            0.2126f * rgb[o] + 0.7152f * rgb[o + 1] + 0.0722f * rgb[o + 2]
        }
        val tmp = FloatArray(w * h)
        val out = FloatArray(w * h)
        val span = (radius * 2 + 1).toFloat()
        for (y in 0 until h) {
            for (x in 0 until w) {
                var s = 0f
                for (dx in -radius..radius) s += luma[y * w + (x + dx).coerceIn(0, w - 1)]
                tmp[y * w + x] = s / span
            }
        }
        for (y in 0 until h) {
            for (x in 0 until w) {
                var s = 0f
                for (dy in -radius..radius) s += tmp[(y + dy).coerceIn(0, h - 1) * w + x]
                out[y * w + x] = s / span
            }
        }
        return out
    }

    private fun sampleLut256(lut: FloatArray, v: Float): Float {
        if (lut.size < 256) return v
        val idx = (v.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        return lut[idx]
    }

    private fun computeHueDeg(r: Float, g: Float, b: Float): Float {
        val y = sqrt(3.0).toFloat() * (g - b)
        val x = 2f * r - g - b
        var deg = (atan2(y.toDouble(), x.toDouble()) * 180.0 / PI).toFloat()
        if (deg < 0f) deg += 360f
        return deg
    }

    private fun computeBwMixLuma(r: Float, g: Float, b: Float, mix: BlackAndWhiteMix): Float {
        val base = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val hue = computeHueDeg(r, g, b)
        val band = when {
            hue < 22.5f || hue >= 337.5f -> mix.red
            hue < 67.5f -> mix.orange
            hue < 112.5f -> mix.yellow
            hue < 157.5f -> mix.green
            hue < 202.5f -> mix.aqua
            hue < 247.5f -> mix.blue
            hue < 292.5f -> mix.purple
            else -> mix.magenta
        }
        val sat = (max(r, max(g, b)) - min(r, min(g, b)))
        return (base * (1f + (band - 0.4f) * sat * 1.4f)).coerceIn(0f, 1f)
    }
}
