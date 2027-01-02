package com.sniperoftdm.emberfrost.ml.enhance

import com.sniperoftdm.emberfrost.ml.runtime.StageExecutionProvenance
import com.sniperoftdm.emberfrost.ml.runtime.TiledMlExecutor
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

@Serializable
enum class AiEnhanceProfile(
    val displayName: String,
    val description: String
) {
    AUTO_STUDIO("Auto Studio", "Balanced tone, highlight roll-off, denoise, and subtle detail."),
    NATURAL_CLEAN("Natural Clean", "Gentle noise clean-up and clarity preserving true camera color."),
    NIGHT_RESCUE("Night Rescue", "Strong shadow lift and chroma/luma denoise for low-light captures."),
    PORTRAIT_SAFE("Portrait Safe", "Maximum skin-pore preservation with soft micro-contrast."),
    CRISP_DETAIL("Crisp Detail", "Targeted local micro-detail and haze clarity for landscapes."),
    CUSTOM("Custom", "User-tuned Lightroom-style AI Enhance slider mix.")
}

/**
 * Customizable Lightroom-style AI Enhance configuration (renamed from "Polish" for clean i18n).
 */
@Serializable
data class AiEnhanceConfig(
    val profile: AiEnhanceProfile = AiEnhanceProfile.AUTO_STUDIO,
    val masterIntensity: Float = 0.75f,       // 0.0..1.0
    val aiDenoiseWeight: Float = 0.45f,       // 0.0..1.0
    val lowLightRecovery: Float = 0.35f,      // 0.0..1.0
    val microDetailBoost: Float = 0.30f,      // 0.0..1.0
    val skinTextureProtection: Float = 0.90f, // 0.5..1.0 (never plastic)
    val toneAndSkyBalance: Float = 0.35f      // 0.0..1.0
) {
    fun sanitized(): AiEnhanceConfig = copy(
        masterIntensity = masterIntensity.coerceIn(0f, 1f),
        aiDenoiseWeight = aiDenoiseWeight.coerceIn(0f, 1f),
        lowLightRecovery = lowLightRecovery.coerceIn(0f, 1f),
        microDetailBoost = microDetailBoost.coerceIn(0f, 1f),
        skinTextureProtection = skinTextureProtection.coerceIn(0.5f, 1f),
        toneAndSkyBalance = toneAndSkyBalance.coerceIn(0f, 1f)
    )

    companion object {
        fun forProfile(profile: AiEnhanceProfile): AiEnhanceConfig = when (profile) {
            AiEnhanceProfile.AUTO_STUDIO -> AiEnhanceConfig(
                profile = profile,
                masterIntensity = 0.75f,
                aiDenoiseWeight = 0.45f,
                lowLightRecovery = 0.35f,
                microDetailBoost = 0.30f,
                skinTextureProtection = 0.90f,
                toneAndSkyBalance = 0.40f
            )
            AiEnhanceProfile.NATURAL_CLEAN -> AiEnhanceConfig(
                profile = profile,
                masterIntensity = 0.55f,
                aiDenoiseWeight = 0.50f,
                lowLightRecovery = 0.15f,
                microDetailBoost = 0.20f,
                skinTextureProtection = 0.95f,
                toneAndSkyBalance = 0.20f
            )
            AiEnhanceProfile.NIGHT_RESCUE -> AiEnhanceConfig(
                profile = profile,
                masterIntensity = 0.85f,
                aiDenoiseWeight = 0.85f,
                lowLightRecovery = 0.75f,
                microDetailBoost = 0.25f,
                skinTextureProtection = 0.88f,
                toneAndSkyBalance = 0.35f
            )
            AiEnhanceProfile.PORTRAIT_SAFE -> AiEnhanceConfig(
                profile = profile,
                masterIntensity = 0.65f,
                aiDenoiseWeight = 0.40f,
                lowLightRecovery = 0.25f,
                microDetailBoost = 0.15f,
                skinTextureProtection = 0.98f,
                toneAndSkyBalance = 0.25f
            )
            AiEnhanceProfile.CRISP_DETAIL -> AiEnhanceConfig(
                profile = profile,
                masterIntensity = 0.80f,
                aiDenoiseWeight = 0.30f,
                lowLightRecovery = 0.25f,
                microDetailBoost = 0.65f,
                skinTextureProtection = 0.85f,
                toneAndSkyBalance = 0.55f
            )
            AiEnhanceProfile.CUSTOM -> AiEnhanceConfig(profile = AiEnhanceProfile.CUSTOM)
        }
    }
}

data class AiEnhanceResult(
    val outputRgb: FloatArray,
    val provenance: List<StageExecutionProvenance>,
    val effectiveTileSize: Int,
    val tilesProcessed: Int
) {
    val anyLocalAiModelUsed: Boolean get() = provenance.any { it.usedLocalAi }
}

/**
 * End-to-end customizable AI Enhance pipeline.
 *
 * Chains tiled local AI denoise / detail callbacks (when models are installed & enabled)
 * with skin-preserving analytical bilateral denoise, shadow recovery, micro-detail unsharp
 * mask, and perceptual tone balancing, reporting exact per-stage provenance.
 */
