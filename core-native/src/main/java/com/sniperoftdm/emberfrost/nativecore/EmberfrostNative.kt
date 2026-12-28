package com.sniperoftdm.emberfrost.nativecore

/**
 * JNI bridge to libemberfrost_native.so (C++20 + ARM NEON).
 * All heavy computational photography routines run offline on-device.
 */
object EmberfrostNative {

    const val MIN_LUT_SIZE = 2
    const val MAX_LUT_SIZE = 129

    init {
        System.loadLibrary("emberfrost_native")
    }

    external fun engineVersion(): String

    /**
     * Integrates gyroscope samples packed as [t_sec, wx, wy, wz, ...] from [tASec] to [tBSec].
     * Returns unit quaternion [w, x, y, z].
     */
    external fun integrateGyroQuaternion(
        gyroSamplesFlat: DoubleArray,
        tASec: Double,
        tBSec: Double
    ): DoubleArray

    /**
     * N6 Frame Shake Integral: integral_{tStartSec}^{tEndSec} ||w(t)|| dt in radians.
     */
    external fun integrateShakeAngle(
        gyroSamplesFlat: DoubleArray,
        tStartSec: Double,
        tEndSec: Double
    ): Double

    /**
     * M2 Single-Photo Look DNA Extraction: bakes Reinhard-style OKLab moment transfer
     * into a packed RGBA16F (IEEE-754 half-float) 3D LUT ready for GL_TEXTURE_3D upload.
     * Returns null if buffer lengths do not match width * height * 3 or lutSize is outside [2, 129].
     */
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

    /**
     * Generates an identity 3D LUT in packed RGBA16F format (calibration / default state).
     * Returns null if lutSize is outside [2, 129].
     */
    external fun createIdentityLutRgba16f(lutSize: Int = 33): ShortArray?
}
