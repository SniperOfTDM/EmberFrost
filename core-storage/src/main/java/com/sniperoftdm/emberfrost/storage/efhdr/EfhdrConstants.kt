package com.sniperoftdm.emberfrost.storage.efhdr

/**
 * Binary format constants and safety bounds for A4 tiled linear_hdr.efhdr files.
 */
object EfhdrConstants {
    val MAGIC: ByteArray = byteArrayOf(
        'E'.code.toByte(), 'F'.code.toByte(), 'H'.code.toByte(), 'D'.code.toByte(),
        'R'.code.toByte(), '0'.code.toByte(), '1'.code.toByte(), 0
    )

    const val FORMAT_VERSION: Int = 1
    const val DEFAULT_TILE_SIZE: Int = 64
    const val MIN_TILE_SIZE: Int = 16
    const val MAX_TILE_SIZE: Int = 512

    const val MAX_DIMENSION: Int = 16384
    const val CHANNELS_RGB: Int = 3
    const val BYTES_PER_HALF: Int = 2
    const val BYTES_PER_PIXEL: Int = CHANNELS_RGB * BYTES_PER_HALF // 6 bytes RGB16F

    const val CODEC_ZSTD_L1: Int = 1
    const val CODEC_LZ4: Int = 2
    const val CODEC_RAW: Int = 3

    const val FLAG_BYTE_SHUFFLE: Int = 1 shl 0

    // Fixed header size: 8 magic + 4*2 (ver, codec, flags, tileSize) + 4*4 (w, h, tileCount, headerCrc) = 32 bytes
    const val HEADER_BYTES: Int = 32
    // Per tile index entry: offset(8) + compSize(4) + rawSize(4) + crc32(4) = 20 bytes
    const val TILE_ENTRY_BYTES: Int = 20
}
