package com.sniperoftdm.emberfrost.storage.packet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScenePacketStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun createWriteVerifyAndPurgeStaging_maintainsConsistentSha256Hashes() {
        val store = ScenePacketStore(tempFolder.newFolder("scenes"))
        store.initialize()

        val telemetry = SceneTelemetryRecord(
            sceneId = "20261229_001",
            cameraId = "0",
            captureUtcIso = "2026-12-29T10:00:00Z",
            widthPx = 64,
            heightPx = 64,
            frameCount = 3,
            exposureTimesNs = listOf(5_000_000L, 20_000_000L, 80_000_000L),
            isos = listOf(100, 100, 100),
            focusDistancesDiopters = listOf(0.0f, 0.0f, 0.0f),
            gyroVarianceRad2PerSec2 = 0.0001,
            tiltDeg = 0.2,
            backlightEv = -0.5,
            clippedPct = 0.4,
            lookMatchPct = 87.5,
            softwareVersion = "0.4.0-alpha"
        )

        val dir = store.createPacketAtomic("20261229_001", telemetry)
        RawStagingManager.stageRawFrameAtomic(dir, 0, ByteArray(1024) { 7 })
        assertEquals(1, RawStagingManager.listStagedFrames(dir).size)

        store.writeLinearHdrAtomic(dir, ShortArray(64 * 64 * 3) { 0x3C00 }, 64, 64)
        store.writeDepth16Atomic(dir, FloatArray(64 * 64) { 0.5f }, 64, 64)
        store.writeMasksAtomic(
            dir,
            DecodedSemanticMasks(
                64, 64,
                FloatArray(64 * 64) { 1f }, FloatArray(64 * 64), FloatArray(64 * 64),
                FloatArray(64 * 64), FloatArray(64 * 64)
            )
        )
        assertTrue(store.verifyAllArtifactHashes(dir))

        val purged = store.purgeRawStagingAndRecord(dir)
        assertTrue(purged.rawStagingPurged)
        assertTrue(RawStagingManager.listStagedFrames(dir).isEmpty())

        // Tamper with depth16.bin -> hash verification must fail
        val depthFile = ScenePacketPaths.depth16File(dir)
        val raw = depthFile.readBytes()
        raw[raw.size - 1] = (raw[raw.size - 1].toInt() xor 0x01).toByte()
        depthFile.writeBytes(raw)
        assertFalse(store.verifyAllArtifactHashes(dir))
    }
}
