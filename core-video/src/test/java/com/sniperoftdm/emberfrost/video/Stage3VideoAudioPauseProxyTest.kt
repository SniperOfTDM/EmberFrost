package com.sniperoftdm.emberfrost.video

import com.sniperoftdm.emberfrost.storage.vault.VideoClipSidecarRecord
import com.sniperoftdm.emberfrost.storage.vault.VideoClipVaultStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Stage3VideoAudioPauseProxyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun monotonicPtsClamper_enforcesStrictIncreaseAcrossPauseResume() {
        val clamper = MonotonicPtsClamper(minStepUs = 33_333L)
        assertEquals(0L, clamper.clamp(0L))
        assertEquals(33_333L, clamper.clamp(33_333L))
        // Simulate duplicate or backward PTS after resume -> clamped forward by minStepUs
        assertEquals(66_666L, clamper.clamp(33_333L))
        assertEquals(99_999L, clamper.clamp(20_000L))
        assertEquals(150_000L, clamper.clamp(150_000L))
    }

    @Test
    fun avAnchorAlignment_keepsAudioAndVideoStartOffsetUnder50Ms() {
        val startNs = 50_000_000_000L
        val aligner = AudioSyncClockAligner(48_000)
        val pauseCtrl = VideoPauseResumeController(fps = 30, dropFrame = false)
        pauseCtrl.start(startNs)

        // First audio block arrives 12ms after anchor
        val audioPtsUs = aligner.computeCorrectedPtsUs(0L, startNs)
        val adjustedAudioUs = pauseCtrl.adjustPtsUs((startNs / 1000L) + audioPtsUs)
        val adjustedVideoUs = pauseCtrl.adjustPtsUs((startNs / 1000L) + 12_000L)
        assertTrue(kotlin.math.abs(adjustedVideoUs - adjustedAudioUs) < 50_000L)

        // Pause for 3 seconds -> resume -> duration equals sum of active segments only
        assertTrue(pauseCtrl.pause(startNs + 2_000_000_000L))
        assertTrue(pauseCtrl.shouldDropIncomingFrame())
        assertTrue(pauseCtrl.resume(startNs + 5_000_000_000L))
        assertFalse(pauseCtrl.shouldDropIncomingFrame())
        val activeMs = pauseCtrl.activeDurationMs(startNs + 7_000_000_000L)
        assertEquals(4_000L, activeMs)
    }

    @Test
    fun containerHonesty_hidesUnsupportedMovAndFragmentedMp4FromPicker() {
        val supported = VideoContainerFormat.supportedEntries()
        assertEquals(listOf(VideoContainerFormat.MP4), supported)
        assertFalse(VideoContainerFormat.MOV.isNativelySupportedByMediaMuxer)
        assertFalse(VideoContainerFormat.FRAGMENTED_MP4.isNativelySupportedByMediaMuxer)
    }

    @Test
    fun videoVault_updatesProxyPathAfterPostRecordTranscode() {
        val store = VideoClipVaultStore(tempFolder.newFolder("video_vault"))
        store.registerClip(
            VideoClipSidecarRecord(
                clipId = "vid_101",
                displayName = "EF_VID_101.mp4",
                filePath = "/tmp/EF_VID_101.mp4",
                proxyFilePath = null,
                codecLabel = "HEVC",
                widthPx = 3840,
                heightPx = 2160,
                fps = 30,
                bitrateBps = 60_000_000
            )
        )
        assertTrue(store.updateProxyPath("vid_101", "/tmp/EF_VID_101_proxy.mp4"))
        val updated = store.getClip("vid_101")
        assertEquals("/tmp/EF_VID_101_proxy.mp4", updated?.proxyPath)
        assertEquals("/tmp/EF_VID_101_proxy.mp4", updated?.proxyFilePath)
    }

    @Test
    fun audioInitFallbackLadder_prefersCamcorderAndFallsBackRateAndChannels() {
        val ladder96Stereo = ProAudioCaptureEngine.buildAudioInitCandidates(
            requestedSampleRateHz = 96_000,
            requestedChannels = 2
        )
        assertTrue(ladder96Stereo.isNotEmpty())
        // First candidate uses CAMCORDER at requested 96kHz stereo
        assertEquals(android.media.MediaRecorder.AudioSource.CAMCORDER, ladder96Stereo.first().audioSource)
        assertEquals(96_000, ladder96Stereo.first().sampleRateHz)
        assertEquals(2, ladder96Stereo.first().channels)
        // Includes 48kHz stereo fallback and 48kHz mono fallback so built-in mics without 96kHz/stereo never fail silently
        assertTrue(ladder96Stereo.any { it.sampleRateHz == 48_000 && it.channels == 2 && it.audioSource == android.media.MediaRecorder.AudioSource.CAMCORDER })
        assertTrue(ladder96Stereo.any { it.sampleRateHz == 48_000 && it.channels == 1 && it.audioSource == android.media.MediaRecorder.AudioSource.MIC })
    }

    @Test
    fun pauseResumeController_isPausedFalseDuringStoppedEosFlush() {
        val ctrl = VideoPauseResumeController(fps = 60, dropFrame = false)
        val t0 = 1_000_000_000L
        ctrl.start(t0)
        assertFalse(ctrl.isPaused)
        assertTrue(ctrl.pause(t0 + 1_000_000_000L))
        assertTrue(ctrl.isPaused)
        assertTrue(ctrl.resume(t0 + 2_000_000_000L))
        assertFalse(ctrl.isPaused)
        ctrl.stop(t0 + 3_000_000_000L)
        // STOPPED is the EOS drain phase — must NOT be treated as paused so buffered video frames flush!
        assertFalse(ctrl.isPaused)
    }

    @Test
    fun mtkAvailableHfpsIntArray_unlocks4k60And1080p60OnHevc() {
        val formatted = com.sniperoftdm.emberfrost.camera.CameraCapabilitiesProbe.formatMtkHfpsIntArray(
            intArrayOf(1920, 1080, 60, 3840, 2160, 60)
        )
        assertEquals("1920x1080@60/3840x2160@60", formatted)
        val probe = com.sniperoftdm.emberfrost.camera.CameraCapabilitiesProbe.evaluateMtkVendorHighFps(
            availableSessionKeyNames = listOf(com.sniperoftdm.emberfrost.camera.CameraCapabilitiesProbe.MTK_KEY_HFPS_MODE),
            availableRequestKeyNames = listOf(com.sniperoftdm.emberfrost.camera.CameraCapabilitiesProbe.MTK_KEY_HFPS_MODE),
            hfpsMaxResolutionsRaw = formatted
        )
        assertTrue(probe.vendor4k60Available)
        val eff = VideoCapabilitiesProber.intersectCapabilities(
            codec = VideoCodecOption.HEVC,
            sensorStreams = listOf(
                com.sniperoftdm.emberfrost.camera.SensorVideoStreamCapability(1920, 1080, 30),
                com.sniperoftdm.emberfrost.camera.SensorVideoStreamCapability(3840, 2160, 30)
            ),
            codecMaxFpsByPreset = mapOf(
                VideoResolutionPreset.FHD_1080P to 120,
                VideoResolutionPreset.UHD_4K to 60
            ),
            vendor4k60Available = probe.vendor4k60Available,
            enableVendorHighFps = true
        )
        assertEquals(60, eff.auditReport.effectiveMax.maxFps)
        assertTrue(60 in eff.supportedFpsFor(VideoResolutionPreset.UHD_4K))
        assertTrue(60 in eff.supportedFpsFor(VideoResolutionPreset.FHD_1080P))
    }
}
