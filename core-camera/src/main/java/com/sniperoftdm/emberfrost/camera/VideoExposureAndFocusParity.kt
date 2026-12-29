package com.sniperoftdm.emberfrost.camera

import android.content.Context
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Build
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class VideoStabilizationMode(val label: String) {
    OFF("Off"),
    OIS("OIS"),
    EIS("EIS"),
    HYBRID("Hybrid OIS+EIS")
}

enum class VideoAfMode(val label: String) {
    CONTINUOUS_VIDEO("AF-C Video"),
    TAP_SPOT("Tap AF"),
    MANUAL_DIOPTER("MF Diopter"),
    INFINITY_LOCK("∞ Lock")
}

/**
 * Independent Split AE Exposure Point + AF Focus Point (long-press AE lock separate from AF).
 */
data class SplitAeAfState(
    val afNormX: Float? = null,
    val afNormY: Float? = null,
    val aeNormX: Float? = null,
    val aeNormY: Float? = null,
    val aeLocked: Boolean = false,
    val afLocked: Boolean = false
)

data class VideoExposureControlState(
    val priorityMode: ExposurePriorityMode = ExposurePriorityMode.AUTO,
    val lockedShutterAngleDeg: Float? = 180f,
    val lockedExposureNs: Long? = null,
    val lockedIso: Int? = null,
    val autoIsoMin: Int = 50,
    val autoIsoMax: Int = 3200,
    val evBiasSteps: Int = 0, // 1/3 EV steps
    val stabilizationMode: VideoStabilizationMode = VideoStabilizationMode.HYBRID,
    val afMode: VideoAfMode = VideoAfMode.CONTINUOUS_VIDEO,
    val splitAeAf: SplitAeAfState = SplitAeAfState()
)

data class SolvedManualExposure(
    val iso: Int,
    val exposureTimeNs: Long,
    val hitIsoCeiling: Boolean,
    val hitFrameBudgetCeiling: Boolean
)

/**
 * Closed-Loop Manual Shutter-Priority & ISO-Priority Solver for Camera2.
 *
 * Camera2 has NO native Shutter-Priority or ISO-Priority AE mode. When the user locks shutter angle
 * (e.g. 180° at 24fps = 1/48s) or locks ISO for noise control, we run `CONTROL_AE_MODE_OFF` and solve
 * the free variable smoothly each analyzer frame from measured scene luma + EV bias, strictly respecting:
 *   - Hardware ISO bounds & user auto-ISO noise clamp [autoIsoMin, autoIsoMax]
 *   - Active video FPS frame budget (exposureTimeNs <= 1_000_000_000 / fps) to preserve CFR cadence!
 */
object ClosedLoopExposurePrioritySolver {

    private const val TARGET_MIDDLE_GRAY_LUMA = 0.42f // ~18% linear gray in sRGB display space

