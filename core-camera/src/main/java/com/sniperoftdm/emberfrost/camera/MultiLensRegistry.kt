package com.sniperoftdm.emberfrost.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.util.Range
import kotlin.math.roundToInt

enum class LensRole(val shortLabel: String) {
    ULTRAWIDE("0.5×"),
    MAIN("1×"),
    TELE_2X("2×"),
    TELE_3X("3×"),
    TELE_5X("5×"),
    FRONT("Front")
}

/**
 * Hardware-transparent per-lens descriptor probed from CameraCharacteristics.
 * Exposes ONLY ranges actually supported by the physical/logical camera sensor.
 */
data class LensProfile(
    val cameraId: String,
    val role: LensRole,
    val zoomLabel: String,
    val focalLengthMm: Float,
    val eq35mmFocalMm: Float,
    val lensFacing: Int,
    val capabilities: CameraCapabilityReport,
    val isoRange: Range<Int>,
    val exposureTimeRangeNs: Range<Long>,
    val evCompensationRange: Range<Int>,
    val evStepRational: Double,
    val supportsOis: Boolean,
    val supportsHighQualityHotPixel: Boolean,
    val supportsManualFocus: Boolean,
    val supportsManualWb: Boolean,
    val calibratedInfinityDiopters: Float = 0.0f
)

/**
 * Per-lens N6 Zero-Hunt Infinity Lock calibration offset persistence backed by SharedPreferences.
 */
class LensCalibrationStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getInfinityDiopters(cameraId: String): Float =
        prefs.getFloat("$KEY_INF_PREFIX$cameraId", 0.0f)

    fun saveInfinityDiopters(cameraId: String, diopters: Float) {
        prefs.edit().putFloat("$KEY_INF_PREFIX$cameraId", diopters.coerceIn(0.0f, 1.0f)).apply()
    }

    companion object {
        private const val PREFS_NAME = "emberfrost_lens_calibration"
        private const val KEY_INF_PREFIX = "d_inf_cal_"
    }
}

/**
 * Discovers all available back & front lenses via CameraManager, computes 35mm-equivalent
 * focal lengths & zoom labels, and extracts full hardware manual ranges.
 */
object MultiLensRegistry {

    private const val FULL_FRAME_SENSOR_WIDTH_MM = 36.0f

    fun discoverLenses(
        cameraManager: CameraManager,
        calibrationStore: LensCalibrationStore? = null
    ): List<LensProfile> {
        val rawProfiles = mutableListOf<LensProfile>()
        val ids = runCatching { cameraManager.cameraIdList }.getOrDefault(emptyArray())

        for (id in ids) {
            val chars = runCatching { cameraManager.getCameraCharacteristics(id) }.getOrNull() ?: continue
            val cap = runCatching { CameraCapabilitiesProbe.probeCamera(cameraManager, id) }.getOrNull() ?: continue
            val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: CameraCharacteristics.LENS_FACING_BACK
            val focal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 4.5f
            val sensorW = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width?.coerceAtLeast(1.0f) ?: 6.4f
            val eq35 = (focal / sensorW) * FULL_FRAME_SENSOR_WIDTH_MM

            val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE) ?: Range(50, 3200)
            val expRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
                ?: Range(100_000L, 1_000_000_000L)
            val evRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE) ?: Range(-12, 12)
            val evStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toDouble() ?: (1.0 / 3.0)

            val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
            val supportsOis = oisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)

            val hotPixelModes = chars.get(CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES) ?: IntArray(0)
            val supportsHqHotPixel = hotPixelModes.contains(CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY) ||
                hotPixelModes.contains(CameraMetadata.HOT_PIXEL_MODE_FAST)

            val minFocus = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
            val supportsManualFocus = cap.supportsManualSensor && minFocus > 0f

            val awbModes = chars.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES) ?: IntArray(0)
            val supportsManualWb = awbModes.contains(CameraMetadata.CONTROL_AWB_MODE_OFF)

            val role = classifyRole(facing, eq35)
            val dInfCal = calibrationStore?.getInfinityDiopters(id) ?: 0.0f

            rawProfiles.add(
                LensProfile(
                    cameraId = id,
                    role = role,
                    zoomLabel = formatZoomLabel(facing, eq35),
                    focalLengthMm = focal,
                    eq35mmFocalMm = eq35,
                    lensFacing = facing,
                    capabilities = cap,
                    isoRange = isoRange,
                    exposureTimeRangeNs = expRange,
                    evCompensationRange = evRange,
                    evStepRational = evStep,
                    supportsOis = supportsOis,
                    supportsHighQualityHotPixel = supportsHqHotPixel,
                    supportsManualFocus = supportsManualFocus,
                    supportsManualWb = supportsManualWb,
                    calibratedInfinityDiopters = dInfCal
                )
            )
        }

        // Deduplicate by role (prefer RAW-capable sensor with largest pixel area) and sort wide -> tele -> front
        val backGrouped = rawProfiles
            .filter { it.lensFacing == CameraCharacteristics.LENS_FACING_BACK }
            .groupBy { it.role }
            .values
            .map { candidates ->
                candidates.maxByOrNull { c ->
                    val rawBonus = if (c.capabilities.supportsRawSensor) 1_000_000_000L else 0L
                    val area = (c.capabilities.rawSize?.width ?: c.capabilities.previewSize.width).toLong() *
                        (c.capabilities.rawSize?.height ?: c.capabilities.previewSize.height).toLong()
                    rawBonus + area
                }!!
            }
            .sortedBy { it.eq35mmFocalMm }

        val frontBest = rawProfiles
            .filter { it.lensFacing == CameraCharacteristics.LENS_FACING_FRONT }
            .maxByOrNull { it.capabilities.previewSize.width.toLong() * it.capabilities.previewSize.height.toLong() }

        return if (frontBest != null) backGrouped + frontBest else backGrouped
    }

    fun classifyRole(lensFacing: Int, eq35mmFocalMm: Float): LensRole {
        if (lensFacing == CameraCharacteristics.LENS_FACING_FRONT) return LensRole.FRONT
        return when {
            eq35mmFocalMm < 19.0f -> LensRole.ULTRAWIDE
            eq35mmFocalMm < 40.0f -> LensRole.MAIN
            eq35mmFocalMm < 65.0f -> LensRole.TELE_2X
            eq35mmFocalMm < 105.0f -> LensRole.TELE_3X
            else -> LensRole.TELE_5X
        }
    }

    fun formatZoomLabel(lensFacing: Int, eq35mmFocalMm: Float, mainEq35mm: Float = 24.0f): String {
        if (lensFacing == CameraCharacteristics.LENS_FACING_FRONT) return "Front"
        val ratio = (eq35mmFocalMm / mainEq35mm.coerceAtLeast(10.0f))
        return when {
            ratio < 0.75f -> "0.5×"
            ratio < 1.35f -> "1×"
            ratio < 2.45f -> "${(ratio * 10f).roundToInt() / 10f}×".removeSuffix(".0×").let {
                if (it.endsWith("×")) it else "${it}×"
            }
            else -> "${ratio.roundToInt()}×"
        }
    }
}
