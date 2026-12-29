package com.sniperoftdm.emberfrost.storage.integrity

import com.sniperoftdm.emberfrost.storage.packet.Sha256Hasher
import java.util.Base64

data class CaptureMetadataForProof(
    val frameCount: Int,
    val perFrameExposureNs: List<Long>,
    val perFrameIso: List<Int>,
    val perFrameFocusDiopters: List<Float>,
    val gyroVarianceRad2PerSec2: Double,
    val softwareVersion: String
)

data class IntegrityVerificationResult(
    val isValid: Boolean,
    val trustLevel: TrustLevel,
    val failureReason: String? = null
)

/**
 * P1 Capture Integrity Proof Service.
 *
 * Signs SHA-256(canonical_record_json || image_sha256) with an ECDSA P-256 key and verifies
 * both content digests and cryptographic signatures against tampered images or shader JSON.
 */
class CaptureIntegrityProofService(
    private val keyProvider: IntegrityKeyProvider,
    private val trustEvaluator: (Boolean) -> TrustEvaluation = { hw ->
        TrustEnvironmentChecker.inspectCurrentAndroidDevice(hw)
    }
) {

    fun signCapture(
        metadata: CaptureMetadataForProof,
        finalImageBytes: ByteArray,
        shaderParamsJson: String,
        signedAtEpochMs: Long = System.currentTimeMillis()
    ): SignedCaptureIntegrityProof {
        val imageSha256Bytes = Sha256Hasher.sha256Bytes(finalImageBytes)
        val imageSha256Hex = Sha256Hasher.toHex(imageSha256Bytes)
        val shaderSha256Hex = Sha256Hasher.sha256Hex(shaderParamsJson.toByteArray(Charsets.UTF_8))

        val trustEval = trustEvaluator(keyProvider.isHardwareBacked)
        val record = CaptureIntegrityRecord(
            frameCount = metadata.frameCount,
            perFrameExposureNs = metadata.perFrameExposureNs,
            perFrameIso = metadata.perFrameIso,
            perFrameFocusDiopters = metadata.perFrameFocusDiopters,
            gyroVarianceRad2PerSec2 = metadata.gyroVarianceRad2PerSec2,
            softwareVersion = metadata.softwareVersion,
            shaderParamsSha256 = shaderSha256Hex,
            imageSha256 = imageSha256Hex,
            trustLevel = trustEval.trustLevel,
            trustWarnings = trustEval.warnings,
            signedAtEpochMs = signedAtEpochMs
        )

        val combinedDigest = CanonicalRecordEncoder.computeCombinedDigest(record, imageSha256Bytes)
        val signatureDer = keyProvider.signEcdsaP256(combinedDigest)
        val pubKeyEncoded = keyProvider.publicKeyX509Encoded()

        return SignedCaptureIntegrityProof(
            record = record,
            combinedDigestHex = Sha256Hasher.toHex(combinedDigest),
            signatureBase64 = Base64.getEncoder().encodeToString(signatureDer),
            publicKeyX509Base64 = Base64.getEncoder().encodeToString(pubKeyEncoded)
        )
    }

    fun verifyCapture(
        proof: SignedCaptureIntegrityProof,
        finalImageBytes: ByteArray,
        shaderParamsJson: String
    ): IntegrityVerificationResult {
        val actualImageHashBytes = Sha256Hasher.sha256Bytes(finalImageBytes)
        val actualImageHex = Sha256Hasher.toHex(actualImageHashBytes)
        if (actualImageHex != proof.record.imageSha256) {
            return IntegrityVerificationResult(false, proof.record.trustLevel, "Image SHA-256 mismatch")
        }

        val actualShaderHex = Sha256Hasher.sha256Hex(shaderParamsJson.toByteArray(Charsets.UTF_8))
        if (actualShaderHex != proof.record.shaderParamsSha256) {
            return IntegrityVerificationResult(false, proof.record.trustLevel, "Shader parameter JSON SHA-256 mismatch")
        }

        val recomputedDigest = CanonicalRecordEncoder.computeCombinedDigest(proof.record, actualImageHashBytes)
        if (Sha256Hasher.toHex(recomputedDigest) != proof.combinedDigestHex) {
            return IntegrityVerificationResult(false, proof.record.trustLevel, "Combined digest mismatch")
        }

        val sigBytes = runCatching { Base64.getDecoder().decode(proof.signatureBase64) }.getOrNull()
            ?: return IntegrityVerificationResult(false, proof.record.trustLevel, "Malformed signature Base64")
        val pubKeyBytes = runCatching { Base64.getDecoder().decode(proof.publicKeyX509Base64) }.getOrNull()
            ?: return IntegrityVerificationResult(false, proof.record.trustLevel, "Malformed public key Base64")

        val validSig = keyProvider.verifyEcdsaP256(recomputedDigest, sigBytes, pubKeyBytes)
        return if (validSig) {
            IntegrityVerificationResult(true, proof.record.trustLevel)
        } else {
            IntegrityVerificationResult(false, proof.record.trustLevel, "ECDSA P-256 signature verification failed")
        }
    }
}
