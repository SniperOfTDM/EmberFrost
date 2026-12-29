package com.sniperoftdm.emberfrost.ml.mentor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MentorTelemetryPayloadTest {

    @Test
    fun telemetryJson_containsExactSpecificationKeys() {
        val payload = MentorTelemetryPayload(
            iso = 400,
            shutterNs = 16_666_667L,
            tiltDeg = -1.2,
            backlightEv = -1.5,
            clippedPct = 0.8,
            depthLayers = DepthLayersTelemetry(near = 0.22, mid = 0.48, far = 0.30),
            lookMatchPct = 84.5,
            burstFrames = 5
        )
        val json = payload.toJsonString()
        for (key in listOf(
            "\"iso\"", "\"shutter_ns\"", "\"tilt_deg\"", "\"backlight_ev\"",
            "\"clipped_pct\"", "\"depth_layers\"", "\"near\"", "\"mid\"", "\"far\"",
            "\"look_match_pct\"", "\"burst_frames\""
        )) {
            assertTrue("Missing expected telemetry key $key in $json", json.contains(key))
        }

        val prompt = MentorPromptBuilder.buildCritiquePrompt(payload)
        assertTrue(prompt.contains(json))
    }

    @Test
    fun processMemoryReader_parsesLinuxProcSelfStatusCorrectly() {
        val sample = """
            Name:   emberfrost:darkroom
            VmPeak:  3842100 kB
            VmHWM:   2910400 kB
            VmRSS:   2650120 kB
        """.trimIndent()
        val snap = ProcessMemoryReader.parseProcStatus(sample)
        assertEquals(2650120L, snap.currentRssKb)
        assertEquals(2910400L, snap.peakRssHwmKb)
    }
}
