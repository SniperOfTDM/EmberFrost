package com.sniperoftdm.emberfrost.storage.integrity

import kotlinx.serialization.Serializable

/**
 * P1 Canonical Capture Integrity Record.
 *
 * Honesty Rule: Claims ONLY that the image bytes and recorded capture parameters have not
 * been modified since signing.
 */
@Serializable
data class CaptureIntegrityRecord(
    val schemaVersion: Int = 1,
    val frameCount: Int,
    val perFrameExposureNs: List<Long>,
    val perFrameIso: List<Int>,
    val perFrameFocusDiopters: List<Float>,
    val gyroVarianceRad2PerSec2: Double,
    val softwareVersion: String,
    val shaderParamsSha256: String,
    val imageSha256: String,
    val trustLevel: TrustLevel,
    val trustWarnings: List<TrustWarning>,
    val signedAtEpochMs: Long,
    val claimStatement: String = HONEST_CLAIM_STATEMENT
) {
    companion object {
        const val HONEST_CLAIM_STATEMENT =
            "This signature attests only that the file bytes and recorded capture parameters " +
                "have not been modified since signing."
    }
}

@Serializable
data class SignedCaptureIntegrityProof(
    val record: CaptureIntegrityRecord,
    val digestAlgorithm: String = "SHA-256",
    val signatureAlgorithm: String = "SHA256withECDSA",
    val combinedDigestHex: String,
    val signatureBase64: String,
    val publicKeyX509Base64: String
)
