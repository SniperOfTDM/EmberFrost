package com.sniperoftdm.emberfrost.gl

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

enum class OpticalLensProfile(val shaderId: Int, val displayName: String) {
    NOCTILUX_50_F12(0, "50mm f/1.2 Noctilux"),
    GM_85_F14(1, "85mm f/1.4 GM"),
    CATS_EYE_VIGNETTE(2, "Cat's-Eye Optical Vignette"),
    HELIOS_44_2_SWIRL(3, "Helios 44-2 Petzval Swirl"),
    ANAMORPHIC_18X(4, "1.8× Anamorphic")
}

data class VirtualGlassParams(
    val lensProfile: OpticalLensProfile = OpticalLensProfile.NOCTILUX_50_F12,
    val focusDepth: Float = 0.7f,
    val maxBokehRadiusPx: Float = 18.0f,
    val numSamples: Int = 48,
    val catsEyeStrength: Float = 0.45f,
    val swirlStrength: Float = 0.55f,
    val halationThreshold: Float = 0.85f,
    val halationStrength: Float = 0.25f,
    val keyIntensity: Float = 0.0f,
    val rimIntensity: Float = 0.0f
)

data class MaterialDspParams(
    val skySigS: Float = 1.6f,
    val skySigR: Float = 0.08f,
    val skinTextureKeep: Float = 0.95f,
    val structureMicroContrast: Float = 0.0f,
    val haloClamp: Float = 0.08f,
    val grainStrength: Float = 0.0f
)

/**
 * N4 Parameters — strictly labeled as Software Specular Glare Suppression (never CPL).
 */
data class DehazeGlareParams(
    val dehazeBeta: Float = 0.0f,
    val transmissionFloor: Float = 0.15f,
    val softwareGlareSuppression: Float = 0.0f,
    val alphaDiffuse: Float = 0.15f
) {
    companion object {
        const val FEATURE_LABEL = "Depth-Scaled Dehaze & Software Glare Suppression"
    }
}

/**
 * CPU reference math matching shaders/n4_dehaze_glare.frag and shaders/m4_material_dsp.frag
 * for deterministic JVM unit verification.
 */
object OpticalShaderReferenceMath {

    private fun smoothstep(edge0: Double, edge1: Double, x: Double): Double {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    fun applyKoschmiederDehaze(
        rgbLin: DoubleArray,
        atmosphericLight: DoubleArray,
        dRel: Double,
        beta: Double,
        tMin: Double = 0.15
    ): DoubleArray {
        val zRel = 1.0 - dRel.coerceIn(0.0, 1.0)
        val t = max(tMin, exp(-beta * zRel))
        return DoubleArray(3) { c ->
            max(0.0, (rgbLin[c] - atmosphericLight[c]) / t + atmosphericLight[c])
        }
    }

    fun applySoftwareSpecularGlareSuppression(
        rgbLin: DoubleArray,
        waterPlusFoliageMask: Double,
        kGlare: Double,
        alphaDiffuse: Double = 0.15
    ): DoubleArray {
        val r = max(0.0, rgbLin[0])
        val g = max(0.0, rgbLin[1])
        val b = max(0.0, rgbLin[2])
        val cMin = min(r, min(g, b))
        val cMax = max(r, max(g, b))
        val chroma = cMax - cMin
        val satRatio = chroma / max(cMax, 1e-4)

        val wSpec = smoothstep(0.35, 0.08, satRatio) * smoothstep(0.25, 0.80, cMax)
        val sEst = wSpec * max(0.0, cMin - alphaDiffuse * chroma)
        val sub = kGlare.coerceIn(0.0, 1.0) * waterPlusFoliageMask.coerceIn(0.0, 1.0) * sEst
        return doubleArrayOf(max(0.0, r - sub), max(0.0, g - sub), max(0.0, b - sub))
    }

    fun luminanceZonedGrainEnvelope(yNorm: Double): Double {
        val y = yNorm.coerceIn(0.0, 1.0)
        return 4.0 * y * (1.0 - y)
    }
}
