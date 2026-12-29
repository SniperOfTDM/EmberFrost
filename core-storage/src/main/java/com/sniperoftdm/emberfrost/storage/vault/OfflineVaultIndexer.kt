package com.sniperoftdm.emberfrost.storage.vault

import com.sniperoftdm.emberfrost.field.LightBand
import com.sniperoftdm.emberfrost.field.NoaaSolarCalculator
import com.sniperoftdm.emberfrost.storage.packet.AtomicFileWriter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.util.Locale

data class IndexableMediaCandidate(
    val id: String,
    val source: VaultMediaSource,
    val displayName: String,
    val uriOrPath: String,
    val relativePathHint: String = "",
    val packetDirPath: String? = null,
    val capturedEpochMs: Long,
    val widthPx: Int,
    val heightPx: Int,
    val captureModeTag: String? = null,
    val iso: Int? = null,
    val exposureTimeNs: Long? = null,
    val isFrontCamera: Boolean = false,
    val hasCameraExif: Boolean = true,
    val hasP1IntegrityProof: Boolean = false,
    val hasLinearHdr: Boolean = false,
    val hasRawDng: Boolean = false,
    val latitudeDeg: Double? = null,
    val longitudeDeg: Double? = null,
    val thumbnailArgb: IntArray? = null,
    val thumbnailWidth: Int = 0,
    val thumbnailHeight: Int = 0
)

data class SemanticEnrichmentOutput(
    val extraBookmarks: Set<SmartBookmarkCategory> = emptySet(),
    val semanticTags: Set<String> = emptySet(),
    val embeddingFloat16Base64: String? = null
)

/**
 * Optional Tier 2/3 ML & camera-closed Gemma 4 E2B enrichment hook.
 * Tier 1 (4-6 GB) omits this cleanly and runs 100% zero-LLM OKLab + EXIF + NOAA bookmarking.
 */
fun interface SemanticVaultEnricher {
    suspend fun enrich(candidate: IndexableMediaCandidate, colorProfile: OklabColorProfile): SemanticEnrichmentOutput
}

/**
 * 100% Offline Smart Library Indexer & Auto-Bookmarker.
 *
 * Scans local ScenePackets and system MediaStore photos on first launch or idle background,
 * extracting exact OKLab color dominance profiles, NOAA solar light bands, EXIF heuristics
 * (Golden Hour, Blue Hour, Night, Selfie, Screenshot, Meme/Document, RAW/HDR, Verified P1),
 * and optional Tier 2/3 local Gemma 4 E2B / Apache-2.0 visual tags.
 */
