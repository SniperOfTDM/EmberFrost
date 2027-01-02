package com.sniperoftdm.emberfrost.ml.registry

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature

class ModelHubManifestVerifierTest {

    private val json = Json { prettyPrint = false; encodeDefaults = true }

    private fun signWithTestKey(rawBytes: ByteArray): Pair<String, String> {
        val kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val x509 = kp.public.encoded
        val rawPub = x509.copyOfRange(x509.size - 32, x509.size)
        val sig = Signature.getInstance("Ed25519").apply {
            initSign(kp.private)
            update(rawBytes)
        }.sign()
        return Ed25519Verifier.bytesToHex(rawPub) to Ed25519Verifier.bytesToHex(sig)
    }

    @Test
    fun bundledCatalogSnapshot_hasExactly24AuditedModelsWithValidLicenses() {
        val manifest = BundledCatalogSnapshot.DEFAULT_MANIFEST
        assertEquals(BundledCatalogSnapshot.EXPECTED_MODEL_COUNT, manifest.models.size)

        val rawBytes = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)
        val (pubHex, sigHex) = signWithTestKey(rawBytes)

        val result = ModelHubManifestVerifier.verifySignedManifest(
            rawManifestBytes = rawBytes,
            signatureHex = sigHex,
            lastAcceptedManifestVersion = 0,
            publicKeyHex = pubHex
        )

        assertTrue("Expected valid manifest but got $result", result is ManifestVerificationResult.Valid)
        val valid = result as ManifestVerificationResult.Valid
        assertEquals(0, valid.rejectedModels.size)
        assertEquals(12, valid.downloadableModels.size)
        assertEquals(12, valid.pendingVerificationModels.size)
        assertEquals(24, valid.downloadableModels.size + valid.pendingVerificationModels.size)
    }

    @Test
    fun manifestRollbackAttack_isRejected() {
        val manifest = BundledCatalogSnapshot.DEFAULT_MANIFEST.copy(manifestVersion = 2)
        val rawBytes = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)
        val (pubHex, sigHex) = signWithTestKey(rawBytes)

        val result = ModelHubManifestVerifier.verifySignedManifest(
            rawManifestBytes = rawBytes,
            signatureHex = sigHex,
            lastAcceptedManifestVersion = 5,
            publicKeyHex = pubHex
        )

        assertTrue(result is ManifestVerificationResult.Invalid)
        assertTrue((result as ManifestVerificationResult.Invalid).reason.contains("Rollback"))
    }

    @Test
    fun ccByNcWeightAndUnverifiedCheckpoints_areProperlyGated() {
        val badLicenseEntry = BundledCatalogSnapshot.DEFAULT_MANIFEST.models.first().copy(
            id = "depth-anything-v2-base-nc",
            weightLicenseSpdx = "CC-BY-NC-4.0",
            verified = true,
            sizeBytes = 1024L,
            sha256 = "a".repeat(64)
        )
        val verifiedEntry = BundledCatalogSnapshot.DEFAULT_MANIFEST.models.first().copy(
            id = "midas-verified",
            verified = true,
            sizeBytes = 2_000_000L,
            sha256 = "b".repeat(64)
        )
        val unverifiedEntry = BundledCatalogSnapshot.DEFAULT_MANIFEST.models[1].copy(
            verified = false
        )

        val manifest = SignedModelHubManifest(
            schemaVersion = 2,
            manifestVersion = 1,
            models = listOf(badLicenseEntry, verifiedEntry, unverifiedEntry)
        )
        val rawBytes = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)
        val (pubHex, sigHex) = signWithTestKey(rawBytes)

        val result = ModelHubManifestVerifier.verifySignedManifest(
            rawManifestBytes = rawBytes,
            signatureHex = sigHex,
            publicKeyHex = pubHex
        ) as ManifestVerificationResult.Valid

        assertEquals(1, result.downloadableModels.size)
        assertEquals("midas-verified", result.downloadableModels.first().id)
        assertEquals(1, result.pendingVerificationModels.size)
        assertEquals(1, result.rejectedModels.size)
    }
}
