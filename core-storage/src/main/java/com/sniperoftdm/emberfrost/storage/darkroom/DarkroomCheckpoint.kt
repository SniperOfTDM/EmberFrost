package com.sniperoftdm.emberfrost.storage.darkroom

import kotlinx.serialization.Serializable

/**
 * Persistent stage checkpoint serialized into ScenePacket manifest.json so a killed
 * :darkroom process resumes cleanly from the exact next incomplete stage.
 */
@Serializable
data class DarkroomCheckpoint(
    val sceneId: String,
    val currentStage: DarkroomStage,
    val completedStages: Set<DarkroomStage> = emptySet(),
    val skippedStages: Set<DarkroomStage> = emptySet(),
    val attemptCount: Int = 0,
    val lastError: String? = null,
    val updatedEpochMs: Long = 0L
) {
    val isFinished: Boolean get() = currentStage == DarkroomStage.EXIT && completedStages.contains(DarkroomStage.EXIT)
}
