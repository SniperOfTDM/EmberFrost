package com.sniperoftdm.emberfrost.storage.editor

import kotlinx.serialization.Serializable

@Serializable
data class PointColorTarget(
    val id: String,
    val targetHueDeg: Float = 0f,     // 0..360 deg
    val targetChroma: Float = 0.15f,  // 0..0.4 OKLab chroma
    val targetLightness: Float = 0.5f,// 0..1 OKLab L
    val hueRange: Float = 0.35f,      // 0.05..1.0
    val satRange: Float = 0.5f,       // 0.05..1.0
    val lumRange: Float = 0.6f,       // 0.05..1.0
    val hueShiftDeg: Float = 0f,      // -60..+60
    val satShift: Float = 0f,         // -1..+1
    val lumShift: Float = 0f          // -0.5..+0.5
)

@Serializable
data class FourWayColorGrading(
    val shadows: ColorWheelShift = ColorWheelShift(),
    val midtones: ColorWheelShift = ColorWheelShift(),
    val highlights: ColorWheelShift = ColorWheelShift(),
    val global: ColorWheelShift = ColorWheelShift(),
    val blending: Float = 0.5f,       // 0..1
    val balance: Float = 0.0f         // -1..+1
)

@Serializable
data class BlackAndWhiteMix(
    val enabled: Boolean = false,
    val red: Float = 0.30f,
    val orange: Float = 0.45f,
    val yellow: Float = 0.65f,
    val green: Float = 0.50f,
    val aqua: Float = 0.40f,
    val blue: Float = 0.25f,
    val purple: Float = 0.30f,
    val magenta: Float = 0.35f
)

@Serializable
data class CameraCalibrationParams(
    val shadowTint: Float = 0f,       // -1..+1
    val redPrimaryHue: Float = 0f,    // -1..+1
    val redPrimarySat: Float = 0f,    // -1..+1
    val greenPrimaryHue: Float = 0f,  // -1..+1
    val greenPrimarySat: Float = 0f,  // -1..+1
    val bluePrimaryHue: Float = 0f,   // -1..+1
    val bluePrimarySat: Float = 0f    // -1..+1
)

@Serializable
data class SnapseedCreativeParams(
    val ambiance: Float = 0f,         // -1..+1
    val tonalContrast: Float = 0f,    // 0..1
    val hdrScape: Float = 0f,         // 0..1
    val drama: Float = 0f,            // 0..1
    val glamourGlow: Float = 0f,      // 0..1
    val vintageStrength: Float = 0f,  // 0..1
    val noirStrength: Float = 0f,     // 0..1
    val grungeStrength: Float = 0f,   // 0..1
    val retroluxStrength: Float = 0f, // 0..1
    val softenSkin: Float = 0f,       // 0..1
    val borderWidthFraction: Float = 0f, // 0..0.12
    val borderColorHex: Long = 0xFFFFFFFF
)

@Serializable
data class DetailSharpenParams(
    val sharpenAmount: Float = 0f,    // 0..1.5
    val sharpenRadius: Float = 1.0f,  // 0.5..3.0
    val sharpenDetail: Float = 0.25f, // 0..1
    val sharpenMasking: Float = 0f,   // 0..1
    val lumaNoiseReduction: Float = 0f,  // 0..1
    val colorNoiseReduction: Float = 0.15f // 0..1
)

@Serializable
data class OpticsCorrectionParams(
    val distortion: Float = 0f,       // -1..+1
    val scale: Float = 1.0f,          // 0.8..1.3
    val lateralCaDefringe: Float = 0f,// 0..1
    val lensVignetteFix: Float = 0f   // -1..+1
)

@Serializable
enum class UprightMode(val displayName: String) {
    OFF("Off"),
    AUTO("Auto"),
    LEVEL("Level"),
    VERTICAL("Vertical"),
    FULL("Full")
}

@Serializable
enum class SocialCropPreset(val label: String, val aspectRatio: Float?) {
    ORIGINAL("Original", null),
    FREE("Free", null),
    SQUARE_1_1("1:1 Square", 1.0f),
    INSTAGRAM_4_5("4:5 Portrait", 4f / 5f),
    TIKTOK_9_16("9:16 Vertical", 9f / 16f),
    CINEMA_16_9("16:9 Wide", 16f / 9f),
    CLASSIC_3_2("3:2 Photo", 3f / 2f),
    SENSOR_4_3("4:3 Sensor", 4f / 3f),
    ANAMORPHIC_239("2.39:1 Scope", 2.39f)
}

