package com.sniperoftdm.emberfrost.ui.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import com.sniperoftdm.emberfrost.field.ArSkyProjector
import com.sniperoftdm.emberfrost.field.LunarAndMilkyWayCalculator
import com.sniperoftdm.emberfrost.field.NoaaSolarCalculator
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Live 100% Offline AR Sun, Moon & Galactic Core Trajectory Overlay rendered directly over
 * the camera viewfinder using Sensor.TYPE_ROTATION_VECTOR + ArSkyProjector + NOAA/Meeus math.
 */
@Composable
fun ArSkyViewfinderOverlay(
    latitudeDeg: Double,
    longitudeDeg: Double,
    horizontalFovDeg: Double = 64.0,
    verticalFovDeg: Double = 80.0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var camAzimuthDeg by remember { mutableFloatStateOf(180f) }
    var camPitchDeg by remember { mutableFloatStateOf(15f) }
    var camRollDeg by remember { mutableFloatStateOf(0f) }

    DisposableEffect(context) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val rotSensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val rotMat = FloatArray(9)
        val remapped = FloatArray(9)
        val orient = FloatArray(3)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                    SensorManager.getRotationMatrixFromVector(rotMat, event.values)
                    // Remap for portrait upright camera looking out the back of the phone
                    SensorManager.remapCoordinateSystem(rotMat, SensorManager.AXIS_X, SensorManager.AXIS_Z, remapped)
                    SensorManager.getOrientation(remapped, orient)
                    camAzimuthDeg = ((Math.toDegrees(orient[0].toDouble()) + 360.0) % 360.0).toFloat()
                    camPitchDeg = (-Math.toDegrees(orient[1].toDouble())).toFloat().coerceIn(-85f, 85f)
                    camRollDeg = Math.toDegrees(orient[2].toDouble()).toFloat()
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (rotSensor != null) {
            sm.registerListener(listener, rotSensor, SensorManager.SENSOR_DELAY_UI)
        }
        onDispose { sm.unregisterListener(listener) }
    }

    val now = remember { Instant.now() }
    val sunNow = remember(latitudeDeg, longitudeDeg) { NoaaSolarCalculator.calculate(now, latitudeDeg, longitudeDeg) }
    val moonNow = remember(latitudeDeg, longitudeDeg) { LunarAndMilkyWayCalculator.calculateMoon(now, latitudeDeg, longitudeDeg) }
    val coreNow = remember(latitudeDeg, longitudeDeg) { LunarAndMilkyWayCalculator.calculateGalacticCore(now, latitudeDeg, longitudeDeg) }

    // Precompute today's 24-hour sun arc points every 30 minutes
    val sunArc = remember(latitudeDeg, longitudeDeg) {
        val start = LocalDate.now(ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC)
        (0 until 48).map { i ->
            NoaaSolarCalculator.calculate(start.plusSeconds(i * 1800L), latitudeDeg, longitudeDeg)
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        // 1. Horizon line at 0° elevation across nearby compass azimuths
        val horizonPath = Path()
        var startedH = false
        for (dAz in -60..60 step 10) {
            val az = (camAzimuthDeg + dAz + 360.0) % 360.0
            val p = ArSkyProjector.projectToViewfinder(az, 0.0, camAzimuthDeg.toDouble(), camPitchDeg.toDouble(), camRollDeg.toDouble(), horizontalFovDeg, verticalFovDeg)
            if (p.isInFront) {
                val x = p.normX * w
                val y = p.normY * h
                if (!startedH) {
                    horizonPath.moveTo(x, y)
                    startedH = true
                } else {
                    horizonPath.lineTo(x, y)
                }
            }
        }
        if (startedH) {
            drawPath(horizonPath, color = EmberfrostColors.FrostCyan.copy(alpha = 0.45f), style = Stroke(width = 1.8f))
        }

        // 2. Solar trajectory arc + golden/blue hour ticks
        val sunPath = Path()
        var startedSun = false
        sunArc.forEach { pt ->
            if (pt.elevationDeg >= -6.0) {
                val proj = ArSkyProjector.projectToViewfinder(
                    pt.azimuthDeg, pt.elevationDeg,
                    camAzimuthDeg.toDouble(), camPitchDeg.toDouble(), camRollDeg.toDouble(),
                    horizontalFovDeg, verticalFovDeg
                )
                if (proj.isInFront) {
                    val x = proj.normX * w
                    val y = proj.normY * h
                    if (!startedSun) {
                        sunPath.moveTo(x, y)
                        startedSun = true
                    } else {
                        sunPath.lineTo(x, y)
                    }
                    // Golden / Blue hour tick dots
                    if (pt.elevationDeg in -4.0..6.0) {
                        drawCircle(EmberfrostColors.AmberWarn, radius = 4f, center = Offset(x, y))
                    } else if (pt.elevationDeg in -6.0..-4.0) {
                        drawCircle(EmberfrostColors.FrostCyan, radius = 4f, center = Offset(x, y))
                    }
                } else {
                    startedSun = false
                }
            } else {
                startedSun = false
            }
        }
        if (startedSun) {
            drawPath(sunPath, color = EmberfrostColors.AmberWarn.copy(alpha = 0.72f), style = Stroke(width = 2.5f))
        }

        // 3. Current Sun glowing reticle
        val pSun = ArSkyProjector.projectToViewfinder(
            sunNow.azimuthDeg, sunNow.elevationDeg,
            camAzimuthDeg.toDouble(), camPitchDeg.toDouble(), camRollDeg.toDouble(),
            horizontalFovDeg, verticalFovDeg
        )
        if (pSun.isOnScreen) {
            val c = Offset(pSun.normX * w, pSun.normY * h)
            drawCircle(EmberfrostColors.AmberWarn.copy(alpha = 0.30f), radius = 26f, center = c)
            drawCircle(EmberfrostColors.AmberWarn, radius = 11f, center = c)
        }

        // 4. Current Moon glowing reticle
        val pMoon = ArSkyProjector.projectToViewfinder(
            moonNow.azimuthDeg, moonNow.elevationDeg,
            camAzimuthDeg.toDouble(), camPitchDeg.toDouble(), camRollDeg.toDouble(),
            horizontalFovDeg, verticalFovDeg
        )
        if (pMoon.isOnScreen) {
            val c = Offset(pMoon.normX * w, pMoon.normY * h)
            drawCircle(Color(0x55E2E8F0), radius = 20f, center = c)
            drawCircle(Color(0xFFF8FAFC), radius = 8f, center = c, style = Stroke(2.5f))
        }

        // 5. Galactic Core marker (visible purple reticle when above horizon)
        if (coreNow.isAboveHorizon) {
            val pCore = ArSkyProjector.projectToViewfinder(
                coreNow.azimuthDeg, coreNow.elevationDeg,
                camAzimuthDeg.toDouble(), camPitchDeg.toDouble(), camRollDeg.toDouble(),
                horizontalFovDeg, verticalFovDeg
            )
            if (pCore.isOnScreen) {
                val c = Offset(pCore.normX * w, pCore.normY * h)
                drawCircle(Color(0xFFA855F7), radius = 12f, center = c, style = Stroke(2f))
                drawCircle(Color(0xFFE9D5FF), radius = 3.5f, center = c)
            }
        }
    }
}
