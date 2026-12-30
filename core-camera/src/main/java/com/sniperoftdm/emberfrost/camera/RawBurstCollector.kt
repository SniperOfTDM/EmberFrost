package com.sniperoftdm.emberfrost.camera

import android.media.Image
import java.nio.ByteOrder

/**
 * Single captured RAW16 burst frame held in a pooled ShortArray buffer.
 */
data class CollectedRawFrame(
    val rawCfa: ShortArray,
    val width: Int,
    val height: Int,
    val iso: Int,
    val exposureTimeNs: Long,
    val focusDiopter: Float,
    val sensorTimestampNs: Long,
    val metadata: ExtractedRawFrameMetadata? = null,
    val shakeAngleRad: Double = 0.0
)

/**
 * Reusable zero-allocation (in steady state) RAW16 burst frame collector.
 *
 * Pre-allocates ShortArray backing buffers up to [maxBurstFrames] and reuses them across
 * consecutive bursts of the same sensor dimensions so frames 2..N are collected instead of
 * discarded without per-frame heap churn.
 */
class RawBurstCollector(
    private val maxBurstFrames: Int = 16
) {
    private val bufferPool = ArrayList<ShortArray>(maxBurstFrames)
    private var poolPixelsPerFrame: Int = 0
    private val collected = ArrayList<CollectedRawFrame>(maxBurstFrames)

    /** Total ShortArray allocations performed (stays constant across steady-state bursts). */
    var totalBufferAllocations: Int = 0
        private set

    @Synchronized
    fun beginBurst(width: Int, height: Int, expectedFrames: Int) {
        collected.clear()
        val pixels = (width.coerceAtLeast(1) * height.coerceAtLeast(1))
        val targetCount = expectedFrames.coerceIn(1, maxBurstFrames)
        if (pixels != poolPixelsPerFrame) {
            bufferPool.clear()
            poolPixelsPerFrame = pixels
        }
        while (bufferPool.size < targetCount) {
            bufferPool.add(ShortArray(pixels))
            totalBufferAllocations++
        }
    }

    @Synchronized
    fun collectFromRawArray(
        source: ShortArray,
        width: Int,
        height: Int,
        iso: Int,
        exposureTimeNs: Long,
        focusDiopter: Float,
        sensorTimestampNs: Long,
        metadata: ExtractedRawFrameMetadata? = null,
        shakeAngleRad: Double = 0.0
    ): Boolean {
        val pixels = width * height
        if (pixels <= 0 || source.size < pixels || collected.size >= maxBurstFrames) return false
        if (pixels != poolPixelsPerFrame) {
            bufferPool.clear()
            poolPixelsPerFrame = pixels
        }
        val slotIndex = collected.size
        while (bufferPool.size <= slotIndex) {
            bufferPool.add(ShortArray(pixels))
            totalBufferAllocations++
        }
        val dst = bufferPool[slotIndex]
        System.arraycopy(source, 0, dst, 0, pixels)
        collected.add(
            CollectedRawFrame(
                rawCfa = dst,
                width = width,
                height = height,
                iso = iso,
                exposureTimeNs = exposureTimeNs,
                focusDiopter = focusDiopter,
                sensorTimestampNs = sensorTimestampNs,
                metadata = metadata,
                shakeAngleRad = shakeAngleRad
            )
        )
        return true
    }

    @Synchronized
    fun collectFromImage(
        image: Image,
        iso: Int,
        exposureTimeNs: Long,
        focusDiopter: Float,
        metadata: ExtractedRawFrameMetadata? = null,
        shakeAngleRad: Double = 0.0
    ): Boolean {
        val width = image.width
        val height = image.height
        val pixels = width * height
        if (pixels <= 0 || collected.size >= maxBurstFrames || image.planes.isEmpty()) return false
        if (pixels != poolPixelsPerFrame) {
            bufferPool.clear()
            poolPixelsPerFrame = pixels
        }
        val slotIndex = collected.size
        while (bufferPool.size <= slotIndex) {
            bufferPool.add(ShortArray(pixels))
            totalBufferAllocations++
        }
        val dst = bufferPool[slotIndex]
        val plane = image.planes[0]
        val buf = plane.buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val rowStrideBytes = plane.rowStride
        val rowBytes = width * 2
        if (rowStrideBytes == rowBytes) {
            buf.asShortBuffer().get(dst, 0, pixels)
        } else {
            val shortBuf = buf.asShortBuffer()
            val rowStrideShorts = rowStrideBytes / 2
            for (y in 0 until height) {
                shortBuf.position(y * rowStrideShorts)
                shortBuf.get(dst, y * width, width)
            }
        }
        collected.add(
            CollectedRawFrame(
                rawCfa = dst,
                width = width,
                height = height,
                iso = iso,
                exposureTimeNs = exposureTimeNs,
                focusDiopter = focusDiopter,
                sensorTimestampNs = image.timestamp,
                metadata = metadata,
                shakeAngleRad = shakeAngleRad
            )
        )
        return true
    }

    @Synchronized
    fun collectedCount(): Int = collected.size

    @Synchronized
    fun snapshotCollectedFrames(): List<CollectedRawFrame> = collected.toList()

    @Synchronized
    fun resetForNextBurst() {
        collected.clear()
    }
}
