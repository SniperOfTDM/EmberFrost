package com.sniperoftdm.emberfrost.studio

import com.sniperoftdm.emberfrost.ml.registry.BundledCatalogSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioFlavorConfigTest {

    @Test
    fun flavorPrivacyFlag_matchesFlavorName() {
        when (BuildConfig.PRIVACY_FLAVOR) {
            "onlineHub" -> assertTrue(BuildConfig.HAS_MODEL_HUB_NETWORK)
            "offlinePure" -> assertTrue(!BuildConfig.HAS_MODEL_HUB_NETWORK)
            else -> throw AssertionError("Unexpected flavor: ${BuildConfig.PRIVACY_FLAVOR}")
        }
        assertEquals(24, BundledCatalogSnapshot.DEFAULT_MANIFEST.models.size)
    }
}
