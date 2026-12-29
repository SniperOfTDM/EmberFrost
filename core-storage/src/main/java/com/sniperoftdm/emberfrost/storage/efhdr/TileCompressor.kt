package com.sniperoftdm.emberfrost.storage.efhdr

/**
 * Pluggable block compressor interface for .efhdr 64x64 tiles (Zstd level 1, LZ4, or Raw).
 */
interface TileCompressor {
    val codecId: Int
    val name: String

    fun compress(rawBytes: ByteArray): ByteArray
    fun decompress(compressedBytes: ByteArray, expectedUncompressedSize: Int): ByteArray
}

object TileCompressorRegistry {
    fun forCodecId(codecId: Int): TileCompressor = when (codecId) {
        EfhdrConstants.CODEC_ZSTD_L1 -> ZstdLevel1Compressor
        EfhdrConstants.CODEC_LZ4 -> Lz4FastCompressor
        EfhdrConstants.CODEC_RAW -> RawPassThroughCompressor
        else -> throw EfhdrException.UnsupportedCodec(codecId)
    }
}
