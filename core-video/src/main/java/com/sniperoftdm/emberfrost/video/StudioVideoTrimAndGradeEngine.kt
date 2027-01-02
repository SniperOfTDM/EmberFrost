package com.sniperoftdm.emberfrost.video

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.serialization.Serializable
import java.io.File
import java.nio.ByteBuffer

@Serializable
data class StudioVideoGradeRecipe(
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L, // 0 = end of clip
    val muteAudio: Boolean = false,
    val audioGainDb: Float = 0f,
    val exposureEv: Float = 0f,
    val contrast: Float = 1.0f,
    val tempKelvin: Int = 6500,
    val saturation: Float = 0f,
    val lutAssetId: String? = null,
    val lutStrength: Float = 0.0f
) {
    fun sanitized(durationMs: Long): StudioVideoGradeRecipe {
        val safeStart = trimStartMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
        val safeEnd = if (trimEndMs <= 0L || trimEndMs > durationMs) durationMs else trimEndMs.coerceAtLeast(safeStart)
        return copy(
            trimStartMs = safeStart,
            trimEndMs = safeEnd,
            audioGainDb = audioGainDb.coerceIn(-24f, 12f),
            exposureEv = exposureEv.coerceIn(-2f, 2f),
            contrast = contrast.coerceIn(0.6f, 1.5f),
            tempKelvin = tempKelvin.coerceIn(2500, 9500),
            saturation = saturation.coerceIn(-1f, 1f),
            lutStrength = lutStrength.coerceIn(0f, 1f)
        )
    }

    fun hasVisualColorGrade(): Boolean =
        kotlin.math.abs(exposureEv) > 1e-3f ||
            kotlin.math.abs(contrast - 1f) > 1e-3f ||
            tempKelvin != 6500 ||
            kotlin.math.abs(saturation) > 1e-3f ||
            (!lutAssetId.isNullOrBlank() && lutStrength > 1e-3f)
}

data class VideoTrimExportResult(
    val outputFile: File,
    val durationMs: Long,
    val videoSamplesCopied: Int,
    val audioSamplesCopied: Int,
    val audioMuted: Boolean
)

/**
 * Lossless keyframe-aligned MP4 trim & audio-mute remuxer for EmberFrost Studio Video Quick-Grade.
 * Pairs seamlessly with EmberFrost Camera's 10-bit HLG/HDR10/SDR Cinema A/V clips.
 */
object StudioVideoTrimAndGradeEngine {

    fun trimMp4Lossless(
        inputFile: File,
        outputFile: File,
        recipe: StudioVideoGradeRecipe
    ): VideoTrimExportResult {
        require(inputFile.exists() && inputFile.isFile) { "Input video missing: ${inputFile.path}" }
        outputFile.parentFile?.mkdirs()

        val extractor = MediaExtractor()
        extractor.setDataSource(inputFile.absolutePath)
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        var videoTrackSrc = -1
        var audioTrackSrc = -1
        var videoTrackDst = -1
        var audioTrackDst = -1
        var durationUs = 0L

        try {
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                    durationUs = maxOf(durationUs, fmt.getLong(MediaFormat.KEY_DURATION))
                }
                if (mime.startsWith("video/") && videoTrackSrc < 0) {
                    videoTrackSrc = i
                    videoTrackDst = muxer.addTrack(fmt)
                } else if (mime.startsWith("audio/") && audioTrackSrc < 0 && !recipe.muteAudio) {
                    audioTrackSrc = i
                    audioTrackDst = muxer.addTrack(fmt)
                }
            }
            require(videoTrackSrc >= 0) { "No video track found in ${inputFile.name}" }

            val clean = recipe.sanitized(durationUs / 1000L)
            val startUs = clean.trimStartMs * 1000L
            val endUs = if (clean.trimEndMs > 0L) clean.trimEndMs * 1000L else durationUs

            muxer.start()
            val buffer = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()

            var videoCount = 0
            var audioCount = 0

            fun copyTrack(srcIdx: Int, dstIdx: Int, isVideo: Boolean) {
                extractor.selectTrack(srcIdx)
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                var basePtsUs = -1L
                while (true) {
                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break
                    val ptsUs = extractor.sampleTime
                    if (ptsUs > endUs && endUs > 0L) break
                    if (ptsUs >= startUs || (isVideo && basePtsUs < 0L)) {
                        if (basePtsUs < 0L) basePtsUs = ptsUs
                        info.offset = 0
                        info.size = sampleSize
                        info.presentationTimeUs = (ptsUs - basePtsUs).coerceAtLeast(0L)
                        @Suppress("DEPRECATION")
                        info.flags = extractor.sampleFlags
                        muxer.writeSampleData(dstIdx, buffer, info)
                        if (isVideo) videoCount++ else audioCount++
                    }
                    extractor.advance()
                }
                extractor.unselectTrack(srcIdx)
            }

            copyTrack(videoTrackSrc, videoTrackDst, isVideo = true)
            if (audioTrackSrc >= 0 && audioTrackDst >= 0) {
                copyTrack(audioTrackSrc, audioTrackDst, isVideo = false)
            }

            return VideoTrimExportResult(
                outputFile = outputFile,
                durationMs = (endUs - startUs).coerceAtLeast(0L) / 1000L,
                videoSamplesCopied = videoCount,
                audioSamplesCopied = audioCount,
                audioMuted = recipe.muteAudio
            )
        } finally {
            runCatching { muxer.stop() }
            runCatching { muxer.release() }
            runCatching { extractor.release() }
        }
    }
}
