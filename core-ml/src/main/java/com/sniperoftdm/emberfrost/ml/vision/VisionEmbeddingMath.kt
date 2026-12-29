package com.sniperoftdm.emberfrost.ml.vision

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * M2 Lighting & Composition Embedding Matcher Math:
 *   sim          = dot(v_live, v_ref) / (||v_live||_2 * ||v_ref||_2)
 *   match_pct    = clamp((sim - sim_min) / (sim_max - sim_min), 0.0, 1.0) * 100.0
 *   EV_delta     = log2(mean_L_ref / max(mean_L_live, 1e-4))
 *   backlight_ev = log2(mean_Y_subject / max(mean_Y_background, 1e-4))
 */
object VisionEmbeddingMath {

    private val INV_LN2 = 1.0 / ln(2.0)

    fun l2Normalize(vec: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in vec) {
            sumSq += v.toDouble() * v.toDouble()
        }
        val norm = sqrt(sumSq)
        if (norm < 1e-12) return FloatArray(vec.size)
        val inv = (1.0 / norm).toFloat()
        return FloatArray(vec.size) { i -> vec[i] * inv }
    }

    fun cosineSimilarity(vLive: FloatArray, vRef: FloatArray): Double {
        require(vLive.size == vRef.size && vLive.isNotEmpty()) {
            "Embedding dimensions must match and be non-empty (${vLive.size} vs ${vRef.size})"
        }
        var dot = 0.0
        var normLiveSq = 0.0
        var normRefSq = 0.0
        for (i in vLive.indices) {
            val a = vLive[i].toDouble()
            val b = vRef[i].toDouble()
            dot += a * b
            normLiveSq += a * a
            normRefSq += b * b
        }
        val denom = sqrt(normLiveSq) * sqrt(normRefSq)
        return if (denom < 1e-12) 0.0 else (dot / denom).coerceIn(-1.0, 1.0)
    }

    fun computeMatchPercent(
        cosineSim: Double,
        simMin: Double = 0.25,
        simMax: Double = 0.90
    ): Double {
        val span = max(simMax - simMin, 1e-6)
        return ((cosineSim - simMin) / span).coerceIn(0.0, 1.0) * 100.0
    }

    fun computeEvDelta(meanLRef: Double, meanLLive: Double): Double {
        val num = max(meanLRef, 1e-4)
        val den = max(meanLLive, 1e-4)
        return ln(num / den) * INV_LN2
    }

    fun computeBacklightEv(meanYSubject: Double, meanYBackground: Double): Double {
        val num = max(meanYSubject, 1e-4)
        val den = max(meanYBackground, 1e-4)
        return ln(num / den) * INV_LN2
    }

    fun evaluate(
        vLive: FloatArray,
        vRef: FloatArray,
        meanLRef: Double,
        meanLLive: Double,
        meanYSubject: Double,
        meanYBackground: Double,
        simMin: Double = 0.25,
        simMax: Double = 0.90
    ): EmbeddingMatchResult {
        val sim = cosineSimilarity(vLive, vRef)
        return EmbeddingMatchResult(
            cosineSimilarity = sim,
            matchPct = computeMatchPercent(sim, simMin, simMax),
            evDelta = computeEvDelta(meanLRef, meanLLive),
            backlightEv = computeBacklightEv(meanYSubject, meanYBackground)
        )
    }
}
