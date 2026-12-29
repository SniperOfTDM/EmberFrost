package com.sniperoftdm.emberfrost.ml.registry

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class OfflineModelRegistryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun resolveVerified_passesValidSha256AndRejectsTamperedOrBlockedModels() {
        val dir = tempFolder.newFolder("models")
        val payload = "dummy-tflite-weights".toByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }

        val depthFile = File(dir, "depth_anything_v2_small.tflite").apply { writeBytes(payload) }
        File(dir, "mobileclip2.tflite").writeBytes(payload)

        val manifest = OfflineModelManifest(
            models = listOf(
                ModelManifestEntry(
                    id = "depth_v2",
                    role = ModelRole.DEPTH_ANYTHING_V2_SMALL,
                    fileName = depthFile.name,
                    spdxLicense = "Apache-2.0",
                    sha256 = sha,
                    expectedBytes = payload.size.toLong()
                ),
                ModelManifestEntry(
                    id = "mobileclip2_blocked",
                    role = ModelRole.VISION_EMBEDDER,
                    fileName = "mobileclip2.tflite",
                    spdxLicense = "Apache-2.0",
                    sha256 = sha
                )
            )
        )
        File(dir, OfflineModelRegistry.MANIFEST_FILE_NAME).writeText(Json.encodeToString(manifest))

        val registry = OfflineModelRegistry(dir)
        assertTrue(registry.resolveVerified(ModelRole.DEPTH_ANYTHING_V2_SMALL) is ModelResolveResult.Verified)
        assertTrue(registry.resolveVerified(ModelRole.VISION_EMBEDDER) is ModelResolveResult.Rejected)
        assertTrue(registry.resolveVerified(ModelRole.SEMANTIC_SEG_5CLASS) is ModelResolveResult.Missing)

        // Tamper with depth file -> checksum mismatch rejected
        depthFile.writeBytes("corrupted-model".toByteArray())
        assertTrue(registry.resolveVerified(ModelRole.DEPTH_ANYTHING_V2_SMALL) is ModelResolveResult.Rejected)
    }
}