object AiEnhancePipeline {

    fun processRgbFloat(
        rgbInput: FloatArray,
        width: Int,
        height: Int,
        config: AiEnhanceConfig,
        tileSizePx: Int = 256,
        localDenoiseTileHook: ((tileRgb: FloatArray, w: Int, h: Int) -> Pair<FloatArray, String>)? = null,
        onProgress: ((Float) -> Unit)? = null
    ): AiEnhanceResult {
        val cfg = config.sanitized()
        if (cfg.masterIntensity <= 1e-4f) {
            return AiEnhanceResult(
                outputRgb = rgbInput.copyOf(),
                provenance = listOf(StageExecutionProvenance("ai_enhance", usedLocalAi = false, fallbackReason = "Intensity 0%")),
                effectiveTileSize = tileSizePx,
                tilesProcessed = 0
            )
        }

        val provenance = mutableListOf<StageExecutionProvenance>()
        var usedDenoiseModelId: String? = null

        val (processed, stats) = TiledMlExecutor.processRgbFloatTiled(
            rgbInput = rgbInput,
            width = width,
            height = height,
            initialTileSize = tileSizePx,
            overlap = 24,
            onTileProgress = { done, total -> onProgress?.invoke(done.toFloat() / total.coerceAtLeast(1)) }
        ) { tile, tw, th ->
            var working = tile

            // Stage 1: Denoise (Local AI hook or edge-preserving analytical bilateral pass)
            if (cfg.aiDenoiseWeight > 0.01f) {
                val denoised = if (localDenoiseTileHook != null) {
                    val (aiOut, modelId) = localDenoiseTileHook(working, tw, th)
                    usedDenoiseModelId = modelId
                    aiOut
                } else {
                    analyticalEdgePreservingDenoise(working, tw, th, cfg.aiDenoiseWeight)
                }
                working = blendWithSkinProtection(
                    original = working,
                    enhanced = denoised,
                    amount = cfg.aiDenoiseWeight * 0.75f,
                    skinProtect = cfg.skinTextureProtection
                )
            }

            // Stage 2: Low-Light Shadow Recovery & Perceptual Tone/Sky Balance
            if (cfg.lowLightRecovery > 0.01f || cfg.toneAndSkyBalance > 0.01f) {
                working = applyShadowAndToneBalance(
                    rgb = working,
                    lowLight = cfg.lowLightRecovery,
                    toneBalance = cfg.toneAndSkyBalance
                )
            }

            // Stage 3: Skin-Safe Micro-Detail Enhancement (halo-clamped unsharp mask)
            if (cfg.microDetailBoost > 0.01f) {
                working = applyHaloClampedMicroDetail(
                    rgb = working,
                    width = tw,
                    height = th,
                    strength = cfg.microDetailBoost,
                    skinProtect = cfg.skinTextureProtection
                )
            }

            // Master Intensity blend against original tile
            val out = FloatArray(working.size)
            val m = cfg.masterIntensity
            val invM = 1.0f - m
            for (i in out.indices) {
                out[i] = (tile[i] * invM + working[i] * m).coerceIn(0f, 1f)
            }
            out
        }

        if (cfg.aiDenoiseWeight > 0.01f) {
            provenance += StageExecutionProvenance(
                stageName = "denoise",
                usedLocalAi = usedDenoiseModelId != null,
                modelId = usedDenoiseModelId,
                fallbackReason = if (usedDenoiseModelId == null) "Analytical edge-preserving denoise" else null
            )
        }
        provenance += StageExecutionProvenance(
            stageName = "tone_and_micro_detail",
            usedLocalAi = false,
            fallbackReason = "Analytical shadow recovery & skin-safe micro-detail"
        )

        return AiEnhanceResult(
            outputRgb = processed,
            provenance = provenance,
            effectiveTileSize = stats.effectiveTileSize,
            tilesProcessed = stats.tilesProcessed
        )
    }

    private fun analyticalEdgePreservingDenoise(
        rgb: FloatArray,
        w: Int,
        h: Int,
        strength: Float
    ): FloatArray {
        val out = FloatArray(rgb.size)
        val sigmaR = 0.04f + strength * 0.08f
        val invTwoSigmaR2 = 1.0f / (2.0f * sigmaR * sigmaR)

        for (y in 0 until h) {
            for (x in 0 until w) {
                val cOff = (y * w + x) * 3
                val cr = rgb[cOff]
                val cg = rgb[cOff + 1]
                val cb = rgb[cOff + 2]
                var sr = 0f
                var sg = 0f
                var sb = 0f
                var sw = 0f
                for (dy in -1..1) {
                    val ny = (y + dy).coerceIn(0, h - 1)
                    for (dx in -1..1) {
                        val nx = (x + dx).coerceIn(0, w - 1)
                        val nOff = (ny * w + nx) * 3
                        val nr = rgb[nOff]
                        val ng = rgb[nOff + 1]
                        val nb = rgb[nOff + 2]
                        val dr = nr - cr
                        val dg = ng - cg
                        val db = nb - cb
                        val dist2 = dr * dr + dg * dg + db * db
                        val spatial = if (dx == 0 && dy == 0) 1.0f else if (dx == 0 || dy == 0) 0.7f else 0.5f
                        val weight = spatial * exp(-dist2 * invTwoSigmaR2)
                        sr += nr * weight
                        sg += ng * weight
                        sb += nb * weight
                        sw += weight
                    }
                }
                val invW = if (sw > 1e-6f) 1.0f / sw else 1.0f
                out[cOff] = sr * invW
                out[cOff + 1] = sg * invW
                out[cOff + 2] = sb * invW
            }
        }
        return out
    }

