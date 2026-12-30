package com.sniperoftdm.emberfrost.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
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
    val proxyDeferredToPostRecord: Boolean
)

/**
 * Clean-room Hardware Video Encoder Session wrapping Android MediaCodec Surface-input + MediaMuxer,
 * explicit `(profile, level)` configuration, HLG10/HDR10 BT.2020 color tags, and CFR timestamp regulation.
 */
class VideoEncoderSession(
    private val outputFile: File,
    private val config: VideoRecordingConfig,
    private val probedCodec: ProbedVideoCodecInfo?
) {
    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var inputSurface: Surface? = null
    private var videoTrackIndex: Int = -1
    private var muxerStarted: Boolean = false
    private val running = AtomicBoolean(false)
    private var drainThread: Thread? = null
    private val cfrRegulator = CfrTimestampRegulator(config.fps)

    val bitrateBps: Int = BitrateCalculator.computeBitrateBps(config)
    val isVfrDetected: Boolean get() = cfrRegulator.isVfrDetected
    val encodedFrames: Long get() = cfrRegulator.currentFrameCount()

    fun prepareAndGetInputSurface(): Surface {
        val format = MediaFormat.createVideoFormat(
            config.codec.mimeType,
            config.resolution.width,
            config.resolution.height
        ).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, config.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)

            // Apply explicit probed (profile, level) pair instead of leaving H.264 on Baseline!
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

        val enc = MediaCodec.createEncoderByType(config.codec.mimeType)
        enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surf = enc.createInputSurface()
        enc.start()

        outputFile.parentFile?.mkdirs()
        val mux = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        codec = enc
        muxer = mux
        inputSurface = surf
        running.set(true)
        drainThread = Thread({ drainLoop(enc, mux) }, "EmberfrostVideoDrain").apply { start() }
        return surf
    }

    private fun drainLoop(enc: MediaCodec, mux: MediaMuxer) {
        val info = MediaCodec.BufferInfo()
        while (running.get()) {
            val outIdx = runCatching { enc.dequeueOutputBuffer(info, 15_000L) }.getOrDefault(-1)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        videoTrackIndex = mux.addTrack(enc.outputFormat)
                        mux.start()
                        muxerStarted = true
                    }
                }
                outIdx >= 0 -> {
                    val buf = enc.getOutputBuffer(outIdx)
                    if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        info.presentationTimeUs = cfrRegulator.nextCfrPtsUs(info.presentationTimeUs)
                        mux.writeSampleData(videoTrackIndex, buf, info)
                    }
                    enc.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    fun stopAndFinalize(): Long {
        running.set(false)
        runCatching { codec?.signalEndOfInputStream() }
        runCatching { drainThread?.join(1500L) }
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { inputSurface?.release() }
        if (muxerStarted) {
            runCatching { muxer?.stop() }
        }
        runCatching { muxer?.release() }
        codec = null
        muxer = null
        inputSurface = null
        muxerStarted = false
        return encodedFrames
    }
}

/**
 * High-level Cinema Video Recorder orchestrating:
 *   - Hardware codec probing + dual-encoder resource check (falling back to post-record proxy if <2 encoders)
 *   - Clean handoff to `core-camera` via `VideoSurfaceHandoff` (zero duplicated Camera2 code)
 *   - Post-finalize C++20 ISOBMFF `moov/trak[tmcd]` + cinema metadata injection on top of MediaMuxer output
 */
class EmberfrostVideoRecorder(
    private val handoff: VideoSurfaceHandoff
) {
    private var mainSession: VideoEncoderSession? = null
    private var proxySession: VideoEncoderSession? = null
    private var activeConfig: VideoRecordingConfig? = null
    private var activeMasterFile: File? = null
    private var activeProxyFile: File? = null
    private var proxyDeferred: Boolean = false

    fun startRecording(
        masterOutputFile: File,
        proxyOutputFile: File?,
        config: VideoRecordingConfig,
        probedCodecs: List<ProbedVideoCodecInfo>,
        onStarted: () -> Unit,
        onError: (String) -> Unit,
        requiresHighSpeedSession: Boolean = config.fps >= 120,
        enableMtkVendorHfps: Boolean = false
    ) {
        val chosenCodec = probedCodecs.firstOrNull { it.codec == config.codec }
        val main = VideoEncoderSession(masterOutputFile, config, chosenCodec)
        val mainSurface = runCatching { main.prepareAndGetInputSurface() }.getOrElse {
            onError("Failed to start ${config.codec.label} encoder: ${it.message}")
            return
        }

        // Dual-encoder resource guard: only open simultaneous proxy encoder if SoC supports >= 2 instances!
        var proxySurface: Surface? = null
        proxyDeferred = false
        if (config.enableProxy1080p && proxyOutputFile != null) {
            if ((chosenCodec?.maxSupportedInstances ?: 1) >= 2 && config.fps < 120) {
                val proxyCfg = config.copy(
                    codec = VideoCodecOption.HEVC,
                    resolution = VideoResolutionPreset.FHD_1080P,
                    hdrMode = VideoHdrMode.SDR_8BIT,
                    bitratePreset = BitratePreset.LOW,
                    enableProxy1080p = false
                )
                val pSess = VideoEncoderSession(proxyOutputFile, proxyCfg, probedCodecs.firstOrNull { it.codec == VideoCodecOption.HEVC })
                proxySurface = runCatching { pSess.prepareAndGetInputSurface() }.getOrNull()
                if (proxySurface != null) {
                    proxySession = pSess
                } else {
                    proxyDeferred = true
                }
            } else {
                proxyDeferred = true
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

    fun stopAndPatchTimecode(metadataJson: String = "{}"): RecordedVideoClipResult? {
        handoff.detachVideoRecordSurfaces()
        val cfg = activeConfig ?: return null
        val master = activeMasterFile ?: return null
        val main = mainSession ?: return null

        val frames = main.stopAndFinalize()
        proxySession?.stopAndFinalize()
        val vfr = main.isVfrDetected
        val bps = main.bitrateBps

        // Post-process MediaMuxer MP4 with C++20 ISOBMFF patcher to inject standard moov/trak[tmcd] + markers
        var tmcdOk = false
        if (master.exists() && master.length() in 32L..(256L * 1024L * 1024L)) {
            runCatching {
                val raw = master.readBytes()
                val patched = EmberfrostNative.patchMp4WithTmcdAndMarkers(
                    mp4Bytes = raw,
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
                if (patched != null && patched.size > raw.size) {
                    val tmp = File(master.parentFile, "${master.name}.tmcd.tmp")
                    tmp.writeBytes(patched)
                    if (tmp.renameTo(master)) tmcdOk = true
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
            proxyDeferredToPostRecord = proxyDeferred
        )
        mainSession = null
        proxySession = null
        activeConfig = null
        return result
    }
}
