package com.sniperoftdm.emberfrost.ui.astro

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.field.DailySolarPlan
import com.sniperoftdm.emberfrost.field.LightBand
import com.sniperoftdm.emberfrost.field.NoaaSolarCalculator
import com.sniperoftdm.emberfrost.field.OfflineLocationPreset
import com.sniperoftdm.emberfrost.field.SolarDayPlanner
import com.sniperoftdm.emberfrost.field.SolarWindow
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.cos
import kotlin.math.sin

/**
 * Track 7: 100% Offline NOAA 360° Polar Sun Compass Radar & 24-Hour Shoot Planner (Spec N7).
 *
 * Zero internet calls or map SDKs: combines analytical NOAA solar ephemeris with live
 * magnetometer/rotation-vector compass heading and an interactive 24-hour time scrubber.
 */
@Composable
fun AstroSunCompassScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val gpsLocation = remember { OfflineDeviceLocationHelper.resolveCurrentDeviceLocation(context) }
    val allLocations = remember(gpsLocation) {
        if (gpsLocation != null) listOf(gpsLocation) + SolarDayPlanner.OFFLINE_LOCATIONS
        else SolarDayPlanner.OFFLINE_LOCATIONS
    }
    var selectedLocation by remember { mutableStateOf(allLocations.first()) }
    var dateOffsetDays by remember { mutableIntStateOf(0) }
    var liveCompassHeadingDeg by remember { mutableFloatStateOf(0f) }
    var followDeviceCompass by remember { mutableStateOf(true) }

    val nowUtc = remember { Instant.now().atOffset(ZoneOffset.UTC) }
    val initialMinuteUtc = remember { nowUtc.hour * 60 + nowUtc.minute }
    var scrubbedMinuteUtc by remember { mutableIntStateOf(initialMinuteUtc) }

    val targetDate = remember(dateOffsetDays) { LocalDate.now(ZoneOffset.UTC).plusDays(dateOffsetDays.toLong()) }
    val dailyPlan = remember(selectedLocation, targetDate) {
        SolarDayPlanner.computeDailyPlan(
            dateUtc = targetDate,
            latitudeDeg = selectedLocation.latitudeDeg,
            longitudeDeg = selectedLocation.longitudeDeg,
            stepMinutes = 5
        )
    }

    val scrubbedInstant = remember(targetDate, scrubbedMinuteUtc) {
        targetDate.atStartOfDay().toInstant(ZoneOffset.UTC).plusSeconds(scrubbedMinuteUtc * 60L)
    }
    val scrubbedSolar = remember(scrubbedInstant, selectedLocation) {
        NoaaSolarCalculator.calculate(scrubbedInstant, selectedLocation.latitudeDeg, selectedLocation.longitudeDeg)
    }
    val countdown = remember(scrubbedInstant, selectedLocation) {
        NoaaSolarCalculator.computeCountdown(scrubbedInstant, selectedLocation.latitudeDeg, selectedLocation.longitudeDeg)
    }

    // Live magnetometer / rotation vector compass azimuth listener
    DisposableEffect(context, followDeviceCompass) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val rotSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val rotMat = FloatArray(9)
        val orient = FloatArray(3)

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (!followDeviceCompass) return
                if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                    SensorManager.getRotationMatrixFromVector(rotMat, event.values)
                    SensorManager.getOrientation(rotMat, orient)
                    val az = ((Math.toDegrees(orient[0].toDouble()) + 360.0) % 360.0).toFloat()
                    liveCompassHeadingDeg = az
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (followDeviceCompass && rotSensor != null) {
            sensorManager.registerListener(listener, rotSensor, SensorManager.SENSOR_DELAY_UI)
        }
        onDispose { sensorManager.unregisterListener(listener) }
    }

    val activeHeadingDeg = if (followDeviceCompass) liveCompassHeadingDeg else 0f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(EmberfrostColors.ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 20.dp)
    ) {
        // Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(EmberfrostColors.SurfaceDark)
                .border(1.dp, EmberfrostColors.HairlineBorder)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = EmberfrostColors.TextPrimary)
                }
                Column {
                    Text(
                        text = "N7 NOAA Sun Compass Radar",
                        color = EmberfrostColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${selectedLocation.name} · %.2f°, %.2f°".format(
                            selectedLocation.latitudeDeg,
                            selectedLocation.longitudeDeg
                        ),
                        color = EmberfrostColors.TextMuted,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (followDeviceCompass) EmberfrostColors.FrostCyan.copy(alpha = 0.2f) else EmberfrostColors.SurfaceElevated)
                    .border(1.dp, if (followDeviceCompass) EmberfrostColors.FrostCyan else EmberfrostColors.HairlineBorder, RoundedCornerShape(8.dp))
                    .clickable { followDeviceCompass = !followDeviceCompass }
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (followDeviceCompass) Icons.Outlined.Explore else Icons.Outlined.MyLocation,
                        contentDescription = "Compass Mode",
                        tint = if (followDeviceCompass) EmberfrostColors.FrostCyan else EmberfrostColors.TextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (followDeviceCompass) "LIVE ${activeHeadingDeg.toInt()}°" else "NORTH UP",
                        color = if (followDeviceCompass) EmberfrostColors.FrostCyan else EmberfrostColors.TextSecondary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Offline Location Presets (starts with real offline device GPS when available)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            allLocations.forEach { loc ->
                val active = selectedLocation == loc
                AstroChip(loc.name, active) { selectedLocation = loc }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Date planning selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(0 to "Today", 1 to "+1 Day", 7 to "+7 Days", 30 to "+30 Days", 90 to "+3 Mo").forEach { (off, label) ->
                AstroChip(label, dateOffsetDays == off) { dateOffsetDays = off }
            }
        }

        Spacer(Modifier.height(12.dp))

        // 360° Polar Sun Compass Radar Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .aspectRatio(1f),
            contentAlignment = Alignment.Center
        ) {
            PolarSolarRadarCanvas(
                plan = dailyPlan,
                currentAzimuthDeg = scrubbedSolar.azimuthDeg,
                currentElevationDeg = scrubbedSolar.elevationDeg,
                currentBand = scrubbedSolar.lightBand,
                compassHeadingDeg = activeHeadingDeg,
                modifier = Modifier.fillMaxSize()
            )
            // Cardinal markers around perimeter
            val headingRad = Math.toRadians((-activeHeadingDeg).toDouble())
            Text(
                text = "${SolarDayPlanner.cardinalDirection(scrubbedSolar.azimuthDeg)} ${scrubbedSolar.azimuthDeg.toInt()}°",
                color = EmberfrostColors.TextPrimary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xCC06080D))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
            Text(
                text = "N",
                color = EmberfrostColors.EmberPrimary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp)
            )
            Text(
                text = if (headingRad != 0.0) "AIM" else "S",
                color = EmberfrostColors.TextMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp)
            )
        }

        Spacer(Modifier.height(10.dp))

        // 24-Hour Interactive Shoot-Planning Time Scrubber
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(EmberfrostColors.SurfaceDark)
                .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(14.dp))
                .padding(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val localStr = SolarDayPlanner.formatLocalTime(scrubbedMinuteUtc, selectedLocation.utcOffsetHours)
                val bandColor = bandAccent(scrubbedSolar.lightBand)
                Text(
                    text = "$localStr LOCAL (${targetDate})",
                    color = EmberfrostColors.TextPrimary,
                    fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(bandColor.copy(alpha = 0.2f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "${scrubbedSolar.lightBand.name.replace('_', ' ')} · ${"%+.1f°".format(scrubbedSolar.elevationDeg)}",
                        color = bandColor,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Slider(
                value = scrubbedMinuteUtc.toFloat(),
                onValueChange = { scrubbedMinuteUtc = it.toInt() },
                valueRange = 0f..1435f,
                colors = SliderDefaults.colors(
                    thumbColor = bandAccent(scrubbedSolar.lightBand),
                    activeTrackColor = bandAccent(scrubbedSolar.lightBand)
                )
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val gMin = countdown.nextGoldenHourStartMinutes?.toInt()
                val bMin = countdown.nextBlueHourStartMinutes?.toInt()
                Text(
                    text = if (gMin == 0) "Golden Hour ACTIVE NOW" else "Next Golden: ${gMin?.let { "${it / 60}h ${it % 60}m" } ?: "Polar"}",
                    color = EmberfrostColors.AmberWarn,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = if (bMin == 0) "Blue Hour ACTIVE NOW" else "Next Blue: ${bMin?.let { "${it / 60}h ${it % 60}m" } ?: "Polar"}",
                    color = EmberfrostColors.FrostCyan,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Sunrise / Solar Noon / Sunset Key Ephemeris Cards
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            EphemerisMetricCard(
                title = "SUNRISE",
                time = dailyPlan.sunriseSample?.let { SolarDayPlanner.formatLocalTime(it.minuteOfDayUtc, selectedLocation.utcOffsetHours) } ?: "—",
                sub = dailyPlan.sunriseSample?.let { "${it.azimuthDeg.toInt()}° ${SolarDayPlanner.cardinalDirection(it.azimuthDeg)}" } ?: "Polar",
                accent = EmberfrostColors.EmberPrimary,
                modifier = Modifier.weight(1f)
            )
            EphemerisMetricCard(
                title = "SOLAR NOON",
                time = SolarDayPlanner.formatLocalTime(dailyPlan.solarNoonSample.minuteOfDayUtc, selectedLocation.utcOffsetHours),
                sub = "Max ${"%.1f°".format(dailyPlan.solarNoonSample.elevationDeg)} EL",
                accent = EmberfrostColors.AmberWarn,
                modifier = Modifier.weight(1f)
            )
            EphemerisMetricCard(
                title = "SUNSET",
                time = dailyPlan.sunsetSample?.let { SolarDayPlanner.formatLocalTime(it.minuteOfDayUtc, selectedLocation.utcOffsetHours) } ?: "—",
                sub = dailyPlan.sunsetSample?.let { "${it.azimuthDeg.toInt()}° ${SolarDayPlanner.cardinalDirection(it.azimuthDeg)}" } ?: "Polar",
                accent = EmberfrostColors.EmberGlow,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(8.dp))

        // Golden Hour & Blue Hour Shooting Windows
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(EmberfrostColors.SurfaceDark)
                .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Photography Light Windows (${dailyPlan.daylightMinutes / 60}h ${dailyPlan.daylightMinutes % 60}m daylight)", color = EmberfrostColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            WindowRow("Morning Blue Hour", dailyPlan.morningBlueWindow, selectedLocation.utcOffsetHours, EmberfrostColors.FrostCyan)
            WindowRow("Morning Golden Hour", dailyPlan.morningGoldenWindow, selectedLocation.utcOffsetHours, EmberfrostColors.AmberWarn)
            WindowRow("Evening Golden Hour", dailyPlan.eveningGoldenWindow, selectedLocation.utcOffsetHours, EmberfrostColors.EmberPrimary)
            WindowRow("Evening Blue Hour", dailyPlan.eveningBlueWindow, selectedLocation.utcOffsetHours, EmberfrostColors.FrostCyan)
        }

        Spacer(Modifier.height(4.dp))

        OfflineOpticalAndNightCalculatorsCard(
            utcInstant = scrubbedInstant,
            latitudeDeg = selectedLocation.latitudeDeg,
            longitudeDeg = selectedLocation.longitudeDeg
        )
    }
}

@Composable
private fun PolarSolarRadarCanvas(
    plan: DailySolarPlan,
    currentAzimuthDeg: Double,
    currentElevationDeg: Double,
    currentBand: LightBand,
    compassHeadingDeg: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val maxR = size.minDimension * 0.44f

        // Background radar disc
        drawCircle(EmberfrostColors.SurfaceDark, radius = maxR, center = Offset(cx, cy))

        // Elevation rings: 0° (horizon), 30°, 60°
        val ringColors = listOf(EmberfrostColors.FrostCyan.copy(alpha = 0.45f), EmberfrostColors.HairlineBorder, EmberfrostColors.HairlineBorder)
        listOf(1.0f, 0.666f, 0.333f).forEachIndexed { i, frac ->
            drawCircle(
                color = ringColors[i],
                radius = maxR * frac,
                center = Offset(cx, cy),
                style = Stroke(width = if (i == 0) 2.dp.toPx() else 1.dp.toPx())
            )
        }

        // Crosshairs (N-S, E-W rotated by compass heading)
        for (deg in listOf(0.0, 90.0, 180.0, 270.0)) {
            val rad = Math.toRadians(deg - compassHeadingDeg - 90.0)
            drawLine(
                color = if (deg == 0.0) EmberfrostColors.EmberPrimary.copy(alpha = 0.5f) else EmberfrostColors.HairlineBorder,
                start = Offset(cx, cy),
                end = Offset(cx + (cos(rad) * maxR).toFloat(), cy + (sin(rad) * maxR).toFloat()),
                strokeWidth = 1.dp.toPx()
            )
        }

        fun polarPoint(azDeg: Double, elDeg: Double): Offset {
            val clampedEl = elDeg.coerceIn(-12.0, 90.0)
            val rFrac = ((90.0 - clampedEl) / 90.0).coerceIn(0.0, 1.12)
            val r = (maxR * rFrac).toFloat()
            val rad = Math.toRadians(azDeg - compassHeadingDeg - 90.0)
            return Offset(cx + (cos(rad) * r).toFloat(), cy + (sin(rad) * r).toFloat())
        }

        // Sunrise & Sunset Horizon Azimuth Beams
        plan.sunriseSample?.let { sr ->
            drawLine(
                color = EmberfrostColors.EmberPrimary.copy(alpha = 0.65f),
                start = Offset(cx, cy),
                end = polarPoint(sr.azimuthDeg, 0.0),
                strokeWidth = 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
            )
        }
        plan.sunsetSample?.let { ss ->
            drawLine(
                color = EmberfrostColors.AmberWarn.copy(alpha = 0.65f),
                start = Offset(cx, cy),
                end = polarPoint(ss.azimuthDeg, 0.0),
                strokeWidth = 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
            )
        }

        // Full 24-hour color-coded solar trajectory above -10°
        val samples = plan.samples
        for (i in 0 until samples.lastIndex) {
            val a = samples[i]
            val b = samples[i + 1]
            if (a.elevationDeg < -8.0 && b.elevationDeg < -8.0) continue
            val p1 = polarPoint(a.azimuthDeg, a.elevationDeg)
            val p2 = polarPoint(b.azimuthDeg, b.elevationDeg)
            drawLine(
                color = bandAccent(a.lightBand),
                start = p1,
                end = p2,
                strokeWidth = if (a.elevationDeg >= 0.0) 3.5.dp.toPx() else 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // Active / scrubbed Sun marker + radial bearing line
        val sunPt = polarPoint(currentAzimuthDeg, currentElevationDeg)
        val sunCol = bandAccent(currentBand)
        drawLine(sunCol.copy(alpha = 0.5f), Offset(cx, cy), sunPt, strokeWidth = 1.5.dp.toPx())
        drawCircle(sunCol.copy(alpha = 0.28f), radius = 15.dp.toPx(), center = sunPt)
        drawCircle(sunCol, radius = 7.dp.toPx(), center = sunPt)
        drawCircle(Color.White, radius = 3.dp.toPx(), center = sunPt)
    }
}

@Composable
private fun EphemerisMetricCard(
    title: String,
    time: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(EmberfrostColors.SurfaceDark)
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(10.dp))
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, color = EmberfrostColors.TextMuted, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
        Spacer(Modifier.height(3.dp))
        Text(time, color = accent, fontSize = 15.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
        Text(sub, color = EmberfrostColors.TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun WindowRow(label: String, window: SolarWindow?, utcOffsetHours: Int, accent: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(7.dp))
            Text(label, color = EmberfrostColors.TextSecondary, fontSize = 11.sp)
        }
        Text(
            text = if (window != null) {
                "${SolarDayPlanner.formatLocalTime(window.startMinuteUtc, utcOffsetHours)} – " +
                    "${SolarDayPlanner.formatLocalTime(window.endMinuteUtc, utcOffsetHours)} (${window.peakAzimuthDeg.toInt()}°)"
            } else "N/A (Polar)",
            color = accent,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun AstroChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) EmberfrostColors.AmberWarn.copy(alpha = 0.22f) else EmberfrostColors.SurfaceElevated)
            .border(1.dp, if (active) EmberfrostColors.AmberWarn else EmberfrostColors.HairlineBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            color = if (active) EmberfrostColors.AmberWarn else EmberfrostColors.TextSecondary,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
        )
    }
}

private fun bandAccent(band: LightBand): Color = when (band) {
    LightBand.DAYLIGHT -> EmberfrostColors.AmberWarn
    LightBand.GOLDEN_HOUR -> EmberfrostColors.EmberPrimary
    LightBand.BLUE_HOUR -> EmberfrostColors.FrostCyan
    LightBand.TWILIGHT_OR_NIGHT -> EmberfrostColors.TextMuted
}
