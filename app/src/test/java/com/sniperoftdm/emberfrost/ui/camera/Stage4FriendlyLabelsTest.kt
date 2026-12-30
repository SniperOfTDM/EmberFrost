package com.sniperoftdm.emberfrost.ui.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage4FriendlyLabelsTest {

    @Test
    fun plainLanguageLabels_translateInternalSpecCodesAcrossAllScreens() {
        val codes = listOf("M1", "M2", "M3", "M4", "N1", "N2", "N3", "N4", "N5", "N6", "N7", "P1", "P4", "A1")
        for (code in codes) {
            val plain = ViewfinderFriendlyLabels.plainNameForSpecCode(code)
            assertFalse("Plain label for $code must not equal raw spec code", plain.equals(code, ignoreCase = true))
            assertTrue("Plain label for $code should be descriptive: $plain", plain.length >= 6)
        }
        assertFalse(ViewfinderFriendlyLabels.darkroomMentorHeading().contains("A1"))
        assertFalse(ViewfinderFriendlyLabels.vaultIntegrityHeading().contains("P1"))
        assertFalse(ViewfinderFriendlyLabels.astroRadarHeading().contains("N7"))
    }
}
