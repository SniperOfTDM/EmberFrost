package com.sniperoftdm.emberfrost.storage.packet

enum class StorageQuotaStatus {
    ALLOWED,
    WARN_LOW_SPACE,
    BLOCKED_QUOTA_EXCEEDED
}

data class StorageQuotaDecision(
    val status: StorageQuotaStatus,
    val estimatedBurstBytes: Long,
    val currentQueuedStagingBytes: Long,
    val availableSpaceBytes: Long,
    val reason: String
) {
    val isAllowed: Boolean get() = status != StorageQuotaStatus.BLOCKED_QUOTA_EXCEEDED
}
