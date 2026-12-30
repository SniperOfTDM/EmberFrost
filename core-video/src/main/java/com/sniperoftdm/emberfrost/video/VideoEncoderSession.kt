package com.sniperoftdm.emberfrost.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Surface
import com.sniperoftdm.emberfrost.camera.VideoSurfaceBundle
import com.sniperoftdm.emberfrost.camera.VideoSurfaceHandoff
import com.sniperoftdm.emberfrost.nativecore.EmberfrostNative
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class RecordedVideoClipResult(
    val masterFile: File,
    val proxyFile: File?,
    val codec: VideoCodecOption,
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrateBps: Int,
    val hdrMode: VideoHdrMode,
    val frameCount: Long,
    val vfrWarningDetected: Boolean,
    val tmcdPatched: Boolean,
    val proxyDeferredToPostRecord: Boolean,
    val audioTrackIncluded: Boolean = false
)

/**
 * Clean-room Hardware A/V Video Encoder Session wrapping:
 *   - Hardware MediaCodec Surface-input video encoder (explicit profile/level + HLG10/HDR10 tags)
 *   - AAC-LC MediaCodec audio encoder (48 kHz, 128-192 kbps) fed zero-alloc from ProAudioCaptureEngine
 *   - Synchronized dual-track MediaMuxer starting once BOTH video & audio formats arrive
 *   - Real pause/resume via PARAMETER_KEY_SUSPEND / PARAMETER_KEY_OFFSET_TIME + monotonic PTS clamp
 *   - Shared System.nanoTime() A/V anchor
 */
