package com.sniperoftdm.emberfrost.ml.registry

import kotlinx.serialization.Serializable

@Serializable
data class ModelManifestEntry(
    val id: String,
    val role: ModelRole,
    val fileName: String,
    val spdxLicense: String,
    val sha256: String,
    val expectedBytes: Long = 0L
)

@Serializable
data class OfflineModelManifest(
    val schemaVersion: Int = 1,
    val models: List<ModelManifestEntry> = emptyList()
)
