package com.sniperoftdm.emberfrost.camera

import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.RggbChannelVector
import android.os.Build
import android.view.Surface
import kotlin.math.pow

enum class ExposurePriorityMode(val label: String) {
    AUTO("AUTO"),
    SHUTTER_PRIORITY("S"),
    ISO_PRIORITY("ISO"),
    FULL_MANUAL("M")
}

/**
 * Full hybrid manual/auto camera control state (inspired by Sony Photography Pro / Halide / MotionCam).
 * Null values mean "Auto" for that individual parameter so double-tapping any dial resets cleanly to Auto.
 */
data class ManualCameraControlState(
    val exposureMode: ExposurePriorityMode = ExposurePriorityMode.AUTO,
    val manualIso: Int? = null,
    val manualExposureNs: Long? = null,
    val evCompensationSteps: Int = 0,
    val manualFocusDiopters: Float? = null,
    val infinityLockEnabled: Boolean = false,
    val manualKelvin: Int? = null, // 2000K..10000K; null = AWB Auto
    val manualTint: Float = 0.0f,  // -1.0..+1.0
    val aeLocked: Boolean = false,
    val awbLocked: Boolean = false,
    val oisEnabled: Boolean = true,
    val zoomRatio: Float = 1.0f,
    val meteringMode: MeteringMode = MeteringMode.MATRIX,
    val shutterAngleDeg: Float? = null,
    val meteringNormalizedX: Float? = null,
    val meteringNormalizedY: Float? = null,
    val splitAeAf: SplitAeAfState = SplitAeAfState()
)

/**
 * Exact per-frame RAW16 sensor metadata extracted from TotalCaptureResult to squeeze maximum
 * physical accuracy out of M1 linearization, Section 1 rolling-shutter alignment, and CCM color.
 */
data class ExtractedRawFrameMetadata(
    val timestampNs: Long,
    val exposureTimeNs: Long,
    val iso: Int,
    val focusDistanceDiopters: Float,
    val rollingShutterSkewNs: Long,
    val dynamicBlackLevel4: FloatArray,
    val whiteLevel: Float,
    val wbGains4: FloatArray,
    val ccm3x3RowMajor: FloatArray,
    val noiseScale4: FloatArray,
    val noiseOffset4: FloatArray,
    val lscGains4: FloatArray?,
    val lscWidth: Int,
    val lscHeight: Int
)

/**
 * Maximum-quality Camera2 CaptureRequest factory applying best-practice RAW16 sensor settings:
 *   - STATISTICS_LENS_SHADING_MAP_MODE = ON (per-frame 4-channel LSC)
 *   - LENS_OPTICAL_STABILIZATION_MODE = ON (mechanical OIS sharpness)
 *   - CONTROL_VIDEO_STABILIZATION_MODE = OFF (no digital EIS crop/warp corrupting gyro flow)
 *   - NOISE_REDUCTION_MODE = OFF & EDGE_MODE = OFF (pure un-smeared, halo-free RAW)
 *   - HOT_PIXEL_MODE = HIGH_QUALITY (dynamic on-sensor stuck-pixel cleanup)
 */
object MaxQualityCaptureRequestFactory {

    fun buildPreviewRequest(
        device: CameraDevice,
        lens: LensProfile,
        control: ManualCameraControlState,
        activeArraySize: Rect?,
        targets: List<Surface>,
        autoBaseExposureNs: Long,
        autoBaseIso: Int
    ): CaptureRequest {
        val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
        targets.forEach { builder.addTarget(it) }
        applyCommonOpticalQualitySettings(builder, lens, control, isRawCapture = false)
        applyExposureControls(builder, lens, control, autoBaseExposureNs, autoBaseIso, lockAeAwbForBurst = false)
        applyFocusControls(builder, lens, control, activeArraySize)
        applyWhiteBalanceControls(builder, lens, control, lockAwbForBurst = false)
        return builder.build()
    }

