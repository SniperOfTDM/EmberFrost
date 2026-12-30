package com.sniperoftdm.emberfrost.gl

enum class FocusPeakingColor(
    val shaderId: Int,
    val label: String,
    val r: Float,
    val g: Float,
    val b: Float,
    val argbHex: Long
) {
    EMBER(0, "Ember", 0.96f, 0.45f, 0.14f, 0xFFF97316),
    CYAN(1, "Cyan", 0.22f, 0.74f, 0.97f, 0xFF38BDF8),
    EMERALD(2, "Green", 0.13f, 0.77f, 0.37f, 0xFF22C55E),
    WHITE(3, "White", 0.98f, 0.98f, 0.98f, 0xFFFAFAFA),
    BLACK(4, "Black", 0.05f, 0.06f, 0.09f, 0xFF0F172A)
}

enum class FocusPeakingTriggerMode(val label: String) {
    ALWAYS("Always On"),
    WHILE_ADJUSTING_MF("While Dragging MF")
}

/**
 * Exposure Peaking (distinct from Zebra): paints highlight clipping (and optional crushed shadows)
 * in a chosen solid accent color with a histogram clip-alarm threshold.
 */
data class ExposurePeakingConfig(
    val enabled: Boolean = false,
    val thresholdIre: Float = 0.96f,
    val highlightColorHex: Long = 0xFFEF4444,
    val shadowCrushEnabled: Boolean = false,
    val shadowThresholdIre: Float = 0.02f,
    val clipAlarmEnabled: Boolean = true
) {
    val highlightR: Float get() = ((highlightColorHex shr 16) and 0xFF) / 255f
    val highlightG: Float get() = ((highlightColorHex shr 8) and 0xFF) / 255f
    val highlightB: Float get() = (highlightColorHex and 0xFF) / 255f
}

/**
 * 11-zone Cinema False Color IRE exposure scale matching preview_lut.frag 1:1.
 */
enum class FalseColorIreZone(
    val ireLabel: String,
    val meaning: String,
    val minIre: Float,
    val maxIre: Float,
    val argbHex: Long
) {
    CLIPPED_RED("97–100%", "Clipped", 0.97f, 1.01f, 0xFFEF4444),
    NEAR_CLIP_ORANGE("92–97%", "Near Clip", 0.92f, 0.97f, 0xFFF97316),
    HIGH_WARN_YELLOW("84–92%", "Highlight", 0.84f, 0.92f, 0xFFFACC15),
    BRIGHT_MID_LIGHT("70–84%", "Bright Mid", 0.70f, 0.84f, 0xFFCBD5E1),
    SKIN_PINK("56–70%", "Lit Skin", 0.56f, 0.70f, 0xFFF472B6),
    UPPER_MID_GRAY("48–56%", "Midtone", 0.48f, 0.56f, 0xFF94A3B8),
    MID_GRAY_GREEN("42–48%", "18% Gray", 0.42f, 0.48f, 0xFF22C55E),
    LOWER_MID_SLATE("25–42%", "Low Mid", 0.25f, 0.42f, 0xFF64748B),
    SHADOW_CYAN("10–25%", "Shadow", 0.10f, 0.25f, 0xFF06B6D4),
    DEEP_SHADOW_BLUE("2–10%", "Deep Shadow", 0.02f, 0.10f, 0xFF2563EB),
    CRUSHED_VIOLET("0–2%", "Crushed", 0.00f, 0.02f, 0xFF5B21B6);

    companion object {
        fun classifyLuma01(luma01: Float): FalseColorIreZone {
            val y = luma01.coerceIn(0f, 1f)
            return when {
                y >= 0.97f -> CLIPPED_RED
                y >= 0.92f -> NEAR_CLIP_ORANGE
                y >= 0.84f -> HIGH_WARN_YELLOW
                y >= 0.70f -> BRIGHT_MID_LIGHT
                y >= 0.56f -> SKIN_PINK
                y >= 0.48f -> UPPER_MID_GRAY
                y >= 0.42f -> MID_GRAY_GREEN
                y >= 0.25f -> LOWER_MID_SLATE
                y >= 0.10f -> SHADOW_CYAN
                y >= 0.02f -> DEEP_SHADOW_BLUE
                else -> CRUSHED_VIOLET
            }
        }
    }
}

/**
 * Editable False-Color IRE zone entry (top-to-bottom from Clipped to Crushed).
 */
data class EditableFalseColorZone(
    val label: String,
    val minIre: Float,
    val argbHex: Long
) {
    val r: Float get() = ((argbHex shr 16) and 0xFF) / 255f
    val g: Float get() = ((argbHex shr 8) and 0xFF) / 255f
    val b: Float get() = (argbHex and 0xFF) / 255f
}

/**
 * User-editable 11-zone False-Color IRE Palette with built-in cinema presets.
 * Always stores 11 zones ordered from highest IRE (index 0) down to 0% crushed (index 10).
 */
