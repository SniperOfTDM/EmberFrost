package com.sniperoftdm.emberfrost.video

import android.media.MediaFormat
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Serializable
enum class VideoCodecOption(val mimeType: String, val label: String) {
    H264(MediaFormat.MIMETYPE_VIDEO_AVC, "H.264"),
    HEVC(MediaFormat.MIMETYPE_VIDEO_HEVC, "HEVC"),
    AV1("video/av01", "AV1")
}

@Serializable
enum class VideoContainerFormat(
    val extension: String,
    val label: String,
    val isNativelySupportedByMediaMuxer: Boolean = false
) {
    MP4("mp4", "MP4", true),
    MOV("mov", "MOV (Unavailable on MediaMuxer)", false),
    FRAGMENTED_MP4("mp4", "fMP4 (Unavailable on MediaMuxer)", false);

    companion object {
        /** Honest container list supported natively by Android MediaMuxer (no silent MP4-as-MOV stubs). */
        fun supportedEntries(): List<VideoContainerFormat> = entries.filter { it.isNativelySupportedByMediaMuxer }
    }
}

@Serializable
enum class VideoHdrMode(val label: String, val bitDepth: Int) {
    SDR_8BIT("SDR 8-bit", 8),
    HLG10("HLG10 10-bit", 10),
    HDR10("HDR10 10-bit", 10)
}

@Serializable
enum class BitratePreset(val label: String, val bitsPerPixelFactor: Float) {
    LOW("Low", 0.08f),
    MEDIUM("Medium", 0.14f),
    HIGH("High", 0.22f),
    CINEMA_MAX("Cinema Max", 0.34f)
}

@Serializable
enum class VideoResolutionPreset(val width: Int, val height: Int, val label: String) {
    HD_720P(1280, 720, "720p"),
    FHD_1080P(1920, 1080, "1080p"),
    UHD_4K(3840, 2160, "4K"),
    UHD_8K(7680, 4320, "8K")
}

data class CodecProfileLevelPair(
    val profile: Int,
    val level: Int,
    val profileLabel: String,
    val supports10BitHdr: Boolean
)

enum class ProxyExecutionStrategy(val label: String) {
    SIMULTANEOUS_DUAL_ENCODER("Dual Hardware Encoders (Live Proxy)"),
    POST_CAPTURE_TRANSCODE("Single Encoder (Post-Record 1080p Proxy)")
}

data class ProbedVideoCodecInfo(
    val codec: VideoCodecOption,
    val encoderName: String,
    val profileLevels: List<CodecProfileLevelPair>,
    val preferredSdrProfileLevel: CodecProfileLevelPair?,
    val preferredHdr10ProfileLevel: CodecProfileLevelPair?,
    val maxSupportedInstances: Int,
    val supports10BitHdr: Boolean,
    val maxWidth: Int = 3840,
    val maxHeight: Int = 2160,
    val maxFpsAtMaxRes: Int = 60,
    val maxFpsByPreset: Map<VideoResolutionPreset, Int> = mapOf(
        VideoResolutionPreset.HD_720P to 60,
        VideoResolutionPreset.FHD_1080P to 60,
        VideoResolutionPreset.UHD_4K to 60
    )
) {
    val proxyStrategy: ProxyExecutionStrategy
        get() = if (maxSupportedInstances >= 2) {
            ProxyExecutionStrategy.SIMULTANEOUS_DUAL_ENCODER
        } else ProxyExecutionStrategy.POST_CAPTURE_TRANSCODE
}

data class VideoModeCapability(
    val width: Int,
    val height: Int,
    val maxFps: Int
) {
    val pixelCount: Long get() = width.toLong() * height.toLong()

    val resolutionPreset: VideoResolutionPreset?
        get() = VideoResolutionPreset.entries.lastOrNull { width >= it.width && height >= it.height }

    val label: String
        get() {
            val resLabel = resolutionPreset?.label ?: "${width}x${height}"
            return "${resLabel}${maxFps}"
        }
}

data class CapabilityAuditReport(
    val codec: VideoCodecOption,
    val sensorMax: VideoModeCapability,
    val codecMax: VideoModeCapability,
    val effectiveMax: VideoModeCapability,
    val reasonIfClamped: String?,
    val highSpeedMax: VideoModeCapability? = null,
    val camcorderMax: VideoModeCapability? = null,
    val vendor4k60Available: Boolean = false
) {
    val isClamped: Boolean get() = reasonIfClamped != null
}

data class EffectiveVideoCapabilities(
    val codec: VideoCodecOption,
    val supportedResolutions: List<VideoResolutionPreset>,
    val supportedFpsByResolution: Map<VideoResolutionPreset, List<Int>>,
    val auditReport: CapabilityAuditReport,
    val highSpeedRequiredPairs: Set<Pair<VideoResolutionPreset, Int>> = emptySet(),
    val highSpeedSizesByPreset: Map<VideoResolutionPreset, Pair<Int, Int>> = emptyMap()
) {
    fun supports(resolution: VideoResolutionPreset, fps: Int): Boolean =
        supportedFpsByResolution[resolution]?.contains(fps) == true

    fun supportedFpsFor(resolution: VideoResolutionPreset): List<Int> =
        supportedFpsByResolution[resolution].orEmpty()

    fun maxFpsFor(resolution: VideoResolutionPreset): Int =
        supportedFpsByResolution[resolution]?.maxOrNull() ?: 30

    fun requiresHighSpeedSession(resolution: VideoResolutionPreset, fps: Int): Boolean =
        (resolution to fps) in highSpeedRequiredPairs

    fun matchingHighSpeedSize(resolution: VideoResolutionPreset): Pair<Int, Int>? =
        highSpeedSizesByPreset[resolution]
}

