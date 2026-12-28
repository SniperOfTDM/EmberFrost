package com.sniperoftdm.emberfrost.gl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlMathUnitTest {

    @Test
    fun agxTonemap_isMonotonicAndConvergesBrightEmbersSmoothlyToWarmWhite() {
        var prev = -1.0
        for (ev in -8..6) {
            val v = Math.pow(2.0, ev.toDouble())
            val out = AgxReferenceMath.tonemapLinearToSrgb(v, v, v)
            assertTrue("Non-monotonic neutral ramp at EV=$ev", out.r >= prev)
            assertEquals(out.r, out.g, 0.015)
            assertEquals(out.g, out.b, 0.015)
            prev = out.r
        }

        // Intense pure-red ember (R=20.0, G=0.5, B=0.0): AgX inset must rotate highlights smoothly
        // toward warm white instead of clipping hard to neon (1, 0, 0).
        val ember = AgxReferenceMath.tonemapLinearToSrgb(20.0, 0.5, 0.0)
        assertTrue("Ember highlight should remain red-dominant", ember.r > ember.g && ember.g > ember.b)
        assertTrue("Ember highlight should roll off into warm white (G > 0.65)", ember.g > 0.65)
        assertTrue("Ember highlight should have smooth blue lift (B > 0.45)", ember.b > 0.45)
    }

    @Test
    fun tiledExecutor_partitionsExactAreaWithZeroOverlap() {
        val w = 4000
        val h = 3000
        val tiles = TiledGlExecutor.partitionTiles(w, h, tileSize = 256)
        assertTrue(tiles.isNotEmpty())
        val coveredArea = tiles.sumOf { it.width.toLong() * it.height.toLong() }
        assertEquals(w.toLong() * h.toLong(), coveredArea)
        assertTrue(tiles.all { it.width in 1..256 && it.height in 1..256 })
    }

    @Test
    fun n4DehazeAndSoftwareGlareSuppression_behavePhysicallyAndHonestyLabelIsMaintained() {
        // Honesty rule: label must never claim physical CPL
        assertTrue(!DehazeGlareParams.FEATURE_LABEL.contains("CPL", ignoreCase = true))

        // Koschmieder dehaze: distant hazy pixel (d_rel = 0.0 -> z_rel = 1.0) recovers contrast toward scene radiance
        val atm = doubleArrayOf(0.8, 0.85, 0.9)
        val hazyFar = doubleArrayOf(0.55, 0.60, 0.65)
        val dehazedFar = OpticalShaderReferenceMath.applyKoschmiederDehaze(hazyFar, atm, dRel = 0.0, beta = 0.8)
        val dehazedNear = OpticalShaderReferenceMath.applyKoschmiederDehaze(hazyFar, atm, dRel = 1.0, beta = 0.8)
        // Near object (z_rel = 0) should be untouched (t = 1.0)
        assertEquals(hazyFar[0], dehazedNear[0], 1e-6)
        // Far hazy object darkens back below atmospheric haze veil
        assertTrue(dehazedFar[0] < hazyFar[0])

        // Software specular glare suppression reduces bright achromatic water glare while sparing saturated foliage
        val brightGlare = doubleArrayOf(0.92, 0.90, 0.89)
        val suppressed = OpticalShaderReferenceMath.applySoftwareSpecularGlareSuppression(
            brightGlare, waterPlusFoliageMask = 1.0, kGlare = 0.8
        )
        assertTrue(suppressed[0] < brightGlare[0] - 0.3)

        val saturatedLeaf = doubleArrayOf(0.10, 0.45, 0.08)
        val leafOut = OpticalShaderReferenceMath.applySoftwareSpecularGlareSuppression(
            saturatedLeaf, waterPlusFoliageMask = 1.0, kGlare = 1.0
        )
        assertEquals(saturatedLeaf[1], leafOut[1], 1e-6)
    }

    @Test
    fun m4FilmGrainEnvelope_peaksAtMidtonesAndVanishesAtExtremes() {
        assertEquals(0.0, OpticalShaderReferenceMath.luminanceZonedGrainEnvelope(0.0), 1e-9)
        assertEquals(1.0, OpticalShaderReferenceMath.luminanceZonedGrainEnvelope(0.5), 1e-9)
        assertEquals(0.0, OpticalShaderReferenceMath.luminanceZonedGrainEnvelope(1.0), 1e-9)
    }

    @Test
    fun lutUploadValidation_enforcesSizeBoundsAndExactBufferLength() {
        assertTrue(PreviewLutRenderer.isValidLutUpload(33 * 33 * 33 * 4, 33))
        assertTrue(PreviewLutRenderer.isValidLutUpload(2 * 2 * 2 * 4, 2))
        assertTrue(PreviewLutRenderer.isValidLutUpload(129 * 129 * 129 * 4, 129))

        // Out-of-range LUT sizes rejected
        assertTrue(!PreviewLutRenderer.isValidLutUpload(4, 1))
        assertTrue(!PreviewLutRenderer.isValidLutUpload(0, 0))
        assertTrue(!PreviewLutRenderer.isValidLutUpload(130 * 130 * 130 * 4, 130))
        assertTrue(!PreviewLutRenderer.isValidLutUpload(100, 10000))

        // Mismatched buffer lengths rejected
        assertTrue(!PreviewLutRenderer.isValidLutUpload(33 * 33 * 33 * 4 - 1, 33))
        assertTrue(!PreviewLutRenderer.isValidLutUpload(33 * 33 * 33 * 3, 33))
    }
}
