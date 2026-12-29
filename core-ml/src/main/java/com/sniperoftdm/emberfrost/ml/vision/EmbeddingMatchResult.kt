package com.sniperoftdm.emberfrost.ml.vision

/**
 * M2 Lighting & Composition live matcher output.
 */
data class EmbeddingMatchResult(
    val cosineSimilarity: Double,
    val matchPct: Double,
    val evDelta: Double,
    val backlightEv: Double
)
