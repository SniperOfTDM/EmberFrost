package com.sniperoftdm.emberfrost.field

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

data class ArSkyPoint(
    val normX: Float,       // 0 = left edge, 1 = right edge of viewfinder
    val normY: Float,       // 0 = top edge, 1 = bottom edge of viewfinder
    val isInFront: Boolean, // true if target is in front of camera hemisphere
    val isOnScreen: Boolean
)

/**
 * Projects world Celestial (Azimuth, Elevation) coordinates onto the live camera viewfinder
 * using the device's magnetometer heading, pitch, roll, and Camera2 lens FOV intrinsics.
 */
object ArSkyProjector {

    private const val DEG2RAD = PI / 180.0

    fun computeFovDegrees(focalLengthMm: Float, sensorDimMm: Float): Float {
        val f = focalLengthMm.coerceAtLeast(0.5f)
        val s = sensorDimMm.coerceAtLeast(0.5f)
        return (2.0 * atan(s / (2.0 * f)) * (180.0 / PI)).toFloat().coerceIn(5f, 150f)
    }

    /**
     * Projects target sky coordinates (targetAzimuthDeg, targetElevationDeg) into normalized [0..1]
     * viewfinder coordinates given where the phone's back camera is currently pointed.
     */
    fun projectToViewfinder(
        targetAzimuthDeg: Double,
        targetElevationDeg: Double,
        cameraAzimuthDeg: Double,
        cameraPitchDeg: Double, // +90 = pointing straight up at zenith, 0 = horizon, -90 = ground
        cameraRollDeg: Double = 0.0,
        horizontalFovDeg: Double = 64.0,
        verticalFovDeg: Double = 80.0
    ): ArSkyPoint {
        // Convert target (Az, El) to ENU world unit vector (East=X, North=Y, Up=Z)
        val tAz = targetAzimuthDeg * DEG2RAD
        val tEl = targetElevationDeg * DEG2RAD
        val tx = cos(tEl) * sin(tAz)
        val ty = cos(tEl) * cos(tAz)
        val tz = sin(tEl)

        // Camera forward vector F from (cameraAz, cameraPitch)
        val cAz = cameraAzimuthDeg * DEG2RAD
        val cEl = cameraPitchDeg * DEG2RAD
        val fx = cos(cEl) * sin(cAz)
        val fy = cos(cEl) * cos(cAz)
        val fz = sin(cEl)

        // World Right = normalize(F x Up) where Up=(0,0,1) -> (fy, -fx, 0)
        var rx = fy
        var ry = -fx
        var rz = 0.0
        val rLen = kotlin.math.sqrt(rx * rx + ry * ry)
        if (rLen > 1e-6) {
            rx /= rLen
            ry /= rLen
        } else {
            rx = cos(cAz)
            ry = -sin(cAz)
        }

        // Camera local Up = R x F
        val ux = ry * fz - rz * fy
        val uy = rz * fx - rx * fz
        val uz = rx * fy - ry * fx

        // Project target vector onto camera basis (camX = Right, camY = Up, camZ = Forward)
        val camZ = tx * fx + ty * fy + tz * fz
        var camX = tx * rx + ty * ry + tz * rz
        var camY = tx * ux + ty * uy + tz * uz

        // Apply device roll rotation around optical axis
        if (kotlin.math.abs(cameraRollDeg) > 1e-3) {
            val rollRad = cameraRollDeg * DEG2RAD
            val cr = cos(rollRad)
            val sr = sin(rollRad)
            val rX = camX * cr - camY * sr
            val rY = camX * sr + camY * cr
            camX = rX
            camY = rY
        }

        val inFront = camZ > 0.05
        if (!inFront) {
            return ArSkyPoint(-1f, -1f, isInFront = false, isOnScreen = false)
        }

        val halfTanH = tan(horizontalFovDeg.coerceIn(10.0, 150.0) * 0.5 * DEG2RAD)
        val halfTanV = tan(verticalFovDeg.coerceIn(10.0, 150.0) * 0.5 * DEG2RAD)
        val ndcX = (camX / camZ) / halfTanH
        val ndcY = (camY / camZ) / halfTanV

        val normX = (0.5 + 0.5 * ndcX).toFloat()
        val normY = (0.5 - 0.5 * ndcY).toFloat()
        val onScreen = normX in 0f..1f && normY in 0f..1f
        return ArSkyPoint(normX, normY, isInFront = true, isOnScreen = onScreen)
    }
}
