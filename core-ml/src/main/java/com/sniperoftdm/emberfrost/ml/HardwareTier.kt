package com.sniperoftdm.emberfrost.ml

import android.app.ActivityManager
import android.content.Context

/**
 * A3: Marketed-RAM Hardware Tiers.
 *   < 4 GB:          UNSUPPORTED (stop and inform user)
 *   Tier 1 (4-6 GB): Camera2 capture, M1 HDR, N2 Focus Stack, N3 Virtual ND, OKLab LUTs, N7 Astro. Zero LLM.
 *   Tier 2 (8-<12):  Adds M3 Depth, M4 Segmentation, and camera-closed Gemma A1 in :darkroom process.
 *   Tier 3 (12 GB+): Attempts live AI + resident Gemma ONLY if verified on-device within RAM threshold & zero lmkd kills.
 */
enum class HardwareTier(
    val displayName: String,
    val supportsDepthAndSeg: Boolean,
    val supportsCameraClosedLlm: Boolean,
    val allowsLiveAiCandidate: Boolean
) {
    UNSUPPORTED("Unsupported (< 4 GB RAM)", false, false, false),
    TIER_1("Tier 1 (4–6 GB · Core Computational)", false, false, false),
    TIER_2("Tier 2 (8–<12 GB · Darkroom AI)", true, true, false),
    TIER_3("Tier 3 (12 GB+ · Verified Live AI Candidate)", true, true, true)
}

data class HardwareTierReport(
    val totalRamBytes: Long,
    val availRamBytes: Long,
    val marketedRamGb: Int,
    val tier: HardwareTier,
    val liveAiVerifiedOnDevice: Boolean
)

object HardwareTierDetector {

    private const val GB_BYTES = 1024L * 1024L * 1024L

    /**
     * Maps kernel-reported totalMem (which is typically ~90-95% of marketed RAM due to
     * reserved modem/GPU carves) to marketed RAM GB and assigns the A3 HardwareTier.
     */
    fun classifyFromBytes(
        totalRamBytes: Long,
        availRamBytes: Long = totalRamBytes / 2,
        liveAiVerifiedOnDevice: Boolean = false
    ): HardwareTierReport {
        val totalGiB = totalRamBytes.toDouble() / GB_BYTES.toDouble()
        val marketedGb = when {
            totalGiB < 3.4 -> 3
            totalGiB < 5.2 -> 4
            totalGiB < 7.0 -> 6
            totalGiB < 10.5 -> 8
            totalGiB < 14.0 -> 12
            else -> 16
        }
        val tier = when {
            marketedGb < 4 -> HardwareTier.UNSUPPORTED
            marketedGb <= 6 -> HardwareTier.TIER_1
            marketedGb < 12 -> HardwareTier.TIER_2
            else -> HardwareTier.TIER_3
        }
        return HardwareTierReport(
            totalRamBytes = totalRamBytes,
            availRamBytes = availRamBytes,
            marketedRamGb = marketedGb,
            tier = tier,
            liveAiVerifiedOnDevice = (tier == HardwareTier.TIER_3) && liveAiVerifiedOnDevice
        )
    }

    fun detect(context: Context, liveAiVerifiedOnDevice: Boolean = false): HardwareTierReport {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return classifyFromBytes(
            totalRamBytes = info.totalMem,
            availRamBytes = info.availMem,
            liveAiVerifiedOnDevice = liveAiVerifiedOnDevice
        )
    }
}
