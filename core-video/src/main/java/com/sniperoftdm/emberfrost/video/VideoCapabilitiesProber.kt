package com.sniperoftdm.emberfrost.video

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaRecorder
import android.os.Build
import com.sniperoftdm.emberfrost.camera.CameraCapabilitiesProbe
import com.sniperoftdm.emberfrost.camera.SensorVideoStreamCapability
import kotlin.math.roundToInt

/**
 * Probes real hardware Android MediaCodec encoders returning explicit `(profile, level)` pairs
 * (preferring H.264 High/Main over Baseline, HEVC Main10 for HLG10/HDR10, AV1 Main8/Main10),
 * `maxSupportedInstances` for dual-encoder vs post-record proxy fallback, and intersects
 * `MediaCodecList` limits with `CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP`
 * `MediaRecorder` output sizes and min frame durations so UI never advertises unsupported
 * resolutions or frame rates (such as 8K120 on a 4K60 sensor).
 */
object VideoCapabilitiesProber {

    val STANDARD_FPS_OPTIONS = listOf(24, 30, 60, 120)

    fun probeHardwareCodecs(): List<ProbedVideoCodecInfo> {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val out = ArrayList<ProbedVideoCodecInfo>()

        for (codec in VideoCodecOption.entries) {
            val matching = list.codecInfos.firstOrNull { info ->
                info.isEncoder &&
                    !info.name.startsWith("OMX.google.", ignoreCase = true) &&
                    !info.name.startsWith("c2.android.", ignoreCase = true) &&
                    info.supportedTypes.any { it.equals(codec.mimeType, ignoreCase = true) }
            } ?: list.codecInfos.firstOrNull { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(codec.mimeType, ignoreCase = true) }
            } ?: continue

            val caps = runCatching { matching.getCapabilitiesForType(codec.mimeType) }.getOrNull() ?: continue
            val pairs = caps.profileLevels.map { pl ->
                CodecProfileLevelPair(
                    profile = pl.profile,
                    level = pl.level,
                    profileLabel = describeProfile(codec, pl.profile),
                    supports10BitHdr = is10BitProfile(codec, pl.profile)
                )
            }
            val preferredSdr = selectPreferredSdrProfileLevel(codec, pairs)
            val preferredHdr = selectPreferredHdr10ProfileLevel(codec, pairs)
            val maxInstances = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                caps.maxSupportedInstances.coerceAtLeast(1)
            } else 1

            val videoCaps = caps.videoCapabilities
            val presetFps = LinkedHashMap<VideoResolutionPreset, Int>()
            if (videoCaps != null) {
                for (preset in VideoResolutionPreset.entries) {
                    val supported = runCatching { videoCaps.isSizeSupported(preset.width, preset.height) }.getOrDefault(false)
                    if (supported) {
                        val fpsUpper = runCatching {
                            videoCaps.getSupportedFrameRatesFor(preset.width, preset.height).upper.roundToInt()
                        }.getOrDefault(30).coerceIn(24, 240)
                        presetFps[preset] = fpsUpper
                    }
                }
            }
            val maxPreset = presetFps.keys.maxByOrNull { it.width.toLong() * it.height.toLong() }
            val maxW = maxPreset?.width ?: (videoCaps?.supportedWidths?.upper ?: 3840)
            val maxH = maxPreset?.height ?: (videoCaps?.supportedHeights?.upper ?: 2160)
            val maxFpsAtMax = maxPreset?.let { presetFps[it] } ?: 60

