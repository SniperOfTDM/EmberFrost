package com.sniperoftdm.emberfrost.storage.editor

import kotlinx.serialization.Serializable

@Serializable
enum class AdaptiveQuickAction(
    val displayName: String,
    val description: String
) {
    DRAMATIC_SKY("Dramatic Sky", "Selects sky mask, pulls highlights, adds depth and cool contrast."),
    PORTRAIT_POP("Portrait Pop", "Selects subject, lifts face exposure cleanly, darkens background subtly."),
    BRIGHTEN_EYES_TEETH("Brighten Eyes & Teeth", "Targets eye & teeth masks with clean natural brightness and crispness."),
    DREAMY_GLOW("Dreamy Glow", "Adds soft highlight halation, glamour glow, and warm cinema roll-off."),
    CRISP_LANDSCAPE("Crisp Landscape", "Balances sky + ground, applies dehaze, vibrance, and halo-free clarity."),
    CLEAN_REFLECTION("Suppress Glass Glare", "Applies software specular glare suppression and micro-contrast recovery.")
}

data class AssistantEditPlan(
    val summary: String,
    val updatedRecipe: HybridStudioRecipe,
    val addedMasks: List<SuperMaskGroup>,
    val actionsApplied: List<String>
)

/**
 * Generates editable Adaptive AI Presets (mask-bound looks) and compiles natural-language
 * AI Assistant prompts into validated, undoable HybridStudioRecipe + SuperMaskGroup deltas.
 */
object AdaptivePresetAndAssistantEngine {

    fun buildAdaptivePreset(
        action: AdaptiveQuickAction,
        current: HybridStudioRecipe
    ): Pair<HybridStudioRecipe, List<SuperMaskGroup>> = when (action) {
        AdaptiveQuickAction.DRAMATIC_SKY -> {
            val skyMask = SuperMaskGroup(
                name = "Adaptive: Dramatic Sky",
                components = listOf(MaskComponent(type = MaskComponentType.AI_SKY)),
                adjustments = SuperMaskLocalAdjustments(
                    exposureEv = -0.65f,
                    contrast = 0.28f,
                    highlights = -0.45f,
                    dehaze = 0.40f,
                    saturation = 0.18f
                )
            )
            current.copy(clarity = (current.clarity + 0.12f).coerceIn(-1f, 1f)) to listOf(skyMask)
        }

        AdaptiveQuickAction.PORTRAIT_POP -> {
            val subject = SuperMaskGroup(
                name = "Adaptive: Subject Pop",
                components = listOf(MaskComponent(type = MaskComponentType.AI_SUBJECT)),
                adjustments = SuperMaskLocalAdjustments(
                    exposureEv = 0.25f,
                    shadows = 0.22f,
                    clarity = 0.10f
                )
            )
            val bg = SuperMaskGroup(
                name = "Adaptive: Soft Background",
                components = listOf(MaskComponent(type = MaskComponentType.AI_BACKGROUND)),
                adjustments = SuperMaskLocalAdjustments(
                    exposureEv = -0.35f,
                    saturation = -0.15f
                )
            )
            current to listOf(subject, bg)
        }

        AdaptiveQuickAction.BRIGHTEN_EYES_TEETH -> {
            val eyesTeeth = SuperMaskGroup(
                name = "Adaptive: Eyes & Teeth",
                components = listOf(
                    MaskComponent(type = MaskComponentType.AI_PEOPLE_EYES, op = MaskBooleanOp.ADD),
                    MaskComponent(type = MaskComponentType.AI_PEOPLE_TEETH, op = MaskBooleanOp.ADD)
                ),
                adjustments = SuperMaskLocalAdjustments(
                    exposureEv = 0.30f,
                    whites = 0.25f,
                    tempShift = -0.15f,
                    sharpness = 0.25f
                )
            )
            current to listOf(eyesTeeth)
        }

        AdaptiveQuickAction.DREAMY_GLOW -> {
            current.copy(
                base = current.base.copy(
                    halationEnabled = true,
                    halationStrength = 0.45f,
                    highlightsTrim = -0.15f
                ),
                creative = current.creative.copy(glamourGlow = 0.42f),
                postCropVignette = current.postCropVignette.copy(amount = -0.18f)
            ) to emptyList()
        }

        AdaptiveQuickAction.CRISP_LANDSCAPE -> {
            val sky = SuperMaskGroup(
                name = "Adaptive: Landscape Sky",
                components = listOf(MaskComponent(type = MaskComponentType.AI_SKY)),
                adjustments = SuperMaskLocalAdjustments(exposureEv = -0.45f, dehaze = 0.30f)
            )
            current.copy(
                base = current.base.copy(highlightsTrim = -0.25f, shadowsLift = 0.22f, dehazeBeta = 0.22f),
                vibrance = (current.vibrance + 0.22f).coerceIn(-1f, 1f),
                clarity = (current.clarity + 0.20f).coerceIn(-1f, 1f)
            ) to listOf(sky)
        }

        AdaptiveQuickAction.CLEAN_REFLECTION -> {
            current.copy(
                base = current.base.copy(softwareGlareSuppression = 0.65f),
                clarity = (current.clarity + 0.14f).coerceIn(-1f, 1f)
            ) to emptyList()
        }
    }

