package com.sniperoftdm.emberfrost.root

import java.io.File

data class DdrDevfreqNode(
    val nodeName: String,
    val minFreqPath: String,
    val curFreqPath: String,
    val availableFrequenciesHz: List<Long>,
    val currentMinFreqHz: Long
)

data class DdrPinSession(
    val node: DdrDevfreqNode,
    val originalMinFreqHz: Long,
    val pinnedFreqHz: Long,
    val watchdogScriptPath: String
)

/**
 * R1 Optional DDR Factory-Frequency Pinning (OFF by default, allowlisted, NO overclocking).
 *
 * Step 1: Read-only discovery of devfreq DDR nodes and their kernel-advertised available_frequencies.
 * Step 2: Only accepts a frequency explicitly listed in available_frequencies (zero overclocking).
 * Step 3: Spawns an independent background watchdog that restores original min_freq automatically
 *         if the app exits cleanly OR crashes unexpectedly.
 */
class DdrFrequencyGovernor(
    private val shell: RootShellExecutor
) {
    fun discoverReadOnly(devfreqRoot: File = File("/sys/class/devfreq")): List<DdrDevfreqNode> {
        if (!devfreqRoot.exists() || !devfreqRoot.isDirectory) return emptyList()
        val found = mutableListOf<DdrDevfreqNode>()

        val dirs = devfreqRoot.listFiles()?.filter { it.isDirectory }.orEmpty()
        for (dir in dirs) {
            val lower = dir.name.lowercase()
            if (!lower.contains("ddr") && !lower.contains("bimc") && !lower.contains("llcc") && !lower.contains("memlat")) {
                continue
            }
            val availFile = File(dir, "available_frequencies")
            val minFile = File(dir, "min_freq")
            val curFile = File(dir, "cur_freq")
            if (!availFile.exists() || !minFile.exists()) continue

            val availList = parseFrequencies(runCatching { availFile.readText() }.getOrDefault(""))
            if (availList.isEmpty()) continue
            val currentMin = runCatching { minFile.readText().trim().toLong() }.getOrDefault(availList.first())

            found.add(
                DdrDevfreqNode(
                    nodeName = dir.name,
                    minFreqPath = minFile.absolutePath,
                    curFreqPath = curFile.absolutePath,
                    availableFrequenciesHz = availList,
                    currentMinFreqHz = currentMin
                )
            )
        }
        return found
    }

    /**
     * Pins DDR min_freq strictly to a factory-advertised frequency from [node.availableFrequenciesHz].
     * Rejects non-advertised values (zero overclocking) and non-allowlisted paths.
     */
    fun pinToFactoryFrequency(
        node: DdrDevfreqNode,
        targetFrequencyHz: Long,
        settings: RootTurboSettings,
        appPid: Int,
        watchdogDir: File
    ): DdrPinSession? {
        if (!settings.masterOptInEnabled || !settings.enableDdrFactoryPinningR1) return null
        if (!RootPathAllowlist.isAllowedDdrWritePath(node.minFreqPath)) return null
        if (RootPathAllowlist.isThermalWriteForbidden(node.minFreqPath)) return null
        if (targetFrequencyHz !in node.availableFrequenciesHz) {
            throw IllegalArgumentException(
                "Refusing non-factory DDR frequency $targetFrequencyHz Hz (overclocking strictly prohibited)"
            )
        }

        val writeCmd = "echo $targetFrequencyHz > ${node.minFreqPath}"
        val res = shell.execAllowlistedRoot(writeCmd)
        if (!res.isSuccess) return null

        // Persist independent watchdog restoration command so a crash always restores original DDR freq
        watchdogDir.mkdirs()
        val watchdogFile = File(watchdogDir, "ef_ddr_restore_${node.nodeName}.sh")
        val watchdogScript = """
            #!/system/bin/sh
            while kill -0 $appPid 2>/dev/null; do sleep 1; done
            echo ${node.currentMinFreqHz} > ${node.minFreqPath}
        """.trimIndent()
        watchdogFile.writeText(watchdogScript)
        shell.execAllowlistedRoot("sh ${watchdogFile.absolutePath} >/dev/null 2>&1 &")

        return DdrPinSession(
            node = node,
            originalMinFreqHz = node.currentMinFreqHz,
            pinnedFreqHz = targetFrequencyHz,
            watchdogScriptPath = watchdogFile.absolutePath
        )
    }

    fun restoreOriginalFrequency(session: DdrPinSession): Boolean {
        if (!RootPathAllowlist.isAllowedDdrWritePath(session.node.minFreqPath)) return false
        val res = shell.execAllowlistedRoot("echo ${session.originalMinFreqHz} > ${session.node.minFreqPath}")
        runCatching { File(session.watchdogScriptPath).delete() }
        return res.isSuccess
    }

    companion object {
        fun parseFrequencies(rawText: String): List<Long> =
            rawText.trim()
                .split(Regex("\\s+"))
                .mapNotNull { it.toLongOrNull() }
                .filter { it > 0L }
                .distinct()
                .sorted()
    }
}

