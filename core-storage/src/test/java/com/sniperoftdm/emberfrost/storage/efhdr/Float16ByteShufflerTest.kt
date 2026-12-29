package com.sniperoftdm.emberfrost.storage.efhdr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class Float16ByteShufflerTest {

    @Test
    fun shuffleAndUnshuffle_areBitExactAcrossFullShortRange() {
        val sample = ShortArray(1024) { i -> ((i * 73) xor 0x3C00).toShort() }
        val shuffled = Float16ByteShuffler.shuffle(sample)
        assertEquals(sample.size * 2, shuffled.size)
        val restored = Float16ByteShuffler.unshuffle(shuffled)
        assertArrayEquals(sample, restored)
    }

    @Test
    fun packAndUnpackUnshuffled_areBitExact() {
        val sample = shortArrayOf(0x0000, 0x3C00, 0x7BFF, (-0x4400).toShort(), (-1).toShort())
        val packed = Float16ByteShuffler.packUnshuffled(sample)
        assertArrayEquals(sample, Float16ByteShuffler.unpackUnshuffled(packed))
    }

    @Test(expected = EfhdrException.InvalidDimensions::class)
    fun unshuffle_rejectsOddByteLength() {
        Float16ByteShuffler.unshuffle(ByteArray(5))
    }
}
