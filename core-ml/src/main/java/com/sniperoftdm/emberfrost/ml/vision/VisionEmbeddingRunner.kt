package com.sniperoftdm.emberfrost.ml.vision

import com.sniperoftdm.emberfrost.ml.registry.ModelResolveResult
import com.sniperoftdm.emberfrost.ml.registry.ModelRole
import com.sniperoftdm.emberfrost.ml.registry.OfflineModelRegistry

/**
 * M2 Vision Embedding Runner.
 * Strictly loads ONLY Apache-2.0 / MIT license-verified vision backbones (e.g., SigLIP / OpenCLIP Apache-2.0)
 * via OfflineModelRegistry + ModelLicenseGuard. Never permits research-only weights like MobileCLIP2.
 */
class VisionEmbeddingRunner(
    private val session: LiteRtModelSession,
    val verifiedLicense: String
) : AutoCloseable {

    fun extractNormalizedEmbedding(rgbInput: FloatArray): FloatArray {
        val raw = session.runFloat(rgbInput)
        return VisionEmbeddingMath.l2Normalize(raw)
    }

    override fun close() {
        session.close()
    }

    companion object {
        fun openFromRegistry(registry: OfflineModelRegistry, preferGpu: Boolean = true): VisionEmbeddingRunner {
            return when (val res = registry.resolveVerified(ModelRole.VISION_EMBEDDER)) {
                is ModelResolveResult.Verified -> VisionEmbeddingRunner(
                    session = LiteRtModelSession(res.file, preferGpu),
                    verifiedLicense = res.entry.spdxLicense
                )
                is ModelResolveResult.Missing -> throw IllegalStateException(res.detail)
                is ModelResolveResult.Rejected -> throw SecurityException(res.reason)
            }
        }
    }
}