/**
 * R2 Optional Auxiliary Camera Package Whitelist (resetprop, OFF by default, reversible).
 */
class AuxLensWhitelistHelper(
    private val shell: RootShellExecutor
) {
    fun readCurrentWhitelist(propKey: String = DEFAULT_PROP_KEY): String {
        if (!RootPathAllowlist.isAllowedResetpropKey(propKey)) return ""
        return shell.execReadOnly("getprop $propKey").stdout
    }

    fun appendPackageIfAllowed(
        settings: RootTurboSettings,
        packageName: String = "com.sniperoftdm.emberfrost",
        propKey: String = DEFAULT_PROP_KEY
    ): Pair<Boolean, String> {
        if (!settings.masterOptInEnabled || !settings.enableAuxLensResetpropR2) {
            return Pair(false, "Opt-in disabled")
        }
        if (!RootPathAllowlist.isAllowedResetpropKey(propKey)) {
            return Pair(false, "Property key rejected by allowlist")
        }
        val current = readCurrentWhitelist(propKey)
        val entries = current.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        if (packageName in entries) return Pair(true, current)
        entries.add(packageName)
        val updated = entries.joinToString(",")
        val res = shell.execAllowlistedRoot("resetprop $propKey \"$updated\"")
        return Pair(res.isSuccess, if (res.isSuccess) updated else res.stderr)
    }

    fun restoreWhitelist(previousValue: String, propKey: String = DEFAULT_PROP_KEY): Boolean {
        if (!RootPathAllowlist.isAllowedResetpropKey(propKey)) return false
        return shell.execAllowlistedRoot("resetprop $propKey \"$previousValue\"").isSuccess
    }

    companion object {
        const val DEFAULT_PROP_KEY = "vendor.camera.aux.packagelist"
    }
}

/**
 * R3 Active-Capture-Only Thread Priority Elevation (SCHED_FIFO).
 *
 * Strictly restricted to Camera2 capture and IMU threads ONLY while actively capturing a burst.
 * NEVER applied to alignment, ML, or compute workers; always reverts to SCHED_OTHER on exit.
 */
class CaptureThreadPriorityBridge(
    private val shell: RootShellExecutor
) {
    enum class ThreadRole { CAMERA2_CAPTURE, IMU_SENSOR, COMPUTE_WORKER, ML_WORKER }

    fun elevateDuringActiveCapture(
        tid: Int,
        role: ThreadRole,
        settings: RootTurboSettings,
        fifoPriority: Int = 10
    ): Boolean {
        if (!settings.masterOptInEnabled || !settings.enableActiveCaptureFifoR3) return false
        if (role != ThreadRole.CAMERA2_CAPTURE && role != ThreadRole.IMU_SENSOR) {
            return false // Hard policy: NEVER elevate alignment/compute/ML workers
        }
        if (tid <= 0) return false
        val safePrio = fifoPriority.coerceIn(1, 20)
        return shell.execAllowlistedRoot("chrt -f -p $safePrio $tid").isSuccess
    }

    fun revertToNormalPriority(tid: Int): Boolean {
        if (tid <= 0) return false
        return shell.execAllowlistedRoot("chrt -o -p 0 $tid").isSuccess
    }
}
