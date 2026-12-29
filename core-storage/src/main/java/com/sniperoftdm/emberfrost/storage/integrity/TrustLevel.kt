package com.sniperoftdm.emberfrost.storage.integrity

import kotlinx.serialization.Serializable

/**
 * P1 Trust Level: flags LOWER_TRUST whenever root, unlocked bootloader, or software-only
 * key storage indicators are present.
 */
@Serializable
enum class TrustLevel {
    HARDWARE_BACKED,
    LOWER_TRUST
}

@Serializable
enum class TrustWarning {
    TEST_KEYS_BUILD,
    SU_BINARY_PRESENT,
    UNLOCKED_BOOTLOADER,
    VERIFIED_BOOT_NOT_GREEN,
    DEBUGGABLE_DEVICE,
    KEY_NOT_HARDWARE_BACKED
}
