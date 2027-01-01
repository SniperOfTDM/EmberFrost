package com.sniperoftdm.emberfrost.camera

import android.graphics.Rect
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.SessionConfiguration
import android.os.Build
import android.util.Log
import android.util.Range
import android.view.Surface
import java.util.concurrent.Executor

enum class VideoSessionMode(val camera2SessionType: Int) {
    /** Standard 2- or 3-surface session (Preview + Main Record + optional Proxy). */
    REGULAR(SessionConfiguration.SESSION_REGULAR),
    /** Constrained high-speed session for advertised high-speed video sizes (e.g. 4K60 / 1080p120). */
    HIGH_SPEED(SessionConfiguration.SESSION_HIGH_SPEED)
}

data class VideoSurfaceBundle(
    val mainRecordSurface: Surface,
    val proxyRecordSurface: Surface? = null,
    val targetFps: Int = 30,
    val enableHlg10DynamicRange: Boolean = false,
    val width: Int = 3840,
    val height: Int = 2160,
    val requiresHighSpeedSession: Boolean = targetFps >= 120,
    val enableMtkVendorHfps: Boolean = false,
    val codecMimeType: String = "video/hevc"
) {
    val sessionMode: VideoSessionMode
        get() = if (requiresHighSpeedSession || targetFps >= 120) VideoSessionMode.HIGH_SPEED else VideoSessionMode.REGULAR
}

/**
 * Opt-in MediaTek vendor high-FPS request helper.
 * Applies `com.mediatek.streamingfeature.hfpsMode = intArrayOf(1)` (always an IntArray, never Integer)
 * strictly for HEVC in an ordinary session, logging every vendor key write.
 */
object MtkVendorHighFpsHelper {
    private const val TAG = "EmberfrostMtkHfps"
    const val KEY_HFPS_MODE = "com.mediatek.streamingfeature.hfpsMode"

    data class KeyWriteLogEntry(
        val keyName: String,
        val valueDescription: String,
        val succeeded: Boolean,
        val errorMessage: String? = null
    )

    fun createHfpsModePayload(): IntArray = intArrayOf(1)

    fun isEligible(enableVendorHfps: Boolean, vendor4k60Available: Boolean, codecMimeType: String): Boolean =
        enableVendorHfps && vendor4k60Available && codecMimeType.equals("video/hevc", ignoreCase = true)

    fun applyToRequestBuilder(
        builder: CaptureRequest.Builder,
        targetFps: Int
    ): List<KeyWriteLogEntry> {
        val log = mutableListOf<KeyWriteLogEntry>()
        val modeRes = runCatching {
            val key = CaptureRequest.Key(KEY_HFPS_MODE, IntArray::class.java)
            builder.set(key, createHfpsModePayload())
        }
        val modeEntry = KeyWriteLogEntry(
            keyName = KEY_HFPS_MODE,
            valueDescription = "int[]{1}",
            succeeded = modeRes.isSuccess,
            errorMessage = modeRes.exceptionOrNull()?.message
        )
        log.add(modeEntry)
        runCatching {
            Log.i(TAG, "Vendor key write ${modeEntry.keyName}=${modeEntry.valueDescription} ok=${modeEntry.succeeded} err=${modeEntry.errorMessage}")
        }

        val fpsRes = runCatching {
            builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(targetFps, targetFps))
        }
        val fpsEntry = KeyWriteLogEntry(
            keyName = "android.control.aeTargetFpsRange",
            valueDescription = "Range($targetFps, $targetFps)",
            succeeded = fpsRes.isSuccess,
            errorMessage = fpsRes.exceptionOrNull()?.message
        )
        log.add(fpsEntry)
        runCatching {
            Log.i(TAG, "Vendor HFPS FPS range ${fpsEntry.valueDescription} ok=${fpsEntry.succeeded}")
        }
        return log
    }
}

/**
 * Strict module boundary interface owned by `core-camera` and consumed by `:core-video`.
 *
 * `core-camera` exclusively owns CameraDevice, CameraCaptureSession, SessionConfiguration, and
 * CaptureRequest.Builder. `:core-video` exclusively owns MediaCodec, MediaMuxer, and AudioRecord,
 * handing its encoder input Surface(s) across this interface without duplicating any Camera2 code.
 */
interface VideoSurfaceHandoff {
    fun attachVideoRecordSurfaces(
        bundle: VideoSurfaceBundle,
        onSessionActive: () -> Unit,
        onSessionError: (String) -> Unit
    )

    fun detachVideoRecordSurfaces()
}