    /**
     * Compiles natural-language requests (or Gemma 4 E2B assistant output) into validated
     * HybridStudioRecipe + SuperMaskGroup deltas. Never emits unbounded or destructive parameters.
     */
    fun compileNaturalLanguageEdit(
        prompt: String,
        current: HybridStudioRecipe
    ): AssistantEditPlan {
        val p = prompt.lowercase()
        var next = current
        val masks = mutableListOf<SuperMaskGroup>()
        val actions = mutableListOf<String>()

        if (p.contains("warm") || p.contains("golden") || p.contains("sunset")) {
            next = next.copy(
                base = next.base.copy(
                    whiteBalanceKelvin = (next.base.whiteBalanceKelvin + 750).coerceIn(2500, 9500)
                )
            )
            actions += "Warmed White Balance (+750 K)"
        }
        if (p.contains("cool") || p.contains("blue") || p.contains("frost") || p.contains("cold")) {
            next = next.copy(
                base = next.base.copy(
                    whiteBalanceKelvin = (next.base.whiteBalanceKelvin - 800).coerceIn(2500, 9500)
                )
            )
            actions += "Cooled White Balance (-800 K)"
        }
        if (p.contains("lift shadow") || p.contains("brighten shadow") || p.contains("shadows")) {
            next = next.copy(base = next.base.copy(shadowsLift = (next.base.shadowsLift + 0.35f).coerceIn(-1f, 1f)))
            actions += "Lifted Shadows (+0.35)"
        }
        if (p.contains("bright") || p.contains("exposure")) {
            next = next.copy(base = next.base.copy(exposureEv = (next.base.exposureEv + 0.45f).coerceIn(-4f, 4f)))
            actions += "Boosted Exposure (+0.45 EV)"
        }
        if (p.contains("dark") && !p.contains("sky")) {
            next = next.copy(base = next.base.copy(exposureEv = (next.base.exposureEv - 0.35f).coerceIn(-4f, 4f)))
            actions += "Lowered Exposure (-0.35 EV)"
        }
        if (p.contains("sky") || p.contains("cloud")) {
            val (r, m) = buildAdaptivePreset(AdaptiveQuickAction.DRAMATIC_SKY, next)
            next = r
            masks += m
            actions += "Added Dramatic Sky AI Mask"
        }
        if (p.contains("portrait") || p.contains("subject") || p.contains("person")) {
            val (r, m) = buildAdaptivePreset(AdaptiveQuickAction.PORTRAIT_POP, next)
            next = r
            masks += m
            actions += "Added Subject Pop AI Mask"
        }
        if (p.contains("grain") || p.contains("film") || p.contains("analog")) {
            next = next.copy(grain = next.grain.copy(amount = (next.grain.amount + 0.28f).coerceIn(0f, 1f)))
            actions += "Added Film Grain (+28%)"
        }
        if (p.contains("b&w") || p.contains("black and white") || p.contains("monochrome") || p.contains("noir")) {
            next = next.copy(bwMix = next.bwMix.copy(enabled = true))
            actions += "Enabled 8-Band Monochrome Mix"
        }
        if (p.contains("dehaze") || p.contains("haze") || p.contains("crisp") || p.contains("clarity")) {
            next = next.copy(
                base = next.base.copy(dehazeBeta = (next.base.dehazeBeta + 0.30f).coerceIn(0f, 2f)),
                clarity = (next.clarity + 0.22f).coerceIn(-1f, 1f)
            )
            actions += "Applied Dehaze & Clarity"
        }
        if (p.contains("glow") || p.contains("dreamy") || p.contains("halation")) {
            val (r, _) = buildAdaptivePreset(AdaptiveQuickAction.DREAMY_GLOW, next)
            next = r
            actions += "Applied Dreamy Glow & Halation"
        }
        if (p.contains("vignette")) {
            next = next.copy(postCropVignette = next.postCropVignette.copy(amount = -0.32f))
            actions += "Added Post-Crop Vignette"
        }
        if (p.contains("glare") || p.contains("reflection")) {
            val (r, _) = buildAdaptivePreset(AdaptiveQuickAction.CLEAN_REFLECTION, next)
            next = r
            actions += "Suppressed Specular Glare"
        }

        if (actions.isEmpty()) {
            next = next.copy(
                base = next.base.copy(agxContrast = 1.08f, highlightsTrim = -0.15f, shadowsLift = 0.15f),
                vibrance = 0.15f
            )
            actions += "Applied Balanced Studio Polish"
        }

        return AssistantEditPlan(
            summary = actions.joinToString(" · "),
            updatedRecipe = next,
            addedMasks = masks,
            actionsApplied = actions
        )
    }
}
