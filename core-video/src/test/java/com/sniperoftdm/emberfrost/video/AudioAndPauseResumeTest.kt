package com.sniperoftdm.emberfrost.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioAndPauseResumeTest {

    @Test
    fun audioSyncClockAligner_eliminates30MinHardwareCrystalDrift() {
        val aligner = AudioSyncClockAligner(sampleRateHz = 48_000)
        val startNs = 10_000_000_000L
        // Initial anchor at frame 0 == startNs
        aligner.observeHardwareTimestamp(framePosition = 0L, monotonicTimeNs = startNs)

        // After 30 minutes (86,400,000 frames @ 48kHz), suppose crystal ran 180 ms slow on monotonic clock
        val frames30m = 48_000L * 1800L
        val nominalNs = 1_800_000_000_000L
        val driftNs = 180_000_000L // +180 ms
        aligner.observeHardwareTimestamp(framePosition = frames30m, monotonicTimeNs = startNs + nominalNs + driftNs)

        assertEquals(180.0, aligner.measuredDriftMs, 0.5)
        // Corrected PTS at anchor matches real monotonic elapsed time (1800.180 s), keeping A/V locked!
        val ptsUs = aligner.computeCorrectedPtsUs(frames30m, startNs)
        assertEquals((nominalNs + driftNs) / 1000L, ptsUs)
    }

    @Test
    fun pauseResumeController_subtractsPausedGapAndEmitsMarkersJson() {
        val ctrl = VideoPauseResumeController(fps = 24, dropFrame = false)
        val t0 = 1_000_000_000L
        ctrl.start(t0)
        assertFalse(ctrl.shouldDropIncomingFrame())

        // Record for 2.0 s, drop a marker, pause for 5.0 s, resume for 1.0 s
        val m1 = ctrl.addMarker("Hero Entrance", t0 + 2_000_000_000L)
        assertNotNull(m1)
        assertEquals("00:00:02:00", m1!!.smpteTimecode)

        assertTrue(ctrl.pause(t0 + 2_000_000_000L))
        assertTrue(ctrl.shouldDropIncomingFrame())
        // While paused, active duration stays frozen at 2000 ms
        assertEquals(2000L, ctrl.activeDurationMs(t0 + 5_500_000_000L))

        assertTrue(ctrl.resume(t0 + 7_000_000_000L))
        assertFalse(ctrl.shouldDropIncomingFrame())

        // 1 second after resume (wall clock = 8.0 s, paused = 5.0 s -> active = 3.0 s)
        val activeMs = ctrl.activeDurationMs(t0 + 8_000_000_000L)
        assertEquals(3000L, activeMs)

        val adjustedPtsUs = ctrl.adjustPtsUs((t0 + 8_000_000_000L) / 1000L)
        assertEquals(3_000_000L, adjustedPtsUs)

        val m2 = ctrl.addMarker("", t0 + 8_000_000_000L)
        assertEquals("Marker 2", m2?.label)
        val json = ctrl.exportMarkersMetadataJson()
        assertTrue(json.contains("Hero Entrance"))
        assertTrue(json.contains("00:00:03:00"))
    }
}
