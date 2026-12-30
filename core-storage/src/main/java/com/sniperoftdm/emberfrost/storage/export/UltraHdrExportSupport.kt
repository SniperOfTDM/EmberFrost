package com.sniperoftdm.emberfrost.storage.export

import android.graphics.Bitmap
import android.graphics.Gainmap
import android.os.Build
import android.util.Log
import java.io.ByteArrayOutputStream
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Optional Stage 2.4 Ultra HDR (JPEG_R) Gainmap export helper for Android 14+ (API 34+).
 * Uses Android's native `android.graphics.Gainmap` API when available; logs honestly and
 * returns null on API < 34 or when linear HDR radiance is absent.
 */
object UltraHdrExportSupport {

    private const val TAG = "EmberfrostUltraHdr"

    fun isSupportedOnDevice(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    fun statusDescription(): String = if (isSupportedOnDevice()) {
        "Ultra HDR JPEG_R (API 34+ Gainmap) supported"
    } else {
        "Ultra HDR JPEG_R skipped (requires API 34+, running API ${Build.VERSION.SDK_INT})"
    }

    /**
     * Attaches a computed luminance gainmap to [sdrBaseBitmap] from linear HDR RGB float32 values
     * and encodes JPEG_R on API 34+. Returns null cleanly (with honest log) if unsupported.
     */
    fun encodeUltraHdrJpegOrNull(
        sdrBaseBitmap: Bitmap,
        linearHdrRgb: FloatArray?,
        quality: Int = 95
    ): ByteArray? {
        if (!isSupportedOnDevice()) {
            Log.i(TAG, statusDescription())
            return null
        }
        if (linearHdrRgb == null || linearHdrRgb.size < sdrBaseBitmap.width * sdrBaseBitmap.height * 3) {
            Log.i(TAG, "Ultra HDR JPEG_R skipped: no linear HDR radiance plane available for gainmap")
            return null
        }
        return runCatching {
            val w = sdrBaseBitmap.width
            val h = sdrBaseBitmap.height
            val gw = (w / 4).coerceAtLeast(1)
            val gh = (h / 4).coerceAtLeast(1)
            val gainPixels = IntArray(gw * gh)
            val maxRatio = 4.0f
            val logMax = ln(maxRatio)

            for (gy in 0 until gh) {
                val sy = ((gy * h) / gh).coerceIn(0, h - 1)
                for (gx in 0 until gw) {
                    val sx = ((gx * w) / gw).coerceIn(0, w - 1)
                    val idx = (sy * w + sx) * 3
                    val hdrLum = 0.2126f * linearHdrRgb[idx] + 0.7152f * linearHdrRgb[idx + 1] + 0.0722f * linearHdrRgb[idx + 2]
                    val boost = (hdrLum / 0.85f).coerceIn(1.0f, maxRatio)
                    val norm = (ln(boost) / logMax).coerceIn(0f, 1f)
                    val v = (norm * 255f).roundToInt().coerceIn(0, 255)
                    gainPixels[gy * gw + gx] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                }
            }

            val gmBmp = Bitmap.createBitmap(gainPixels, gw, gh, Bitmap.Config.ARGB_8888)
            val gainmap = Gainmap(gmBmp).apply {
                setRatioMin(1.0f, 1.0f, 1.0f)
                setRatioMax(maxRatio, maxRatio, maxRatio)
                setGamma(1.0f, 1.0f, 1.0f)
                setMinDisplayRatioForHdrTransition(1.0f)
                setDisplayRatioForFullHdr(maxRatio)
            }
            val copy = sdrBaseBitmap.copy(Bitmap.Config.ARGB_8888, true)
            copy.gainmap = gainmap
            val out = ByteArrayOutputStream(w * h / 3)
            copy.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(80, 100), out)
            copy.recycle()
            gmBmp.recycle()
            out.toByteArray()
        }.onFailure {
            Log.w(TAG, "Ultra HDR JPEG_R encode skipped: ${it.message}")
        }.getOrNull()
    }
}
