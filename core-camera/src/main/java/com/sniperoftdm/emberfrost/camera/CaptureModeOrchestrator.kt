package com.sniperoftdm.emberfrost.camera

import kotlin.math.pow

enum class EmberfrostCaptureMode(
    val shortLabel: String,
    val title: String,
    val specId: String
) {
    HDR_M1("HDR", "Semantic Adaptive HDR", "M1"),
    NIGHT_N6("NIGHT", "Gyro-Gated Night Stack", "N6"),
    FOCUS_STACK_N2("FOCUS", "Handheld Focus Stack", "N2"),
    VIRTUAL_ND_N3("V-ND", "Motion-Selective Virtual ND", "N3"),
    VIRTUAL_GND_N1("V-GND", "Horizon-Locked Virtual GND", "N1"),
    PRO_BAYER_P4("PRO", "Pre-Demosaic Bayer Pro", "P4")
}

enum class SelfTimerMode(val seconds: Int, val label: String) {
    OFF(0, "Off"),
    SEC_3(3, "3s"),
    SEC_10(10, "10s")
}

data class BurstFrameDirective(
    val index: Int,
    val evOffset: Double = 0.0,
    val exposureNs: Long,
    val iso: Int,
    val focusDistanceDiopters: Float? = null,
    val lockAeAwb: Boolean = true
)

data class BurstCapturePlan(
    val mode: EmberfrostCaptureMode,
    val directives: List<BurstFrameDirective>,
    val referenceIndex: Int,
    val expectedTotalDurationMs: Long,
    val fallbackReason: String? = null
)

/**
 * Live 256-bin Luma + Highlight/Shadow clipping telemetry snapshot streamed at 30-60 Hz
 * to power the MotionCam-style HUD histogram canvas and clipping LED bar.
 */
data class LiveHistogramSnapshot(
    val bins256: IntArray,
    val maxBinCount: Int,
    val clippedFraction: Double,
    val crushedFraction: Double,
    val meanLuma: Double
) {
    companion object {
        fun fromYPlane(yPlane: ByteArray, stride: Int = 2): LiveHistogramSnapshot {
            val bins = IntArray(256)
            if (yPlane.isEmpty()) return LiveHistogramSnapshot(bins, 1, 0.0, 0.0, 0.0)
            val step = stride.coerceAtLeast(1)
            var count = 0
            var sum = 0L
            var clip = 0
            var crush = 0
            var i = 0
            while (i < yPlane.size) {
                val y = yPlane[i].toInt() and 0xFF
                bins[y]++
                sum += y
                if (y >= 245) clip++
                if (y <= 12) crush++
                count++
                i += step
            }
            var maxBin = 1
            for (b in bins) if (b > maxBin) maxBin = b
            val inv = 1.0 / count.coerceAtLeast(1).toDouble()
            return LiveHistogramSnapshot(bins, maxBin, clip * inv, crush * inv, sum * inv)
        }
    }
}

/**
 * Plans exact per-frame Camera2 burst directives for all 6 EmberFrost capture modes
 * (M1 HDR, N1 Virtual GND, N2 Focus Stack, N3 Virtual ND, N6 Night Stack, P4 Bayer Pro)
 * while respecting hardware limits and spec timing budgets (e.g., N2 sweep < 400 ms).
 */
object CaptureModeOrchestrator {

    private const val MAX_FOCUS_SWEEP_MS = 400L

