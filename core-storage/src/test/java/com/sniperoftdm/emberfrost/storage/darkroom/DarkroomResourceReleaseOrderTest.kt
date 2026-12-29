package com.sniperoftdm.emberfrost.storage.darkroom

import com.sniperoftdm.emberfrost.ml.HardwareTier
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketStore
import com.sniperoftdm.emberfrost.storage.packet.SceneTelemetryRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DarkroomResourceReleaseOrderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun failureDuringInference_alwaysCallsCloseLocalMentorLlm() = runBlocking {
        val store = ScenePacketStore(tempFolder.newFolder("cleanup"))
        val dir = store.createPacketAtomic("c1", sampleTelemetry("c1"))
        var llmClosed = false

        val handlers = object : DarkroomStageHandlers {
            override suspend fun runMentorInference(job: DarkroomJobSpec) {
                throw RuntimeException("Simulated inference failure")
            }
            override suspend fun closeLocalMentorLlm(job: DarkroomJobSpec) {
                llmClosed = true
            }
        }

        val fsm = DarkroomStateMachine(store, handlers)
        runCatching { fsm.executeOrResume(DarkroomJobSpec("c1", dir, HardwareTier.TIER_2)) }
        assertTrue("LLM engine must be closed on failure to release native RAM", llmClosed)
    }

    private fun sampleTelemetry(id: String) = SceneTelemetryRecord(
        sceneId = id, cameraId = "0", captureUtcIso = "2026-12-29T10:00:00Z",
        widthPx = 64, heightPx = 64, frameCount = 1,
        exposureTimesNs = listOf(10_000_000L), isos = listOf(100),
        focusDistancesDiopters = listOf(0f), gyroVarianceRad2PerSec2 = 0.0,
        tiltDeg = 0.0, backlightEv = 0.0, clippedPct = 0.0, lookMatchPct = 0.0,
        softwareVersion = "0.4.0-alpha"
    )
}
