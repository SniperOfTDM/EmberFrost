package com.sniperoftdm.emberfrost.camera

import com.sniperoftdm.emberfrost.nativecore.EmberfrostNative
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Abstraction over JNI computational imaging ops so all 6 burst fusion recipes can be
 * thoroughly unit-tested on JVM without loading libemberfrost_native.so.
 */
interface ComputationalNativeOps {
    fun linearizeRaw16(
        rawCfa16: ShortArray,
        width: Int,
        height: Int,
        bayerPattern: Int,
        blackLevel4: FloatArray,
        whiteLevel: Float,
        lscGains4: FloatArray?,
        lscW: Int,
        lscH: Int
    ): FloatArray?

    fun tileAlign(
        refLuma: ByteArray,
        targetLuma: ByteArray,
        width: Int,
        height: Int
    ): FloatArray?

    fun radianceMerge(
        stackedFrames: FloatArray,
        frameCount: Int,
        width: Int,
        height: Int,
        channels: Int,
        bayerPattern: Int,
        exposureSec: DoubleArray,
        isos: DoubleArray,
        referenceIndex: Int,
        enableGhostRejection: Boolean
    ): FloatArray?

    fun suppressBayerHotPixels(
        linearCfa: FloatArray,
        width: Int,
        height: Int,
        bayerPattern: Int
    ): FloatArray?

    fun subtractMatchedDarkFrame(
        lightCfa: FloatArray,
        darkCfa: FloatArray,
        width: Int,
        height: Int,
        bayerPattern: Int,
        lightIso: Int,
        darkIso: Int,
        lightExposureNs: Long,
        darkExposureNs: Long,
        lightTempC: Float,
        darkTempC: Float,
        outStatus: IntArray
    ): FloatArray?

    fun demosaicMalvarHeCutler(
        linearCfa: FloatArray,
        width: Int,
        height: Int,
        bayerPattern: Int
    ): FloatArray?

    fun focusStack(
        stackedRgbFrames: FloatArray,
        frameCount: Int,
        width: Int,
        height: Int
    ): FloatArray?

    fun virtualNd(
        stackedRgbFrames: FloatArray,
        frameCount: Int,
        width: Int,
        height: Int,
        peakSplashFreeze: Boolean,
        outPeakSplashIndex: IntArray
    ): FloatArray?

    fun guidedFilter(
        guideLuma: FloatArray,
        width: Int,
        height: Int,
        maskRaw: FloatArray,
        maskW: Int,
        maskH: Int
    ): FloatArray?

    fun blendSemanticVirtualGnd(
        shortRgb: FloatArray,
        longRgb: FloatArray,
        width: Int,
        height: Int,
        skyMask: FloatArray,
        maskW: Int,
        maskH: Int,
        evSkyTrim: Float
    ): FloatArray?

    fun bayerKernelMerge(
        stackedCfaFrames: FloatArray,
        frameCount: Int,
        width: Int,
        height: Int,
        bayerPattern: Int,
        referenceIndex: Int,
        frameShiftsXy: FloatArray?
    ): FloatArray?

    fun superResolve2x(
        stackedRgbFrames: FloatArray,
        frameCount: Int,
        width: Int,
        height: Int,
        frameShiftsXy: FloatArray?,
        referenceIndex: Int,
        outAchievedFlag: IntArray
    ): FloatArray?
}

object DefaultEmberfrostNativeOps : ComputationalNativeOps {
    override fun linearizeRaw16(
        rawCfa16: ShortArray, width: Int, height: Int, bayerPattern: Int,
        blackLevel4: FloatArray, whiteLevel: Float, lscGains4: FloatArray?, lscW: Int, lscH: Int
    ): FloatArray? = EmberfrostNative.linearizeRaw16(
        rawCfa16, width, height, bayerPattern, blackLevel4, whiteLevel, lscGains4, lscW, lscH
    )

    override fun tileAlign(refLuma: ByteArray, targetLuma: ByteArray, width: Int, height: Int): FloatArray? =
        EmberfrostNative.tileAlign(refLuma, targetLuma, width, height)

