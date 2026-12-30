package com.sniperoftdm.emberfrost.camera

import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.media.MediaRecorder
import android.os.Build
import android.util.Size
import kotlin.math.roundToInt

/**
 * Real sensor-side video output capability queried from
 * CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP for MediaRecorder.
 */
data class SensorVideoStreamCapability(
    val width: Int,
    val height: Int,
    val maxFps: Int,
    val minFrameDurationNs: Long = if (maxFps > 0) 1_000_000_000L / maxFps else 33_333_333L
)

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
    val jpegSize: Size,
    val rawSize: Size?,
    val rawMinFrameDurationNs: Long,
    val rawStallDurationNs: Long,
    val minimumFocusDistanceDiopters: Float,
    val intrinsicCalibration: FloatArray?,
    val focalLengthMm: Float,
    val sensorPhysicalWidthMm: Float,
    val sensorOrientationDeg: Int = 90,
    val minZoomRatio: Float = 1.0f,
    val maxZoomRatio: Float = 1.0f,
    val sensorPhysicalHeightMm: Float = 4.8f,
    val pixelArrayWidth: Int = 4000,
    val pixelArrayHeight: Int = 3000,
    val availableFocalLengthsMm: FloatArray = floatArrayOf(focalLengthMm),
    val availableApertures: FloatArray = floatArrayOf(1.8f),
    val availableTargetFpsRanges: List<Pair<Int, Int>> = listOf(15 to 30, 30 to 30),
    val availableAeModes: IntArray = IntArray(0),
    val availableAfModes: IntArray = IntArray(0),
    val availableVideoStabilizationModes: IntArray = IntArray(0),
    val exposureTimeRangeNs: Pair<Long, Long> = 100_000L to 30_000_000_000L,
    val maxFrameDurationNs: Long = 30_000_000_000L,
    val colorCorrectionTransform3x3: FloatArray? = null,
    val videoOutputCapabilities: List<SensorVideoStreamCapability> = emptyList()
) {
    /**
     * Hardware-probed maximum single long-exposure duration capped at 60 s.
     * Never assumes 60 s on sensors whose SENSOR_INFO_EXPOSURE_TIME_RANGE or
     * SENSOR_INFO_MAX_FRAME_DURATION ceiling is lower.
     */
    val maxLongExposureNs: Long
        get() = minOf(
            60_000_000_000L,
            exposureTimeRangeNs.second.coerceAtLeast(1_000_000L),
            maxFrameDurationNs.coerceAtLeast(1_000_000L)
        )

    /** Physical pixel pitch in micrometers derived from physical sensor size & pixel array. */
    val pixelPitchMicrons: Float
        get() = if (pixelArrayWidth > 0 && sensorPhysicalWidthMm > 0f) {
            (sensorPhysicalWidthMm * 1000f) / pixelArrayWidth.toFloat()
        } else 1.6f
}

