package com.sniperoftdm.emberfrost.storage.darkroom

import com.sniperoftdm.emberfrost.ml.HardwareTier
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketStore
import com.sniperoftdm.emberfrost.storage.packet.SceneTelemetryRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DarkroomStateMachineResumeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun killedJobMidRender_resumesAtRenderWithoutRepeatingDepthOrCameraDrain() = runBlocking {
        val store = ScenePacketStore(tempFolder.newFolder("resume"))
        val dir = store.createPacketAtomic("r1", sampleTelemetry("r1"))
        val executed = mutableListOf<String>()
        var crashOnFirstRender = true

        val handlers = object : DarkroomStageHandlers {
            override suspend fun drainCaptureFrames(job: DarkroomJobSpec) { executed += "DRAIN" }
            override suspend fun awaitCameraClosed(job: DarkroomJobSpec) { executed += "CAMERA_CLOSED" }
            override suspend fun runDepthAndSegmentation(job: DarkroomJobSpec) { executed += "DEPTH_SEGMENT" }
            override suspend fun closeDepthAndSegmentation(job: DarkroomJobSpec) { executed += "DEPTH_CLOSED" }
            override suspend fun runTiledGlRender(job: DarkroomJobSpec) {
                executed += "RENDER"
                if (crashOnFirstRender) {
                    crashOnFirstRender = false
                    throw IllegalStateException("Simulated lmkd kill during RENDER")
                }
            }
            override suspend fun destroyEglContext(job: DarkroomJobSpec) { executed += "EGL_DESTROYED" }
            override suspend fun loadLocalMentorLlm(job: DarkroomJobSpec) { executed += "LLM_LOAD" }
            override suspend fun runMentorInference(job: DarkroomJobSpec) { executed += "INFER" }
            override suspend fun closeLocalMentorLlm(job: DarkroomJobSpec) { executed += "LLM_CLOSED" }
        }

        val fsm = DarkroomStateMachine(store, handlers)
        val job = DarkroomJobSpec("r1", dir, HardwareTier.TIER_2)

        val failed = runCatching { fsm.executeOrResume(job) }.isFailure
        assertTrue(failed)
        assertEquals(1, executed.count { it == "DEPTH_SEGMENT" })

        // Resume after simulated process restart: must NOT rerun DRAIN, CAMERA_CLOSED, or DEPTH_SEGMENT
        val resumed = fsm.executeOrResume(job)
        assertTrue(resumed.isFinished)
        assertEquals(2, resumed.attemptCount)
        assertEquals(1, executed.count { it == "DRAIN" })
        assertEquals(1, executed.count { it == "DEPTH_SEGMENT" })
        assertEquals(2, executed.count { it == "RENDER" })
        assertEquals(1, executed.count { it == "INFER" })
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
