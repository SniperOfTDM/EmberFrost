package com.sniperoftdm.emberfrost.storage.packet

import com.sniperoftdm.emberfrost.storage.efhdr.Crc32Util
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

data class DecodedDepth16(
    val width: Int,
    val height: Int,
    val relativeDepth: FloatArray
)

/**
 * A4 depth16.bin codec: stores 16-bit relative inverse depth d in [0, 1] (higher = closer;
 * NOT metric metres) with magic header, dimension bounds, and CRC-32 payload integrity check.
 */
object Depth16BinaryCodec {

    private val MAGIC = byteArrayOf('E'.code.toByte(), 'F'.code.toByte(), 'D'.code.toByte(), 'P'.code.toByte())
    private const val VERSION = 1
    private const val HEADER_BYTES = 20 // 4 magic + 4 ver + 4 w + 4 h + 4 crc32
    private const val MAX_DIM = 16384

    fun encode(relativeDepth: FloatArray, width: Int, height: Int): ByteArray {
        require(width in 1..MAX_DIM && height in 1..MAX_DIM) { "Invalid depth16 dimensions: ${width}x$height" }
        val expectedPixels = width.toLong() * height.toLong()
        require(relativeDepth.size.toLong() == expectedPixels) {
            "Depth array length ${relativeDepth.size} != $expectedPixels"
        }

        val payloadBytes = (expectedPixels * 2L).toInt()
        val out = ByteArray(HEADER_BYTES + payloadBytes)
        val buf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(HEADER_BYTES)

        for (d in relativeDepth) {
            val q = (d.coerceIn(0.0f, 1.0f) * 65535.0f).roundToInt().coerceIn(0, 65535)
            buf.putShort(q.toShort())
        }

        val crc = Crc32Util.compute(out, HEADER_BYTES, payloadBytes)
        buf.position(0)
        buf.put(MAGIC)
        buf.putInt(VERSION)
        buf.putInt(width)
        buf.putInt(height)
        buf.putInt(crc)
        return out
    }

    fun decode(bytes: ByteArray): DecodedDepth16 {
        require(bytes.size >= HEADER_BYTES) { "depth16.bin truncated" }
        for (i in MAGIC.indices) {
            require(bytes[i] == MAGIC[i]) { "Invalid depth16.bin magic" }
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(4)
        val version = buf.int
        require(version == VERSION) { "Unsupported depth16.bin version: $version" }
        val width = buf.int
        val height = buf.int
        val expectedCrc = buf.int
        require(width in 1..MAX_DIM && height in 1..MAX_DIM) { "Invalid depth16 dimensions: ${width}x$height" }

        val payloadBytes = width.toLong() * height.toLong() * 2L
        require(bytes.size.toLong() == HEADER_BYTES.toLong() + payloadBytes) {
            "depth16.bin payload length mismatch"
        }
        val actualCrc = Crc32Util.compute(bytes, HEADER_BYTES, payloadBytes.toInt())
        require(actualCrc == expectedCrc) { "depth16.bin CRC-32 mismatch" }

        val count = (width.toLong() * height.toLong()).toInt()
        val depth = FloatArray(count)
        for (i in 0 until count) {
            val u16 = buf.short.toInt() and 0xFFFF
            depth[i] = u16 / 65535.0f
        }
        return DecodedDepth16(width, height, depth)
    }
}
