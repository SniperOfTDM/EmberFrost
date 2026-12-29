package com.sniperoftdm.emberfrost.storage.efhdr

import kotlinx.serialization.Serializable

/**
 * Measured throughput and compression ratio metrics for a single .efhdr codec run.
 */
@Serializable
data class CodecBenchmarkStats(
    val codecName: String,
    val byteShuffle: Boolean,
    val rawBytes: Long,
    val compressedBytes: Long,
    val compressionRatio: Double,
    val encodeTimeMs: Double,
    val decodeTimeMs: Double,
    val encodeThroughputMbPerSec: Double,
    val decodeThroughputMbPerSec: Double
)

@Serializable
data class EfhdrBenchmarkReport(
    val width: Int,
    val height: Int,
    val tileSize: Int,
    val zstdLevel1: CodecBenchmarkStats,
    val lz4Fast: CodecBenchmarkStats
)
