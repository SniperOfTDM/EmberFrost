package com.sniperoftdm.emberfrost.field

import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

enum class LightBand {
    DAYLIGHT,
    GOLDEN_HOUR,
    BLUE_HOUR,
    TWILIGHT_OR_NIGHT
}

data class SolarPosition(
    val julianDay: Double,
    val declinationDeg: Double,
    val equationOfTimeMin: Double,
    val trueSolarTimeMin: Double,
    val hourAngleDeg: Double,
    val elevationDeg: Double,
    val azimuthDeg: Double,
    val lightBand: LightBand
)

data class AstroCountdown(
    val currentBand: LightBand,
    val nextGoldenHourStartMinutes: Double?,
    val nextBlueHourStartMinutes: Double?,
    val polarCondition: Boolean
)

/**
 * N7: 100% Offline NOAA Solar Position & Golden/Blue Hour Calculator.
 * Zero network dependencies; pure analytical solar ephemeris.
 */
object NoaaSolarCalculator {

    private const val GOLDEN_UPPER_DEG = 6.0
    private const val GOLDEN_LOWER_DEG = -4.0
    private const val BLUE_LOWER_DEG = -6.0

    fun computeJulianDay(utcInstant: Instant): Double {
        // Unix epoch 1970-01-01T00:00:00Z is JD 2440587.5
        val epochSeconds = utcInstant.epochSecond.toDouble() + utcInstant.nano * 1e-9
        return epochSeconds / 86400.0 + 2440587.5
    }

    fun calculate(
        utcInstant: Instant,
        latitudeDeg: Double,
        longitudeDeg: Double
    ): SolarPosition {
        val jd = computeJulianDay(utcInstant)
        val t = (jd - 2451545.0) / 36525.0

        val l0Deg = positiveMod(280.46646 + t * (36000.76983 + 0.0003032 * t), 360.0)
        val mDeg = 357.52911 + t * (35999.05029 - 0.0001537 * t)
        val mRad = Math.toRadians(mDeg)
        val l0Rad = Math.toRadians(l0Deg)

        val ecc = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)

        val cDeg = sin(mRad) * (1.914602 - t * (0.004817 + 0.000014 * t)) +
            sin(2.0 * mRad) * (0.019993 - 0.000101 * t) +
            sin(3.0 * mRad) * 0.000289

        val trueLongDeg = l0Deg + cDeg
        val trueLongRad = Math.toRadians(trueLongDeg)

        val epsDeg = 23.439291 - 0.0130042 * t
        val epsRad = Math.toRadians(epsDeg)

        val sinDelta = sin(epsRad) * sin(trueLongRad)
        val deltaRad = asin(sinDelta.coerceIn(-1.0, 1.0))
        val deltaDeg = Math.toDegrees(deltaRad)

        val tanHalfEps = tan(epsRad * 0.5)
        val yEot = tanHalfEps * tanHalfEps
        val eotMin = 4.0 * Math.toDegrees(
            yEot * sin(2.0 * l0Rad) -
                2.0 * ecc * sin(mRad) +
                4.0 * ecc * yEot * sin(mRad) * cos(2.0 * l0Rad) -
                0.5 * yEot * yEot * sin(4.0 * l0Rad) -
                1.25 * ecc * ecc * sin(2.0 * mRad)
        )

        val utcDateTime = utcInstant.atOffset(ZoneOffset.UTC)
        val utcMinutes = utcDateTime.hour * 60.0 +
            utcDateTime.minute +
            (utcDateTime.second + utcDateTime.nano * 1e-9) / 60.0

        val tstMin = positiveMod(utcMinutes + 4.0 * longitudeDeg + eotMin, 1440.0)
        val hourAngleDeg = tstMin / 4.0 - 180.0
        val hourAngleRad = Math.toRadians(hourAngleDeg)
        val phiRad = Math.toRadians(latitudeDeg.coerceIn(-89.9999, 89.9999))

        val sinAlpha = (sin(phiRad) * sin(deltaRad) +
            cos(phiRad) * cos(deltaRad) * cos(hourAngleRad)).coerceIn(-1.0, 1.0)
        val alphaRad = asin(sinAlpha)
        val alphaDeg = Math.toDegrees(alphaRad)

        val denom = cos(phiRad) * cos(alphaRad)
        val azDeg = if (abs(denom) < 1e-12) {
            180.0
        } else {
            val cosAz = ((sin(deltaRad) - sin(phiRad) * sinAlpha) / denom).coerceIn(-1.0, 1.0)
            val baseAz = Math.toDegrees(acos(cosAz))
            if (hourAngleDeg > 0.0) positiveMod(360.0 - baseAz, 360.0) else baseAz
        }