/**
 * Clean-room Camera2 video session & repeating-request builders enforcing:
 *   - Explicit SESSION_TYPE_REGULAR (3-surface Preview + Main + Proxy) vs SESSION_TYPE_HIGH_SPEED (120+ fps)
 *   - Explicit CONTROL_AE_TARGET_FPS_RANGE = Range(targetFps, targetFps) for locked frame rate
 *   - Optional 10-bit HLG10 DynamicRangeProfile on API 33+
 */
object VideoCamera2SessionHelper {

    /**
     * High-speed Camera2 sessions require preview and recording surfaces to share the exact same
     * size from `getHighSpeedVideoSizes()`. Returns the matching size if present, or null if
     * high-speed must be downgraded to a normal session.
     */
    fun resolveHighSpeedMatchingSize(
        requestedWidth: Int,
        requestedHeight: Int,
        requestedFps: Int,
        highSpeedCapabilities: List<SensorVideoStreamCapability>
    ): Pair<Int, Int>? {
        val exact = highSpeedCapabilities.firstOrNull {
            it.width == requestedWidth && it.height == requestedHeight && it.maxFps >= requestedFps
        }
        return exact?.let { it.width to it.height }
    }

    fun selectClosestSupportedFpsRange(
        targetFps: Int,
        availableRanges: List<Pair<Int, Int>>
    ): Pair<Int, Int> {
        val exact = availableRanges.firstOrNull { it.first == targetFps && it.second == targetFps }
        if (exact != null) return exact
        val capped = availableRanges.filter { it.second == targetFps }.maxByOrNull { it.first }
        if (capped != null) return capped
        return targetFps to targetFps
    }

    fun buildSessionConfiguration(
        previewSurface: Surface,
        bundle: VideoSurfaceBundle,
        executor: Executor,
        callback: CameraCaptureSession.StateCallback,
        analyzerSurface: Surface? = null,
        sessionParametersRequest: CaptureRequest? = null
    ): SessionConfiguration {
        val configs = mutableListOf<OutputConfiguration>()
        fun wrapSurface(surface: Surface, allowHlg: Boolean): OutputConfiguration = OutputConfiguration(surface).apply {
            if (allowHlg && bundle.enableHlg10DynamicRange && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                dynamicRangeProfile = DynamicRangeProfiles.HLG10
            }
        }
        configs.add(wrapSurface(previewSurface, allowHlg = true))
        configs.add(wrapSurface(bundle.mainRecordSurface, allowHlg = true))
        if (bundle.proxyRecordSurface != null && bundle.sessionMode == VideoSessionMode.REGULAR) {
            configs.add(wrapSurface(bundle.proxyRecordSurface, allowHlg = false))
        }
        // Attach analyzer surface in regular sessions when proxy isn't occupying the 3rd stream slot
        if (analyzerSurface != null && bundle.proxyRecordSurface == null && bundle.sessionMode == VideoSessionMode.REGULAR) {
            configs.add(wrapSurface(analyzerSurface, allowHlg = false))
        }
        return SessionConfiguration(bundle.sessionMode.camera2SessionType, configs, executor, callback).apply {
            if (sessionParametersRequest != null) {
                sessionParameters = sessionParametersRequest
            }
        }
    }

    fun buildVideoRepeatingRequestBuilder(
        device: CameraDevice,
        previewSurface: Surface,
        bundle: VideoSurfaceBundle,
        availableFpsRanges: List<Pair<Int, Int>>,
        stabilizationMode: Int = CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
        manualIso: Int? = null,
        manualExposureNs: Long? = null,
        lens: LensProfile? = null,
        manualControl: ManualCameraControlState? = null,
        videoControl: VideoExposureControlState? = null,
        activeArraySize: Rect? = null,
        analyzerSurface: Surface? = null,
        useHighSpeedMode: Boolean = bundle.sessionMode == VideoSessionMode.HIGH_SPEED
    ): CaptureRequest.Builder {
        val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
        builder.addTarget(previewSurface)
        builder.addTarget(bundle.mainRecordSurface)
        if (!useHighSpeedMode) {
            if (bundle.proxyRecordSurface != null) {
                builder.addTarget(bundle.proxyRecordSurface)
            } else if (analyzerSurface != null) {
                builder.addTarget(analyzerSurface)
            }
        }

        // Enforce locked FPS via CONTROL_AE_TARGET_FPS_RANGE = [N, N]
        val fpsPair = selectClosestSupportedFpsRange(bundle.targetFps, availableFpsRanges)
        builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(fpsPair.first, fpsPair.second))

