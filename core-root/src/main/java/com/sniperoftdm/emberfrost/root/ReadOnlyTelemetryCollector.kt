package com.sniperoftdm.emberfrost.root

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import java.io.File

enum class DarkroomThermalAction(val label: String) {
    FULL_SPEED("Normal (Full Speed)"),
    THROTTLE_WORKLOAD("Warm (Throttled Tiling)"),
    PAUSE_QUEUE("Hot (Darkroom Queue Paused)")
}

/**
 * R7 Read-Only Hardware Telemetry Snapshot.
 * Any metric unavailable on a given Android device is strictly NULL and hidden in UI.
 */
data class HardwareTelemetrySnapshot(
    val socTempCelsius: Float? = null,
    val batteryTempCelsius: Float? = null,
    val batteryCurrentMa: Int? = null,
    val cpuFreqMhz: Int? = null,
    val gpuFreqMhz: Int? = null,
    val ddrFreqMhz: Int? = null,
    val freeRamMb: Long? = null,
    val totalRamMb: Long? = null,
    val thermalAction: DarkroomThermalAction = DarkroomThermalAction.FULL_SPEED,
    val thermalStatusLabel: String = "Nominal"
) {
    fun visibleMetricPills(): List<Pair<String, String>> = buildList {
        socTempCelsius?.let { add("SoC" to "%.1f°C".format(it)) }
        batteryTempCelsius?.let { add("BAT" to "%.1f°C".format(it)) }
        batteryCurrentMa?.let { add("CUR" to "${it}mA") }
        cpuFreqMhz?.let { add("CPU" to "${it}MHz") }
        gpuFreqMhz?.let { add("GPU" to "${it}MHz") }
        ddrFreqMhz?.let { add("DDR" to "${it}MHz") }
        freeRamMb?.let { add("FREE" to "${it}MB") }
    }
}

/**
 * R4 (Read-Only Safe Thermal Throttling — Thermal Override REMOVED) +
 * R7 (Read-Only Hardware Telemetry Strip) requiring ZERO root access.
 */
object ReadOnlyTelemetryCollector {

    fun classifyThermalStatus(androidThermalStatus: Int): Pair<DarkroomThermalAction, String> =
        when (androidThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> DarkroomThermalAction.FULL_SPEED to "Nominal"
            PowerManager.THERMAL_STATUS_LIGHT -> DarkroomThermalAction.FULL_SPEED to "Light"
            PowerManager.THERMAL_STATUS_MODERATE -> DarkroomThermalAction.THROTTLE_WORKLOAD to "Moderate"
            PowerManager.THERMAL_STATUS_SEVERE -> DarkroomThermalAction.PAUSE_QUEUE to "Severe"
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN -> DarkroomThermalAction.PAUSE_QUEUE to "Critical"
            else -> DarkroomThermalAction.FULL_SPEED to "Nominal"
        }

    fun sample(context: Context): HardwareTelemetrySnapshot {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val (thermalAction, thermalLabel) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null) {
            classifyThermalStatus(powerManager.currentThermalStatus)
        } else {
            DarkroomThermalAction.FULL_SPEED to "Nominal"
        }

        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val (freeMb, totalMb) = if (activityManager != null) {
            activityManager.getMemoryInfo(memInfo)
            Pair(memInfo.availMem / (1024L * 1024L), memInfo.totalMem / (1024L * 1024L))
        } else Pair(null, null)

        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val currentUa = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val currentMa = if (currentUa != null && currentUa != Int.MIN_VALUE && currentUa != 0) {
            currentUa / 1000
        } else null

        val socTemp = readFirstThermalCelsius(listOf("soc", "cpu", "tsens", "ap"))
        val batTemp = readFirstThermalCelsius(listOf("battery", "batt"))
        val cpuMhz = readSysfsLong("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq")?.let { (it / 1000L).toInt() }
        val gpuMhz = readFirstExistingMhz(
            listOf(
                "/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq" to 1_000_000L,
                "/sys/class/misc/mali0/device/devfreq/cur_freq" to 1_000_000L
            )
        )
        val ddrMhz = readDdrCurFreqMhz()

        return HardwareTelemetrySnapshot(
            socTempCelsius = socTemp,
            batteryTempCelsius = batTemp,
            batteryCurrentMa = currentMa,
            cpuFreqMhz = cpuMhz,
            gpuFreqMhz = gpuMhz,
            ddrFreqMhz = ddrMhz,
            freeRamMb = freeMb,
            totalRamMb = totalMb,
            thermalAction = thermalAction,
            thermalStatusLabel = thermalLabel
        )
    }

    private fun readFirstThermalCelsius(typeKeywords: List<String>): Float? {
        val thermalRoot = File("/sys/class/thermal")
        val zones = thermalRoot.listFiles { f -> f.isDirectory && f.name.startsWith("thermal_zone") } ?: return null
        for (zone in zones) {
            val type = runCatching { File(zone, "type").readText().trim().lowercase() }.getOrNull() ?: continue
            if (typeKeywords.any { type.contains(it) }) {
                val raw = readSysfsLong(File(zone, "temp").absolutePath) ?: continue
                val c = if (raw > 1000L) raw / 1000.0f else raw.toFloat()
                if (c in 5.0f..115.0f) return c
            }
        }
        return null
    }

    private fun readDdrCurFreqMhz(): Int? {
        val devfreq = File("/sys/class/devfreq")
        val dirs = devfreq.listFiles { f ->
            f.isDirectory && (f.name.contains("ddr", true) || f.name.contains("bimc", true))
        } ?: return null
        for (d in dirs) {
            val hz = readSysfsLong(File(d, "cur_freq").absolutePath) ?: continue
            val mhz = if (hz > 100_000_000L) (hz / 1_000_000L).toInt() else (hz / 1000L).toInt()
            if (mhz in 100..10000) return mhz
        }
        return null
    }

    private fun readFirstExistingMhz(candidates: List<Pair<String, Long>>): Int? {
        for ((path, divisor) in candidates) {
            val raw = readSysfsLong(path) ?: continue
            val mhz = (raw / divisor).toInt()
            if (mhz in 50..5000) return mhz
        }
        return null
    }

    private fun readSysfsLong(path: String): Long? =
        runCatching { File(path).takeIf { it.canRead() }?.readText()?.trim()?.toLongOrNull() }.getOrNull()
}
