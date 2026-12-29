package com.sniperoftdm.emberfrost.ml.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DepthAndMaskNormalizationTest {

    @Test
    fun depthNormalization_mapsArbitraryInverseDepthToUnitInterval() {
        val norm = DepthEstimator.normalizeToUnitInverseDepth(floatArrayOf(-5.0f, 0.0f, 15.0f))
        assertEquals(0.0f, norm[0], 1e-6f)
        assertEquals(0.25f, norm[1], 1e-6f)
        assertEquals(1.0f, norm[2], 1e-6f)
    }

    @Test
    fun semanticSoftmax_sumsToOneAcrossAllFiveClassesPerPixel() {
        val logits = floatArrayOf(
            3.0f, 0.0f, -1.0f, -2.0f, -3.0f, // Sky dominant
            -2.0f, 0.0f, 4.0f, -1.0f, 0.5f   // Skin dominant
        )
        val bundle = SemanticMaskBundle.fromInterleavedLogits(logits, width = 2, height = 1)
        assertTrue(bundle.sky[0] > 0.9f)
        assertTrue(bundle.skin[1] > 0.9f)

        for (i in 0..1) {
            val sum = bundle.sky[i] + bundle.water[i] + bundle.skin[i] + bundle.foliage[i] + bundle.structure[i]
            assertEquals(1.0f, sum, 1e-5f)
        }
    }
}