class VideoEncoderSession(
    private val outputFile: File,
    private val config: VideoRecordingConfig,
    private val probedCodec: ProbedVideoCodecInfo?,
    private val enableAudioTrack: Boolean = true,
    private val audioSampleRateHz: Int = 48_000,
    private val audioChannels: Int = 2,
    private val pauseResumeController: VideoPauseResumeController = VideoPauseResumeController(config.fps, config.dropFrameTimecode)
) {
    private var videoCodec: MediaCodec? = null
    private var audioCodec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var inputSurface: Surface? = null

    private val muxerLock = Object()
    private val audioFeedLock = Any()
    private var videoTrackIndex: Int = -1
    private var audioTrackIndex: Int = -1
    @Volatile private var muxerStarted: Boolean = false
    @Volatile private var audioExpected: Boolean = enableAudioTrack
    @Volatile private var recordingStartMonoNs: Long = 0L
    @Volatile private var pauseEnteredNs: Long = 0L
    @Volatile private var hardwareSuspendActive: Boolean = false

    private val running = AtomicBoolean(false)
    private var videoDrainThread: Thread? = null
    private var audioDrainThread: Thread? = null

    private val cfrRegulator = CfrTimestampRegulator(config.fps)
    private val videoPtsClamper = MonotonicPtsClamper(minStepUs = (1_000_000L / config.fps.coerceIn(1, 240)).coerceAtLeast(1_000L))
    private val audioPtsClamper = MonotonicPtsClamper(minStepUs = 1_000L)

    val bitrateBps: Int = BitrateCalculator.computeBitrateBps(config)
    val isVfrDetected: Boolean get() = cfrRegulator.isVfrDetected
    val encodedFrames: Long get() = cfrRegulator.currentFrameCount()
    val hasAudioTrack: Boolean get() = audioTrackIndex >= 0

    fun setRecordingAnchorNs(startMonotonicNs: Long) {
        recordingStartMonoNs = startMonotonicNs
    }

    fun prepareAndGetInputSurface(): Surface {
        val videoFormat = MediaFormat.createVideoFormat(
            config.codec.mimeType,
            config.resolution.width,
            config.resolution.height
        ).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, config.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)

            val pl = if (config.hdrMode != VideoHdrMode.SDR_8BIT) {
                probedCodec?.preferredHdr10ProfileLevel ?: probedCodec?.preferredSdrProfileLevel
            } else {
                probedCodec?.preferredSdrProfileLevel
            }
            if (pl != null) {
                setInteger(MediaFormat.KEY_PROFILE, pl.profile)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    setInteger(MediaFormat.KEY_LEVEL, pl.level)
                }
            }

            if (config.hdrMode != VideoHdrMode.SDR_8BIT && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020)
                setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                setInteger(
                    MediaFormat.KEY_COLOR_TRANSFER,
                    if (config.hdrMode == VideoHdrMode.HLG10) MediaFormat.COLOR_TRANSFER_HLG
                    else MediaFormat.COLOR_TRANSFER_ST2084
                )
            }
        }

        val vEnc = MediaCodec.createEncoderByType(config.codec.mimeType)
        vEnc.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surf = vEnc.createInputSurface()
        vEnc.start()

        // Configure AAC-LC audio encoder (48kHz stereo @ 192 kbps or mono @ 128 kbps)
        var aEnc: MediaCodec? = null
        if (enableAudioTrack) {
            val ch = audioChannels.coerceIn(1, 2)
            val sr = audioSampleRateHz.coerceIn(44_100, 96_000)
            val audioBitrate = if (ch == 2) 192_000 else 128_000
            aEnc = runCatching {
                val aFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sr, ch).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, audioBitrate)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
                }
                MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                    configure(aFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    start()
                }
            }.onFailure {
                Log.w(TAG, "AAC encoder init failed, falling back to video-only: ${it.message}")
            }.getOrNull()
        }
        audioExpected = (aEnc != null)

        outputFile.parentFile?.mkdirs()
        val mux = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        videoCodec = vEnc
        audioCodec = aEnc
        muxer = mux
        inputSurface = surf
        recordingStartMonoNs = System.nanoTime()
        running.set(true)

        videoDrainThread = Thread({ drainVideoLoop(vEnc, mux) }, "EmberfrostVideoDrain").apply { start() }
        if (aEnc != null) {
            audioDrainThread = Thread({ drainAudioLoop(aEnc, mux) }, "EmberfrostAudioDrain").apply { start() }
        }
        return surf
    }

    /**
     * Zero-allocation PCM16 audio feeder called synchronously from ProAudioCaptureEngine's capture thread.
     * Writes directly into MediaCodec's native input ByteBuffer (little-endian PCM16) without heap allocs.
     */
    fun feedAudioPcm16(pcm16: ShortArray, frameCount: Int, ptsUs: Long) {
        if (!running.get() || !audioExpected) return
        if (pauseResumeController.shouldDropIncomingFrame()) return
        val aEnc = audioCodec ?: return
        val sampleCount = frameCount * audioChannels.coerceIn(1, 2)
        if (sampleCount <= 0 || sampleCount > pcm16.size) return

        synchronized(audioFeedLock) {
            if (!running.get()) return
            val inIdx = runCatching { aEnc.dequeueInputBuffer(5_000L) }.getOrDefault(-1)
            if (inIdx < 0) return
            val buf = aEnc.getInputBuffer(inIdx) ?: return
            buf.clear()
            val maxSamples = minOf(sampleCount, buf.capacity() / 2)
            for (i in 0 until maxSamples) {
                val s = pcm16[i].toInt()
                buf.put((s and 0xFF).toByte())
                buf.put(((s ushr 8) and 0xFF).toByte())
            }
            val rawAnchorUs = (recordingStartMonoNs / 1000L) + ptsUs
            val adjustedPts = pauseResumeController.adjustPtsUs(rawAnchorUs)
            val safePts = audioPtsClamper.clamp(adjustedPts)
            runCatching {
                aEnc.queueInputBuffer(inIdx, 0, maxSamples * 2, safePts, 0)
            }
        }
    }

    /**
     * Real hardware Pause / Resume:
     * Uses PARAMETER_KEY_SUSPEND + PARAMETER_KEY_OFFSET_TIME (API 29+) on the Surface-input encoder;
     * falls back cleanly to drop + PTS rebase if the HAL rejects setParameters.
     */
    fun setPaused(paused: Boolean, nowMonotonicNs: Long = System.nanoTime()) {
        val vEnc = videoCodec ?: return
        if (paused) {
            pauseEnteredNs = nowMonotonicNs
            val params = Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_SUSPEND, 1)
            }
            val ok = runCatching { vEnc.setParameters(params) }.isSuccess
            hardwareSuspendActive = ok
            if (!ok) {
                Log.w(TAG, "PARAMETER_KEY_SUSPEND unsupported; using software drop+PTS rebase fallback")
            }
        } else {
            val pausedDurationUs = if (pauseEnteredNs > 0L && nowMonotonicNs > pauseEnteredNs) {
                (nowMonotonicNs - pauseEnteredNs) / 1000L
            } else 0L
            pauseEnteredNs = 0L
            val params = Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_SUSPEND, 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pausedDurationUs > 0L) {
                    putLong(MediaCodec.PARAMETER_KEY_OFFSET_TIME, pausedDurationUs)
                }
            }
            val ok = runCatching { vEnc.setParameters(params) }.isSuccess
            if (!ok) {
                Log.w(TAG, "PARAMETER_KEY_OFFSET_TIME unsupported; continuing monotonic PTS rebase fallback")
            }
            hardwareSuspendActive = false
        }
    }

    private fun tryStartMuxerLocked(mux: MediaMuxer, forceStartWithoutAudio: Boolean = false) {
        if (muxerStarted) return
        val videoReady = videoTrackIndex >= 0
        val audioReady = !audioExpected || audioTrackIndex >= 0 || forceStartWithoutAudio
        if (videoReady && audioReady) {
            if (forceStartWithoutAudio && audioTrackIndex < 0) {
                audioExpected = false
            }
            mux.start()
            muxerStarted = true
            muxerLock.notifyAll()
        }
    }

    private fun drainVideoLoop(enc: MediaCodec, mux: MediaMuxer) {
        val info = MediaCodec.BufferInfo()
        var videoFormatReadyAtMs = 0L
        while (running.get()) {
            val outIdx = runCatching { enc.dequeueOutputBuffer(info, 15_000L) }.getOrDefault(-1)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (videoTrackIndex < 0) {
                            videoTrackIndex = mux.addTrack(enc.outputFormat)
                            videoFormatReadyAtMs = System.currentTimeMillis()
                            tryStartMuxerLocked(mux, forceStartWithoutAudio = false)
                        }
                    }
                }
                outIdx >= 0 -> {
                    val buf = enc.getOutputBuffer(outIdx)
                    if (!muxerStarted && videoTrackIndex >= 0 && videoFormatReadyAtMs > 0L) {
                        val waitedMs = System.currentTimeMillis() - videoFormatReadyAtMs
                        if (waitedMs > 450L) {
                            synchronized(muxerLock) {
                                tryStartMuxerLocked(mux, forceStartWithoutAudio = true)
                            }
                        }
                    }

                    val dropFrame = pauseResumeController.shouldDropIncomingFrame()
                    if (!dropFrame && buf != null && info.size > 0 &&
                        (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted
                    ) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        val cfrPts = cfrRegulator.nextCfrPtsUs(info.presentationTimeUs)
                        info.presentationTimeUs = videoPtsClamper.clamp(cfrPts)
                        synchronized(muxerLock) {
                            if (muxerStarted) {
                                runCatching { mux.writeSampleData(videoTrackIndex, buf, info) }
                            }
                        }
                    }
                    enc.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    private fun drainAudioLoop(aEnc: MediaCodec, mux: MediaMuxer) {
        val info = MediaCodec.BufferInfo()
        while (running.get()) {
            val outIdx = runCatching { aEnc.dequeueOutputBuffer(info, 15_000L) }.getOrDefault(-1)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (audioTrackIndex < 0 && !muxerStarted) {
                            audioTrackIndex = mux.addTrack(aEnc.outputFormat)
                            tryStartMuxerLocked(mux, forceStartWithoutAudio = false)
                        }
                    }
                }
                outIdx >= 0 -> {
                    val buf = aEnc.getOutputBuffer(outIdx)
                    if (buf != null && info.size > 0 &&
                        (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                        muxerStarted && audioTrackIndex >= 0
                    ) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        synchronized(muxerLock) {
                            if (muxerStarted && audioTrackIndex >= 0) {
                                runCatching { mux.writeSampleData(audioTrackIndex, buf, info) }
                            }
                        }
                    }
                    aEnc.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    fun stopAndFinalize(): Long {
        running.set(false)
        runCatching { videoCodec?.signalEndOfInputStream() }
        synchronized(audioFeedLock) {
            audioCodec?.let { aEnc ->
                val inIdx = runCatching { aEnc.dequeueInputBuffer(5_000L) }.getOrDefault(-1)
                if (inIdx >= 0) {
                    runCatching { aEnc.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM) }
                }
            }
        }
        runCatching { videoDrainThread?.join(1500L) }
        runCatching { audioDrainThread?.join(1000L) }
        runCatching { videoCodec?.stop(); videoCodec?.release() }
        runCatching { audioCodec?.stop(); audioCodec?.release() }
        runCatching { inputSurface?.release() }
        synchronized(muxerLock) {
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
            muxerStarted = false
        }
        videoCodec = null
        audioCodec = null
        muxer = null
        inputSurface = null
        return encodedFrames
    }

    companion object {
        private const val TAG = "EmberfrostVideoEnc"
    }
}

