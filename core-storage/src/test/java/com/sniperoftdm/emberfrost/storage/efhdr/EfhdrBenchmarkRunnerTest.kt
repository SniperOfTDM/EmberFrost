package com.sniperoftdm.emberfrost.storage.efhdr

import org.junit.Assert.assertTrue
import org.junit.Test

class EfhdrBenchmarkRunnerTest {

    @Test
    fun benchmarkRunner_comparesZstdLevel1AgainstLz4WithByteShuffle() {
        val w = 256
        val h = 192
        val frame = ShortArray(w * h * 3) { i ->
            val x = (i / 3) % w
            val y = (i / 3) / w
            // Smooth HDR gradient across exponent bands
            (0x3600 + ((x + y) / 4) * 8 + (i % 3)).toShort()
        }

        val report = EfhdrBenchmarkRunner.runComparison(frame, w, h, iterations = 2)
        assertTrue("Zstd-L1 should compress smooth HDR frame", report.zstdLevel1.compressionRatio > 1.5)
        assertTrue("LZ4 should compress smooth HDR frame", report.lz4Fast.compressionRatio > 1.2)
        assertTrue("Zstd-L1 throughput > 0", report.zstdLevel1.encodeThroughputMbPerSec > 0.0)
        assertTrue("LZ4 throughput > 0", report.lz4Fast.decodeThroughputMbPerSec > 0.0)
    }
}
