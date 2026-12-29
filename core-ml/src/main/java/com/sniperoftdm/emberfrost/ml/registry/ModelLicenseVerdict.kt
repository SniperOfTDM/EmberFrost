package com.sniperoftdm.emberfrost.ml.registry

enum class ModelLicenseStatus {
    APPROVED,
    REJECTED_RESEARCH_ONLY,
    REJECTED_UNLISTED_LICENSE,
    REJECTED_MISSING_LICENSE
}

data class ModelLicenseVerdict(
    val status: ModelLicenseStatus,
    val spdxLicense: String,
    val reason: String
) {
    val isApproved: Boolean get() = status == ModelLicenseStatus.APPROVED
}