/**
 * High-level Cinema Video Recorder orchestrating:
 *   - Hardware A/V codec probing + dual-encoder resource check (with real post-record 1080p HEVC proxy)
 *   - Clean handoff to `core-camera` via `VideoSurfaceHandoff` (zero duplicated Camera2 code)
 *   - Real Pause/Resume propagation to active VideoEncoderSession(s)
 *   - Streaming C++20 ISOBMFF `moov/trak[tmcd]` + markers patcher supporting > 256 MB / multi-GB files
 */
class EmberfrostVideoRecorder(
    private val handoff: VideoSurfaceHandoff
) {
    private var mainSession: VideoEncoderSession? = null
    private var proxySession: VideoEncoderSession? = null
    private var activeConfig: VideoRecordingConfig? = null
    private var activeMasterFile: File? = null
    private var activeProxyFile: File? = null
    private var pendingPostRecordProxyFile: File? = null
    private var proxyDeferred: Boolean = false

    fun startRecording(
        masterOutputFile: File,
        proxyOutputFile: File?,
        config: VideoRecordingConfig,
        probedCodecs: List<ProbedVideoCodecInfo>,
        onStarted: () -> Unit,
        onError: (String) -> Unit,
        requiresHighSpeedSession: Boolean = config.fps >= 120,
        enableMtkVendorHfps: Boolean = false,
        enableAudio: Boolean = true,
        audioSampleRateHz: Int = 48_000,
        audioChannels: Int = 2,
        pauseResumeController: VideoPauseResumeController = VideoPauseResumeController(config.fps, config.dropFrameTimecode)
    ) {
        val chosenCodec = probedCodecs.firstOrNull { it.codec == config.codec }
        val main = VideoEncoderSession(
            outputFile = masterOutputFile,
            config = config,
            probedCodec = chosenCodec,
            enableAudioTrack = enableAudio,
            audioSampleRateHz = audioSampleRateHz,
            audioChannels = audioChannels,
            pauseResumeController = pauseResumeController
        )
        val mainSurface = runCatching { main.prepareAndGetInputSurface() }.getOrElse {
            onError("Failed to start ${config.codec.label} encoder: ${it.message}")
            return
        }

        // Dual-encoder resource guard: simultaneous proxy if >= 2 instances & regular session, else post-record transcode
        var proxySurface: Surface? = null
        proxyDeferred = false
        pendingPostRecordProxyFile = null
        if (config.enableProxy1080p && proxyOutputFile != null) {
            if ((chosenCodec?.maxSupportedInstances ?: 1) >= 2 && !requiresHighSpeedSession && config.fps < 120) {
                val proxyCfg = config.copy(
                    codec = VideoCodecOption.HEVC,
                    resolution = VideoResolutionPreset.FHD_1080P,
                    hdrMode = VideoHdrMode.SDR_8BIT,
                    bitratePreset = BitratePreset.LOW,
                    enableProxy1080p = false
                )
                val pSess = VideoEncoderSession(
                    outputFile = proxyOutputFile,
                    config = proxyCfg,
                    probedCodec = probedCodecs.firstOrNull { it.codec == VideoCodecOption.HEVC },
                    enableAudioTrack = enableAudio,
                    audioSampleRateHz = audioSampleRateHz,
                    audioChannels = audioChannels,
                    pauseResumeController = pauseResumeController
                )
                proxySurface = runCatching { pSess.prepareAndGetInputSurface() }.getOrNull()
                if (proxySurface != null) {
                    proxySession = pSess
                } else {
                    proxyDeferred = true
                    pendingPostRecordProxyFile = proxyOutputFile
                }
            } else {
                proxyDeferred = true
                pendingPostRecordProxyFile = proxyOutputFile
            }
        }

        mainSession = main
        activeConfig = config
        activeMasterFile = masterOutputFile
        activeProxyFile = if (proxySurface != null) proxyOutputFile else null

        handoff.attachVideoRecordSurfaces(
            bundle = VideoSurfaceBundle(
                mainRecordSurface = mainSurface,
                proxyRecordSurface = proxySurface,
                targetFps = config.fps,
                enableHlg10DynamicRange = config.hdrMode == VideoHdrMode.HLG10,
                width = config.resolution.width,
                height = config.resolution.height,
                requiresHighSpeedSession = requiresHighSpeedSession,
                enableMtkVendorHfps = enableMtkVendorHfps,
                codecMimeType = config.codec.mimeType
            ),
            onSessionActive = onStarted,
            onSessionError = onError
        )
    }

    fun setRecordingAnchorNs(startMonotonicNs: Long) {
        mainSession?.setRecordingAnchorNs(startMonotonicNs)
        proxySession?.setRecordingAnchorNs(startMonotonicNs)
    }

    fun feedAudioPcm16(pcm16: ShortArray, frameCount: Int, ptsUs: Long) {
        mainSession?.feedAudioPcm16(pcm16, frameCount, ptsUs)
        proxySession?.feedAudioPcm16(pcm16, frameCount, ptsUs)
    }

    fun pause(nowMonotonicNs: Long = System.nanoTime()) {
        mainSession?.setPaused(true, nowMonotonicNs)
        proxySession?.setPaused(true, nowMonotonicNs)
    }

    fun resume(nowMonotonicNs: Long = System.nanoTime()) {
        mainSession?.setPaused(false, nowMonotonicNs)
        proxySession?.setPaused(false, nowMonotonicNs)
    }

    fun stopAndPatchTimecode(
        metadataJson: String = "{}",
        onPostRecordProxyReady: ((File) -> Unit)? = null
    ): RecordedVideoClipResult? {
        handoff.detachVideoRecordSurfaces()
        val cfg = activeConfig ?: return null
        val master = activeMasterFile ?: return null
        val main = mainSession ?: return null

        val hadAudio = main.hasAudioTrack
        val frames = main.stopAndFinalize()
        proxySession?.stopAndFinalize()
        val vfr = main.isVfrDetected
        val bps = main.bitrateBps

        // Streaming C++20 ISOBMFF patcher works on ANY file size (including > 256 MB / multi-GB 4K clips!)
        var tmcdOk = false
        if (master.exists() && master.length() >= 32L) {
            runCatching {
                val tmp = File(master.parentFile, "${master.name}.tmcd.tmp")
                val streamed = EmberfrostNative.patchMp4FileStreamingWithTmcdAndMarkers(
                    inputPath = master.absolutePath,
                    outputPath = tmp.absolutePath,
                    hours = cfg.startTimecodeHours,
                    minutes = cfg.startTimecodeMinutes,
                    seconds = cfg.startTimecodeSeconds,
                    frames = cfg.startTimecodeFrames,
                    nominalFps = cfg.fps,
                    dropFrame = cfg.dropFrameTimecode,
                    durationFrames = frames.coerceAtLeast(1L).toInt(),
                    reelName = cfg.reelName,
                    metadataJson = metadataJson
                )
                if (streamed && tmp.exists() && tmp.length() > master.length()) {
                    if (master.delete() && tmp.renameTo(master)) {
                        tmcdOk = true
                    } else if (tmp.renameTo(master)) {
                        tmcdOk = true
                    }
                } else {
                    runCatching { tmp.delete() }
                }
            }
        }

        // Launch post-record 1080p HEVC proxy worker if simultaneous dual encoder wasn't used
        val deferredProxyTarget = pendingPostRecordProxyFile
        if (proxyDeferred && deferredProxyTarget != null && master.exists()) {
            PostRecordProxyTranscoder.transcodeTo1080pHevcAsync(
                masterFile = master,
                proxyOutputFile = deferredProxyTarget,
                sourceWidth = cfg.resolution.width,
                sourceHeight = cfg.resolution.height,
                fps = cfg.fps
            ) { finishedProxy ->
                if (finishedProxy != null) {
                    onPostRecordProxyReady?.invoke(finishedProxy)
                }
            }
        }

        val result = RecordedVideoClipResult(
            masterFile = master,
            proxyFile = activeProxyFile,
            codec = cfg.codec,
            width = cfg.resolution.width,
            height = cfg.resolution.height,
            fps = cfg.fps,
            bitrateBps = bps,
            hdrMode = cfg.hdrMode,
            frameCount = frames,
            vfrWarningDetected = vfr,
            tmcdPatched = tmcdOk,
            proxyDeferredToPostRecord = proxyDeferred,
            audioTrackIncluded = hadAudio
        )
        mainSession = null
        proxySession = null
        activeConfig = null
        pendingPostRecordProxyFile = null
        return result
    }
}
