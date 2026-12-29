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

    /**
     * Subtracts a physically matched dark frame (identical ISO, +/- 1 frame exposure tolerance,
     * < 3.0 C temperature delta) and suppresses residual hot pixels via 3x3 same-Bayer median.
     * outStatus[0]: 0=MATCHED, 1=ISO_MISMATCH, 2=EXPOSURE_MISMATCH, 3=TEMP_MISMATCH, 4=DIM_MISMATCH.
     */
    external fun subtractMatchedDarkFrame(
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

    /**
     * Classical non-generative 256x256 tiled exemplar PatchMatch healing brush.
     * Zero generative AI fill; bounded search radius & iterations for <500ms mobile budget.
     */
    external fun patchMatchHealRgb8(
        srcRgb8: ByteArray,
        maskU8: ByteArray,
        width: Int,
        height: Int,
        maxSearchRadius: Int = 64,
        iterations: Int = 4
    ): ByteArray?

    /** Fritsch-Carlson monotone cubic Hermite spline -> 256-entry [0..1] LUT (zero overshoot). */
    external fun buildMonotoneCurveLut256(xyFlat: FloatArray): FloatArray?

    /** Exact SMPTE ST 12-1 Drop-Frame / Non-Drop-Frame formatter (`HH:MM:SS:FF` or `HH:MM:SS;FF`). */
    external fun formatSmpteTimecode(
        frameNumber: Long,
        nominalFps: Int,
        dropFrame: Boolean
    ): String

    /**
     * Post-processes a MediaMuxer MP4 byte buffer to inject a standard QuickTime/DaVinci `moov/trak`
     * with `hdlr.handler_type = "tmcd"` + `udta/EFMD` cinema metadata & markers.
     */
    external fun patchMp4WithTmcdAndMarkers(
        mp4Bytes: ByteArray,
        hours: Int,
        minutes: Int,
        seconds: Int,
        frames: Int,
        nominalFps: Int,
        dropFrame: Boolean,
        durationFrames: Int,
        reelName: String,
        metadataJson: String
    ): ByteArray?

    /**
     * IEC 60268-10 Stereo VU + PPM ballistic meter on PCM16 audio.
     * Returns float[8]: [vuL, vuR, ppmL, ppmR, holdL, holdR, clipL(0/1), clipR(0/1)] in dBFS.
     */
    external fun measurePcm16VuPpm(
        pcm16: ShortArray,
        frameCount: Int,
        channels: Int,
        prevPpmL: Float = -96f,
        prevPpmR: Float = -96f,
        prevHoldL: Float = -96f,
        prevHoldR: Float = -96f,
        sampleRateHz: Int = 48000
    ): FloatArray?

    /**
     * In-place soft-knee Audio Clip Guard limiter keeping PCM16 peaks cleanly below ceilingDbfs (-1.0 dBFS).
     * Returns float[3]: [maxGainReductionDb, outputPeakDbfs, samplesLimited].
     */
    external fun applyPcm16ClipGuardInPlace(
        pcm16InOut: ShortArray,
        frameCount: Int,
        channels: Int,
        ceilingDbfs: Float = -1.0f,
        sampleRateHz: Int = 48000
    ): FloatArray?
}
