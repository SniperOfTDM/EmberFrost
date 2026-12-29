package com.sniperoftdm.emberfrost.storage.integrity

/**
 * Snapshot of device integrity indicators evaluated before signing a capture record.
 */
data class TrustEnvironmentSnapshot(
    val buildTags: String?,
    val suBinaryDetected: Boolean,
    val verifiedBootState: String?,
    val flashLocked: String?,
    val debuggableProperty: String?,
    val keystoreHardwareBacked: Boolean
)

data class TrustEvaluation(
    val trustLevel: TrustLevel,
    val warnings: List<TrustWarning>
)