/**
 * P2: Clean-room Camera2 capability probing.
 * Verifies RAW_SENSOR support, full-res JPEG support, min frame/stall durations, timestamp source,
 * manual focus capability, sensor orientation, zoom ratio range, and intrinsics.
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
        val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
        val rawSizes = if (supportsRaw) {
            map?.getOutputSizes(ImageFormat.RAW_SENSOR)?.toList().orEmpty()
        } else {
            emptyList()
        }

        val previewSize = chooseBestPreviewSize(previewSizes)
        val analyzerSize = chooseBestAnalyzerSize(yuvSizes)
        val jpegSize = jpegSizes.maxByOrNull { it.width.toLong() * it.height.toLong() } ?: previewSize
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
        val availableFocals = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS) ?: floatArrayOf(4.5f)
        val focal = availableFocals.firstOrNull() ?: 4.5f
        val availableApertures = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES) ?: floatArrayOf(1.8f)
        val physSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val physWidth = physSize?.width ?: 6.4f
        val physHeight = physSize?.height ?: 4.8f
        val pixelArray = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val pixelArrayW = pixelArray?.width ?: jpegSize.width
        val pixelArrayH = pixelArray?.height ?: jpegSize.height
        val sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val fpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?.map { it.lower to it.upper }
            .orEmpty()
        val maxAeFps = fpsRanges.maxOfOrNull { it.second } ?: 30
        val videoOutputCaps = map?.getOutputSizes(MediaRecorder::class.java)
            ?.map { sz ->
                val minDurNs = runCatching {
                    map.getOutputMinFrameDuration(MediaRecorder::class.java, sz)
                }.getOrDefault(0L)
                val maxFps = computeMaxFpsFromMinDurationNs(minDurNs, maxAeFps)
                SensorVideoStreamCapability(
                    width = sz.width,
                    height = sz.height,
                    maxFps = maxFps,
                    minFrameDurationNs = minDurNs
                )
            }
            .orEmpty()
        val aeModes = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES) ?: IntArray(0)
        val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)
        val stabModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: IntArray(0)
        val expRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val expRangePair = if (expRange != null) expRange.lower to expRange.upper else (100_000L to 30_000_000_000L)
        val maxFrameDur = chars.get(CameraCharacteristics.SENSOR_INFO_MAX_FRAME_DURATION) ?: expRangePair.second
        val ccmMatrix = chars.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM1)?.let { csm ->
            FloatArray(9) { idx -> csm.getElement(idx % 3, idx / 3).toFloat() }
        }

        var minZoom = 1.0f
        var maxZoom = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1.0f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val zr = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (zr != null) {
                minZoom = zr.lower.coerceIn(0.4f, 1.0f)
                maxZoom = zr.upper.coerceAtLeast(1.0f)
            }
        }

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
            jpegSize = jpegSize,
            rawSize = rawSize,
            rawMinFrameDurationNs = rawMinDur,
            rawStallDurationNs = rawStallDur,
            minimumFocusDistanceDiopters = minFocus,
            intrinsicCalibration = intrinsics,
            focalLengthMm = focal,
            sensorPhysicalWidthMm = physWidth,
            sensorOrientationDeg = sensorOrientation,
            minZoomRatio = minZoom,
            maxZoomRatio = maxZoom,
            sensorPhysicalHeightMm = physHeight,
            pixelArrayWidth = pixelArrayW,
            pixelArrayHeight = pixelArrayH,
            availableFocalLengthsMm = availableFocals,
            availableApertures = availableApertures,
            availableTargetFpsRanges = fpsRanges,
            availableAeModes = aeModes,
            availableAfModes = afModes,
            availableVideoStabilizationModes = stabModes,
            exposureTimeRangeNs = expRangePair,
            maxFrameDurationNs = maxFrameDur,
            colorCorrectionTransform3x3 = ccmMatrix,
            videoOutputCapabilities = videoOutputCaps
        )
    }

    /**
     * Converts SCALER_STREAM_CONFIGURATION_MAP minFrameDuration (ns) into an honest sensor FPS cap,
     * intersected with the camera's AE target FPS upper bound for standard video sessions.
     */
    fun computeMaxFpsFromMinDurationNs(minDurationNs: Long, maxAeTargetFps: Int): Int {
        val safeAeMax = maxAeTargetFps.coerceIn(15, 240)
        if (minDurationNs <= 0L) return safeAeMax.coerceAtMost(30)
        val rawFps = (1_000_000_000.0 / minDurationNs.toDouble()).roundToInt().coerceIn(1, 240)
        return minOf(rawFps, safeAeMax)
    }

    private fun chooseBestPreviewSize(sizes: List<Size>): Size {
        if (sizes.isEmpty()) return Size(1920, 1440)
        // Prefer crisp 4:3 up to 1920x1440 matching typical 4:3 RAW sensors for WYSIWYG framing
        val fourThree = sizes.filter {
            it.width in 1000..1920 && it.height in 750..1500 &&
                kotlin.math.abs((it.width.toFloat() / it.height.toFloat()) - (4f / 3f)) < 0.08f
        }
        if (fourThree.isNotEmpty()) {
            return fourThree.maxBy { it.width.toLong() * it.height.toLong() }
        }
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
