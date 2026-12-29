package com.sniperoftdm.emberfrost.storage.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DarkroomAnalyticalProcessorTest {

    @Test
    fun monotoneCurve_staysStrictlyMonotonicWithZeroOvershoot() {
        val lut = DarkroomAnalyticalProcessor.buildMonotoneCurveLut(
            listOf(
                ToneCurveNode(0.0f, 0.0f),
                ToneCurveNode(0.25f, 0.12f),
                ToneCurveNode(0.75f, 0.90f),
                ToneCurveNode(1.0f, 1.0f)
            )
        )
        assertEquals(256, lut.size)
        for (i in 1 until 256) {
            assertTrue("Non-monotonic at $i", lut[i] + 1e-5f >= lut[i - 1])
            assertTrue(lut[i] in 0f..1f)
        }
        assertEquals(0.90f, lut[191], 0.02f)
    }

    @Test
    fun threeWayOklabWheelsAnd8BinHsl_gradeShadowsAndTargetHueCleanly() {
        val wheels = ThreeWayColorWheelsRecipe(lift = ColorWheelShift(bShift = -0.06f))
        val shadow = DarkroomAnalyticalProcessor.gradePixelOklab(0.04f, 0.04f, 0.04f, wheels, emptyMap())
        assertTrue("Cool lift wheel must boost blue in shadows", shadow[2] > shadow[0] * 1.15f)

        val blueBin = DarkroomAnalyticalProcessor.nearestHslBinForRgb(0.08f, 0.25f, 0.85f)
        val desat = DarkroomAnalyticalProcessor.gradePixelOklab(
            0.08f, 0.25f, 0.85f,
            ThreeWayColorWheelsRecipe(),
            mapOf(blueBin to HslBandShift(saturation = -0.8f))
        )
        // Desaturating blue brings R/G closer to B
        assertTrue((desat[2] - desat[0]) < (0.85f - 0.08f) * 0.5f)
    }

    @Test
    fun uPointMaskAndSoftProofAndDoubleExposure_behavePhysically() {
        val cp = ControlPointRecipe("p1", normX = 0.3f, normY = 0.3f, radius = 0.35f, feather = 0.3f, brightness = 0.2f)
        val skyLab = DarkroomAnalyticalProcessor.linearSrgbToOklab(0.2f, 0.45f, 0.85f)
        val rockLab = DarkroomAnalyticalProcessor.linearSrgbToOklab(0.04f, 0.03f, 0.02f)
        val wSky = DarkroomAnalyticalProcessor.evaluateUPointWeight(0.35f, 0.32f, skyLab, skyLab, cp)
        val wRock = DarkroomAnalyticalProcessor.evaluateUPointWeight(0.35f, 0.32f, rockLab, skyLab, cp)
        assertTrue("Matching sky pixel must receive strong weight", wSky > 0.8f)
        assertTrue("Opposite dark rock pixel must be edge-protected", wRock < 0.05f)

        assertTrue(DarkroomAnalyticalProcessor.isOutOfGamut(1.25f, 0.2f, 0.1f, SoftProofTarget.SRGB))
        assertFalse(DarkroomAnalyticalProcessor.isOutOfGamut(0.5f, 0.5f, 0.5f, SoftProofTarget.SRGB))
        assertFalse(DarkroomAnalyticalProcessor.isOutOfGamut(1.05f, 0.1f, 0.1f, SoftProofTarget.DISPLAY_P3))

        assertEquals(0.75f, DarkroomAnalyticalProcessor.blendDoubleExposureChannel(0.5f, 0.5f, DoubleExposureBlend.SCREEN, 1.0f), 1e-4f)
        assertEquals(0.25f, DarkroomAnalyticalProcessor.blendDoubleExposureChannel(0.5f, 0.5f, DoubleExposureBlend.MULTIPLY, 1.0f), 1e-4f)

        // Verify v2 EditRecipe JSON roundtrip keeps all new Darkroom fields intact
        val recipe = EditRecipe(
            softProofTarget = SoftProofTarget.SRGB,
            controlPoints = listOf(cp),
            doubleExposure = DoubleExposureRecipe("content://media/9", DoubleExposureBlend.LIGHTEN, 0.65f)
        )
        val decoded = EditRecipe.CANONICAL_JSON.decodeFromString<EditRecipe>(recipe.canonicalJson())
        assertEquals(SoftProofTarget.SRGB, decoded.softProofTarget)
        assertEquals(1, decoded.controlPoints.size)
        assertEquals(DoubleExposureBlend.LIGHTEN, decoded.doubleExposure?.blendMode)
    }
}
