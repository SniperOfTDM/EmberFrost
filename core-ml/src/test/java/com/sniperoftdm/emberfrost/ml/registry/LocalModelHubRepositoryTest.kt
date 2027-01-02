package com.sniperoftdm.emberfrost.ml.registry

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest

class LocalModelHubRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    @Test
    fun resumableDownload_resumesFromPartialAndVerifiesSha256() = runBlocking {
        val modelsDir = tempFolder.newFolder("models")
        val repo = LocalModelHubRepository(modelsDir)

        val payload = ByteArray(4096) { (it * 31 and 0xFF).toByte() }
        val expectedHash = sha256(payload)
        val entry = BundledCatalogSnapshot.DEFAULT_MANIFEST.models
            .first { it.id == "mediapipe-selfie-256" }
            .copy(sizeBytes = payload.size.toLong(), sha256 = expectedHash, verified = true)

        // Pre-seed half of the .part file to simulate resuming after a mid-download disconnect
        val partFile = File(modelsDir, "${entry.fileName}.part")
        partFile.writeBytes(payload.copyOfRange(0, 1500))

        var requestedOffset = -1L
        val result = repo.downloadVerifiedModel(entry) { _, offset ->
            requestedOffset = offset
            206 to ByteArrayInputStream(payload.copyOfRange(offset.toInt(), payload.size))
        }

        assertEquals(1500L, requestedOffset)
        assertTrue(result.isSuccess)
        val installedFile = repo.resolveInstalledFile(entry.id)
        assertNotNull(installedFile)
        assertEquals(payload.size.toLong(), installedFile?.length())
        assertEquals(payload.size.toLong(), repo.totalInstalledBytes())

        // Delete cleans up file and index
        assertTrue(repo.deleteInstalledModel(entry.id))
        assertNull(repo.resolveInstalledFile(entry.id))
    }

    @Test
    fun tamperedDownloadAndSafImport_areRejectedAndDeleted() = runBlocking {
        val modelsDir = tempFolder.newFolder("models_tamper")
        val repo = LocalModelHubRepository(modelsDir)

        val goodPayload = "valid-model-bytes".toByteArray()
        val badPayload = "tampered-model-xx".toByteArray()
        val entry = BundledCatalogSnapshot.DEFAULT_MANIFEST.models
            .first { it.id == "mediapipe-hair-segmenter" }
            .copy(sizeBytes = goodPayload.size.toLong(), sha256 = sha256(goodPayload), verified = true)

        val downloadResult = repo.downloadVerifiedModel(entry) { _, _ ->
            200 to ByteArrayInputStream(badPayload)
        }
        assertTrue(downloadResult.isFailure)
        assertFalse(File(modelsDir, entry.fileName).exists())

        val safBad = repo.importLocalModelStream(
            inputStream = ByteArrayInputStream(badPayload),
            suggestedFileName = entry.fileName,
            targetEntry = entry
        )
        assertTrue(safBad.isFailure)

        val safGood = repo.importLocalModelStream(
            inputStream = ByteArrayInputStream(goodPayload),
            suggestedFileName = entry.fileName,
            targetEntry = entry
        )
        assertTrue(safGood.isSuccess)
        assertTrue(safGood.getOrThrow().importedViaSaf)
    }

    @Test
    fun studioEngineSettings_enforcesApi35NnapiBypassAndHardwareTiers() {
        val lowEnd = StudioEngineSettings.recommendedForDeviceRamGb(4)
        assertFalse(lowEnd.enableOnnxRuntimeVision)
        assertFalse(lowEnd.enableLocalLlmAssistant)
        assertEquals(256, lowEnd.engineRamCeilingMb)

        val pocoX7Pro = StudioEngineSettings.recommendedForDeviceRamGb(12)
        assertTrue(pocoX7Pro.enableOnnxRuntimeVision)
        assertFalse(pocoX7Pro.enableLocalLlmAssistant)
        assertEquals(1280, pocoX7Pro.engineRamCeilingMb)

        val legacyPref = pocoX7Pro.copy(acceleratorPreference = MlAcceleratorPreference.LEGACY_NNAPI_API34)
        assertEquals(MlAcceleratorPreference.LEGACY_NNAPI_API34, legacyPref.resolveEffectiveAccelerator(34))
        assertEquals(MlAcceleratorPreference.AUTO, legacyPref.resolveEffectiveAccelerator(35))
    }
}
