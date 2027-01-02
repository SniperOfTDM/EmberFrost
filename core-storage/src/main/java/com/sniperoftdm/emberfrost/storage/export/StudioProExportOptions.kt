package com.sniperoftdm.emberfrost.storage.export

import com.sniperoftdm.emberfrost.storage.xmp.ProcessingProvenanceType
import kotlinx.serialization.Serializable

@Serializable
enum class StudioExportFormat(val label: String, val extension: String, val mimeType: String) {
    JPEG("JPEG", "jpg", "image/jpeg"),
    PNG("PNG (Lossless)", "png", "image/png"),
    WEBP("WebP", "webp", "image/webp"),
    AVIF("AVIF (10-bit/Modern)", "avif", "image/avif"),
    TIFF_16("TIFF (16-bit)", "tiff", "image/tiff"),
    DNG("RAW DNG (Source)", "dng", "image/x-adobe-dng"),
    ULTRA_HDR_GAINMAP("Ultra HDR JPEG (API 34+)", "jpg", "image/jpeg")
}

@Serializable
enum class StudioColorSpaceTarget(val label: String) {
    SRGB("sRGB (Standard Web)"),
    DISPLAY_P3("Display P3 (Wide Gamut)")
}

@Serializable
enum class OutputSharpeningMode(val label: String) {
    OFF("Off"),
    SCREEN("Sharpen for Screen"),
    PRINT("Sharpen for Print")
}

@Serializable
enum class WatermarkPosition(val label: String) {
    BOTTOM_RIGHT("Bottom Right"),
    BOTTOM_LEFT("Bottom Left"),
    BOTTOM_CENTER("Bottom Center"),
    TOP_RIGHT("Top Right")
}

@Serializable
data class StudioProExportOptions(
    val format: StudioExportFormat = StudioExportFormat.JPEG,
    val qualityPercent: Int = 92,
    val maxLongEdgePx: Int = 0, // 0 = Full resolution
    val colorSpace: StudioColorSpaceTarget = StudioColorSpaceTarget.DISPLAY_P3,
    val outputSharpening: OutputSharpeningMode = OutputSharpeningMode.SCREEN,
    val preserveMetadata: Boolean = true,
    val stripGpsLocation: Boolean = true,
    val includeProvenanceTag: Boolean = true,
    val provenanceType: ProcessingProvenanceType = ProcessingProvenanceType.COMPUTATIONAL,
    val watermarkEnabled: Boolean = false,
    val watermarkText: String = "EmberFrost Studio",
    val watermarkPosition: WatermarkPosition = WatermarkPosition.BOTTOM_RIGHT,
    val watermarkOpacity: Float = 0.65f,
    val borderFraction: Float = 0f,
    val borderColorHex: Long = 0xFFFFFFFF
) {
    fun computeOutputDimensions(srcW: Int, srcH: Int): Pair<Int, Int> {
        if (maxLongEdgePx <= 0) return srcW to srcH
        val longest = maxOf(srcW, srcH).coerceAtLeast(1)
        if (longest <= maxLongEdgePx) return srcW to srcH
        val s = maxLongEdgePx.toFloat() / longest.toFloat()
        return (srcW * s).toInt().coerceAtLeast(1) to (srcH * s).toInt().coerceAtLeast(1)
    }
}
