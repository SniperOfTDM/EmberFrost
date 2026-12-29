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
import java.time.ZoneId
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
    val detectedFaceCount: Int = 0,
    val maxFaceEyeRatio: Float = 0.0f,
    val cameraModel: String? = null,
    val focalLengthMm: Float? = null,
    val localCaptureHour: Int? = null,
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

fun interface SemanticVaultEnricher {
    suspend fun enrich(candidate: IndexableMediaCandidate, colorProfile: OklabColorProfile): SemanticEnrichmentOutput
}

/**
 * 100% Offline Smart Library Indexer & Auto-Bookmarker (Schema v2).
 *
 * Combines real EXIF metadata, built-in offline FaceDetector counts/ratios, exact Bjorn Ottosson
 * OKLab spatial sky/terrain color analysis, and analytical NOAA solar ephemeris while strictly
 * excluding screenshots/downloads/memes (including MIUI DCIM/Screenshots) from camera-only tags.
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
        nowEpochMs: Long = System.currentTimeMillis(),
        fallbackLatitudeDeg: Double? = null,
        fallbackLongitudeDeg: Double? = null
    ): VaultIndexDatabase {
        val existing = loadDatabase()
        val schemaUpgraded = existing.schemaVersion < VaultIndexDatabase.CURRENT_SCHEMA_VERSION
        val effectiveForce = forceReindex || schemaUpgraded

        val mutableEntries = if (schemaUpgraded) {
            LinkedHashMap()
        } else {
            existing.entries.toMutableMap()
        }
        val favoriteIds = existing.entries.values
            .filter { SmartBookmarkCategory.FAVORITE in it.bookmarks }
            .map { it.id }
            .toSet()

        val toProcess = if (effectiveForce) {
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
            currentLabel = "Scanning EXIF, faces & OKLab palette..."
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

            val bookmarks = classifyHeuristicBookmarks(
                c = candidate,
                color = colorProfile,
                fallbackLatitudeDeg = fallbackLatitudeDeg,
                fallbackLongitudeDeg = fallbackLongitudeDeg
            ).toMutableSet()
            if (candidate.id in favoriteIds) {
                bookmarks.add(SmartBookmarkCategory.FAVORITE)
            }

            val tags = mutableSetOf<String>()
            candidate.captureModeTag?.takeIf { it.isNotBlank() }?.let { tags.add(it.lowercase(Locale.US)) }
            candidate.cameraModel?.takeIf { it.isNotBlank() }?.let { tags.add(it.lowercase(Locale.US)) }
            colorProfile.dominantColors.forEach { tags.add(it.displayName.lowercase(Locale.US)) }
            if (candidate.detectedFaceCount > 0) tags.add("face")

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
                detectedFaceCount = candidate.detectedFaceCount,
                maxFaceEyeRatio = candidate.maxFaceEyeRatio,
                cameraModel = candidate.cameraModel,
                focalLengthMm = candidate.focalLengthMm,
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
            schemaVersion = VaultIndexDatabase.CURRENT_SCHEMA_VERSION,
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
        private val SCREENSHOT_PATH_HINTS = listOf("screenshot", "screen_shot", "screenrecord", "screen_capture")
        private val SOCIAL_OR_DOC_HINTS = listOf("meme", "reddit", "whatsapp", "telegram", "download", "discord", "pinterest", "snapchat", "wa0")

        /**
         * High-precision zero-LLM offline bookmark classification combining real EXIF,
         * built-in FaceDetector counts/ratios, spatial OKLab sky/terrain signatures,
         * and analytical NOAA solar ephemeris.
         */
        fun classifyHeuristicBookmarks(
            c: IndexableMediaCandidate,
            color: OklabColorProfile,
            fallbackLatitudeDeg: Double? = null,
            fallbackLongitudeDeg: Double? = null
        ): Set<SmartBookmarkCategory> {
            val out = mutableSetOf<SmartBookmarkCategory>()
            val lowerName = (c.displayName + " " + c.relativePathHint).lowercase(Locale.US)

            // 1. Screenshot detection FIRST (catches MIUI DCIM/Screenshots before camera checks!)
            val isScreenshotByPath = SCREENSHOT_PATH_HINTS.any { lowerName.contains(it) }
            val tallPhoneAspect = if (c.widthPx > 0 && c.heightPx > 0) {
                val aspect = maxOf(c.widthPx, c.heightPx).toFloat() / minOf(c.widthPx, c.heightPx).toFloat()
                aspect >= 1.85f
            } else false
            val isScreenshot = isScreenshotByPath ||
                (!c.hasCameraExif && tallPhoneAspect && color.flatAreaFraction >= 0.42f)
            if (isScreenshot) {
                out.add(SmartBookmarkCategory.SCREENSHOT)
            }

            // 2. Meme / Document / Social media images
            val isSocialOrMemePath = SOCIAL_OR_DOC_HINTS.any { lowerName.contains(it) }
            if (isSocialOrMemePath || (!c.hasCameraExif && !isScreenshot && color.flatAreaFraction >= 0.48f && color.edgeBimodalScore >= 0.30f)) {
                out.add(SmartBookmarkCategory.MEME_OR_DOCUMENT)
            }

            // 3. RAW / HDR & P1 Integrity Proof badges
            if (c.hasLinearHdr || c.hasRawDng || c.captureModeTag?.uppercase(Locale.US) in setOf("HDR", "PRO")) {
                out.add(SmartBookmarkCategory.HDR_RAW)
            }
            if (c.hasP1IntegrityProof) {
                out.add(SmartBookmarkCategory.VERIFIED_INTEGRITY)
            }

            // Strict Gate: Screenshots, social downloads & graphics without camera EXIF NEVER get
            // photographic nature/time-of-day tags (stops Fortnite/UI screenshots becoming "Blue Hour"!)
            val isAuthenticCameraPhoto = c.hasCameraExif && !isScreenshot && !isSocialOrMemePath
            if (!isAuthenticCameraPhoto) {
                // Still allow explicit Selfie detection on WhatsApp/shared selfies when FaceDetector sees a close-up face!
                if (!isScreenshot && c.detectedFaceCount in 1..2 && c.maxFaceEyeRatio >= 0.14f) {
                    out.add(SmartBookmarkCategory.SELFIE)
                    out.add(SmartBookmarkCategory.PORTRAIT)
                }
                return out
            }

            // 4. Selfie & Portrait (EXIF front lens OR built-in FaceDetector close-up face ratio)
            val closeUpFace = c.detectedFaceCount in 1..3 && c.maxFaceEyeRatio >= 0.115f
            val frontFocalHint = c.focalLengthMm != null && c.focalLengthMm <= 3.85f && c.detectedFaceCount >= 1
            if (c.isFrontCamera || lowerName.contains("selfie") || closeUpFace || frontFocalHint) {
                out.add(SmartBookmarkCategory.SELFIE)
                out.add(SmartBookmarkCategory.PORTRAIT)
            } else if (c.detectedFaceCount >= 1 || (color.skinToneFraction >= 0.22f && color.flatAreaFraction < 0.32f)) {
                out.add(SmartBookmarkCategory.PORTRAIT)
            }

            // 5. Golden Hour & Blue Hour — Seasonal NOAA Solar Elevation (photo GPS or offline device GPS fallback!)
            val isLikelyOutdoor = color.flatAreaFraction < 0.36f
            val effLat = c.latitudeDeg ?: fallbackLatitudeDeg
            val effLon = c.longitudeDeg ?: fallbackLongitudeDeg
            val hasWarmSky = color.topSkyWarmFraction >= 0.20f
            val hasBlueSky = color.topSkyBlueFraction >= 0.22f
            val notIndoorTungsten = (c.iso == null || c.iso <= 640 || color.topSkyWarmFraction >= 0.35f)

            if (effLat != null && effLon != null && c.capturedEpochMs > 0L) {
                val solar = NoaaSolarCalculator.calculate(
                    utcInstant = Instant.ofEpochMilli(c.capturedEpochMs),
                    latitudeDeg = effLat,
                    longitudeDeg = effLon
                )
                val hasDirectGps = c.latitudeDeg != null && c.longitudeDeg != null
                when (solar.lightBand) {
                    LightBand.GOLDEN_HOUR -> {
                        val outdoorGoldenOk = isLikelyOutdoor && notIndoorTungsten &&
                            (hasWarmSky || (hasDirectGps && color.meanL > 0.24f && c.detectedFaceCount == 0 && color.skinToneFraction < 0.22f))
                        if (outdoorGoldenOk) {
                            out.add(SmartBookmarkCategory.GOLDEN_HOUR)
                        }
                    }
                    LightBand.BLUE_HOUR -> {
                        val outdoorBlueOk = isLikelyOutdoor && (hasBlueSky || (hasDirectGps && color.meanL in 0.14f..0.52f))
                        if (outdoorBlueOk) {
                            out.add(SmartBookmarkCategory.BLUE_HOUR)
                        }
                    }
                    LightBand.TWILIGHT_OR_NIGHT -> {
                        // Only tag NIGHT if the frame is genuinely low-light or high-ISO (avoid tagging bright indoor rooms)
                        if (color.meanL < 0.26f || (c.iso ?: 0) >= 800) {
                            out.add(SmartBookmarkCategory.NIGHT)
                        }
                    }
                    LightBand.DAYLIGHT -> Unit
                }
            } else if (isLikelyOutdoor && notIndoorTungsten) {
                val localHour = c.localCaptureHour ?: if (c.capturedEpochMs > 0L) {
                    Instant.ofEpochMilli(c.capturedEpochMs).atZone(ZoneId.systemDefault()).hour
                } else null

                val inGoldenClock = localHour == null || localHour in 5..8 || localHour in 16..18
                val inBlueClock = localHour == null || localHour in 4..7 || localHour in 17..20

                if (inGoldenClock && color.topSkyWarmFraction >= 0.28f && color.meanL in 0.25f..0.78f && c.detectedFaceCount == 0 && color.skinToneFraction < 0.20f) {
                    out.add(SmartBookmarkCategory.GOLDEN_HOUR)
                }
                if (inBlueClock && color.topSkyBlueFraction >= 0.32f && color.meanL in 0.14f..0.46f && c.detectedFaceCount == 0) {
                    out.add(SmartBookmarkCategory.BLUE_HOUR)
                }
            }

            // 6. Night capture (high ISO, slow shutter >= 1/15s, Night mode, or genuinely dark scene)
            val highIso = (c.iso ?: 0) >= 1400
            val longShutter = (c.exposureTimeNs ?: 0L) >= 66_000_000L
            val nightMode = c.captureModeTag?.contains("NIGHT", ignoreCase = true) == true
            if (nightMode || highIso || longShutter || color.meanL < 0.20f) {
                out.add(SmartBookmarkCategory.NIGHT)
            }

            // 7. Landscape (NO faces, low skin fraction, NOT an RGB monitor screen, real upper sky + lower nature/terrain)
            val natureMode = c.captureModeTag?.uppercase(Locale.US) in setOf("V-GND", "V-ND", "FOCUS")
            val neonMonitorGlare = (color.scoreFor(OklabColorTag.PURPLE) + color.scoreFor(OklabColorTag.PINK_MAGENTA)) >= 0.20f ||
                color.scoreFor(OklabColorTag.BLUE) >= 0.72f
            val hasUpperSky = color.topSkyBlueFraction >= 0.22f || color.topSkyWarmFraction >= 0.24f
            val hasLowerTerrain = color.bottomNatureFraction >= 0.16f
            val outdoorExposure = c.iso == null || c.iso <= 800
            if (natureMode || (c.detectedFaceCount == 0 && color.skinToneFraction < 0.14f && isLikelyOutdoor && !neonMonitorGlare && hasUpperSky && hasLowerTerrain && outdoorExposure)) {
                out.add(SmartBookmarkCategory.LANDSCAPE)
            }

            return out
        }
    }
}
