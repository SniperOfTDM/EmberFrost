package com.sniperoftdm.emberfrost.storage.integrity

import android.os.Build
import java.io.File

/**
 * P1 Trust Rule: detects root/unlocked-bootloader/software-key indicators and flags
 * any affected proof as LOWER_TRUST.
 */
object TrustEnvironmentChecker {

    private val SU_PATHS = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/su/bin/su",
        "/data/local/xbin/su",
        "/data/local/bin/su"
    )

    fun evaluate(snapshot: TrustEnvironmentSnapshot): TrustEvaluation {
        val warnings = mutableListOf<TrustWarning>()

        if (snapshot.buildTags?.contains("test-keys", ignoreCase = true) == true) {
            warnings += TrustWarning.TEST_KEYS_BUILD
        }
        if (snapshot.suBinaryDetected) {
            warnings += TrustWarning.SU_BINARY_PRESENT
        }
        if (snapshot.flashLocked == "0") {
            warnings += TrustWarning.UNLOCKED_BOOTLOADER
        }
        val vbs = snapshot.verifiedBootState?.lowercase()
        if (vbs != null && vbs.isNotBlank() && vbs != "green") {
            warnings += TrustWarning.VERIFIED_BOOT_NOT_GREEN
        }
        if (snapshot.debuggableProperty == "1") {
            warnings += TrustWarning.DEBUGGABLE_DEVICE
        }
        if (!snapshot.keystoreHardwareBacked) {
            warnings += TrustWarning.KEY_NOT_HARDWARE_BACKED
        }

        val level = if (warnings.isEmpty()) TrustLevel.HARDWARE_BACKED else TrustLevel.LOWER_TRUST
        return TrustEvaluation(level, warnings)
    }

    fun inspectCurrentAndroidDevice(keystoreHardwareBacked: Boolean): TrustEvaluation {
        val suExists = SU_PATHS.any { path -> runCatching { File(path).exists() }.getOrDefault(false) }
        val snapshot = TrustEnvironmentSnapshot(
            buildTags = Build.TAGS,
            suBinaryDetected = suExists,
            verifiedBootState = readSystemProperty("ro.boot.verifiedbootstate"),
            flashLocked = readSystemProperty("ro.boot.flash.locked"),
            debuggableProperty = readSystemProperty("ro.debuggable"),
            keystoreHardwareBacked = keystoreHardwareBacked
        )
        return evaluate(snapshot)
    }

    private fun readSystemProperty(key: String): String? = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        val get = cls.getMethod("get", String::class.java, String::class.java)
        (get.invoke(null, key, "") as? String)?.ifBlank { null }
    }.getOrNull()
}
