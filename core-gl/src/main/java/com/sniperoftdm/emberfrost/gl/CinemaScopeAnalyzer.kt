package com.sniperoftdm.emberfrost.gl

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class WaveformDisplayMode(val label: String) {
    LUMA("LUMA"),
    RGB_PARADE("PARADE")
}

/**
 * Compact 64-column x 32-level Luma / RGB Parade Waveform + 40x40 Circular Vectorscope snapshot
 * computed offline at preview cadence (zero GPU stall, zero heap thrash).
 */
data class CinemaScopeSnapshot(
    val waveformCols: Int = WAVEFORM_COLS,
    val waveformRows: Int = WAVEFORM_ROWS,
    /** Normalized [0..1] density map (col * waveformRows + row, where row 0 = 0 IRE, row 31 = 100 IRE). */
    val lumaWaveform: FloatArray = FloatArray(WAVEFORM_COLS * WAVEFORM_ROWS),
    /** Optional RGB Parade column densities (each length waveformCols * waveformRows). */
    val redParade: FloatArray? = null,
    val greenParade: FloatArray? = null,
    val blueParade: FloatArray? = null,
    val vectorscopeSize: Int = VECTORSCOPE_DIM,
    /** Normalized [0..1] Cb (X) vs Cr (Y) circular chroma scatter grid. */
    val vectorscopeGrid: FloatArray = FloatArray(VECTORSCOPE_DIM * VECTORSCOPE_DIM),
    val peakIreFraction: Float = 0f,
    val shadowCrushFraction: Float = 0f,
    val meanChromaSaturation: Float = 0f
) {
    companion object {
        const val WAVEFORM_COLS = 64
        const val WAVEFORM_ROWS = 32
        const val VECTORSCOPE_DIM = 40

        /** Standard cinema skin-tone I-line azimuth on Cb/Cr vectorscope (123 degrees from +Cb axis). */
        const val SKIN_TONE_I_LINE_DEG = 123.0f

        /** Standard Rec.709 broadcast color target positions in normalized [-0.5, +0.5] (Cb, Cr) space. */
        val BROADCAST_TARGETS = listOf(
            Triple("R", -0.1146f, 0.5000f),
            Triple("Mg", 0.3854f, 0.4285f),
            Triple("B", 0.5000f, -0.0715f),
            Triple("Cy", 0.1146f, -0.5000f),
            Triple("G", -0.3854f, -0.4285f),
            Triple("Yl", -0.5000f, 0.0715f)
        )
    }
}

object CinemaScopeAnalyzer {

    /**
     * Fast luma-only waveform snapshot directly from Camera2 640x480 YUV Y-plane.
     */
    fun analyzeLumaPlane(
        yPlane: ByteArray,
        width: Int,
        height: Int,
        strideStep: Int = 4
    ): CinemaScopeSnapshot {
        val cols = CinemaScopeSnapshot.WAVEFORM_COLS
        val rows = CinemaScopeSnapshot.WAVEFORM_ROWS
        val grid = FloatArray(cols * rows)
        if (width <= 0 || height <= 0 || yPlane.size < width * height) {
            return CinemaScopeSnapshot()
        }

        val step = strideStep.coerceAtLeast(1)
        var clipped = 0
        var crushed = 0
        var total = 0
        var maxBin = 1f

        for (y in 0 until height step step) {
            val rowOff = y * width
            for (x in 0 until width step step) {
                val luma = yPlane[rowOff + x].toInt() and 0xFF
                if (luma >= 245) clipped++
                if (luma <= 8) crushed++
                total++

                val col = ((x * cols) / width).coerceIn(0, cols - 1)
                val bin = ((luma * (rows - 1)) / 255).coerceIn(0, rows - 1)
                val idx = col * rows + bin
                val next = grid[idx] + 1f
                grid[idx] = next
                if (next > maxBin) maxBin = next
            }
        }

        val invLog = 1.0f / kotlin.math.ln(1.0f + maxBin)
        for (i in grid.indices) {
            grid[i] = if (grid[i] > 0f) (kotlin.math.ln(1.0f + grid[i]) * invLog).coerceIn(0f, 1f) else 0f
        }

        val denom = total.coerceAtLeast(1).toFloat()
        return CinemaScopeSnapshot(
            lumaWaveform = grid,
            peakIreFraction = clipped / denom,
            shadowCrushFraction = crushed / denom
        )
    }

