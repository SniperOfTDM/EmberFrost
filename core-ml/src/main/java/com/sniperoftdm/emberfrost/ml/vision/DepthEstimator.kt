package com.sniperoftdm.emberfrost.ml.vision

/**
 * M3 AutoCloseable Depth Estimator interface + min-max normalization to [0, 1].
 */
interface DepthEstimator : AutoCloseable {
    fun estimate(rgbFloatCHWOrHWC: FloatArray, outputWidth: Int, outputHeight: Int): DepthMapResult

    companion object {
        fun normalizeToUnitInverseDepth(raw: FloatArray): FloatArray {
            if (raw.isEmpty()) return FloatArray(0)
            var minV = Float.POSITIVE_INFINITY
            var maxV = Float.NEGATIVE_INFINITY
            for (v in raw) {
                if (v.isFinite()) {
                    if (v < minV) minV = v
                    if (v > maxV) maxV = v
                }
            }
            if (!minV.isFinite() || !maxV.isFinite()) return FloatArray(raw.size) { 0.5f }
            val span = maxV - minV
            if (span < 1e-6f) return FloatArray(raw.size) { 0.5f }
            val invSpan = 1.0f / span
            return FloatArray(raw.size) { i ->
                val v = raw[i]
                if (v.isFinite()) ((v - minV) * invSpan).coerceIn(0.0f, 1.0f) else 0.0f
            }
        }
    }
}
