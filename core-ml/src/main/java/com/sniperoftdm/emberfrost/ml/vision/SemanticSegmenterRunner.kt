package com.sniperoftdm.emberfrost.ml.vision

import com.sniperoftdm.emberfrost.ml.registry.ModelResolveResult
import com.sniperoftdm.emberfrost.ml.registry.ModelRole
import com.sniperoftdm.emberfrost.ml.registry.OfflineModelRegistry

/**
 * M4 Offline 5-class semantic segmentation runner backed by LiteRT 2.4 CompiledModel.
 */
class SemanticSegmenterRunner(
    private val session: LiteRtModelSession
) : SemanticSegmenter {

    override fun segment(rgbInput: FloatArray, outputWidth: Int, outputHeight: Int): SemanticMaskBundle {
        val logits = session.runFloat(rgbInput)
        return SemanticMaskBundle.fromInterleavedLogits(
            logits = logits,
            width = outputWidth,
            height = outputHeight,
            inferenceTimeMs = session.lastInferenceDurationMs()
        )
    }

    override fun close() {
        session.close()
    }

    companion object {
        fun openFromRegistry(registry: OfflineModelRegistry, preferGpu: Boolean = true): SemanticSegmenterRunner {
            return when (val res = registry.resolveVerified(ModelRole.SEMANTIC_SEG_5CLASS)) {
                is ModelResolveResult.Verified -> SemanticSegmenterRunner(LiteRtModelSession(res.file, preferGpu))
                is ModelResolveResult.Missing -> throw IllegalStateException(res.detail)
                is ModelResolveResult.Rejected -> throw SecurityException(res.reason)
            }
        }
    }
}