@Serializable
data class GeometryTransformParams(
    val uprightMode: UprightMode = UprightMode.OFF,
    val verticalPerspective: Float = 0f,   // -1..+1
    val horizontalPerspective: Float = 0f, // -1..+1
    val rotateFineDeg: Float = 0f,         // -45..+45
    val aspectAdjust: Float = 0f,          // -1..+1
    val scale: Float = 1.0f,               // 0.5..2.0
    val offsetX: Float = 0f,               // -0.5..+0.5
    val offsetY: Float = 0f,               // -0.5..+0.5
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val cropPreset: SocialCropPreset = SocialCropPreset.ORIGINAL
)

@Serializable
data class PostCropVignetteParams(
    val amount: Float = 0f,           // -1..+1
    val midpoint: Float = 0.5f,       // 0..1
    val roundness: Float = 0f,        // -1..+1
    val feather: Float = 0.5f,        // 0..1
    val highlightsPreserve: Float = 0.35f // 0..1
)

@Serializable
data class FilmGrainParams(
    val amount: Float = 0f,           // 0..1
    val size: Float = 0.35f,          // 0.1..1.0
    val roughness: Float = 0.5f       // 0..1
)

@Serializable
data class EditSyncMask(
    val light: Boolean = true,
    val color: Boolean = true,
    val effects: Boolean = true,
    val detail: Boolean = true,
    val optics: Boolean = false,
    val geometry: Boolean = false,
    val lookPreset: Boolean = true,
    val masks: Boolean = false
)

/**
 * Full Wave 2 Hybrid Studio Recipe combining EmberFrost's base EditRecipe with Lightroom Mobile,
 * LightSpot, LightCraft, and Droidtable parameters (100% non-destructive).
 */
@Serializable
data class HybridStudioRecipe(
    val schemaVersion: Int = 3,
    val base: EditRecipe = EditRecipe(),
    val whites: Float = 0f,           // -1..+1
    val blacks: Float = 0f,           // -1..+1
    val vibrance: Float = 0f,         // -1..+1
    val saturation: Float = 0f,       // -1..+1
    val texture: Float = 0f,          // -1..+1
    val clarity: Float = 0f,          // -1..+1
    val lookId: String? = null,
    val lookAmount: Float = 1.0f,     // 0.0..2.0 (0% - 200%)
    val pointColors: List<PointColorTarget> = emptyList(),
    val colorGrading: FourWayColorGrading = FourWayColorGrading(),
    val bwMix: BlackAndWhiteMix = BlackAndWhiteMix(),
    val calibration: CameraCalibrationParams = CameraCalibrationParams(),
    val creative: SnapseedCreativeParams = SnapseedCreativeParams(),
    val detail: DetailSharpenParams = DetailSharpenParams(),
    val optics: OpticsCorrectionParams = OpticsCorrectionParams(),
    val geometry: GeometryTransformParams = GeometryTransformParams(),
    val postCropVignette: PostCropVignetteParams = PostCropVignetteParams(),
    val grain: FilmGrainParams = FilmGrainParams(),
    val layerStack: StudioLayerStack = StudioLayerStack()
) {
    /** Selectively copies enabled groups from [source] into this recipe (LightCraft/Lightroom Sync). */
    fun applySelectiveSync(source: HybridStudioRecipe, mask: EditSyncMask): HybridStudioRecipe {
        var next = this
        if (mask.light) {
            next = next.copy(
                base = next.base.copy(
                    exposureEv = source.base.exposureEv,
                    agxContrast = source.base.agxContrast,
                    highlightsTrim = source.base.highlightsTrim,
                    shadowsLift = source.base.shadowsLift,
                    toneCurves = source.base.toneCurves
                ),
                whites = source.whites,
                blacks = source.blacks
            )
        }
        if (mask.color) {
            next = next.copy(
                base = next.base.copy(
                    whiteBalanceKelvin = source.base.whiteBalanceKelvin,
                    whiteBalanceTint = source.base.whiteBalanceTint,
                    hslBins = source.base.hslBins
                ),
                vibrance = source.vibrance,
                saturation = source.saturation,
                pointColors = source.pointColors,
                colorGrading = source.colorGrading,
                bwMix = source.bwMix,
                calibration = source.calibration
            )
        }
        if (mask.effects) {
            next = next.copy(
                base = next.base.copy(
                    dehazeBeta = source.base.dehazeBeta,
                    halationEnabled = source.base.halationEnabled,
                    halationStrength = source.base.halationStrength
                ),
                texture = source.texture,
                clarity = source.clarity,
                creative = source.creative,
                postCropVignette = source.postCropVignette,
                grain = source.grain
            )
        }
        if (mask.detail) next = next.copy(detail = source.detail)
        if (mask.optics) next = next.copy(optics = source.optics)
        if (mask.geometry) next = next.copy(geometry = source.geometry)
        if (mask.lookPreset) next = next.copy(lookId = source.lookId, lookAmount = source.lookAmount)
        return next
    }
}
