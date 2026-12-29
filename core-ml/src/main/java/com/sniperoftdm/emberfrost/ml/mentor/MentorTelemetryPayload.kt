package com.sniperoftdm.emberfrost.ml.mentor

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * A1 Exact Structured Telemetry JSON Input alongside the downscaled captured frame:
 *   { "iso", "shutter_ns", "tilt_deg", "backlight_ev", "clipped_pct",
 *     "depth_layers": {"near", "mid", "far"}, "look_match_pct", "burst_frames" }
 */
@Serializable
data class DepthLayersTelemetry(
    @SerialName("near") val near: Double,
    @SerialName("mid") val mid: Double,
    @SerialName("far") val far: Double
)

@Serializable
data class MentorTelemetryPayload(
    @SerialName("iso") val iso: Int,
    @SerialName("shutter_ns") val shutterNs: Long,
    @SerialName("tilt_deg") val tiltDeg: Double,
    @SerialName("backlight_ev") val backlightEv: Double,
    @SerialName("clipped_pct") val clippedPct: Double,
    @SerialName("depth_layers") val depthLayers: DepthLayersTelemetry,
    @SerialName("look_match_pct") val lookMatchPct: Double,
    @SerialName("burst_frames") val burstFrames: Int
) {
    fun toJsonString(): String = json.encodeToString(this)

    companion object {
        private val json = Json { encodeDefaults = true }
    }
}
