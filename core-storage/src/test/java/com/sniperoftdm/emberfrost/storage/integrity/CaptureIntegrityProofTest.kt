package com.sniperoftdm.emberfrost.storage.integrity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureIntegrityProofTest {

    @Test
    fun ecdsaP256Proof_verifiesCleanCaptureAndDetectsSingleByteTampering() {
        val provider = SoftwareJcaIntegrityKeyProvider(isHardwareBacked = true)
        val service = CaptureIntegrityProofService(
            keyProvider = provider,
            trustEvaluator = { hw ->
                TrustEnvironmentChecker.evaluate(
                    TrustEnvironmentSnapshot("release-keys", false, "green", "1", "0", hw)
                )
            }
        )

        val meta = CaptureMetadataForProof(
            frameCount = 3,
            perFrameExposureNs = listOf(4_000_000L, 16_000_000L, 64_000_000L),
            perFrameIso = listOf(100, 100, 200),
            perFrameFocusDiopters = listOf(0.0f, 0.0f, 0.0f),
            gyroVarianceRad2PerSec2 = 0.0004,
            softwareVersion = "0.4.0-alpha"
        )
        val imageBytes = ByteArray(2048) { (it * 31).toByte() }
        val shaderJson = """{"agx":true,"lut":"identity","grain":0.0}"""

        val proof = service.signCapture(meta, imageBytes, shaderJson)
        assertEquals(TrustLevel.HARDWARE_BACKED, proof.record.trustLevel)
        assertEquals(CaptureIntegrityRecord.HONEST_CLAIM_STATEMENT, proof.record.claimStatement)

        val ok = service.verifyCapture(proof, imageBytes, shaderJson)
        assertTrue(ok.isValid)

        // Single-byte image tamper fails verification
        val tamperedImg = imageBytes.copyOf().apply { this[100] = (this[100].toInt() xor 0x01).toByte() }
        assertFalse(service.verifyCapture(proof, tamperedImg, shaderJson).isValid)

        // Shader parameter tamper fails verification
        assertFalse(service.verifyCapture(proof, imageBytes, """{"agx":false}""").isValid)
    }

    @Test
    fun softwareKey_automaticallyFlagsLowerTrust() {
        val provider = SoftwareJcaIntegrityKeyProvider(isHardwareBacked = false)
        val service = CaptureIntegrityProofService(
            keyProvider = provider,
            trustEvaluator = { hw ->
                TrustEnvironmentChecker.evaluate(
                    TrustEnvironmentSnapshot("release-keys", false, "green", "1", "0", hw)
                )
            }
        )
        val meta = CaptureMetadataForProof(1, listOf(10_000_000L), listOf(100), listOf(0f), 0.0, "0.4.0-alpha")
        val proof = service.signCapture(meta, byteArrayOf(1, 2, 3), "{}")
        assertEquals(TrustLevel.LOWER_TRUST, proof.record.trustLevel)
        assertTrue(proof.record.trustWarnings.contains(TrustWarning.KEY_NOT_HARDWARE_BACKED))
    }
}
