package com.sniperoftdm.emberfrost.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaExposureAndFocusEngineTest {

    @Test
    fun shutterAngle_180degAt24fpsMapsTo1Over48sAndDetectsFlickerAndGyroBlur() {
        val eval50 = ShutterAngleController.evaluate(
            angleDeg = 180f,
            fps = 24f,
            mainsHz = MainsFrequencyHz.HZ_50,
            focalLengthPx = 3000f,
            omegaRmsRadSec = 0.05
        )
        assertEquals(20_833_333L, eval50.exposureTimeNs)
        assertEquals("1/48s", eval50.exposureFractionLabel)
        // 1/48s at 50Hz mains (1/100s half-cycle) is ~2.083 cycles -> triggers flicker warning!
        assertFalse(eval50.isFlickerSafe)
        // 3000 * 0.05 * 0.02083 = 3.125 px > 1.5 px -> handheld blur warning!
        assertTrue(eval50.isHandheldBlurWarning)

        // 172.8 deg at 24fps = exact 1/50s = 2 half-cycles of 50Hz -> flicker-safe!
        val evalSafe = ShutterAngleController.evaluate(
            angleDeg = 172.8f,
            fps = 24f,
            mainsHz = MainsFrequencyHz.HZ_50,
            focalLengthPx = 3000f,
            omegaRmsRadSec = 0.005
        )
        assertTrue(evalSafe.isFlickerSafe)
        assertFalse(evalSafe.isHandheldBlurWarning)
    }

    @Test
    fun meteringRegionBuilder_buildsSpotCenterAndMatrixRegions() {
        val spot = MeteringRegionBuilder.buildNormalizedRegions(MeteringMode.SPOT, 0.3f, 0.7f)
        assertEquals(1, spot.size)
        assertTrue((spot[0].right - spot[0].left) < 0.15f)

        val center = MeteringRegionBuilder.buildNormalizedRegions(MeteringMode.CENTER_WEIGHTED)
        assertEquals(2, center.size)
        assertTrue(center[0].weight > center[1].weight)

        val matrix = MeteringRegionBuilder.buildNormalizedRegions(MeteringMode.MATRIX)
        assertEquals(1, matrix.size)
        assertEquals(0f, matrix[0].left, 1e-4f)
        assertEquals(1f, matrix[0].right, 1e-4f)
    }

    @Test
    fun afRackFocusController_smoothHermiteEasingAndReversePull() {
        val preset = AfRackFocusPreset(
            pointADiopters = 0.5f,
            pointBDiopters = 4.5f,
            durationSec = 2.0f,
            easing = RackFocusEasing.SMOOTH_HERMITE
        )
        val start = AfRackFocusController.samplePull(preset, elapsedSec = 0f)
        val mid = AfRackFocusController.samplePull(preset, elapsedSec = 1.0f)
        val quarter = AfRackFocusController.samplePull(preset, elapsedSec = 0.5f)
        val end = AfRackFocusController.samplePull(preset, elapsedSec = 2.0f)

        assertEquals(0.5f, start.diopters, 1e-4f)
        assertEquals(2.5f, mid.diopters, 1e-4f)
        assertEquals(4.5f, end.diopters, 1e-4f)
        assertTrue(end.completed)
        // Hermite S-curve at t=0.25 is 3*(1/16) - 2*(1/64) = 0.15625 (< linear 0.25)
        assertTrue(quarter.diopters < 1.5f)
    }

    @Test
    fun longExposureEngine_capsToHardwareCeilingAndValidatesDarkFrameCriteria() {
        val capped = LongExposureEngine.clampRequestedLongExposureNs(
            requestedSec = 60f,
            hardwareExposureMaxNs = 30_000_000_000L,
            hardwareMaxFrameDurationNs = 32_000_000_000L
        )
        assertEquals(30_000_000_000L, capped)

        val light = DarkFrameCaptureMeta(iso = 800, exposureTimeNs = 15_000_000_000L, temperatureC = 31.0f)
        assertEquals(
            DarkFrameValidationStatus.MATCHED,
            LongExposureEngine.validateDarkFrameMatch(light, light.copy(temperatureC = 33.4f))
        )
        assertEquals(
            DarkFrameValidationStatus.TEMPERATURE_MISMATCH,
            LongExposureEngine.validateDarkFrameMatch(light, light.copy(temperatureC = 34.5f))
        )
        assertEquals(
            DarkFrameValidationStatus.ISO_MISMATCH,
            LongExposureEngine.validateDarkFrameMatch(light, light.copy(iso = 1600))
        )
    }

    @Test
    fun lightTrailAccumulator_maxBrightenPreservesPeaksAndLinearMeanAverages() {
        val maxAcc = LightTrailCompositeAccumulator(2, 2, LightTrailCompositeMode.MAX_BRIGHTEN)
        val f1 = FloatArray(12) { 0.2f }.apply { this[0] = 0.9f }
        val f2 = FloatArray(12) { 0.2f }.apply { this[3] = 0.85f }
        maxAcc.pushLinearFrame(f1)
        maxAcc.pushLinearFrame(f2)
        val outMax = maxAcc.snapshotLinearRgb()
        assertEquals(0.9f, outMax[0], 1e-5f)
        assertEquals(0.85f, outMax[3], 1e-5f)

        val meanAcc = LightTrailCompositeAccumulator(2, 2, LightTrailCompositeMode.LINEAR_MEAN)
        meanAcc.pushLinearFrame(FloatArray(12) { 0.2f })
        meanAcc.pushLinearFrame(FloatArray(12) { 0.6f })
        assertEquals(0.4f, meanAcc.snapshotLinearRgb()[0], 1e-5f)
    }

    @Test
    fun planckianWbSolver_d65IsNeutralAndEyedropperRecoversWarmCast() {
        val d65 = PlanckianWhiteBalanceSolver.kelvinDuvToCameraRggbGains(6500f, 0f)
        assertEquals(1.0f, d65[0], 0.02f)
        assertEquals(1.0f, d65[1], 0.02f)
        assertEquals(1.0f, d65[3], 0.02f)

        // Warm tungsten neutral card looks orange (high R, low B) -> eyedropper solves low Kelvin (< 4200K)
        val tungsten = PlanckianWhiteBalanceSolver.sampleNeutralPatch(0.85f, 0.56f, 0.28f)
        assertTrue("Expected warm Kelvin < 4200K, got ${tungsten.kelvin}", tungsten.kelvin < 4200)
        assertTrue("Blue gain must exceed red gain to neutralize warm light", tungsten.rggbGains[3] > tungsten.rggbGains[0])
    }

    @Test
    fun contrastAfQualityMeter_ranksSharpCheckerboardAboveBlurredFrame() {
        val w = 64
        val h = 64
        val sharp = ByteArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (((x / 2) + (y / 2)) % 2 == 0) 220.toByte() else 35.toByte()
        }
        val flat = ByteArray(w * h) { 128.toByte() }

        val meter = ContrastAfQualityMeter()
        val rSharp = meter.analyzeLumaRoi(sharp, w, h)
        val rFlat = meter.analyzeLumaRoi(flat, w, h)

        assertTrue(rSharp.rawLaplacianVariance > rFlat.rawLaplacianVariance + 100f)
        assertTrue(rSharp.isAtPeakFocus)
        assertFalse(rFlat.isAtPeakFocus)
    }
}
