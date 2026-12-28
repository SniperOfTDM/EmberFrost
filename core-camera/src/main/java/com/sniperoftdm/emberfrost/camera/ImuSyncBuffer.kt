package com.sniperoftdm.emberfrost.camera

import kotlin.math.abs
import kotlin.math.sqrt

data class ImuGyroSample(
    val timestampNs: Long,
    val wx: Double,
    val wy: Double,
    val wz: Double
)

enum class TimestampSyncMode {
    REALTIME_DIRECT,
    ESTIMATED_OFFSET,
    DISABLED_UNRELIABLE
}

/**
 * P2: Thread-safe Gyroscope Ring Buffer & Camera2/IMU Timestamp Sync Guard.
 *
 * When SENSOR_INFO_TIMESTAMP_SOURCE == REALTIME, camera timestamps match
 * SensorEvent.timestamp (CLOCK_BOOTTIME) directly.
 * When UNKNOWN, estimates dynamic clock offset delta_t and disables exact
 * sub-ms gyro sync if jitter exceeds [MAX_OFFSET_JITTER_NS].
 */
class ImuSyncBuffer(
    private val capacity: Int = 2048,
    private val isRealtimeCameraClock: Boolean = true
) {
    private val lock = Any()
    private val timestamps = LongArray(capacity)
    private val wxArr = DoubleArray(capacity)
    private val wyArr = DoubleArray(capacity)
    private val wzArr = DoubleArray(capacity)
    private var writePos = 0
    private var count = 0

    // Dynamic offset estimation for UNKNOWN timestamp source: imuTs ~ cameraTs + estimatedOffsetNs
    private var estimatedOffsetNs: Double = 0.0
    private var offsetInitialized: Boolean = false
    private var offsetJitterEmaNs: Double = 0.0

    @Volatile
    var syncMode: TimestampSyncMode = if (isRealtimeCameraClock) {
        TimestampSyncMode.REALTIME_DIRECT
    } else {
        TimestampSyncMode.ESTIMATED_OFFSET
    }
        private set

    fun pushGyro(timestampNs: Long, wx: Double, wy: Double, wz: Double) {
        synchronized(lock) {
            timestamps[writePos] = timestampNs
            wxArr[writePos] = wx
            wyArr[writePos] = wy
            wzArr[writePos] = wz
            writePos = (writePos + 1) % capacity
            if (count < capacity) count++
        }
    }

    /**
     * Feeds a paired (cameraFrameTimestampNs, arrivalBootTimeNs) observation when
     * SENSOR_INFO_TIMESTAMP_SOURCE != REALTIME to track clock offset & jitter.
     */
    fun observeCameraClockPair(cameraTimestampNs: Long, bootTimeNs: Long) {
        if (isRealtimeCameraClock) {
            syncMode = TimestampSyncMode.REALTIME_DIRECT
            return
        }
        val measuredOffset = (bootTimeNs - cameraTimestampNs).toDouble()
        synchronized(lock) {
            if (!offsetInitialized) {
                estimatedOffsetNs = measuredOffset
                offsetJitterEmaNs = 0.0
                offsetInitialized = true
            } else {
                val residual = abs(measuredOffset - estimatedOffsetNs)
                offsetJitterEmaNs = 0.85 * offsetJitterEmaNs + 0.15 * residual
                estimatedOffsetNs = 0.90 * estimatedOffsetNs + 0.10 * measuredOffset
            }
            syncMode = if (offsetJitterEmaNs > MAX_OFFSET_JITTER_NS) {
                TimestampSyncMode.DISABLED_UNRELIABLE
            } else {
                TimestampSyncMode.ESTIMATED_OFFSET
            }
        }
    }

    fun cameraToImuTimestampNs(cameraTimestampNs: Long): Long? {
        synchronized(lock) {
            return when (syncMode) {
                TimestampSyncMode.REALTIME_DIRECT -> cameraTimestampNs
                TimestampSyncMode.ESTIMATED_OFFSET -> {
                    if (!offsetInitialized) null else cameraTimestampNs + estimatedOffsetNs.toLong()
                }
                TimestampSyncMode.DISABLED_UNRELIABLE -> null
            }
        }
    }

    /**
     * Extracts sorted gyro samples in [tStartNs, tEndNs] packed as [t_sec, wx, wy, wz, ...]
     * for direct JNI handoff to EmberfrostNative.
     */
    fun snapshotFlatSeconds(tStartNs: Long, tEndNs: Long): DoubleArray {
        val list = snapshotRange(tStartNs, tEndNs)
        val out = DoubleArray(list.size * 4)
        for (i in list.indices) {
            val s = list[i]
            val base = i * 4
            out[base + 0] = s.timestampNs * 1e-9
            out[base + 1] = s.wx
            out[base + 2] = s.wy
            out[base + 3] = s.wz
        }
        return out
    }

    fun snapshotRange(tStartNs: Long, tEndNs: Long): List<ImuGyroSample> {
        synchronized(lock) {
            if (count == 0) return emptyList()
            val result = ArrayList<ImuGyroSample>(64)
            val startIdx = if (count < capacity) 0 else writePos
            for (i in 0 until count) {
                val idx = (startIdx + i) % capacity
                val ts = timestamps[idx]
                if (ts in tStartNs..tEndNs) {
                    result.add(ImuGyroSample(ts, wxArr[idx], wyArr[idx], wzArr[idx]))
                }
            }
            return result
        }
    }

    /**
     * M1: Handheld angular shake rate omega_rms = sqrt(mean(wx^2 + wy^2 + wz^2)) over recent window.
     */
    fun recentOmegaRms(windowNs: Long = 200_000_000L): Double {
        synchronized(lock) {
            if (count == 0) return 0.0
            val latestIdx = (writePos - 1 + capacity) % capacity
            val latestTs = timestamps[latestIdx]
            val minTs = latestTs - windowNs
            var sumSq = 0.0
            var n = 0
            val startIdx = if (count < capacity) 0 else writePos
            for (i in 0 until count) {
                val idx = (startIdx + i) % capacity
                if (timestamps[idx] >= minTs) {
                    val wx = wxArr[idx]
                    val wy = wyArr[idx]
                    val wz = wzArr[idx]
                    sumSq += wx * wx + wy * wy + wz * wz
                    n++
                }
            }
            return if (n > 0) sqrt(sumSq / n.toDouble()) else 0.0
        }
    }

    /**
     * N6: Trapezoidal frame shake integral theta_frame = integral ||w(t)|| dt (radians).
     */
    fun integrateShakeAngleRad(tStartNs: Long, tEndNs: Long): Double {
        val samples = snapshotRange(tStartNs, tEndNs)
        if (samples.size < 2) {
            if (samples.size == 1 && tEndNs > tStartNs) {
                val s = samples[0]
                return sqrt(s.wx * s.wx + s.wy * s.wy + s.wz * s.wz) * ((tEndNs - tStartNs) * 1e-9)
            }
            return 0.0
        }
        var total = 0.0
        for (i in 1 until samples.size) {
            val a = samples[i - 1]
            val b = samples[i]
            val dt = (b.timestampNs - a.timestampNs) * 1e-9
            if (dt > 0.0) {
                val ma = sqrt(a.wx * a.wx + a.wy * a.wy + a.wz * a.wz)
                val mb = sqrt(b.wx * b.wx + b.wy * b.wy + b.wz * b.wz)
                total += 0.5 * (ma + mb) * dt
            }
        }
        return total
    }

    companion object {
        // 5 ms jitter threshold above which UNKNOWN clock sync is unsafe for sub-ms rolling shutter
        private const val MAX_OFFSET_JITTER_NS = 5_000_000.0
    }
}
