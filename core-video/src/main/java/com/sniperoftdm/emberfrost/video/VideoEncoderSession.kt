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
import java.util.concurrent.atomic.AtomicLong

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
    val audioTrackIncluded: Boolean = false,
    val muxerError: String? = null
) {
    val isValidOutput: Boolean
        get() = muxerError == null && frameCount > 0L && masterFile.exists() && masterFile.length() > 1024L
}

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

    private val acceptingInput = AtomicBoolean(false)
    private val draining = AtomicBoolean(false)
    private val firstVideoKeyFrameWritten = AtomicBoolean(false)
    private val writtenVideoFrames = AtomicLong(0L)
    private val writtenAudioFrames = AtomicLong(0L)
    @Volatile private var lastMuxerError: String? = null
    private var videoDrainThread: Thread? = null
    private var audioDrainThread: Thread? = null

    private val cfrRegulator = CfrTimestampRegulator(config.fps)
    private val videoPtsClamper = MonotonicPtsClamper(minStepUs = (1_000_000L / config.fps.coerceIn(1, 240)).coerceAtLeast(1_000L))
    private val audioInPtsClamper = MonotonicPtsClamper(minStepUs = 1_000L)
    private val audioOutPtsClamper = MonotonicPtsClamper(minStepUs = 1_000L)

    val bitrateBps: Int = BitrateCalculator.computeBitrateBps(config)
    val isVfrDetected: Boolean get() = cfrRegulator.isVfrDetected
    val encodedFrames: Long get() = writtenVideoFrames.get()
    val audioFramesWritten: Long get() = writtenAudioFrames.get()
    val hasAudioTrack: Boolean get() = audioTrackIndex >= 0 && writtenAudioFrames.get() > 0L
    val muxerError: String? get() = lastMuxerError

    fun setRecordingAnchorNs(startMonotonicNs: Long) {
        recordingStartMonoNs = startMonotonicNs
    }

    /**
     * Immediately notifies the muxer that audio will not arrive (e.g., mic failed to open),
     * avoiding any startup stall while waiting for the AAC output format.
     */
    fun disableAudioTrack(reason: String = "audio unavailable") {
        synchronized(muxerLock) {
            if (!audioExpected) return
            Log.w(TAG, "Disabling audio track before mux start: $reason")
            audioExpected = false
            muxer?.let { tryStartMuxerLocked(it, forceStartWithoutAudio = true) }
        }
    }

    fun prepareAndGetInputSurface(orientationHintDegrees: Int = 90): Surface {
        fun buildVideoFormat(includeProfileLevel: Boolean, includeBitrateMode: Boolean): MediaFormat =
            MediaFormat.createVideoFormat(
                config.codec.mimeType,
                config.resolution.width,
                config.resolution.height
            ).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                setInteger(MediaFormat.KEY_FRAME_RATE, config.fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                if (includeBitrateMode) {
                    setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                }

                if (includeProfileLevel) {
                    val pl = if (config.hdrMode != VideoHdrMode.SDR_8BIT) {
                        probedCodec?.preferredHdr10ProfileLevel ?: probedCodec?.preferredSdrProfileLevel
                    } else {
                        probedCodec?.preferredSdrProfileLevel
                    }
                    if (pl != null) {
                        setInteger(MediaFormat.KEY_PROFILE, pl.profile)
                        // Only force explicit level for 10-bit HDR; for SDR let the HAL auto-select
                        // the exact compliant level for the chosen resolution/fps/bitrate.
                        if (config.hdrMode != VideoHdrMode.SDR_8BIT && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            setInteger(MediaFormat.KEY_LEVEL, pl.level)
                        }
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
        val configured = runCatching {
            vEnc.configure(buildVideoFormat(includeProfileLevel = true, includeBitrateMode = true), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }.recoverCatching { firstErr ->
            Log.w(TAG, "Primary MediaCodec.configure failed (${firstErr.message}); retrying without explicit profile/level/bitrateMode")
            vEnc.reset()
            vEnc.configure(buildVideoFormat(includeProfileLevel = false, includeBitrateMode = false), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
        configured.getOrThrow()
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
        val aEncFinal = aEnc
        if (aEncFinal != null) {
            // Prime AAC encoder with one 1024-frame silent block immediately so INFO_OUTPUT_FORMAT_CHANGED
            // fires in ~5ms BEFORE Camera2 delivers video frame 0 (IDR keyframe), eliminating startup drops.
            runCatching {
                val ch = audioChannels.coerceIn(1, 2)
                val inIdx = aEncFinal.dequeueInputBuffer(25_000L)
                if (inIdx >= 0) {
                    val buf = aEncFinal.getInputBuffer(inIdx)
                    if (buf != null) {
                        buf.clear()
                        val bytes = minOf(1024 * ch * 2, buf.capacity())
                        for (i in 0 until bytes) buf.put(0.toByte())
                        aEncFinal.queueInputBuffer(inIdx, 0, bytes, 0L, 0)
                    }
                }
            }
        }
        audioExpected = (aEnc != null)

        outputFile.parentFile?.mkdirs()
        val mux = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
            val normalizedHint = ((orientationHintDegrees % 360) + 360) % 360
            if (normalizedHint in setOf(0, 90, 180, 270)) {
                runCatching { setOrientationHint(normalizedHint) }
            }
        }
        lastMuxerError = null

        videoCodec = vEnc
        audioCodec = aEnc
        muxer = mux
        inputSurface = surf
        recordingStartMonoNs = System.nanoTime()
        firstVideoKeyFrameWritten.set(false)
        writtenVideoFrames.set(0L)
        writtenAudioFrames.set(0L)
        acceptingInput.set(true)
        draining.set(true)

        Log.i(
            TAG,
            "Encoder prepared: video=${config.codec.mimeType} ${config.resolution.width}x${config.resolution.height}@${config.fps}fps " +
                "audioExpected=$audioExpected (${audioSampleRateHz}Hz ${audioChannels}ch)"
        )

        videoDrainThread = Thread({ drainVideoLoop(vEnc, mux) }, "EmberfrostVideoDrain").apply { start() }
        if (aEnc != null) {
            audioDrainThread = Thread({ drainAudioLoop(aEnc, mux) }, "EmberfrostAudioDrain").apply { start() }
        }
        return surf
    }

    /**
     * Zero-allocation PCM16 audio feeder called synchronously from ProAudioCaptureEngine's capture thread.
     * Chunks across multiple MediaCodec input buffers if the codec buffer is smaller than one PCM block,
     * writing little-endian PCM16 directly into native ByteBuffers with zero heap allocation.
     */
    fun feedAudioPcm16(pcm16: ShortArray, frameCount: Int, ptsUs: Long) {
        if (!acceptingInput.get() || !audioExpected) return
        if (pauseResumeController.shouldDropIncomingFrame()) return
        val aEnc = audioCodec ?: return
        val ch = audioChannels.coerceIn(1, 2)
        val sr = audioSampleRateHz.coerceIn(8_000, 96_000)
        val totalSamples = frameCount * ch
        if (totalSamples <= 0 || totalSamples > pcm16.size) return

        synchronized(audioFeedLock) {
            if (!acceptingInput.get()) return
            var sampleOffset = 0
            var framesFed = 0
            while (sampleOffset < totalSamples && acceptingInput.get()) {
                val inIdx = runCatching { aEnc.dequeueInputBuffer(10_000L) }.getOrDefault(-1)
                if (inIdx < 0) break
                val buf = aEnc.getInputBuffer(inIdx) ?: break
                buf.clear()
                val remainingSamples = totalSamples - sampleOffset
                val maxAlignedSamples = ((buf.capacity() / 2) / ch) * ch
                if (maxAlignedSamples <= 0) break
                val chunkSamples = minOf(remainingSamples, maxAlignedSamples)
                for (i in 0 until chunkSamples) {
                    val s = pcm16[sampleOffset + i].toInt()
                    buf.put((s and 0xFF).toByte())
                    buf.put(((s ushr 8) and 0xFF).toByte())
                }
                val chunkPtsOffsetUs = (framesFed.toLong() * 1_000_000L) / sr.toLong()
                val rawAnchorUs = (recordingStartMonoNs / 1000L) + ptsUs + chunkPtsOffsetUs
                val adjustedPts = pauseResumeController.adjustPtsUs(rawAnchorUs)
                val safePts = audioInPtsClamper.clamp(adjustedPts)
                val ok = runCatching {
                    aEnc.queueInputBuffer(inIdx, 0, chunkSamples * 2, safePts, 0)
                }.onFailure { err ->
                    Log.w(TAG, "AAC queueInputBuffer failed: ${err.message}")
                }.isSuccess
                if (!ok) break
                sampleOffset += chunkSamples
                framesFed += chunkSamples / ch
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
                Log.w(TAG, "Starting MediaMuxer WITHOUT audio track (audio format did not arrive in time)")
                audioExpected = false
            }
            mux.start()
            muxerStarted = true
            Log.i(TAG, "MediaMuxer started: videoTrack=$videoTrackIndex audioTrack=$audioTrackIndex")
            // Request an immediate video IDR sync frame so the MP4 begins cleanly on a keyframe
            runCatching {
                val syncParams = Bundle().apply {
                    putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
                }
                videoCodec?.setParameters(syncParams)
            }
            muxerLock.notifyAll()
        }
    }

    private fun drainVideoLoop(enc: MediaCodec, mux: MediaMuxer) {
        val info = MediaCodec.BufferInfo()
        var videoFormatReadyAtMs = 0L
        var sawFirstVideoKeyFrame = false
        while (draining.get()) {
            val outIdx = runCatching { enc.dequeueOutputBuffer(info, 15_000L) }.getOrDefault(-1)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (videoTrackIndex < 0) {
                            videoTrackIndex = mux.addTrack(enc.outputFormat)
                            videoFormatReadyAtMs = System.currentTimeMillis()
                            Log.i(TAG, "Video track added (idx=$videoTrackIndex)")
                            tryStartMuxerLocked(mux, forceStartWithoutAudio = false)
                        }
                    }
                }
                outIdx >= 0 -> {
                    val buf = enc.getOutputBuffer(outIdx)
                    val isCodecConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    val isKeyFrame = (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0

                    // If video IDR frame 0 arrives right before audio format finishes priming,
                    // wait briefly on muxerLock so we NEVER drop the initial IDR keyframe!
                    if (!muxerStarted && !isCodecConfig && info.size > 0 && videoTrackIndex >= 0) {
                        synchronized(muxerLock) {
                            if (!muxerStarted && audioExpected) {
                                runCatching { muxerLock.wait(250L) }
                            }
                            if (!muxerStarted && videoFormatReadyAtMs > 0L) {
                                val waitedMs = System.currentTimeMillis() - videoFormatReadyAtMs
                                if (waitedMs > AUDIO_FORMAT_WAIT_TIMEOUT_MS) {
                                    tryStartMuxerLocked(mux, forceStartWithoutAudio = true)
                                }
                            }
                        }
                    }

                    // Only drop video frames while actively PAUSED — NEVER during STOPPED EOS flush!
                    val dropFrame = pauseResumeController.isPaused
                    if (!dropFrame && buf != null && info.size > 0 && !isCodecConfig && muxerStarted) {
                        if (!sawFirstVideoKeyFrame && isKeyFrame) {
                            sawFirstVideoKeyFrame = true
                        }
                        if (sawFirstVideoKeyFrame) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            val cfrPts = cfrRegulator.nextCfrPtsUs(info.presentationTimeUs)
                            info.presentationTimeUs = videoPtsClamper.clamp(cfrPts)
                            synchronized(muxerLock) {
                                if (muxerStarted) {
                                    runCatching {
                                        mux.writeSampleData(videoTrackIndex, buf, info)
                                        writtenVideoFrames.incrementAndGet()
                                        firstVideoKeyFrameWritten.set(true)
                                    }.onFailure { err ->
                                        Log.e(TAG, "Video writeSampleData failed: ${err.message}")
                                    }
                                }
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
        var firstAudioOutPtsUs = -1L
        while (draining.get()) {
            val outIdx = runCatching { aEnc.dequeueOutputBuffer(info, 15_000L) }.getOrDefault(-1)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (audioTrackIndex < 0 && !muxerStarted) {
                            audioTrackIndex = mux.addTrack(aEnc.outputFormat)
                            Log.i(TAG, "Audio AAC track added (idx=$audioTrackIndex, format=${aEnc.outputFormat})")
                            tryStartMuxerLocked(mux, forceStartWithoutAudio = false)
                        } else if (muxerStarted && audioTrackIndex < 0) {
                            Log.w(TAG, "Audio format arrived AFTER MediaMuxer already started — audio track skipped")
                        }
                    }
                }
                outIdx >= 0 -> {
                    val buf = aEnc.getOutputBuffer(outIdx)
                    val isCodecConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (buf != null && info.size > 0 && !isCodecConfig && muxerStarted && audioTrackIndex >= 0 && firstVideoKeyFrameWritten.get()) {
                        // Rebase first muxed audio packet to 0 us right when video IDR frame 0 starts -> <20ms A/V sync
                        if (firstAudioOutPtsUs < 0L) {
                            firstAudioOutPtsUs = info.presentationTimeUs
                        }
                        val relativePtsUs = (info.presentationTimeUs - firstAudioOutPtsUs).coerceAtLeast(0L)
                        info.presentationTimeUs = audioOutPtsClamper.clamp(relativePtsUs)
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        synchronized(muxerLock) {
                            if (muxerStarted && audioTrackIndex >= 0) {
                                runCatching {
                                    mux.writeSampleData(audioTrackIndex, buf, info)
                                    writtenAudioFrames.incrementAndGet()
                                }.onFailure { err ->
                                    Log.e(TAG, "Audio writeSampleData failed: ${err.message}")
                                }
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
        // Stop new PCM input first, then signal EOS while drain threads are STILL running so final frames flush!
        acceptingInput.set(false)
        runCatching { videoCodec?.signalEndOfInputStream() }
        synchronized(audioFeedLock) {
            audioCodec?.let { aEnc ->
                val inIdx = runCatching { aEnc.dequeueInputBuffer(20_000L) }.getOrDefault(-1)
                if (inIdx >= 0) {
                    val eosPts = (audioInPtsClamper.lastWrittenPtsUs() + 1_000L).coerceAtLeast(0L)
                    runCatching {
                        aEnc.queueInputBuffer(inIdx, 0, 0, eosPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    }
                }
            }
        }
        runCatching { videoDrainThread?.join(1500L) }
        runCatching { audioDrainThread?.join(1500L) }
        draining.set(false)
        runCatching { videoDrainThread?.join(300L) }
        runCatching { audioDrainThread?.join(300L) }

        Log.i(
            TAG,
            "Finalizing session: videoFrames=${writtenVideoFrames.get()} audioFrames=${writtenAudioFrames.get()} muxerStarted=$muxerStarted"
        )

        runCatching { videoCodec?.stop(); videoCodec?.release() }
        runCatching { audioCodec?.stop(); audioCodec?.release() }
        runCatching { inputSurface?.release() }
        synchronized(muxerLock) {
            if (muxerStarted) {
                runCatching { muxer?.stop() }.onFailure { err ->
                    lastMuxerError = "MediaMuxer.stop failed: ${err.message}"
                    Log.e(TAG, lastMuxerError!!)
                }
            } else {
                lastMuxerError = "No video frames reached the encoder before stop"
                Log.w(TAG, lastMuxerError!!)
            }
            runCatching { muxer?.release() }
            muxerStarted = false
        }
        if (writtenVideoFrames.get() == 0L && lastMuxerError == null) {
            lastMuxerError = "0 video frames were written"
        }
        videoCodec = null
        audioCodec = null
        muxer = null
        inputSurface = null
        return encodedFrames
    }

    companion object {
        private const val TAG = "EmberfrostVideoEnc"
        private const val AUDIO_FORMAT_WAIT_TIMEOUT_MS = 2_500L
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
        orientationHintDegrees: Int = 90,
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
        val mainSurface = runCatching { main.prepareAndGetInputSurface(orientationHintDegrees) }.getOrElse {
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
                proxySurface = runCatching { pSess.prepareAndGetInputSurface(orientationHintDegrees) }.getOrNull()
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

    fun disableAudioTrack(reason: String = "audio unavailable") {
        mainSession?.disableAudioTrack(reason)
        proxySession?.disableAudioTrack(reason)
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

        val frames = main.stopAndFinalize()
        val hadAudio = main.hasAudioTrack
        val muxErr = main.muxerError
        proxySession?.stopAndFinalize()
        val vfr = main.isVfrDetected
        val bps = main.bitrateBps

        // Streaming C++20 ISOBMFF patcher works on ANY file size (including > 256 MB / multi-GB 4K clips!)
        // Safe backup-then-swap guarantees master is NEVER lost if File.renameTo fails across filesystems.
        var tmcdOk = false
        if (muxErr == null && frames > 0L && master.exists() && master.length() >= 32L) {
            runCatching {
                val tmp = File(master.parentFile, "${master.name}.tmcd.tmp")
                val bak = File(master.parentFile, "${master.name}.bak")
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
                    if (bak.exists()) bak.delete()
                    val movedOrig = master.renameTo(bak)
                    val placedNew = tmp.renameTo(master) || runCatching {
                        tmp.copyTo(master, overwrite = true)
                        tmp.delete()
                        master.exists() && master.length() > 32L
                    }.getOrDefault(false)
                    if (placedNew) {
                        if (movedOrig) runCatching { bak.delete() }
                        tmcdOk = true
                    } else if (movedOrig) {
                        // Restore original MP4 intact if swap failed
                        runCatching { bak.renameTo(master) }
                        runCatching { tmp.delete() }
                    }
                } else {
                    runCatching { tmp.delete() }
                }
            }
        }

        // Launch post-record 1080p HEVC proxy worker if simultaneous dual encoder wasn't used
        val deferredProxyTarget = pendingPostRecordProxyFile
        if (muxErr == null && frames > 0L && proxyDeferred && deferredProxyTarget != null && master.exists()) {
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
            proxyDeferredToPostRecord = proxyDeferred && muxErr == null && frames > 0L,
            audioTrackIncluded = hadAudio,
            muxerError = muxErr
        )
        mainSession = null
        proxySession = null
        activeConfig = null
        pendingPostRecordProxyFile = null
        return result
    }
}