        val band = classifyLightBand(alphaDeg)
        return SolarPosition(
            julianDay = jd,
            declinationDeg = deltaDeg,
            equationOfTimeMin = eotMin,
            trueSolarTimeMin = tstMin,
            hourAngleDeg = hourAngleDeg,
            elevationDeg = alphaDeg,
            azimuthDeg = azDeg,
            lightBand = band
        )
    }

    fun classifyLightBand(elevationDeg: Double): LightBand = when {
        elevationDeg > GOLDEN_UPPER_DEG -> LightBand.DAYLIGHT
        elevationDeg >= GOLDEN_LOWER_DEG -> LightBand.GOLDEN_HOUR
        elevationDeg >= BLUE_LOWER_DEG -> LightBand.BLUE_HOUR
        else -> LightBand.TWILIGHT_OR_NIGHT
    }

    /**
     * Computes minutes until the next crossing of a target solar elevation threshold.
     * Uses both morning (-H_t) and evening (+H_t) hour angles.
     */
    fun minutesUntilElevation(
        position: SolarPosition,
        latitudeDeg: Double,
        targetElevationDeg: Double,
        risingOnly: Boolean = false,
        settingOnly: Boolean = false
    ): Double? {
        val phiRad = Math.toRadians(latitudeDeg.coerceIn(-89.9999, 89.9999))
        val deltaRad = Math.toRadians(position.declinationDeg)
        val alphaTRad = Math.toRadians(targetElevationDeg)

        val denom = cos(phiRad) * cos(deltaRad)
        if (abs(denom) < 1e-12) return null

        val cosHt = (sin(alphaTRad) - sin(phiRad) * sin(deltaRad)) / denom
        if (cosHt < -1.0 || cosHt > 1.0) {
            return null // Polar day or polar night: threshold never crossed today
        }

        val htDeg = Math.toDegrees(acos(cosHt)) // Positive evening hour angle in [0, 180]
        val candidates = mutableListOf<Double>()
        if (!settingOnly) {
            candidates += forwardDeltaMinutes(position.hourAngleDeg, -htDeg)
        }
        if (!risingOnly) {
            candidates += forwardDeltaMinutes(position.hourAngleDeg, +htDeg)
        }
        return candidates.minOrNull()
    }

    fun computeCountdown(
        utcInstant: Instant,
        latitudeDeg: Double,
        longitudeDeg: Double
    ): AstroCountdown {
        val pos = calculate(utcInstant, latitudeDeg, longitudeDeg)

        // Golden Hour starts at -4 deg (rising morning) or +6 deg (setting evening)
        val goldenMorning = minutesUntilElevation(pos, latitudeDeg, GOLDEN_LOWER_DEG, risingOnly = true)
        val goldenEvening = minutesUntilElevation(pos, latitudeDeg, GOLDEN_UPPER_DEG, settingOnly = true)
        val nextGolden = listOfNotNull(goldenMorning, goldenEvening).minOrNull()

        // Blue Hour starts at -6 deg (rising morning) or -4 deg (setting evening)
        val blueMorning = minutesUntilElevation(pos, latitudeDeg, BLUE_LOWER_DEG, risingOnly = true)
        val blueEvening = minutesUntilElevation(pos, latitudeDeg, GOLDEN_LOWER_DEG, settingOnly = true)
        val nextBlue = listOfNotNull(blueMorning, blueEvening).minOrNull()

        return AstroCountdown(
            currentBand = pos.lightBand,
            nextGoldenHourStartMinutes = if (pos.lightBand == LightBand.GOLDEN_HOUR) 0.0 else nextGolden,
            nextBlueHourStartMinutes = if (pos.lightBand == LightBand.BLUE_HOUR) 0.0 else nextBlue,
            polarCondition = (nextGolden == null && nextBlue == null)
        )
    }

    private fun forwardDeltaMinutes(currentHourAngleDeg: Double, targetHourAngleDeg: Double): Double {
        var deltaMin = (targetHourAngleDeg - currentHourAngleDeg) * 4.0
        while (deltaMin < 0.0) deltaMin += 1440.0
        while (deltaMin >= 1440.0) deltaMin -= 1440.0
        return deltaMin
    }

    private fun positiveMod(value: Double, modulus: Double): Double {
        val r = value % modulus
        return if (r < 0.0) r + modulus else r
    }
}
