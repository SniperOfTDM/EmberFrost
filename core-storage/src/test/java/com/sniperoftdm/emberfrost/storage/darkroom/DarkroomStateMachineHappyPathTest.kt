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

class DarkroomStateMachineHappyPathTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun tier2Job_runsAllSerializedStagesAndPersistsFinishedCheckpoint() = runBlocking {
        val store = ScenePacketStore(tempFolder.newFolder("scenes"))
        val dir = store.createPacketAtomic("happy1", sampleTelemetry("happy1"))
        val trace = mutableListOf<String>()

        val handlers = object : DarkroomStageHandlers {
            override suspend fun drainCaptureFrames(job: DarkroomJobSpec) { trace += "DRAIN" }
            override suspend fun awaitCameraClosed(job: DarkroomJobSpec) { trace += "CAMERA_CLOSED" }
            override suspend fun runDepthAndSegmentation(job: DarkroomJobSpec) { trace += "DEPTH_SEGMENT" }
            override suspend fun closeDepthAndSegmentation(job: DarkroomJobSpec) { trace += "DEPTH_CLOSED" }
            override suspend fun runTiledGlRender(job: DarkroomJobSpec) { trace += "RENDER" }
            override suspend fun destroyEglContext(job: DarkroomJobSpec) { trace += "EGL_DESTROYED" }
            override suspend fun loadLocalMentorLlm(job: DarkroomJobSpec) { trace += "LLM_LOAD" }
            override suspend fun runMentorInference(job: DarkroomJobSpec) { trace += "INFER" }
            override suspend fun closeLocalMentorLlm(job: DarkroomJobSpec) { trace += "LLM_CLOSED" }
        }

        val fsm = DarkroomStateMachine(store, handlers)
        val cp = fsm.executeOrResume(DarkroomJobSpec("happy1", dir, HardwareTier.TIER_2))

        assertTrue(cp.isFinished)
        assertEquals(
            listOf("DRAIN", "CAMERA_CLOSED", "DEPTH_SEGMENT", "DEPTH_CLOSED", "RENDER", "EGL_DESTROYED", "LLM_LOAD", "INFER", "LLM_CLOSED"),
            trace
        )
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
