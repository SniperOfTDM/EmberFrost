package com.sniperoftdm.emberfrost.ui.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class TapToAdjustSheetTest {

    @Test
    fun tappingEachTelemetryFieldOpensMatchingAdjustmentSheet() {
        val studio = ViewfinderStateReducer.selectFamily(
            ViewfinderStateReducer.initialFirstLaunchState(),
            CaptureModeFamily.STUDIO
        )

        val isoSheet = ViewfinderStateReducer.onTapTelemetryField(studio, StudioTelemetryField.ISO)
        assertEquals(ViewfinderSheetTarget.ISO, isoSheet.activeSheet)

        val shutterSheet = ViewfinderStateReducer.onTapTelemetryField(studio, StudioTelemetryField.SHUTTER)
        assertEquals(ViewfinderSheetTarget.SHUTTER, shutterSheet.activeSheet)

        val evSheet = ViewfinderStateReducer.onTapTelemetryField(studio, StudioTelemetryField.EV)
        assertEquals(ViewfinderSheetTarget.EV, evSheet.activeSheet)

        val wbSheet = ViewfinderStateReducer.onTapTelemetryField(studio, StudioTelemetryField.WB)
        assertEquals(ViewfinderSheetTarget.WB, wbSheet.activeSheet)

        val focusSheet = ViewfinderStateReducer.onTapTelemetryField(studio, StudioTelemetryField.FOCUS)
        assertEquals(ViewfinderSheetTarget.FOCUS, focusSheet.activeSheet)

        // Tapping same telemetry field again closes the sheet
        val toggledClosed = ViewfinderStateReducer.onTapTelemetryField(isoSheet, StudioTelemetryField.ISO)
        assertEquals(ViewfinderSheetTarget.NONE, toggledClosed.activeSheet)
    }
}
