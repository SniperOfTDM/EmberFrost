package com.sniperoftdm.emberfrost.video

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.roundToLong

enum class VideoRecordTransportState(val label: String) {
    IDLE("Standby"),
    RECORDING("REC"),
    PAUSED("PAUSED"),
    STOPPED("Finalizing")
}

@Serializable
data class TimelineMarker(
    val index: Int,
    val timestampMs: Long,
    val smpteTimecode: String,
    val label: String
)

/**
 * Pause/Resume + Timeline Marker controller for continuous single-file offline cinema recording.
 *
 * Tracks paused spans accurately so resumed frames receive contiguous, jump-free presentation
 * timestamps (PTS), and captures user-tagged Timeline Markers that are embedded directly into
 * the MP4/MOV `udta/EFMD` metadata atom on finalization.
 */
class VideoPauseResumeController(
    private val fps: Int = 30,
    private val dropFrame: Boolean = false
) {
    @Volatile private var transportState: VideoRecordTransportState = VideoRecordTransportState.IDLE
    @Volatile private var startMonotonicNs: Long = 0L
    @Volatile private var pauseEnteredNs: Long = 0L
    @Volatile private var accumulatedPausedNs: Long = 0L
    private val markers = mutableListOf<TimelineMarker>()

    val state: VideoRecordTransportState
        get() = transportState

    /** True strictly while paused (never during STOPPED EOS flush). */
    val isPaused: Boolean
        get() = transportState == VideoRecordTransportState.PAUSED

    @Synchronized
    fun start(nowMonotonicNs: Long = System.nanoTime()) {
        startMonotonicNs = nowMonotonicNs
        pauseEnteredNs = 0L
        accumulatedPausedNs = 0L
        markers.clear()
        transportState = VideoRecordTransportState.RECORDING
    }

    @Synchronized
    fun pause(nowMonotonicNs: Long = System.nanoTime()): Boolean {
        if (transportState != VideoRecordTransportState.RECORDING) return false
        pauseEnteredNs = nowMonotonicNs
        transportState = VideoRecordTransportState.PAUSED
        return true
    }

    @Synchronized
    fun resume(nowMonotonicNs: Long = System.nanoTime()): Boolean {
        if (transportState != VideoRecordTransportState.PAUSED) return false
        if (nowMonotonicNs > pauseEnteredNs) {
            accumulatedPausedNs += (nowMonotonicNs - pauseEnteredNs)
        }
        pauseEnteredNs = 0L
        transportState = VideoRecordTransportState.RECORDING
        return true
    }

    @Synchronized
    fun stop(nowMonotonicNs: Long = System.nanoTime()): Long {
        val activeMs = activeDurationMs(nowMonotonicNs)
        transportState = VideoRecordTransportState.STOPPED
        return activeMs
    }

    /** True if the current incoming frame should be dropped while recording is paused. */
    fun shouldDropIncomingFrame(): Boolean = transportState != VideoRecordTransportState.RECORDING

    /** Adjusts raw monotonic microsecond PTS by subtracting all paused intervals for seamless playback. */
    @Synchronized
    fun adjustPtsUs(rawMonotonicUs: Long): Long {
        val pausedUs = accumulatedPausedNs / 1000L
        val startUs = startMonotonicNs / 1000L
        return (rawMonotonicUs - startUs - pausedUs).coerceAtLeast(0L)
    }

    /** Active recorded duration excluding paused time, in milliseconds. */
    fun activeDurationMs(nowMonotonicNs: Long = System.nanoTime()): Long {
        if (transportState == VideoRecordTransportState.IDLE) return 0L
        val effectiveEnd = if (transportState == VideoRecordTransportState.PAUSED) pauseEnteredNs else nowMonotonicNs
        val activeNs = (effectiveEnd - startMonotonicNs - accumulatedPausedNs).coerceAtLeast(0L)
        return activeNs / 1_000_000L
    }

    /** Inserts a labeled Timeline Marker at the exact current active recording timestamp & SMPTE TC. */
    fun addMarker(label: String = "", nowMonotonicNs: Long = System.nanoTime()): TimelineMarker? {
        if (transportState != VideoRecordTransportState.RECORDING && transportState != VideoRecordTransportState.PAUSED) {
            return null
        }
        val tsMs = activeDurationMs(nowMonotonicNs)
        val frameNum = ((tsMs / 1000.0) * fps.coerceAtLeast(1)).roundToLong()
        val tc = formatSimpleTimecode(frameNum, fps, dropFrame)
        val idx = markers.size + 1
        val finalLabel = label.ifBlank { "Marker $idx" }
        val marker = TimelineMarker(idx, tsMs, tc, finalLabel)
        markers.add(marker)
        return marker
    }

    fun getMarkers(): List<TimelineMarker> = markers.toList()

    fun exportMarkersMetadataJson(): String = Json.encodeToString(markers.toList())

    companion object {
        fun formatSimpleTimecode(frameNumber: Long, nominalFps: Int, dropFrame: Boolean): String {
            val fps = nominalFps.coerceAtLeast(1).toLong()
            val sep = if (dropFrame) ";" else ":"
            val totalSec = frameNumber.coerceAtLeast(0L) / fps
            val ff = frameNumber.coerceAtLeast(0L) % fps
            val ss = totalSec % 60L
            val mm = (totalSec / 60L) % 60L
            val hh = (totalSec / 3600L) % 24L
            return "%02d:%02d:%02d%s%02d".format(hh, mm, ss, sep, ff)
        }
    }
}
