package com.sniperoftdm.emberfrost.field

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class FieldAstroAndOpticalTest {

    @Test
    fun lunarAndMilkyWayCalculator_computesValidPhaseIlluminationAndCoordinates() {
        val instant = Instant.parse("2026-07-15T22:00:00Z")
        val moon = LunarAndMilkyWayCalculator.calculateMoon(instant, 41.0082, 28.9784)
        assertTrue(moon.azimuthDeg in 0.0..360.0)
        assertTrue(moon.elevationDeg in -90.0..90.0)
        assertTrue(moon.illuminationPct in 0.0..100.0)
        assertTrue(moon.lunarAgeDays in 0.0..30.0)

        val milkyWay = LunarAndMilkyWayCalculator.calculateGalacticCore(instant, 41.0082, 28.9784)
        assertTrue(milkyWay.azimuthDeg in 0.0..360.0)
        assertTrue(milkyWay.isAboveHorizon, "July night in Northern Hemisphere should show Galactic Core above horizon")
    }

    @Test
    fun opticalFieldCalculators_computeHyperfocalAndNpfStarRule() {
        val dof = OpticalFieldCalculators.calculateDof(
            focalLengthMm = 24f,
            apertureFNumber = 2.8f,
            subjectDistanceMeters = 5.0f,
            sensorWidthMm = 36f,
            sensorHeightMm = 24f
        )
        assertTrue(dof.hyperfocalMeters in 6.5f..7.6f, "Expected ~6.5..7.5m hyperfocal, got ${dof.hyperfocalMeters}")
        assertTrue(dof.nearFocusMeters < 5.0f && dof.farFocusMeters > 5.0f)

        val atHyperfocal = OpticalFieldCalculators.calculateDof(24f, 2.8f, dof.hyperfocalMeters + 0.2f, 36f, 24f)
        assertTrue(atHyperfocal.farFocusMeters.isInfinite())

        val star = OpticalFieldCalculators.calculateStarExposure(
            focalLengthMm = 6.4f,
            apertureFNumber = 1.6f,
            pixelPitchMicrons = 1.6f,
            sensorWidthMm = 8.0f,
            sensorHeightMm = 6.0f
        )
        assertTrue(star.npfRuleSeconds > 1.0f && star.npfRuleSeconds <= 60f)
        assertTrue(star.recommendedMaxSeconds <= star.rule500Seconds)
    }

    @Test
    fun arSkyProjector_placesDirectTargetAtCenterAndRejectsBehindCamera() {
        val center = ArSkyProjector.projectToViewfinder(
            targetAzimuthDeg = 180.0,
            targetElevationDeg = 20.0,
            cameraAzimuthDeg = 180.0,
            cameraPitchDeg = 20.0
        )
        assertTrue(center.isInFront)
        assertTrue(center.isOnScreen)
        assertEquals(0.5f, center.normX, 1e-3f)
        assertEquals(0.5f, center.normY, 1e-3f)

        val behind = ArSkyProjector.projectToViewfinder(
            targetAzimuthDeg = 0.0,
            targetElevationDeg = 10.0,
            cameraAzimuthDeg = 180.0,
            cameraPitchDeg = 10.0
        )
        assertFalse(behind.isInFront)
        assertFalse(behind.isOnScreen)
    }
}
