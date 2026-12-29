package com.sniperoftdm.emberfrost.storage.editor

import com.sniperoftdm.emberfrost.gl.DehazeGlareParams
import com.sniperoftdm.emberfrost.gl.MaterialDspParams
import com.sniperoftdm.emberfrost.gl.OpticalLensProfile
import com.sniperoftdm.emberfrost.gl.VirtualGlassParams
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class CropAspectRatio(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    RATIO_4_3("4:3", 4f / 3f),
    RATIO_3_2("3:2", 3f / 2f),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_239_1("2.39:1", 2.39f),
    RATIO_1_1("1:1", 1f)
}

@Serializable
enum class RecipeLensDna(val displayName: String) {
    NONE("Optical Native (Off)"),
    NOCTILUX_50_F12("50mm f/1.2 Noctilux"),
    GM_85_F14("85mm f/1.4 GM"),
    CATS_EYE_VIGNETTE("Cat's-Eye Optical Vignette"),
    HELIOS_44_2_SWIRL("Helios 44-2 Petzval Swirl"),
    ANAMORPHIC_18X("1.8× Anamorphic");

    fun toGlProfile(): OpticalLensProfile = when (this) {
        NONE, NOCTILUX_50_F12 -> OpticalLensProfile.NOCTILUX_50_F12
        GM_85_F14 -> OpticalLensProfile.GM_85_F14
        CATS_EYE_VIGNETTE -> OpticalLensProfile.CATS_EYE_VIGNETTE
        HELIOS_44_2_SWIRL -> OpticalLensProfile.HELIOS_44_2_SWIRL
        ANAMORPHIC_18X -> OpticalLensProfile.ANAMORPHIC_18X
    }
}

enum class RecipeCategory(val label: String) {
    TONE_AND_GND("Tone & AgX / GND"),
    LOOK_DNA("Color & Look DNA"),
    VIRTUAL_GLASS("Virtual Glass & 3D Light"),
    MATERIAL_DSP("Material Anti-Slop"),
    ATMOSPHERE("Dehaze & Software Glare"),
    GEOMETRY("Geometry")
}

/**
 * Complete non-destructive Darkroom edit recipe stored inside every A4 ScenePacket.
 * Strictly maps 1:1 onto EmberFrost's linear-light analytical DSP stages:
 *   N1 Virtual GND -> N4 Dehaze & Software Glare -> M4 Material DSP ->
 *   M3 Virtual Glass & 3D Relight -> N5 AgX Highlight Roll-Off -> M2 33³ OKLab LUT.
 */
@Serializable
data class ToneCurveNode(val x: Float, val y: Float)

@Serializable
data class ToneCurvesRecipe(
    val master: List<ToneCurveNode> = listOf(ToneCurveNode(0f, 0f), ToneCurveNode(1f, 1f)),
    val red: List<ToneCurveNode> = listOf(ToneCurveNode(0f, 0f), ToneCurveNode(1f, 1f)),
    val green: List<ToneCurveNode> = listOf(ToneCurveNode(0f, 0f), ToneCurveNode(1f, 1f)),
    val blue: List<ToneCurveNode> = listOf(ToneCurveNode(0f, 0f), ToneCurveNode(1f, 1f))
) {
    fun isIdentity(): Boolean {
        fun isLinear(pts: List<ToneCurveNode>) =
            pts.size == 2 && pts[0].x == 0f && pts[0].y == 0f && pts[1].x == 1f && pts[1].y == 1f
        return isLinear(master) && isLinear(red) && isLinear(green) && isLinear(blue)
    }
}

@Serializable
data class ColorWheelShift(
    val aShift: Float = 0f, // OKLab a axis (-0.25..+0.25)
    val bShift: Float = 0f, // OKLab b axis (-0.25..+0.25)
    val lShift: Float = 0f  // OKLab L shift (-0.25..+0.25)
)

@Serializable
data class ThreeWayColorWheelsRecipe(
    val lift: ColorWheelShift = ColorWheelShift(),
    val gamma: ColorWheelShift = ColorWheelShift(),
    val gain: ColorWheelShift = ColorWheelShift()
)

