package com.sniperoftdm.emberfrost.storage.packet

import org.junit.Assert.assertEquals
import org.junit.Test

class Depth16BinaryCodecTest {

    @Test
    fun encodeAndDecode_preservesRelativeDepthWithin16BitQuantization() {
        val w = 32
        val h = 24
        val depth = FloatArray(w * h) { i -> i.toFloat() / (w * h - 1).toFloat() }
        val encoded = Depth16BinaryCodec.encode(depth, w, h)
        val decoded = Depth16BinaryCodec.decode(encoded)

        assertEquals(w, decoded.width)
        assertEquals(h, decoded.height)
        for (i in depth.indices) {
            assertEquals(depth[i], decoded.relativeDepth[i], 2e-5f)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun decode_rejectsCorruptedDepthPayload() {
        val encoded = Depth16BinaryCodec.encode(FloatArray(16) { 0.5f }, 4, 4)
        encoded[encoded.size - 1] = (encoded[encoded.size - 1].toInt() xor 0xFF).toByte()
        Depth16BinaryCodec.decode(encoded)
    }
}
