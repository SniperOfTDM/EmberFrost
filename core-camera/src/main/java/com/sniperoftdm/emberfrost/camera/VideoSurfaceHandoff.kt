package com.sniperoftdm.emberfrost.camera

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Build
import android.util.Range
import android.view.Surface
import java.util.concurrent.Executor

enum class VideoSessionMode(val camera2SessionType: Int) {
    /** Standard 2- or 3-surface session (Preview + Main Record + optional Proxy). */
    REGULAR(SessionConfiguration.SESSION_REGULAR),
    /** Constrained high-speed session for 120+ fps video capture. */
    HIGH_SPEED(SessionConfiguration.SESSION_HIGH_SPEED)
}

data class VideoSurfaceBundle(
    val mainRecordSurface: Surface,
    val proxyRecordSurface: Surface? = null,
    val targetFps: Int = 30,
    val enableHlg10DynamicRange: Boolean = false
) {
    val sessionMode: VideoSessionMode
        get() = if (targetFps >= 120) VideoSessionMode.HIGH_SPEED else VideoSessionMode.REGULAR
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
        callback: CameraCaptureSession.StateCallback
    ): SessionConfiguration {
        val configs = mutableListOf<OutputConfiguration>()
        fun wrapSurface(surface: Surface): OutputConfiguration = OutputConfiguration(surface).apply {
            if (bundle.enableHlg10DynamicRange && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                dynamicRangeProfile = DynamicRangeProfiles.HLG10
            }
        }
        configs.add(wrapSurface(previewSurface))
        configs.add(wrapSurface(bundle.mainRecordSurface))
        if (bundle.proxyRecordSurface != null && bundle.sessionMode == VideoSessionMode.REGULAR) {
            configs.add(wrapSurface(bundle.proxyRecordSurface))
        }
        return SessionConfiguration(bundle.sessionMode.camera2SessionType, configs, executor, callback)
    }

    fun buildVideoRepeatingRequest(
        device: CameraDevice,
        previewSurface: Surface,
        bundle: VideoSurfaceBundle,
        availableFpsRanges: List<Pair<Int, Int>>,
        stabilizationMode: Int = CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
        manualIso: Int? = null,
        manualExposureNs: Long? = null
    ): CaptureRequest {
        val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
        builder.addTarget(previewSurface)
        builder.addTarget(bundle.mainRecordSurface)
        if (bundle.proxyRecordSurface != null && bundle.sessionMode == VideoSessionMode.REGULAR) {
            builder.addTarget(bundle.proxyRecordSurface)
        }

        // Enforce locked FPS via CONTROL_AE_TARGET_FPS_RANGE = [N, N]
        val fpsPair = selectClosestSupportedFpsRange(bundle.targetFps, availableFpsRanges)
        builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(fpsPair.first, fpsPair.second))
        builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, stabilizationMode)

        if (manualIso != null && manualExposureNs != null) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, manualIso)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, manualExposureNs)
        }
        return builder.build()
    }
}
