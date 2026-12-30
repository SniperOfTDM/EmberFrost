package com.sniperoftdm.emberfrost.storage.editor

import com.sniperoftdm.emberfrost.storage.packet.Sha256Hasher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DarkroomPixelPipelineTest {

    @Test
    fun heavySpatialPassDetector_distinguishesFastLutFromHeavyPasses() {
        assertFalse(DarkroomPixelPipeline.hasHeavySpatialPasses(EditRecipe.DEFAULT))
        assertFalse(
            DarkroomPixelPipeline.hasHeavySpatialPasses(
                EditRecipe(exposureEv = 1.2f, agxContrast = 1.2f, whiteBalanceKelvin = 5200)
            )
        )
        assertTrue(
            DarkroomPixelPipeline.hasHeavySpatialPasses(
                EditRecipe(lensDna = RecipeLensDna.NOCTILUX_50_F12, maxBokehRadiusPx = 12f)
            )
        )
        assertTrue(DarkroomPixelPipeline.hasHeavySpatialPasses(EditRecipe(halationEnabled = true, halationStrength = 0.4f)))
        assertTrue(DarkroomPixelPipeline.hasHeavySpatialPasses(EditRecipe(dehazeBeta = 0.6f)))
    }

    @Test
    fun deterministicRender_producesIdenticalSha256AcrossTwoRunsAndDiffersFromSource() {
        val w = 16
        val h = 16
        val src = ByteArray(w * h * 4)
        for (i in 0 until w * h) {
            src[i * 4 + 0] = ((i * 7) and 0xFF).toByte()
            src[i * 4 + 1] = ((i * 11 + 40) and 0xFF).toByte()
            src[i * 4 + 2] = ((i * 13 + 90) and 0xFF).toByte()
            src[i * 4 + 3] = 0xFF.toByte()
        }

        val recipe = EditRecipe(
            exposureEv = 0.85f,
            agxContrast = 1.22f,
            whiteBalanceKelvin = 7800,
            vignetteStrength = 0.35f,
            hslBins = mapOf(OklabHslBin.COBALT_BLUE to HslBandShift(hueDeg = 10f, saturation = 0.3f, lightness = 0.05f))
        )

        val run1 = DarkroomPixelPipeline.renderRgba8Deterministic(src, w, h, recipe, lutSize = 17)
        val run2 = DarkroomPixelPipeline.renderRgba8Deterministic(src, w, h, recipe, lutSize = 17)

        val hashSrc = Sha256Hasher.sha256Hex(src)
        val hash1 = Sha256Hasher.sha256Hex(run1)
        val hash2 = Sha256Hasher.sha256Hex(run2)

        assertEquals("Fixed EditRecipe must yield bit-identical SHA-256 across runs", hash1, hash2)
        assertNotEquals("Edited output hash must differ from untouched source pixels", hashSrc, hash1)
    }

    @Test
    fun rgba8ToLinearRgba16f_preservesDimensionsAndAlphaOne() {
        val src = ByteArray(4 * 4 * 4) { 0x80.toByte() }
        val halfs = DarkroomPixelPipeline.rgba8ToLinearRgba16f(src, 4, 4)
        assertEquals(4 * 4 * 4, halfs.size)
        assertEquals(0x3C00.toShort(), halfs[3])
    }
}
