package com.sniperoftdm.emberfrost.storage.export

import com.sniperoftdm.emberfrost.storage.editor.EditRecipe
import com.sniperoftdm.emberfrost.storage.integrity.CaptureIntegrityProofService
import com.sniperoftdm.emberfrost.storage.integrity.CaptureMetadataForProof
import com.sniperoftdm.emberfrost.storage.integrity.IntegrityKeyProvider
import com.sniperoftdm.emberfrost.storage.integrity.TrustEvaluation
import com.sniperoftdm.emberfrost.storage.integrity.TrustLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec

class HybridPhotoExporterTest {

    @Rule
    @JvmField
    val tmpFolder = TemporaryFolder()

    private class InMemoryEcdsaKeyProvider : IntegrityKeyProvider {
        private val pair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()

        override val isHardwareBacked: Boolean = true

        override fun signEcdsaP256(payload: ByteArray): ByteArray =
            Signature.getInstance("SHA256withECDSA").apply {
                initSign(pair.private)
                update(payload)
            }.sign()

        override fun verifyEcdsaP256(payload: ByteArray, signatureDer: ByteArray, publicKeyX509: ByteArray): Boolean {
            val pub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(publicKeyX509))
            return Signature.getInstance("SHA256withECDSA").apply {
                initVerify(pub)
                update(payload)
            }.verify(signatureDer)
        }

        override fun publicKeyX509Encoded(): ByteArray = pair.public.encoded
    }

    private class RecordingMediaPublisher : MediaStorePublisher {
        val published = mutableListOf<PublishedMediaEntry>()

        override fun publishImage(
            displayName: String,
            mimeType: String,
            relativePath: String,
            bytes: ByteArray,
            dateTakenEpochMs: Long
        ): PublishedMediaEntry {
            val entry = PublishedMediaEntry(
                displayName = displayName,
                mimeType = mimeType,
                contentUriString = "content://media/external/images/media/${published.size + 1}",
                byteCount = bytes.size.toLong()
            )
            published.add(entry)
            return entry
        }
    }

    private fun sampleMinimalJpeg(): ByteArray = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), // SOI
        0xFF.toByte(), 0xDA.toByte(), // SOS
        0x00, 0x08, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66,
        0xFF.toByte(), 0xD9.toByte()  // EOI
    )

    private fun sampleMetadata() = CaptureMetadataForProof(
        frameCount = 3,
        perFrameExposureNs = listOf(2_500_000L, 10_000_000L, 40_000_000L),
        perFrameIso = listOf(100, 100, 200),
        perFrameFocusDiopters = listOf(0.5f, 0.5f, 0.5f),
        gyroVarianceRad2PerSec2 = 0.0004,
        softwareVersion = "0.5.0-alpha"
    )

    @Test
    fun hybridExport_writesAndPublishesBothDngAndC2paSignedJpegAndVerifiesTamperDetection() {
        val packetDir = tmpFolder.newFolder("scene_hybrid01")
        val publisher = RecordingMediaPublisher()
        val proofService = CaptureIntegrityProofService(
            keyProvider = InMemoryEcdsaKeyProvider(),
            trustEvaluator = { TrustEvaluation(TrustLevel.HARDWARE_BACKED, emptyList()) }
        )
        val exporter = HybridPhotoExporter(proofService, publisher)
        val recipe = EditRecipe(exposureEv = 0.5f, lutAssetId = "l1_ember_frost", lutStrength = 0.8f)

        val dngPayload = byteArrayOf(0x49, 0x49, 0x2A, 0x00, 0x08, 0x00, 0x00, 0x00, 0x7F, 0x12)
        val result = exporter.export(
            packetDir = packetDir,
            sceneId = "hybrid01",
            options = HybridExportOptions(
                format = ExportFormat.HYBRID_DNG_AND_JPEG,
                embedIntegrityProof = true,
                publishToSystemGallery = true
            ),
            jpegBytes = sampleMinimalJpeg(),
            rawDngBytes = dngPayload,
            captureMetadata = sampleMetadata(),
            recipe = recipe,
            captureModeTag = "HDR",
            utcEpochMs = 1_767_000_000_000L
        )

        assertNotNull(result.localJpegFile)
        assertNotNull(result.localDngFile)
        assertTrue(result.localJpegFile!!.exists())
        assertTrue(result.localDngFile!!.exists())
        assertNotNull(result.galleryJpegEntry)
        assertNotNull(result.galleryDngEntry)
        assertEquals(2, publisher.published.size)
        assertTrue(publisher.published[0].displayName.endsWith(".jpg"))
        assertEquals(HybridPhotoExporter.MIME_JPEG, publisher.published[0].mimeType)
        assertTrue(publisher.published[1].displayName.endsWith(".dng"))
        assertEquals(HybridPhotoExporter.MIME_DNG, publisher.published[1].mimeType)

        // Verify embedded C2PA JUMBF proof passes cleanly
        val exportedBytes = checkNotNull(result.localJpegFile).readBytes()
        val verifyOk = exporter.verifyExportedJpeg(exportedBytes, recipe, proofService)
        assertTrue(verifyOk.hasEmbeddedProof)
        assertTrue(verifyOk.isCryptographicallyValid)
        assertEquals(TrustLevel.HARDWARE_BACKED, verifyOk.trustLevel)

        // Altering a single byte in the entropy scan must invalidate cryptographic verification
        val tampered = exportedBytes.copyOf()
        tampered[tampered.size - 3] = (tampered[tampered.size - 3].toInt() xor 0xFF).toByte()
        val verifyTampered = exporter.verifyExportedJpeg(tampered, recipe, proofService)
        assertTrue(verifyTampered.hasEmbeddedProof)
        assertFalse(verifyTampered.isCryptographicallyValid)
        assertNotNull(verifyTampered.failureReason)
    }

    @Test
    fun singleFormatExports_respectJpegOnlyAndDngOnlySelection() {
        val packetDir = tmpFolder.newFolder("scene_single01")
        val publisher = RecordingMediaPublisher()
        val exporter = HybridPhotoExporter(integrityService = null, mediaStorePublisher = publisher)

        val dngOnly = exporter.export(
            packetDir = packetDir,
            sceneId = "single01",
            options = HybridExportOptions(format = ExportFormat.RAW_DNG, publishToSystemGallery = true),
            rawDngBytes = byteArrayOf(0x49, 0x49, 0x2A, 0x00),
            captureModeTag = "PRO"
        )
        assertNull(dngOnly.localJpegFile)
        assertNotNull(dngOnly.localDngFile)
        assertEquals(1, publisher.published.size)
        assertEquals(HybridPhotoExporter.MIME_DNG, publisher.published.single().mimeType)

        val jpegOnlyNoGallery = exporter.export(
            packetDir = packetDir,
            sceneId = "single01",
            options = HybridExportOptions(format = ExportFormat.JPEG_C2PA, publishToSystemGallery = false),
            jpegBytes = sampleMinimalJpeg(),
            captureModeTag = "NIGHT"
        )
        assertNotNull(jpegOnlyNoGallery.localJpegFile)
        assertNull(jpegOnlyNoGallery.galleryJpegEntry)
        assertEquals(1, publisher.published.size) // unchanged because publishToSystemGallery = false
    }
}
