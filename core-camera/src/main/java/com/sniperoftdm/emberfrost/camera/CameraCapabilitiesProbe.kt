package com.sniperoftdm.emberfrost.camera

import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.media.CamcorderProfile
import android.media.MediaRecorder
import android.os.Build
import android.util.Size
import kotlin.math.roundToInt

/**
 * Real sensor-side video output capability queried from Camera2
 * (standard MediaRecorder stream config, high-speed video sizes, CamcorderProfile/EncoderProfiles,
 * or opt-in MTK vendor keys).
 */
data class SensorVideoStreamCapability(
    val width: Int,
    val height: Int,
    val maxFps: Int,
    val minFrameDurationNs: Long = if (maxFps > 0) 1_000_000_000L / maxFps else 33_333_333L,
    val requiresHighSpeedSession: Boolean = false,
    val source: String = "standard"
)

/**
 * Result of opt-in MediaTek vendor key probing via availableSessionKeys / availableCaptureRequestKeys.
 */
data class MtkVendorHighFpsProbeResult(
    val probed: Boolean = false,
    val vendor4k60Available: Boolean = false,
    val advertisedResolutionsRaw: String? = null,
    val parsedStreams: List<SensorVideoStreamCapability> = emptyList(),
    val hasHfpsModeKey: Boolean = false,
    val availableSessionKeyNames: List<String> = emptyList()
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
    val videoOutputCapabilities: List<SensorVideoStreamCapability> = emptyList(),
    val highSpeedVideoCapabilities: List<SensorVideoStreamCapability> = emptyList(),
    val camcorderVideoCapabilities: List<SensorVideoStreamCapability> = emptyList(),
    val vendorHighFpsProbe: MtkVendorHighFpsProbeResult = MtkVendorHighFpsProbeResult()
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
        val highSpeedCaps = probeHighSpeedVideoCapabilities(map)
        val camcorderCaps = probeCamcorderVideoCapabilities(cameraId)
        val standardCaps = map?.getOutputSizes(MediaRecorder::class.java)
            ?.map { sz ->
                val minDurNs = runCatching {
                    map.getOutputMinFrameDuration(MediaRecorder::class.java, sz)
                }.getOrDefault(0L)
                val hsMatchFps = highSpeedCaps.filter { it.width == sz.width && it.height == sz.height }
                    .maxOfOrNull { it.maxFps }
                val ccMatchFps = camcorderCaps.filter { it.width == sz.width && it.height == sz.height }
                    .maxOfOrNull { it.maxFps }
                val maxFps = resolveStreamMaxFps(
                    minDurationNs = minDurNs,
                    maxAeTargetFps = maxAeFps,
                    highSpeedMaxFps = hsMatchFps,
                    camcorderMaxFps = ccMatchFps
                )
                SensorVideoStreamCapability(
                    width = sz.width,
                    height = sz.height,
                    maxFps = maxFps,
                    minFrameDurationNs = minDurNs,
                    requiresHighSpeedSession = false,
                    source = "standard"
                )
            }
            .orEmpty()
        val videoOutputCaps = mergeSensorVideoCapabilities(standardCaps, highSpeedCaps, camcorderCaps)
        val vendorProbe = probeMtkVendorKeys(chars)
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
            videoOutputCapabilities = videoOutputCaps,
            highSpeedVideoCapabilities = highSpeedCaps,
            camcorderVideoCapabilities = camcorderCaps,
            vendorHighFpsProbe = vendorProbe
        )
    }

    /**
     * Converts SCALER_STREAM_CONFIGURATION_MAP minFrameDuration (ns) into an honest sensor FPS cap,
     * intersected with the camera's AE target FPS upper bound for standard video sessions.
     * Kept for legacy compatibility; new callers use [resolveStreamMaxFps].
     */
    fun computeMaxFpsFromMinDurationNs(minDurationNs: Long, maxAeTargetFps: Int): Int {
        val safeAeMax = maxAeTargetFps.coerceIn(15, 240)
        if (minDurationNs <= 0L) return safeAeMax.coerceAtMost(30)
        val rawFps = (1_000_000_000.0 / minDurationNs.toDouble()).roundToInt().coerceIn(1, 240)
        return minOf(rawFps, safeAeMax)
    }

    /**
     * Honest stream FPS resolver: when HAL reports minDurationNs == 0L, never force 30fps;
     * consult high-speed range first, then CamcorderProfile/EncoderProfiles, then keep AE max.
     */
    fun resolveStreamMaxFps(
        minDurationNs: Long,
        maxAeTargetFps: Int,
        highSpeedMaxFps: Int? = null,
        camcorderMaxFps: Int? = null
    ): Int {
        val safeAeMax = maxAeTargetFps.coerceIn(15, 240)
        if (minDurationNs <= 0L) {
            if (highSpeedMaxFps != null && highSpeedMaxFps > 0) return highSpeedMaxFps.coerceIn(15, 240)
            if (camcorderMaxFps != null && camcorderMaxFps > 0) return camcorderMaxFps.coerceIn(15, 240)
            return safeAeMax
        }
        val rawFps = (1_000_000_000.0 / minDurationNs.toDouble()).roundToInt().coerceIn(1, 240)
        return minOf(rawFps, safeAeMax)
    }

    fun probeHighSpeedVideoCapabilities(
        map: android.hardware.camera2.params.StreamConfigurationMap?
    ): List<SensorVideoStreamCapability> {
        if (map == null) return emptyList()
        val hsSizes = runCatching { map.highSpeedVideoSizes }.getOrNull().orEmpty()
        val out = ArrayList<SensorVideoStreamCapability>(hsSizes.size)
        for (sz in hsSizes) {
            val ranges = runCatching { map.getHighSpeedVideoFpsRangesFor(sz) }.getOrNull().orEmpty()
            val maxFps = ranges.maxOfOrNull { it.upper } ?: continue
            if (maxFps > 0) {
                out.add(
                    SensorVideoStreamCapability(
                        width = sz.width,
                        height = sz.height,
                        maxFps = maxFps,
                        minFrameDurationNs = 1_000_000_000L / maxFps,
                        requiresHighSpeedSession = true,
                        source = "high_speed"
                    )
                )
            }
        }
        return out
    }

    @Suppress("DEPRECATION")
    fun probeCamcorderVideoCapabilities(cameraId: String): List<SensorVideoStreamCapability> {
        val camIdInt = cameraId.toIntOrNull() ?: return emptyList()
        val qualities = listOf(
            CamcorderProfile.QUALITY_720P,
            CamcorderProfile.QUALITY_1080P,
            CamcorderProfile.QUALITY_2160P,
            CamcorderProfile.QUALITY_HIGH_SPEED_720P,
            CamcorderProfile.QUALITY_HIGH_SPEED_1080P,
            CamcorderProfile.QUALITY_HIGH_SPEED_2160P
        )
        val out = mutableListOf<SensorVideoStreamCapability>()
        for (q in qualities) {
            val isHighSpeedQ = q == CamcorderProfile.QUALITY_HIGH_SPEED_720P ||
                q == CamcorderProfile.QUALITY_HIGH_SPEED_1080P ||
                q == CamcorderProfile.QUALITY_HIGH_SPEED_2160P
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val all = runCatching { CamcorderProfile.getAll(cameraId, q) }.getOrNull()
                if (all != null) {
                    for (vp in all.videoProfiles) {
                        if (vp != null && vp.width > 0 && vp.height > 0 && vp.frameRate > 0) {
                            out.add(
                                SensorVideoStreamCapability(
                                    width = vp.width,
                                    height = vp.height,
                                    maxFps = vp.frameRate,
                                    minFrameDurationNs = 1_000_000_000L / vp.frameRate,
                                    requiresHighSpeedSession = isHighSpeedQ,
                                    source = "encoder_profiles"
                                )
                            )
                        }
                    }
                    continue
                }
            }
            val has = runCatching { CamcorderProfile.hasProfile(camIdInt, q) }.getOrDefault(false)
            if (has) {
                val p = runCatching { CamcorderProfile.get(camIdInt, q) }.getOrNull()
                if (p != null && p.videoFrameWidth > 0 && p.videoFrameHeight > 0 && p.videoFrameRate > 0) {
                    out.add(
                        SensorVideoStreamCapability(
                            width = p.videoFrameWidth,
                            height = p.videoFrameHeight,
                            maxFps = p.videoFrameRate,
                            minFrameDurationNs = 1_000_000_000L / p.videoFrameRate,
                            requiresHighSpeedSession = isHighSpeedQ,
                            source = "camcorder_profile"
                        )
                    )
                }
            }
        }
        return out
    }

    /**
     * Merges standard, high-speed, and CamcorderProfile/EncoderProfiles stream lists, preserving
     * any higher-FPS entry and marking pairs that require a high-speed session.
     */
    fun mergeSensorVideoCapabilities(
        standard: List<SensorVideoStreamCapability>,
        highSpeed: List<SensorVideoStreamCapability>,
        camcorder: List<SensorVideoStreamCapability>
    ): List<SensorVideoStreamCapability> {
        val merged = LinkedHashMap<Triple<Int, Int, Int>, SensorVideoStreamCapability>()
        for (s in standard) {
            merged[Triple(s.width, s.height, s.maxFps)] = s
        }
        for (hs in highSpeed) {
            val key = Triple(hs.width, hs.height, hs.maxFps)
            val coveredByStandard = standard.any { it.width == hs.width && it.height == hs.height && it.maxFps >= hs.maxFps }
            if (!coveredByStandard && key !in merged) {
                merged[key] = hs.copy(requiresHighSpeedSession = true)
            }
        }
        for (cc in camcorder) {
            val key = Triple(cc.width, cc.height, cc.maxFps)
            val covered = merged.values.any { it.width == cc.width && it.height == cc.height && it.maxFps >= cc.maxFps }
            if (!covered && key !in merged) {
                merged[key] = cc
            }
        }
        return merged.values.toList()
    }

    const val MTK_KEY_HFPS_MAX_RESOLUTIONS = "com.mediatek.streamingfeature.hfpsMaxResolutions"
    const val MTK_KEY_AVAILABLE_HFPS_MAX_RESOLUTIONS = "com.mediatek.streamingfeature.availableHfpsMaxResolutions"
    const val MTK_KEY_AVAILABLE_HFPS_EIS_MAX_RESOLUTIONS = "com.mediatek.streamingfeature.availableHfpsEISMaxResolutions"
    const val MTK_KEY_HFPS_MODE = "com.mediatek.streamingfeature.hfpsMode"

    /** Formats a MediaTek `[w, h, fps, w, h, fps, ...]` IntArray into `"1920x1080@60/3840x2160@60"`. */
    fun formatMtkHfpsIntArray(values: IntArray?): String? {
        if (values == null || values.size < 3) return null
        val chunks = values.toList().chunked(3).filter { it.size == 3 && it[0] > 0 && it[1] > 0 && it[2] > 0 }
        if (chunks.isEmpty()) return null
        return chunks.joinToString("/") { "${it[0]}x${it[1]}@${it[2]}" }
    }

    /**
     * Pure JVM-testable parser for MediaTek `hfpsMaxResolutions` vendor strings such as
     * `"1920x1080@60/3840x2160@60"` or comma/semicolon-separated variants.
     */
    fun parseMtkHfpsMaxResolutions(raw: String?): List<SensorVideoStreamCapability> {
        if (raw.isNullOrBlank()) return emptyList()
        val regex = Regex("""(\d{3,5})\s*[xX]\s*(\d{3,5})\s*@\s*(\d{2,3})""")
        return regex.findAll(raw).mapNotNull { m ->
            val w = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val h = m.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            val fps = m.groupValues[3].toIntOrNull() ?: return@mapNotNull null
            if (w <= 0 || h <= 0 || fps <= 0) return@mapNotNull null
            SensorVideoStreamCapability(
                width = w,
                height = h,
                maxFps = fps,
                minFrameDurationNs = 1_000_000_000L / fps,
                requiresHighSpeedSession = false,
                source = "mtk_vendor"
            )
        }.toList()
    }

    /**
     * Evaluates MTK vendor high-FPS capability from session/request key lists and optional raw string.
     */
    fun evaluateMtkVendorHighFps(
        availableSessionKeyNames: List<String>,
        availableRequestKeyNames: List<String>,
        hfpsMaxResolutionsRaw: String? = null
    ): MtkVendorHighFpsProbeResult {
        val allNames = (availableSessionKeyNames + availableRequestKeyNames).distinct()
        val hasModeKey = allNames.any { it == MTK_KEY_HFPS_MODE }
        val hasMaxResKey = allNames.any {
            it == MTK_KEY_HFPS_MAX_RESOLUTIONS ||
                it == MTK_KEY_AVAILABLE_HFPS_MAX_RESOLUTIONS ||
                it == MTK_KEY_AVAILABLE_HFPS_EIS_MAX_RESOLUTIONS
        }
        val parsed = parseMtkHfpsMaxResolutions(hfpsMaxResolutionsRaw)
        val has4k60Parsed = parsed.any { it.width >= 3840 && it.height >= 2160 && it.maxFps >= 60 }
        val vendor4k60 = has4k60Parsed || (hasModeKey && hasMaxResKey && hfpsMaxResolutionsRaw == null)
        return MtkVendorHighFpsProbeResult(
            probed = true,
            vendor4k60Available = vendor4k60,
            advertisedResolutionsRaw = hfpsMaxResolutionsRaw,
            parsedStreams = parsed,
            hasHfpsModeKey = hasModeKey,
            availableSessionKeyNames = availableSessionKeyNames
        )
    }

    /**
     * Reads `CameraCharacteristics.availableSessionKeys` and `availableCaptureRequestKeys`
     * (vendor keys are NOT listed in `getKeys()`) to detect MTK HFPS capability.
     */
    fun probeMtkVendorKeys(chars: CameraCharacteristics?): MtkVendorHighFpsProbeResult {
        if (chars == null) return MtkVendorHighFpsProbeResult(probed = false)
        val sessionKeyNames = runCatching {
            chars.availableSessionKeys.map { it.name }
        }.getOrDefault(emptyList())
        val requestKeyNames = runCatching {
            chars.availableCaptureRequestKeys.map { it.name }
        }.getOrDefault(emptyList())

        val candidateCharKeys = listOf(
            MTK_KEY_AVAILABLE_HFPS_MAX_RESOLUTIONS,
            MTK_KEY_HFPS_MAX_RESOLUTIONS,
            MTK_KEY_AVAILABLE_HFPS_EIS_MAX_RESOLUTIONS
        )
        val rawResString = runCatching {
            val allCharKeys = chars.keys
            var resolved: String? = null
            for (keyName in candidateCharKeys) {
                // 1. Try key enumerated in chars.keys
                val matchingCharKey = allCharKeys.firstOrNull { it.name == keyName }
                @Suppress("UNCHECKED_CAST")
                val fromEnumerated = (matchingCharKey as? CameraCharacteristics.Key<Any>)?.let { chars.get(it) }
                // 2. Also query vendor key directly via CameraCharacteristics.Key (vendor keys often aren't in getKeys())
                val value = fromEnumerated
                    ?: runCatching { chars.get(CameraCharacteristics.Key(keyName, IntArray::class.java)) }.getOrNull()
                    ?: runCatching { chars.get(CameraCharacteristics.Key(keyName, String::class.java)) }.getOrNull()
                val formatted = when (value) {
                    is String -> value.takeIf { it.isNotBlank() }
                    is IntArray -> formatMtkHfpsIntArray(value)
                    else -> value?.toString()?.takeIf { it.isNotBlank() }
                }
                if (formatted != null) {
                    resolved = formatted
                    break
                }
            }
            resolved
        }.getOrNull()

        return evaluateMtkVendorHighFps(sessionKeyNames, requestKeyNames, rawResString)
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