data class FalseColorPalette(
    val id: String,
    val name: String,
    val zones: List<EditableFalseColorZone>
) {
    init {
        require(zones.size == 11) { "FalseColorPalette requires exactly 11 IRE zones" }
    }

    /** 10 descending thresholds for GLSL uniform `uFcThresholds[10]`. */
    fun toShaderThresholds(): FloatArray = FloatArray(10) { idx -> zones[idx].minIre.coerceIn(0f, 1f) }

    /** 33 floats (11 x RGB) for GLSL uniform `uFcColors[11]`. */
    fun toShaderRgbTriples(): FloatArray {
        val out = FloatArray(33)
        zones.forEachIndexed { idx, z ->
            out[idx * 3 + 0] = z.r
            out[idx * 3 + 1] = z.g
            out[idx * 3 + 2] = z.b
        }
        return out
    }

    fun classifyLuma01(luma01: Float): EditableFalseColorZone {
        val y = luma01.coerceIn(0f, 1f)
        for (i in 0 until 10) {
            if (y >= zones[i].minIre) return zones[i]
        }
        return zones[10]
    }

    companion object {
        val EMBERFROST_STUDIO = FalseColorPalette(
            id = "emberfrost_studio",
            name = "EmberFrost Studio",
            zones = FalseColorIreZone.entries.map {
                EditableFalseColorZone(it.meaning, it.minIre, it.argbHex)
            }
        )

        val ARRI_CLASSIC = FalseColorPalette(
            id = "arri_classic",
            name = "ARRI Classic",
            zones = listOf(
                EditableFalseColorZone("Clip", 0.98f, 0xFFDC2626),
                EditableFalseColorZone("High Warn", 0.94f, 0xFFEA580C),
                EditableFalseColorZone("Bright", 0.85f, 0xFFFDE047),
                EditableFalseColorZone("Light Mid", 0.72f, 0xFFE2E8F0),
                EditableFalseColorZone("Pink Skin", 0.52f, 0xFFF472B6),
                EditableFalseColorZone("Neutral", 0.45f, 0xFF94A3B8),
                EditableFalseColorZone("18% Gray", 0.38f, 0xFF22C55E),
                EditableFalseColorZone("Low Mid", 0.22f, 0xFF475569),
                EditableFalseColorZone("Shadow", 0.08f, 0xFF0284C7),
                EditableFalseColorZone("Deep", 0.025f, 0xFF1D4ED8),
                EditableFalseColorZone("Black", 0.00f, 0xFF6D28D9)
            )
        )

        val SKIN_ZONE_PRO = FalseColorPalette(
            id = "skin_zone_pro",
            name = "Skin-Zone 45–70",
            zones = listOf(
                EditableFalseColorZone("Clipped", 0.96f, 0xFFEF4444),
                EditableFalseColorZone("Hot", 0.88f, 0xFFF59E0B),
                EditableFalseColorZone("High", 0.78f, 0xFFD9F99D),
                EditableFalseColorZone("Fair Skin", 0.65f, 0xFFF9A8D4),
                EditableFalseColorZone("Mid Skin", 0.52f, 0xFFF472B6),
                EditableFalseColorZone("Deep Skin", 0.45f, 0xFF34D399),
                EditableFalseColorZone("18% Ref", 0.40f, 0xFF10B981),
                EditableFalseColorZone("Mid Dark", 0.24f, 0xFF64748B),
                EditableFalseColorZone("Shadow", 0.10f, 0xFF38BDF8),
                EditableFalseColorZone("Near Black", 0.02f, 0xFF2563EB),
                EditableFalseColorZone("Crushed", 0.00f, 0xFF4C1D95)
            )
        )

        val BUILT_IN_PRESETS = listOf(EMBERFROST_STUDIO, ARRI_CLASSIC, SKIN_ZONE_PRO)
    }
}

enum class AspectRatioPreset(val label: String, val ratioWidthOverHeight: Float?) {
    FULL("Sensor", null),
    FOUR_THREE("4:3", 4f / 3f),
    THREE_TWO("3:2", 3f / 2f),
    SIXTEEN_NINE("16:9", 16f / 9f),
    ONE_ONE("1:1", 1f),
    FOUR_FIVE("4:5", 4f / 5f),
    ANAMORPHIC_239("2.39:1", 2.39f)
}

/**
 * Live 60 FPS Cinema Viewfinder exposure & focus monitoring overlay configuration.
 */
data class PreviewMonitorState(
    val lutStrength: Float = 1.0f,
    val focusPeakingEnabled: Boolean = false,
    val focusPeakingTriggerMode: FocusPeakingTriggerMode = FocusPeakingTriggerMode.ALWAYS,
    val isDraggingManualFocus: Boolean = false,
    val focusPeakingThreshold: Float = 0.22f,
    val focusPeakingIntensity: Float = 0.88f,
    val focusPeakingColor: FocusPeakingColor = FocusPeakingColor.EMBER,
    val zebraEnabled: Boolean = false,
    val zebraThresholdIre: Float = 0.95f,
    val exposurePeaking: ExposurePeakingConfig = ExposurePeakingConfig(),
    val falseColorEnabled: Boolean = false,
    val falseColorPalette: FalseColorPalette = FalseColorPalette.EMBERFROST_STUDIO,
    val focusLoupeEnabled: Boolean = false,
    val focusLoupeCenterX: Float = 0.5f,
    val focusLoupeCenterY: Float = 0.5f,
    val focusLoupeZoom: Float = 4.0f,
    val aspectRatioPreset: AspectRatioPreset = AspectRatioPreset.FULL,
    val customAspectRatio: Float? = null,
    val anamorphicDesqueeze: AnamorphicDesqueeze = AnamorphicDesqueeze.OFF,
    val logPreviewProfile: LogPreviewProfile = LogPreviewProfile.REC709_NONE,
    val monitorLutMode: MonitorLutMode = MonitorLutMode.MONITOR_ONLY,
    val clippingMapEnabled: Boolean = false
) {
    /** Resolves whether focus peaking shader overlay should actively draw on the current frame. */
    val effectiveFocusPeakingActive: Boolean
        get() = focusPeakingEnabled && (
            focusPeakingTriggerMode == FocusPeakingTriggerMode.ALWAYS || isDraggingManualFocus
            )
}
