package com.sniperoftdm.emberfrost.gl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaScopeAnalyzerTest {

    @Test
    fun waveform_mapsLeftDarkAndRightBrightColumnsAccurately() {
        val w = 64
        val h = 32
        val yPlane = ByteArray(w * h) { idx ->
            val x = idx % w
            if (x < w / 2) 4.toByte() else 250.toByte()
        }
        val snap = CinemaScopeAnalyzer.analyzeLumaPlane(yPlane, w, h, strideStep = 1)
        assertTrue(snap.peakIreFraction > 0.45f)
        assertTrue(snap.shadowCrushFraction > 0.45f)
        // Leftmost column peaks near bottom row (bin 0..1), rightmost column peaks near top row (bin 30..31)
        val leftLow = snap.lumaWaveform[0 * CinemaScopeSnapshot.WAVEFORM_ROWS + 0] +
            snap.lumaWaveform[0 * CinemaScopeSnapshot.WAVEFORM_ROWS + 1]
        val rightHigh = snap.lumaWaveform[(CinemaScopeSnapshot.WAVEFORM_COLS - 1) * CinemaScopeSnapshot.WAVEFORM_ROWS + 30] +
            snap.lumaWaveform[(CinemaScopeSnapshot.WAVEFORM_COLS - 1) * CinemaScopeSnapshot.WAVEFORM_ROWS + 31]
        assertTrue("Expected left column low bin populated", leftLow > 0.5f)
        assertTrue("Expected right column high bin populated", rightHigh > 0.5f)
    }

    @Test
    fun rgbParadeAndVectorscope_detectPureRedAndSkinToneLine() {
        val w = 32
        val h = 32
        val redPixels = IntArray(w * h) { 0xFFFF0000.toInt() }
        val snap = CinemaScopeAnalyzer.analyzeArgbPixels(redPixels, w, h, strideStep = 1)
        assertNotNull(snap.redParade)
        assertNotNull(snap.greenParade)
        assertNotNull(snap.blueParade)
        assertTrue("Red must produce strong vectorscope chroma saturation", snap.meanChromaSaturation > 0.35f)

        // Typical warm skin RGB (220, 165, 130) sits cleanly near the 123-degree I-line!
        val skinAngle = CinemaScopeAnalyzer.chromaAngleDeg(220f / 255f, 165f / 255f, 130f / 255f)
        assertTrue("Expected warm skin angle near 123 deg (105..140), got $skinAngle", skinAngle in 105f..140f)
    }

    @Test
    fun falseColorPaletteAndFocusPeakingTriggers_behaveDeterministically() {
        val custom = FalseColorPalette.ARRI_CLASSIC
        assertEquals(10, custom.toShaderThresholds().size)
        assertEquals(33, custom.toShaderRgbTriples().size)
        assertEquals("Clip", custom.classifyLuma01(0.99f).label)
        assertEquals("18% Gray", custom.classifyLuma01(0.41f).label)

        val whileDragging = PreviewMonitorState(
            focusPeakingEnabled = true,
            focusPeakingTriggerMode = FocusPeakingTriggerMode.WHILE_ADJUSTING_MF,
            isDraggingManualFocus = false
        )
        assertFalse(whileDragging.effectiveFocusPeakingActive)
        assertTrue(whileDragging.copy(isDraggingManualFocus = true).effectiveFocusPeakingActive)
    }
}
