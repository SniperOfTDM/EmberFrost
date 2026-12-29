package com.sniperoftdm.emberfrost.storage.efhdr

import net.jpountz.lz4.LZ4Factory

/**
 * A4 Benchmark Comparison Codec: LZ4 fast block compressor for on-device throughput vs ratio testing.
 */
object Lz4FastCompressor : TileCompressor {
    override val codecId: Int = EfhdrConstants.CODEC_LZ4
    override val name: String = "LZ4-Fast"

    private val factory: LZ4Factory by lazy { LZ4Factory.safeInstance() }

    override fun compress(rawBytes: ByteArray): ByteArray {
        val compressor = factory.fastCompressor()
        val maxLen = compressor.maxCompressedLength(rawBytes.size)
        val buf = ByteArray(maxLen)
        val actual = compressor.compress(rawBytes, 0, rawBytes.size, buf, 0, maxLen)
        return buf.copyOf(actual)
    }

    override fun decompress(compressedBytes: ByteArray, expectedUncompressedSize: Int): ByteArray {
        val decompressor = factory.safeDecompressor()
        val out = ByteArray(expectedUncompressedSize)
        val decoded = decompressor.decompress(
            compressedBytes, 0, compressedBytes.size,
            out, 0, expectedUncompressedSize
        )
        if (decoded != expectedUncompressedSize) {
            throw EfhdrException.IntegrityMismatch(
                "LZ4 decoded size $decoded != expected $expectedUncompressedSize"
            )
        }
        return out
    }
}
