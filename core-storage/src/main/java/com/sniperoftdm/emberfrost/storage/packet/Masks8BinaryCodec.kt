package com.sniperoftdm.emberfrost.storage.packet

import com.sniperoftdm.emberfrost.storage.efhdr.Crc32Util
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

data class DecodedSemanticMasks(
    val width: Int,
    val height: Int,
    val sky: FloatArray,
    val water: FloatArray,
    val skin: FloatArray,
    val foliage: FloatArray,
    val structure: FloatArray
)

/**
 * A4 masks.bin codec: packs 5 semantic probability channels (M_sky, M_water, M_skin,
 * M_foliage, M_structure) as 8-bit unsigned integers with magic header and CRC-32 check.
 */
object Masks8BinaryCodec {

    private val MAGIC = byteArrayOf('E'.code.toByte(), 'F'.code.toByte(), 'M'.code.toByte(), 'K'.code.toByte())
    private const val VERSION = 1
    const val CHANNEL_COUNT = 5
    private const val HEADER_BYTES = 24 // 4 magic + 4 ver + 4 w + 4 h + 4 channels + 4 crc32
    private const val MAX_DIM = 16384

    fun encode(masks: DecodedSemanticMasks): ByteArray {
        val w = masks.width
        val h = masks.height
        require(w in 1..MAX_DIM && h in 1..MAX_DIM) { "Invalid mask dimensions: ${w}x$h" }
        val n64 = w.toLong() * h.toLong()
        val planes = arrayOf(masks.sky, masks.water, masks.skin, masks.foliage, masks.structure)
        for (p in planes) {
            require(p.size.toLong() == n64) { "Semantic mask plane size ${p.size} != $n64" }
        }

        val payloadBytes = (n64 * CHANNEL_COUNT.toLong()).toInt()
        val out = ByteArray(HEADER_BYTES + payloadBytes)
        var cursor = HEADER_BYTES
        for (plane in planes) {
            for (v in plane) {
                out[cursor++] = (v.coerceIn(0.0f, 1.0f) * 255.0f).roundToInt().coerceIn(0, 255).toByte()
            }
        }

        val crc = Crc32Util.compute(out, HEADER_BYTES, payloadBytes)
        val buf = ByteBuffer.wrap(out, 0, HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(MAGIC)
        buf.putInt(VERSION)
        buf.putInt(w)
        buf.putInt(h)
        buf.putInt(CHANNEL_COUNT)
        buf.putInt(crc)
        return out
    }

    fun decode(bytes: ByteArray): DecodedSemanticMasks {
        require(bytes.size >= HEADER_BYTES) { "masks.bin truncated" }
        for (i in MAGIC.indices) {
            require(bytes[i] == MAGIC[i]) { "Invalid masks.bin magic" }
        }
        val buf = ByteBuffer.wrap(bytes, 0, HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(4)
        val version = buf.int
        require(version == VERSION) { "Unsupported masks.bin version: $version" }
        val w = buf.int
        val h = buf.int
        val ch = buf.int
        val expectedCrc = buf.int
        require(w in 1..MAX_DIM && h in 1..MAX_DIM && ch == CHANNEL_COUNT) {
            "Invalid masks.bin metadata: ${w}x$h ch=$ch"
        }

        val n64 = w.toLong() * h.toLong()
        val payloadBytes = n64 * CHANNEL_COUNT.toLong()
        require(bytes.size.toLong() == HEADER_BYTES.toLong() + payloadBytes) {
            "masks.bin payload length mismatch"
        }
        val actualCrc = Crc32Util.compute(bytes, HEADER_BYTES, payloadBytes.toInt())
        require(actualCrc == expectedCrc) { "masks.bin CRC-32 mismatch" }

        val n = n64.toInt()
        val planes = Array(CHANNEL_COUNT) { FloatArray(n) }
        var cursor = HEADER_BYTES
        for (c in 0 until CHANNEL_COUNT) {
            val dst = planes[c]
            for (i in 0 until n) {
                dst[i] = (bytes[cursor++].toInt() and 0xFF) / 255.0f
            }
        }
        return DecodedSemanticMasks(w, h, planes[0], planes[1], planes[2], planes[3], planes[4])
    }
}
