package com.sniperoftdm.emberfrost.storage.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class VideoClipVaultStoreTest {

    @Test
    fun registerFilterAndBatchDelete_cleansUpMasterAndPairedProxyAtomically() {
        val dir = createTempDirectory("ef_video_vault_test").toFile()
        try {
            val store = VideoClipVaultStore(dir)
            val m1 = File(dir, "clip_hevc_hdr.mp4").apply { writeBytes(ByteArray(4096)) }
            val p1 = File(dir, "clip_hevc_hdr_proxy.mp4").apply { writeBytes(ByteArray(1024)) }
            val m2 = File(dir, "clip_h264_sdr.mp4").apply { writeBytes(ByteArray(2048)) }

            store.registerClip(
                VideoClipSidecarRecord(
                    clipId = "c1",
                    displayName = "Ember_Sunset_4K60.mp4",
                    filePath = m1.absolutePath,
                    proxyFilePath = p1.absolutePath,
                    codecLabel = "HEVC",
                    widthPx = 3840,
                    heightPx = 2160,
                    fps = 60,
                    bitrateBps = 95_000_000,
                    hdrModeLabel = "HLG10 10-bit",
                    isHdr10Bit = true,
                    startTimecode = "10:00:00:00",
                    durationMs = 15_000L,
                    fileSizeBytes = 4096L,
                    markers = listOf(VideoClipMarkerSidecar(4200L, "10:00:04:12", "Golden Flare"))
                )
            )
            store.registerClip(
                VideoClipSidecarRecord(
                    clipId = "c2",
                    displayName = "Street_1080p24.mp4",
                    filePath = m2.absolutePath,
                    codecLabel = "H.264",
                    widthPx = 1920,
                    heightPx = 1080,
                    fps = 24,
                    bitrateBps = 18_000_000,
                    isHdr10Bit = false,
                    durationMs = 8_000L,
                    fileSizeBytes = 2048L
                )
            )

            // Filter by codec & HDR
            val hdrOnly = store.listClips(VideoClipFilter(hdrOnly = true))
            assertEquals(1, hdrOnly.size)
            assertEquals("c1", hdrOnly[0].clipId)
            assertNotNull(hdrOnly[0].playbackToneMapNotice)
            assertEquals("4K", hdrOnly[0].resolutionBadge)

            val h264Clips = store.listClips(VideoClipFilter(codecLabel = "H.264"))
            assertEquals(1, h264Clips.size)
            assertNull(h264Clips[0].playbackToneMapNotice)

            // Batch delete c1 -> deletes BOTH master AND paired 1080p proxy cleanly
            val report = store.batchDeleteClips(setOf("c1"))
            assertEquals(1, report.deletedClipCount)
            assertEquals(1, report.deletedProxyCount)
            assertEquals(5120L, report.freedBytes)
            assertFalse(m1.exists())
            assertFalse(p1.exists())
            assertTrue(m2.exists())
            assertEquals(1, store.listClips().size)
        } finally {
            dir.deleteRecursively()
        }
    }
}
