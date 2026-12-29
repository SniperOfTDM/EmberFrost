package com.sniperoftdm.emberfrost.field

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

data class SolarArcSample(
    val minuteOfDayUtc: Int,
    val elevationDeg: Double,
    val azimuthDeg: Double,
    val lightBand: LightBand
)

data class SolarWindow(
    val label: String,
    val startMinuteUtc: Int,
    val endMinuteUtc: Int,
    val peakAzimuthDeg: Double
)

data class DailySolarPlan(
    val dateUtc: LocalDate,
    val latitudeDeg: Double,
    val longitudeDeg: Double,
    val samples: List<SolarArcSample>,
    val sunriseSample: SolarArcSample?,
    val solarNoonSample: SolarArcSample,
    val sunsetSample: SolarArcSample?,
    val morningGoldenWindow: SolarWindow?,
    val eveningGoldenWindow: SolarWindow?,
    val morningBlueWindow: SolarWindow?,
    val eveningBlueWindow: SolarWindow?,
    val daylightMinutes: Int
)

data class OfflineLocationPreset(
    val name: String,
    val region: String,
    val latitudeDeg: Double,
    val longitudeDeg: Double,
    val utcOffsetHours: Int
)

/**
 * 100% Offline 24-Hour NOAA Solar Ephemeris Curve Planner & Location Book.
 * Powers the N7 360° Polar Sun Compass Radar and 24-hour shoot-planning time scrubber.
 */
object SolarDayPlanner {

    val OFFLINE_LOCATIONS: List<OfflineLocationPreset> = listOf(
        OfflineLocationPreset("Istanbul", "Türkiye", 41.0082, 28.9784, +3),
        OfflineLocationPreset("Cappadocia", "Türkiye", 38.6431, 34.8289, +3),
        OfflineLocationPreset("Dolomites", "Italy", 46.5405, 12.1357, +1),
        OfflineLocationPreset("Reykjavik", "Iceland", 64.1466, -21.9426, 0),
        OfflineLocationPreset("Tokyo", "Japan", 35.6762, 139.6503, +9),
        OfflineLocationPreset("Yosemite", "USA", 37.8651, -119.5383, -8),
        OfflineLocationPreset("Patagonia", "Chile", -50.9423, -73.4068, -3),
        OfflineLocationPreset("Queenstown", "New Zealand", -45.0312, 168.6626, +12)
    )

    fun computeDailyPlan(
        dateUtc: LocalDate,
        latitudeDeg: Double,
        longitudeDeg: Double,
        stepMinutes: Int = 5
    ): DailySolarPlan {
        val safeStep = stepMinutes.coerceIn(1, 30)
        val dayStart = dateUtc.atStartOfDay().toInstant(ZoneOffset.UTC)
        val samples = ArrayList<SolarArcSample>(1440 / safeStep + 1)

        var m = 0
        while (m < 1440) {
            val instant = dayStart.plusSeconds(m * 60L)
            val pos = NoaaSolarCalculator.calculate(instant, latitudeDeg, longitudeDeg)
            samples.add(
                SolarArcSample(
                    minuteOfDayUtc = m,
                    elevationDeg = pos.elevationDeg,
                    azimuthDeg = pos.azimuthDeg,
                    lightBand = pos.lightBand
                )
            )
            m += safeStep
        }

        val solarNoon = samples.maxBy { it.elevationDeg }
        var sunrise: SolarArcSample? = null
        var sunset: SolarArcSample? = null
        var daylightSteps = 0

        for (i in samples.indices) {
            val curr = samples[i]
            if (curr.elevationDeg >= 0.0) daylightSteps++
            if (i > 0) {
                val prev = samples[i - 1]
                if (prev.elevationDeg < 0.0 && curr.elevationDeg >= 0.0 && sunrise == null) {
                    sunrise = curr
                }
                if (prev.elevationDeg >= 0.0 && curr.elevationDeg < 0.0 && sunset == null) {
                    sunset = curr
                }
            }
        }

        val goldenBands = extractContiguousWindows(samples, LightBand.GOLDEN_HOUR, safeStep, "Golden Hour")
        val blueBands = extractContiguousWindows(samples, LightBand.BLUE_HOUR, safeStep, "Blue Hour")

        return DailySolarPlan(
            dateUtc = dateUtc,
            latitudeDeg = latitudeDeg,
            longitudeDeg = longitudeDeg,
            samples = samples,
            sunriseSample = sunrise,
            solarNoonSample = solarNoon,
            sunsetSample = sunset,
            morningGoldenWindow = goldenBands.firstOrNull(),
            eveningGoldenWindow = goldenBands.getOrNull(1),
            morningBlueWindow = blueBands.firstOrNull(),
            eveningBlueWindow = blueBands.getOrNull(1),
            daylightMinutes = daylightSteps * safeStep
        )
    }

    fun formatLocalTime(minuteOfDayUtc: Int, utcOffsetHours: Int): String {
        val shifted = ((minuteOfDayUtc + utcOffsetHours * 60) % 1440 + 1440) % 1440
        val h = shifted / 60
        val min = shifted % 60
        return "%02d:%02d".format(h, min)
    }

    fun cardinalDirection(azimuthDeg: Double): String {
        val az = ((azimuthDeg % 360.0) + 360.0) % 360.0
        val labels = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val idx = (((az + 22.5) / 45.0).toInt()) % 8
        return labels[idx]
    }

    private fun extractContiguousWindows(
        samples: List<SolarArcSample>,
        targetBand: LightBand,
        stepMinutes: Int,
        label: String
    ): List<SolarWindow> {
        val windows = mutableListOf<SolarWindow>()
        var startIdx = -1
        for (i in samples.indices) {
            if (samples[i].lightBand == targetBand) {
                if (startIdx < 0) startIdx = i
            } else if (startIdx >= 0) {
                val endIdx = i - 1
                val midIdx = (startIdx + endIdx) / 2
                windows.add(
                    SolarWindow(
                        label = label,
                        startMinuteUtc = samples[startIdx].minuteOfDayUtc,
                        endMinuteUtc = (samples[endIdx].minuteOfDayUtc + stepMinutes).coerceAtMost(1439),
                        peakAzimuthDeg = samples[midIdx].azimuthDeg
                    )
                )
                startIdx = -1
            }
        }
        if (startIdx >= 0) {
            val endIdx = samples.lastIndex
            val midIdx = (startIdx + endIdx) / 2
            windows.add(
                SolarWindow(
                    label = label,
                    startMinuteUtc = samples[startIdx].minuteOfDayUtc,
                    endMinuteUtc = (samples[endIdx].minuteOfDayUtc + stepMinutes).coerceAtMost(1439),
                    peakAzimuthDeg = samples[midIdx].azimuthDeg
                )
            )
        }
        return windows
    }
}
