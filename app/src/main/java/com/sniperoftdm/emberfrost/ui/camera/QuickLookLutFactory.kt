package com.sniperoftdm.emberfrost.ui.camera

import kotlin.math.pow

/**
 * Generates analytical 17^3 RGBA16F preview LUTs for live 60 FPS viewfinder previewing
 * (uploading cleanly via PreviewLutRenderer.uploadLutRgba16f). Pair-fitted 33^3 .cube/.eflut
 * files produced by tools-pc override these whenever loaded.
 */
object QuickLookLutFactory {

    const val PREVIEW_LUT_SIZE = 17
    private const val HALF_ONE: Short = 0x3C00

    fun buildRgba16fForPreset(presetId: String): ShortArray {
        val s = PREVIEW_LUT_SIZE
        val out = ShortArray(s * s * s * 4)
        var idx = 0
        for (bi in 0 until s) {
            val b0 = bi.toFloat() / (s - 1).toFloat()
            for (gi in 0 until s) {
                val g0 = gi.toFloat() / (s - 1).toFloat()
                for (ri in 0 until s) {
                    val r0 = ri.toFloat() / (s - 1).toFloat()
                    val (r, g, b) = applyPresetTransform(presetId, r0, g0, b0)
                    out[idx++] = floatToHalfBits(r.coerceIn(0f, 1f))
                    out[idx++] = floatToHalfBits(g.coerceIn(0f, 1f))
                    out[idx++] = floatToHalfBits(b.coerceIn(0f, 1f))
                    out[idx++] = HALF_ONE
                }
            }
        }
        return out
    }

    private fun applyPresetTransform(id: String, r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val shadowW = (1f - luma).pow(1.6f)
        val highW = luma.pow(1.4f)
        return when (id) {
            "l1_ember_frost" -> {
                // Matte black lift + cobalt-indigo shadows + warm crimson-amber highlights
                val rOut = (r * 0.96f + 0.025f) + highW * 0.14f - shadowW * 0.06f
                val gOut = (g * 0.95f + 0.025f) + highW * 0.04f - shadowW * 0.02f
                val bOut = (b * 0.96f + 0.035f) + shadowW * 0.15f - highW * 0.08f
                Triple(rOut, gOut, bOut)
            }
            "l2_night_city" -> {
                // Midnight indigo shadows + crimson-magenta bloom + teal mid-greens
                val rOut = r * 1.04f + highW * 0.12f - shadowW * 0.04f
                val gOut = g * 0.92f + (1f - kotlin.math.abs(luma - 0.45f) * 2f).coerceAtLeast(0f) * 0.05f
                val bOut = b * 1.08f + shadowW * 0.14f
                Triple(rOut, gOut, bOut)
            }
            "cobalt_matte" -> {
                val rOut = r * 0.88f + 0.04f
                val gOut = g * 0.94f + 0.045f
                val bOut = b * 1.08f + 0.07f
                Triple(rOut, gOut, bOut)
            }
            "amber_tungsten" -> {
                val rOut = r * 1.10f + 0.03f
                val gOut = g * 1.01f + 0.015f
                val bOut = b * 0.84f
                Triple(rOut, gOut, bOut)
            }
            else -> Triple(r, g, b)
        }
    }

    private fun floatToHalfBits(f: Float): Short {
        val bits = java.lang.Float.floatToRawIntBits(f.coerceIn(0f, 65504f))
        val sign = (bits ushr 16) and 0x8000
        val exp = ((bits ushr 23) and 0xFF) - 112
        val mant = (bits ushr 13) and 0x03FF
        return when {
            exp <= 0 -> sign.toShort()
            exp >= 31 -> (sign or 0x7BFF).toShort()
            else -> (sign or (exp shl 10) or mant).toShort()
        }
    }
}
