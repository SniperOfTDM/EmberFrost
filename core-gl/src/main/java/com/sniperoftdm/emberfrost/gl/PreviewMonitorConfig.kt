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
    EMERALD(2, "Green", 0.13f, 0.77f, 0.37f, 0xFF22C55E)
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
 * Live 60 FPS Cinema Viewfinder exposure & focus monitoring overlay configuration.
 */
data class PreviewMonitorState(
    val lutStrength: Float = 1.0f,
    val focusPeakingEnabled: Boolean = false,
    val focusPeakingThreshold: Float = 0.22f,
    val focusPeakingColor: FocusPeakingColor = FocusPeakingColor.EMBER,
    val zebraEnabled: Boolean = false,
    val zebraThresholdIre: Float = 0.95f,
    val falseColorEnabled: Boolean = false,
    val focusLoupeEnabled: Boolean = false,
    val focusLoupeCenterX: Float = 0.5f,
    val focusLoupeCenterY: Float = 0.5f,
    val focusLoupeZoom: Float = 4.0f
)
