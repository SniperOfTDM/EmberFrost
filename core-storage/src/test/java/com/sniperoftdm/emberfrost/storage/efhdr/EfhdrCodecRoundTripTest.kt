package com.sniperoftdm.emberfrost.storage.efhdr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class EfhdrCodecRoundTripTest {

    @Test
    fun encodeAndDecode_nonMultipleOf64Dimensions_isBitExact() {
        val w = 150
        val h = 135
        val frame = ShortArray(w * h * 3) { i -> (0x3400 + ((i * 19) % 4096)).toShort() }

        for (codecId in intArrayOf(EfhdrConstants.CODEC_ZSTD_L1, EfhdrConstants.CODEC_LZ4)) {
            val encoded = EfhdrEncoder.encode(frame, w, h, codecId = codecId, byteShuffle = true, tileSize = 64)
            val decoded = EfhdrDecoder.decode(encoded)
            assertEquals(w, decoded.header.width)
            assertEquals(h, decoded.header.height)
            assertArrayEquals(frame, decoded.rgb16f)

            // Random access single edge tile (2, 2)
            val (hdr, idx) = EfhdrDecoder.parseIndex(encoded)
            val edgeTile = EfhdrDecoder.decodeTile(encoded, hdr, idx, tileX = 2, tileY = 2)
            val expectedEdge = EfhdrTileSlicer.extractTileRgb16f(frame, hdr, tileX = 2, tileY = 2)
            assertArrayEquals(expectedEdge, edgeTile)
        }
    }

    @Test(expected = EfhdrException.IntegrityMismatch::class)
    fun decode_detectsCorruptedTilePayload() {
        val frame = ShortArray(64 * 64 * 3) { 0x3C00 }
        val encoded = EfhdrEncoder.encode(frame, 64, 64, codecId = EfhdrConstants.CODEC_RAW)
        // Flip a byte inside tile payload
        encoded[encoded.size - 5] = (encoded[encoded.size - 5].toInt() xor 0xFF).toByte()
        EfhdrDecoder.decode(encoded)
    }
}