    fun solveStep(
        state: VideoExposureControlState,
        measuredMeanLuma01: Float,
        currentIso: Int,
        currentExposureNs: Long,
        targetFps: Int,
        hardwareIsoMin: Int,
        hardwareIsoMax: Int,
        hardwareExpMinNs: Long,
        hardwareExpMaxNs: Long,
        dampingAlpha: Float = 0.35f
    ): SolvedManualExposure {
        val safeLuma = measuredMeanLuma01.coerceIn(0.02f, 0.98f)
        val evScale = 2.0.pow(state.evBiasSteps / 3.0).toFloat()
        val desiredLuma = (TARGET_MIDDLE_GRAY_LUMA * evScale).coerceIn(0.08f, 0.85f)
        val rawGainRatio = (desiredLuma / safeLuma).coerceIn(0.25f, 4.0f)
        val dampedRatio = 1.0f + dampingAlpha.coerceIn(0.05f, 1.0f) * (rawGainRatio - 1.0f)

        val isoFloor = maxOf(hardwareIsoMin, state.autoIsoMin).coerceAtMost(hardwareIsoMax)
        val isoCeil = minOf(hardwareIsoMax, state.autoIsoMax).coerceAtLeast(isoFloor)
        val fpsFrameBudgetNs = (1_000_000_000.0 / targetFps.coerceIn(1, 240)).roundToLong()
        val expCeil = minOf(hardwareExpMaxNs, fpsFrameBudgetNs).coerceAtLeast(hardwareExpMinNs)

        return when (state.priorityMode) {
            ExposurePriorityMode.SHUTTER_PRIORITY -> {
                val lockedExp = (state.lockedExposureNs
                    ?: state.lockedShutterAngleDeg?.let {
                        ShutterAngleController.evaluate(it, targetFps.toFloat(), minExposureNs = hardwareExpMinNs, maxExposureNs = expCeil).exposureTimeNs
                    }
                    ?: currentExposureNs).coerceIn(hardwareExpMinNs, expCeil)

                val proposedIso = (currentIso * dampedRatio).roundToInt()
                val clampedIso = proposedIso.coerceIn(isoFloor, isoCeil)
                SolvedManualExposure(
                    iso = clampedIso,
                    exposureTimeNs = lockedExp,
                    hitIsoCeiling = proposedIso >= isoCeil,
                    hitFrameBudgetCeiling = lockedExp >= expCeil
                )
            }

            ExposurePriorityMode.ISO_PRIORITY -> {
                val lockedIso = (state.lockedIso ?: currentIso).coerceIn(hardwareIsoMin, hardwareIsoMax)
                val proposedExp = (currentExposureNs * dampedRatio.toDouble()).roundToLong()
                val clampedExp = proposedExp.coerceIn(hardwareExpMinNs, expCeil)
                SolvedManualExposure(
                    iso = lockedIso,
                    exposureTimeNs = clampedExp,
                    hitIsoCeiling = false,
                    hitFrameBudgetCeiling = proposedExp >= expCeil
                )
            }

            ExposurePriorityMode.FULL_MANUAL -> {
                val iso = (state.lockedIso ?: currentIso).coerceIn(hardwareIsoMin, hardwareIsoMax)
                val exp = (state.lockedExposureNs ?: currentExposureNs).coerceIn(hardwareExpMinNs, expCeil)
                SolvedManualExposure(iso, exp, iso >= hardwareIsoMax, exp >= expCeil)
            }

            ExposurePriorityMode.AUTO -> {
                SolvedManualExposure(
                    iso = currentIso.coerceIn(isoFloor, isoCeil),
                    exposureTimeNs = currentExposureNs.coerceIn(hardwareExpMinNs, expCeil),
                    hitIsoCeiling = false,
                    hitFrameBudgetCeiling = false
                )
            }
        }
    }

    /** Maps VideoStabilizationMode cleanly onto Camera2 OIS & EIS request constants. */
    fun resolveStabilizationFlags(mode: VideoStabilizationMode, supportsOis: Boolean): Pair<Int, Int> {
        val oisFlag = if (supportsOis && (mode == VideoStabilizationMode.OIS || mode == VideoStabilizationMode.HYBRID)) {
            CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
        } else CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF

        val eisFlag = when (mode) {
            VideoStabilizationMode.OFF, VideoStabilizationMode.OIS ->
                CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            VideoStabilizationMode.EIS, VideoStabilizationMode.HYBRID -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
                } else {
                    CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
                }
            }
        }
        return Pair(oisFlag, eisFlag)
    }
}

/**
 * Shared Per-Lens Focus Calibration Store (0.5x / 1x / 2x / 3x / 5x) used by both Stills and Video.
 */
class PerLensFocusCalibrationStore(context: Context) {
    private val prefs = context.getSharedPreferences("emberfrost_lens_focus_cal", Context.MODE_PRIVATE)

    fun getInfinityDiopters(lensKey: String): Float =
        prefs.getFloat("inf_$lensKey", 0.0f).coerceIn(0f, 1.5f)

    fun saveInfinityDiopters(lensKey: String, diopters: Float) {
        prefs.edit().putFloat("inf_$lensKey", diopters.coerceIn(0f, 1.5f)).apply()
    }

    fun getMacroStopDiopters(lensKey: String, defaultMax: Float = 8.0f): Float =
        prefs.getFloat("macro_$lensKey", defaultMax).coerceAtLeast(0.5f)

    fun saveMacroStopDiopters(lensKey: String, diopters: Float) {
        prefs.edit().putFloat("macro_$lensKey", diopters.coerceAtLeast(0.5f)).apply()
    }
}
