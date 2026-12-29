package com.sniperoftdm.emberfrost.storage.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VaultCollectionsTrashAndDuplicatesTest {

    @Rule
    @JvmField
    val tmp = TemporaryFolder()

    @Test
    fun albumStoreAndTagStore_persistAtomicallyAndReorderCleanly() {
        val albumStore = VaultAlbumStore(File(tmp.root, "albums.json"))
        val a1 = albumStore.createAlbum("Alps Dawn", listOf("m1", "m2"))
        val a2 = albumStore.createAlbum("Night City", listOf("m3"))
        albumStore.addMediaToAlbum(a1.id, "m4")
        albumStore.reorderAlbums(listOf(a2.id, a1.id))

        val loaded = albumStore.load()
        assertEquals(2, loaded.albums.size)
        assertEquals(a2.id, loaded.albums[0].id)
        assertEquals(3, loaded.albums[1].mediaIds.size)

        val tagStore = ExifXmpTagStore(File(tmp.root, "tags.json"))
        tagStore.saveTags(
            MediaTagMetadata(
                mediaId = "m1",
                title = "  Dolomites Sunrise  ",
                locationName = "Seceda",
                keywords = listOf("alps", "golden", "alps")
            )
        )
        val saved = tagStore.getTags("m1")
        assertEquals("Dolomites Sunrise", saved.title)
        assertEquals(listOf("alps", "golden"), saved.keywords)
    }

    @Test
    fun trashStore_enforces10GbFifoStorageCapAnd30DayExpiry() {
        val capBytes = 500L * 1024L * 1024L // 500 MB test cap
        val trash = VaultTrashStore(File(tmp.root, "trash.json"), retentionDays = 30, maxStorageBytes = capBytes)
        val t0 = 1_700_000_000_000L

        trash.moveToTrash("clip1", "4K_1.mp4", "/p/1.mp4", 250L * 1024 * 1024, nowEpochMs = t0)
        trash.moveToTrash("clip2", "4K_2.mp4", "/p/2.mp4", 200L * 1024 * 1024, nowEpochMs = t0 + 1000)
        // Adding a 3rd 200 MB clip exceeds 500 MB cap -> FIFO evicts oldest ("clip1")!
        val report = trash.moveToTrash("clip3", "4K_3.mp4", "/p/3.mp4", 200L * 1024 * 1024, nowEpochMs = t0 + 2000)
        assertEquals(listOf("clip1"), report.fifoCapPurged.map { it.mediaId })
        assertTrue(report.remainingBytes <= capBytes)

        val restored = trash.restore("clip2")
        assertNotNull(restored)
        assertEquals("clip2", restored?.mediaId)

        // Advance 31 days -> clip3 expires automatically!
        val after31Days = trash.sweepExpiredAndOverQuota(nowEpochMs = t0 + 31L * 86_400_000L)
        assertEquals(listOf("clip3"), after31Days.expiredPurged.map { it.mediaId })
        assertEquals(0, trash.load().items.size)
    }

    @Test
    fun duplicateAndBestShotAnalyzer_clustersNearDuplicatesAndPicksSharpestFrame() {
        val w = 32
        val h = 32
        val gradA = IntArray(w * h) { idx ->
            val x = idx % w
            val v = (x * 8).coerceIn(0, 255)
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val gradB = IntArray(w * h) { idx ->
            val x = idx % w
            val v = (x * 8 + 3).coerceIn(0, 255)
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val inverted = IntArray(w * h) { idx ->
            val x = idx % w
            val v = (255 - x * 8).coerceIn(0, 255)
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }

        val hA = DuplicateAndBestShotAnalyzer.computeDHash64(gradA, w, h)
        val hB = DuplicateAndBestShotAnalyzer.computeDHash64(gradB, w, h)
        val hInv = DuplicateAndBestShotAnalyzer.computeDHash64(inverted, w, h)
        assertTrue(DuplicateAndBestShotAnalyzer.hammingDistance64(hA, hB) <= 2)
        assertTrue(DuplicateAndBestShotAnalyzer.hammingDistance64(hA, hInv) > 30)

        val prof = OklabColorProfile(meanL = 0.5f, meanChroma = 0.02f)
        val clusters = DuplicateAndBestShotAnalyzer.findDuplicateClusters(
            listOf(
                DuplicateCandidateInput("a", "A.jpg", hA, prof, sharpnessScore = 42f, sizeBytes = 4_000_000),
                DuplicateCandidateInput("b", "B.jpg", hB, prof, sharpnessScore = 88f, sizeBytes = 4_200_000),
                DuplicateCandidateInput("c", "C.jpg", hInv, prof, sharpnessScore = 70f, sizeBytes = 3_000_000)
            )
        )
        assertEquals(1, clusters.size)
        assertEquals("b", clusters[0].recommendedKeepId)
        assertEquals(4_000_000L, clusters[0].reclaimableBytes)

        val best = DuplicateAndBestShotAnalyzer.pickBestBurstShot(
            listOf(
                BurstFrameCandidate(0, "F0", laplacianSharpness = 120f, gyroBlurPx = 3.0f),
                BurstFrameCandidate(1, "F1", laplacianSharpness = 110f, gyroBlurPx = 0.1f),
                BurstFrameCandidate(2, "F2", laplacianSharpness = 60f, gyroBlurPx = 0.0f)
            )
        )
        assertEquals(1, best.winnerIndex)
    }
}
