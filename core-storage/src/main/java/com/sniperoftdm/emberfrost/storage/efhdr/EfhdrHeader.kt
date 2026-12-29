package com.sniperoftdm.emberfrost.storage.efhdr

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Immutable header descriptor for a tiled 64x64 RGB16F .efhdr linear radiance file.
 */
data class EfhdrHeader(
    val version: Int = EfhdrConstants.FORMAT_VERSION,
    val codecId: Int = EfhdrConstants.CODEC_ZSTD_L1,
    val flags: Int = EfhdrConstants.FLAG_BYTE_SHUFFLE,
    val tileSize: Int = EfhdrConstants.DEFAULT_TILE_SIZE,
    val width: Int,
    val height: Int
) {
    val byteShuffleEnabled: Boolean get() = (flags and EfhdrConstants.FLAG_BYTE_SHUFFLE) != 0
    val tilesX: Int get() = (width + tileSize - 1) / tileSize
    val tilesY: Int get() = (height + tileSize - 1) / tileSize
    val tileCount: Int get() = tilesX * tilesY

    init {
        if (version != EfhdrConstants.FORMAT_VERSION) {
            throw EfhdrException.UnsupportedVersion(version)
        }
        if (codecId !in setOf(EfhdrConstants.CODEC_ZSTD_L1, EfhdrConstants.CODEC_LZ4, EfhdrConstants.CODEC_RAW)) {
            throw EfhdrException.UnsupportedCodec(codecId)
        }
        if (tileSize !in EfhdrConstants.MIN_TILE_SIZE..EfhdrConstants.MAX_TILE_SIZE) {
            throw EfhdrException.InvalidDimensions("Tile size out of range: $tileSize")
        }
        if (width !in 1..EfhdrConstants.MAX_DIMENSION || height !in 1..EfhdrConstants.MAX_DIMENSION) {
            throw EfhdrException.InvalidDimensions("Image dimensions out of bounds: ${width}x$height")
        }
        val count64 = tilesX.toLong() * tilesY.toLong()
        if (count64 <= 0L || count64 > Int.MAX_VALUE.toLong()) {
            throw EfhdrException.InvalidDimensions("Tile count overflow for ${width}x$height")
        }
    }

    fun toBytes(): ByteArray {
        val buf = ByteBuffer.allocate(EfhdrConstants.HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(EfhdrConstants.MAGIC)
        buf.putShort(version.toShort())
        buf.putShort(codecId.toShort())
        buf.putShort(flags.toShort())
        buf.putShort(tileSize.toShort())
        buf.putInt(width)
        buf.putInt(height)
        buf.putInt(tileCount)
        val raw = buf.array()
        val crc = Crc32Util.compute(raw, 0, EfhdrConstants.HEADER_BYTES - 4)
        buf.putInt(crc)
        return raw
    }

    companion object {
        fun parse(bytes: ByteArray, offset: Int = 0): EfhdrHeader {
            if (bytes.size - offset < EfhdrConstants.HEADER_BYTES) {
                throw EfhdrException.TruncatedStream("Header shorter than ${EfhdrConstants.HEADER_BYTES} bytes")
            }
            for (i in EfhdrConstants.MAGIC.indices) {
                if (bytes[offset + i] != EfhdrConstants.MAGIC[i]) {
                    throw EfhdrException.InvalidMagic("Invalid EFHDR magic header")
                }
            }
            val expectedCrc = Crc32Util.compute(bytes, offset, EfhdrConstants.HEADER_BYTES - 4)
            val buf = ByteBuffer.wrap(bytes, offset, EfhdrConstants.HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            buf.position(8)
            val version = buf.short.toInt() and 0xFFFF
            val codecId = buf.short.toInt() and 0xFFFF
            val flags = buf.short.toInt() and 0xFFFF
            val tileSize = buf.short.toInt() and 0xFFFF
            val width = buf.int
            val height = buf.int
            val storedTileCount = buf.int
            val storedCrc = buf.int

            if (storedCrc != expectedCrc) {
                throw EfhdrException.IntegrityMismatch("EFHDR header CRC-32 mismatch")
            }
            val header = EfhdrHeader(version, codecId, flags, tileSize, width, height)
            if (storedTileCount != header.tileCount) {
                throw EfhdrException.InvalidDimensions(
                    "Stored tile count $storedTileCount does not match computed ${header.tileCount}"
                )
            }
            return header
        }
    }
}
