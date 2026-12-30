package com.sniperoftdm.emberfrost.gl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage2DarkroomPreviewConfigTest {

    @Test
    fun previewDimensions_downscaleLongEdgeTo1024PreservingAspect() {
        val (pw, ph) = DarkroomRenderConfig.computePreviewDimensions(4000, 3000, 1024)
        assertEquals(1024, pw)
        assertEquals(768, ph)

        val (sw, sh) = DarkroomRenderConfig.computePreviewDimensions(640, 480, 1024)
        assertEquals(640, sw)
        assertEquals(480, sh)
    }

    @Test
    fun heavySpatialPasses_bypassedForLutOnlyEditsAndActiveWhenNonDefault() {
        val lutOnly = DarkroomRenderConfig(exposureEv = 0.5f, lutStrength = 0.8f)
        assertFalse(lutOnly.hasHeavySpatialPasses())

        val withHalation = lutOnly.copy(
            virtualGlass = VirtualGlassParams(maxBokehRadiusPx = 0f, halationStrength = 0.3f)
        )
        assertTrue(withHalation.hasHeavySpatialPasses())

        val withDehaze = lutOnly.copy(dehazeGlare = DehazeGlareParams(dehazeBeta = 0.5f))
        assertTrue(withDehaze.hasHeavySpatialPasses())
    }
}
