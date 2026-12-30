package com.sniperoftdm.emberfrost.camera

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage1BurstCollectorAndFusionTest {

    @Test
    fun rawBurstCollector_deliversAll3FramesWithZeroAllocsInSteadyStateLoop() {
        val collector = RawBurstCollector(maxBurstFrames = 12)
        val w = 32
        val h = 32
        val src0 = ShortArray(w * h) { 200.toShort() }
        val src1 = ShortArray(w * h) { 400.toShort() }
        val src2 = ShortArray(w * h) { 800.toShort() }

        // First burst allocates 3 reusable backing buffers
        collector.beginBurst(w, h, expectedFrames = 3)
        assertTrue(collector.collectFromRawArray(src0, w, h, 100, 5_000_000L, 0f, 1000L))
        assertTrue(collector.collectFromRawArray(src1, w, h, 100, 20_000_000L, 0f, 2000L))
        assertTrue(collector.collectFromRawArray(src2, w, h, 100, 80_000_000L, 0f, 3000L))
        val firstSnap = collector.snapshotCollectedFrames()
        assertEquals(3, firstSnap.size)
        assertEquals(200.toShort(), firstSnap[0].rawCfa[0])
        assertEquals(400.toShort(), firstSnap[1].rawCfa[0])
        assertEquals(800.toShort(), firstSnap[2].rawCfa[0])
        val allocsAfterWarmup = collector.totalBufferAllocations
        assertEquals(3, allocsAfterWarmup)

        // Steady-state loop: 5 consecutive 3-frame bursts must perform ZERO new buffer allocations
        repeat(5) { iter ->
            collector.beginBurst(w, h, expectedFrames = 3)
            assertTrue(collector.collectFromRawArray(src0, w, h, 100 + iter, 5_000_000L, 0f, 10_000L + iter))
            assertTrue(collector.collectFromRawArray(src1, w, h, 100 + iter, 20_000_000L, 0f, 20_000L + iter))
            assertTrue(collector.collectFromRawArray(src2, w, h, 100 + iter, 80_000_000L, 0f, 30_000L + iter))
            assertEquals(3, collector.snapshotCollectedFrames().size)
        }
        assertEquals(allocsAfterWarmup, collector.totalBufferAllocations)
    }

    @Test
    fun computationalFusion_routesAll6RecipesNightGateAndHonestSuperResLabel() {
        val w = 16
        val h = 16
        val calls = mutableListOf<String>()
        var fakeSuperResAchieved = false

        val fakeOps = object : ComputationalNativeOps {
            override fun linearizeRaw16(
                rawCfa16: ShortArray, width: Int, height: Int, bayerPattern: Int,
                blackLevel4: FloatArray, whiteLevel: Float, lscGains4: FloatArray?, lscW: Int, lscH: Int
            ): FloatArray {
                calls.add("linearize")
                return FloatArray(width * height) { (rawCfa16[it].toInt() and 0xFFFF) / 1023f }
            }

            override fun tileAlign(refLuma: ByteArray, targetLuma: ByteArray, width: Int, height: Int): FloatArray {
                calls.add("tileAlign")
                return floatArrayOf(1f, 1f, 0.25f, 0.25f)
            }

            override fun radianceMerge(
                stackedFrames: FloatArray, frameCount: Int, width: Int, height: Int,
                channels: Int, bayerPattern: Int, exposureSec: DoubleArray, isos: DoubleArray,
                referenceIndex: Int, enableGhostRejection: Boolean
            ): FloatArray {
                calls.add("radianceMerge:$frameCount")
                return FloatArray(width * height * channels) { 0.5f }
            }

            override fun suppressBayerHotPixels(linearCfa: FloatArray, width: Int, height: Int, bayerPattern: Int): FloatArray {
                calls.add("hotPixel")
                return linearCfa
            }

            override fun subtractMatchedDarkFrame(
                lightCfa: FloatArray, darkCfa: FloatArray, width: Int, height: Int, bayerPattern: Int,
                lightIso: Int, darkIso: Int, lightExposureNs: Long, darkExposureNs: Long,
                lightTempC: Float, darkTempC: Float, outStatus: IntArray
            ): FloatArray {
                calls.add("darkSub")
                outStatus[0] = 0
                return lightCfa
            }

            override fun demosaicMalvarHeCutler(linearCfa: FloatArray, width: Int, height: Int, bayerPattern: Int): FloatArray {
                calls.add("demosaic")
                return FloatArray(width * height * 3) { 0.45f }
            }

            override fun focusStack(stackedRgbFrames: FloatArray, frameCount: Int, width: Int, height: Int): FloatArray {
                calls.add("focusStack:$frameCount")
                return FloatArray(width * height * 3) { 0.5f }
            }

            override fun virtualNd(
                stackedRgbFrames: FloatArray, frameCount: Int, width: Int, height: Int,
                peakSplashFreeze: Boolean, outPeakSplashIndex: IntArray
            ): FloatArray {
                calls.add("virtualNd:$frameCount:$peakSplashFreeze")
                outPeakSplashIndex[0] = 1
                return FloatArray(width * height * 3) { 0.5f }
            }

            override fun guidedFilter(
                guideLuma: FloatArray, width: Int, height: Int, maskRaw: FloatArray, maskW: Int, maskH: Int
            ): FloatArray {
                calls.add("guidedFilter")
                return FloatArray(width * height) { 0.5f }
            }

            override fun blendSemanticVirtualGnd(
                shortRgb: FloatArray, longRgb: FloatArray, width: Int, height: Int,
                skyMask: FloatArray, maskW: Int, maskH: Int, evSkyTrim: Float
            ): FloatArray {
                calls.add("virtualGnd")
                return FloatArray(width * height * 3) { 0.5f }
            }

            override fun bayerKernelMerge(
                stackedCfaFrames: FloatArray, frameCount: Int, width: Int, height: Int,
                bayerPattern: Int, referenceIndex: Int, frameShiftsXy: FloatArray?
            ): FloatArray {
                calls.add("bayerKernelMerge:$frameCount")
                return FloatArray(width * height * 3) { 0.5f }
            }

            override fun superResolve2x(
                stackedRgbFrames: FloatArray, frameCount: Int, width: Int, height: Int,
                frameShiftsXy: FloatArray?, referenceIndex: Int, outAchievedFlag: IntArray
            ): FloatArray {
                calls.add("superResolve2x:$frameCount")
                outAchievedFlag[0] = if (fakeSuperResAchieved) 1 else 0
                return FloatArray(width * 2 * height * 2 * 3) { 0.5f }
            }
        }

        val threeFrames = List(3) { i ->
            CollectedRawFrame(
                rawCfa = ShortArray(w * h) { (300 + i * 100).toShort() },
                width = w, height = h, iso = 100, exposureTimeNs = (i + 1) * 10_000_000L,
                focusDiopter = i * 0.5f, sensorTimestampNs = i * 33_000_000L,
                shakeAngleRad = if (i == 2) 0.002 else 0.0001 // frame 2 exceeds NightStackerGate (3000 * 0.002 = 6px > 1.5px)
            )
        }

        // M1 HDR
        val hdr = ComputationalBurstFusionEngine.fuseBurst(EmberfrostCaptureMode.HDR_M1, threeFrames, ops = fakeOps)
        assertNotNull(hdr)
        assertEquals(3, hdr!!.framesMerged)
        assertTrue("radianceMerge:3" in calls)

        // N6 Night with NightStackerGate rejecting shaky frame 2
        calls.clear()
        val night = ComputationalBurstFusionEngine.fuseBurst(
            EmberfrostCaptureMode.NIGHT_N6, threeFrames, fxPx = 3000.0,
            matchedDarkFrameCfa = FloatArray(w * h), ops = fakeOps
        )
        assertNotNull(night)
        assertEquals(2, night!!.framesMerged)
        assertEquals(1, night.framesRejectedByGyro)
        assertTrue("darkSub" in calls)

        // N2 Focus Stack
        val focus = ComputationalBurstFusionEngine.fuseBurst(EmberfrostCaptureMode.FOCUS_STACK_N2, threeFrames, ops = fakeOps)
        assertNotNull(focus)
        assertTrue("focusStack:3" in calls)

        // N3 Virtual ND + Peak Splash
        val vnd = ComputationalBurstFusionEngine.fuseBurst(EmberfrostCaptureMode.VIRTUAL_ND_N3, threeFrames, peakSplashFreeze = true, ops = fakeOps)
        assertNotNull(vnd)
        assertEquals(1, vnd!!.peakSplashFrameIndex)

        // N1 Virtual GND
        val vgnd = ComputationalBurstFusionEngine.fuseBurst(EmberfrostCaptureMode.VIRTUAL_GND_N1, threeFrames, ops = fakeOps)
        assertNotNull(vgnd)
        assertTrue("guidedFilter" in calls && "virtualGnd" in calls)

        // P4 Super-res: honest fallback vs achieved label
        fakeSuperResAchieved = false
        val srFallback = ComputationalBurstFusionEngine.fuseBurst(EmberfrostCaptureMode.PRO_BAYER_P4, threeFrames, ops = fakeOps)
        assertNotNull(srFallback)
        assertFalse(srFallback!!.superResAchieved!!)
        assertTrue(srFallback.recipeLabel.contains("LANCZOS"))

        fakeSuperResAchieved = true
        val srReal = ComputationalBurstFusionEngine.fuseBurst(EmberfrostCaptureMode.PRO_BAYER_P4, threeFrames, ops = fakeOps)
        assertNotNull(srReal)
        assertTrue(srReal!!.superResAchieved!!)
        assertTrue(srReal.recipeLabel.contains("SUPER-RES"))
    }

    @Test
    fun wbEyedropper_samplesReal9x9YuvBlockAtTapPoint() {
        val w = 32
        val h = 32
        // Left half: warm reddish patch (high V=200, low U=100); Right half: cool bluish patch (high U=200, low V=100)
        val y = ByteArray(w * h) { 140.toByte() }
        val u = ByteArray((w / 2) * (h / 2))
        val v = ByteArray((w / 2) * (h / 2))
        for (py in 0 until h / 2) {
            for (px in 0 until w / 2) {
                val idx = py * (w / 2) + px
                if (px < w / 4) {
                    u[idx] = 100.toByte()
                    v[idx] = 200.toByte()
                } else {
                    u[idx] = 200.toByte()
                    v[idx] = 100.toByte()
                }
            }
        }

        val warmRgb = EmberfrostCameraController.sampleYuv9x9BlockRgb(y, u, v, w, h, w / 2, 1, w / 2, 1, 0.25f, 0.5f)
        val coolRgb = EmberfrostCameraController.sampleYuv9x9BlockRgb(y, u, v, w, h, w / 2, 1, w / 2, 1, 0.75f, 0.5f)

        assertTrue("Warm tap must have R > B: ${warmRgb.contentToString()}", warmRgb[0] > warmRgb[2] + 0.15f)
        assertTrue("Cool tap must have B > R: ${coolRgb.contentToString()}", coolRgb[2] > coolRgb[0] + 0.15f)
    }

    @Test
    fun toneMapWithDither_isBitDeterministicAcrossTwoRuns() {
        val lin = FloatArray(16 * 16 * 3) { i -> (i % 97) / 60.0f }
        val run1 = ComputationalBurstFusionEngine.toneMapLinearRgbToArgb8888WithDither(lin, 16, 16)
        val run2 = ComputationalBurstFusionEngine.toneMapLinearRgbToArgb8888WithDither(lin, 16, 16)
        assertArrayEquals(run1, run2)
    }
}