data class ClampedVideoConfigResult(
    val config: VideoRecordingConfig,
    val wasClamped: Boolean,
    val friendlyNotice: String?
)

data class VideoRecordingConfig(
    val codec: VideoCodecOption = VideoCodecOption.HEVC,
    val resolution: VideoResolutionPreset = VideoResolutionPreset.UHD_4K,
    val fps: Int = 30,
    val dropFrameTimecode: Boolean = false,
    val container: VideoContainerFormat = VideoContainerFormat.MP4,
    val hdrMode: VideoHdrMode = VideoHdrMode.SDR_8BIT,
    val bitratePreset: BitratePreset = BitratePreset.HIGH,
    val customBitrateMbps: Float? = null,
    val enableProxy1080p: Boolean = false,
    val reelName: String = "EF001",
    val startTimecodeHours: Int = 0,
    val startTimecodeMinutes: Int = 0,
    val startTimecodeSeconds: Int = 0,
    val startTimecodeFrames: Int = 0
)

/**
 * Analytical video bitrate & remaining recording duration calculator.
 */
object BitrateCalculator {

    /**
     * Computes target video bitrate in bits/sec using resolution x fps x codec efficiency x HDR factor.
     */
    fun computeBitrateBps(config: VideoRecordingConfig): Int {
        config.customBitrateMbps?.let { custom ->
            return (custom.coerceIn(2f, 400f) * 1_000_000f).roundToInt()
        }
        val pixelsPerSec = config.resolution.width.toDouble() * config.resolution.height.toDouble() * config.fps.coerceAtLeast(1)
        val codecFactor = when (config.codec) {
            VideoCodecOption.H264 -> 1.00
            VideoCodecOption.HEVC -> 0.72
            VideoCodecOption.AV1 -> 0.62
        }
        val hdrFactor = if (config.hdrMode != VideoHdrMode.SDR_8BIT) 1.25 else 1.0
        val rawBps = pixelsPerSec * config.bitratePreset.bitsPerPixelFactor * codecFactor * hdrFactor
        return rawBps.roundToLong().coerceIn(4_000_000L, 350_000_000L).toInt()
    }

    /** Computes remaining continuous recording seconds from available disk bytes and total A/V bitrate. */
    fun estimateRemainingSeconds(
        availableBytes: Long,
        videoBitrateBps: Int,
        audioBitrateBps: Int = 256_000,
        safetyReserveBytes: Long = 512L * 1024L * 1024L
    ): Long {
        val usable = (availableBytes - safetyReserveBytes).coerceAtLeast(0L)
        val bytesPerSec = ((videoBitrateBps.toLong() + audioBitrateBps.toLong()) / 8L).coerceAtLeast(1L)
        return usable / bytesPerSec
    }
}

/**
 * VFR -> CFR Presentation Timestamp Regulator.
 *
 * Clamps frame presentation timestamps to exact monotonic `1_000_000 / fps` ticks for professional
 * NLE and SMPTE timecode compatibility, while tracking hardware jitter so the HUD can honestly
 * surface a `VFR` warning if the device encoder/sensor falls behind target cadence.
 */
class CfrTimestampRegulator(targetFps: Int) {
    private val frameIntervalUs: Long = (1_000_000.0 / targetFps.coerceIn(1, 240)).roundToLong()
    private var frameIndex: Long = 0L
    private var lastRawUs: Long = -1L
    private var jitterExceedCount: Int = 0

    var isVfrDetected: Boolean = false
        private set

    fun nextCfrPtsUs(rawMonotonicUs: Long): Long {
        if (lastRawUs >= 0L) {
            val rawDelta = rawMonotonicUs - lastRawUs
            val driftRatio = abs(rawDelta - frameIntervalUs).toDouble() / frameIntervalUs.toDouble()
            if (driftRatio > 0.22) {
                jitterExceedCount++
                if (jitterExceedCount >= 6) {
                    isVfrDetected = true
                }
            }
        }
        lastRawUs = rawMonotonicUs
        val cfrPts = frameIndex * frameIntervalUs
        frameIndex++
        return cfrPts
    }

    fun currentFrameCount(): Long = frameIndex

    fun reset() {
        frameIndex = 0L
        lastRawUs = -1L
        jitterExceedCount = 0
        isVfrDetected = false
    }
}

/**
 * Guarantees strictly monotonic presentation timestamps (PTS) across pause/resume boundaries
 * for both video and audio MediaMuxer tracks.
 */
class MonotonicPtsClamper(
    private val minStepUs: Long = 1_000L
) {
    private var lastPtsUs: Long = -1L

    @Synchronized
    fun clamp(candidatePtsUs: Long): Long {
        val safeCandidate = candidatePtsUs.coerceAtLeast(0L)
        val clamped = if (lastPtsUs >= 0L && safeCandidate <= lastPtsUs) {
            lastPtsUs + minStepUs
        } else {
            safeCandidate
        }
        lastPtsUs = clamped
        return clamped
    }

    @Synchronized
    fun lastWrittenPtsUs(): Long = lastPtsUs

    @Synchronized
    fun reset() {
        lastPtsUs = -1L
    }
}
