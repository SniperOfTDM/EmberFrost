package com.sniperoftdm.emberfrost.ui.camera

import com.sniperoftdm.emberfrost.video.VideoRecordTransportState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaModeTest {

    @Test
    fun recActiveShowsTallyTimecodeAndVu_storageHiddenAbove20Percent() {
        val activePlentyStorage = ViewfinderStateReducer.buildCinemaHudDescriptor(
            transportState = VideoRecordTransportState.RECORDING,
            storageFreeFraction = 0.62f,
            showStorageCountdownToggle = false,
            hudHidden = false
        )

        assertTrue(activePlentyStorage.isRecordingActive)
        assertTrue(activePlentyStorage.showRecTally)
        assertTrue(activePlentyStorage.showTimecode)
        assertTrue(activePlentyStorage.showVuMeters)
        assertFalse("Storage countdown hidden when free space > 20%", activePlentyStorage.showStorageCountdown)

        val lowStorage = ViewfinderStateReducer.buildCinemaHudDescriptor(
            transportState = VideoRecordTransportState.RECORDING,
            storageFreeFraction = 0.14f,
            showStorageCountdownToggle = false,
            hudHidden = false
        )
        assertTrue("Storage countdown shown when free space < 20%", lowStorage.showStorageCountdown)

        val userToggledStorage = ViewfinderStateReducer.buildCinemaHudDescriptor(
            transportState = VideoRecordTransportState.RECORDING,
            storageFreeFraction = 0.80f,
            showStorageCountdownToggle = true,
            hudHidden = false
        )
        assertTrue("Storage countdown shown when user toggles it", userToggledStorage.showStorageCountdown)
    }

    @Test
    fun swipeDownDuringRecHidesExtraHudButKeepsRecTallyAndTimecode() {
        val hiddenDuringRec = ViewfinderStateReducer.buildCinemaHudDescriptor(
            transportState = VideoRecordTransportState.RECORDING,
            storageFreeFraction = 0.12f,
            showStorageCountdownToggle = true,
            hudHidden = true
        )

        assertTrue(hiddenDuringRec.showRecTally)
        assertTrue(hiddenDuringRec.showTimecode)
        assertFalse("Extra VU meters hidden when HUD swiped down", hiddenDuringRec.showVuMeters)
        assertFalse("Extra Pause/Marker buttons hidden when HUD swiped down", hiddenDuringRec.showPauseAndMarker)
    }

    @Test
    fun recInactiveReturnsToCompactVideoState() {
        val idle = ViewfinderStateReducer.buildCinemaHudDescriptor(
            transportState = VideoRecordTransportState.IDLE,
            storageFreeFraction = 0.50f,
            showStorageCountdownToggle = false,
            hudHidden = false
        )

        assertFalse(idle.isRecordingActive)
        assertFalse(idle.showRecTally)
        assertFalse(idle.showTimecode)
        assertFalse(idle.showVuMeters)
        assertTrue(idle.showCompactVideoState)
    }
}
