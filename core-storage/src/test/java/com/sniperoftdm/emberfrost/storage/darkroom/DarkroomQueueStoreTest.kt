package com.sniperoftdm.emberfrost.storage.darkroom

import com.sniperoftdm.emberfrost.ml.HardwareTier
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketStore
import com.sniperoftdm.emberfrost.storage.packet.SceneTelemetryRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DarkroomQueueStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun listPendingJobs_returnsOnlyIncompletePacketsInFifoOrder() = runBlocking {
        val store = ScenePacketStore(tempFolder.newFolder("queue"))
        val dir1 = store.createPacketAtomic("001", sampleTelemetry("001"))
        store.createPacketAtomic("002", sampleTelemetry("002"))

        val fsm = DarkroomStateMachine(store, object : DarkroomStageHandlers {})
        fsm.executeOrResume(DarkroomJobSpec("001", dir1, HardwareTier.TIER_1))

        val queue = DarkroomQueueStore(store)
        val pending = queue.listPendingJobs(HardwareTier.TIER_1)
        assertEquals(listOf("002"), pending.map { it.sceneId })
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
