package com.sniperoftdm.emberfrost.nativecore

/**
 * Hardened JNI bridge to libemberfrost_native.so (C++20 + ARM NEON / x86_64).
 * Every array-accepting method enforces 64-bit overflow-safe dimension validation in C++
 * and returns null cleanly on any bounds or lutSize mismatch.
 */
object EmberfrostNative {

    const val MIN_LUT_SIZE = 2
    const val MAX_LUT_SIZE = 129

    const val BAYER_RGGB = 0
    const val BAYER_GRBG = 1
    const val BAYER_GBRG = 2
    const val BAYER_BGGR = 3

    init {
        System.loadLibrary("emberfrost_native")
    }

    external fun engineVersion(): String

    external fun integrateGyroQuaternion(
        gyroSamplesFlat: DoubleArray,
        tASec: Double,
        tBSec: Double
    ): DoubleArray

    external fun integrateShakeAngle(
        gyroSamplesFlat: DoubleArray,
        tStartSec: Double,
        tEndSec: Double
    ): Double

    external fun bakeReinhardLutRgba16f(
        srcRgb8: ByteArray,
        srcW: Int,
        srcH: Int,
        refRgb8: ByteArray,
        refW: Int,
        refH: Int,
        lutSize: Int = 33,
        strength: Float = 1.0f
    ): ShortArray?

    external fun createIdentityLutRgba16f(lutSize: Int = 33): ShortArray?

    external fun parseCubeLutRgba16f(
        cubeText: String,
        outSize: IntArray
    ): ShortArray?

    external fun kelvinTintToWbGains(
        kelvin: Float,
        tint: Float = 0.0f
    ): FloatArray?

    external fun linearizeRaw16(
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

    external fun suppressBayerHotPixels(
        linearCfa: FloatArray,
        width: Int,
        height: Int,
        bayerPattern: Int,
        impulseThreshold: Float = 0.12f,
        ratioThreshold: Float = 2.5f
    ): FloatArray?

    external fun demosaicMalvarHeCutler(
        linearCfa: FloatArray,
        width: Int,
        height: Int,
        bayerPattern: Int
    ): FloatArray?

    external fun applyCameraColorCalibration(
        linearRgb: FloatArray,
        width: Int,
        height: Int,
        wbGains4: FloatArray,
        ccm3x3RowMajor: FloatArray,
        exposureGain: Float = 1.0f
    ): FloatArray?

    external fun correctLateralCa(
        linearRgb: FloatArray,
        width: Int,
        height: Int,
        redK1: Float,
        redK2: Float,
        blueK1: Float,
        blueK2: Float
    ): FloatArray?

    external fun blendSemanticVirtualGnd(
        shortRgb: FloatArray,
        longRgb: FloatArray,
        width: Int,
        height: Int,
        skyMask: FloatArray,
        maskW: Int,
        maskH: Int,
        evSkyTrim: Float
    ): FloatArray?

    external fun float32ToFloat16Array(values: FloatArray): ShortArray?

    external fun float16ToFloat32Array(halfValues: ShortArray): FloatArray?
}
