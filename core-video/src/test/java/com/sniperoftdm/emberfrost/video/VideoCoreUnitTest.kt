package com.sniperoftdm.emberfrost.video

import android.media.MediaCodecInfo
import com.sniperoftdm.emberfrost.camera.VideoCamera2SessionHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoCoreUnitTest {

    @Test
    fun capabilitiesProber_prefersH264HighOverBaselineAndHevcMain10ForHdr() {
        val h264Pairs = listOf(
            CodecProfileLevelPair(MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline, 512, "Baseline", false),
            CodecProfileLevelPair(MediaCodecInfo.CodecProfileLevel.AVCProfileMain, 1024, "Main", false),
            CodecProfileLevelPair(MediaCodecInfo.CodecProfileLevel.AVCProfileHigh, 2048, "High", false)
        )
        val bestH264 = VideoCapabilitiesProber.selectPreferredSdrProfileLevel(VideoCodecOption.H264, h264Pairs)
        assertNotNull(bestH264)
        assertEquals(MediaCodecInfo.CodecProfileLevel.AVCProfileHigh, bestH264!!.profile)

        val hevcPairs = listOf(
            CodecProfileLevelPair(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain, 1024, "Main 8-bit", false),
            CodecProfileLevelPair(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10, 4096, "Main10 (HLG10)", true)
        )
        val bestHdr = VideoCapabilitiesProber.selectPreferredHdr10ProfileLevel(VideoCodecOption.HEVC, hevcPairs)
        assertNotNull(bestHdr)
        assertTrue(bestHdr!!.supports10BitHdr)

        // Single-instance encoder falls back cleanly to post-capture proxy transcoding
        val singleEnc = ProbedVideoCodecInfo(VideoCodecOption.HEVC, "c2.test", hevcPairs, hevcPairs[0], hevcPairs[1], 1, true)
        assertEquals(ProxyExecutionStrategy.POST_CAPTURE_TRANSCODE, singleEnc.proxyStrategy)
        val dualEnc = singleEnc.copy(maxSupportedInstances = 2)
        assertEquals(ProxyExecutionStrategy.SIMULTANEOUS_DUAL_ENCODER, dualEnc.proxyStrategy)
    }

    @Test
    fun bitrateCalculatorAndFpsSelector_scaleCleanlyAcrossCodecAndHdr() {
        val sdr4k = BitrateCalculator.computeBitrateBps(
            VideoRecordingConfig(VideoCodecOption.HEVC, VideoResolutionPreset.UHD_4K, fps = 30, hdrMode = VideoHdrMode.SDR_8BIT)
        )
        val hdr4k60 = BitrateCalculator.computeBitrateBps(
            VideoRecordingConfig(VideoCodecOption.HEVC, VideoResolutionPreset.UHD_4K, fps = 60, hdrMode = VideoHdrMode.HLG10)
        )
        assertTrue("4K60 HLG10 bitrate ($hdr4k60) must exceed 4K30 SDR ($sdr4k)", hdr4k60 > sdr4k * 2)

        val remSec = BitrateCalculator.estimateRemainingSeconds(
            availableBytes = 10L * 1024L * 1024L * 1024L,
            videoBitrateBps = 80_000_000
        )
        assertTrue("10 GB at 80 Mbps should allow ~950..1050 sec, got $remSec", remSec in 900L..1100L)

        val locked60 = VideoCamera2SessionHelper.selectClosestSupportedFpsRange(60, listOf(15 to 30, 30 to 30, 30 to 60, 60 to 60))
        assertEquals(60 to 60, locked60)
    }

    @Test
    fun cfrTimestampRegulator_clampsMonotonicTicksAndFlagsExcessiveVfrDrift() {
        val reg = CfrTimestampRegulator(targetFps = 30)
        val t0 = reg.nextCfrPtsUs(1_000_000L)
        val t1 = reg.nextCfrPtsUs(1_033_333L)
        val t2 = reg.nextCfrPtsUs(1_066_666L)
        assertEquals(0L, t0)
        assertEquals(33_333L, t1)
        assertEquals(66_666L, t2)
        assertFalse(reg.isVfrDetected)

        // Simulate severe VFR jitter (>22% off 33.3ms repeatedly) -> flags VFR honestly
        var raw = 1_100_000L
        repeat(8) {
            raw += 65_000L
            reg.nextCfrPtsUs(raw)
        }
        assertTrue(reg.isVfrDetected)
    }
}
