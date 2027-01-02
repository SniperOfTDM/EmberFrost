package com.sniperoftdm.emberfrost.ml.registry

import kotlinx.serialization.json.Json

sealed class ManifestVerificationResult {
    data class Valid(
        val manifest: SignedModelHubManifest,
        val downloadableModels: List<ModelCatalogEntry>,
        val pendingVerificationModels: List<ModelCatalogEntry>,
        val rejectedModels: List<Pair<ModelCatalogEntry, String>>
    ) : ManifestVerificationResult()

    data class Invalid(val reason: String) : ManifestVerificationResult()
}

/**
 * Verifies Ed25519 signature, anti-rollback monotonic version, schema integrity,
 * HTTPS host allowlist, and per-checkpoint weight licensing on Model Hub manifests.
 */
object ModelHubManifestVerifier {

    /**
     * Pinned 32-byte raw Ed25519 public key for SniperOfTDM/emberfrost-models.
     * Private signing key lives strictly outside git repositories.
     */
    const val PINNED_ED25519_PUBLIC_KEY_HEX: String =
        "706cd562e1c27f58703859a3d17265834fa7403d93a9bbd8bc31dea6e13e9cbe"

    const val EXPECTED_SCHEMA_VERSION: Int = 2

    private val ALLOWED_DOWNLOAD_PREFIXES = listOf(
        "https://github.com/SniperOfTDM/emberfrost-models/",
        "https://raw.githubusercontent.com/SniperOfTDM/emberfrost-models/",
        "https://objects.githubusercontent.com/",
        "https://storage.googleapis.com/mediapipe-models/",
        "https://huggingface.co/"
    )

    private val json = Json { ignoreUnknownKeys = true }

    fun verifySignedManifest(
        rawManifestBytes: ByteArray,
        signatureHex: String,
        lastAcceptedManifestVersion: Int = 0,
        publicKeyHex: String = PINNED_ED25519_PUBLIC_KEY_HEX
    ): ManifestVerificationResult {
        if (!Ed25519Verifier.verifyHex(publicKeyHex, rawManifestBytes, signatureHex)) {
            return ManifestVerificationResult.Invalid(
                "Ed25519 signature verification failed against pinned Model Hub key"
            )
        }

        val manifest = runCatching {
            json.decodeFromString<SignedModelHubManifest>(rawManifestBytes.toString(Charsets.UTF_8))
        }.getOrElse { err ->
            return ManifestVerificationResult.Invalid("Malformed manifest JSON: ${err.message}")
        }

        if (manifest.schemaVersion != EXPECTED_SCHEMA_VERSION) {
            return ManifestVerificationResult.Invalid(
                "Unsupported manifest schemaVersion=${manifest.schemaVersion} (expected $EXPECTED_SCHEMA_VERSION)"
            )
        }

        if (manifest.manifestVersion < lastAcceptedManifestVersion) {
            return ManifestVerificationResult.Invalid(
                "Rollback detected: manifestVersion ${manifest.manifestVersion} < lastAccepted $lastAcceptedManifestVersion"
            )
        }

        val seenIds = HashSet<String>()
        val downloadable = mutableListOf<ModelCatalogEntry>()
        val pending = mutableListOf<ModelCatalogEntry>()
        val rejected = mutableListOf<Pair<ModelCatalogEntry, String>>()

        for (entry in manifest.models) {
            val validationError = validateEntry(entry, seenIds)
            if (validationError != null) {
                rejected += entry to validationError
                continue
            }
            if (entry.verified && entry.sha256.length == 64 && entry.sizeBytes > 0L) {
                downloadable += entry
            } else {
                pending += entry
            }
        }

        return ManifestVerificationResult.Valid(
            manifest = manifest,
            downloadableModels = downloadable,
            pendingVerificationModels = pending,
            rejectedModels = rejected
        )
    }

    private fun validateEntry(entry: ModelCatalogEntry, seenIds: MutableSet<String>): String? {
        if (entry.id.isBlank()) return "Blank model id"
        if (!seenIds.add(entry.id)) return "Duplicate model id '${entry.id}'"
        if (entry.fileName.isBlank() ||
            entry.fileName.contains('/') ||
            entry.fileName.contains('\\') ||
            entry.fileName.contains("..")
        ) {
            return "Unsafe model fileName '${entry.fileName}'"
        }
        if (ALLOWED_DOWNLOAD_PREFIXES.none { entry.downloadUrl.startsWith(it) }) {
            return "Download URL is not on HTTPS allowlist: ${entry.downloadUrl}"
        }
        val licenseVerdict = ModelLicenseGuard.verifyCatalogEntry(entry)
        if (!licenseVerdict.isApproved) {
            return licenseVerdict.reason
        }
        return null
    }
}
