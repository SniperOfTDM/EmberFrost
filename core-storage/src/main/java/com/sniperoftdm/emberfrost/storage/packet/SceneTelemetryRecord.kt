package com.sniperoftdm.emberfrost.storage.packet

import kotlinx.serialization.Serializable

/**
 * A4 telemetry.json schema capturing EXIF, optical capture metadata, and optional P1 integrity digest.
 */
@Serializable
data class SceneTelemetryRecord(
    val sceneId: String,
    val cameraId: String,
    val captureUtcIso: String,
    val widthPx: Int,
    val heightPx: Int,
    val frameCount: Int,
    val exposureTimesNs: List<Long>,
    val isos: List<Int>,
    val focusDistancesDiopters: List<Float>,
    val gyroVarianceRad2PerSec2: Double,
    val tiltDeg: Double,
    val backlightEv: Double,
    val clippedPct: Double,
    val lookMatchPct: Double,
    val softwareVersion: String,
    val integrityProofJson: String? = null
)
