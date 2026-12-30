package com.sniperoftdm.emberfrost.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage0ClippingAndHighSpeedTest {

    @Test
    fun yuvClippingStats_detectsPerChannelClippingAndFormatsReadout() {
        val w = 16
        val h = 16
        // Construct YUV_420_888 where top half is saturated white (Y=255, U=128, V=128 -> R=G=B=255)
        // and bottom half is mid gray (Y=120, U=128, V=128 -> R=G=B=120)
        val y = ByteArray(w * h) { idx -> if (idx < (w * h) / 2) 255.toByte() else 120.toByte() }
        val u = ByteArray((w / 2) * (h / 2)) { 128.toByte() }
        val v = ByteArray((w / 2) * (h / 2)) { 128.toByte() }

        val stats = SensorClippingStats.fromYuv420Planes(
            yBytes = y,
            uBytes = u,
            vBytes = v,
            width = w,
            height = h,
            uRowStride = w / 2,
            uPixelStride = 1,
            vRowStride = w / 2,
            vPixelStride = 1,
            rgbThreshold = 250,
            step = 1
        )

        assertEquals(50.0, stats.redClipPct, 0.5)
        assertEquals(50.0, stats.greenClipPct, 0.5)
        assertEquals(50.0, stats.blueClipPct, 0.5)
        assertEquals("R 50.0% G 50.0% B 50.0%", stats.formatReadout())
    }

    @Test
    fun rawHistogram_totals100PercentAndDetects98PctWhiteClipping() {
        val w = 16
        val h = 16
        val white = 1023
        val black = 64
        // RGGB Bayer: make all R pixels clipped (1020 >= 98% of 1023 = 1002), G and B mid-level (512)
        val raw = ShortArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val isR = (y % 2 == 0) && (x % 2 == 0)
                raw[y * w + x] = (if (isR) 1020 else 512).toShort()
            }
        }

        val (hist, clip) = LiveHistogramSnapshot.fromRaw16(
            rawPixels = raw,
            width = w,
            height = h,
            whiteLevel = white,
            blackLevel = black,
            stride = 2
        )

        assertTrue(hist.isRawDomain)
        assertEquals(100.0, hist.totalBinPercentage(), 1e-6)
        assertEquals(w * h, hist.bins256.sum())
        assertEquals(100.0, clip.redClipPct, 1e-3)
        assertEquals(0.0, clip.greenClipPct, 1e-3)
        assertEquals(0.0, clip.blueClipPct, 1e-3)
        assertTrue(clip.isRawDomain)
    }

    @Test
    fun camcorderAndHighSpeedMerge_retainsHigherFpsWithoutDuplicateEntries() {
        val std = listOf(SensorVideoStreamCapability(3840, 2160, 30, 33_333_333L, false, "standard"))
        val hs = listOf(SensorVideoStreamCapability(3840, 2160, 60, 16_666_667L, true, "high_speed"))
        val cc = listOf(SensorVideoStreamCapability(3840, 2160, 60, 16_666_667L, false, "camcorder_profile"))

        val merged = CameraCapabilitiesProbe.mergeSensorVideoCapabilities(std, hs, cc)
        assertEquals(2, merged.size)
        assertTrue(merged.any { it.width == 3840 && it.height == 2160 && it.maxFps == 60 && it.requiresHighSpeedSession })
    }
}
