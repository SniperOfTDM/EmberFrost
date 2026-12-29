package com.sniperoftdm.emberfrost.storage.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

class OfflineVaultIndexerTest {

    @Rule
    @JvmField
    val tmpFolder = TemporaryFolder()

    private fun solidThumbnail(argb: Int, w: Int = 32, h: Int = 32): IntArray =
        IntArray(w * h) { argb }

    private fun splitThumbnail(topArgb: Int, bottomArgb: Int, w: Int = 32, h: Int = 32): IntArray =
        IntArray(w * h) { idx -> if (idx < (w * h) / 2) topArgb else bottomArgb }

    @Test
    fun oklabColorAnalyzer_ranksVividBlueAboveMixedBlueAndEmber() {
        val pureBlue = OklabColorAnalyzer.analyzeArgbPixels(solidThumbnail(0xFF1D4ED8.toInt()), 32, 32)
        val halfBlue = OklabColorAnalyzer.analyzeArgbPixels(
            splitThumbnail(0xFF2563EB.toInt(), 0xFF6B7280.toInt()), 32, 32
        )
        val pureEmber = OklabColorAnalyzer.analyzeArgbPixels(solidThumbnail(0xFFE86A33.toInt()), 32, 32)
        val pureGreen = OklabColorAnalyzer.analyzeArgbPixels(solidThumbnail(0xFF16A34A.toInt()), 32, 32)
        val mono = OklabColorAnalyzer.analyzeArgbPixels(solidThumbnail(0xFF777777.toInt()), 32, 32)

        assertTrue("Pure blue must dominate BLUE bucket", pureBlue.scoreFor(OklabColorTag.BLUE) > 0.85f)
        assertTrue(
            "Pure blue must outrank half-blue",
            pureBlue.scoreFor(OklabColorTag.BLUE) > halfBlue.scoreFor(OklabColorTag.BLUE)
        )
        assertTrue("Ember must dominate EMBER_ORANGE", pureEmber.scoreFor(OklabColorTag.EMBER_ORANGE) > 0.80f)
        assertTrue("Ember should have near-zero blue", pureEmber.scoreFor(OklabColorTag.BLUE) < 0.05f)
        assertTrue("Green must dominate GREEN", pureGreen.scoreFor(OklabColorTag.GREEN) > 0.80f)
        assertTrue("Gray must dominate MONOCHROME", mono.scoreFor(OklabColorTag.MONOCHROME) > 0.95f)
    }