    override fun radianceMerge(
        stackedFrames: FloatArray, frameCount: Int, width: Int, height: Int,
        channels: Int, bayerPattern: Int, exposureSec: DoubleArray, isos: DoubleArray,
        referenceIndex: Int, enableGhostRejection: Boolean
    ): FloatArray? = EmberfrostNative.radianceMerge(
        stackedFrames, frameCount, width, height, channels, bayerPattern,
        exposureSec, isos, referenceIndex = referenceIndex, enableGhostRejection = enableGhostRejection
    )

    override fun suppressBayerHotPixels(linearCfa: FloatArray, width: Int, height: Int, bayerPattern: Int): FloatArray? =
        EmberfrostNative.suppressBayerHotPixels(linearCfa, width, height, bayerPattern)

    override fun subtractMatchedDarkFrame(
        lightCfa: FloatArray, darkCfa: FloatArray, width: Int, height: Int, bayerPattern: Int,
        lightIso: Int, darkIso: Int, lightExposureNs: Long, darkExposureNs: Long,
        lightTempC: Float, darkTempC: Float, outStatus: IntArray
    ): FloatArray? = EmberfrostNative.subtractMatchedDarkFrame(
        lightCfa, darkCfa, width, height, bayerPattern,
        lightIso, darkIso, lightExposureNs, darkExposureNs, lightTempC, darkTempC, outStatus
    )

    override fun demosaicMalvarHeCutler(linearCfa: FloatArray, width: Int, height: Int, bayerPattern: Int): FloatArray? =
        EmberfrostNative.demosaicMalvarHeCutler(linearCfa, width, height, bayerPattern)

    override fun focusStack(stackedRgbFrames: FloatArray, frameCount: Int, width: Int, height: Int): FloatArray? =
        EmberfrostNative.focusStack(stackedRgbFrames, frameCount, width, height)

    override fun virtualNd(
        stackedRgbFrames: FloatArray, frameCount: Int, width: Int, height: Int,
        peakSplashFreeze: Boolean, outPeakSplashIndex: IntArray
    ): FloatArray? = EmberfrostNative.virtualNd(
        stackedRgbFrames, frameCount, width, height, null, null, 4, peakSplashFreeze, outPeakSplashIndex
    )

    override fun guidedFilter(
        guideLuma: FloatArray, width: Int, height: Int, maskRaw: FloatArray, maskW: Int, maskH: Int
    ): FloatArray? = EmberfrostNative.guidedFilter(guideLuma, width, height, maskRaw, maskW, maskH)

    override fun blendSemanticVirtualGnd(
        shortRgb: FloatArray, longRgb: FloatArray, width: Int, height: Int,
        skyMask: FloatArray, maskW: Int, maskH: Int, evSkyTrim: Float
    ): FloatArray? = EmberfrostNative.blendSemanticVirtualGnd(
        shortRgb, longRgb, width, height, skyMask, maskW, maskH, evSkyTrim
    )

    override fun bayerKernelMerge(
        stackedCfaFrames: FloatArray, frameCount: Int, width: Int, height: Int,
        bayerPattern: Int, referenceIndex: Int, frameShiftsXy: FloatArray?
    ): FloatArray? = EmberfrostNative.bayerKernelMerge(
        stackedCfaFrames, frameCount, width, height, bayerPattern, referenceIndex, frameShiftsXy
    )

    override fun superResolve2x(
        stackedRgbFrames: FloatArray, frameCount: Int, width: Int, height: Int,
        frameShiftsXy: FloatArray?, referenceIndex: Int, outAchievedFlag: IntArray
    ): FloatArray? = EmberfrostNative.superResolve2x(
        stackedRgbFrames, frameCount, width, height, frameShiftsXy, referenceIndex, outAchievedFlag
    )
}

data class ComputationalFusionResult(
    val linearRgb: FloatArray,
    val width: Int,
    val height: Int,
    val framesInput: Int,
    val framesMerged: Int,
    val framesRejectedByGyro: Int,
    val recipeLabel: String,
    val superResAchieved: Boolean? = null,
    val peakSplashFrameIndex: Int? = null
)

