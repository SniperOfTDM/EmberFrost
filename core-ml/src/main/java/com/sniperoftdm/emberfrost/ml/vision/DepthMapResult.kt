package com.sniperoftdm.emberfrost.ml.vision

/**
 * M3 Relative Inverse Depth Map produced by Depth Anything V2 Small (.tflite).
 * Values lie in [0, 1] where higher = closer (artistic relative depth; NOT metric metres).
 */
data class DepthMapResult(
    val width: Int,
    val height: Int,
    val relativeInverseDepth: FloatArray,
    val inferenceTimeMs: Double
)
