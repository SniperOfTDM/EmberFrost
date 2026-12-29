package com.sniperoftdm.emberfrost.storage.packet

import kotlinx.serialization.Serializable

/**
 * A4 manifest.json schema recording format version, Darkroom stage checkpoints,
 * and SHA-256 hashes of every committed ScenePacket artifact.
 */
@Serializable
data class ScenePacketManifest(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val sceneId: String,
    val createdEpochMs: Long,
    val updatedEpochMs: Long,
    val currentStage: String = "CAPTURE",
    val completedStages: List<String> = emptyList(),
    val attemptCount: Int = 0,
    val lastError: String? = null,
    val rawStagingPurged: Boolean = false,
    val artifactSha256: Map<String, String> = emptyMap()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}
