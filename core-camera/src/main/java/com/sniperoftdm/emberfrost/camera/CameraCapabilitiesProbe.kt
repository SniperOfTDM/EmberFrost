package com.sniperoftdm.emberfrost.camera

import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.util.Size

data class CameraCapabilityReport(
    val cameraId: String,
    val lensFacing: Int,
    val supportsRawSensor: Boolean,
    val supportsManualSensor: Boolean,
    val supportsThreeSurfaceRawSession: Boolean,
    val timestampSource: Int,
    val isRealtimeTimestamp: Boolean,
    val previewSize: Size,
    val analyzerSize: Size,
    val rawSize: Size?,
    val rawMinFrameDurationNs: Long,
    val rawStallDurationNs: Long,
    val minimumFocusDistanceDiopters: Float,
    val intrinsicCalibration: FloatArray?,
    val focalLengthMm: Float,
    val sensorPhysicalWidthMm: Float
)

/**
 * P2: Clean-room Camera2 capability probing.
 * Verifies RAW_SENSOR support, min frame/stall durations, timestamp source,
 * manual focus capability, and intrinsics before configuring any capture session.
 */
object CameraCapabilitiesProbe {

    val ANALYZER_TARGET_SIZE = Size(640, 480)

    fun probeBackPrimaryCamera(cameraManager: CameraManager): CameraCapabilityReport? {
        val backId = cameraManager.cameraIdList.firstOrNull { id ->
            val chars = cameraManager.getCameraCharacteristics(id)
            chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: cameraManager.cameraIdList.firstOrNull() ?: return null

        return probeCamera(cameraManager, backId)
    }

    fun probeCamera(cameraManager: CameraManager, cameraId: String): CameraCapabilityReport {
        val chars = cameraManager.getCameraCharacteristics(cameraId)
        val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val supportsRaw = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
        val supportsManual = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)

        val timestampSource = chars.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE)
            ?: CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_UNKNOWN
        val isRealtime = (timestampSource == CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME)

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val previewSizes = map?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
        val yuvSizes = map?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
        val rawSizes = if (supportsRaw) {
            map?.getOutputSizes(ImageFormat.RAW_SENSOR)?.toList().orEmpty()
        } else {
            emptyList()
        }

        val previewSize = chooseBestPreviewSize(previewSizes)
        val analyzerSize = chooseBestAnalyzerSize(yuvSizes)
        val rawSize = rawSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }

        val rawMinDur = if (rawSize != null && map != null) {
            map.getOutputMinFrameDuration(ImageFormat.RAW_SENSOR, rawSize)
        } else 0L
        val rawStallDur = if (rawSize != null && map != null) {
            map.getOutputStallDuration(ImageFormat.RAW_SENSOR, rawSize)
        } else 0L

        val hwLevel = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
            ?: CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY
        val supports3Surface = supportsRaw && rawSize != null &&
            (hwLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL ||
                hwLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3)

        val minFocus = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val intrinsics = chars.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)
        val focal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 4.5f
        val physWidth = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width ?: 6.4f

        return CameraCapabilityReport(
            cameraId = cameraId,
            lensFacing = chars.get(CameraCharacteristics.LENS_FACING) ?: CameraCharacteristics.LENS_FACING_BACK,
            supportsRawSensor = supportsRaw && rawSize != null,
            supportsManualSensor = supportsManual,
            supportsThreeSurfaceRawSession = supports3Surface,
            timestampSource = timestampSource,
            isRealtimeTimestamp = isRealtime,
            previewSize = previewSize,
            analyzerSize = analyzerSize,
            rawSize = rawSize,
            rawMinFrameDurationNs = rawMinDur,
            rawStallDurationNs = rawStallDur,
            minimumFocusDistanceDiopters = minFocus,
            intrinsicCalibration = intrinsics,
            focalLengthMm = focal,
            sensorPhysicalWidthMm = physWidth
        )
    }

    private fun chooseBestPreviewSize(sizes: List<Size>): Size {
        if (sizes.isEmpty()) return Size(1920, 1080)
        // Prefer 4:3 or 16:9 up to 1920px wide for smooth 60 FPS GLES LUT preview
        val capped = sizes.filter { it.width <= 1920 && it.height <= 1440 }
        return (capped.ifEmpty { sizes }).maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: Size(1920, 1080)
    }

    private fun chooseBestAnalyzerSize(sizes: List<Size>): Size {
        if (sizes.isEmpty()) return ANALYZER_TARGET_SIZE
        return sizes.minByOrNull { s ->
            kotlin.math.abs(s.width - ANALYZER_TARGET_SIZE.width) +
                kotlin.math.abs(s.height - ANALYZER_TARGET_SIZE.height)
        } ?: ANALYZER_TARGET_SIZE
    }
}
