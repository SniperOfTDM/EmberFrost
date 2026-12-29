package com.sniperoftdm.emberfrost.ml.registry

import kotlinx.serialization.Serializable

/**
 * Offline ML model roles loaded from app-external offline storage (files/models/).
 */
@Serializable
enum class ModelRole(val defaultFileName: String) {
    DEPTH_ANYTHING_V2_SMALL("depth_anything_v2_small.tflite"),
    SEMANTIC_SEG_5CLASS("semantic_seg_5class.tflite"),
    VISION_EMBEDDER("vision_embedder_apache2.tflite"),
    GEMMA_4_E2B_MENTOR("gemma-4-E2B-it.litertlm")
}
