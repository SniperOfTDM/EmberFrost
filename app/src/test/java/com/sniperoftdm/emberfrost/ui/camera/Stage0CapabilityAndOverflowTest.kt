package com.sniperoftdm.emberfrost.ui.camera

import com.sniperoftdm.emberfrost.camera.ManualCameraControlState
import com.sniperoftdm.emberfrost.camera.SensorVideoStreamCapability
import com.sniperoftdm.emberfrost.video.VideoCapabilitiesProber
import com.sniperoftdm.emberfrost.video.VideoCodecOption
import com.sniperoftdm.emberfrost.video.VideoRecordingConfig
import com.sniperoftdm.emberfrost.video.VideoResolutionPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage0CapabilityAndOverflowTest {

    @Test
    fun pocoX7ProSensorCapsAt4k60_8kNeverVisibleInSupportedResolutions() {
        val pocoSensor = listOf(
            SensorVideoStreamCapability(1280, 720, 60),
            SensorVideoStreamCapability(1920, 1080, 60),
            SensorVideoStreamCapability(3840, 2160, 60)
        )
        val hevcAdvert = mapOf(
            VideoResolutionPreset.HD_720P to 120,
            VideoResolutionPreset.FHD_1080P to 120,
            VideoResolutionPreset.UHD_4K to 120,
            VideoResolutionPreset.UHD_8K to 120
        )

        val caps = VideoCapabilitiesProber.intersectCapabilities(VideoCodecOption.HEVC, pocoSensor, hevcAdvert)
        assertEquals("4K60", caps.auditReport.effectiveMax.label)
        assertFalse(VideoResolutionPreset.UHD_8K in caps.supportedResolutions)
        assertFalse(120 in caps.supportedFpsFor(VideoResolutionPreset.UHD_4K))
    }

    @Test
    fun chipRowsFitWithin360dpWithoutHorizontalClipping() {
        val state = ViewfinderStateReducer.initialFirstLaunchState()
        val simple = ViewfinderStateReducer.buildSimpleModeDescriptor(
            state = state,
            manualControl = ManualCameraControlState(),
            videoConfig = VideoRecordingConfig(),
            lensLabel = "1×",
            rollDeg = 0.0
        )

        assertTrue(
            ViewfinderAccessibilitySpec.rowFitsWithinWidth(
                itemWidthsDp = simple.topBarItems.map { it.estimatedWidthDp },
                spacingDp = 8,
                horizontalPaddingDp = 24,
                viewportWidthDp = 360
            )
        )
        assertTrue(
            ViewfinderAccessibilitySpec.rowFitsWithinWidth(
                itemWidthsDp = simple.thumbZoneItems.map { it.estimatedWidthDp },
                spacingDp = 8,
                horizontalPaddingDp = 24,
                viewportWidthDp = 360
            )
        )
        assertTrue(
            ViewfinderAccessibilitySpec.rowFitsWithinWidth(
                itemWidthsDp = simple.modeFamilyPills.map { it.estimatedWidthDp },
                spacingDp = 8,
                horizontalPaddingDp = 24,
                viewportWidthDp = 360
            )
        )
        assertFalse("Hardware stats must not be visible on main viewfinder", simple.showHardwareStats)
    }
}