class OfflineVaultIndexer(
    private val indexFile: File
) {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private val _progress = MutableStateFlow(VaultIndexProgress())
    val progress: StateFlow<VaultIndexProgress> = _progress.asStateFlow()

    @Volatile
    private var cachedDb: VaultIndexDatabase? = null

    fun loadDatabase(): VaultIndexDatabase {
        cachedDb?.let { return it }
        if (!indexFile.exists()) {
            return VaultIndexDatabase().also { cachedDb = it }
        }
        val loaded = runCatching {
            json.decodeFromString<VaultIndexDatabase>(indexFile.readText(Charsets.UTF_8))
        }.getOrDefault(VaultIndexDatabase())
        cachedDb = loaded
        return loaded
    }

    fun saveDatabaseAtomic(db: VaultIndexDatabase) {
        indexFile.parentFile?.mkdirs()
        AtomicFileWriter.writeUtf8Atomic(indexFile, json.encodeToString(db))
        cachedDb = db
    }

    suspend fun indexCandidates(
        candidates: List<IndexableMediaCandidate>,
        enricher: SemanticVaultEnricher? = null,
        forceReindex: Boolean = false,
        nowEpochMs: Long = System.currentTimeMillis()
    ): VaultIndexDatabase {
        val existing = loadDatabase()
        val mutableEntries = existing.entries.toMutableMap()
        val toProcess = if (forceReindex) {
            candidates
        } else {
            candidates.filter { c ->
                val prev = mutableEntries[c.id]
                prev == null || (enricher != null && !prev.indexedByLlm)
            }
        }

        if (toProcess.isEmpty()) {
            _progress.value = VaultIndexProgress(
                isScanning = false,
                scannedCount = candidates.size,
                totalCount = candidates.size,
                currentLabel = "Library up to date"
            )
            return existing
        }

        var llmCount = 0
        _progress.value = VaultIndexProgress(
            isScanning = true,
            scannedCount = 0,
            totalCount = toProcess.size,
            currentLabel = "Scanning offline photo library..."
        )

        toProcess.forEachIndexed { idx, candidate ->
            val colorProfile = if (candidate.thumbnailArgb != null &&
                candidate.thumbnailWidth > 0 && candidate.thumbnailHeight > 0
            ) {
                OklabColorAnalyzer.analyzeArgbPixels(
                    candidate.thumbnailArgb,
                    candidate.thumbnailWidth,
                    candidate.thumbnailHeight
                )
            } else {
                mutableEntries[candidate.id]?.colorProfile ?: OklabColorProfile()
            }

            val bookmarks = classifyHeuristicBookmarks(candidate, colorProfile).toMutableSet()
            val tags = mutableSetOf<String>()
            candidate.captureModeTag?.takeIf { it.isNotBlank() }?.let { tags.add(it.lowercase(Locale.US)) }
            colorProfile.dominantColors.forEach { tags.add(it.displayName.lowercase(Locale.US)) }

            var embeddingB64 = mutableEntries[candidate.id]?.embeddingFloat16Base64
            var usedLlm = mutableEntries[candidate.id]?.indexedByLlm ?: false

            if (enricher != null) {
                val enriched = runCatching { enricher.enrich(candidate, colorProfile) }.getOrNull()
                if (enriched != null) {
                    bookmarks.addAll(enriched.extraBookmarks)
                    tags.addAll(enriched.semanticTags.map { it.trim().lowercase(Locale.US) }.filter { it.isNotBlank() })
                    if (enriched.embeddingFloat16Base64 != null) {
                        embeddingB64 = enriched.embeddingFloat16Base64
                    }
                    usedLlm = true
                    llmCount++
                }
            }

            mutableEntries[candidate.id] = VaultMediaEntry(
                id = candidate.id,
                source = candidate.source,
                displayName = candidate.displayName,
                uriOrPath = candidate.uriOrPath,
                packetDirPath = candidate.packetDirPath,
                capturedEpochMs = candidate.capturedEpochMs,
                widthPx = candidate.widthPx,
                heightPx = candidate.heightPx,
                captureModeTag = candidate.captureModeTag,
                iso = candidate.iso,
                exposureTimeNs = candidate.exposureTimeNs,
                isFrontCamera = candidate.isFrontCamera,
                hasCameraExif = candidate.hasCameraExif,
                hasP1IntegrityProof = candidate.hasP1IntegrityProof,
                hasLinearHdr = candidate.hasLinearHdr,
                hasRawDng = candidate.hasRawDng,
                latitudeDeg = candidate.latitudeDeg,
                longitudeDeg = candidate.longitudeDeg,
                colorProfile = colorProfile,
                bookmarks = bookmarks,
                semanticTags = tags,
                embeddingFloat16Base64 = embeddingB64,
                indexedByLlm = usedLlm,
                lastIndexedEpochMs = nowEpochMs
            )

            _progress.value = VaultIndexProgress(
                isScanning = true,
                scannedCount = idx + 1,
                totalCount = toProcess.size,
                currentLabel = candidate.displayName,
                llmEnrichedCount = llmCount
            )
        }

        val updated = VaultIndexDatabase(
            schemaVersion = 1,
            lastFullScanEpochMs = nowEpochMs,
            entries = mutableEntries
        )
        saveDatabaseAtomic(updated)
        _progress.value = VaultIndexProgress(
            isScanning = false,
            scannedCount = toProcess.size,
            totalCount = toProcess.size,
            currentLabel = "Indexed ${mutableEntries.size} items offline",
            llmEnrichedCount = llmCount
        )
        return updated
    }

    fun toggleFavorite(entryId: String): VaultIndexDatabase {
        val db = loadDatabase()
        val entry = db.entries[entryId] ?: return db
        val nextBookmarks = entry.bookmarks.toMutableSet()
        if (SmartBookmarkCategory.FAVORITE in nextBookmarks) {
            nextBookmarks.remove(SmartBookmarkCategory.FAVORITE)
        } else {
            nextBookmarks.add(SmartBookmarkCategory.FAVORITE)
        }
        val nextMap = db.entries.toMutableMap()
        nextMap[entryId] = entry.copy(bookmarks = nextBookmarks)
        val updated = db.copy(entries = nextMap)
        saveDatabaseAtomic(updated)
        return updated
    }

    companion object {
        /**
         * Pure zero-LLM offline bookmark classification combining NOAA solar ephemeris,
         * Camera2/EXIF telemetry, path clues, and exact OKLab color/flatness signatures.
         */
        fun classifyHeuristicBookmarks(
            c: IndexableMediaCandidate,
            color: OklabColorProfile
        ): Set<SmartBookmarkCategory> {
            val out = mutableSetOf<SmartBookmarkCategory>()
            val lowerName = (c.displayName + " " + c.relativePathHint).lowercase(Locale.US)

            // 1. Screenshot detection (path/name OR non-camera flat UI signature)
            val looksLikeScreenshotPath = lowerName.contains("screenshot") || lowerName.contains("screen_shot")
            val tallPhoneAspect = if (c.widthPx > 0 && c.heightPx > 0) {
                val aspect = maxOf(c.widthPx, c.heightPx).toFloat() / minOf(c.widthPx, c.heightPx).toFloat()
                aspect >= 1.85f
            } else false
            if (looksLikeScreenshotPath || (!c.hasCameraExif && tallPhoneAspect && color.flatAreaFraction >= 0.45f)) {
                out.add(SmartBookmarkCategory.SCREENSHOT)
            }

            // 2. Meme / Document heuristic (non-camera + high flat regions & extreme bimodal contrast)
            val looksLikeMemePath = lowerName.contains("meme") || lowerName.contains("reddit") ||
                lowerName.contains("whatsapp") || lowerName.contains("telegram") || lowerName.contains("download")
            if (looksLikeMemePath || (!c.hasCameraExif && color.flatAreaFraction >= 0.50f && color.edgeBimodalScore >= 0.35f)) {
                out.add(SmartBookmarkCategory.MEME_OR_DOCUMENT)
            }

            // 3. Exact NOAA Golden Hour & Blue Hour when UTC timestamp + coordinates exist
            if (c.latitudeDeg != null && c.longitudeDeg != null && c.capturedEpochMs > 0L) {
                val solar = NoaaSolarCalculator.calculate(
                    utcInstant = Instant.ofEpochMilli(c.capturedEpochMs),
                    latitudeDeg = c.latitudeDeg,
                    longitudeDeg = c.longitudeDeg
                )
                when (solar.lightBand) {
                    LightBand.GOLDEN_HOUR -> out.add(SmartBookmarkCategory.GOLDEN_HOUR)
                    LightBand.BLUE_HOUR -> out.add(SmartBookmarkCategory.BLUE_HOUR)
                    LightBand.TWILIGHT_OR_NIGHT -> if (c.hasCameraExif) out.add(SmartBookmarkCategory.NIGHT)
                    LightBand.DAYLIGHT -> Unit
                }
            } else if (c.hasCameraExif) {
                // Visual OKLab Golden/Blue Hour fallback when GPS is stripped for privacy
                val warmScore = color.scoreFor(OklabColorTag.EMBER_ORANGE) + color.scoreFor(OklabColorTag.GOLD_YELLOW)
                val blueScore = color.scoreFor(OklabColorTag.BLUE)
                if (warmScore >= 0.42f && color.meanL in 0.28f..0.72f) {
                    out.add(SmartBookmarkCategory.GOLDEN_HOUR)
                }
                if (blueScore >= 0.45f && color.meanL in 0.16f..0.42f) {
                    out.add(SmartBookmarkCategory.BLUE_HOUR)
                }
            }

            // 4. Night capture (high ISO, long shutter, Night mode, or low-key OKLab luminance)
            val highIso = (c.iso ?: 0) >= 1200
            val longShutter = (c.exposureTimeNs ?: 0L) >= 66_000_000L // >= 1/15s
            val nightMode = c.captureModeTag?.contains("NIGHT", ignoreCase = true) == true
            if (nightMode || highIso || longShutter || (c.hasCameraExif && color.meanL < 0.22f)) {
                out.add(SmartBookmarkCategory.NIGHT)
            }

            // 5. Selfie & Portrait
            if (c.isFrontCamera || lowerName.contains("selfie")) {
                out.add(SmartBookmarkCategory.SELFIE)
                out.add(SmartBookmarkCategory.PORTRAIT)
            } else if (c.hasCameraExif && color.skinToneFraction >= 0.18f &&
                SmartBookmarkCategory.SCREENSHOT !in out
            ) {
                out.add(SmartBookmarkCategory.PORTRAIT)
            }

            // 6. Landscape / Nature (strong sky blue + foliage green, or V-GND/V-ND capture modes)
            val natureMode = c.captureModeTag?.uppercase(Locale.US) in setOf("V-GND", "V-ND", "FOCUS")
            val skyAndFoliage = (color.scoreFor(OklabColorTag.BLUE) >= 0.20f &&
                color.scoreFor(OklabColorTag.GREEN) >= 0.15f)
            if (natureMode || (c.hasCameraExif && skyAndFoliage)) {
                out.add(SmartBookmarkCategory.LANDSCAPE)
            }

            // 7. RAW / HDR & P1 Integrity Proof badges
            if (c.hasLinearHdr || c.hasRawDng || c.captureModeTag?.uppercase(Locale.US) in setOf("HDR", "PRO")) {
                out.add(SmartBookmarkCategory.HDR_RAW)
            }
            if (c.hasP1IntegrityProof) {
                out.add(SmartBookmarkCategory.VERIFIED_INTEGRITY)
            }

            return out
        }
    }
}