            out.add(
                ProbedVideoCodecInfo(
                    codec = codec,
                    encoderName = matching.name,
                    profileLevels = pairs,
                    preferredSdrProfileLevel = preferredSdr,
                    preferredHdr10ProfileLevel = preferredHdr,
                    maxSupportedInstances = maxInstances,
                    supports10BitHdr = preferredHdr != null,
                    maxWidth = maxW,
                    maxHeight = maxH,
                    maxFpsAtMaxRes = maxFpsAtMax,
                    maxFpsByPreset = presetFps
                )
            )
        }
        return out
    }

    /**
     * Queries Camera2 SCALER_STREAM_CONFIGURATION_MAP (standard MediaRecorder + High-Speed video sizes),
     * CamcorderProfile / API 31+ EncoderProfiles, optional MTK vendor keys, and MediaCodecList encoder
     * capabilities, returning the strict intersection and a structured CapabilityAuditReport.
     */
    fun probeCameraVideoCapabilities(
        cameraManager: CameraManager,
        cameraId: String,
        codec: VideoCodecOption = VideoCodecOption.HEVC,
        probedCodecs: List<ProbedVideoCodecInfo> = probeHardwareCodecs(),
        probeVendorKeys: Boolean = false,
        enableVendorHighFps: Boolean = false
    ): EffectiveVideoCapabilities {
        val chars = runCatching { cameraManager.getCameraCharacteristics(cameraId) }.getOrNull()
        val map = chars?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val aeMaxFps = chars?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?.maxOfOrNull { it.upper } ?: 60

        val highSpeedStreams = CameraCapabilitiesProbe.probeHighSpeedVideoCapabilities(map)
        val camcorderStreams = CameraCapabilitiesProbe.probeCamcorderVideoCapabilities(cameraId)
        val standardStreams = map?.getOutputSizes(MediaRecorder::class.java)
            ?.map { sz ->
                val minDurNs = runCatching {
                    map.getOutputMinFrameDuration(MediaRecorder::class.java, sz)
                }.getOrDefault(0L)
                val hsMatchFps = highSpeedStreams.filter { it.width == sz.width && it.height == sz.height }
                    .maxOfOrNull { it.maxFps }
                val ccMatchFps = camcorderStreams.filter { it.width == sz.width && it.height == sz.height }
                    .maxOfOrNull { it.maxFps }
                val maxFps = CameraCapabilitiesProbe.resolveStreamMaxFps(
                    minDurationNs = minDurNs,
                    maxAeTargetFps = aeMaxFps,
                    highSpeedMaxFps = hsMatchFps,
                    camcorderMaxFps = ccMatchFps
                )
                SensorVideoStreamCapability(sz.width, sz.height, maxFps, minDurNs, false, "standard")
            }
            .orEmpty()

        val mergedStreams = CameraCapabilitiesProbe.mergeSensorVideoCapabilities(
            standardStreams, highSpeedStreams, camcorderStreams
        )
        val vendorProbe = if (probeVendorKeys) CameraCapabilitiesProbe.probeMtkVendorKeys(chars) else null
        val codecInfo = probedCodecs.firstOrNull { it.codec == codec }
        return intersectFromProbed(
            codec = codec,
            sensorStreams = mergedStreams,
            probedCodec = codecInfo,
            highSpeedStreams = highSpeedStreams,
            camcorderStreams = camcorderStreams,
            vendor4k60Available = vendorProbe?.vendor4k60Available == true,
            enableVendorHighFps = enableVendorHighFps && codec == VideoCodecOption.HEVC
        )
    }

    fun intersectFromProbed(
        codec: VideoCodecOption,
        sensorStreams: List<SensorVideoStreamCapability>,
        probedCodec: ProbedVideoCodecInfo?,
        highSpeedStreams: List<SensorVideoStreamCapability> = emptyList(),
        camcorderStreams: List<SensorVideoStreamCapability> = emptyList(),
        vendor4k60Available: Boolean = false,
        enableVendorHighFps: Boolean = false
    ): EffectiveVideoCapabilities {
        val codecMap = if (probedCodec != null && probedCodec.maxFpsByPreset.isNotEmpty()) {
            probedCodec.maxFpsByPreset
        } else {
            mapOf(
                VideoResolutionPreset.HD_720P to 60,
                VideoResolutionPreset.FHD_1080P to 60,
                VideoResolutionPreset.UHD_4K to 60
            )
        }
        val effectiveSensorStreams = sensorStreams.ifEmpty {
            // Safe conservative default before Camera2 finishes opening: never advertise 8K120!
            listOf(
                SensorVideoStreamCapability(1280, 720, 60),
                SensorVideoStreamCapability(1920, 1080, 60),
                SensorVideoStreamCapability(3840, 2160, 60)
            )
        }
        return intersectCapabilities(
            codec = codec,
            sensorStreams = effectiveSensorStreams,
            codecMaxFpsByPreset = codecMap,
            highSpeedStreams = highSpeedStreams,
            camcorderStreams = camcorderStreams,
            vendor4k60Available = vendor4k60Available,
            enableVendorHighFps = enableVendorHighFps
        )
    }

    /**
     * Pure JVM-testable intersection of sensor stream capabilities (standard + high-speed +
     * CamcorderProfile + opt-in vendor HFPS) and MediaCodec advertised limits.
     * Effective max is strictly min(sensor_max, codec_max) across both resolution and FPS.
     */
    fun intersectCapabilities(
        codec: VideoCodecOption,
        sensorStreams: List<SensorVideoStreamCapability>,
        codecMaxFpsByPreset: Map<VideoResolutionPreset, Int>,
        highSpeedStreams: List<SensorVideoStreamCapability> = emptyList(),
        camcorderStreams: List<SensorVideoStreamCapability> = emptyList(),
        vendor4k60Available: Boolean = false,
        enableVendorHighFps: Boolean = false
    ): EffectiveVideoCapabilities {
        val combinedSensor = buildList {
            addAll(sensorStreams)
            addAll(highSpeedStreams.map { it.copy(requiresHighSpeedSession = true) })
            addAll(camcorderStreams)
            if (vendor4k60Available && enableVendorHighFps && codec == VideoCodecOption.HEVC) {
                add(SensorVideoStreamCapability(1920, 1080, 60, 16_666_667L, false, "mtk_vendor"))
                add(SensorVideoStreamCapability(3840, 2160, 60, 16_666_667L, false, "mtk_vendor"))
            }
        }

        val sensorMaxByPreset = LinkedHashMap<VideoResolutionPreset, Int>()
        val standardMaxByPreset = LinkedHashMap<VideoResolutionPreset, Int>()
        val highSpeedSizesByPreset = LinkedHashMap<VideoResolutionPreset, Pair<Int, Int>>()

        for (preset in VideoResolutionPreset.entries) {
            val matching = combinedSensor.filter { it.width >= preset.width && it.height >= preset.height }
            val exactOrClosest = combinedSensor.filter { it.width == preset.width && it.height == preset.height }
            val candidates = exactOrClosest.ifEmpty { matching }
            val maxFps = candidates.maxOfOrNull { it.maxFps }
            if (maxFps != null && maxFps > 0) {
                sensorMaxByPreset[preset] = maxFps
            }

            val stdCandidates = candidates.filter { !it.requiresHighSpeedSession }
            val stdMax = stdCandidates.maxOfOrNull { it.maxFps }
            if (stdMax != null && stdMax > 0) {
                standardMaxByPreset[preset] = stdMax
            }

            val hsExact = combinedSensor.filter { it.requiresHighSpeedSession && it.width == preset.width && it.height == preset.height }
            hsExact.maxByOrNull { it.maxFps }?.let {
                highSpeedSizesByPreset[preset] = it.width to it.height
            }
        }

        val sensorTopPreset = sensorMaxByPreset.keys.maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: VideoResolutionPreset.FHD_1080P
        val sensorTopFps = snapFpsToStandardMax(sensorMaxByPreset[sensorTopPreset] ?: 30)
        val sensorMax = VideoModeCapability(sensorTopPreset.width, sensorTopPreset.height, sensorTopFps)

        val hsTop = highSpeedStreams.maxWithOrNull(
            compareBy<SensorVideoStreamCapability> { it.width.toLong() * it.height.toLong() }.thenBy { it.maxFps }
        )?.let { VideoModeCapability(it.width, it.height, snapFpsToStandardMax(it.maxFps)) }

        val ccTop = camcorderStreams.maxWithOrNull(
            compareBy<SensorVideoStreamCapability> { it.width.toLong() * it.height.toLong() }.thenBy { it.maxFps }
        )?.let { VideoModeCapability(it.width, it.height, snapFpsToStandardMax(it.maxFps)) }

        val codecTopPreset = codecMaxFpsByPreset.keys.maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: VideoResolutionPreset.FHD_1080P
        val codecTopFps = snapFpsToStandardMax(codecMaxFpsByPreset[codecTopPreset] ?: 30)
        val codecMax = VideoModeCapability(codecTopPreset.width, codecTopPreset.height, codecTopFps)

        val supportedRes = mutableListOf<VideoResolutionPreset>()
        val supportedFpsMap = LinkedHashMap<VideoResolutionPreset, List<Int>>()
        val hsRequiredPairs = LinkedHashSet<Pair<VideoResolutionPreset, Int>>()

        for (preset in VideoResolutionPreset.entries) {
            val sFps = sensorMaxByPreset[preset] ?: continue
            val cFps = codecMaxFpsByPreset[preset] ?: continue
            val effFps = minOf(sFps, cFps)
            val options = STANDARD_FPS_OPTIONS.filter { it <= effFps }.ifEmpty { listOf(30) }
            supportedRes.add(preset)
            supportedFpsMap[preset] = options
            val stdCap = standardMaxByPreset[preset] ?: 0
            for (fps in options) {
                if (fps > stdCap && preset in highSpeedSizesByPreset) {
                    hsRequiredPairs.add(preset to fps)
                }
            }
        }

        if (supportedRes.isEmpty()) {
            supportedRes.add(VideoResolutionPreset.FHD_1080P)
            supportedFpsMap[VideoResolutionPreset.FHD_1080P] = listOf(24, 30)
        }

        val effTopPreset = supportedRes.maxBy { it.width.toLong() * it.height.toLong() }
        val effTopFps = supportedFpsMap[effTopPreset]?.maxOrNull() ?: 30
        val effectiveMax = VideoModeCapability(effTopPreset.width, effTopPreset.height, effTopFps)

        val codecExceedsEffective = codecMax.pixelCount > effectiveMax.pixelCount ||
            (codecMax.pixelCount == effectiveMax.pixelCount && codecMax.maxFps > effectiveMax.maxFps)
        val sensorExceedsEffective = sensorMax.pixelCount > effectiveMax.pixelCount ||
            (sensorMax.pixelCount == effectiveMax.pixelCount && sensorMax.maxFps > effectiveMax.maxFps)

        val reason = when {
            codecExceedsEffective -> "Sensor stream config caps at ${effectiveMax.label} (${codec.label} codec advertises ${codecMax.label})"
            sensorExceedsEffective -> "Hardware ${codec.label} encoder caps at ${effectiveMax.label} (sensor supports ${sensorMax.label})"
            else -> null
        }

        return EffectiveVideoCapabilities(
            codec = codec,
            supportedResolutions = supportedRes,
            supportedFpsByResolution = supportedFpsMap,
            auditReport = CapabilityAuditReport(
                codec = codec,
                sensorMax = sensorMax,
                codecMax = codecMax,
                effectiveMax = effectiveMax,
                reasonIfClamped = reason,
                highSpeedMax = hsTop,
                camcorderMax = ccTop,
                vendor4k60Available = vendor4k60Available
            ),
            highSpeedRequiredPairs = hsRequiredPairs,
            highSpeedSizesByPreset = highSpeedSizesByPreset
        )
    }

    /**
     * Clamps any requested or stale VideoRecordingConfig to effectiveMax so recording never
     * tries to configure an unsupported resolution or frame rate.
     */
    fun clampConfig(
        config: VideoRecordingConfig,
        effective: EffectiveVideoCapabilities
    ): ClampedVideoConfigResult {
        val supportedRes = effective.supportedResolutions
        val clampedRes = if (config.resolution in supportedRes) {
            config.resolution
        } else {
            supportedRes.filter { it.width <= config.resolution.width }.maxByOrNull { it.width }
                ?: supportedRes.maxBy { it.width }
        }

        val fpsOptions = effective.supportedFpsFor(clampedRes).ifEmpty { listOf(30) }
        val clampedFps = if (config.fps in fpsOptions) {
            config.fps
        } else {
            fpsOptions.filter { it <= config.fps }.maxOrNull() ?: fpsOptions.max()
        }

        val changed = clampedRes != config.resolution || clampedFps != config.fps
        val updated = if (changed) config.copy(resolution = clampedRes, fps = clampedFps) else config
        val notice = if (changed) {
            val maxLabel = effective.auditReport.effectiveMax.label
            val usedLabel = "${clampedRes.label}${clampedFps}"
            "Your phone supports up to $maxLabel — using $usedLabel."
        } else null

        return ClampedVideoConfigResult(updated, changed, notice)
    }

    private fun snapFpsToStandardMax(rawFps: Int): Int {
        return STANDARD_FPS_OPTIONS.lastOrNull { it <= rawFps } ?: rawFps.coerceIn(24, 120)
    }

    /** Pure JVM-testable selection preferring H.264 High > Main (never Baseline when High/Main exist). */
    fun selectPreferredSdrProfileLevel(
        codec: VideoCodecOption,
        pairs: List<CodecProfileLevelPair>
    ): CodecProfileLevelPair? {
        if (pairs.isEmpty()) return null
        return when (codec) {
            VideoCodecOption.H264 -> {
                pairs.filter { it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh }.maxByOrNull { it.level }
                    ?: pairs.filter { it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileMain }.maxByOrNull { it.level }
                    ?: pairs.maxByOrNull { it.level }
            }
            VideoCodecOption.HEVC -> {
                pairs.filter { it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain }.maxByOrNull { it.level }
                    ?: pairs.maxByOrNull { it.level }
            }
            VideoCodecOption.AV1 -> {
                pairs.filter { !it.supports10BitHdr }.maxByOrNull { it.level } ?: pairs.maxByOrNull { it.level }
            }
        }
    }

    /** Pure JVM-testable selection preferring HEVC Main10 / Main10HDR10 or AV1 Main10 for 10-bit HLG10/HDR10. */
    fun selectPreferredHdr10ProfileLevel(
        codec: VideoCodecOption,
        pairs: List<CodecProfileLevelPair>
    ): CodecProfileLevelPair? = pairs.filter { it.supports10BitHdr }.maxByOrNull { it.level }

    private fun is10BitProfile(codec: VideoCodecOption, profile: Int): Boolean = when (codec) {
        VideoCodecOption.HEVC -> profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                (profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus)))
        VideoCodecOption.AV1 -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            (profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10 ||
                profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10)
        VideoCodecOption.H264 -> false
    }

    private fun describeProfile(codec: VideoCodecOption, profile: Int): String = when (codec) {
        VideoCodecOption.H264 -> when (profile) {
            MediaCodecInfo.CodecProfileLevel.AVCProfileHigh -> "High"
            MediaCodecInfo.CodecProfileLevel.AVCProfileMain -> "Main"
            MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline -> "Baseline"
            else -> "Profile $profile"
        }
        VideoCodecOption.HEVC -> when (profile) {
            MediaCodecInfo.CodecProfileLevel.HEVCProfileMain -> "Main 8-bit"
            MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 -> "Main10 (HLG10)"
            else -> "HEVC Profile $profile"
        }
        VideoCodecOption.AV1 -> "AV1 Profile $profile"
    }
}
