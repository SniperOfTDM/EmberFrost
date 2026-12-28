package com.sniperoftdm.emberfrost.camera

data class NightGateDecision(
    val accepted: Boolean,
    val thetaFrameRad: Double,
    val blurPx: Double,
    val thresholdPx: Double
)

data class InfinityLockConfig(
    val enabled: Boolean = false,
    val calibratedInfinityDiopters: Float = 0.0f
)

/**
 * N6: Gyro-Gated Night Stacker & Zero-Hunt Infinity Lock.
 *
 * Frame Shake Integral:
 *   theta_frame = integral_{t_start}^{t_end} ||w(t)|| dt  (radians)
 *   blur_px     = fx * theta_frame
 * Rejection Gate:
 *   Discard frame if blur_px > blur_threshold_px (default 1.5 px).
 */
object NightStackerGate {

    const val DEFAULT_BLUR_THRESHOLD_PX = 1.5

    fun evaluateFrame(
        fxPx: Double,
        thetaFrameRad: Double,
        blurThresholdPx: Double = DEFAULT_BLUR_THRESHOLD_PX
    ): NightGateDecision {
        val blurPx = fxPx * kotlin.math.max(0.0, thetaFrameRad)
        return NightGateDecision(
            accepted = blurPx <= blurThresholdPx,
            thetaFrameRad = thetaFrameRad,
            blurPx = blurPx,
            thresholdPx = blurThresholdPx
        )
    }
}
