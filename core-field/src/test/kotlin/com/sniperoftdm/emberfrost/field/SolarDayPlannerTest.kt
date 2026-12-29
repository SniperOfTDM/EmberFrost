package com.sniperoftdm.emberfrost.field

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

class SolarDayPlannerTest {

    @Test
    fun `daily solar plan at Istanbul summer solstice finds sunrise, noon, sunset, golden and blue windows`() {
        val plan = SolarDayPlanner.computeDailyPlan(
            dateUtc = LocalDate.of(2026, 6, 21),
            latitudeDeg = 41.0082,
            longitudeDeg = 28.9784,
            stepMinutes = 5
        )
        assertEquals(288, plan.samples.size)
        assertNotNull(plan.sunriseSample)
        assertNotNull(plan.sunsetSample)
        assertNotNull(plan.morningGoldenWindow)
        assertNotNull(plan.eveningGoldenWindow)
        assertNotNull(plan.morningBlueWindow)
        assertNotNull(plan.eveningBlueWindow)
        assertTrue(plan.solarNoonSample.elevationDeg > 70.0)
        assertTrue(plan.daylightMinutes > 850) // Summer solstice > 14h daylight
        assertEquals("S", SolarDayPlanner.cardinalDirection(plan.solarNoonSample.azimuthDeg))
    }

    @Test
    fun `cardinal direction and local time formatting wrap cleanly`() {
        assertEquals("N", SolarDayPlanner.cardinalDirection(359.0))
        assertEquals("E", SolarDayPlanner.cardinalDirection(90.0))
        assertEquals("SW", SolarDayPlanner.cardinalDirection(225.0))
        assertEquals("02:00", SolarDayPlanner.formatLocalTime(1380, utcOffsetHours = +3))
        assertEquals("21:30", SolarDayPlanner.formatLocalTime(30, utcOffsetHours = -3))
    }
}
