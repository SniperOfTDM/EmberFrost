package com.sniperoftdm.emberfrost.storage.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

class OfflineVaultIndexerTest {

    @Rule
    @JvmField
    val tmpFolder = TemporaryFolder()

    /** Generates a subtly textured natural camera-like thumbnail (non-flat) around a base RGB color. */
    private fun naturalThumbnail(r: Int, g: Int, b: Int, w: Int = 32, h: Int = 32): IntArray =
        IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val delta = (((x * 7 + y * 13) % 21) - 10)
            val rr = (r + delta).coerceIn(0, 255)
            val gg = (g + delta).coerceIn(0, 255)
            val bb = (b + delta).coerceIn(0, 255)
            (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
        }

    private fun solidThumbnail(argb: Int, w: Int = 32, h: Int = 32): IntArray =
        IntArray(w * h) { argb }

    private fun landscapeSkyForestThumbnail(w: Int = 32, h: Int = 32): IntArray =
        IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val delta = (((x * 5 + y * 11) % 19) - 9)
            if (y < h / 2) {
                val rr = (56 + delta).coerceIn(0, 255)
                val gg = (130 + delta).coerceIn(0, 255)
                val bb = (242 + delta).coerceIn(0, 255)
                (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
            } else {
                val rr = (24 + delta).coerceIn(0, 255)
                val gg = (135 + delta).coerceIn(0, 255)
                val bb = (60 + delta).coerceIn(0, 255)
                (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
            }
        }

    @Test
    fun oklabColorAnalyzer_ranksVividBlueAboveMixedBlueAndEmber() {
        val pureBlue = OklabColorAnalyzer.analyzeArgbPixels(naturalThumbnail(29, 78, 216), 32, 32)
        val skyForest = OklabColorAnalyzer.analyzeArgbPixels(landscapeSkyForestThumbnail(), 32, 32)
        val pureEmber = OklabColorAnalyzer.analyzeArgbPixels(naturalThumbnail(232, 106, 51), 32, 32)
        val pureGreen = OklabColorAnalyzer.analyzeArgbPixels(naturalThumbnail(22, 163, 74), 32, 32)
        val mono = OklabColorAnalyzer.analyzeArgbPixels(solidThumbnail(0xFF777777.toInt()), 32, 32)

        assertTrue("Pure blue must dominate BLUE bucket", pureBlue.scoreFor(OklabColorTag.BLUE) > 0.85f)
        assertTrue(
            "Pure blue must outrank half-blue",
            pureBlue.scoreFor(OklabColorTag.BLUE) > skyForest.scoreFor(OklabColorTag.BLUE)
        )
        assertTrue("Landscape must detect upper sky blue", skyForest.topSkyBlueFraction > 0.80f)
        assertTrue("Landscape must detect lower foliage nature", skyForest.bottomNatureFraction > 0.60f)
        assertTrue("Ember must dominate EMBER_ORANGE", pureEmber.scoreFor(OklabColorTag.EMBER_ORANGE) > 0.80f)
        assertTrue("Ember should have near-zero blue", pureEmber.scoreFor(OklabColorTag.BLUE) < 0.05f)
        assertTrue("Green must dominate GREEN", pureGreen.scoreFor(OklabColorTag.GREEN) > 0.80f)
        assertTrue("Gray must dominate MONOCHROME", mono.scoreFor(OklabColorTag.MONOCHROME) > 0.95f)
    }

    @Test
    fun offlineVaultIndexer_blocksMiuiScreenshotsFromBlueHourAndDetectsSelfieLandscapeAndGoldenHour() = runBlocking {
        val indexFile = File(tmpFolder.root, "vault_index.json")
        val indexer = OfflineVaultIndexer(indexFile)

        val dayPlan = com.sniperoftdm.emberfrost.field.SolarDayPlanner.computeDailyPlan(
            dateUtc = LocalDate.of(2026, 6, 21),
            latitudeDeg = 41.0082,
            longitudeDeg = 28.9784,
            stepMinutes = 1
        )
        val dayStart = LocalDate.of(2026, 6, 21).atStartOfDay().toInstant(ZoneOffset.UTC)
        val goldenEpochMs = dayStart.plusSeconds((dayPlan.eveningGoldenWindow!!.startMinuteUtc + 5) * 60L).toEpochMilli()
        val blueHourEpochMs = dayStart.plusSeconds((dayPlan.eveningBlueWindow!!.startMinuteUtc + 2) * 60L).toEpochMilli()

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
                thumbnailArgb = naturalThumbnail(30, 64, 175),
                thumbnailWidth = 32,
                thumbnailHeight = 32
            ),
            IndexableMediaCandidate(
                id = "alpine_landscape",
                source = VaultMediaSource.SYSTEM_GALLERY,
                displayName = "IMG_alpine.jpg",
                uriOrPath = "content://media/2",
                relativePathHint = "DCIM/Camera",
                capturedEpochMs = goldenEpochMs,
                widthPx = 4000,
                heightPx = 3000,
                iso = 100,
                hasCameraExif = true,
                latitudeDeg = 41.0082,
                longitudeDeg = 28.9784,
                thumbnailArgb = landscapeSkyForestThumbnail(),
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
                thumbnailArgb = naturalThumbnail(232, 106, 51),
                thumbnailWidth = 32,
                thumbnailHeight = 32
            ),
            IndexableMediaCandidate(
                id = "miui_blue_screenshot",
                source = VaultMediaSource.SYSTEM_GALLERY,
                displayName = "Screenshot_20261229_game.png",
                uriOrPath = "content://media/4",
                relativePathHint = "DCIM/Screenshots/",
                capturedEpochMs = blueHourEpochMs,
                widthPx = 1220,
                heightPx = 2712,
                hasCameraExif = false,
                thumbnailArgb = solidThumbnail(0xFF1E3A8A.toInt()),
                thumbnailWidth = 32,
                thumbnailHeight = 32
            ),
            IndexableMediaCandidate(
                id = "face_selfie",
                source = VaultMediaSource.SYSTEM_GALLERY,
                displayName = "IMG_20261229_1430.jpg",
                uriOrPath = "content://media/5",
                relativePathHint = "DCIM/Camera/",
                capturedEpochMs = blueHourEpochMs,
                widthPx = 3000,
                heightPx = 4000,
                iso = 1600,
                hasCameraExif = true,
                detectedFaceCount = 1,
                maxFaceEyeRatio = 0.16f,
                thumbnailArgb = naturalThumbnail(42, 36, 34),
                thumbnailWidth = 32,
                thumbnailHeight = 32
            ),
            IndexableMediaCandidate(
                id = "winter_indoor_dinner",
                source = VaultMediaSource.SYSTEM_GALLERY,
                displayName = "IMG_20261212_205552.jpg",
                uriOrPath = "content://media/6",
                relativePathHint = "DCIM/Camera/",
                capturedEpochMs = LocalDate.of(2026, 12, 12).atTime(17, 55).toInstant(ZoneOffset.UTC).toEpochMilli(),
                widthPx = 4000,
                heightPx = 3000,
                iso = 1200,
                hasCameraExif = true,
                thumbnailArgb = naturalThumbnail(210, 145, 78),
                thumbnailWidth = 32,
                thumbnailHeight = 32
            )
        )

