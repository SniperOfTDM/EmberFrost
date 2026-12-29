package com.sniperoftdm.emberfrost.camera

import android.hardware.camera2.CameraCharacteristics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureOrchestrationUnitTest {

    @Test
    fun hdrM1Plan_scalesShutterFirstAndSpillsExcessToIso() {
        val recipe = BracketRecipe(
            evShort = -2.0,
            evMid = 0.0,
            evLong = 3.0,
            maxSharpShutterSec = 0.05,
            motionScore = 0.5,
            histogram = LumaHistogramStats(p05 = 10, p99 = 250, fClip = 0.15, fCrush = 0.25, meanY = 110.0)
        )
        val plan = CaptureModeOrchestrator.planBurst(
            mode = EmberfrostCaptureMode.HDR_M1,
            baseExposureNs = 10_000_000L, // 1/100s
            baseIso = 100,
            minExposureNs = 100_000L,
            maxExposureNs = 40_000_000L, // caps shutter at 4x (2 EV) -> remaining +1 EV spills to ISO
            minIso = 50,
            maxIso = 3200,
            bracketRecipe = recipe,
            supportsManualFocus = true,
            minFocusDistanceDiopters = 10f
        )

        assertEquals(3, plan.directives.size)
        assertEquals(1, plan.referenceIndex)
        assertNull(plan.fallbackReason)

        // Short (-2 EV) reduces shutter to 2.5 ms while keeping ISO 100
        assertEquals(2_500_000L, plan.directives[0].exposureNs)
        assertEquals(100, plan.directives[0].iso)

        // Mid (0 EV) preserves base exposure
        assertEquals(10_000_000L, plan.directives[1].exposureNs)
        assertEquals(100, plan.directives[1].iso)

        // Long (+3 EV = 8x): shutter hits 40 ms cap (4x), ISO doubles to 200 (2x)
        assertEquals(40_000_000L, plan.directives[2].exposureNs)
        assertEquals(200, plan.directives[2].iso)
    }

    @Test
    fun focusStackN2_sweepsNearToFarUnder400msAndFallsBackWithoutManualFocus() {
        val plan = CaptureModeOrchestrator.planBurst(
            mode = EmberfrostCaptureMode.FOCUS_STACK_N2,
            baseExposureNs = 150_000_000L, // 150 ms base would exceed 400 ms across 4 frames
            baseIso = 200,
            minExposureNs = 100_000L,
            maxExposureNs = 500_000_000L,
            minIso = 50,
            maxIso = 3200,
            bracketRecipe = null,
            supportsManualFocus = true,
            minFocusDistanceDiopters = 8.0f,
            nearDiopters = 4.0f,
            farDiopters = 0.0f,
            focusStackCount = 4
        )

        assertEquals(4, plan.directives.size)
        assertEquals(2, plan.referenceIndex)
        assertTrue("Spec N2 requires total focus sweep <= 400 ms", plan.expectedTotalDurationMs <= 400L)
        assertEquals(4.0f, plan.directives.first().focusDistanceDiopters ?: -1f, 1e-4f)
        assertEquals(0.0f, plan.directives.last().focusDistanceDiopters ?: -1f, 1e-4f)
        for (i in 0 until plan.directives.size - 1) {
            val curr = plan.directives[i].focusDistanceDiopters!!
            val next = plan.directives[i + 1].focusDistanceDiopters!!
            assertTrue("Focus diopters must sweep monotonically near->far", curr > next)
        }

        // Fixed-focus lens fallback
        val fallback = CaptureModeOrchestrator.planBurst(
            mode = EmberfrostCaptureMode.FOCUS_STACK_N2,
            baseExposureNs = 10_000_000L,
            baseIso = 100,
            minExposureNs = 100_000L,
            maxExposureNs = 500_000_000L,
            minIso = 50,
            maxIso = 3200,
            bracketRecipe = null,
            supportsManualFocus = false,
            minFocusDistanceDiopters = 0.0f
        )
        assertEquals(1, fallback.directives.size)
        assertNotNull(fallback.fallbackReason)
    }

    @Test
    fun virtualGndNdNightAndBayerModes_produceExpectedFrameCountsAndLocks() {
        val gnd = CaptureModeOrchestrator.planBurst(
            mode = EmberfrostCaptureMode.VIRTUAL_GND_N1,
            baseExposureNs = 10_000_000L,
            baseIso = 100,
            minExposureNs = 100_000L,
            maxExposureNs = 1_000_000_000L,
            minIso = 50,
            maxIso = 6400,
            bracketRecipe = null,
            supportsManualFocus = true,
            minFocusDistanceDiopters = 5f
        )
        assertEquals(2, gnd.directives.size)
        assertTrue(gnd.directives[0].evOffset <= -1.0)
        assertEquals(1, gnd.referenceIndex)

        val nd = CaptureModeOrchestrator.planBurst(
            mode = EmberfrostCaptureMode.VIRTUAL_ND_N3,
            baseExposureNs = 20_000_000L,
            baseIso = 100,
            minExposureNs = 100_000L,
            maxExposureNs = 1_000_000_000L,
            minIso = 50,
            maxIso = 6400,
            bracketRecipe = null,
            supportsManualFocus = true,
            minFocusDistanceDiopters = 5f,
            ndFrameCount = 16
        )
        assertEquals(16, nd.directives.size)
        assertTrue(nd.directives.all { it.lockAeAwb })

        val night = CaptureModeOrchestrator.planBurst(
            mode = EmberfrostCaptureMode.NIGHT_N6,
            baseExposureNs = 100_000_000L,
            baseIso = 800,
            minExposureNs = 100_000L,
            maxExposureNs = 1_000_000_000L,
            minIso = 50,
            maxIso = 6400,
            bracketRecipe = null,
            supportsManualFocus = true,
            minFocusDistanceDiopters = 5f,
            nightFrameCount = 8
        )
        assertEquals(8, night.directives.size)

        val pro = CaptureModeOrchestrator.planBurst(
            mode = EmberfrostCaptureMode.PRO_BAYER_P4,
            baseExposureNs = 8_000_000L,
            baseIso = 100,
            minExposureNs = 100_000L,
            maxExposureNs = 1_000_000_000L,
            minIso = 50,
            maxIso = 6400,
            bracketRecipe = null,
            supportsManualFocus = true,
            minFocusDistanceDiopters = 5f
        )
        assertEquals(6, pro.directives.size)
    }

    @Test
    fun liveHistogramSnapshot_computesClippedCrushedAndMeanAccurately() {
        val yPlane = ByteArray(1000) { i ->
            when {
                i < 100 -> 250.toByte()
                i < 300 -> 8.toByte()
                else -> 128.toByte()
            }
        }
        val snap = LiveHistogramSnapshot.fromYPlane(yPlane, stride = 1)
        assertEquals(256, snap.bins256.size)
        assertEquals(700, snap.maxBinCount)
        assertEquals(0.10, snap.clippedFraction, 1e-4)
        assertEquals(0.20, snap.crushedFraction, 1e-4)
        assertEquals((100 * 250 + 200 * 8 + 700 * 128) / 1000.0, snap.meanLuma, 1e-4)

        val empty = LiveHistogramSnapshot.fromYPlane(ByteArray(0))
        assertEquals(1, empty.maxBinCount)
        assertEquals(0.0, empty.meanLuma, 1e-6)
    }

    @Test
    fun multiLensRegistry_classifiesFocalRolesAndFormatsZoomLabels() {
        assertEquals(LensRole.ULTRAWIDE, MultiLensRegistry.classifyRole(CameraCharacteristics.LENS_FACING_BACK, 13f))
        assertEquals(LensRole.MAIN, MultiLensRegistry.classifyRole(CameraCharacteristics.LENS_FACING_BACK, 24f))
        assertEquals(LensRole.TELE_2X, MultiLensRegistry.classifyRole(CameraCharacteristics.LENS_FACING_BACK, 50f))
        assertEquals(LensRole.TELE_3X, MultiLensRegistry.classifyRole(CameraCharacteristics.LENS_FACING_BACK, 77f))
        assertEquals(LensRole.TELE_5X, MultiLensRegistry.classifyRole(CameraCharacteristics.LENS_FACING_BACK, 120f))
        assertEquals(LensRole.FRONT, MultiLensRegistry.classifyRole(CameraCharacteristics.LENS_FACING_FRONT, 24f))

        assertEquals("0.5×", MultiLensRegistry.formatZoomLabel(CameraCharacteristics.LENS_FACING_BACK, 13f))
        assertEquals("1×", MultiLensRegistry.formatZoomLabel(CameraCharacteristics.LENS_FACING_BACK, 24f))
        assertEquals("2×", MultiLensRegistry.formatZoomLabel(CameraCharacteristics.LENS_FACING_BACK, 48f))
        assertEquals("3×", MultiLensRegistry.formatZoomLabel(CameraCharacteristics.LENS_FACING_BACK, 72f))
        assertEquals("5×", MultiLensRegistry.formatZoomLabel(CameraCharacteristics.LENS_FACING_BACK, 120f))
        assertEquals("Front", MultiLensRegistry.formatZoomLabel(CameraCharacteristics.LENS_FACING_FRONT, 24f))
    }

    @Test
    fun kelvinWbGains_areNeutralAt6500KAndMonotonicWarmToCool() {
        val d65 = MaxQualityCaptureRequestFactory.kelvinToLinearRgbGains(6500f, 0f)
        assertEquals(1.0f, d65[0], 1e-4f)
        assertEquals(1.0f, d65[1], 1e-4f)
        assertEquals(1.0f, d65[2], 1e-4f)
        assertEquals(1.0f, d65[3], 1e-4f)

        val warm = MaxQualityCaptureRequestFactory.kelvinToLinearRgbGains(3200f, 0f)
        val cool = MaxQualityCaptureRequestFactory.kelvinToLinearRgbGains(9000f, 0f)
        assertTrue("Warm tungsten needs higher B gain than R", warm[3] > warm[0])
        assertTrue("Cool shade needs higher R gain than B", cool[0] > cool[3])

        val greenTint = MaxQualityCaptureRequestFactory.kelvinToLinearRgbGains(6500f, 1.0f)
        val magentaTint = MaxQualityCaptureRequestFactory.kelvinToLinearRgbGains(6500f, -1.0f)
        assertTrue(greenTint[1] > 1.0f)
        assertTrue(magentaTint[1] < 1.0f)
    }
}
