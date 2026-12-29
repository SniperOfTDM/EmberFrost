package com.sniperoftdm.emberfrost.storage.integrity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrustEnvironmentCheckerTest {

    @Test
    fun cleanLockedHardwareDevice_reportsHardwareBackedTrust() {
        val eval = TrustEnvironmentChecker.evaluate(
            TrustEnvironmentSnapshot(
                buildTags = "release-keys",
                suBinaryDetected = false,
                verifiedBootState = "green",
                flashLocked = "1",
                debuggableProperty = "0",
                keystoreHardwareBacked = true
            )
        )
        assertEquals(TrustLevel.HARDWARE_BACKED, eval.trustLevel)
        assertTrue(eval.warnings.isEmpty())
    }

    @Test
    fun unlockedBootloaderOrRootIndicators_flagLowerTrust() {
        val eval = TrustEnvironmentChecker.evaluate(
            TrustEnvironmentSnapshot(
                buildTags = "test-keys",
                suBinaryDetected = true,
                verifiedBootState = "orange",
                flashLocked = "0",
                debuggableProperty = "0",
                keystoreHardwareBacked = true
            )
        )
        assertEquals(TrustLevel.LOWER_TRUST, eval.trustLevel)
        assertTrue(eval.warnings.contains(TrustWarning.SU_BINARY_PRESENT))
        assertTrue(eval.warnings.contains(TrustWarning.UNLOCKED_BOOTLOADER))
        assertTrue(eval.warnings.contains(TrustWarning.VERIFIED_BOOT_NOT_GREEN))
        assertTrue(eval.warnings.contains(TrustWarning.TEST_KEYS_BUILD))
    }
}
