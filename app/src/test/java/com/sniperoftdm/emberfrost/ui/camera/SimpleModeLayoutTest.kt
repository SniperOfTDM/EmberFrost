package com.sniperoftdm.emberfrost.ui.camera

import com.sniperoftdm.emberfrost.camera.ManualCameraControlState
import com.sniperoftdm.emberfrost.camera.SensorVideoStreamCapability
import com.sniperoftdm.emberfrost.video.VideoCapabilitiesProber
import com.sniperoftdm.emberfrost.video.VideoCodecOption
import com.sniperoftdm.emberfrost.video.VideoHdrMode
import com.sniperoftdm.emberfrost.video.VideoRecordingConfig
import com.sniperoftdm.emberfrost.video.VideoResolutionPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleModeLayoutTest {

    @Test
    fun simpleModeFirstLaunchDefaults_areCleanConsumerLayout() {
        val state = ViewfinderStateReducer.initialFirstLaunchState()
        assertTrue(state.isSimpleMode)
        assertEquals(CaptureModeFamily.PHOTO, state.activeFamily)
        assertFalse("3x3 grid must be off by default on first launch", state.gridEnabled)
        assertTrue("Horizon tick must be enabled by default", state.horizonTickEnabled)

        val defaultVideo = ViewfinderFriendlyLabels.defaultSimpleVideoConfig()
        assertEquals(VideoResolutionPreset.UHD_4K, defaultVideo.resolution)
        assertEquals(30, defaultVideo.fps)
        assertEquals(VideoHdrMode.SDR_8BIT, defaultVideo.hdrMode)
    }

    @Test
    fun simpleModePhotoLayout_respectsTopBarThumbZoneAndModePillBudgets() {
        val state = ViewfinderStateReducer.initialFirstLaunchState()
        val desc = ViewfinderStateReducer.buildSimpleModeDescriptor(
            state = state,
            manualControl = ManualCameraControlState(),
            videoConfig = ViewfinderFriendlyLabels.defaultSimpleVideoConfig(),
            lensLabel = "1×",
            rollDeg = 0.5
        )

        assertTrue("Top bar must have <= 3 interactive items", desc.topBarItems.size <= 3)
        assertEquals(3, desc.topBarItems.size)
        assertTrue("Above-shutter row must have <= 4 interactive items", desc.thumbZoneItems.size <= 4)
        assertEquals(3, desc.thumbZoneItems.size)
        assertEquals(listOf("Photo", "Video", "Studio"), desc.modeFamilyPills.map { it.label })

        assertFalse("No timecode in Simple Mode", desc.showTimecode)
        assertFalse("No mic meters in Simple Mode", desc.showMicMeters)
        assertFalse("No hardware stats in Simple Mode", desc.showHardwareStats)
        assertFalse("No permanent Cinema Deck in Simple Mode", desc.showCinemaDeck)
        assertFalse("Horizon tick hidden when |roll| <= 2 deg", desc.showHorizonTick)

        // When tilted > 2 degrees, subtle horizon tick appears
        val tilted = ViewfinderStateReducer.buildSimpleModeDescriptor(
            state = state,
            manualControl = ManualCameraControlState(),
            videoConfig = ViewfinderFriendlyLabels.defaultSimpleVideoConfig(),
            lensLabel = "1×",
            rollDeg = 3.4
        )
        assertTrue("Horizon tick visible when |roll| > 2 deg", tilted.showHorizonTick)
    }

    @Test
    fun simpleModeVideoLayout_showsSingleSummaryChipAndNever8kOnPocoX7Pro() {
        val videoState = ViewfinderStateReducer.selectFamily(
            ViewfinderStateReducer.initialFirstLaunchState(),
            CaptureModeFamily.VIDEO
        )
        val defaultVideo = ViewfinderFriendlyLabels.defaultSimpleVideoConfig()
        val desc = ViewfinderStateReducer.buildSimpleModeDescriptor(
            state = videoState,
            manualControl = ManualCameraControlState(),
            videoConfig = defaultVideo,
            lensLabel = "1×",
            rollDeg = 0.0
        )

        assertEquals(1, desc.thumbZoneItems.size)
        assertEquals("HEVC · 4K · 30fps · SDR", desc.thumbZoneItems.first().label)
        assertFalse(desc.showCinemaDeck)
        assertFalse(desc.showTimecode)
        assertFalse(desc.showMicMeters)

        // Verify 8K never appears on POCO X7 Pro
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
        assertFalse(VideoResolutionPreset.UHD_8K in caps.supportedResolutions)
    }
}
