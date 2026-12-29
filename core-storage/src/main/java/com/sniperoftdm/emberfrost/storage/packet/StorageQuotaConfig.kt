package com.sniperoftdm.emberfrost.storage.packet

/**
 * A2 configurable storage quota thresholds for RAW16 burst staging.
 * Reference math: 12.5 MP RAW16 = ~25 MB/frame; 16-frame burst = ~400 MB uncompressed.
 */
data class StorageQuotaConfig(
    val minFreeReserveBytes: Long = 2L * 1024L * 1024L * 1024L,    // 2 GiB hard floor
    val warnFreeThresholdBytes: Long = 4L * 1024L * 1024L * 1024L, // 4 GiB warning threshold
    val maxQueuedStagingBytes: Long = 4L * 1024L * 1024L * 1024L   // 4 GiB max queued RAW staging
) {
    init {
        require(minFreeReserveBytes >= 0L) { "Reserve bytes must be non-negative" }
        require(warnFreeThresholdBytes >= minFreeReserveBytes) { "Warn threshold must be >= reserve" }
        require(maxQueuedStagingBytes > 0L) { "Max queued staging bytes must be positive" }
    }
}
