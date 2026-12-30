package com.sniperoftdm.emberfrost.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import java.io.File
import java.nio.ByteBuffer

/**
 * Post-record background 1080p HEVC proxy transcoder for single-encoder devices
 * (or high-speed sessions where simultaneous dual hardware encoding isn't possible).
 *
 * Uses Android MediaExtractor + MediaCodec + MediaMuxer on a background worker thread,
 * outputting a lightweight 1920x1080 HEVC MP4 proxy (or clean stream copy if master <= 1080p)
 * and notifying the caller so VideoClipVaultStore updates `proxyFilePath` (`proxyPath`).
 */
object PostRecordProxyTranscoder {

    private const val TAG = "EmberfrostProxyXcoder"
    private const val PROXY_WIDTH = 1920
    private const val PROXY_HEIGHT = 1080
    private const val PROXY_BITRATE_BPS = 8_000_000

    fun transcodeTo1080pHevcAsync(
        masterFile: File,
        proxyOutputFile: File,
        sourceWidth: Int,
        sourceHeight: Int,
        fps: Int,
        onComplete: (File?) -> Unit
    ): Thread {
        return Thread({
            val out = runCatching {
                transcodeBlocking(masterFile, proxyOutputFile, sourceWidth, sourceHeight, fps)
            }.onFailure {
                Log.w(TAG, "Post-record 1080p proxy transcode failed: ${it.message}")
            }.getOrNull()
            onComplete(out)
        }, "EmberfrostProxyTranscode").apply { start() }
    }

    fun transcodeBlocking(
        masterFile: File,
        proxyOutputFile: File,
        sourceWidth: Int,
        sourceHeight: Int,
        fps: Int
    ): File? {
        if (!masterFile.exists() || masterFile.length() < 64L) return null
        proxyOutputFile.parentFile?.mkdirs()

        // If master is already <= 1080p, remux directly into the proxy container cleanly
        if (sourceWidth <= PROXY_WIDTH && sourceHeight <= PROXY_HEIGHT) {
            return remuxAllTracks(masterFile, proxyOutputFile)
        }

        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(masterFile.absolutePath)
            var videoTrack = -1
            var audioTrack = -1
            var inVideoFormat: MediaFormat? = null
            var inAudioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") && videoTrack < 0) {
                    videoTrack = i
                    inVideoFormat = fmt
                } else if (mime.startsWith("audio/") && audioTrack < 0) {
                    audioTrack = i
                    inAudioFormat = fmt
                }
            }
            if (videoTrack < 0 || inVideoFormat == null) return null

            val outFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_HEVC, PROXY_WIDTH, PROXY_HEIGHT).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, PROXY_BITRATE_BPS)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps.coerceIn(24, 60))
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_HEVC).apply {
                configure(outFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            val encSurface = encoder.createInputSurface()
            encoder.start()

            val inMime = inVideoFormat.getString(MediaFormat.KEY_MIME) ?: MediaFormat.MIMETYPE_VIDEO_HEVC
            decoder = MediaCodec.createDecoderByType(inMime).apply {
                configure(inVideoFormat, encSurface, null, 0)
                start()
            }

            muxer = MediaMuxer(proxyOutputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxVideoTrack = -1
            var muxAudioTrack = -1
            var muxStarted = false

            extractor.selectTrack(videoTrack)
            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var decodeDone = false
            var encodeDone = false

            while (!encodeDone) {
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                if (!decodeDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 10_000L)
                    if (outIdx >= 0) {
                        val render = decInfo.size > 0
                        decoder.releaseOutputBuffer(outIdx, render)
                        if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            decodeDone = true
                            encoder.signalEndOfInputStream()
                        }
                    }
                }

                val encOut = encoder.dequeueOutputBuffer(encInfo, 10_000L)
                when {
                    encOut == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxStarted) {
                            muxVideoTrack = muxer.addTrack(encoder.outputFormat)
                            if (inAudioFormat != null) {
                                muxAudioTrack = muxer.addTrack(inAudioFormat)
                            }
                            muxer.start()
                            muxStarted = true
                        }
                    }
                    encOut >= 0 -> {
                        val buf = encoder.getOutputBuffer(encOut)
                        if (buf != null && encInfo.size > 0 && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxStarted) {
                            buf.position(encInfo.offset)
                            buf.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(muxVideoTrack, buf, encInfo)
                        }
                        encoder.releaseOutputBuffer(encOut, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            encodeDone = true
                        }
                    }
                }
            }

            // Copy audio track verbatim into proxy so proxy plays with audio too
            if (muxStarted && audioTrack >= 0 && muxAudioTrack >= 0) {
                extractor.unselectTrack(videoTrack)
                extractor.selectTrack(audioTrack)
                extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                val audioBuf = ByteBuffer.allocate(64 * 1024)
                val aInfo = MediaCodec.BufferInfo()
                while (true) {
                    val sz = extractor.readSampleData(audioBuf, 0)
                    if (sz < 0) break
                    aInfo.offset = 0
                    aInfo.size = sz
                    aInfo.presentationTimeUs = extractor.sampleTime
                    aInfo.flags = extractor.sampleFlags
                    muxer.writeSampleData(muxAudioTrack, audioBuf, aInfo)
                    extractor.advance()
                }
            }

            if (muxStarted) muxer.stop()
            return if (proxyOutputFile.exists() && proxyOutputFile.length() > 64L) proxyOutputFile else null
        } catch (t: Throwable) {
            Log.w(TAG, "Hardware proxy transcode fallback triggered: ${t.message}")
            runCatching { proxyOutputFile.delete() }
            return null
        } finally {
            runCatching { decoder?.stop(); decoder?.release() }
            runCatching { encoder?.stop(); encoder?.release() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun remuxAllTracks(src: File, dst: File): File? {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(src.absolutePath)
            muxer = MediaMuxer(dst.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val trackMap = HashMap<Int, Int>()
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    trackMap[i] = muxer.addTrack(fmt)
                }
            }
            if (trackMap.isEmpty()) return null
            muxer.start()
            val buf = ByteBuffer.allocate(256 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val sz = extractor.readSampleData(buf, 0)
                if (sz < 0) break
                val srcTrack = extractor.sampleTrackIndex
                val dstTrack = trackMap[srcTrack]
                if (dstTrack != null) {
                    info.offset = 0
                    info.size = sz
                    info.presentationTimeUs = extractor.sampleTime
                    info.flags = extractor.sampleFlags
                    muxer.writeSampleData(dstTrack, buf, info)
                }
                extractor.advance()
            }
            muxer.stop()
            dst.takeIf { it.exists() && it.length() > 64L }
        } catch (t: Throwable) {
            runCatching { dst.delete() }
            null
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }
}
