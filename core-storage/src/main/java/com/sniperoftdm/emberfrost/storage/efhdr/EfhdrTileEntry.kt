package com.sniperoftdm.emberfrost.storage.efhdr

import java.nio.ByteBuffer

/**
 * Tile index table entry enabling O(1) random tile access and per-tile CRC verification.
 */
data class EfhdrTileEntry(
    val payloadOffset: Long,
    val compressedBytes: Int,
    val uncompressedBytes: Int,
    val uncompressedCrc32: Int
) {
    fun writeTo(buf: ByteBuffer) {
        buf.putLong(payloadOffset)
        buf.putInt(compressedBytes)
        buf.putInt(uncompressedBytes)
        buf.putInt(uncompressedCrc32)
    }

    companion object {
        fun readFrom(buf: ByteBuffer): EfhdrTileEntry {
            val offset = buf.long
            val comp = buf.int
            val raw = buf.int
            val crc = buf.int
            if (offset < 0L || comp < 0 || raw <= 0) {
                throw EfhdrException.InvalidDimensions(
                    "Invalid tile index entry: offset=$offset, comp=$comp, raw=$raw"
                )
            }
            return EfhdrTileEntry(offset, comp, raw, crc)
        }
    }
}
