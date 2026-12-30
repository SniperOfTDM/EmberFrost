package com.sniperoftdm.emberfrost.storage.editor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DarkroomRecipeLutBakerTest {

    @Test
    fun identityRecipe_bakesNearIdentity33CubedLutAndIsBitDeterministic() {
        assertFalse(DarkroomRecipeLutBaker.needsColorLutBake(EditRecipe.DEFAULT))
        val lutA = DarkroomRecipeLutBaker.bakeRecipeLutRgba16f(EditRecipe.DEFAULT, lutSize = 17)
        val lutB = DarkroomRecipeLutBaker.bakeRecipeLutRgba16f(EditRecipe.DEFAULT, lutSize = 17)
        assertEquals(17 * 17 * 17 * 4, lutA.size)
        assertArrayEquals(lutA, lutB)

        val mid = DarkroomRecipeLutBaker.sampleTrilinearRgba16f(lutA, 17, 0.5f, 0.5f, 0.5f)
        assertEquals(0.5f, mid[0], 0.015f)
        assertEquals(0.5f, mid[1], 0.015f)
        assertEquals(0.5f, mid[2], 0.015f)
    }

    @Test
    fun exposureContrastCurvesAndWarmWb_visiblyShiftBakedLut() {
        val warmBoost = EditRecipe(
            exposureEv = 1.0f,
            agxContrast = 1.25f,
            whiteBalanceKelvin = 8500,
            toneCurves = ToneCurvesRecipe(
                master = listOf(ToneCurveNode(0f, 0f), ToneCurveNode(0.5f, 0.65f), ToneCurveNode(1f, 1f))
            )
        )
        assertTrue(DarkroomRecipeLutBaker.needsColorLutBake(warmBoost))
        val lut = DarkroomRecipeLutBaker.bakeRecipeLutRgba16f(warmBoost, lutSize = 17, includeExposureInLut = true)
        val mid = DarkroomRecipeLutBaker.sampleTrilinearRgba16f(lut, 17, 0.4f, 0.4f, 0.4f)
        assertTrue("Exposure + curve lift should raise midtone > 0.55, got ${mid[0]}", mid[0] > 0.55f)
        assertTrue("Warm 8500K WB must boost red above blue: R=${mid[0]} B=${mid[2]}", mid[0] > mid[2] + 0.03f)
    }
}
