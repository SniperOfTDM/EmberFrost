package com.sniperoftdm.emberfrost.storage.darkroom

import com.sniperoftdm.emberfrost.ml.HardwareTier
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DarkroomTierPolicyTest {

    @Test
    fun tier1_skipsDepthAndLlmWhileExecutingRender() {
        val job = DarkroomJobSpec("s1", File("tmp"), HardwareTier.TIER_1)
        assertTrue(DarkroomTierPolicy.shouldExecuteStage(DarkroomStage.CAMERA_CLOSED, job))
        assertFalse(DarkroomTierPolicy.shouldExecuteStage(DarkroomStage.DEPTH_SEGMENT, job))
        assertTrue(DarkroomTierPolicy.shouldExecuteStage(DarkroomStage.RENDER, job))
        assertFalse(DarkroomTierPolicy.shouldExecuteStage(DarkroomStage.LLM_LOAD, job))
        assertFalse(DarkroomTierPolicy.shouldExecuteStage(DarkroomStage.INFER, job))
    }

    @Test
    fun tier2_executesFullSerializedDepthRenderAndLlmSequence() {
        val job = DarkroomJobSpec("s2", File("tmp"), HardwareTier.TIER_2, enableMentorCritique = true)
        assertTrue(DarkroomTierPolicy.shouldExecuteStage(DarkroomStage.DEPTH_SEGMENT, job))
        assertTrue(DarkroomTierPolicy.shouldExecuteStage(DarkroomStage.RENDER, job))
        assertTrue(DarkroomTierPolicy.shouldExecuteStage(DarkroomStage.LLM_LOAD, job))
        assertTrue(DarkroomTierPolicy.shouldExecuteStage(DarkroomStage.INFER, job))
    }
}
