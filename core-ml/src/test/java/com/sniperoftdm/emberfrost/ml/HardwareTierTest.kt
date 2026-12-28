package com.sniperoftdm.emberfrost.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareTierTest {

    private val gb = 1024L * 1024L * 1024L

    @Test
    fun hardwareTiers_classifyMarketedRamAccurately() {
        assertEquals(HardwareTier.UNSUPPORTED, HardwareTierDetector.classifyFromBytes((2.8 * gb).toLong()).tier)
        assertEquals(HardwareTier.TIER_1, HardwareTierDetector.classifyFromBytes((3.7 * gb).toLong()).tier)
        assertEquals(HardwareTier.TIER_1, HardwareTierDetector.classifyFromBytes((5.6 * gb).toLong()).tier)
        assertEquals(HardwareTier.TIER_2, HardwareTierDetector.classifyFromBytes((7.5 * gb).toLong()).tier)

        val tier3Unverified = HardwareTierDetector.classifyFromBytes((11.4 * gb).toLong(), liveAiVerifiedOnDevice = false)
        assertEquals(HardwareTier.TIER_3, tier3Unverified.tier)
        assertFalse(tier3Unverified.liveAiVerifiedOnDevice)

        val tier3Verified = HardwareTierDetector.classifyFromBytes((11.4 * gb).toLong(), liveAiVerifiedOnDevice = true)
        assertTrue(tier3Verified.liveAiVerifiedOnDevice)
    }
}
