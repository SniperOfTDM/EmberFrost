package com.sniperoftdm.emberfrost.ml.registry

import kotlinx.serialization.Serializable

@Serializable
enum class ModelPillar(val displayName: String) {
    DEPTH("Depth"),
    SEMANTIC_AND_SUBJECT_MASKS("Subject & Sky Masks"),
    PEOPLE_AND_FACE("People & Face"),
    TAP_OBJECT_SAM("Tap Object Select"),
    DENOISE_AND_RESTORE("Denoise & Super-Res"),
    INPAINT_REMOVE("AI Remove"),
    SEMANTIC_SEARCH("Local Search"),
    LOCAL_LLM_ASSISTANT("AI Assistant (Opt-In)")
}

@Serializable
enum class ModelRuntimeBackend(val displayName: String) {
    LITERT("LiteRT"),
    ONNX_RUNTIME("ONNX Runtime"),
    LITERT_LM("LiteRT-LM")
}

@Serializable
enum class ModelDeviceTier(val displayName: String, val recommendedMinRamGb: Int) {
    LIGHT("Light (<=4 GB)", 4),
    BALANCED("Balanced (6-8 GB)", 6),
    FLAGSHIP("Flagship (12 GB+)", 10)
}

/**
 * Single audited checkpoint in the signed SniperOfTDM/emberfrost-models catalog.
 */
@Serializable
data class ModelCatalogEntry(
    val id: String,
    val displayName: String,
    val pillar: ModelPillar,
    val runtime: ModelRuntimeBackend,
    val tier: ModelDeviceTier,
    val minRamGb: Int,
    val fileName: String,
    val upstreamCheckpoint: String,
    val checkpointUrl: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String,
    val codeLicenseSpdx: String,
    val weightLicenseSpdx: String,
    val datasetNotice: String = "",
    val verified: Boolean = false,
    val fallbackModelId: String? = null,
    val description: String = ""
)

/**
 * Root signed catalog downloaded from SniperOfTDM/emberfrost-models/manifest.json.
 */
@Serializable
data class SignedModelHubManifest(
    val schemaVersion: Int = 2,
    val manifestVersion: Int = 1,
    val publishedAtUtc: String = "",
    val repository: String = "SniperOfTDM/emberfrost-models",
    val models: List<ModelCatalogEntry> = emptyList()
)
