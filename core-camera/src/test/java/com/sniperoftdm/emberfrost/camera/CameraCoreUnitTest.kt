package com.sniperoftdm.emberfrost.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraCoreUnitTest {

    @Test
    fun imuSyncBuffer_realtimeDirectAndUnknownJitterGuard() {
        val rt = ImuSyncBuffer(isRealtimeCameraClock = true)
        rt.pushGyro(1_000_000_000L, 0.1, 0.0, 0.0)
        rt.pushGyro(1_010_000_000L, 0.1, 0.0, 0.0)
        assertEquals(TimestampSyncMode.REALTIME_DIRECT, rt.syncMode)
        assertEquals(1_005_000_000L, rt.cameraToImuTimestampNs(1_005_000_000L))
        assertEquals(0.001, rt.integrateShakeAngleRad(1_000_000_000L, 1_010_000_000L), 1e-6)

        val unknown = ImuSyncBuffer(isRealtimeCameraClock = false)
        // Stable +50 ms offset -> ESTIMATED_OFFSET
        for (i in 0 until 10) {
            val camTs = i * 33_000_000L
            unknown.observeCameraClockPair(camTs, camTs + 50_000_000L)
        }
        assertEquals(TimestampSyncMode.ESTIMATED_OFFSET, unknown.syncMode)
        assertNotNull(unknown.cameraToImuTimestampNs(100_000_000L))

        // Inject massive 40 ms jitter -> DISABLED_UNRELIABLE
        for (i in 0 until 20) {
            val camTs = 500_000_000L + i * 33_000_000L
            val jitter = if (i % 2 == 0) 0L else 40_000_000L
            unknown.observeCameraClockPair(camTs, camTs + 50_000_000L + jitter)
        }
        assertEquals(TimestampSyncMode.DISABLED_UNRELIABLE, unknown.syncMode)
        assertNull(unknown.cameraToImuTimestampNs(100_000_000L))
    }

    @Test
    fun bracketPlanner_triggersShortAndLongCapsProperly() {
        // 20% clipped highlights, 40% crushed shadows
        val y = ByteArray(1000) { idx ->
            when {
                idx < 200 -> 250.toByte()
                idx < 600 -> 5.toByte()
                else -> 120.toByte()
            }
        }
        val hist = PreShutterBracketPlanner.computeHistogramStats(y)
        assertEquals(0.20, hist.fClip, 1e-4)
        assertEquals(0.40, hist.fCrush, 1e-4)

        // Steady handheld (low omega_rms, zero motion) -> EV_short = -3.0, EV_long = +2.0
        val steady = PreShutterBracketPlanner.plan(
            histogram = hist,
            baseShutterSec = 0.01,
            fxPx = 3000.0,
            omegaRmsRadPerSec = 0.005,
            motionScore = 0.5
        )
        assertEquals(-3.0, steady.evShort, 1e-6)
        assertEquals(0.0, steady.evMid, 1e-6)
        assertEquals(2.0, steady.evLong, 1e-6)

        // High subject motion -> EV_long capped to 0.0
        val moving = PreShutterBracketPlanner.plan(
            histogram = hist,
            baseShutterSec = 0.01,
            fxPx = 3000.0,
            omegaRmsRadPerSec = 0.005,
            motionScore = 15.0
        )
        assertEquals(0.0, moving.evLong, 1e-6)
    }

    @Test
    fun zslRingBuffer_respectsRamBoundsAndHarvestsSharpestStillWindow() {
        // Even with huge available RAM, cap must stay strictly within [8, 12]
        assertEquals(12, ZslRingBuffer.computeDynamicCapacity(12L * 1024 * 1024 * 1024, 25L * 1024 * 1024))
        assertEquals(8, ZslRingBuffer.computeDynamicCapacity(512L * 1024 * 1024, 25L * 1024 * 1024))

        val evicted = mutableListOf<Int>()
        val ring = ZslRingBuffer<Int>(maxCapacity = 8, onEvict = { evicted.add(it) })
        for (i in 0 until 10) {
            val sharp = if (i in 5..7) 500.0 else 80.0
            val theta = if (i in 5..7) 0.0001 else 0.05
            ring.push(i * 33_000_000L, sharp, theta, i)
        }
        assertEquals(8, ring.size())
        assertEquals(listOf(0, 1), evicted)

        val harvested = ring.harvestTopContiguous(triggerTimestampNs = 7 * 33_000_000L, windowSize = 3)
        assertEquals(listOf(5, 6, 7), harvested.map { it.payload })
    }

    @Test
    fun nightStackerGate_rejectsShakyFramesAboveBlurThreshold() {
        val sharp = NightStackerGate.evaluateFrame(fxPx = 3000.0, thetaFrameRad = 0.0003) // 0.9 px
        assertTrue(sharp.accepted)
        assertEquals(0.9, sharp.blurPx, 1e-6)

        val blurry = NightStackerGate.evaluateFrame(fxPx = 3000.0, thetaFrameRad = 0.0008) // 2.4 px
        assertFalse(blurry.accepted)
        assertEquals(2.4, blurry.blurPx, 1e-6)
    }

    @Test
    fun sensorVideoFpsFromMinDuration_intersectsDurationAndAeFpsCeiling() {
        assertEquals(60, CameraCapabilitiesProbe.computeMaxFpsFromMinDurationNs(16_666_667L, 60))
        assertEquals(30, CameraCapabilitiesProbe.computeMaxFpsFromMinDurationNs(33_333_333L, 60))
        assertEquals(60, CameraCapabilitiesProbe.computeMaxFpsFromMinDurationNs(8_333_333L, 60))
        assertEquals(30, CameraCapabilitiesProbe.computeMaxFpsFromMinDurationNs(0L, 60))
    }
}
