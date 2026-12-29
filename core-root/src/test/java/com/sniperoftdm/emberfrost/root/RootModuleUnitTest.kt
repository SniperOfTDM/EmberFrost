package com.sniperoftdm.emberfrost.root

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RootModuleUnitTest {

    @Rule
    @JvmField
    val tmpFolder = TemporaryFolder()

    private class RecordingShell(var available: Boolean = true) : RootShellExecutor {
        val rootCommands = mutableListOf<String>()
        val readOnlyOutputs = mutableMapOf<String, String>()

        override fun isSuAvailable(): Boolean = available

        override fun execReadOnly(command: String): ShellExecutionResult =
            ShellExecutionResult(0, readOnlyOutputs[command] ?: "", "")

        override fun execAllowlistedRoot(command: String): ShellExecutionResult {
            rootCommands.add(command)
            return ShellExecutionResult(0, "ok", "")
        }
    }

    @Test
    fun pathAllowlist_blocksThermalWritesTraversalAndUnknownSysfsTargets() {
        assertTrue(RootPathAllowlist.isAllowedDdrWritePath("/sys/class/devfreq/soc:qcom,cpu-llcc-ddr-bw/min_freq"))
        assertFalse(RootPathAllowlist.isAllowedDdrWritePath("/sys/class/thermal/thermal_zone0/trip_point_0_temp"))
        assertFalse(RootPathAllowlist.isAllowedDdrWritePath("/sys/class/devfreq/../thermal/min_freq"))
        assertTrue(RootPathAllowlist.isThermalWriteForbidden("/sys/class/thermal/thermal_zone0/mode"))
        assertTrue(RootPathAllowlist.isAllowedResetpropKey("vendor.camera.aux.packagelist"))
        assertFalse(RootPathAllowlist.isAllowedResetpropKey("ro.debuggable"))
    }

    @Test
    fun ddrGovernor_rejectsOverclockingAndDisabledOptInAndWritesWatchdogOnFactoryFreq() {
        val shell = RecordingShell()
        val gov = DdrFrequencyGovernor(shell)
        val node = DdrDevfreqNode(
            nodeName = "soc:ddr-bw",
            minFreqPath = "/sys/class/devfreq/soc:ddr-bw/min_freq",
            curFreqPath = "/sys/class/devfreq/soc:ddr-bw/cur_freq",
            availableFrequenciesHz = listOf(547_000_000L, 1_555_000_000L, 2_092_000_000L),
            currentMinFreqHz = 547_000_000L
        )

        // OFF by default -> never runs any root command
        val off = gov.pinToFactoryFrequency(node, 2_092_000_000L, RootTurboSettings(), 1234, tmpFolder.root)
        assertNull(off)
        assertTrue(shell.rootCommands.isEmpty())

        val optedIn = RootTurboSettings(masterOptInEnabled = true, enableDdrFactoryPinningR1 = true)

        // Non-factory frequency (overclock attempt) must throw IllegalArgumentException
        var threwOverclock = false
        try {
            gov.pinToFactoryFrequency(node, 3_500_000_000L, optedIn, 1234, tmpFolder.root)
        } catch (e: IllegalArgumentException) {
            threwOverclock = true
        }
        assertTrue("Non-advertised DDR frequency must be refused", threwOverclock)
        assertTrue(shell.rootCommands.isEmpty())

        // Factory-advertised frequency succeeds, creates watchdog script, and restores cleanly
        val session = gov.pinToFactoryFrequency(node, 2_092_000_000L, optedIn, 1234, tmpFolder.root)
        assertNotNull(session)
        assertTrue(File(session!!.watchdogScriptPath).exists())
        assertTrue(shell.rootCommands.any { it.contains("echo 2092000000 > /sys/class/devfreq/soc:ddr-bw/min_freq") })

        assertTrue(gov.restoreOriginalFrequency(session))
        assertTrue(shell.rootCommands.any { it.contains("echo 547000000 > /sys/class/devfreq/soc:ddr-bw/min_freq") })
        assertFalse(File(session.watchdogScriptPath).exists())
    }

    @Test
    fun captureThreadPriority_allowsCaptureAndImuOnlyAndBlocksComputeWorkers() {
        val shell = RecordingShell()
        val bridge = CaptureThreadPriorityBridge(shell)
        val settings = RootTurboSettings(masterOptInEnabled = true, enableActiveCaptureFifoR3 = true)

        assertTrue(bridge.elevateDuringActiveCapture(420, CaptureThreadPriorityBridge.ThreadRole.CAMERA2_CAPTURE, settings))
        assertTrue(bridge.elevateDuringActiveCapture(421, CaptureThreadPriorityBridge.ThreadRole.IMU_SENSOR, settings))
        assertFalse(bridge.elevateDuringActiveCapture(422, CaptureThreadPriorityBridge.ThreadRole.COMPUTE_WORKER, settings))
        assertFalse(bridge.elevateDuringActiveCapture(423, CaptureThreadPriorityBridge.ThreadRole.ML_WORKER, settings))
        assertEquals(2, shell.rootCommands.size)

        assertTrue(bridge.revertToNormalPriority(420))
        assertTrue(shell.rootCommands.last().contains("chrt -o -p 0 420"))
    }

    @Test
    fun thermalClassificationAndTelemetryStrip_hideUnavailableMetricsAndPauseOnSevere() {
        assertEquals(
            DarkroomThermalAction.FULL_SPEED,
            ReadOnlyTelemetryCollector.classifyThermalStatus(PowerManager.THERMAL_STATUS_NONE).first
        )
        assertEquals(
            DarkroomThermalAction.THROTTLE_WORKLOAD,
            ReadOnlyTelemetryCollector.classifyThermalStatus(PowerManager.THERMAL_STATUS_MODERATE).first
        )
        assertEquals(
            DarkroomThermalAction.PAUSE_QUEUE,
            ReadOnlyTelemetryCollector.classifyThermalStatus(PowerManager.THERMAL_STATUS_SEVERE).first
        )

        val partial = HardwareTelemetrySnapshot(
            socTempCelsius = 41.2f,
            batteryTempCelsius = null,
            batteryCurrentMa = -650,
            cpuFreqMhz = null,
            freeRamMb = 3420L
        )
        val pills = partial.visibleMetricPills()
        assertEquals(3, pills.size)
        assertEquals("SoC", pills[0].first)
        assertEquals("CUR", pills[1].first)
        assertEquals("FREE", pills[2].first)
    }
}
