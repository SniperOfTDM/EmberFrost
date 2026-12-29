package com.sniperoftdm.emberfrost.storage.vault

import kotlin.math.abs
import kotlin.math.sqrt

data class DuplicateCandidateInput(
    val mediaId: String,
    val displayName: String,
    val dHash64: Long,
    val colorProfile: OklabColorProfile,
    val sharpnessScore: Float,
    val sizeBytes: Long
)

data class DuplicateCluster(
    val clusterId: String,
    val recommendedKeepId: String,
    val items: List<DuplicateCandidateInput>,
    val reclaimableBytes: Long
)

data class BurstFrameCandidate(
    val frameIndex: Int,
    val label: String,
    val laplacianSharpness: Float,
    val gyroBlurPx: Float = 0f
)

data class BestShotPickResult(
    val winnerIndex: Int,
    val rankedScores: List<Pair<Int, Float>> // (frameIndex, compositeScore)
)

/**
 * 100% Offline Perceptual Duplicate / Near-Duplicate Finder (64-bit dHash + OKLab distance)
 * and Burst Best-Shot Sharpness Picker (Laplacian variance weighted by gyro steadiness).
 */
object DuplicateAndBestShotAnalyzer {

    /**
     * Computes a 64-bit perceptual difference hash (9x8 grayscale adjacent-pixel gradient sign).
     * Robust to minor compression, resizing, and slight exposure shifts.
     */
    fun computeDHash64(argbPixels: IntArray, width: Int, height: Int): Long {
        if (width < 2 || height < 2 || argbPixels.size < width * height) return 0L
        val gray = FloatArray(9 * 8)
        for (gy in 0 until 8) {
            val sy = ((gy * height) / 8).coerceIn(0, height - 1) * width
            for (gx in 0 until 9) {
                val sx = ((gx * width) / 9).coerceIn(0, width - 1)
                val p = argbPixels[sy + sx]
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                gray[gy * 9 + gx] = 0.2126f * r + 0.7152f * g + 0.0722f * b
            }
        }
        var hash = 0L
        var bit = 0
        for (gy in 0 until 8) {
            for (gx in 0 until 8) {
                if (gray[gy * 9 + gx + 1] > gray[gy * 9 + gx]) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash
    }

    fun hammingDistance64(hashA: Long, hashB: Long): Int =
        java.lang.Long.bitCount(hashA xor hashB)

    /**
     * Groups visually identical or near-duplicate photos by 64-bit dHash Hamming distance
     * plus OKLab luminance/chroma proximity, crowning the sharpest frame as recommended keeper.
     */
    fun findDuplicateClusters(
        candidates: List<DuplicateCandidateInput>,
        maxHammingDistance: Int = 8,
        maxOklabLumaDelta: Float = 0.12f
    ): List<DuplicateCluster> {
        val visited = BooleanArray(candidates.size)
        val clusters = ArrayList<DuplicateCluster>()

        for (i in candidates.indices) {
            if (visited[i]) continue
            val seed = candidates[i]
            val group = ArrayList<DuplicateCandidateInput>()
            group.add(seed)
            visited[i] = true

            for (j in i + 1 until candidates.size) {
                if (visited[j]) continue
                val other = candidates[j]
                val ham = hammingDistance64(seed.dHash64, other.dHash64)
                val dL = abs(seed.colorProfile.meanL - other.colorProfile.meanL)
                val dC = abs(seed.colorProfile.meanChroma - other.colorProfile.meanChroma)
                if (ham <= maxHammingDistance && dL <= maxOklabLumaDelta && dC <= 0.10f) {
                    group.add(other)
                    visited[j] = true
                }
            }

            if (group.size >= 2) {
                val sortedBySharp = group.sortedByDescending { it.sharpnessScore }
                val winner = sortedBySharp.first()
                val reclaimable = sortedBySharp.drop(1).sumOf { it.sizeBytes.coerceAtLeast(0L) }
                clusters.add(
                    DuplicateCluster(
                        clusterId = "dup_${winner.mediaId}",
                        recommendedKeepId = winner.mediaId,
                        items = sortedBySharp,
                        reclaimableBytes = reclaimable
                    )
                )
            }
        }
        return clusters.sortedByDescending { it.reclaimableBytes }
    }

    /**
     * Laplacian variance sharpness score on an ARGB thumbnail for burst Best-Shot selection.
     */
    fun computeThumbnailSharpness(argbPixels: IntArray, width: Int, height: Int): Float {
        if (width < 4 || height < 4 || argbPixels.size < width * height) return 0f
        fun lumaAt(x: Int, y: Int): Float {
            val p = argbPixels[y * width + x]
            return 0.2126f * ((p ushr 16) and 0xFF) + 0.7152f * ((p ushr 8) and 0xFF) + 0.0722f * (p and 0xFF)
        }
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val lap = 4f * lumaAt(x, y) - lumaAt(x - 1, y) - lumaAt(x + 1, y) - lumaAt(x, y - 1) - lumaAt(x, y + 1)
                sum += lap
                sumSq += lap * lap
                n++
            }
        }
        if (n <= 1) return 0f
        val mean = sum / n
        return sqrt(((sumSq / n) - mean * mean).coerceAtLeast(0.0)).toFloat()
    }

    /** Picks the sharpest, steadiest frame from a capture burst. */
    fun pickBestBurstShot(frames: List<BurstFrameCandidate>): BestShotPickResult {
        if (frames.isEmpty()) return BestShotPickResult(-1, emptyList())
        val scored = frames.map { f ->
            val stillWeight = 1.0f / (1.0f + 0.65f * f.gyroBlurPx.coerceAtLeast(0f))
            f.frameIndex to (f.laplacianSharpness.coerceAtLeast(0f) * stillWeight)
        }.sortedByDescending { it.second }
        return BestShotPickResult(
            winnerIndex = scored.first().first,
            rankedScores = scored
        )
    }
}
