package com.sniperoftdm.emberfrost.ml.registry

import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

sealed class ModelResolveResult {
    data class Verified(val entry: ModelManifestEntry, val file: File) : ModelResolveResult()
    data class Missing(val role: ModelRole, val detail: String) : ModelResolveResult()
    data class Rejected(val role: ModelRole, val reason: String) : ModelResolveResult()
}

/**
 * Loads offline external model binaries from Android/data/com.sniperoftdm.emberfrost/files/models/
 * only after passing both ModelLicenseGuard and SHA-256 checksum validation.
 */
class OfflineModelRegistry(
    val modelsDir: File
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun loadManifest(): OfflineModelManifest {
        val manifestFile = File(modelsDir, MANIFEST_FILE_NAME)
        if (!manifestFile.exists()) return OfflineModelManifest()
        return json.decodeFromString(manifestFile.readText(Charsets.UTF_8))
    }

    fun resolveVerified(role: ModelRole, verifyChecksum: Boolean = true): ModelResolveResult {
        val manifest = loadManifest()
        val entry = manifest.models.firstOrNull { it.role == role }
            ?: return ModelResolveResult.Missing(role, "No manifest entry for ${role.name} in ${modelsDir.path}")

        // 1. Enforce SPDX / non-commercial weight license guard BEFORE touching the file
        val licenseVerdict = ModelLicenseGuard.verify(entry)
        if (!licenseVerdict.isApproved) {
            return ModelResolveResult.Rejected(role, licenseVerdict.reason)
        }

        // 2. Reject path traversal in manifest fileName
        if (entry.fileName.contains('/') || entry.fileName.contains('\\') || entry.fileName.contains("..")) {
            return ModelResolveResult.Rejected(role, "Unsafe model fileName: ${entry.fileName}")
        }

        val modelFile = File(modelsDir, entry.fileName)
        if (!modelFile.exists() || !modelFile.isFile) {
            return ModelResolveResult.Missing(role, "Model file not installed offline: ${modelFile.name}")
        }

        if (entry.expectedBytes > 0L && modelFile.length() != entry.expectedBytes) {
            return ModelResolveResult.Rejected(
                role,
                "Model size ${modelFile.length()} != expected ${entry.expectedBytes}"
            )
        }

        if (verifyChecksum && entry.sha256.isNotBlank()) {
            val actual = computeSha256Hex(modelFile)
            if (!actual.equals(entry.sha256, ignoreCase = true)) {
                return ModelResolveResult.Rejected(role, "SHA-256 checksum mismatch for ${modelFile.name}")
            }
        }

        return ModelResolveResult.Verified(entry, modelFile)
    }

    private fun computeSha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val r = fis.read(buf)
                if (r <= 0) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val MANIFEST_FILE_NAME = "models_manifest.json"
    }
}