    private fun applyShadowAndToneBalance(
        rgb: FloatArray,
        lowLight: Float,
        toneBalance: Float
    ): FloatArray {
        val out = FloatArray(rgb.size)
        val gammaLift = 1.0f - lowLight * 0.42f
        val contrastK = 1.0f + toneBalance * 0.16f
        val shadowLiftFloor = lowLight * 0.04f

        for (i in rgb.indices step 3) {
            val r = rgb[i].coerceIn(0f, 1f)
            val g = rgb[i + 1].coerceIn(0f, 1f)
            val b = rgb[i + 2].coerceIn(0f, 1f)
            val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
            val liftedLuma = (luma.coerceAtLeast(1e-5f).pow(gammaLift) + shadowLiftFloor).coerceAtMost(1f)
            val shadowMask = (1.0f - luma).pow(1.8f)
            val targetLuma = luma + (liftedLuma - luma) * shadowMask
            val gain = if (luma > 1e-4f) (targetLuma / luma).coerceIn(0.85f, 2.2f) else 1.0f

            fun toneCurve(v: Float): Float {
                val lifted = (v * gain).coerceIn(0f, 1f)
                val centered = (lifted - 0.5f) * contrastK + 0.5f
                return if (centered > 0.85f) {
                    0.85f + 0.15f * ((centered - 0.85f) / (0.15f + (centered - 0.85f)))
                } else {
                    centered.coerceIn(0f, 1f)
                }
            }

            out[i] = toneCurve(r)
            out[i + 1] = toneCurve(g)
            out[i + 2] = toneCurve(b)
        }
        return out
    }

    private fun applyHaloClampedMicroDetail(
        rgb: FloatArray,
        width: Int,
        height: Int,
        strength: Float,
        skinProtect: Float
    ): FloatArray {
        val out = FloatArray(rgb.size)
        val amount = strength * 0.45f
        val haloClamp = 0.08f
        for (y in 0 until height) {
            for (x in 0 until width) {
                val off = (y * width + x) * 3
                val r = rgb[off]
                val g = rgb[off + 1]
                val b = rgb[off + 2]
                val skinWeight = estimateSkinToneProbability(r, g, b)
                val effectiveAmt = amount * (1.0f - skinWeight * skinProtect * 0.7f)

                var br = 0f
                var bg = 0f
                var bb = 0f
                for (dy in -1..1) {
                    val ny = (y + dy).coerceIn(0, height - 1)
                    for (dx in -1..1) {
                        val nx = (x + dx).coerceIn(0, width - 1)
                        val nOff = (ny * width + nx) * 3
                        br += rgb[nOff]
                        bg += rgb[nOff + 1]
                        bb += rgb[nOff + 2]
                    }
                }
                br /= 9f
                bg /= 9f
                bb /= 9f
                val dr = ((r - br) * effectiveAmt).coerceIn(-haloClamp, haloClamp)
                val dg = ((g - bg) * effectiveAmt).coerceIn(-haloClamp, haloClamp)
                val db = ((b - bb) * effectiveAmt).coerceIn(-haloClamp, haloClamp)
                out[off] = (r + dr).coerceIn(0f, 1f)
                out[off + 1] = (g + dg).coerceIn(0f, 1f)
                out[off + 2] = (b + db).coerceIn(0f, 1f)
            }
        }
        return out
    }

    private fun blendWithSkinProtection(
        original: FloatArray,
        enhanced: FloatArray,
        amount: Float,
        skinProtect: Float
    ): FloatArray {
        val out = FloatArray(original.size)
        for (i in original.indices step 3) {
            val skin = estimateSkinToneProbability(original[i], original[i + 1], original[i + 2])
            val effective = amount * (1.0f - skin * skinProtect * 0.65f)
            val inv = 1.0f - effective
            out[i] = original[i] * inv + enhanced[i] * effective
            out[i + 1] = original[i + 1] * inv + enhanced[i + 1] * effective
            out[i + 2] = original[i + 2] * inv + enhanced[i + 2] * effective
        }
        return out
    }

    private fun estimateSkinToneProbability(r: Float, g: Float, b: Float): Float {
        if (r <= g || g <= b) return 0f
        val rg = r - g
        val rb = r - b
        if (rg < 0.03f || rb < 0.06f) return 0f
        val sat = (max(r, max(g, b)) - min(r, min(g, b)))
        if (sat < 0.08f || sat > 0.72f) return 0f
        val hueScore = 1.0f - abs((rg / rb.coerceAtLeast(1e-4f)) - 0.52f) * 2.2f
        return hueScore.coerceIn(0f, 1f)
    }
}
