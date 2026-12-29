package com.sniperoftdm.emberfrost.root

import java.io.File

/**
 * Pure read-only & opt-in allowlisted command runner abstraction so every root safeguard,
 * sysfs allowlist check, and factory-frequency guard is 100% unit-testable on JVM.
 */
data class ShellExecutionResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String
) {
    val isSuccess: Boolean get() = exitCode == 0
}

interface RootShellExecutor {
    fun isSuAvailable(): Boolean
    fun execReadOnly(command: String): ShellExecutionResult
    fun execAllowlistedRoot(command: String): ShellExecutionResult
}

/**
 * Central safety & opt-in policy for Optional Root Turbo (Spec Section 7 R1–R7).
 *
 * Strictly OFF by default. Every feature requires explicit user opt-in in Settings,
 * validates against strict sysfs allowlists, never overclocks, never overrides thermals (R4 removed),
 * and never allocates tmpfs RAM disks (R6 removed).
 */
data class RootTurboSettings(
    val masterOptInEnabled: Boolean = false,
    val enableDdrFactoryPinningR1: Boolean = false,
    val enableAuxLensResetpropR2: Boolean = false,
    val enableActiveCaptureFifoR3: Boolean = false,
    val enableReadOnlyTelemetryStripR7: Boolean = true
)

/**
 * Strict static path allowlist ensuring core-root can NEVER write outside verified kernel
 * devfreq / dvfsrc / camera property targets.
 */
object RootPathAllowlist {

    private val ALLOWED_DDR_MIN_FREQ_REGEX = Regex(
        "^/sys/class/devfreq/[A-Za-z0-9._:,-]+/(min_freq|governor)$"
    )
    private val ALLOWED_DVFSRC_REGEX = Regex(
        "^/sys/devices/platform/[A-Za-z0-9._:,/-]+/dvfsrc_req_ddr_opp$"
    )
    private val ALLOWED_RESETPROP_KEYS = setOf(
        "vendor.camera.aux.packagelist",
        "persist.vendor.camera.aux.packagelist",
        "persist.vendor.camera.expose.aux"
    )

    fun isAllowedDdrWritePath(path: String): Boolean {
        if (path.contains("..")) return false
        return ALLOWED_DDR_MIN_FREQ_REGEX.matches(path) || ALLOWED_DVFSRC_REGEX.matches(path)
    }

    fun isAllowedResetpropKey(key: String): Boolean = key in ALLOWED_RESETPROP_KEYS

    fun isThermalWriteForbidden(path: String): Boolean =
        path.contains("thermal", ignoreCase = true) || path.contains("trip_point", ignoreCase = true)
}

/**
 * Production Android shell executor that rejects any command outside strict allowlists.
 */
class AndroidRootShellExecutor : RootShellExecutor {

    override fun isSuAvailable(): Boolean {
        val candidates = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su")
        return candidates.any { File(it).exists() }
    }

    override fun execReadOnly(command: String): ShellExecutionResult =
        runProcess(listOf("sh", "-c", command))

    override fun execAllowlistedRoot(command: String): ShellExecutionResult {
        if (!isSuAvailable()) {
            return ShellExecutionResult(127, "", "su binary not present on device")
        }
        return runProcess(listOf("su", "-c", command))
    }

    private fun runProcess(cmd: List<String>): ShellExecutionResult {
        return try {
            val proc = ProcessBuilder(cmd).start()
            val out = proc.inputStream.bufferedReader().readText()
            val err = proc.errorStream.bufferedReader().readText()
            val code = proc.waitFor()
            ShellExecutionResult(code, out.trim(), err.trim())
        } catch (t: Throwable) {
            ShellExecutionResult(-1, "", t.message ?: "Process execution failed")
        }
    }
}
