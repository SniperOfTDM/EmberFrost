package com.sniperoftdm.emberfrost.ml.vision

/**
 * M4 AutoCloseable 5-class semantic segmenter interface.
 */
interface SemanticSegmenter : AutoCloseable {
    fun segment(rgbInput: FloatArray, outputWidth: Int, outputHeight: Int): SemanticMaskBundle
}