/** 8 equal hue bins around the perceptual OKLab hue circle (0° to 315° in 45° steps). */
@Serializable
enum class OklabHslBin(val binIndex: Int, val centerDeg: Float, val label: String, val swatchHex: Long) {
    RED_MAGENTA(0, 0f, "Red", 0xFFEF4444),
    EMBER_ORANGE(1, 45f, "Orange", 0xFFF97316),
    GOLD_YELLOW(2, 90f, "Yellow", 0xFFEAB308),
    FOLIAGE_GREEN(3, 135f, "Green", 0xFF22C55E),
    CYAN_TEAL(4, 180f, "Aqua", 0xFF06B6D4),
    COBALT_BLUE(5, 225f, "Blue", 0xFF3B82F6),
    INDIGO_VIOLET(6, 270f, "Purple", 0xFF8B5CF6),
    ROSE_MAGENTA(7, 315f, "Magenta", 0xFFEC4899)
}

@Serializable
data class HslBandShift(
    val hueDeg: Float = 0f,      // -30..+30 deg
    val saturation: Float = 0f,  // -1.0..+1.0
    val lightness: Float = 0f    // -0.35..+0.35
)

@Serializable
data class ControlPointRecipe(
    val id: String,
    val normX: Float,
    val normY: Float,
    val radius: Float = 0.22f,
    val feather: Float = 0.65f,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val sharpness: Float = 0f
)

@Serializable
data class HealingBrushStrokeRecipe(
    val id: String,
    val pointsFlatXY: List<Float>, // [x0, y0, x1, y1, ...] normalized 0..1
    val brushRadiusNorm: Float = 0.03f,
    val feather: Float = 0.5f
)

@Serializable
enum class DoubleExposureBlend(val shaderId: Int, val label: String) {
    SCREEN(0, "Screen"),
    LIGHTEN(1, "Lighten"),
    MULTIPLY(2, "Multiply"),
    OVERLAY(3, "Overlay"),
    LINEAR_ADD(4, "Linear Add")
}

@Serializable
data class DoubleExposureRecipe(
    val secondaryUriOrPath: String? = null,
    val blendMode: DoubleExposureBlend = DoubleExposureBlend.SCREEN,
    val opacity: Float = 0.5f,
    val offsetNormX: Float = 0f,
    val offsetNormY: Float = 0f,
    val scale: Float = 1.0f,
    val rotationDeg: Float = 0f
)

@Serializable
enum class SoftProofTarget(val label: String) {
    OFF("Off"),
    SRGB("sRGB Proof"),
    DISPLAY_P3("Display P3")
}