    /**
     * Full RGB Parade Waveform + Rec.709 Circular Vectorscope analysis from packed ARGB_8888 pixels.
     */
    fun analyzeArgbPixels(
        argb: IntArray,
        width: Int,
        height: Int,
        strideStep: Int = 2
    ): CinemaScopeSnapshot {
        val cols = CinemaScopeSnapshot.WAVEFORM_COLS
        val rows = CinemaScopeSnapshot.WAVEFORM_ROWS
        val vsDim = CinemaScopeSnapshot.VECTORSCOPE_DIM

        val lumaGrid = FloatArray(cols * rows)
        val rGrid = FloatArray(cols * rows)
        val gGrid = FloatArray(cols * rows)
        val bGrid = FloatArray(cols * rows)
        val vsGrid = FloatArray(vsDim * vsDim)

        if (width <= 0 || height <= 0 || argb.size < width * height) {
            return CinemaScopeSnapshot()
        }

        val step = strideStep.coerceAtLeast(1)
        var maxL = 1f
        var maxRgb = 1f
        var maxVs = 1f
        var clipped = 0
        var crushed = 0
        var chromaSum = 0.0
        var total = 0

        for (y in 0 until height step step) {
            val rowOff = y * width
            for (x in 0 until width step step) {
                val p = argb[rowOff + x]
                val r = ((p ushr 16) and 0xFF) / 255f
                val g = ((p ushr 8) and 0xFF) / 255f
                val b = (p and 0xFF) / 255f

                // Rec.709 Y'CbCr
                val luma = (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 1f)
                val cb = ((b - luma) / 1.8556f).coerceIn(-0.5f, 0.5f)
                val cr = ((r - luma) / 1.5748f).coerceIn(-0.5f, 0.5f)

                if (luma >= 0.96f) clipped++
                if (luma <= 0.03f) crushed++
                chromaSum += sqrt((cb * cb + cr * cr).toDouble())
                total++

                val col = ((x * cols) / width).coerceIn(0, cols - 1)
                val lBin = (luma * (rows - 1)).roundToInt().coerceIn(0, rows - 1)
                val rBin = (r * (rows - 1)).roundToInt().coerceIn(0, rows - 1)
                val gBin = (g * (rows - 1)).roundToInt().coerceIn(0, rows - 1)
                val bBin = (b * (rows - 1)).roundToInt().coerceIn(0, rows - 1)

                val lVal = lumaGrid[col * rows + lBin] + 1f
                lumaGrid[col * rows + lBin] = lVal
                if (lVal > maxL) maxL = lVal

                val rVal = rGrid[col * rows + rBin] + 1f
                rGrid[col * rows + rBin] = rVal
                val gVal = gGrid[col * rows + gBin] + 1f
                gGrid[col * rows + gBin] = gVal
                val bVal = bGrid[col * rows + bBin] + 1f
                bGrid[col * rows + bBin] = bVal
                maxRgb = maxOf(maxRgb, rVal, gVal, bVal)

                // Vectorscope plot: +Cb right, +Cr up (so vsY = (0.5 - cr) * (dim - 1))
                val vx = ((cb + 0.5f) * (vsDim - 1)).roundToInt().coerceIn(0, vsDim - 1)
                val vy = ((0.5f - cr) * (vsDim - 1)).roundToInt().coerceIn(0, vsDim - 1)
                val vVal = vsGrid[vy * vsDim + vx] + 1f
                vsGrid[vy * vsDim + vx] = vVal
                if (vVal > maxVs) maxVs = vVal
            }
        }

        fun logNormalize(buf: FloatArray, peak: Float) {
            val inv = 1.0f / kotlin.math.ln(1.0f + peak)
            for (i in buf.indices) {
                buf[i] = if (buf[i] > 0f) (kotlin.math.ln(1.0f + buf[i]) * inv).coerceIn(0f, 1f) else 0f
            }
        }

        logNormalize(lumaGrid, maxL)
        logNormalize(rGrid, maxRgb)
        logNormalize(gGrid, maxRgb)
        logNormalize(bGrid, maxRgb)
        logNormalize(vsGrid, maxVs)

        val denom = total.coerceAtLeast(1).toFloat()
        return CinemaScopeSnapshot(
            lumaWaveform = lumaGrid,
            redParade = rGrid,
            greenParade = gGrid,
            blueParade = bGrid,
            vectorscopeGrid = vsGrid,
            peakIreFraction = clipped / denom,
            shadowCrushFraction = crushed / denom,
            meanChromaSaturation = (chromaSum / denom).toFloat()
        )
    }

    /** Returns unit direction (dx, dy) in screen coordinates for the 123° skin-tone I-line. */
    fun skinToneILineVector(): Pair<Float, Float> {
        val rad = Math.toRadians(CinemaScopeSnapshot.SKIN_TONE_I_LINE_DEG.toDouble())
        return Pair(cos(rad).toFloat(), -sin(rad).toFloat())
    }

    /** Returns chroma angle in degrees [0, 360) for a linear/sRGB sample in Rec.709 Cb/Cr space. */
    fun chromaAngleDeg(r: Float, g: Float, b: Float): Float {
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val cb = (b - luma) / 1.8556f
        val cr = (r - luma) / 1.5748f
        val deg = Math.toDegrees(atan2(cr.toDouble(), cb.toDouble())).toFloat()
        return (deg + 360f) % 360f
    }
}
