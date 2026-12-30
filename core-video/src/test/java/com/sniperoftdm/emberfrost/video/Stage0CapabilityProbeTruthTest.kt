package com.sniperoftdm.emberfrost.video

import com.sniperoftdm.emberfrost.camera.CameraCapabilitiesProbe
import com.sniperoftdm.emberfrost.camera.MtkVendorHighFpsHelper
import com.sniperoftdm.emberfrost.camera.SensorVideoStreamCapability
import com.sniperoftdm.emberfrost.camera.VideoCamera2SessionHelper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage0CapabilityProbeTruthTest {

    @Test
    fun highSpeedPathDetection_promotes4k60AndMarksSessionRequirement() {
        val standardStreams = listOf(
            SensorVideoStreamCapability(1280, 720, 60, 16_666_667L, false, "standard"),
            SensorVideoStreamCapability(1920, 1080, 60, 16_666_667L, false, "standard"),
            SensorVideoStreamCapability(3840, 2160, 30, 33_333_333L, false, "standard")
        )
        val highSpeedStreams = listOf(
            SensorVideoStreamCapability(1920, 1080, 120, 8_333_333L, true, "high_speed"),
            SensorVideoStreamCapability(3840, 2160, 60, 16_666_667L, true, "high_speed")
        )
        val codecCaps = mapOf(
            VideoResolutionPreset.HD_720P to 120,
            VideoResolutionPreset.FHD_1080P to 120,
            VideoResolutionPreset.UHD_4K to 60,
            VideoResolutionPreset.UHD_8K to 60
        )

        val effective = VideoCapabilitiesProber.intersectCapabilities(
            codec = VideoCodecOption.HEVC,
            sensorStreams = standardStreams,
            codecMaxFpsByPreset = codecCaps,
            highSpeedStreams = highSpeedStreams
        )

        assertEquals("4K60", effective.auditReport.effectiveMax.label)
        assertEquals("4K60", effective.auditReport.highSpeedMax?.label)
        assertTrue(effective.supports(VideoResolutionPreset.UHD_4K, 60))
        assertTrue(effective.requiresHighSpeedSession(VideoResolutionPreset.UHD_4K, 60))
        assertFalse(effective.requiresHighSpeedSession(VideoResolutionPreset.UHD_4K, 30))
        assertTrue(effective.requiresHighSpeedSession(VideoResolutionPreset.FHD_1080P, 120))
        assertEquals(3840 to 2160, effective.matchingHighSpeedSize(VideoResolutionPreset.UHD_4K))
        assertFalse(VideoResolutionPreset.UHD_8K in effective.supportedResolutions)
    }

    @Test
    fun minDurationZero_noLongerForces30Fps() {
        // Order: highSpeed -> camcorder -> AE max (never forced down to 30)
        assertEquals(
            120,
            CameraCapabilitiesProbe.resolveStreamMaxFps(
                minDurationNs = 0L,
                maxAeTargetFps = 60,
                highSpeedMaxFps = 120,
                camcorderMaxFps = 60
            )
        )
        assertEquals(
            60,
            CameraCapabilitiesProbe.resolveStreamMaxFps(
                minDurationNs = 0L,
                maxAeTargetFps = 30,
                highSpeedMaxFps = null,
                camcorderMaxFps = 60
            )
        )
        assertEquals(
            60,
            CameraCapabilitiesProbe.resolveStreamMaxFps(
                minDurationNs = 0L,
                maxAeTargetFps = 60,
                highSpeedMaxFps = null,
                camcorderMaxFps = null
            )
        )
    }

    @Test
    fun mtkVendorKeyParse_detects4k60AndEnforcesIntArrayPayloadAndHevcOnly() {
        val parsed = CameraCapabilitiesProbe.parseMtkHfpsMaxResolutions("1920x1080@60/3840x2160@60")
        assertEquals(2, parsed.size)
        assertEquals(1920, parsed[0].width)
        assertEquals(60, parsed[0].maxFps)
        assertEquals(3840, parsed[1].width)
        assertEquals(2160, parsed[1].height)
        assertEquals(60, parsed[1].maxFps)

        val probe = CameraCapabilitiesProbe.evaluateMtkVendorHighFps(
            availableSessionKeyNames = listOf(
                CameraCapabilitiesProbe.MTK_KEY_HFPS_MODE,
                CameraCapabilitiesProbe.MTK_KEY_HFPS_MAX_RESOLUTIONS
            ),
            availableRequestKeyNames = listOf(CameraCapabilitiesProbe.MTK_KEY_HFPS_MODE),
            hfpsMaxResolutionsRaw = "1920x1080@60/3840x2160@60"
        )
        assertTrue(probe.vendor4k60Available)
        assertTrue(probe.hasHfpsModeKey)

        // Payload MUST be int[]{1}, never Integer
        assertArrayEquals(intArrayOf(1), MtkVendorHighFpsHelper.createHfpsModePayload())
        assertTrue(MtkVendorHighFpsHelper.isEligible(true, true, "video/hevc"))
        assertFalse(MtkVendorHighFpsHelper.isEligible(true, true, "video/avc"))
        assertFalse(MtkVendorHighFpsHelper.isEligible(false, true, "video/hevc"))

        // Opt-in vendor HFPS unlocks 4K60 only for HEVC when enabled
        val std4k30 = listOf(SensorVideoStreamCapability(3840, 2160, 30))
        val codec4k60 = mapOf(VideoResolutionPreset.UHD_4K to 60)
        val withoutOptIn = VideoCapabilitiesProber.intersectCapabilities(
            codec = VideoCodecOption.HEVC,
            sensorStreams = std4k30,
            codecMaxFpsByPreset = codec4k60,
            vendor4k60Available = true,
            enableVendorHighFps = false
        )
        assertEquals("4K30", withoutOptIn.auditReport.effectiveMax.label)
        assertTrue(withoutOptIn.auditReport.vendor4k60Available)

        val withOptIn = VideoCapabilitiesProber.intersectCapabilities(
            codec = VideoCodecOption.HEVC,
            sensorStreams = std4k30,
            codecMaxFpsByPreset = codec4k60,
            vendor4k60Available = true,
            enableVendorHighFps = true
        )
        assertEquals("4K60", withOptIn.auditReport.effectiveMax.label)
    }

    @Test
    fun no8kUnlessBothSensorAndCodecAgree() {
        val sensor8k = listOf(
            SensorVideoStreamCapability(3840, 2160, 60),
            SensorVideoStreamCapability(7680, 4320, 30)
        )
        val codec4kOnly = mapOf(
            VideoResolutionPreset.UHD_4K to 60
        )
        val sensorOnly8k = VideoCapabilitiesProber.intersectCapabilities(
            codec = VideoCodecOption.HEVC,
            sensorStreams = sensor8k,
            codecMaxFpsByPreset = codec4kOnly
        )
        assertFalse(VideoResolutionPreset.UHD_8K in sensorOnly8k.supportedResolutions)
        assertEquals("4K60", sensorOnly8k.auditReport.effectiveMax.label)

        val sensor4kOnly = listOf(SensorVideoStreamCapability(3840, 2160, 60))
        val codec8k = mapOf(
            VideoResolutionPreset.UHD_4K to 60,
            VideoResolutionPreset.UHD_8K to 30
        )
        val codecOnly8k = VideoCapabilitiesProber.intersectCapabilities(
            codec = VideoCodecOption.HEVC,
            sensorStreams = sensor4kOnly,
            codecMaxFpsByPreset = codec8k
        )
        assertFalse(VideoResolutionPreset.UHD_8K in codecOnly8k.supportedResolutions)

        val both8k = VideoCapabilitiesProber.intersectCapabilities(
            codec = VideoCodecOption.HEVC,
            sensorStreams = sensor8k,
            codecMaxFpsByPreset = codec8k
        )
        assertTrue(VideoResolutionPreset.UHD_8K in both8k.supportedResolutions)
        assertEquals("8K30", both8k.auditReport.effectiveMax.label)
    }

    @Test
    fun highSpeedSizeEnforcement_downgradesWhenSizeAbsent() {
        val hs = listOf(SensorVideoStreamCapability(1920, 1080, 120, requiresHighSpeedSession = true))
        assertNotNull(VideoCamera2SessionHelper.resolveHighSpeedMatchingSize(1920, 1080, 120, hs))
        assertNull(VideoCamera2SessionHelper.resolveHighSpeedMatchingSize(3840, 2160, 60, hs))
    }
}