        val db = indexer.indexCandidates(
            candidates = candidates,
            fallbackLatitudeDeg = 41.0082,
            fallbackLongitudeDeg = 28.9784
        )

        assertEquals(6, db.entries.size)
        assertTrue(SmartBookmarkCategory.BLUE_HOUR in db.entries["ocean_blue"]!!.bookmarks)
        assertTrue(SmartBookmarkCategory.VERIFIED_INTEGRITY in db.entries["ocean_blue"]!!.bookmarks)
        assertTrue(SmartBookmarkCategory.LANDSCAPE in db.entries["alpine_landscape"]!!.bookmarks)
        assertTrue(SmartBookmarkCategory.GOLDEN_HOUR in db.entries["ember_sunset"]!!.bookmarks)

        // Critical regression check: December 20:55 local indoor tungsten photo is NEVER Golden Hour!
        val dinnerMarks = db.entries["winter_indoor_dinner"]!!.bookmarks
        assertFalse(SmartBookmarkCategory.GOLDEN_HOUR in dinnerMarks)
        assertFalse(SmartBookmarkCategory.LANDSCAPE in dinnerMarks)

        // Critical regression check: MIUI DCIM/Screenshots blue game screen is ONLY Screenshot, NEVER Blue Hour!
        val ssMarks = db.entries["miui_blue_screenshot"]!!.bookmarks
        assertTrue(SmartBookmarkCategory.SCREENSHOT in ssMarks)
        assertFalse(SmartBookmarkCategory.BLUE_HOUR in ssMarks)
        assertFalse(SmartBookmarkCategory.GOLDEN_HOUR in ssMarks)
        assertFalse(SmartBookmarkCategory.LANDSCAPE in ssMarks)

        // Close-up face detected via FaceDetector triggers SELFIE + PORTRAIT + NIGHT (ISO 1600)
        val selfieMarks = db.entries["face_selfie"]!!.bookmarks
        assertTrue(SmartBookmarkCategory.SELFIE in selfieMarks)
        assertTrue(SmartBookmarkCategory.PORTRAIT in selfieMarks)
        assertTrue(SmartBookmarkCategory.NIGHT in selfieMarks)

        // Searching "Blue" ranks vivid cobalt shots first and excludes warm sunset & neutral selfie
        val blueHits = VaultSearchEngine.search(db.entries.values, "Blue")
        assertEquals("ocean_blue", blueHits.first().entry.id)
        assertFalse(blueHits.any { it.entry.id == "ember_sunset" })
        assertFalse(blueHits.any { it.entry.id == "face_selfie" })

        val reloaded = OfflineVaultIndexer(indexFile).loadDatabase()
        assertEquals(6, reloaded.entries.size)
    }
}
