package com.sniperoftdm.emberfrost.ml.mentor

import kotlinx.serialization.Serializable

/**
 * A1 Verification Rule: On-device benchmark metrics for gemma-4-E2B-it.litertlm.
 * Strictly populated from real measured timestamps and /proc/self/status VmHWM on target hardware.
 */
@Serializable
data class MentorBenchmarkMetrics(
    val coldLoadTimeMs: Double,
    val ttftWithImageMs: Double,
    val totalGenerationMs: Double,
    val decodeTokensPerSec: Double,
    val prefillTokenCount: Int,
    val decodeTokenCount: Int,
    val peakRssKb: Long,
    val thinkingEnabled: Boolean = false
)
