package com.sniperoftdm.emberfrost.storage.efhdr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TileCompressorTest {

    @Test
    fun zstdLz4AndRawCodecs_roundTripByteShuffledHdrTile() {
        val halfs = ShortArray(64 * 64 * 3) { i -> (0x3800 + (i % 96)).toShort() }
        val shuffled = Float16ByteShuffler.shuffle(halfs)

        for (codec in listOf(ZstdLevel1Compressor, Lz4FastCompressor, RawPassThroughCompressor)) {
            val comp = codec.compress(shuffled)
            val dec = codec.decompress(comp, shuffled.size)
            assertArrayEquals("Round-trip mismatch for ${codec.name}", shuffled, dec)
            if (codec != RawPassThroughCompressor) {
                assertTrue("${codec.name} should compress smooth HDR tile", comp.size < shuffled.size)
            }
        }
    }
}