    fun buildRawBurstFrameRequest(
        device: CameraDevice,
        lens: LensProfile,
        control: ManualCameraControlState,
        rawSurface: Surface?,
        jpegSurface: Surface? = null,
        jpegOrientationDeg: Int = 90,
        overrideExposureNs: Long? = null,
        overrideIso: Int? = null,
        overrideFocusDiopters: Float? = null,
        lockAeAwb: Boolean = true,
        autoBaseExposureNs: Long = 10_000_000L,
        autoBaseIso: Int = 100
    ): CaptureRequest {
        val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
        rawSurface?.let { builder.addTarget(it) }
        jpegSurface?.let { builder.addTarget(it) }
        val isPureRaw = rawSurface != null && jpegSurface == null
        applyCommonOpticalQualitySettings(builder, lens, control, isRawCapture = isPureRaw)

        if (jpegSurface != null) {
            builder.set(CaptureRequest.JPEG_QUALITY, 95.toByte())
            builder.set(CaptureRequest.JPEG_ORIENTATION, jpegOrientationDeg)
        }

        val effectiveControl = control.copy(
            manualExposureNs = overrideExposureNs ?: control.manualExposureNs,
            manualIso = overrideIso ?: control.manualIso,
            manualFocusDiopters = overrideFocusDiopters ?: control.manualFocusDiopters,
            exposureMode = if (overrideExposureNs != null || overrideIso != null) {
                ExposurePriorityMode.FULL_MANUAL
            } else control.exposureMode
        )

        applyExposureControls(
            builder, lens, effectiveControl,
            autoBaseExposureNs, autoBaseIso, lockAeAwbForBurst = lockAeAwb
        )
        applyFocusControls(builder, lens, effectiveControl, activeArraySize = null)
        applyWhiteBalanceControls(builder, lens, effectiveControl, lockAwbForBurst = lockAeAwb)
        return builder.build()
    }

