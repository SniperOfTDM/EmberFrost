package com.sniperoftdm.emberfrost.gl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlOverhaulUnitTest {

    @Test
    fun falseColorIreZones_coverEntireZeroToOneRangeWithCinemaTargets() {
        assertEquals(FalseColorIreZone.CRUSHED_VIOLET, FalseColorIreZone.classifyLuma01(0.0f))
        assertEquals(FalseColorIreZone.DEEP_SHADOW_BLUE, FalseColorIreZone.classifyLuma01(0.05f))
        assertEquals(FalseColorIreZone.SHADOW_CYAN, FalseColorIreZone.classifyLuma01(0.18f))
        assertEquals(FalseColorIreZone.LOWER_MID_SLATE, FalseColorIreZone.classifyLuma01(0.32f))
        assertEquals(FalseColorIreZone.MID_GRAY_GREEN, FalseColorIreZone.classifyLuma01(0.45f))
        assertEquals(FalseColorIreZone.UPPER_MID_GRAY, FalseColorIreZone.classifyLuma01(0.52f))
        assertEquals(FalseColorIreZone.SKIN_PINK, FalseColorIreZone.classifyLuma01(0.64f))
        assertEquals(FalseColorIreZone.BRIGHT_MID_LIGHT, FalseColorIreZone.classifyLuma01(0.76f))
        assertEquals(FalseColorIreZone.HIGH_WARN_YELLOW, FalseColorIreZone.classifyLuma01(0.88f))
        assertEquals(FalseColorIreZone.NEAR_CLIP_ORANGE, FalseColorIreZone.classifyLuma01(0.95f))
        assertEquals(FalseColorIreZone.CLIPPED_RED, FalseColorIreZone.classifyLuma01(0.99f))
        assertEquals(11, FalseColorIreZone.entries.size)
    }

    @Test
    fun darkroomRenderConfig_describesActiveNodesAndTileBudgetAccurately() {
        val neutral = DarkroomRenderConfig()
        val nodes = neutral.describePipelineNodes(width = 4000, height = 3000)
        assertEquals(7, nodes.size)

        // 4000/256 = 16 cols, 3000/256 = 12 rows => 192 tiles of 256x256
        val inputNode = nodes.first { it.stage == DarkroomNodeStage.LINEAR_INPUT }
        assertTrue(inputNode.isActive)
        assertEquals(192, inputNode.tileCount256)

        val n4 = nodes.first { it.stage == DarkroomNodeStage.N4_DEHAZE_GLARE }
        assertFalse(n4.isActive)
        assertEquals(0, n4.tileCount256)

        val agx = nodes.first { it.stage == DarkroomNodeStage.N5_AGX_TONEMAP }
        assertTrue(agx.isActive)
        assertEquals(192, agx.tileCount256)

        val fullLut = ShortArray(33 * 33 * 33 * 4)
        val full = DarkroomRenderConfig(
            exposureEv = 0.75f,
            dehazeGlare = DehazeGlareParams(dehazeBeta = 0.8f, softwareGlareSuppression = 0.5f),
            virtualGlass = VirtualGlassParams(
                lensProfile = OpticalLensProfile.HELIOS_44_2_SWIRL,
                maxBokehRadiusPx = 16f,
                halationStrength = 0.35f,
                keyIntensity = 0.9f
            ),
            lutStrength = 0.85f,
            lutSize = 33,
            lutRgba16f = fullLut
        )
        val fullNodes = full.describePipelineNodes(2048, 1536)
        assertTrue(fullNodes.all { it.isActive })
        assertTrue(fullNodes.all { it.tileCount256 == 48 }) // 8 x 6 tiles
    }

    @Test
    fun focusPeakingColors_haveUniqueShaderIdsAndNormalizedRgb() {
        val ids = FocusPeakingColor.entries.map { it.shaderId }.toSet()
        assertEquals(5, ids.size)
        for (c in FocusPeakingColor.entries) {
            assertTrue(c.r in 0f..1f && c.g in 0f..1f && c.b in 0f..1f)
        }
    }
}
