package com.sniperoftdm.emberfrost.ml.vision

import org.junit.Assert.assertEquals
import org.junit.Test

class VisionEmbeddingMathTest {

    @Test
    fun cosineSimilarityAndEvGuidance_matchExactSpecificationFormulas() {
        val vLive = floatArrayOf(3.0f, 4.0f, 0.0f)
        val vRef = floatArrayOf(6.0f, 8.0f, 0.0f) // Collinear => cosine sim = 1.0

        val res = VisionEmbeddingMath.evaluate(
            vLive = vLive,
            vRef = vRef,
            meanLRef = 0.50,
            meanLLive = 0.25,     // log2(0.5 / 0.25) = +1.0 EV
            meanYSubject = 0.20,
            meanYBackground = 0.80 // log2(0.2 / 0.8) = -2.0 EV backlit
        )

        assertEquals(1.0, res.cosineSimilarity, 1e-6)
        assertEquals(100.0, res.matchPct, 1e-6)
        assertEquals(1.0, res.evDelta, 1e-6)
        assertEquals(-2.0, res.backlightEv, 1e-6)

        val ortho = VisionEmbeddingMath.cosineSimilarity(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f))
        assertEquals(0.0, ortho, 1e-6)
        assertEquals(0.0, VisionEmbeddingMath.computeMatchPercent(ortho, simMin = 0.25, simMax = 0.90), 1e-6)
    }
}
