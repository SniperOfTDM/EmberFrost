package com.sniperoftdm.emberfrost.gl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoMonitoringMathTest {

    @Test
    fun anamorphic2xWith239Guide_computesPreDesqueezeCropAndPostDesqueezePillarbox() {
        // 16:9 sensor (1.7778) x 2.0x anamorphic = 3.5556 displayed full aspect
        // Extracting 2.39:1 cinema scope requires horizontal pillarbox (width = 2.39 / 3.5556 ~= 0.672, height = 1.0)
        // and pre-desqueeze sensor crop ratio = 2.39 / 2.0 = 1.195
        val rect = VideoMonitoringMath.computePostDesqueezeGuideRect(
            sensorAspectWidthOverHeight = 16f / 9f,
            desqueezeFactor = AnamorphicDesqueeze.DESQUEEZE_200.factor,
            targetGuideAspectWidthOverHeight = 2.39f
        )
        assertEquals(1.0f, rect.height, 1e-4f)
        assertEquals(2.39f / (32f / 9f), rect.width, 1e-3f)
        assertEquals(1.195f, rect.preDesqueezeSensorCropRatio, 1e-3f)
        assertTrue(rect.left > 0.15f && rect.right < 0.85f)
    }

    @Test
    fun standard16x9With239Guide_computesVerticalLetterbox() {
        val rect = VideoMonitoringMath.computePostDesqueezeGuideRect(
            sensorAspectWidthOverHeight = 16f / 9f,
            desqueezeFactor = AnamorphicDesqueeze.OFF.factor,
            targetGuideAspectWidthOverHeight = 2.39f
        )
        assertEquals(1.0f, rect.width, 1e-4f)
        assertEquals((16f / 9f) / 2.39f, rect.height, 1e-3f)
        assertTrue(rect.top > 0.1f && rect.bottom < 0.9f)
    }

    @Test
    fun logPreviewProfiles_exposeHonestHlgSdrBadge() {
        assertEquals("HDR Active · SDR Preview", LogPreviewProfile.HLG10_TO_SDR.badgeText)
        assertEquals(1, LogPreviewProfile.HLG10_TO_SDR.shaderId)
        assertEquals(null, LogPreviewProfile.REC709_NONE.badgeText)
    }
}
