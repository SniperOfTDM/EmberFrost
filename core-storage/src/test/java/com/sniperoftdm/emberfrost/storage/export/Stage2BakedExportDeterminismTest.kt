package com.sniperoftdm.emberfrost.storage.export

import com.sniperoftdm.emberfrost.storage.editor.DarkroomPixelPipeline
import com.sniperoftdm.emberfrost.storage.editor.EditRecipe
import com.sniperoftdm.emberfrost.storage.integrity.CaptureIntegrityProofService
import com.sniperoftdm.emberfrost.storage.integrity.CaptureMetadataForProof
import com.sniperoftdm.emberfrost.storage.integrity.SoftwareJcaIntegrityKeyProvider
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketPaths
import com.sniperoftdm.emberfrost.storage.packet.Sha256Hasher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Stage2BakedExportDeterminismTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun wrapAsMinimalJpeg(payloadBytes: ByteArray): ByteArray {
        // Minimal valid JPEG SOI (FF D8) + APP0-like marker payload + EOI (FF D9) for APP11 embedder tests
        val out = ByteArray(2 + payloadBytes.size + 2)
        out[0] = 0xFF.toByte()
        out[1] = 0xD8.toByte()
        System.arraycopy(payloadBytes, 0, out, 2, payloadBytes.size)
        out[out.size - 2] = 0xFF.toByte()
        out[out.size - 1] = 0xD9.toByte()
        return out
    }

    @Test
    fun bakedExport_differsFromSourceVerifiesC2paAndIsDeterministic() {
        val dir = tempFolder.newFolder("baked_export_scene")
        val w = 16
        val h = 16
        val srcRgba = ByteArray(w * h * 4) { idx -> ((idx * 17 + 31) and 0xFF).toByte() }
        val recipe = EditRecipe(exposureEv = 1.1f, agxContrast = 1.2f, whiteBalanceKelvin = 7600)

        val edited1 = DarkroomPixelPipeline.renderRgba8Deterministic(srcRgba, w, h, recipe, lutSize = 17)
        val edited2 = DarkroomPixelPipeline.renderRgba8Deterministic(srcRgba, w, h, recipe, lutSize = 17)

        assertEquals(Sha256Hasher.sha256Hex(edited1), Sha256Hasher.sha256Hex(edited2))
        assertNotEquals(Sha256Hasher.sha256Hex(srcRgba), Sha256Hasher.sha256Hex(edited1))

        val srcJpeg = wrapAsMinimalJpeg(srcRgba)
        val editedJpeg = wrapAsMinimalJpeg(edited1)

        val proofService = CaptureIntegrityProofService(SoftwareJcaIntegrityKeyProvider())
        val exporter = HybridPhotoExporter(integrityService = proofService, mediaStorePublisher = null)
        val meta = CaptureMetadataForProof(
            frameCount = 3,
            perFrameExposureNs = listOf(5_000_000L, 15_000_000L, 45_000_000L),
            perFrameIso = listOf(100, 100, 100),
            perFrameFocusDiopters = listOf(0.5f, 0.5f, 0.5f),
            gyroVarianceRad2PerSec2 = 0.0001,
            softwareVersion = "2.2.0-wire"
        )

        val exportRes = exporter.export(
            packetDir = dir,
            sceneId = "baked01",
            options = HybridExportOptions(
                format = ExportFormat.JPEG_C2PA,
                embedIntegrityProof = true,
                publishToSystemGallery = false,
                renderedThroughDarkroomGraph = true
            ),
            jpegBytes = editedJpeg,
            rawDngBytes = null,
            captureMetadata = meta,
            recipe = recipe,
            utcEpochMs = 1_750_000_000_000L
        )

        assertTrue(exportRes.wasGraphRendered)
        assertNotNull(exportRes.localJpegFile)
        assertTrue(ScenePacketPaths.renderedExportJpgFile(dir).exists())
        assertNotEquals(Sha256Hasher.sha256Hex(srcJpeg), exportRes.jpegSha256Hex)

        // Verify C2PA APP11 proof succeeds on the EDITED JPEG bytes
        val exportedBytes = exportRes.localJpegFile!!.readBytes()
        val verify = exporter.verifyExportedJpeg(exportedBytes, recipe, proofService)
        assertTrue(verify.hasEmbeddedProof)
        assertTrue("P1 C2PA signature must verify on edited pixels", verify.isCryptographicallyValid)
    }
}
