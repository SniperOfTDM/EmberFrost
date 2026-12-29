package com.sniperoftdm.emberfrost.camera

import android.hardware.camera2.CameraMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoExposureAndFocusParityTest {

    @Test
    fun shutterPriorityClosedLoop_solvesIsoWithinClampAndPreserves180DegShutter() {
        val state = VideoExposureControlState(
            priorityMode = ExposurePriorityMode.SHUTTER_PRIORITY,
            lockedShutterAngleDeg = 180f,
            autoIsoMin = 100,
            autoIsoMax = 1600
        )
        // Dark scene (luma 0.15 < 0.42 target) should raise ISO while keeping 180 deg at 24fps (1/48s)
        val step1 = ClosedLoopExposurePrioritySolver.solveStep(
            state = state,
            measuredMeanLuma01 = 0.15f,
            currentIso = 400,
            currentExposureNs = 20_833_333L,
            targetFps = 24,
            hardwareIsoMin = 50,
            hardwareIsoMax = 12800,
            hardwareExpMinNs = 100_000L,
            hardwareExpMaxNs = 30_000_000_000L
        )
        assertEquals(20_833_333L, step1.exposureTimeNs)
        assertTrue("Dark scene must increase ISO above 400, got ${step1.iso}", step1.iso > 400)
        assertTrue("ISO must respect autoIsoMax 1600", step1.iso <= 1600)

        // Very dark scene starting at ISO 1400 hits autoIsoMax noise ceiling cleanly
        val stepClamp = ClosedLoopExposurePrioritySolver.solveStep(
            state = state,
            measuredMeanLuma01 = 0.05f,
            currentIso = 1400,
            currentExposureNs = 20_833_333L,
            targetFps = 24,
            hardwareIsoMin = 50,
            hardwareIsoMax = 12800,
            hardwareExpMinNs = 100_000L,
            hardwareExpMaxNs = 30_000_000_000L
        )
        assertEquals(1600, stepClamp.iso)
        assertTrue(stepClamp.hitIsoCeiling)
    }

    @Test
    fun isoPriorityClosedLoop_respectsFpsFrameBudgetCeilingToPreserveCfr() {
        val state = VideoExposureControlState(
            priorityMode = ExposurePriorityMode.ISO_PRIORITY,
            lockedIso = 400
        )
        // At 60fps, frame budget is 16_666_667 ns — ISO-Priority MUST NOT exceed 1/60s!
        val solved = ClosedLoopExposurePrioritySolver.solveStep(
            state = state,
            measuredMeanLuma01 = 0.08f,
            currentIso = 400,
            currentExposureNs = 14_000_000L,
            targetFps = 60,
            hardwareIsoMin = 50,
            hardwareIsoMax = 12800,
            hardwareExpMinNs = 100_000L,
            hardwareExpMaxNs = 30_000_000_000L
        )
        assertEquals(400, solved.iso)
        assertEquals(16_666_667L, solved.exposureTimeNs)
        assertTrue(solved.hitFrameBudgetCeiling)
    }

    @Test
    fun stabilizationFlags_mapOffOisEisAndHybridCorrectly() {
        val (oisOff, eisOff) = ClosedLoopExposurePrioritySolver.resolveStabilizationFlags(VideoStabilizationMode.OFF, supportsOis = true)
        assertEquals(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF, oisOff)
        assertEquals(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF, eisOff)

        val (oisOnly, eisOnlyOff) = ClosedLoopExposurePrioritySolver.resolveStabilizationFlags(VideoStabilizationMode.OIS, supportsOis = true)
        assertEquals(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON, oisOnly)
        assertEquals(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF, eisOnlyOff)

        val (oisHyb, eisHyb) = ClosedLoopExposurePrioritySolver.resolveStabilizationFlags(VideoStabilizationMode.HYBRID, supportsOis = true)
        assertEquals(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON, oisHyb)
        assertFalse(eisHyb == CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
    }

    @Test
    fun fpsRangeSelection_prefersExactCfrPairThenHighestFloorAtTargetCeiling() {
        val ranges = listOf(15 to 30, 30 to 30, 24 to 60, 60 to 60)
        assertEquals(30 to 30, VideoCamera2SessionHelper.selectClosestSupportedFpsRange(30, ranges))
        assertEquals(60 to 60, VideoCamera2SessionHelper.selectClosestSupportedFpsRange(60, ranges))

        val variableOnly = listOf(10 to 24, 15 to 24, 15 to 30)
        assertEquals(15 to 24, VideoCamera2SessionHelper.selectClosestSupportedFpsRange(24, variableOnly))
    }

    @Test
    fun splitAeAfState_allowsIndependentExposureAndFocusCoordinates() {
        val split = SplitAeAfState(
            afNormX = 0.25f,
            afNormY = 0.35f,
            aeNormX = 0.78f,
            aeNormY = 0.22f,
            aeLocked = true,
            afLocked = false
        )
        assertEquals(0.25f, split.afNormX!!, 1e-4f)
        assertEquals(0.78f, split.aeNormX!!, 1e-4f)
        assertTrue(split.aeLocked)
        assertFalse(split.afLocked)
    }
}