    @Test
    fun offlineVaultIndexer_autoBookmarksNoaaGoldenHourBlueHourNightSelfieScreenshotAndSearchesBlueFirst() = runBlocking {
        val indexFile = File(tmpFolder.root, "vault_index.json")
        val indexer = OfflineVaultIndexer(indexFile)

        // Derive astronomically exact NOAA Golden Hour & Blue Hour instants for Istanbul
        val dayPlan = com.sniperoftdm.emberfrost.field.SolarDayPlanner.computeDailyPlan(
            dateUtc = java.time.LocalDate.of(2026, 6, 21),
            latitudeDeg = 41.0082,
            longitudeDeg = 28.9784,
            stepMinutes = 1
        )
        val dayStart = java.time.LocalDate.of(2026, 6, 21).atStartOfDay().toInstant(java.time.ZoneOffset.UTC)
        val goldenMin = dayPlan.eveningGoldenWindow!!.startMinuteUtc + 5
        val blueMin = dayPlan.eveningBlueWindow!!.startMinuteUtc + 2
        val goldenEpochMs = dayStart.plusSeconds(goldenMin * 60L).toEpochMilli()
        val blueHourEpochMs = dayStart.plusSeconds(blueMin * 60L).toEpochMilli()

        val candidates = listOf(
            IndexableMediaCandidate(
                id = "ocean_blue",
                source = VaultMediaSource.SCENE_PACKET,
                displayName = "EF_ocean_blue.jpg",
                uriOrPath = "/scenes/ocean_blue",
                capturedEpochMs = blueHourEpochMs,
                widthPx = 4000,
                heightPx = 3000,
                captureModeTag = "V-GND",
                iso = 200,
                exposureTimeNs = 20_000_000L,
                hasP1IntegrityProof = true,
                hasLinearHdr = true,
                latitudeDeg = 41.0082,
                longitudeDeg = 28.9784,
                thumbnailArgb = solidThumbnail(0xFF1E40AF.toInt()),
                thumbnailWidth = 32,
                thumbnailHeight = 32
            ),
            IndexableMediaCandidate(
                id = "sky_partial_blue",
                source = VaultMediaSource.SYSTEM_GALLERY,
                displayName = "IMG_sky_forest.jpg",
                uriOrPath = "content://media/2",
                capturedEpochMs = goldenEpochMs,
                widthPx = 4000,
                heightPx = 3000,
                iso = 100,
                latitudeDeg = 41.0082,
                longitudeDeg = 28.9784,
                thumbnailArgb = splitThumbnail(0xFF3B82F6.toInt(), 0xFF15803D.toInt()),
                thumbnailWidth = 32,
                thumbnailHeight = 32
            ),
            IndexableMediaCandidate(
                id = "ember_sunset",
                source = VaultMediaSource.SCENE_PACKET,
                displayName = "EF_ember_sunset.jpg",
                uriOrPath = "/scenes/ember_sunset",
                capturedEpochMs = goldenEpochMs,
                widthPx = 4000,
                heightPx = 3000,
                captureModeTag = "HDR",
                iso = 100,
                hasLinearHdr = true,
                latitudeDeg = 41.0082,
                longitudeDeg = 28.9784,
                thumbnailArgb = solidThumbnail(0xFFE86A33.toInt()),
                thumbnailWidth = 32,
                thumbnailHeight = 32
            ),
            IndexableMediaCandidate(
                id = "phone_screenshot",
                source = VaultMediaSource.SYSTEM_GALLERY,
                displayName = "Screenshot_20261229.png",
                uriOrPath = "content://media/4",
                relativePathHint = "Pictures/Screenshots",
                capturedEpochMs = goldenEpochMs,
                widthPx = 1080,
                heightPx = 2400,
                hasCameraExif = false,
                thumbnailArgb = solidThumbnail(0xFFFFFFFF.toInt()),
                thumbnailWidth = 32,
                thumbnailHeight = 32
            ),
            IndexableMediaCandidate(
                id = "front_selfie",
                source = VaultMediaSource.SYSTEM_GALLERY,
                displayName = "IMG_selfie_night.jpg",
                uriOrPath = "content://media/5",
                capturedEpochMs = blueHourEpochMs,
                widthPx = 3000,
                heightPx = 4000,
                iso = 3200,
                isFrontCamera = true,
                thumbnailArgb = solidThumbnail(0xFF262322.toInt()),
                thumbnailWidth = 32,
                thumbnailHeight = 32
            )
        )

        val db = indexer.indexCandidates(
            candidates = candidates,
            enricher = SemanticVaultEnricher { cand, _ ->
                if (cand.id == "phone_screenshot") {
                    SemanticEnrichmentOutput(
                        extraBookmarks = setOf(SmartBookmarkCategory.MEME_OR_DOCUMENT),
                        semanticTags = setOf("meme", "chat")
                    )
                } else SemanticEnrichmentOutput()
            }
        )

        assertEquals(5, db.entries.size)
        assertTrue(SmartBookmarkCategory.BLUE_HOUR in db.entries["ocean_blue"]!!.bookmarks)
        assertTrue(SmartBookmarkCategory.VERIFIED_INTEGRITY in db.entries["ocean_blue"]!!.bookmarks)
        assertTrue(SmartBookmarkCategory.GOLDEN_HOUR in db.entries["ember_sunset"]!!.bookmarks)
        assertTrue(SmartBookmarkCategory.SCREENSHOT in db.entries["phone_screenshot"]!!.bookmarks)
        assertTrue(SmartBookmarkCategory.MEME_OR_DOCUMENT in db.entries["phone_screenshot"]!!.bookmarks)
        assertTrue(SmartBookmarkCategory.SELFIE in db.entries["front_selfie"]!!.bookmarks)
        assertTrue(SmartBookmarkCategory.NIGHT in db.entries["front_selfie"]!!.bookmarks)

        // Searching "Blue" ranks pure cobalt ocean #1, sky+forest #2, and excludes ember sunset
        val blueHits = VaultSearchEngine.search(db.entries.values, "Blue")
        assertEquals(2, blueHits.size)
        assertEquals("ocean_blue", blueHits[0].entry.id)
        assertEquals("sky_partial_blue", blueHits[1].entry.id)

        // Multi-term query "Golden Hour" returns golden hour shots
        val goldenHits = VaultSearchEngine.search(db.entries.values, "Golden Hour")
        assertTrue(goldenHits.any { it.entry.id == "ember_sunset" })
        assertFalse(goldenHits.any { it.entry.id == "ocean_blue" })

        // Searching "meme" finds the LLM-tagged meme entry
        val memeHits = VaultSearchEngine.search(db.entries.values, "meme")
        assertEquals(1, memeHits.size)
        assertEquals("phone_screenshot", memeHits[0].entry.id)

        // Verify suggestions & atomic reload from disk
        val suggestions = VaultSearchEngine.buildSuggestions(db.entries.values)
        assertTrue(suggestions.any { it.query == "Blue" })
        val reloaded = OfflineVaultIndexer(indexFile).loadDatabase()
        assertEquals(5, reloaded.entries.size)
    }
}
