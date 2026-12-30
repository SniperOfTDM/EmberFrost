package com.sniperoftdm.emberfrost.storage.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Stage4VaultHonestyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun emptyTrash_physicallyDeletesTrashedFilesAndPairedProxiesFromDisk() {
        val dir = tempFolder.newFolder("trash_disk_test")
        val photoFile = File(dir, "shot_001.jpg").apply { writeBytes(ByteArray(2048) { 0x42 }) }
        val proxyFile = File(dir, "clip_001_proxy.mp4").apply { writeBytes(ByteArray(1024) { 0x24 }) }
        assertTrue(photoFile.exists())
        assertTrue(proxyFile.exists())

        val trashStore = VaultTrashStore(File(dir, "vault_trash.json"))
        trashStore.moveToTrash(
            mediaId = "m1",
            displayName = photoFile.name,
            originalPathOrUri = photoFile.absolutePath,
            sizeBytes = photoFile.length(),
            proxyPath = proxyFile.absolutePath
        )

        val removed = trashStore.emptyTrash()
        assertEquals(1, removed.size)
        assertFalse("emptyTrash() must physically delete original file from disk", photoFile.exists())
        assertFalse("emptyTrash() must physically delete paired proxy file from disk", proxyFile.exists())
        assertTrue(trashStore.load().items.isEmpty())
    }

    @Test
    fun realPixelDHash_clustersNearIdenticalImagesAndSeparatesDistantImages() {
        val w = 32
        val h = 32

        fun makeGradientImage(offset: Int): IntArray = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val v = ((x * 6 + y * 2 + offset).coerceIn(0, 255))
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }

        // Inverted gradient + checkerboard -> visually far image
        val farPixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val v = if ((x / 4 + y / 4) % 2 == 0) 240 - x * 6 else 20 + x * 4
            val c = v.coerceIn(0, 255)
            (0xFF shl 24) or (c shl 16) or (c shl 8) or c
        }

        val hA = DuplicateAndBestShotAnalyzer.computeDHash64(makeGradientImage(0), w, h)
        val hB = DuplicateAndBestShotAnalyzer.computeDHash64(makeGradientImage(3), w, h)
        val hFar = DuplicateAndBestShotAnalyzer.computeDHash64(farPixels, w, h)

        val hamClose = DuplicateAndBestShotAnalyzer.hammingDistance64(hA, hB)
        val hamFar = DuplicateAndBestShotAnalyzer.hammingDistance64(hA, hFar)
        assertTrue("Near-identical images should have small Hamming distance ($hamClose)", hamClose <= 4)
        assertTrue("Distant images should have large Hamming distance ($hamFar)", hamFar > 12)

        val neutralProfile = OklabColorProfile(
            dominantColors = listOf(OklabColorTag.entries.first()),
            dominantSwatchesRgb = listOf(0xFF808080.toInt()),
            meanL = 0.5f,
            meanChroma = 0.02f,
            flatAreaFraction = 0.2f
        )
        val clusters = DuplicateAndBestShotAnalyzer.findDuplicateClusters(
            listOf(
                DuplicateCandidateInput("a", "a.jpg", hA, neutralProfile, 85f, 120_000L),
                DuplicateCandidateInput("b", "b.jpg", hB, neutralProfile, 70f, 118_000L),
                DuplicateCandidateInput("far", "far.jpg", hFar, neutralProfile, 90f, 140_000L)
            )
        )
        assertEquals(1, clusters.size)
        assertEquals(setOf("a", "b"), clusters.first().items.map { it.mediaId }.toSet())
        assertEquals("a", clusters.first().recommendedKeepId)
    }
}
