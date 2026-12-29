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
data class EditRecipe(
    val schemaVersion: Int = 1,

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
    val softwareGlareSuppression: Float = 0.0f // 0.0..1.0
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
        softwareGlareSuppression = softwareGlareSuppression.coerceIn(0.0f, 1.0f)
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
