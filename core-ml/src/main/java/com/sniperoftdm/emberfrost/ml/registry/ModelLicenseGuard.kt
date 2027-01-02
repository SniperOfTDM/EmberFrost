package com.sniperoftdm.emberfrost.ml.registry

/**
 * M2 Weight License Verification Gate.
 *
 * Strictly blocks research-only or non-commercial weights (specifically MobileCLIP2,
 * Apple AMLR, CC-BY-NC) BEFORE any model file is loaded. Vision embedding backbones
 * must carry an Apache-2.0, MIT, or BSD commercial-safe SPDX license (e.g., SigLIP / OpenCLIP Apache-2.0).
 */
object ModelLicenseGuard {

    private val COMMERCIAL_SAFE_SPDX = setOf(
        "APACHE-2.0",
        "MIT",
        "BSD-3-CLAUSE",
        "BSD-2-CLAUSE"
    )

    private val BLOCKED_KEYWORDS = listOf(
        "mobileclip",
        "amlr",
        "non-commercial",
        "noncommercial",
        "research-only",
        "research_only",
        "cc-by-nc",
        "nc-sa",
        "nc-nd"
    )

    fun verify(entry: ModelManifestEntry): ModelLicenseVerdict {
        val idAndFile = "${entry.id} ${entry.fileName} ${entry.spdxLicense}".lowercase()
        for (blocked in BLOCKED_KEYWORDS) {
            if (idAndFile.contains(blocked)) {
                return ModelLicenseVerdict(
                    status = ModelLicenseStatus.REJECTED_RESEARCH_ONLY,
                    spdxLicense = entry.spdxLicense,
                    reason = "Blocked non-commercial or research-only weight indicator: '$blocked'"
                )
            }
        }

        val normalized = entry.spdxLicense.trim().uppercase()
        if (normalized.isBlank()) {
            return ModelLicenseVerdict(
                status = ModelLicenseStatus.REJECTED_MISSING_LICENSE,
                spdxLicense = entry.spdxLicense,
                reason = "Missing SPDX license declaration in model manifest"
            )
        }

        // Gemma 4 E2B user-sideloaded weights are explicitly permitted under Gemma Terms for A1 Mentor only
        if (entry.role == ModelRole.GEMMA_4_E2B_MENTOR && normalized == "GEMMA-TERMS") {
            return ModelLicenseVerdict(
                status = ModelLicenseStatus.APPROVED,
                spdxLicense = entry.spdxLicense,
                reason = "Approved Gemma-Terms for user-sideloaded A1 local mentor"
            )
        }

        return if (normalized in COMMERCIAL_SAFE_SPDX) {
            ModelLicenseVerdict(
                status = ModelLicenseStatus.APPROVED,
                spdxLicense = entry.spdxLicense,
                reason = "Approved commercial-safe license: $normalized"
            )
        } else {
            ModelLicenseVerdict(
                status = ModelLicenseStatus.REJECTED_UNLISTED_LICENSE,
                spdxLicense = entry.spdxLicense,
                reason = "License '$normalized' is not on the commercial-safe allowlist"
            )
        }
    }

    /**
     * Audits BOTH code and weight SPDX licenses for a signed Model Hub catalog checkpoint.
     * Blocks CC-BY-NC, research-only weights, MobileCLIP/AMLR, and misassigned Gemma terms.
     */
    fun verifyCatalogEntry(entry: ModelCatalogEntry): ModelLicenseVerdict {
        val combinedText = listOf(
            entry.id,
            entry.fileName,
            entry.upstreamCheckpoint,
            entry.codeLicenseSpdx,
            entry.weightLicenseSpdx
        ).joinToString(" ").lowercase()

        for (blocked in BLOCKED_KEYWORDS) {
            if (combinedText.contains(blocked)) {
                return ModelLicenseVerdict(
                    status = ModelLicenseStatus.REJECTED_RESEARCH_ONLY,
                    spdxLicense = entry.weightLicenseSpdx,
                    reason = "Blocked non-commercial or research-only indicator: '$blocked'"
                )
            }
        }

        val codeNorm = entry.codeLicenseSpdx.trim().uppercase()
        val weightNorm = entry.weightLicenseSpdx.trim().uppercase()
        if (codeNorm.isBlank() || weightNorm.isBlank()) {
            return ModelLicenseVerdict(
                status = ModelLicenseStatus.REJECTED_MISSING_LICENSE,
                spdxLicense = entry.weightLicenseSpdx,
                reason = "Missing code or weight SPDX license declaration"
            )
        }

        if (entry.pillar == ModelPillar.LOCAL_LLM_ASSISTANT &&
            entry.runtime == ModelRuntimeBackend.LITERT_LM &&
            weightNorm == "GEMMA-TERMS"
        ) {
            return ModelLicenseVerdict(
                status = ModelLicenseStatus.APPROVED,
                spdxLicense = entry.weightLicenseSpdx,
                reason = "Approved opt-in Gemma-Terms for user-selected Local LLM Assistant"
            )
        }

        if (codeNorm !in COMMERCIAL_SAFE_SPDX) {
            return ModelLicenseVerdict(
                status = ModelLicenseStatus.REJECTED_UNLISTED_LICENSE,
                spdxLicense = entry.codeLicenseSpdx,
                reason = "Code license '$codeNorm' is not on the commercial-safe allowlist"
            )
        }

        if (weightNorm !in COMMERCIAL_SAFE_SPDX) {
            return ModelLicenseVerdict(
                status = ModelLicenseStatus.REJECTED_UNLISTED_LICENSE,
                spdxLicense = entry.weightLicenseSpdx,
                reason = "Weight license '$weightNorm' is not on the commercial-safe allowlist"
            )
        }

        return ModelLicenseVerdict(
            status = ModelLicenseStatus.APPROVED,
            spdxLicense = entry.weightLicenseSpdx,
            reason = "Approved commercial-safe checkpoint (code=$codeNorm, weights=$weightNorm)"
        )
    }
}
