package com.sniperoftdm.emberfrost.gl

enum class AnamorphicDesqueeze(val factor: Float, val label: String) {
    OFF(1.0f, "1.0×"),
    DESQUEEZE_133(1.33f, "1.33×"),
    DESQUEEZE_150(1.50f, "1.5×"),
    DESQUEEZE_180(1.80f, "1.8×"),
    DESQUEEZE_200(2.00f, "2.0×")
}

enum class LogPreviewProfile(val shaderId: Int, val label: String, val badgeText: String?) {
    REC709_NONE(0, "Rec.709", null),
    HLG10_TO_SDR(1, "HLG10 → SDR", "HDR Active · SDR Preview"),
    SLOG3_TO_709(2, "S-Log3 LUT", "S-Log3 Preview"),
    VLOG_TO_709(3, "V-Log LUT", "V-Log Preview")
}

enum class MonitorLutMode(val label: String) {
    MONITOR_ONLY("Monitor Only"),
    BAKE_INTO_CLIP("Bake LUT")
}

/**
 * Normalized `[0..1]` post-desqueeze viewport rectangle for Cinema Frame Guides.
 */
data class PostDesqueezeGuideRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val preDesqueezeSensorCropRatio: Float,
    val postDesqueezeDisplayAspect: Float
) {
    val width: Float get() = (right - left).coerceIn(0f, 1f)
    val height: Float get() = (bottom - top).coerceIn(0f, 1f)
}

/**
 * Anamorphic Desqueeze & Pre-Desqueeze Frame Guide Geometry Solver.
 *
 * Ensures that when a user combines an anamorphic desqueeze factor (e.g. `2.0x`) with a cinema
 * frame guide (e.g. `2.39:1` scope), the guide crop is computed in **pre-desqueeze sensor coordinates**
 * (`targetGuideAspect / desqueezeFactor`) and accurately projected into **post-desqueeze display
 * coordinates** inside the viewfinder!
 */
object VideoMonitoringMath {

    fun computePostDesqueezeGuideRect(
        sensorAspectWidthOverHeight: Float,
        desqueezeFactor: Float,
        targetGuideAspectWidthOverHeight: Float
    ): PostDesqueezeGuideRect {
        val safeSensor = sensorAspectWidthOverHeight.coerceIn(0.5f, 4.0f)
        val safeDesqueeze = desqueezeFactor.coerceIn(1.0f, 2.5f)
        val safeTarget = targetGuideAspectWidthOverHeight.coerceIn(0.5f, 4.0f)

        // Effective displayed aspect of the full sensor after horizontal anamorphic desqueeze
        val displayedFullAspect = safeSensor * safeDesqueeze
        // Required pre-desqueeze aspect on the squeezed sensor to achieve targetGuideAspect after desqueeze
        val preDesqueezeCropAspect = safeTarget / safeDesqueeze

        val normW: Float
        val normH: Float
        if (displayedFullAspect >= safeTarget) {
            // Pillarbox horizontally inside the desqueezed frame (e.g. 2.0x anamorphic on 16:9 -> 3.55:1 cropped to 2.39:1)
            normH = 1.0f
            normW = (safeTarget / displayedFullAspect).coerceIn(0.1f, 1.0f)
        } else {
            // Letterbox vertically inside the desqueezed frame (e.g. 1.0x on 16:9 cropped to 2.39:1)
            normW = 1.0f
            normH = (displayedFullAspect / safeTarget).coerceIn(0.1f, 1.0f)
        }

        val left = (1.0f - normW) * 0.5f
        val top = (1.0f - normH) * 0.5f
        return PostDesqueezeGuideRect(
            left = left,
            top = top,
            right = left + normW,
            bottom = top + normH,
            preDesqueezeSensorCropRatio = preDesqueezeCropAspect,
            postDesqueezeDisplayAspect = safeTarget
        )
    }
}
