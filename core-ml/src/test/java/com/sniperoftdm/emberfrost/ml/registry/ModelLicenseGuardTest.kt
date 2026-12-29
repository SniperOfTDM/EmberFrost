package com.sniperoftdm.emberfrost.ml.registry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelLicenseGuardTest {

    @Test
    fun mobileClip2OrResearchOnlyWeights_areStrictlyBlocked() {
        val mobileClip = ModelManifestEntry(
            id = "mobileclip2_s0",
            role = ModelRole.VISION_EMBEDDER,
            fileName = "mobileclip2_s0.tflite",
            spdxLicense = "AMLR-Research-Only",
            sha256 = "abc"
        )
        val verdict = ModelLicenseGuard.verify(mobileClip)
        assertFalse(verdict.isApproved)
        assertEquals(ModelLicenseStatus.REJECTED_RESEARCH_ONLY, verdict.status)

        val ccByNc = ModelManifestEntry(
            id = "custom_embedder",
            role = ModelRole.VISION_EMBEDDER,
            fileName = "embedder.tflite",
            spdxLicense = "CC-BY-NC-4.0",
            sha256 = "abc"
        )
        assertFalse(ModelLicenseGuard.verify(ccByNc).isApproved)
    }

    @Test
    fun apache2VisionEmbedderAndGemma4Terms_areApproved() {
        val siglip = ModelManifestEntry(
            id = "siglip_so400m_patch14",
            role = ModelRole.VISION_EMBEDDER,
            fileName = "siglip_apache2.tflite",
            spdxLicense = "Apache-2.0",
            sha256 = "abc"
        )
        assertTrue(ModelLicenseGuard.verify(siglip).isApproved)

        val gemma = ModelManifestEntry(
            id = "gemma_4_e2b_it",
            role = ModelRole.GEMMA_4_E2B_MENTOR,
            fileName = "gemma-4-E2B-it.litertlm",
            spdxLicense = "Gemma-Terms",
            sha256 = "def"
        )
        assertTrue(ModelLicenseGuard.verify(gemma).isApproved)

        // Gemma-Terms is ONLY permitted for GEMMA_4_E2B_MENTOR, not vision embedders
        val misassigned = gemma.copy(role = ModelRole.VISION_EMBEDDER)
        assertFalse(ModelLicenseGuard.verify(misassigned).isApproved)
    }
}
