package com.sniperoftdm.emberfrost.video

import android.media.MediaCodecInfo
import com.sniperoftdm.emberfrost.camera.SensorVideoStreamCapability
import com.sniperoftdm.emberfrost.camera.VideoCamera2SessionHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun capabilityIntersection_clampsCodec8k120ToSensor4k60() {
        val sensorStreams = listOf(
            SensorVideoStreamCapability(1280, 720, 60),
            SensorVideoStreamCapability(1920, 1080, 60),
            SensorVideoStreamCapability(3840, 2160, 60)
        )
        val codecCaps = mapOf(
            VideoResolutionPreset.HD_720P to 120,
            VideoResolutionPreset.FHD_1080P to 120,
            VideoResolutionPreset.UHD_4K to 120,
            VideoResolutionPreset.UHD_8K to 120
        )

        val effective = VideoCapabilitiesProber.intersectCapabilities(
            codec = VideoCodecOption.HEVC,
            sensorStreams = sensorStreams,
            codecMaxFpsByPreset = codecCaps
        )

        assertEquals("4K60", effective.auditReport.sensorMax.label)
        assertEquals("8K120", effective.auditReport.codecMax.label)
        assertEquals("4K60", effective.auditReport.effectiveMax.label)
        assertTrue(effective.auditReport.isClamped)
        assertNotNull(effective.auditReport.reasonIfClamped)
        assertFalse(VideoResolutionPreset.UHD_8K in effective.supportedResolutions)
        assertEquals(listOf(24, 30, 60), effective.supportedFpsFor(VideoResolutionPreset.UHD_4K))

        val staleConfig = VideoRecordingConfig(
            codec = VideoCodecOption.HEVC,
            resolution = VideoResolutionPreset.UHD_8K,
            fps = 120
        )
        val clamped = VideoCapabilitiesProber.clampConfig(staleConfig, effective)
        assertTrue(clamped.wasClamped)
        assertEquals(VideoResolutionPreset.UHD_4K, clamped.config.resolution)
        assertEquals(60, clamped.config.fps)
        assertEquals("Your phone supports up to 4K60 — using 4K60.", clamped.friendlyNotice)
    }

    @Test
    fun capabilityIntersection_clampsSensor1080p60AgainstCodec4k60() {
        val sensorStreams = listOf(
            SensorVideoStreamCapability(1280, 720, 60),
            SensorVideoStreamCapability(1920, 1080, 60)
        )
        val codecCaps = mapOf(
            VideoResolutionPreset.HD_720P to 60,
            VideoResolutionPreset.FHD_1080P to 60,
            VideoResolutionPreset.UHD_4K to 60
        )

        val effective = VideoCapabilitiesProber.intersectCapabilities(
            codec = VideoCodecOption.H264,
            sensorStreams = sensorStreams,
            codecMaxFpsByPreset = codecCaps
        )

        assertEquals("1080p60", effective.auditReport.sensorMax.label)
        assertEquals("4K60", effective.auditReport.codecMax.label)
        assertEquals("1080p60", effective.auditReport.effectiveMax.label)
        assertTrue(effective.auditReport.isClamped)
        assertFalse(VideoResolutionPreset.UHD_4K in effective.supportedResolutions)
        assertFalse(VideoResolutionPreset.UHD_8K in effective.supportedResolutions)

        val clamped = VideoCapabilitiesProber.clampConfig(
            VideoRecordingConfig(resolution = VideoResolutionPreset.UHD_4K, fps = 60),
            effective
        )
        assertTrue(clamped.wasClamped)
        assertEquals(VideoResolutionPreset.FHD_1080P, clamped.config.resolution)
        assertEquals(60, clamped.config.fps)
        assertEquals("Your phone supports up to 1080p60 — using 1080p60.", clamped.friendlyNotice)
    }

    @Test
    fun capabilityIntersection_unclampedWhenSensorMatchesCodec() {
        val sensorStreams = listOf(
            SensorVideoStreamCapability(1920, 1080, 60),
            SensorVideoStreamCapability(3840, 2160, 60)
        )
        val codecCaps = mapOf(
            VideoResolutionPreset.FHD_1080P to 60,
            VideoResolutionPreset.UHD_4K to 60
        )

        val effective = VideoCapabilitiesProber.intersectCapabilities(
            codec = VideoCodecOption.HEVC,
            sensorStreams = sensorStreams,
            codecMaxFpsByPreset = codecCaps
        )

        assertEquals("4K60", effective.auditReport.effectiveMax.label)
        assertFalse(effective.auditReport.isClamped)
        assertNull(effective.auditReport.reasonIfClamped)
    }
}
