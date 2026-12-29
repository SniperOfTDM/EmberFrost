package com.sniperoftdm.emberfrost.storage.darkroom

import com.sniperoftdm.emberfrost.ml.HardwareTier
import java.io.File

/**
 * Immutable descriptor for a queued :darkroom background render job.
 */
data class DarkroomJobSpec(
    val sceneId: String,
    val packetDir: File,
    val hardwareTier: HardwareTier,
    val enableMentorCritique: Boolean = true,
    val purgeRawStagingAfterMerge: Boolean = true
)
