package com.sniperoftdm.emberfrost.ui.camera

import com.sniperoftdm.emberfrost.camera.EmberfrostCaptureMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModeFamilyTest {

    @Test
    fun modeCarouselHasExactlyThreeFamiliesAndNeverClipsAt360dp() {
        val state = ViewfinderStateReducer.initialFirstLaunchState()
        val desc = ViewfinderStateReducer.buildModeFamilyDescriptor(state)

        assertEquals(
            listOf(CaptureModeFamily.PHOTO, CaptureModeFamily.VIDEO, CaptureModeFamily.STUDIO),
            desc.families
        )
        assertEquals(listOf("Photo", "Video", "Studio"), desc.families.map { it.label })
        assertTrue("3-family mode strip must fit cleanly within 360dp width", desc.fitsWithoutClippingAt360dp)
    }

    @Test
    fun photoAndVideoSubModesAndStudioExposeEveryV190CaptureMode() {
        val state = ViewfinderStateReducer.initialFirstLaunchState()
        val desc = ViewfinderStateReducer.buildModeFamilyDescriptor(state)

        assertEquals(listOf("Auto", "HDR", "Night"), desc.photoSubModes.map { it.label })
        assertEquals(listOf("Standard", "Virtual ND", "Virtual GND", "Focus Stack"), desc.videoSubModes.map { it.label })

        // Verify every v1.9.0 EmberfrostCaptureMode + Cinema Video remains reachable!
        val reachablePhotoAndVideo = buildSet {
            desc.photoSubModes.forEach { add(it.captureMode) }
            desc.videoSubModes.mapNotNull { it.captureMode }.forEach { add(it) }
            desc.studioSubModes.mapNotNull { it.captureMode }.forEach { add(it) }
        }
        for (mode in EmberfrostCaptureMode.entries) {
            assertTrue("v1.9.0 capture mode ${mode.name} must remain reachable", mode in reachablePhotoAndVideo)
        }
        assertTrue("Cinema Video recorder must remain reachable in Video family", desc.videoSubModes.any { it.isVideoRecorder })
        assertTrue("Cinema Video recorder must remain reachable in Studio family", desc.studioSubModes.any { it.isVideoRecorder })
    }
}
