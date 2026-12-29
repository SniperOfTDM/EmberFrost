package com.sniperoftdm.emberfrost.storage.efhdr

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class DecodedEfhdrFrame(
    val header: EfhdrHeader,
    val rgb16f: ShortArray
)

/**
 * A4 linear_hdr.efhdr Decoder: validates headers, 64-bit bounds, and per-tile CRC-32 checksums.
 * Supports both full-frame reconstruction and O(1) random-access single tile decoding.
 */
object EfhdrDecoder {

    fun parseIndex(encoded: ByteArray): Pair<EfhdrHeader, List<EfhdrTileEntry>> {
        val header = EfhdrHeader.parse(encoded, 0)
        val indexBytes = header.tileCount.toLong() * EfhdrConstants.TILE_ENTRY_BYTES.toLong()
        val minSize = EfhdrConstants.HEADER_BYTES.toLong() + indexBytes
        if (encoded.size.toLong() < minSize) {
            throw EfhdrException.TruncatedStream(
                "EFHDR stream too short for tile index: ${encoded.size} < $minSize"
            )
        }

        val buf = ByteBuffer.wrap(encoded, EfhdrConstants.HEADER_BYTES, indexBytes.toInt())
            .order(ByteOrder.LITTLE_ENDIAN)
        val entries = ArrayList<EfhdrTileEntry>(header.tileCount)
        for (i in 0 until header.tileCount) {
            entries.add(EfhdrTileEntry.readFrom(buf))
        }
        return Pair(header, entries)
    }

    fun decodeTile(
        encoded: ByteArray,
        header: EfhdrHeader,
        entries: List<EfhdrTileEntry>,
        tileX: Int,
        tileY: Int
    ): ShortArray {
        if (tileX !in 0 until header.tilesX || tileY !in 0 until header.tilesY) {
            throw EfhdrException.InvalidDimensions("Tile coordinate ($tileX, $tileY) out of bounds")
        }
        val tileIndex = tileY * header.tilesX + tileX
        val entry = entries[tileIndex]

        val (tw, th) = EfhdrTileSlicer.tileDimensions(header, tileX, tileY)
        val expectedRawBytes = tw.toLong() * th.toLong() * EfhdrConstants.BYTES_PER_PIXEL.toLong()
        if (entry.uncompressedBytes.toLong() != expectedRawBytes) {
            throw EfhdrException.InvalidDimensions(
                "Tile ($tileX,$tileY) raw size ${entry.uncompressedBytes} != expected $expectedRawBytes"
            )
        }

        val endOffset = entry.payloadOffset + entry.compressedBytes.toLong()
        if (entry.payloadOffset < EfhdrConstants.HEADER_BYTES.toLong() || endOffset > encoded.size.toLong()) {
            throw EfhdrException.TruncatedStream("Tile ($tileX,$tileY) payload exceeds stream bounds")
        }

        val payload = encoded.copyOfRange(entry.payloadOffset.toInt(), endOffset.toInt())
        val compressor = TileCompressorRegistry.forCodecId(header.codecId)
        val rawBytes = compressor.decompress(payload, entry.uncompressedBytes)

        val actualCrc = Crc32Util.compute(rawBytes)
        if (actualCrc != entry.uncompressedCrc32) {
            throw EfhdrException.IntegrityMismatch("Tile ($tileX,$tileY) CRC-32 mismatch")
        }

        return if (header.byteShuffleEnabled) {
            Float16ByteShuffler.unshuffle(rawBytes)
        } else {
            Float16ByteShuffler.unpackUnshuffled(rawBytes)
        }
    }

    fun decode(encoded: ByteArray): DecodedEfhdrFrame {
        val (header, entries) = parseIndex(encoded)
        val totalShorts64 = header.width.toLong() * header.height.toLong() * EfhdrConstants.CHANNELS_RGB.toLong()
        if (totalShorts64 > Int.MAX_VALUE.toLong()) {
            throw EfhdrException.InvalidDimensions("Decoded frame exceeds array limit")
        }
        val frame = ShortArray(totalShorts64.toInt())
        for (ty in 0 until header.tilesY) {
            for (tx in 0 until header.tilesX) {
                val tile = decodeTile(encoded, header, entries, tx, ty)
                EfhdrTileSlicer.scatterTileRgb16f(tile, frame, header, tx, ty)
            }
        }
        return DecodedEfhdrFrame(header, frame)
    }
}
