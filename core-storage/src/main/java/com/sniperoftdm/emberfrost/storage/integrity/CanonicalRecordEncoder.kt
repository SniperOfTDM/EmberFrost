package com.sniperoftdm.emberfrost.storage.integrity

import com.sniperoftdm.emberfrost.storage.packet.Sha256Hasher
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream

/**
 * Deterministic canonical JSON encoder & combined digest builder:
 *   digest = SHA-256(canonical_record_json_utf8 || image_sha256_bytes)
 */
object CanonicalRecordEncoder {

    private val canonicalJson = Json {
        prettyPrint = false
        encodeDefaults = true
        ignoreUnknownKeys = false
    }

    fun encodeCanonicalJson(record: CaptureIntegrityRecord): ByteArray =
        canonicalJson.encodeToString(record).toByteArray(Charsets.UTF_8)

    fun computeCombinedDigest(record: CaptureIntegrityRecord, imageSha256Bytes: ByteArray): ByteArray {
        val canonicalBytes = encodeCanonicalJson(record)
        val combined = ByteArrayOutputStream(canonicalBytes.size + imageSha256Bytes.size)
        combined.write(canonicalBytes)
        combined.write(imageSha256Bytes)
        return Sha256Hasher.sha256Bytes(combined.toByteArray())
    }
}
