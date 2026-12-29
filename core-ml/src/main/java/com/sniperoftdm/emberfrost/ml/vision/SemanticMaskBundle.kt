package com.sniperoftdm.emberfrost.ml.vision

import kotlin.math.exp

/**
 * M4 5-Class Semantic Probability Masks in [0, 1]: M_sky, M_water, M_skin, M_foliage, M_structure.
 */
data class SemanticMaskBundle(
    val width: Int,
    val height: Int,
    val sky: FloatArray,
    val water: FloatArray,
    val skin: FloatArray,
    val foliage: FloatArray,
    val structure: FloatArray,
    val inferenceTimeMs: Double
) {
    companion object {
        const val NUM_CLASSES = 5

        /**
         * Splits NHWC [H * W * 5] logits into 5 normalized [0, 1] per-class probability planes via softmax.
         */
        fun fromInterleavedLogits(
            logits: FloatArray,
            width: Int,
            height: Int,
            inferenceTimeMs: Double = 0.0
        ): SemanticMaskBundle {
            val n = width * height
            require(logits.size >= n * NUM_CLASSES) {
                "Segmentation logits length ${logits.size} < expected ${n * NUM_CLASSES}"
            }
            val sky = FloatArray(n)
            val water = FloatArray(n)
            val skin = FloatArray(n)
            val foliage = FloatArray(n)
            val structure = FloatArray(n)

            for (i in 0 until n) {
                val base = i * NUM_CLASSES
                var maxL = logits[base]
                for (c in 1 until NUM_CLASSES) {
                    if (logits[base + c] > maxL) maxL = logits[base + c]
                }
                val e0 = exp((logits[base + 0] - maxL).toDouble())
                val e1 = exp((logits[base + 1] - maxL).toDouble())
                val e2 = exp((logits[base + 2] - maxL).toDouble())
                val e3 = exp((logits[base + 3] - maxL).toDouble())
                val e4 = exp((logits[base + 4] - maxL).toDouble())
                val invSum = 1.0 / (e0 + e1 + e2 + e3 + e4).coerceAtLeast(1e-12)
                sky[i] = (e0 * invSum).toFloat()
                water[i] = (e1 * invSum).toFloat()
                skin[i] = (e2 * invSum).toFloat()
                foliage[i] = (e3 * invSum).toFloat()
                structure[i] = (e4 * invSum).toFloat()
            }
            return SemanticMaskBundle(width, height, sky, water, skin, foliage, structure, inferenceTimeMs)
        }
    }
}