@Serializable
data class EditRecipe(
    val schemaVersion: Int = 2,

    // N5 AgX & Linear Tone Controls
    val exposureEv: Float = 0.0f,         // -4.0..+4.0 EV
    val agxContrast: Float = 1.0f,        // 0.6..1.5
    val highlightsTrim: Float = 0.0f,     // -1.0..+1.0
    val shadowsLift: Float = 0.0f,        // -1.0..+1.0

    // N1 Semantic Horizon-Locked Virtual GND
    val gndEnabled: Boolean = false,
    val gndSkyTrimEv: Float = -1.2f,      // -4.0..+1.0 EV
    val gndFeatherRadiusPx: Int = 8,      // 2..32 px

    // N7 Geometry / Straighten
    val straightenDeg: Float = 0.0f,      // -15..+15 deg
    val cropAspectRatio: CropAspectRatio = CropAspectRatio.ORIGINAL,

    // M2 Color & 33³ OKLab Look DNA
    val whiteBalanceKelvin: Int = 6500,   // 2000..10000 K
    val whiteBalanceTint: Float = 0.0f,   // -1.0..+1.0
    val lutAssetId: String? = null,       // e.g., "l1_ember_frost", "l2_night_city", or user custom path
    val lutStrength: Float = 0.0f,        // 0.0..1.0

    // M3 Virtual Glass, Film Halation & Artistic 3D Relighting
    val lensDna: RecipeLensDna = RecipeLensDna.NONE,
    val focusDepth: Float = 0.7f,         // 0.0..1.0 relative inverse depth
    val maxBokehRadiusPx: Float = 0.0f,   // 0..36 px
    val catsEyeStrength: Float = 0.45f,   // 0.0..1.0
    val swirlStrength: Float = 0.55f,     // 0.0..1.0
    val halationEnabled: Boolean = false,
    val halationThreshold: Float = 0.85f, // 0.3..1.5
    val halationStrength: Float = 0.25f,  // 0.0..1.0
    val relightEnabled: Boolean = false,
    val keyLightX: Float = 0.35f,         // -1.0..+1.0 NDC
    val keyLightY: Float = 0.40f,         // -1.0..+1.0 NDC
    val keyLightZ: Float = 0.90f,         // 0.2..2.5
    val keyLightIntensity: Float = 0.0f,  // 0.0..2.0
    val keyLightColorHex: Long = 0xFFFFB27A,
    val rimLightX: Float = -0.60f,        // -1.0..+1.0 NDC
    val rimLightY: Float = 0.35f,         // -1.0..+1.0 NDC
    val rimLightZ: Float = 0.55f,         // 0.2..2.5
    val rimLightIntensity: Float = 0.0f,  // 0.0..2.0
    val rimLightColorHex: Long = 0xFF38BDF8,

    // M4 Material-Aware "Anti-Slop" DSP
    val skyDenoiseSpatial: Float = 1.6f,       // 0.5..4.0
    val skyDenoiseRange: Float = 0.08f,        // 0.01..0.25
    val skinTexturePreserve: Float = 0.95f,    // 0.75..1.0 (never plastic)
    val structureMicroContrast: Float = 0.0f,  // 0.0..0.45 (strictly clamped safe ceiling)
    val structureHaloClamp: Float = 0.08f,     // 0.02..0.15
    val filmGrainEnabled: Boolean = false,
    val filmGrainSigma: Float = 0.025f,        // 0.0..0.08 (luminance-zoned midtone envelope)

    // N4 Depth-Scaled Koschmieder Dehaze & Software Specular Glare Suppression (NEVER CPL)
    val dehazeBeta: Float = 0.0f,              // 0.0..2.0
    val softwareGlareSuppression: Float = 0.0f, // 0.0..1.0

    // Pro Darkroom v2 Controls (Curves, 3-Way OKLab Wheels, 8-Bin HSL, U-Points, PatchMatch, Double Exposure, Soft-Proof)
    val toneCurves: ToneCurvesRecipe = ToneCurvesRecipe(),
    val colorWheels: ThreeWayColorWheelsRecipe = ThreeWayColorWheelsRecipe(),
    val hslBins: Map<OklabHslBin, HslBandShift> = emptyMap(),
    val controlPoints: List<ControlPointRecipe> = emptyList(),
    val healingStrokes: List<HealingBrushStrokeRecipe> = emptyList(),
    val doubleExposure: DoubleExposureRecipe? = null,
    val softProofTarget: SoftProofTarget = SoftProofTarget.OFF,
    val vignetteStrength: Float = 0.0f         // -1.0..+1.0
) {
    /**
     * Clamps every parameter into its physically safe mathematical range.
     */
    fun sanitized(): EditRecipe = copy(
        exposureEv = exposureEv.coerceIn(-4.0f, 4.0f),
        agxContrast = agxContrast.coerceIn(0.6f, 1.5f),
        highlightsTrim = highlightsTrim.coerceIn(-1.0f, 1.0f),
        shadowsLift = shadowsLift.coerceIn(-1.0f, 1.0f),
        gndSkyTrimEv = gndSkyTrimEv.coerceIn(-4.0f, 1.0f),
        gndFeatherRadiusPx = gndFeatherRadiusPx.coerceIn(2, 32),
        straightenDeg = straightenDeg.coerceIn(-15.0f, 15.0f),
        whiteBalanceKelvin = whiteBalanceKelvin.coerceIn(2000, 10000),
        whiteBalanceTint = whiteBalanceTint.coerceIn(-1.0f, 1.0f),
        lutStrength = lutStrength.coerceIn(0.0f, 1.0f),
        focusDepth = focusDepth.coerceIn(0.0f, 1.0f),
        maxBokehRadiusPx = maxBokehRadiusPx.coerceIn(0.0f, 36.0f),
        catsEyeStrength = catsEyeStrength.coerceIn(0.0f, 1.0f),
        swirlStrength = swirlStrength.coerceIn(0.0f, 1.0f),
        halationThreshold = halationThreshold.coerceIn(0.3f, 1.5f),
        halationStrength = halationStrength.coerceIn(0.0f, 1.0f),
        keyLightX = keyLightX.coerceIn(-1.0f, 1.0f),
        keyLightY = keyLightY.coerceIn(-1.0f, 1.0f),
        keyLightZ = keyLightZ.coerceIn(0.2f, 2.5f),
        keyLightIntensity = keyLightIntensity.coerceIn(0.0f, 2.0f),
        rimLightX = rimLightX.coerceIn(-1.0f, 1.0f),
        rimLightY = rimLightY.coerceIn(-1.0f, 1.0f),
        rimLightZ = rimLightZ.coerceIn(0.2f, 2.5f),
        rimLightIntensity = rimLightIntensity.coerceIn(0.0f, 2.0f),
        skyDenoiseSpatial = skyDenoiseSpatial.coerceIn(0.5f, 4.0f),
        skyDenoiseRange = skyDenoiseRange.coerceIn(0.01f, 0.25f),
        skinTexturePreserve = skinTexturePreserve.coerceIn(0.75f, 1.0f),
        structureMicroContrast = structureMicroContrast.coerceIn(0.0f, MAX_SAFE_MICRO_CONTRAST),
        structureHaloClamp = structureHaloClamp.coerceIn(0.02f, 0.15f),
        filmGrainSigma = filmGrainSigma.coerceIn(0.0f, 0.08f),
        dehazeBeta = dehazeBeta.coerceIn(0.0f, 2.0f),
        softwareGlareSuppression = softwareGlareSuppression.coerceIn(0.0f, 1.0f),
        vignetteStrength = vignetteStrength.coerceIn(-1.0f, 1.0f)
    )

    fun toVirtualGlassParams(): VirtualGlassParams = VirtualGlassParams(
        lensProfile = lensDna.toGlProfile(),
        focusDepth = focusDepth,
        maxBokehRadiusPx = if (lensDna == RecipeLensDna.NONE) 0.0f else maxBokehRadiusPx,
        catsEyeStrength = catsEyeStrength,
        swirlStrength = swirlStrength,
        halationThreshold = halationThreshold,
        halationStrength = if (halationEnabled) halationStrength else 0.0f,
        keyIntensity = if (relightEnabled) keyLightIntensity else 0.0f,
        rimIntensity = if (relightEnabled) rimLightIntensity else 0.0f
    )

    fun toMaterialDspParams(): MaterialDspParams = MaterialDspParams(
        skySigS = skyDenoiseSpatial,
        skySigR = skyDenoiseRange,
        skinTextureKeep = skinTexturePreserve,
        structureMicroContrast = structureMicroContrast,
        haloClamp = structureHaloClamp,
        grainStrength = if (filmGrainEnabled) filmGrainSigma else 0.0f
    )

    fun toDehazeGlareParams(): DehazeGlareParams = DehazeGlareParams(
        dehazeBeta = dehazeBeta,
        transmissionFloor = 0.15f,
        softwareGlareSuppression = softwareGlareSuppression
    )

    fun isModifiedFromDefault(): Boolean = sanitized() != DEFAULT

    fun canonicalJson(): String = CANONICAL_JSON.encodeToString(sanitized())

    companion object {
        const val MAX_SAFE_MICRO_CONTRAST = 0.45f
        val DEFAULT = EditRecipe()

        val CANONICAL_JSON = Json {
            prettyPrint = false
            encodeDefaults = true
            ignoreUnknownKeys = true
        }

        val PRETTY_JSON = Json {
            prettyPrint = true
            encodeDefaults = true
            ignoreUnknownKeys = true
        }
    }
}