/**
 * Sprint E Stage 1: End-to-end 6-mode computational RAW16 burst fusion orchestrator.
 *
 * Connects RawBurstCollector -> NightStackerGate -> C++20 JNI (tileAlign, radianceMerge,
 * hotPixelFilter, darkFrameSubtract, malvarDemosaic, focusStack, virtualNd, guidedFilter,
 * bayerKernelMerge, superResolve2x) -> linear float32 RGB (for .efhdr) + AgX dithered sRGB8.
 */
object ComputationalBurstFusionEngine {

    fun fuseBurst(
        mode: EmberfrostCaptureMode,
        frames: List<CollectedRawFrame>,
        fxPx: Double = 3000.0,
        bayerPattern: Int = EmberfrostNative.BAYER_RGGB,
        peakSplashFreeze: Boolean = false,
        matchedDarkFrameCfa: FloatArray? = null,
        ops: ComputationalNativeOps = DefaultEmberfrostNativeOps,
        onProgress: ((mergedSoFar: Int, total: Int) -> Unit)? = null
    ): ComputationalFusionResult? {
        if (frames.isEmpty()) return null
        val w = frames.first().width
        val h = frames.first().height
        if (w <= 0 || h <= 0) return null

        // N6 Night: gate shaky frames with NightStackerGate (always keep sharpest frame)
        var rejectedByGyro = 0
        val acceptedFrames = if (mode == EmberfrostCaptureMode.NIGHT_N6 && frames.size > 1) {
            val gated = frames.filter { f ->
                val eval = NightStackerGate.evaluateFrame(fxPx, f.shakeAngleRad)
                if (!eval.accepted) rejectedByGyro++
                eval.accepted
            }
            if (gated.isNotEmpty()) gated else listOf(frames.minBy { it.shakeAngleRad })
        } else {
            frames
        }

        // Step 1: Linearize all accepted RAW16 frames
        val linearCfas = ArrayList<FloatArray>(acceptedFrames.size)
        for ((idx, f) in acceptedFrames.withIndex()) {
            val bl = f.metadata?.dynamicBlackLevel4 ?: floatArrayOf(64f, 64f, 64f, 64f)
            val wl = f.metadata?.whiteLevel ?: 1023f
            val lin = ops.linearizeRaw16(
                rawCfa16 = f.rawCfa,
                width = w,
                height = h,
                bayerPattern = bayerPattern,
                blackLevel4 = bl,
                whiteLevel = wl,
                lscGains4 = f.metadata?.lscGains4,
                lscW = f.metadata?.lscWidth ?: 0,
                lscH = f.metadata?.lscHeight ?: 0
            ) ?: fallbackLinearize(f.rawCfa, bl, wl)
            linearCfas.add(lin)
            onProgress?.invoke(idx + 1, acceptedFrames.size)
        }

        val count = linearCfas.size
        val refIdx = count / 2

        // Estimate global sub-pixel / tile shifts via tileAlign on half-res luma
        val shiftsXy = FloatArray(count * 2)
        if (count > 1 && w >= 32 && h >= 32) {
            val lw = w / 2
            val lh = h / 2
            val refLuma = cfaToHalfLumaU8(linearCfas[refIdx], w, h)
            for (i in 0 until count) {
                if (i == refIdx) continue
                val tgtLuma = cfaToHalfLumaU8(linearCfas[i], w, h)
                val flow = ops.tileAlign(refLuma, tgtLuma, lw, lh)
                if (flow != null && flow.size >= 4) {
                    val gw = flow[0].roundToInt().coerceAtLeast(1)
                    val gh = flow[1].roundToInt().coerceAtLeast(1)
                    val cells = gw * gh
                    if (flow.size >= 2 + cells * 2) {
                        var sumU = 0.0
                        var sumV = 0.0
                        for (c in 0 until cells) {
                            sumU += flow[2 + c]
                            sumV += flow[2 + cells + c]
                        }
                        shiftsXy[i * 2 + 0] = (sumU / cells).toFloat() * 2f
                        shiftsXy[i * 2 + 1] = (sumV / cells).toFloat() * 2f
                    }
                }
            }
        }

        val pixelCount = w * h

        return when (mode) {
            EmberfrostCaptureMode.HDR_M1 -> {
                val stacked = stackFloatArrays(linearCfas, pixelCount)
                val exps = DoubleArray(count) { acceptedFrames[it].exposureTimeNs * 1e-9 }
                val isos = DoubleArray(count) { acceptedFrames[it].iso.toDouble() }
                val mergedCfa = ops.radianceMerge(
                    stacked, count, w, h, 1, bayerPattern, exps, isos, refIdx, enableGhostRejection = true
                ) ?: linearCfas[refIdx]
                val cleanCfa = ops.suppressBayerHotPixels(mergedCfa, w, h, bayerPattern) ?: mergedCfa
                val rgb = ops.demosaicMalvarHeCutler(cleanCfa, w, h, bayerPattern) ?: simpleGrayToRgb(cleanCfa)
                ComputationalFusionResult(
                    linearRgb = rgb, width = w, height = h,
                    framesInput = frames.size, framesMerged = count, framesRejectedByGyro = 0,
                    recipeLabel = "MERGED $count/${frames.size} HDR"
                )
            }

            EmberfrostCaptureMode.NIGHT_N6 -> {
                val stacked = stackFloatArrays(linearCfas, pixelCount)
                val exps = DoubleArray(count) { acceptedFrames[it].exposureTimeNs * 1e-9 }
                val isos = DoubleArray(count) { acceptedFrames[it].iso.toDouble() }
                var mergedCfa = ops.radianceMerge(
                    stacked, count, w, h, 1, bayerPattern, exps, isos, refIdx, enableGhostRejection = true
                ) ?: linearCfas[refIdx]
                if (matchedDarkFrameCfa != null && matchedDarkFrameCfa.size == pixelCount) {
                    val status = IntArray(1)
                    val refF = acceptedFrames[refIdx]
                    val sub = ops.subtractMatchedDarkFrame(
                        mergedCfa, matchedDarkFrameCfa, w, h, bayerPattern,
                        refF.iso, refF.iso, refF.exposureTimeNs, refF.exposureTimeNs, 25f, 25f, status
                    )
                    if (sub != null) mergedCfa = sub
                }
                val cleanCfa = ops.suppressBayerHotPixels(mergedCfa, w, h, bayerPattern) ?: mergedCfa
                val rgb = ops.demosaicMalvarHeCutler(cleanCfa, w, h, bayerPattern) ?: simpleGrayToRgb(cleanCfa)
                ComputationalFusionResult(
                    linearRgb = rgb, width = w, height = h,
                    framesInput = frames.size, framesMerged = count, framesRejectedByGyro = rejectedByGyro,
                    recipeLabel = "MERGED $count/${frames.size} NIGHT"
                )
            }

            EmberfrostCaptureMode.FOCUS_STACK_N2 -> {
                val rgbFrames = linearCfas.map { cfa ->
                    ops.demosaicMalvarHeCutler(cfa, w, h, bayerPattern) ?: simpleGrayToRgb(cfa)
                }
                val stackedRgb = stackFloatArrays(rgbFrames, pixelCount * 3)
                val fused = ops.focusStack(stackedRgb, count, w, h) ?: rgbFrames[refIdx]
                ComputationalFusionResult(
                    linearRgb = fused, width = w, height = h,
                    framesInput = frames.size, framesMerged = count, framesRejectedByGyro = 0,
                    recipeLabel = "MERGED $count/${frames.size} FOCUS"
                )
            }

            EmberfrostCaptureMode.VIRTUAL_ND_N3 -> {
                val rgbFrames = linearCfas.map { cfa ->
                    ops.demosaicMalvarHeCutler(cfa, w, h, bayerPattern) ?: simpleGrayToRgb(cfa)
                }
                val stackedRgb = stackFloatArrays(rgbFrames, pixelCount * 3)
                val peakOut = IntArray(1)
                val merged = ops.virtualNd(stackedRgb, count, w, h, peakSplashFreeze, peakOut) ?: rgbFrames[refIdx]
                ComputationalFusionResult(
                    linearRgb = merged, width = w, height = h,
                    framesInput = frames.size, framesMerged = count, framesRejectedByGyro = 0,
                    recipeLabel = if (peakSplashFreeze) "MERGED $count/${frames.size} ND+SPLASH" else "MERGED $count/${frames.size} VND",
                    peakSplashFrameIndex = peakOut[0]
                )
            }

            EmberfrostCaptureMode.VIRTUAL_GND_N1 -> {
                val shortIdx = acceptedFrames.indices.minByOrNull { acceptedFrames[it].exposureTimeNs } ?: 0
                val longIdx = acceptedFrames.indices.maxByOrNull { acceptedFrames[it].exposureTimeNs } ?: (count - 1)
                val shortRgb = ops.demosaicMalvarHeCutler(linearCfas[shortIdx], w, h, bayerPattern) ?: simpleGrayToRgb(linearCfas[shortIdx])
                val longRgb = ops.demosaicMalvarHeCutler(linearCfas[longIdx], w, h, bayerPattern) ?: simpleGrayToRgb(linearCfas[longIdx])
                // Coarse upper-frame sky prior refined by M4 Guided Filter against scene luma
                val maskW = 16
                val maskH = 16
                val coarseMask = FloatArray(maskW * maskH) { idx ->
                    val my = idx / maskW
                    if (my < maskH / 2) 1.0f else 0.0f
                }
                val guideLuma = FloatArray(pixelCount) { p ->
                    0.2126f * longRgb[p * 3] + 0.7152f * longRgb[p * 3 + 1] + 0.0722f * longRgb[p * 3 + 2]
                }
                val refinedMask = ops.guidedFilter(guideLuma, w, h, coarseMask, maskW, maskH) ?: coarseMask
                val (mW, mH) = if (refinedMask.size == pixelCount) w to h else maskW to maskH
                val blended = ops.blendSemanticVirtualGnd(shortRgb, longRgb, w, h, refinedMask, mW, mH, -1.5f) ?: longRgb
                ComputationalFusionResult(
                    linearRgb = blended, width = w, height = h,
                    framesInput = frames.size, framesMerged = count, framesRejectedByGyro = 0,
                    recipeLabel = "MERGED $count/${frames.size} VGND"
                )
            }

            EmberfrostCaptureMode.PRO_BAYER_P4 -> {
                val stackedCfa = stackFloatArrays(linearCfas, pixelCount)
                val mergedRgb = ops.bayerKernelMerge(
                    stackedCfa, count, w, h, bayerPattern, refIdx, shiftsXy
                ) ?: (ops.demosaicMalvarHeCutler(linearCfas[refIdx], w, h, bayerPattern) ?: simpleGrayToRgb(linearCfas[refIdx]))

                if (count >= 3) {
                    val rgbFrames = linearCfas.map { cfa ->
                        ops.demosaicMalvarHeCutler(cfa, w, h, bayerPattern) ?: simpleGrayToRgb(cfa)
                    }
                    val stackedRgb = stackFloatArrays(rgbFrames, pixelCount * 3)
                    val achievedFlag = IntArray(1)
                    val srRgb = ops.superResolve2x(stackedRgb, count, w, h, shiftsXy, refIdx, achievedFlag)
                    if (srRgb != null && srRgb.size == (w * 2) * (h * 2) * 3) {
                        val achieved = achievedFlag[0] == 1
                        return ComputationalFusionResult(
                            linearRgb = srRgb, width = w * 2, height = h * 2,
                            framesInput = frames.size, framesMerged = count, framesRejectedByGyro = 0,
                            recipeLabel = if (achieved) "SUPER-RES 2× ($count/${frames.size})" else "MERGED + LANCZOS 2× ($count/${frames.size})",
                            superResAchieved = achieved
                        )
                    }
                }
                ComputationalFusionResult(
                    linearRgb = mergedRgb, width = w, height = h,
                    framesInput = frames.size, framesMerged = count, framesRejectedByGyro = 0,
                    recipeLabel = "MERGED $count/${frames.size} BAYER",
                    superResAchieved = false
                )
            }
        }
    }

