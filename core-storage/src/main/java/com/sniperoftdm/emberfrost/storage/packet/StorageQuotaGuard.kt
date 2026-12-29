package com.sniperoftdm.emberfrost.storage.packet

import java.io.File

/**
 * A2 Disk Quota Guard: blocks or warns before staging RAW16 bursts if free disk space
 * would drop below reserve or queued raw_staging/ usage exceeds the configured quota.
 */
class StorageQuotaGuard(
    private val config: StorageQuotaConfig = StorageQuotaConfig()
) {
    fun estimateRaw16BurstBytes(widthPx: Int, heightPx: Int, frameCount: Int): Long {
        require(widthPx > 0 && heightPx > 0 && frameCount > 0) {
            "Burst parameters must be positive: ${widthPx}x$heightPx x $frameCount"
        }
        return widthPx.toLong() * heightPx.toLong() * 2L * frameCount.toLong()
    }

    fun evaluate(
        estimatedBurstBytes: Long,
        currentQueuedStagingBytes: Long,
        availableSpaceBytes: Long
    ): StorageQuotaDecision {
        val projectedFree = availableSpaceBytes - estimatedBurstBytes
        val projectedQueued = currentQueuedStagingBytes + estimatedBurstBytes

        return when {
            projectedFree < config.minFreeReserveBytes -> StorageQuotaDecision(
                status = StorageQuotaStatus.BLOCKED_QUOTA_EXCEEDED,
                estimatedBurstBytes = estimatedBurstBytes,
                currentQueuedStagingBytes = currentQueuedStagingBytes,
                availableSpaceBytes = availableSpaceBytes,
                reason = "Blocked: burst requires ${toMb(estimatedBurstBytes)} MB, " +
                    "leaving ${toMb(projectedFree)} MB below ${toMb(config.minFreeReserveBytes)} MB reserve"
            )
            projectedQueued > config.maxQueuedStagingBytes -> StorageQuotaDecision(
                status = StorageQuotaStatus.BLOCKED_QUOTA_EXCEEDED,
                estimatedBurstBytes = estimatedBurstBytes,
                currentQueuedStagingBytes = currentQueuedStagingBytes,
                availableSpaceBytes = availableSpaceBytes,
                reason = "Blocked: queued RAW staging (${toMb(projectedQueued)} MB) " +
                    "exceeds quota (${toMb(config.maxQueuedStagingBytes)} MB)"
            )
            projectedFree < config.warnFreeThresholdBytes -> StorageQuotaDecision(
                status = StorageQuotaStatus.WARN_LOW_SPACE,
                estimatedBurstBytes = estimatedBurstBytes,
                currentQueuedStagingBytes = currentQueuedStagingBytes,
                availableSpaceBytes = availableSpaceBytes,
                reason = "Low storage warning: ${toMb(projectedFree)} MB will remain after burst"
            )
            else -> StorageQuotaDecision(
                status = StorageQuotaStatus.ALLOWED,
                estimatedBurstBytes = estimatedBurstBytes,
                currentQueuedStagingBytes = currentQueuedStagingBytes,
                availableSpaceBytes = availableSpaceBytes,
                reason = "Storage quota satisfied"
            )
        }
    }

    fun evaluateForRoot(
        scenesRoot: File,
        widthPx: Int,
        heightPx: Int,
        frameCount: Int
    ): StorageQuotaDecision {
        val burstBytes = estimateRaw16BurstBytes(widthPx, heightPx, frameCount)
        val queuedBytes = computeTotalStagedBytes(scenesRoot)
        val availableBytes = if (scenesRoot.exists()) scenesRoot.usableSpace else (scenesRoot.parentFile?.usableSpace ?: 0L)
        return evaluate(burstBytes, queuedBytes, availableBytes)
    }

    fun computeTotalStagedBytes(scenesRoot: File): Long {
        if (!scenesRoot.exists() || !scenesRoot.isDirectory) return 0L
        return scenesRoot.listFiles { f -> f.isDirectory }
            ?.sumOf { dir -> RawStagingManager.stagedBytes(dir) }
            ?: 0L
    }

    private fun toMb(bytes: Long): Long = bytes / (1024L * 1024L)
}
