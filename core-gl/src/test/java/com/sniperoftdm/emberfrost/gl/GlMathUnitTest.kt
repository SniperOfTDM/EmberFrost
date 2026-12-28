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
}
