package com.sniperoftdm.emberfrost.storage.vault

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
enum class CullFlag(val label: String) {
    UNFLAGGED("Unflagged"),
    PICK("Pick"),
    REJECT("Reject")
}

@Serializable
enum class PhotoColorLabel(val label: String, val swatchHex: Long) {
    NONE("None", 0x00000000),
    RED("Red", 0xFFEF4444),
    YELLOW("Yellow", 0xFFFBBF24),
    GREEN("Green", 0xFF22C55E),
    BLUE("Blue", 0xFF38C8FF),
    PURPLE("Purple", 0xFFA855F7)
}

@Serializable
data class PhotoLibraryMetadata(
    val mediaId: String,
    val rating: Int = 0, // 0..5
    val flag: CullFlag = CullFlag.UNFLAGGED,
    val colorLabel: PhotoColorLabel = PhotoColorLabel.NONE,
    val title: String = "",
    val caption: String = "",
    val hierarchicalKeywords: Set<String> = emptySet(), // e.g. "Nature > Mountains > Sunset"
    val eyeBlinkDetected: Boolean = false,
    val sharpnessScore: Float = 0.5f,
    val albumIds: Set<String> = emptySet()
)

@Serializable
data class StudioAlbum(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val parentFolderName: String = "",
    val coverMediaId: String? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Serializable
data class SmartAlbumRule(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val minRating: Int = 0,
    val requiredFlag: CullFlag? = null,
    val requiredColorLabel: PhotoColorLabel? = null,
    val rawOnly: Boolean = false,
    val minIso: Int? = null,
    val requiredKeyword: String? = null
) {
    fun matches(entry: VaultMediaEntry, meta: PhotoLibraryMetadata?): Boolean {
        val rating = meta?.rating ?: 0
        if (rating < minRating) return false
        if (requiredFlag != null && (meta?.flag ?: CullFlag.UNFLAGGED) != requiredFlag) return false
        if (requiredColorLabel != null && (meta?.colorLabel ?: PhotoColorLabel.NONE) != requiredColorLabel) return false
        if (rawOnly && !entry.hasRawDng && !entry.hasLinearHdr) return false
        if (minIso != null && (entry.iso ?: 0) < minIso) return false
        if (!requiredKeyword.isNullOrBlank()) {
            val kwLower = requiredKeyword.lowercase()
            val allKws = (meta?.hierarchicalKeywords.orEmpty() + entry.semanticTags)
                .flatMap { it.split('>').map { s -> s.trim().lowercase() } }
            if (allKws.none { it.contains(kwLower) }) return false
        }
        return true
    }
}

@Serializable
data class ProLibraryCatalogDatabase(
    val schemaVersion: Int = 1,
    val metadataByMediaId: Map<String, PhotoLibraryMetadata> = emptyMap(),
    val albums: List<StudioAlbum> = emptyList(),
    val smartAlbums: List<SmartAlbumRule> = defaultSmartAlbums(),
    val importAutoPresetId: String? = null
) {
    companion object {
        fun defaultSmartAlbums(): List<SmartAlbumRule> = listOf(
            SmartAlbumRule(id = "smart_picks", name = "5-Star & Picks", minRating = 4, requiredFlag = CullFlag.PICK),
            SmartAlbumRule(id = "smart_raw", name = "RAW & Linear HDR", rawOnly = true),
            SmartAlbumRule(id = "smart_high_iso", name = "Night / High ISO (800+)", minIso = 800)
        )
    }
}

/**
 * Structured + natural-language hybrid query parser supporting LightCraft/Lightroom operators:
 *   rating:>3  flag:pick  color:blue  iso:>800  format:raw  keyword:mountains  "red car at sunset"
 */
data class ParsedLibraryQuery(
    val minRating: Int? = null,
    val requiredFlag: CullFlag? = null,
    val requiredColorLabel: PhotoColorLabel? = null,
    val minIso: Int? = null,
    val rawOnly: Boolean = false,
    val keywordFilter: String? = null,
    val freeTextTerms: String = ""
)

object StructuredLibrarySearchEngine {

    fun parseQuery(rawQuery: String): ParsedLibraryQuery {
        var minRating: Int? = null
        var flag: CullFlag? = null
        var colorLabel: PhotoColorLabel? = null
        var minIso: Int? = null
        var rawOnly = false
        var keyword: String? = null
        val freeTokens = mutableListOf<String>()

        val tokens = Regex(""""[^"]+"|\S+""").findAll(rawQuery.trim()).map { it.value }.toList()
        for (tok in tokens) {
            val lower = tok.lowercase()
            when {
                lower.startsWith("rating:>") -> minRating = lower.removePrefix("rating:>").toIntOrNull()?.plus(1)
                lower.startsWith("rating:>=") -> minRating = lower.removePrefix("rating:>=").toIntOrNull()
                lower.startsWith("rating:") -> minRating = lower.removePrefix("rating:").toIntOrNull()
                lower == "flag:pick" -> flag = CullFlag.PICK
                lower == "flag:reject" -> flag = CullFlag.REJECT
                lower.startsWith("iso:>") -> minIso = lower.removePrefix("iso:>").toIntOrNull()
                lower == "format:raw" -> rawOnly = true
                lower.startsWith("keyword:") -> keyword = tok.substringAfter(':').trim('"')
                lower.startsWith("color:") -> {
                    val name = lower.removePrefix("color:")
                    colorLabel = PhotoColorLabel.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                }
                else -> freeTokens += tok.trim('"')
            }
        }

        return ParsedLibraryQuery(
            minRating = minRating,
            requiredFlag = flag,
            requiredColorLabel = colorLabel,
            minIso = minIso,
            rawOnly = rawOnly,
            keywordFilter = keyword,
            freeTextTerms = freeTokens.joinToString(" ").trim()
        )
    }

    fun filterEntries(
        entries: List<VaultMediaEntry>,
        catalog: ProLibraryCatalogDatabase,
        rawQuery: String
    ): List<VaultMediaEntry> {
        val q = parseQuery(rawQuery)
        val rule = SmartAlbumRule(
            name = "ad_hoc",
            minRating = q.minRating ?: 0,
            requiredFlag = q.requiredFlag,
            requiredColorLabel = q.requiredColorLabel,
            rawOnly = q.rawOnly,
            minIso = q.minIso,
            requiredKeyword = q.keywordFilter
        )
        return entries.filter { entry ->
            val meta = catalog.metadataByMediaId[entry.id]
            if (!rule.matches(entry, meta)) return@filter false
            if (q.freeTextTerms.isBlank()) return@filter true
            val needle = q.freeTextTerms.lowercase()
            val haystack = buildString {
                append(entry.displayName.lowercase()).append(' ')
                append(meta?.title?.lowercase().orEmpty()).append(' ')
                append(meta?.caption?.lowercase().orEmpty()).append(' ')
                append(meta?.hierarchicalKeywords?.joinToString(" ")?.lowercase().orEmpty()).append(' ')
                append(entry.semanticTags.joinToString(" ").lowercase()).append(' ')
                append(entry.bookmarks.joinToString(" ") { it.displayName.lowercase() }).append(' ')
                append(entry.colorProfile.dominantColors.joinToString(" ") { it.displayName.lowercase() })
            }
            needle.split(' ').filter(String::isNotBlank).all { haystack.contains(it) }
        }
    }
}

class ProLibraryCatalogStore(private val catalogFile: File) {
    private val json = Json { prettyPrint = true; encodeDefaults = true; ignoreUnknownKeys = true }

    fun load(): ProLibraryCatalogDatabase {
        if (!catalogFile.exists()) return ProLibraryCatalogDatabase()
        return runCatching {
            json.decodeFromString<ProLibraryCatalogDatabase>(catalogFile.readText(Charsets.UTF_8))
        }.getOrElse { ProLibraryCatalogDatabase() }
    }

    fun save(db: ProLibraryCatalogDatabase) {
        catalogFile.parentFile?.mkdirs()
        val tmp = File(catalogFile.parentFile, "${catalogFile.name}.tmp")
        tmp.writeText(json.encodeToString(db), Charsets.UTF_8)
        if (catalogFile.exists()) catalogFile.delete()
        if (!tmp.renameTo(catalogFile)) {
            catalogFile.writeText(json.encodeToString(db), Charsets.UTF_8)
            tmp.delete()
        }
    }
}