    fun planBurst(
        mode: EmberfrostCaptureMode,
        baseExposureNs: Long,
        baseIso: Int,
        minExposureNs: Long,
        maxExposureNs: Long,
        minIso: Int,
        maxIso: Int,
        bracketRecipe: BracketRecipe?,
        supportsManualFocus: Boolean,
        minFocusDistanceDiopters: Float,
        nearDiopters: Float = 2.5f,
        farDiopters: Float = 0.0f,
        nightFrameCount: Int = 8,
        ndFrameCount: Int = 16,
        focusStackCount: Int = 4
    ): BurstCapturePlan {
        val safeBaseExp = baseExposureNs.coerceIn(minExposureNs, maxExposureNs)
        val safeBaseIso = baseIso.coerceIn(minIso, maxIso)

        return when (mode) {
            EmberfrostCaptureMode.HDR_M1 -> {
                val evs = buildList {
                    val shortEv = bracketRecipe?.evShort ?: -2.0
                    if (shortEv < -0.25) add(shortEv)
                    add(0.0)
                    val longEv = bracketRecipe?.evLong ?: 1.0
                    if (longEv > 0.25) add(longEv)
                }
                val dirs = evs.mapIndexed { idx, ev ->
                    val scaled = scaleExposureKeepingIsoFirst(
                        safeBaseExp, safeBaseIso, ev, minExposureNs, maxExposureNs, minIso, maxIso
                    )
                    BurstFrameDirective(idx, ev, scaled.first, scaled.second, lockAeAwb = false)
                }
                val refIdx = dirs.indexOfFirst { it.evOffset == 0.0 }.coerceAtLeast(0)
                BurstCapturePlan(mode, dirs, refIdx, dirs.sumOf { it.exposureNs } / 1_000_000L)
            }

            EmberfrostCaptureMode.VIRTUAL_GND_N1 -> {
                val shortEv = (bracketRecipe?.evShort ?: -2.5).coerceAtMost(-1.0)
                val shortPair = scaleExposureKeepingIsoFirst(
                    safeBaseExp, safeBaseIso, shortEv, minExposureNs, maxExposureNs, minIso, maxIso
                )
                val dirs = listOf(
                    BurstFrameDirective(0, shortEv, shortPair.first, shortPair.second, lockAeAwb = false),
                    BurstFrameDirective(1, 0.0, safeBaseExp, safeBaseIso, lockAeAwb = false)
                )
                BurstCapturePlan(mode, dirs, referenceIndex = 1, dirs.sumOf { it.exposureNs } / 1_000_000L)
            }

            EmberfrostCaptureMode.FOCUS_STACK_N2 -> {
                if (!supportsManualFocus || minFocusDistanceDiopters <= 0.0f) {
                    val fallback = listOf(BurstFrameDirective(0, 0.0, safeBaseExp, safeBaseIso, lockAeAwb = true))
                    return BurstCapturePlan(
                        mode, fallback, 0, safeBaseExp / 1_000_000L,
                        fallbackReason = "Single focus capture fallback: manual focus unsupported on this lens"
                    )
                }
                val k = focusStackCount.coerceIn(3, 5)
                val clampedNear = nearDiopters.coerceIn(0.0f, minFocusDistanceDiopters)
                val clampedFar = farDiopters.coerceIn(0.0f, clampedNear)
                // Enforce total sweep exposure time < 400 ms per Spec N2
                val maxPerFrameExp = ((MAX_FOCUS_SWEEP_MS * 1_000_000L) / k).coerceIn(minExposureNs, maxExposureNs)
                val perFrameExp = minOf(safeBaseExp, maxPerFrameExp)
                val dirs = (0 until k).map { idx ->
                    val frac = idx.toFloat() / (k - 1).toFloat()
                    val d = clampedNear + frac * (clampedFar - clampedNear)
                    BurstFrameDirective(idx, 0.0, perFrameExp, safeBaseIso, focusDistanceDiopters = d, lockAeAwb = true)
                }
                BurstCapturePlan(mode, dirs, referenceIndex = k / 2, dirs.sumOf { it.exposureNs } / 1_000_000L)
            }

            EmberfrostCaptureMode.VIRTUAL_ND_N3 -> {
                val k = ndFrameCount.coerceIn(6, 24)
                val dirs = (0 until k).map { idx ->
                    BurstFrameDirective(idx, 0.0, safeBaseExp, safeBaseIso, lockAeAwb = true)
                }
                BurstCapturePlan(mode, dirs, referenceIndex = 0, dirs.sumOf { it.exposureNs } / 1_000_000L)
            }

            EmberfrostCaptureMode.NIGHT_STACK_N6 -> {
                val k = nightFrameCount.coerceIn(4, 12)
                val dirs = (0 until k).map { idx ->
                    BurstFrameDirective(idx, 0.0, safeBaseExp, safeBaseIso, lockAeAwb = true)
                }
                BurstCapturePlan(mode, dirs, referenceIndex = 0, dirs.sumOf { it.exposureNs } / 1_000_000L)
            }

            EmberfrostCaptureMode.PRO_BAYER_P4 -> {
                val k = 6
                val dirs = (0 until k).map { idx ->
                    BurstFrameDirective(idx, 0.0, safeBaseExp, safeBaseIso, lockAeAwb = true)
                }
                BurstCapturePlan(mode, dirs, referenceIndex = 0, dirs.sumOf { it.exposureNs } / 1_000_000L)
            }
        }
    }

    private fun scaleExposureKeepingIsoFirst(
        baseExpNs: Long,
        baseIso: Int,
        evOffset: Double,
        minExpNs: Long,
        maxExpNs: Long,
        minIso: Int,
        maxIso: Int
    ): Pair<Long, Int> {
        val factor = 2.0.pow(evOffset)
        val idealExp = baseExpNs.toDouble() * factor
        val clampedExp = idealExp.toLong().coerceIn(minExpNs, maxExpNs)
        val achievedFactor = clampedExp.toDouble() / baseExpNs.coerceAtLeast(1L).toDouble()
        val remainingFactor = if (achievedFactor > 1e-6) factor / achievedFactor else 1.0
        val adjustedIso = (baseIso.toDouble() * remainingFactor).toInt().coerceIn(minIso, maxIso)
        return Pair(clampedExp, adjustedIso)
    }
}
