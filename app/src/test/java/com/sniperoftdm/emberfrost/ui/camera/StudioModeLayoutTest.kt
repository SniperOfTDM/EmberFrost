package com.sniperoftdm.emberfrost.ui.camera

import com.sniperoftdm.emberfrost.camera.ExposurePriorityMode
import com.sniperoftdm.emberfrost.camera.ManualCameraControlState
import com.sniperoftdm.emberfrost.camera.VideoExposureControlState
import com.sniperoftdm.emberfrost.gl.AnamorphicDesqueeze
import com.sniperoftdm.emberfrost.video.VideoRecordingConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioModeLayoutTest {

    @Test
    fun studioModeUsesTapToAdjustTelemetryAndNoPermanentSixPillRow() {
        val studioState = ViewfinderStateReducer.selectFamily(
            ViewfinderStateReducer.initialFirstLaunchState(),
            CaptureModeFamily.STUDIO
        )
        val desc = ViewfinderStateReducer.buildStudioModeDescriptor(
            state = studioState,
            manualControl = ManualCameraControlState(),
            lastIso = 12110,
            lastExposureNs = 71_428_571L,
            videoConfig = VideoRecordingConfig(),
            videoControl = VideoExposureControlState(),
            desqueeze = AnamorphicDesqueeze.OFF
        )

        assertEquals(5, desc.telemetryItems.size)
        assertFalse("Permanent 6-pill manual row must be removed", desc.hasPermanentSixPillManualRow)
        assertTrue("No active override chips when all Auto", desc.activeOverrideChips.isEmpty())
        assertFalse("Reset all hidden when all Auto", desc.showResetAllChip)
        assertFalse("Cinema Video Deck must NOT be a permanent 25-chip grid", desc.isPermanent25ChipCinemaGrid)
        assertEquals(4, desc.cinemaSummaryChips.size)
        assertEquals(
            listOf(StudioBottomDrawerTab.MONITOR, StudioBottomDrawerTab.FORMAT, StudioBottomDrawerTab.DIAGNOSTICS),
            desc.drawerTabs
        )
    }

    @Test
    fun activeOverrideChipsReflectManualSettingsAndResetAllClearsEveryOverride() {
        val manual = ManualCameraControlState(
            exposureMode = ExposurePriorityMode.FULL_MANUAL,
            manualIso = 12110,
            manualExposureNs = 8_333_333L,
            manualKelvin = 5600,
            manualFocusDiopters = 0.4f,
            aeLocked = true
        )
        val studioState = ViewfinderStateReducer.selectFamily(
            ViewfinderStateReducer.initialFirstLaunchState(),
            CaptureModeFamily.STUDIO
        )
        val desc = ViewfinderStateReducer.buildStudioModeDescriptor(
            state = studioState,
            manualControl = manual,
            lastIso = 100,
            lastExposureNs = 10_000_000L,
            videoConfig = VideoRecordingConfig(),
            videoControl = VideoExposureControlState(),
            desqueeze = AnamorphicDesqueeze.OFF
        )

        assertEquals(4, desc.activeOverrideChips.size)
        assertTrue(desc.activeOverrideChips.any { it.label == "ISO 12110 ✕" })
        assertTrue(desc.activeOverrideChips.any { it.label == "WB 5600K ✕" })
        assertTrue(desc.activeOverrideChips.any { it.label == "MF 2.5m ✕" })
        assertTrue(desc.showResetAllChip)

        // Single chip clear removes only that override
        val afterClearIso = ViewfinderStateReducer.clearOverride(manual, ManualOverrideKind.ISO)
        assertEquals(null, afterClearIso.manualIso)
        assertEquals(5600, afterClearIso.manualKelvin)

        // Reset all clears every override + AE lock
        val reset = ViewfinderStateReducer.resetAllOverrides(manual)
        assertTrue(ViewfinderStateReducer.buildActiveOverrideChips(reset).isEmpty())
        assertFalse(reset.aeLocked)
        assertEquals(ExposurePriorityMode.AUTO, reset.exposureMode)
    }
}
