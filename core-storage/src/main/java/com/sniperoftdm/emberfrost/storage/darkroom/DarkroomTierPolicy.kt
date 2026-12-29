package com.sniperoftdm.emberfrost.storage.darkroom

import com.sniperoftdm.emberfrost.ml.HardwareTier

/**
 * A3 Hardware Tier stage execution policy for :darkroom jobs.
 *   UNSUPPORTED: refuses execution
 *   TIER_1 (4-6 GB): skips Depth/Seg and LLM stages; runs computational render only
 *   TIER_2 (8-<12 GB) & TIER_3 (12 GB+): runs serialized Depth/Seg -> close -> Render -> destroy EGL -> LLM -> close
 */
object DarkroomTierPolicy {

    fun shouldExecuteStage(stage: DarkroomStage, job: DarkroomJobSpec): Boolean {
        if (job.hardwareTier == HardwareTier.UNSUPPORTED) return false
        return when (stage) {
            DarkroomStage.DEPTH_SEGMENT, DarkroomStage.DEPTH_CLOSED ->
                job.hardwareTier.supportsDepthAndSeg
            DarkroomStage.LLM_LOAD, DarkroomStage.INFER, DarkroomStage.LLM_CLOSED ->
                job.hardwareTier.supportsCameraClosedLlm && job.enableMentorCritique
            else -> true
        }
    }
}
