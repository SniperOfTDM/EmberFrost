package com.sniperoftdm.emberfrost.field

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class FieldDirectorTest {

    @Test
    fun `NOAA solar noon on June solstice at Greenwich matches expected high elevation and due south`() {
        // 2024-06-21T12:00:00Z at Greenwich (51.4769 N, 0.0 W)
        // Declination ~ +23.44 deg => solar noon elevation ~ 90 - 51.48 + 23.44 = 61.96 deg, Azimuth ~ 180 deg
        val pos = NoaaSolarCalculator.calculate(
            utcInstant = Instant.parse("2024-06-21T12:00:00Z"),
            latitudeDeg = 51.4769,
            longitudeDeg = 0.0
        )
        assertEquals(23.44, pos.declinationDeg, 0.15)
        assertEquals(61.96, pos.elevationDeg, 0.25)
        assertEquals(180.0, pos.azimuthDeg, 1.5)
        assertEquals(LightBand.DAYLIGHT, pos.lightBand)
    }

    @Test
    fun `NOAA vernal equinox sunrise and sunset azimuths are due East and due West`() {
        // 2024-03-20T06:07:00Z at Equator (0, 0) ~ sunrise (Az ~ 90, alpha ~ 0)
        val sunrise = NoaaSolarCalculator.calculate(
            utcInstant = Instant.parse("2024-03-20T06:07:00Z"),
            latitudeDeg = 0.0,
            longitudeDeg = 0.0
        )
        assertEquals(0.0, sunrise.elevationDeg, 1.0)
        assertEquals(90.0, sunrise.azimuthDeg, 1.0)
        assertEquals(LightBand.GOLDEN_HOUR, sunrise.lightBand)

        // 2024-03-20T18:07:00Z at Equator (0, 0) ~ sunset (Az ~ 270, alpha ~ 0)
        val sunset = NoaaSolarCalculator.calculate(
            utcInstant = Instant.parse("2024-03-20T18:07:00Z"),
            latitudeDeg = 0.0,
            longitudeDeg = 0.0
        )
        assertEquals(0.0, sunset.elevationDeg, 1.0)
        assertEquals(270.0, sunset.azimuthDeg, 1.0)
        assertEquals(LightBand.GOLDEN_HOUR, sunset.lightBand)
    }

    @Test
    fun `Golden and Blue Hour countdown produces valid forward minutes`() {
        val countdown = NoaaSolarCalculator.computeCountdown(
            utcInstant = Instant.parse("2024-09-22T12:00:00Z"),
            latitudeDeg = 41.0082, // Istanbul
            longitudeDeg = 28.9784
        )
        assertEquals(LightBand.DAYLIGHT, countdown.currentBand)
        assertFalse(countdown.polarCondition)
        assertNotNull(countdown.nextGoldenHourStartMinutes)
        assertNotNull(countdown.nextBlueHourStartMinutes)
        assertTrue(countdown.nextGoldenHourStartMinutes!! > 0.0)
        assertTrue(countdown.nextBlueHourStartMinutes!! > countdown.nextGoldenHourStartMinutes!!)
    }

    @Test
    fun `Horizon tilt triggers alert above 0_5 degrees and respects display rotation`() {
        val level = HorizonTiltCalculator.compute(0.0f, 9.81f, 0.0f, displayRotationDegrees = 0)
        assertEquals(0.0, level.rollDeg, 1e-4)
        assertFalse(level.isTiltedAlert)

        // ~2 degrees tilt
        val tilted = HorizonTiltCalculator.compute(0.35f, 9.80f, 0.0f, displayRotationDegrees = 0)
        assertTrue(tilted.rollDeg > 1.5)
        assertTrue(tilted.isTiltedAlert)

        // Landscape 90 deg rotation where gravity points along +X in sensor coordinates -> level on display
        val landscapeLevel = HorizonTiltCalculator.compute(9.81f, 0.0f, 0.0f, displayRotationDegrees = 90)
        assertEquals(0.0, landscapeLevel.rollDeg, 1e-4)
        assertFalse(landscapeLevel.isTiltedAlert)
    }

    @Test
    fun `Depth composition analyzer flags weak foreground and missing background`() {
        val balanced = FloatArray(100) { i ->
            when {
                i < 30 -> 0.80f
                i < 70 -> 0.50f
                else -> 0.15f
            }
        }
        val repBalanced = DepthCompositionAnalyzer.analyze(balanced)
        assertEquals(0.30f, repBalanced.nearFraction, 1e-5f)
        assertEquals(0.40f, repBalanced.midFraction, 1e-5f)
        assertEquals(0.30f, repBalanced.farFraction, 1e-5f)
        assertTrue(repBalanced.hints.isEmpty())

        val flatMid = FloatArray(100) { 0.50f }
        val repFlat = DepthCompositionAnalyzer.analyze(flatMid)
        assertTrue(repFlat.hints.contains(DepthCompositionAnalyzer.HINT_WEAK_FOREGROUND))
        assertTrue(repFlat.hints.contains(DepthCompositionAnalyzer.HINT_NO_BACKGROUND))
    }
}
