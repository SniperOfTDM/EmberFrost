package com.sniperoftdm.emberfrost.ml.vision

import com.sniperoftdm.emberfrost.ml.registry.ModelResolveResult
import com.sniperoftdm.emberfrost.ml.registry.ModelRole
import com.sniperoftdm.emberfrost.ml.registry.OfflineModelRegistry

/**
 * M3 Offline Depth Anything V2 Small (.tflite) runner backed by LiteRT 2.4 CompiledModel.
 */
class DepthAnythingV2Runner(
    private val session: LiteRtModelSession
) : DepthEstimator {

    override fun estimate(rgbFloatCHWOrHWC: FloatArray, outputWidth: Int, outputHeight: Int): DepthMapResult {
        val raw = session.runFloat(rgbFloatCHWOrHWC)
        val expected = outputWidth * outputHeight
        require(raw.size >= expected) {
            "Depth Anything V2 output length ${raw.size} < expected ${outputWidth}x$outputHeight"
        }
        val slice = if (raw.size == expected) raw else raw.copyOf(expected)
        val normalized = DepthEstimator.normalizeToUnitInverseDepth(slice)
        return DepthMapResult(
            width = outputWidth,
            height = outputHeight,
            relativeInverseDepth = normalized,
            inferenceTimeMs = session.lastInferenceDurationMs()
        )
    }

    override fun close() {
        session.close()
    }

    companion object {
        fun openFromRegistry(registry: OfflineModelRegistry, preferGpu: Boolean = true): DepthAnythingV2Runner {
            return when (val res = registry.resolveVerified(ModelRole.DEPTH_ANYTHING_V2_SMALL)) {
                is ModelResolveResult.Verified -> DepthAnythingV2Runner(LiteRtModelSession(res.file, preferGpu))
                is ModelResolveResult.Missing -> throw IllegalStateException(res.detail)
                is ModelResolveResult.Rejected -> throw SecurityException(res.reason)
            }
        }
    }
}
