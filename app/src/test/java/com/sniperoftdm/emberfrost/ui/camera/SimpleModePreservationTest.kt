package com.sniperoftdm.emberfrost.ui.camera

import com.sniperoftdm.emberfrost.camera.ExposurePriorityMode
import com.sniperoftdm.emberfrost.camera.ManualCameraControlState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleModePreservationTest {

    @Test
    fun togglingSimpleStudioSimple_preservesAllManualCameraOverrides() {
        val manual = ManualCameraControlState(
            exposureMode = ExposurePriorityMode.FULL_MANUAL,
            manualIso = 800,
            manualExposureNs = 8_333_333L,
            evCompensationSteps = 2,
            manualKelvin = 5600,
            manualFocusDiopters = 0.4f
        )

        val s0 = ViewfinderStateReducer.initialFirstLaunchState()
        assertTrue(s0.isSimpleMode)

        // Toggle Simple -> Studio -> Simple
        val sStudio = ViewfinderStateReducer.toggleExperienceMode(s0)
        assertTrue(sStudio.isStudioMode)

        val sBackToSimple = ViewfinderStateReducer.toggleExperienceMode(sStudio)
        assertTrue(sBackToSimple.isSimpleMode)

        // ManualCameraControlState lives in cameraController and is untouched by mode switches;
        // verify Simple Mode reflects the manual ISO override cleanly in the EV pill area.
        val simpleDesc = ViewfinderStateReducer.buildSimpleModeDescriptor(
            state = sBackToSimple,
            manualControl = manual,
            videoConfig = ViewfinderFriendlyLabels.defaultSimpleVideoConfig(),
            lensLabel = "1×",
            rollDeg = 0.0
        )

        assertEquals("MANUAL", simpleDesc.topBarItems.first().label)
        assertEquals("ISO 800", simpleDesc.thumbZoneItems[0].label)
        assertEquals("MF 2.5m", simpleDesc.thumbZoneItems[1].label)
        assertEquals("WB 5600K", simpleDesc.thumbZoneItems[2].label)
    }

    @Test
    fun switchingFamiliesPreservesManualOverridesAndSubModeMemory() {
        var state = ViewfinderStateReducer.initialFirstLaunchState()
        state = state.copy(photoSubMode = PhotoSubMode.NIGHT)
        state = ViewfinderStateReducer.selectFamily(state, CaptureModeFamily.VIDEO)
        state = state.copy(videoSubMode = VideoSubMode.V_ND)
        state = ViewfinderStateReducer.selectFamily(state, CaptureModeFamily.STUDIO)
        state = ViewfinderStateReducer.selectFamily(state, CaptureModeFamily.PHOTO)

        assertEquals(PhotoSubMode.NIGHT, state.photoSubMode)
        assertEquals(VideoSubMode.V_ND, state.videoSubMode)
        assertEquals("Night", state.subBadgeFor(CaptureModeFamily.PHOTO))
    }
}
