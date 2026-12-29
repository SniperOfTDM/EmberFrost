package com.sniperoftdm.emberfrost.storage.efhdr

/**
 * A4 On-Device Benchmark Harness: measures real encode/decode throughput and compression ratio
 * of Zstd level 1 vs LZ4 on tiled 64x64 byte-shuffled RGB16F frames.
 */
object EfhdrBenchmarkRunner {

    fun runComparison(
        frameRgb16f: ShortArray,
        width: Int,
        height: Int,
        tileSize: Int = EfhdrConstants.DEFAULT_TILE_SIZE,
        byteShuffle: Boolean = true,
        iterations: Int = 3
    ): EfhdrBenchmarkReport {
        val runs = iterations.coerceAtLeast(1)
        val zstdStats = measureCodec(frameRgb16f, width, height, EfhdrConstants.CODEC_ZSTD_L1, tileSize, byteShuffle, runs)
        val lz4Stats = measureCodec(frameRgb16f, width, height, EfhdrConstants.CODEC_LZ4, tileSize, byteShuffle, runs)
        return EfhdrBenchmarkReport(
            width = width,
            height = height,
            tileSize = tileSize,
            zstdLevel1 = zstdStats,
            lz4Fast = lz4Stats
        )
    }

    private fun measureCodec(
        frameRgb16f: ShortArray,
        width: Int,
        height: Int,
        codecId: Int,
        tileSize: Int,
        byteShuffle: Boolean,
        iterations: Int
    ): CodecBenchmarkStats {
        val rawBytes = frameRgb16f.size.toLong() * 2L
        val compressor = TileCompressorRegistry.forCodecId(codecId)

        // Warmup
        var encoded = EfhdrEncoder.encode(frameRgb16f, width, height, codecId, byteShuffle, tileSize)
        EfhdrDecoder.decode(encoded)

        var totalEncodeNs = 0L
        var totalDecodeNs = 0L
        for (i in 0 until iterations) {
            val t0 = System.nanoTime()
            encoded = EfhdrEncoder.encode(frameRgb16f, width, height, codecId, byteShuffle, tileSize)
            val t1 = System.nanoTime()
            EfhdrDecoder.decode(encoded)
            val t2 = System.nanoTime()
            totalEncodeNs += (t1 - t0)
            totalDecodeNs += (t2 - t1)
        }

        val avgEncodeMs = (totalEncodeNs.toDouble() / iterations) * 1e-6
        val avgDecodeMs = (totalDecodeNs.toDouble() / iterations) * 1e-6
        val rawMb = rawBytes.toDouble() / (1024.0 * 1024.0)
        val encThroughput = if (avgEncodeMs > 1e-6) rawMb / (avgEncodeMs * 1e-3) else 0.0
        val decThroughput = if (avgDecodeMs > 1e-6) rawMb / (avgDecodeMs * 1e-3) else 0.0
        val ratio = if (encoded.isNotEmpty()) rawBytes.toDouble() / encoded.size.toDouble() else 1.0

        return CodecBenchmarkStats(
            codecName = compressor.name,
            byteShuffle = byteShuffle,
            rawBytes = rawBytes,
            compressedBytes = encoded.size.toLong(),
            compressionRatio = ratio,
            encodeTimeMs = avgEncodeMs,
            decodeTimeMs = avgDecodeMs,
            encodeThroughputMbPerSec = encThroughput,
            decodeThroughputMbPerSec = decThroughput
        )
    }
}
