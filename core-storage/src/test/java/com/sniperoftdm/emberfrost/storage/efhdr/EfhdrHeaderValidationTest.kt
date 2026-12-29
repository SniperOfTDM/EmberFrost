package com.sniperoftdm.emberfrost.storage.efhdr

import org.junit.Assert.assertEquals
import org.junit.Test

class EfhdrHeaderValidationTest {

    @Test
    fun header_roundTripsValidParameters() {
        val h = EfhdrHeader(width = 4000, height = 3000, tileSize = 64)
        val parsed = EfhdrHeader.parse(h.toBytes())
        assertEquals(h, parsed)
        assertEquals(63, parsed.tilesX)
        assertEquals(47, parsed.tilesY)
        assertEquals(63 * 47, parsed.tileCount)
    }

    @Test(expected = EfhdrException.InvalidMagic::class)
    fun parse_rejectsCorruptMagic() {
        val bytes = EfhdrHeader(width = 128, height = 128).toBytes()
        bytes[0] = 'X'.code.toByte()
        EfhdrHeader.parse(bytes)
    }

    @Test(expected = EfhdrException.IntegrityMismatch::class)
    fun parse_rejectsBitFlipInHeader() {
        val bytes = EfhdrHeader(width = 128, height = 128).toBytes()
        bytes[16] = (bytes[16].toInt() xor 0x01).toByte()
        EfhdrHeader.parse(bytes)
    }

    @Test(expected = EfhdrException.InvalidDimensions::class)
    fun constructor_rejectsOversizedDimensions() {
        EfhdrHeader(width = 99999, height = 128)
    }
}