    /**
     * Deterministic AgX-like filmic sigmoid tone map from linear float32 RGB to packed ARGB8888
     * with deterministic triangular-PDF dithering applied strictly at final 8-bit quantization.
     */
    fun toneMapLinearRgbToArgb8888WithDither(
        linearRgb: FloatArray,
        width: Int,
        height: Int,
        exposureScale: Float = 1.0f
    ): IntArray {
        val pixels = width * height
        val out = IntArray(pixels)
        if (linearRgb.size < pixels * 3) return out
        for (i in 0 until pixels) {
            val rLin = max(0f, linearRgb[i * 3 + 0] * exposureScale)
            val gLin = max(0f, linearRgb[i * 3 + 1] * exposureScale)
            val bLin = max(0f, linearRgb[i * 3 + 2] * exposureScale)

            // Filmic sigmoid roll-off (AgX-style shoulder preserving highlight chroma)
            val rTm = rLin / (rLin + 0.55f)
            val gTm = gLin / (gLin + 0.55f)
            val bTm = bLin / (bLin + 0.55f)

            // Deterministic spatial triangular-PDF dither in [-0.5, +0.5] LSB
            val h1 = ((i * 1664525 + 1013904223) ushr 16) and 0xFF
            val h2 = (((i xor 0x5A5A5A5A) * 22695477 + 1) ushr 16) and 0xFF
            val dither = ((h1 + h2) / 510.0f) - 0.5f

            val r8 = (linearToSrgb(rTm) * 255f + dither).roundToInt().coerceIn(0, 255)
            val g8 = (linearToSrgb(gTm) * 255f + dither).roundToInt().coerceIn(0, 255)
            val b8 = (linearToSrgb(bTm) * 255f + dither).roundToInt().coerceIn(0, 255)
            out[i] = (0xFF shl 24) or (r8 shl 16) or (g8 shl 8) or b8
        }
        return out
    }

