package com.sniperoftdm.emberfrost.storage.vault

import kotlinx.serialization.Serializable

@Serializable
enum class SmartBookmarkCategory(val displayName: String, val searchAliases: List<String>) {
    GOLDEN_HOUR("Golden Hour", listOf("golden", "golden hour", "sunset", "sunrise", "warm hour")),
    BLUE_HOUR("Blue Hour", listOf("blue hour", "twilight", "dusk", "dawn")),
    NIGHT("Night", listOf("night", "low light", "astro", "stars", "dark", "gece")),
    SELFIE("Selfie", listOf("selfie", "front", "me")),
    PORTRAIT("Portrait", listOf("portrait", "person", "face", "bokeh")),
    LANDSCAPE("Landscape", listOf("landscape", "nature", "horizon", "mountain", "sky")),
    SCREENSHOT("Screenshot", listOf("screenshot", "screen", "ui", "capture")),
    MEME_OR_DOCUMENT("Meme / Doc", listOf("meme", "memes", "document", "doc", "text", "receipt", "notes")),
    HDR_RAW("RAW / HDR", listOf("raw", "hdr", "dng", "efhdr", "burst")),
    VERIFIED_INTEGRITY("Verified P1", listOf("verified", "signed", "c2pa", "proof", "authentic")),
    FAVORITE("Favorite", listOf("favorite", "favorites", "fav", "starred"))
}

@Serializable
enum class OklabColorTag(val displayName: String, val swatchHex: Long, val searchAliases: List<String>) {
    BLUE("Blue", 0xFF38BDF8, listOf("blue", "cobalt", "indigo", "navy", "frost", "mavi")),
    CYAN_TEAL("Cyan / Teal", 0xFF14B8A6, listOf("cyan", "teal", "aqua", "turquoise")),
    RED("Red", 0xFFEF4444, listOf("red", "crimson", "scarlet", "kirmizi")),
    EMBER_ORANGE("Ember / Orange", 0xFFE86A33, listOf("ember", "orange", "amber", "copper", "fire")),
    GOLD_YELLOW("Gold / Yellow", 0xFFF59E0B, listOf("gold", "yellow", "warm", "sun")),
    GREEN("Green", 0xFF22C55E, listOf("green", "foliage", "forest", "emerald", "yesil")),
    PURPLE("Purple", 0xFFA855F7, listOf("purple", "violet", "lavender")),
    PINK_MAGENTA("Pink / Magenta", 0xFFEC4899, listOf("pink", "magenta", "rose")),
    MONOCHROME("Monochrome", 0xFF94A3B8, listOf("monochrome", "bw", "black and white", "grayscale", "gray"))
}

@Serializable
enum class VaultMediaSource {
    SCENE_PACKET,
    SYSTEM_GALLERY
}

/**
 * Perceptual OKLab color distribution & dominance metrics for natural color search
 * (e.g. searching "Blue" ranks the strongest blue-dominant frames first).
 */
@Serializable
data class OklabColorProfile(
    val meanL: Float = 0.5f,
    val meanChroma: Float = 0.0f,
    val colorScores: Map<OklabColorTag, Float> = emptyMap(),
    val dominantColors: List<OklabColorTag> = emptyList(),
    val dominantSwatchesRgb: List<Int> = emptyList(),
    val edgeBimodalScore: Float = 0.0f,
    val flatAreaFraction: Float = 0.0f,
    val skinToneFraction: Float = 0.0f,
    val topSkyBlueFraction: Float = 0.0f,
    val topSkyWarmFraction: Float = 0.0f,
    val bottomNatureFraction: Float = 0.0f
) {
    fun scoreFor(tag: OklabColorTag): Float = colorScores[tag] ?: 0.0f
}

/**
 * Unified offline index entry covering both EmberFrost ScenePackets and Android MediaStore photos.
 */
@Serializable
data class VaultMediaEntry(
    val id: String,
    val source: VaultMediaSource,
    val displayName: String,
    val uriOrPath: String,
    val packetDirPath: String? = null,
    val capturedEpochMs: Long,
    val widthPx: Int,
    val heightPx: Int,
    val captureModeTag: String? = null,
    val iso: Int? = null,
    val exposureTimeNs: Long? = null,
    val isFrontCamera: Boolean = false,
    val hasCameraExif: Boolean = true,
    val detectedFaceCount: Int = 0,
    val maxFaceEyeRatio: Float = 0.0f,
    val cameraModel: String? = null,
    val focalLengthMm: Float? = null,
    val hasP1IntegrityProof: Boolean = false,
    val hasLinearHdr: Boolean = false,
    val hasRawDng: Boolean = false,
    val latitudeDeg: Double? = null,
    val longitudeDeg: Double? = null,
    val colorProfile: OklabColorProfile = OklabColorProfile(),
    val bookmarks: Set<SmartBookmarkCategory> = emptySet(),
    val semanticTags: Set<String> = emptySet(),
    val embeddingFloat16Base64: String? = null,
    val indexedByLlm: Boolean = false,
    val lastIndexedEpochMs: Long = 0L
)

@Serializable
data class VaultIndexDatabase(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val lastFullScanEpochMs: Long = 0L,
    val entries: Map<String, VaultMediaEntry> = emptyMap()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 3
    }
}

data class VaultIndexProgress(
    val isScanning: Boolean = false,
    val scannedCount: Int = 0,
    val totalCount: Int = 0,
    val currentLabel: String = "",
    val llmEnrichedCount: Int = 0
) {
    val fraction: Float
        get() = if (totalCount <= 0) 0f else (scannedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)
}
