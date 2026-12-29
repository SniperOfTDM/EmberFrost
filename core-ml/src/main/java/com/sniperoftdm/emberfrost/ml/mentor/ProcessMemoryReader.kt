package com.sniperoftdm.emberfrost.ml.mentor

import java.io.File

data class ProcessMemorySnapshot(
    val currentRssKb: Long,
    val peakRssHwmKb: Long
)

/**
 * Reads measured process RSS (VmRSS) and Peak RSS (VmHWM) from /proc/self/status on Android/Linux.
 * Returns zeros cleanly on non-Linux hosts (e.g., Windows JVM tests) without fabricating numbers.
 */
object ProcessMemoryReader {

    fun readCurrentProcess(): ProcessMemorySnapshot {
        val statusFile = File("/proc/self/status")
        if (!statusFile.exists() || !statusFile.canRead()) {
            return ProcessMemorySnapshot(0L, 0L)
        }
        return parseProcStatus(runCatching { statusFile.readText() }.getOrDefault(""))
    }

    fun parseProcStatus(statusText: String): ProcessMemorySnapshot {
        var rssKb = 0L
        var hwmKb = 0L
        for (line in statusText.lineSequence()) {
            when {
                line.startsWith("VmRSS:") -> rssKb = extractLeadingLong(line.substringAfter("VmRSS:"))
                line.startsWith("VmHWM:") -> hwmKb = extractLeadingLong(line.substringAfter("VmHWM:"))
            }
        }
        return ProcessMemorySnapshot(rssKb, hwmKb)
    }

    private fun extractLeadingLong(raw: String): Long {
        val token = raw.trim().split(' ', '\t').firstOrNull() ?: return 0L
        return token.toLongOrNull() ?: 0L
    }
}
