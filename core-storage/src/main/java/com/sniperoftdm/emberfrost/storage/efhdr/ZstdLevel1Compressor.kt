package com.sniperoftdm.emberfrost.storage.efhdr

import com.github.luben.zstd.Zstd

/**
 * A4 Default Codec: Zstandard level 1 tile compressor backed by zstd-jni.
 */
object ZstdLevel1Compressor : TileCompressor {
    override val codecId: Int = EfhdrConstants.CODEC_ZSTD_L1
    override val name: String = "Zstd-L1"

    override fun compress(rawBytes: ByteArray): ByteArray = Zstd.compress(rawBytes, 1)

    override fun decompress(compressedBytes: ByteArray, expectedUncompressedSize: Int): ByteArray {
        val out = ByteArray(expectedUncompressedSize)
        val decoded = Zstd.decompress(out, compressedBytes)
        if (Zstd.isError(decoded)) {
            throw EfhdrException.IntegrityMismatch("Zstd decode failed: ${Zstd.getErrorName(decoded)}")
        }
        if (decoded.toInt() != expectedUncompressedSize) {
            throw EfhdrException.IntegrityMismatch(
                "Zstd decoded size $decoded != expected $expectedUncompressedSize"
            )
        }
        return out
    }
}
