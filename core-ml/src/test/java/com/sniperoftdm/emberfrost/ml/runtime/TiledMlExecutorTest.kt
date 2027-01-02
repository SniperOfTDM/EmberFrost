package com.sniperoftdm.emberfrost.ml.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log10
import kotlin.math.sin

class TiledMlExecutorTest {

    @Test
    fun tiledIdentityAndSmoothFilter_produceSeamlessOutputAbove45DbPsnr() {
        val w = 320
        val h = 240
        val src = FloatArray(w * h * 3) { idx ->
            val p = idx / 3
            val x = p % w
            val y = p / w
            (0.5 + 0.45 * sin(x * 0.05 + y * 0.03 + (idx % 3))).toFloat().coerceIn(0f, 1f)
        }

        val (identityOut, idStats) = TiledMlExecutor.processRgbFloatTiled(
            rgbInput = src,
            width = w,
            height = h,
            initialTileSize = 128,
            overlap = 24
        ) { tile, _, _ -> tile.copyOf() }

        assertTrue(idStats.tilesProcessed >= 6)
        assertTrue(psnrDb(src, identityOut) > 80.0)

        // Compare tiled smooth gain filter against untiled reference
        val untiledRef = FloatArray(src.size) { (src[it] * 0.85f + 0.07f).coerceIn(0f, 1f) }
        val (tiledOut, _) = TiledMlExecutor.processRgbFloatTiled(
            rgbInput = src,
            width = w,
            height = h,
            initialTileSize = 128,
            overlap = 24
        ) { tile, _, _ -> FloatArray(tile.size) { (tile[it] * 0.85f + 0.07f).coerceIn(0f, 1f) } }

        assertTrue("Expected PSNR > 45 dB", psnrDb(untiledRef, tiledOut) > 45.0)
    }

    @Test
    fun oomAtLargeTileSize_automaticallyDowngradesAndSucceeds() {
        val w = 300
        val h = 300
        val src = FloatArray(w * h * 3) { 0.4f }

        val (out, stats) = TiledMlExecutor.processRgbFloatTiled(
            rgbInput = src,
            width = w,
            height = h,
            initialTileSize = 512,
            overlap = 32
        ) { tile, tw, th ->
            if (tw > 256 || th > 256) throw OutOfMemoryError("Simulated 512 tile OOM")
            tile.copyOf()
        }

        assertTrue(stats.downgradedFromOom)
        assertEquals(256, stats.effectiveTileSize)
        assertEquals(src.size, out.size)
    }

    @Test
    fun fallbackOrchestrator_recordsFailuresAndDegradesToAnalyticalDsp() {
        val failedIds = mutableListOf<String>()
        val (result, prov) = MlFallbackOrchestrator.executeWithFallback(
            stageName = "denoise",
            candidates = emptyList(),
            onRecordModelFailure = { failedIds += it },
            runModel = { error("Should not run") },
            analyticalFallback = { 42 }
        )

        assertEquals(42, result)
        assertFalse(prov.usedLocalAi)
        assertTrue(failedIds.isEmpty())
    }

    private fun psnrDb(a: FloatArray, b: FloatArray): Double {
        var mse = 0.0
        for (i in a.indices) {
            val d = (a[i] - b[i]).toDouble()
            mse += d * d
        }
        mse /= a.size.toDouble()
        if (mse < 1e-12) return 100.0
        return 10.0 * log10(1.0 / mse)
    }
}
