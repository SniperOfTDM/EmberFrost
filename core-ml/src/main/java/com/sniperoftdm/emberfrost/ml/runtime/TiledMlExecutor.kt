package com.sniperoftdm.emberfrost.ml.runtime

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min

/**
 * Overlap-tile RGB float32 processor with raised-cosine (Hann) feather blending.
 *
 * Ensures 12 MP - 50 MP images execute through neural or heavy spatial filters
 * inside bounded RAM budgets without visible tile seam artifacts.
 */
object TiledMlExecutor {

    data class TileConfig(
        val tileSize: Int = 256,
        val overlap: Int = 32
    ) {
        init {
            require(tileSize >= 64) { "tileSize must be >= 64" }
            require(overlap in 0 until tileSize / 2) { "overlap must be in 0..tileSize/2-1" }
        }
    }

    data class TiledExecutionStats(
        val tilesProcessed: Int,
        val effectiveTileSize: Int,
        val downgradedFromOom: Boolean
    )

    /**
     * Runs [processTile] across overlapping tiles of an interleaved RGB float image [rgbInput]
     * (size = width * height * 3) and feather-blends tile overlaps seamlessly.
     *
     * Automatically downgrades from 512px -> 256px tiles if an OutOfMemoryError occurs.
     */
    fun processRgbFloatTiled(
        rgbInput: FloatArray,
        width: Int,
        height: Int,
        initialTileSize: Int = 256,
        overlap: Int = 32,
        onTileProgress: ((completed: Int, total: Int) -> Unit)? = null,
        processTile: (tileRgb: FloatArray, tileW: Int, tileH: Int) -> FloatArray
    ): Pair<FloatArray, TiledExecutionStats> {
        require(width > 0 && height > 0) { "Invalid dimensions ${width}x$height" }
        require(rgbInput.size == width * height * 3) { "Expected ${width * height * 3} floats, got ${rgbInput.size}" }

        var currentTileSize = initialTileSize.coerceAtLeast(64)
        var downgraded = false

        while (true) {
            try {
                val safeOverlap = min(overlap, currentTileSize / 4)
                val (output, tileCount) = executePass(
                    rgbInput = rgbInput,
                    width = width,
                    height = height,
                    tileSize = currentTileSize,
                    overlap = safeOverlap,
                    onTileProgress = onTileProgress,
                    processTile = processTile
                )
                return output to TiledExecutionStats(
                    tilesProcessed = tileCount,
                    effectiveTileSize = currentTileSize,
                    downgradedFromOom = downgraded
                )
            } catch (oom: OutOfMemoryError) {
                if (currentTileSize > 128) {
                    currentTileSize /= 2
                    downgraded = true
                    System.gc()
                } else {
                    throw oom
                }
            }
        }
    }

    private fun executePass(
        rgbInput: FloatArray,
        width: Int,
        height: Int,
        tileSize: Int,
        overlap: Int,
        onTileProgress: ((completed: Int, total: Int) -> Unit)?,
        processTile: (tileRgb: FloatArray, tileW: Int, tileH: Int) -> FloatArray
    ): Pair<FloatArray, Int> {
        val step = (tileSize - overlap).coerceAtLeast(1)
        val xStarts = computeTileStarts(width, tileSize, step)
        val yStarts = computeTileStarts(height, tileSize, step)
        val totalTiles = xStarts.size * yStarts.size

        val accumRgb = FloatArray(width * height * 3)
        val accumWeight = FloatArray(width * height)
        var done = 0

        for (y0 in yStarts) {
            val tileH = min(tileSize, height - y0)
            val wy = buildFeatherWeights1D(tileH, overlap, isStartEdge = (y0 == 0), isEndEdge = (y0 + tileH >= height))

            for (x0 in xStarts) {
                val tileW = min(tileSize, width - x0)
                val wx = buildFeatherWeights1D(tileW, overlap, isStartEdge = (x0 == 0), isEndEdge = (x0 + tileW >= width))

                val tileIn = FloatArray(tileW * tileH * 3)
                for (ty in 0 until tileH) {
                    val srcRowOff = ((y0 + ty) * width + x0) * 3
                    val dstRowOff = (ty * tileW) * 3
                    System.arraycopy(rgbInput, srcRowOff, tileIn, dstRowOff, tileW * 3)
                }

                val tileOut = processTile(tileIn, tileW, tileH)
                require(tileOut.size == tileW * tileH * 3) {
                    "Tile processor returned ${tileOut.size} floats, expected ${tileW * tileH * 3}"
                }

                for (ty in 0 until tileH) {
                    val rowW = wy[ty]
                    val imgY = y0 + ty
                    for (tx in 0 until tileW) {
                        val w = rowW * wx[tx]
                        val imgIdx = imgY * width + (x0 + tx)
                        val tOff = (ty * tileW + tx) * 3
                        val iOff = imgIdx * 3
                        accumRgb[iOff] += tileOut[tOff] * w
                        accumRgb[iOff + 1] += tileOut[tOff + 1] * w
                        accumRgb[iOff + 2] += tileOut[tOff + 2] * w
                        accumWeight[imgIdx] += w
                    }
                }

                done++
                onTileProgress?.invoke(done, totalTiles)
            }
        }

        for (i in 0 until width * height) {
            val w = accumWeight[i]
            if (w > 1e-6f) {
                val inv = 1.0f / w
                val off = i * 3
                accumRgb[off] *= inv
                accumRgb[off + 1] *= inv
                accumRgb[off + 2] *= inv
            }
        }
        return accumRgb to totalTiles
    }

    private fun computeTileStarts(length: Int, tileSize: Int, step: Int): List<Int> {
        if (length <= tileSize) return listOf(0)
        val starts = mutableListOf<Int>()
        var pos = 0
        while (pos + tileSize < length) {
            starts += pos
            pos += step
        }
        starts += (length - tileSize).coerceAtLeast(0)
        return starts.distinct()
    }

    private fun buildFeatherWeights1D(
        tileLen: Int,
        overlap: Int,
        isStartEdge: Boolean,
        isEndEdge: Boolean
    ): FloatArray {
        val weights = FloatArray(tileLen) { 1.0f }
        if (overlap <= 0) return weights
        val ramp = min(overlap, tileLen / 2)
        if (!isStartEdge) {
            for (i in 0 until ramp) {
                val t = (i + 0.5f) / ramp.toFloat()
                weights[i] *= (0.5 - 0.5 * cos(PI * t)).toFloat().coerceAtLeast(1e-3f)
            }
        }
        if (!isEndEdge) {
            for (i in 0 until ramp) {
                val t = (i + 0.5f) / ramp.toFloat()
                val idx = tileLen - 1 - i
                weights[idx] *= (0.5 - 0.5 * cos(PI * t)).toFloat().coerceAtLeast(1e-3f)
            }
        }
        return weights
    }
}
