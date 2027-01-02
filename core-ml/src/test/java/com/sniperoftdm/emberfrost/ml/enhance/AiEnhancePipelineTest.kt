package com.sniperoftdm.emberfrost.ml.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiEnhancePipelineTest {

    @Test
    fun zeroIntensity_returnsExactIdentity_andAllProfilesStayBounded() {
        val w = 80
        val h = 60
        val darkScene = FloatArray(w * h * 3) { idx ->
            when (idx % 3) {
                0 -> 0.18f
                1 -> 0.14f
                else -> 0.11f
            }
        }

        val zeroRes = AiEnhancePipeline.processRgbFloat(
            rgbInput = darkScene,
            width = w,
            height = h,
            config = AiEnhanceConfig.forProfile(AiEnhanceProfile.AUTO_STUDIO).copy(masterIntensity = 0f)
        )
        assertTrue(darkScene.contentEquals(zeroRes.outputRgb))

        for (profile in AiEnhanceProfile.entries) {
            val res = AiEnhancePipeline.processRgbFloat(
                rgbInput = darkScene,
                width = w,
                height = h,
                config = AiEnhanceConfig.forProfile(profile),
                tileSizePx = 64
            )
            assertEquals(darkScene.size, res.outputRgb.size)
            assertTrue(res.outputRgb.all { it in 0f..1f && !it.isNaN() })
            assertFalse(res.anyLocalAiModelUsed)
        }

        // Night Rescue should measurably lift dark shadow luma without clipping
        val nightRes = AiEnhancePipeline.processRgbFloat(
            rgbInput = darkScene,
            width = w,
            height = h,
            config = AiEnhanceConfig.forProfile(AiEnhanceProfile.NIGHT_RESCUE),
            tileSizePx = 64
        )
        assertTrue(nightRes.outputRgb.average() > darkScene.average() + 0.03)
    }

    @Test
    fun localAiHook_recordsModelProvenanceAccurately() {
        val w = 64
        val h = 64
        val img = FloatArray(w * h * 3) { 0.35f }
        val res = AiEnhancePipeline.processRgbFloat(
            rgbInput = img,
            width = w,
            height = h,
            config = AiEnhanceConfig.forProfile(AiEnhanceProfile.NATURAL_CLEAN),
            tileSizePx = 64,
            localDenoiseTileHook = { tile, _, _ -> tile.copyOf() to "nafnet-sidd-w32-int8" }
        )
        assertTrue(res.anyLocalAiModelUsed)
        assertEquals("nafnet-sidd-w32-int8", res.provenance.first { it.stageName == "denoise" }.modelId)
    }
}
