package com.sniperoftdm.emberfrost.storage.efhdr

/**
 * Uncompressed pass-through codec for baseline benchmarking and diagnostics.
 */
object RawPassThroughCompressor : TileCompressor {
    override val codecId: Int = EfhdrConstants.CODEC_RAW
    override val name: String = "Raw-Uncompressed"

    override fun compress(rawBytes: ByteArray): ByteArray = rawBytes.copyOf()

    override fun decompress(compressedBytes: ByteArray, expectedUncompressedSize: Int): ByteArray {
        if (compressedBytes.size != expectedUncompressedSize) {
            throw EfhdrException.IntegrityMismatch(
                "Raw tile length ${compressedBytes.size} != expected $expectedUncompressedSize"
            )
        }
        return compressedBytes.copyOf()
    }
}