        // Stabilization (Off / OIS / EIS / Hybrid OIS+EIS)
        if (videoControl != null && lens != null) {
            val (oisFlag, eisFlag) = ClosedLoopExposurePrioritySolver.resolveStabilizationFlags(
                mode = videoControl.stabilizationMode,
                supportsOis = lens.supportsOis
            )
            if (lens.supportsOis) {
                builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, oisFlag)
            }
            builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, eisFlag)
        } else {
            builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, stabilizationMode)
        }

        // Zoom ratio parity
        if (lens != null && manualControl != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.set(
                CaptureRequest.CONTROL_ZOOM_RATIO,
                manualControl.zoomRatio.coerceIn(lens.capabilities.minZoomRatio, lens.capabilities.maxZoomRatio)
            )
        }

        // Exposure: Closed-loop Shutter/ISO priority or Full Manual vs Auto AE + EV bias
        val wantManual = manualIso != null && manualExposureNs != null &&
            (lens == null || lens.capabilities.supportsManualSensor)
        if (wantManual) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, manualIso!!)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, manualExposureNs!!)
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            if (lens != null && videoControl != null) {
                val ev = videoControl.evBiasSteps.coerceIn(lens.evCompensationRange.lower, lens.evCompensationRange.upper)
                builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, ev)
                builder.set(CaptureRequest.CONTROL_AE_LOCK, videoControl.splitAeAf.aeLocked || (manualControl?.aeLocked == true))
            }
        }

        // Focus: AF-C Video / Tap AF / Manual Diopter / Infinity Lock + Split AE/AF regions
        if (lens != null && videoControl != null) {
            when (videoControl.afMode) {
                VideoAfMode.INFINITY_LOCK -> {
                    builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                    builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, lens.calibratedInfinityDiopters)
                }
                VideoAfMode.MANUAL_DIOPTER -> {
                    if (lens.supportsManualFocus) {
                        builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                        val maxD = lens.capabilities.minimumFocusDistanceDiopters.coerceAtLeast(0f)
                        val d = (manualControl?.manualFocusDiopters ?: 0f).coerceIn(0f, maxD)
                        builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, d)
                    }
                }
                VideoAfMode.TAP_SPOT -> {
                    builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
                }
                VideoAfMode.CONTINUOUS_VIDEO -> {
                    builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                }
            }
            if (activeArraySize != null) {
                val split = videoControl.splitAeAf
                val aeX = split.aeNormX ?: manualControl?.meteringNormalizedX
                val aeY = split.aeNormY ?: manualControl?.meteringNormalizedY
                if (aeX != null && aeY != null) {
                    val aeRect = MaxQualityCaptureRequestFactory.buildMeteringRect(activeArraySize, aeX, aeY)
                    builder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(aeRect))
                }
                val afX = split.afNormX ?: manualControl?.meteringNormalizedX
                val afY = split.afNormY ?: manualControl?.meteringNormalizedY
                if (afX != null && afY != null && videoControl.afMode != VideoAfMode.MANUAL_DIOPTER && videoControl.afMode != VideoAfMode.INFINITY_LOCK) {
                    val afRect = MaxQualityCaptureRequestFactory.buildMeteringRect(activeArraySize, afX, afY)
                    builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(afRect))
                }
            }
        }

        // White Balance parity (Planckian Kelvin + Tint or AWB)
        if (lens != null && manualControl != null) {
            if (manualControl.manualKelvin != null && lens.supportsManualWb) {
                builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
                builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
                val gains = PlanckianWhiteBalanceSolver.kelvinDuvToCameraRggbGains(
                    kelvin = manualControl.manualKelvin.toFloat(),
                    duvTint = manualControl.manualTint,
                    colorCorrectionTransform3x3 = lens.capabilities.colorCorrectionTransform3x3
                )
                builder.set(CaptureRequest.COLOR_CORRECTION_GAINS, RggbChannelVector(gains[0], gains[1], gains[2], gains[3]))
            } else {
                builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
                builder.set(CaptureRequest.CONTROL_AWB_LOCK, manualControl.awbLocked)
            }
        }

        return builder
    }

    fun buildVideoRepeatingRequest(
        device: CameraDevice,
        previewSurface: Surface,
        bundle: VideoSurfaceBundle,
        availableFpsRanges: List<Pair<Int, Int>>,
        stabilizationMode: Int = CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
        manualIso: Int? = null,
        manualExposureNs: Long? = null,
        lens: LensProfile? = null,
        manualControl: ManualCameraControlState? = null,
        videoControl: VideoExposureControlState? = null,
        activeArraySize: Rect? = null,
        analyzerSurface: Surface? = null
    ): CaptureRequest = buildVideoRepeatingRequestBuilder(
        device = device,
        previewSurface = previewSurface,
        bundle = bundle,
        availableFpsRanges = availableFpsRanges,
        stabilizationMode = stabilizationMode,
        manualIso = manualIso,
        manualExposureNs = manualExposureNs,
        lens = lens,
        manualControl = manualControl,
        videoControl = videoControl,
        activeArraySize = activeArraySize,
        analyzerSurface = analyzerSurface
    ).build()
}
