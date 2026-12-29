package com.sniperoftdm.emberfrost.storage.efhdr

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A4 linear_hdr.efhdr Encoder: slices RGB16F frames into 64x64 tiles, applies IEEE-754
 * float16 byte-shuffle, compresses each tile (default Zstd level 1), and writes an indexed container.
 */
object EfhdrEncoder {

    fun encode(
        frameRgb16f: ShortArray,
        width: Int,
        height: Int,
        codecId: Int = EfhdrConstants.CODEC_ZSTD_L1,
        byteShuffle: Boolean = true,
        tileSize: Int = EfhdrConstants.DEFAULT_TILE_SIZE
    ): ByteArray {
        val flags = if (byteShuffle) EfhdrConstants.FLAG_BYTE_SHUFFLE else 0
        val header = EfhdrHeader(
            codecId = codecId,
            flags = flags,
            tileSize = tileSize,
            width = width,
            height = height
        )

        val expectedShorts = width.toLong() * height.toLong() * EfhdrConstants.CHANNELS_RGB.toLong()
        if (frameRgb16f.size.toLong() != expectedShorts) {
            throw EfhdrException.InvalidDimensions(
                "RGB16F array length ${frameRgb16f.size} != expected $expectedShorts for ${width}x$height"
            )
        }

        val compressor = TileCompressorRegistry.forCodecId(codecId)
        val entries = ArrayList<EfhdrTileEntry>(header.tileCount)
        val compressedTiles = ArrayList<ByteArray>(header.tileCount)

        val indexTableBytes = header.tileCount.toLong() * EfhdrConstants.TILE_ENTRY_BYTES.toLong()
        var currentOffset = EfhdrConstants.HEADER_BYTES.toLong() + indexTableBytes

        for (ty in 0 until header.tilesY) {
            for (tx in 0 until header.tilesX) {
                val tileHalfs = EfhdrTileSlicer.extractTileRgb16f(frameRgb16f, header, tx, ty)
                val rawTileBytes = if (byteShuffle) {
                    Float16ByteShuffler.shuffle(tileHalfs)
                } else {
                    Float16ByteShuffler.packUnshuffled(tileHalfs)
                }
                val crc = Crc32Util.compute(rawTileBytes)
                val compressed = compressor.compress(rawTileBytes)

                entries.add(
                    EfhdrTileEntry(
                        payloadOffset = currentOffset,
                        compressedBytes = compressed.size,
                        uncompressedBytes = rawTileBytes.size,
                        uncompressedCrc32 = crc
                    )
                )
                compressedTiles.add(compressed)
                currentOffset += compressed.size.toLong()
            }
        }

        val totalSize = currentOffset.toInt()
        val out = ByteArrayOutputStream(totalSize)
        out.write(header.toBytes())

        val indexBuf = ByteBuffer.allocate(indexTableBytes.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        for (entry in entries) {
            entry.writeTo(indexBuf)
        }
        out.write(indexBuf.array())

        for (payload in compressedTiles) {
            out.write(payload)
        }
        return out.toByteArray()
    }
}