    private fun linearToSrgb(v: Float): Float {
        val c = v.coerceIn(0f, 1f)
        return if (c <= 0.0031308f) 12.92f * c else (1.055f * c.toDouble().pow(1.0 / 2.4).toFloat() - 0.055f)
    }

    private fun fallbackLinearize(raw: ShortArray, bl: FloatArray, wl: Float): FloatArray {
        val avgBl = (bl[0] + bl[1] + bl[2] + bl[3]) * 0.25f
        val inv = 1f / (wl - avgBl).coerceAtLeast(1f)
        return FloatArray(raw.size) { i -> (((raw[i].toInt() and 0xFFFF) - avgBl) * inv).coerceIn(0f, 1f) }
    }

    private fun stackFloatArrays(arrays: List<FloatArray>, expectedPerFrame: Int): FloatArray {
        val out = FloatArray(arrays.size * expectedPerFrame)
        arrays.forEachIndexed { idx, arr ->
            val len = minOf(arr.size, expectedPerFrame)
            System.arraycopy(arr, 0, out, idx * expectedPerFrame, len)
        }
        return out
    }

    private fun cfaToHalfLumaU8(cfa: FloatArray, w: Int, h: Int): ByteArray {
        val lw = w / 2
        val lh = h / 2
        val out = ByteArray(lw * lh)
        for (y in 0 until lh) {
            val r0 = (y * 2) * w
            val r1 = (y * 2 + 1) * w
            for (x in 0 until lw) {
                val avg = (cfa[r0 + x * 2] + cfa[r0 + x * 2 + 1] + cfa[r1 + x * 2] + cfa[r1 + x * 2 + 1]) * 0.25f
                out[y * lw + x] = (avg * 255f).roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return out
    }

    private fun simpleGrayToRgb(cfa: FloatArray): FloatArray {
        val rgb = FloatArray(cfa.size * 3)
        for (i in cfa.indices) {
            val v = cfa[i]
            rgb[i * 3 + 0] = v
            rgb[i * 3 + 1] = v
            rgb[i * 3 + 2] = v
        }
        return rgb
    }
}