    private fun applyCommonOpticalQualitySettings(
        builder: CaptureRequest.Builder,
        lens: LensProfile,
        control: ManualCameraControlState,
        isRawCapture: Boolean
    ) {
        // Request per-frame 4-channel Lens Shading Correction map
        builder.set(
            CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE,
            CameraMetadata.STATISTICS_LENS_SHADING_MAP_MODE_ON
        )
        // Always keep EIS disabled so rolling-shutter gyro geometry stays exact
        builder.set(
            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
            CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
        )
        // Mechanical OIS maximizes handheld sharpness at lower ISOs
        if (lens.supportsOis) {
            builder.set(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                if (control.oisEnabled) CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                else CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF
            )
        }
        if (lens.supportsHighQualityHotPixel) {
            builder.set(CaptureRequest.HOT_PIXEL_MODE, CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val clampedZoom = control.zoomRatio.coerceIn(
                lens.capabilities.minZoomRatio,
                lens.capabilities.maxZoomRatio
            )
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, clampedZoom)
        }
        if (isRawCapture) {
            builder.set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_OFF)
            builder.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_OFF)
        }
    }

    private fun applyExposureControls(
        builder: CaptureRequest.Builder,
        lens: LensProfile,
        control: ManualCameraControlState,
        autoBaseExposureNs: Long,
        autoBaseIso: Int,
        lockAeAwbForBurst: Boolean
    ) {
        val wantManualSensor = lens.capabilities.supportsManualSensor && (
            control.exposureMode == ExposurePriorityMode.FULL_MANUAL ||
                control.manualIso != null ||
                control.manualExposureNs != null
            )

        if (wantManualSensor) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            val targetIso = (control.manualIso ?: autoBaseIso).coerceIn(lens.isoRange.lower, lens.isoRange.upper)
            val targetExp = (control.manualExposureNs ?: autoBaseExposureNs)
                .coerceIn(lens.exposureTimeRangeNs.lower, lens.exposureTimeRangeNs.upper)
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, targetIso)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, targetExp)
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            val clampedEv = control.evCompensationSteps
                .coerceIn(lens.evCompensationRange.lower, lens.evCompensationRange.upper)
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, clampedEv)
            builder.set(CaptureRequest.CONTROL_AE_LOCK, control.aeLocked || control.splitAeAf.aeLocked || lockAeAwbForBurst)
        }
    }

    private fun applyFocusControls(
        builder: CaptureRequest.Builder,
        lens: LensProfile,
        control: ManualCameraControlState,
        activeArraySize: Rect?
    ) {
        when {
            control.infinityLockEnabled -> {
                builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, lens.calibratedInfinityDiopters)
            }
            control.manualFocusDiopters != null && lens.supportsManualFocus -> {
                builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                val maxDiopters = lens.capabilities.minimumFocusDistanceDiopters.coerceAtLeast(0f)
                builder.set(
                    CaptureRequest.LENS_FOCUS_DISTANCE,
                    control.manualFocusDiopters.coerceIn(0.0f, maxDiopters)
                )
            }
            else -> {
                builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                if (activeArraySize != null) {
                    val aeX = control.splitAeAf.aeNormX ?: control.meteringNormalizedX
                    val aeY = control.splitAeAf.aeNormY ?: control.meteringNormalizedY
                    val aeRegions = MeteringRegionBuilder.toCamera2MeteringRectangles(
                        activeArray = activeArraySize,
                        mode = if (control.splitAeAf.aeNormX != null) MeteringMode.SPOT else control.meteringMode,
                        tapNormX = aeX,
                        tapNormY = aeY
                    )
                    builder.set(CaptureRequest.CONTROL_AE_REGIONS, aeRegions)
                    val afX = control.splitAeAf.afNormX ?: control.meteringNormalizedX
                    val afY = control.splitAeAf.afNormY ?: control.meteringNormalizedY
                    if (afX != null && afY != null) {
                        val afRegion = buildMeteringRect(activeArraySize, afX, afY)
                        builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(afRegion))
                    }
                }
            }
        }
    }

    private fun applyWhiteBalanceControls(
        builder: CaptureRequest.Builder,
        lens: LensProfile,
        control: ManualCameraControlState,
        lockAwbForBurst: Boolean
    ) {
        if (control.manualKelvin != null && lens.supportsManualWb) {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            val gains = PlanckianWhiteBalanceSolver.kelvinDuvToCameraRggbGains(
                kelvin = control.manualKelvin.toFloat(),
                duvTint = control.manualTint,
                colorCorrectionTransform3x3 = lens.capabilities.colorCorrectionTransform3x3
            )
            builder.set(
                CaptureRequest.COLOR_CORRECTION_GAINS,
                RggbChannelVector(gains[0], gains[1], gains[2], gains[3])
            )
        } else {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
            builder.set(CaptureRequest.CONTROL_AWB_LOCK, control.awbLocked || lockAwbForBurst)
        }
    }

    /**
     * Pure JVM-testable Planckian-locus Kelvin (2000K..10000K) + tint -> [R, G_even, G_odd, B] gains
     * referenced to D65 (6500K -> [1, 1, 1, 1]).
     */
    fun kelvinToLinearRgbGains(kelvin: Float, tint: Float = 0.0f): FloatArray {
        val k = kelvin.coerceIn(2000f, 10000f)
        val norm = (k - 6500f) / 4500f
        val rGain = (1.0 + 0.55 * norm).coerceIn(0.45, 2.5).toFloat()
        val bGain = (1.0 - 0.55 * norm).coerceIn(0.45, 2.5).toFloat()
        val gTint = (2.0.pow(tint.coerceIn(-1f, 1f) * 0.2)).toFloat()
        return floatArrayOf(rGain, gTint, gTint, bGain)
    }

    /**
     * Planckian-locus Kelvin (2000K..10000K) + tint -> Camera2 RggbChannelVector approximation
     * matching core-native color_calibration.cpp.
     */
    fun kelvinToRggbChannelVector(kelvin: Float, tint: Float = 0.0f): RggbChannelVector {
        val gains = kelvinToLinearRgbGains(kelvin, tint)
        return RggbChannelVector(gains[0], gains[1], gains[2], gains[3])
    }

    fun buildMeteringRect(activeArray: Rect, normX: Float, normY: Float, radiusFrac: Float = 0.08f): MeteringRectangle {
        val cx = (activeArray.left + normX.coerceIn(0.05f, 0.95f) * activeArray.width()).toInt()
        val cy = (activeArray.top + normY.coerceIn(0.05f, 0.95f) * activeArray.height()).toInt()
        val halfW = (activeArray.width() * radiusFrac).toInt().coerceAtLeast(32)
        val halfH = (activeArray.height() * radiusFrac).toInt().coerceAtLeast(32)
        val left = (cx - halfW).coerceIn(activeArray.left, activeArray.right - 1)
        val top = (cy - halfH).coerceIn(activeArray.top, activeArray.bottom - 1)
        val width = (2 * halfW).coerceAtMost(activeArray.right - left)
        val height = (2 * halfH).coerceAtMost(activeArray.bottom - top)
        return MeteringRectangle(left, top, width, height, MeteringRectangle.METERING_WEIGHT_MAX - 1)
    }

    /**
     * Extracts exact per-frame dynamic black level, LSC map, noise profile, rolling shutter skew,
     * WB gains, and CCM from a TotalCaptureResult for core-native linear radiance processing.
     */
    fun extractRawMetadata(
        result: TotalCaptureResult,
        characteristics: CameraCharacteristics
    ): ExtractedRawFrameMetadata {
        val ts = result.get(CaptureResult.SENSOR_TIMESTAMP) ?: 0L
        val exp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 10_000_000L
        val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: 100
        val focus = result.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: 0f
        val skew = result.get(CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW) ?: 20_000_000L

        val dynBl = result.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL)
        val blackLevel4 = if (dynBl != null && dynBl.size >= 4) {
            floatArrayOf(dynBl[0], dynBl[1], dynBl[2], dynBl[3])
        } else {
            val pat = characteristics.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN)
            if (pat != null) {
                val arr = IntArray(4)
                pat.copyTo(arr, 0)
                floatArrayOf(arr[0].toFloat(), arr[1].toFloat(), arr[2].toFloat(), arr[3].toFloat())
            } else {
                floatArrayOf(64f, 64f, 64f, 64f)
            }
        }
        val whiteLevel = (characteristics.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL) ?: 1023).toFloat()

        val gains = result.get(CaptureResult.COLOR_CORRECTION_GAINS)
        val wb4 = if (gains != null) {
            floatArrayOf(gains.red, gains.greenEven, gains.greenOdd, gains.blue)
        } else {
            floatArrayOf(1f, 1f, 1f, 1f)
        }

        val ccmObj = result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM)
        val ccm9 = if (ccmObj != null) {
            FloatArray(9) { idx -> ccmObj.getElement(idx % 3, idx / 3).toFloat() }
        } else {
            floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        }

        val noisePairs = result.get(CaptureResult.SENSOR_NOISE_PROFILE)
        val scale4 = FloatArray(4) { 1e-4f }
        val offset4 = FloatArray(4) { 1e-6f }
        if (noisePairs != null && noisePairs.size >= 4) {
            for (c in 0 until 4) {
                scale4[c] = noisePairs[c].first.toFloat().coerceAtLeast(1e-8f)
                offset4[c] = noisePairs[c].second.toFloat().coerceAtLeast(1e-8f)
            }
        }

        val lscMap = result.get(CaptureResult.STATISTICS_LENS_SHADING_CORRECTION_MAP)
        var lscGains: FloatArray? = null
        var lscW = 0
        var lscH = 0
        if (lscMap != null && lscMap.columnCount > 0 && lscMap.rowCount > 0) {
            lscW = lscMap.columnCount
            lscH = lscMap.rowCount
            val buf = FloatArray(lscW * lscH * 4)
            lscMap.copyGainFactors(buf, 0)
            lscGains = buf
        }

        return ExtractedRawFrameMetadata(
            timestampNs = ts,
            exposureTimeNs = exp,
            iso = iso,
            focusDistanceDiopters = focus,
            rollingShutterSkewNs = skew,
            dynamicBlackLevel4 = blackLevel4,
            whiteLevel = whiteLevel,
            wbGains4 = wb4,
            ccm3x3RowMajor = ccm9,
            noiseScale4 = scale4,
            noiseOffset4 = offset4,
            lscGains4 = lscGains,
            lscWidth = lscW,
            lscHeight = lscH
        )
    }
}
