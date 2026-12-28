package com.sniperoftdm.emberfrost.camera

import kotlin.math.abs

data class ZslFrameEntry<T>(
    val timestampNs: Long,
    val sharpnessScore: Double,
    val stillnessScore: Double,
    val combinedScore: Double,
    val payload: T
)

/**
 * P3: Predictive Zero-Shutter-Lag (ZSL) Ring Buffer.
 *
 * Capacity is strictly bounded to 8..12 frames dynamically derived from available RAM
 * (NEVER 1.5s @ 30fps RAW16 which consumes ~1.1 GB).
 *
 * Score(k) = S_sharp(k) * S_still(k)
 *   S_sharp(k) = variance(Laplacian(Y_preview_k))
 *   S_still(k) = 1.0 / (1.0 + k_g * theta_frame_k)
 */
class ZslRingBuffer<T>(
    val maxCapacity: Int,
    private val onEvict: (T) -> Unit = {}
) {
    private val lock = Any()
    private val entries = ArrayDeque<ZslFrameEntry<T>>(maxCapacity)

    fun push(
        timestampNs: Long,
        sharpnessScore: Double,
        thetaFrameRad: Double,
        payload: T,
        kGyro: Double = 25.0
    ): ZslFrameEntry<T> {
        val sStill = 1.0 / (1.0 + kGyro * kotlin.math.max(0.0, thetaFrameRad))
        val entry = ZslFrameEntry(
            timestampNs = timestampNs,
            sharpnessScore = sharpnessScore,
            stillnessScore = sStill,
            combinedScore = sharpnessScore * sStill,
            payload = payload
        )
        synchronized(lock) {
            if (entries.size >= maxCapacity) {
                val evicted = entries.removeFirst()
                onEvict(evicted.payload)
            }
            entries.addLast(entry)
        }
        return entry
    }

    /**
     * Harvests the best contiguous window of [windowSize] frames around [triggerTimestampNs],
     * maximizing total Score(k) while staying anchored near the trigger moment.
     */
    fun harvestTopContiguous(triggerTimestampNs: Long, windowSize: Int): List<ZslFrameEntry<T>> {
        synchronized(lock) {
            if (entries.isEmpty()) return emptyList()
            val snapshot = entries.toList()
            val n = snapshot.size
            val k = windowSize.coerceIn(1, n)
            if (k == n) return snapshot

            var bestStart = 0
            var bestMetric = Double.NEGATIVE_INFINITY
            for (start in 0..(n - k)) {
                var sumScore = 0.0
                var minDtSec = Double.POSITIVE_INFINITY
                for (i in start until (start + k)) {
                    sumScore += snapshot[i].combinedScore
                    val dtSec = abs(snapshot[i].timestampNs - triggerTimestampNs) * 1e-9
                    if (dtSec < minDtSec) minDtSec = dtSec
                }
                // Gentle proximity weighting favors frames closest to shutter trigger
                val metric = sumScore / (1.0 + minDtSec * 2.0)
                if (metric > bestMetric) {
                    bestMetric = metric
                    bestStart = start
                }
            }
            return snapshot.subList(bestStart, bestStart + k)
        }
    }

    fun clear() {
        synchronized(lock) {
            while (entries.isNotEmpty()) {
                onEvict(entries.removeFirst().payload)
            }
        }
    }

    fun size(): Int = synchronized(lock) { entries.size }

    companion object {
        const val MIN_FRAMES = 8
        const val MAX_FRAMES = 12

        /**
         * Computes safe ZSL ring depth in [8, 12] using at most 15% of currently available RAM.
         */
        fun computeDynamicCapacity(availRamBytes: Long, singleFrameBytes: Long): Int {
            if (singleFrameBytes <= 0L) return MIN_FRAMES
            val budget = (availRamBytes * 0.15).toLong()
            val fits = (budget / singleFrameBytes).toInt()
            return fits.coerceIn(MIN_FRAMES, MAX_FRAMES)
        }

        /**
         * Computes S_sharp(k) = variance(Laplacian(Y_preview_k)) on 640x480 preview luma
         * (subsampled by [stride] for low-latency 60 FPS scoring).
         */
        fun computeLaplacianVariance(yPlane: ByteArray, width: Int, height: Int, stride: Int = 2): Double {
            if (width < 3 || height < 3 || yPlane.size < width * height) return 0.0
            val step = stride.coerceAtLeast(1)
            var count = 0
            var mean = 0.0
            var m2 = 0.0

            var y = 1
            while (y < height - 1) {
                val row = y * width
                var x = 1
                while (x < width - 1) {
                    val c = yPlane[row + x].toInt() and 0xFF
                    val up = yPlane[row - width + x].toInt() and 0xFF
                    val dn = yPlane[row + width + x].toInt() and 0xFF
                    val lt = yPlane[row + x - 1].toInt() and 0xFF
                    val rt = yPlane[row + x + 1].toInt() and 0xFF
                    val lap = (up + dn + lt + rt - 4 * c).toDouble()
                    count++
                    val delta = lap - mean
                    mean += delta / count.toDouble()
                    m2 += delta * (lap - mean)
                    x += step
                }
                y += step
            }
            return if (count > 1) m2 / count.toDouble() else 0.0
        }
    }
}
