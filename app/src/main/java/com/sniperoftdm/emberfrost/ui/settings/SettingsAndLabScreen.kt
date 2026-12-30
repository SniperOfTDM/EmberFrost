package com.sniperoftdm.emberfrost.ui.settings

import android.content.Context
import android.hardware.camera2.CameraManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.BuildConfig
import com.sniperoftdm.emberfrost.camera.LensCalibrationStore
import com.sniperoftdm.emberfrost.camera.LensProfile
import com.sniperoftdm.emberfrost.camera.MultiLensRegistry
import com.sniperoftdm.emberfrost.ml.HardwareTierReport
import com.sniperoftdm.emberfrost.ml.mentor.ProcessMemoryReader
import com.sniperoftdm.emberfrost.ml.registry.ModelResolveResult
import com.sniperoftdm.emberfrost.ml.registry.ModelRole
import com.sniperoftdm.emberfrost.ml.registry.OfflineModelRegistry
import com.sniperoftdm.emberfrost.root.AndroidRootShellExecutor
import com.sniperoftdm.emberfrost.root.DdrFrequencyGovernor
import com.sniperoftdm.emberfrost.root.ReadOnlyTelemetryCollector
import com.sniperoftdm.emberfrost.storage.efhdr.EfhdrBenchmarkReport
import com.sniperoftdm.emberfrost.storage.efhdr.EfhdrBenchmarkRunner
import com.sniperoftdm.emberfrost.storage.export.ExportFormat
import com.sniperoftdm.emberfrost.storage.packet.StorageQuotaGuard
import com.sniperoftdm.emberfrost.storage.packet.StorageQuotaStatus
import com.sniperoftdm.emberfrost.ui.EmberfrostUserPrefs
import com.sniperoftdm.emberfrost.ui.camera.ViewfinderFriendlyLabels
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import com.sniperoftdm.emberfrost.video.VideoCapabilitiesProber
import com.sniperoftdm.emberfrost.video.VideoCodecOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private enum class SettingsSectionTab(val label: String) {
    ERGONOMICS("General"),
    DIAGNOSTICS("Diagnostics"),
    MODELS_TIER("Offline AI"),
    ROOT_TURBO("Root"),
    BENCHMARK_LAB("Bench Lab")
}

/**
 * Track 8 Settings, Offline Model Registry, Transparent Opt-In Root Turbo (Q3),
 * and Interactive On-Device Benchmark Lab.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsAndLabScreen(
    prefs: EmberfrostUserPrefs,
    tierReport: HardwareTierReport,
    onUpdatePrefs: (EmberfrostUserPrefs) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableStateOf(SettingsSectionTab.ERGONOMICS) }

    val shell = remember { AndroidRootShellExecutor() }
    val suPresent = remember { shell.isSuAvailable() }
    val telemetryNow = remember(activeTab) { ReadOnlyTelemetryCollector.sample(context) }
    val ddrNodes = remember(activeTab) { DdrFrequencyGovernor(shell).discoverReadOnly() }

    val calibrationStore = remember { LensCalibrationStore(context) }
    var probedLenses by remember { mutableStateOf<List<LensProfile>>(emptyList()) }
    var efhdrReport by remember { mutableStateOf<EfhdrBenchmarkReport?>(null) }
    var runningEfhdrBench by remember { mutableStateOf(false) }
    var processMemText by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(EmberfrostColors.ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(EmberfrostColors.SurfaceDark)
                .border(1.dp, EmberfrostColors.HairlineBorder)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = EmberfrostColors.TextPrimary)
            }
            Column {
                Text("EmberFrost Settings & Lab", color = EmberfrostColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "v${BuildConfig.VERSION_NAME} · 100% Offline · Zero Generative Fill",
                    color = EmberfrostColors.TextMuted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        // Section Tabs (FlowRow prevents horizontal clipping on narrow displays)
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(EmberfrostColors.SurfaceDark)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SettingsSectionTab.entries.forEach { tab ->
                val active = activeTab == tab
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) EmberfrostColors.EmberPrimary.copy(alpha = 0.22f) else EmberfrostColors.SurfaceElevated)
                        .border(1.dp, if (active) EmberfrostColors.EmberPrimary else EmberfrostColors.HairlineBorder, RoundedCornerShape(8.dp))
                        .clickable { activeTab = tab }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.label,
                        color = if (active) EmberfrostColors.EmberPrimary else EmberfrostColors.TextSecondary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        // Active Tab Body
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (activeTab) {
                SettingsSectionTab.ERGONOMICS -> {
                    SettingsCard("Viewfinder Mode & Framing Guides") {
                        SettingSwitchRow(
                            title = "Start in Simple Mode",
                            subtitle = "Clean consumer viewfinder on launch with EV, Focus, WB pills and 3 mode families",
                            checked = prefs.defaultSimpleMode
                        ) { onUpdatePrefs(prefs.copy(defaultSimpleMode = it)) }

                        SettingSwitchRow(
                            title = "3×3 Composition Grid",
                            subtitle = "Subtle rule-of-thirds overlay (off by default in Simple Mode)",
                            checked = prefs.gridLinesEnabled
                        ) { onUpdatePrefs(prefs.copy(gridLinesEnabled = it)) }

                        SettingSwitchRow(
                            title = "Horizon Level Tick",
                            subtitle = "Shows a subtle horizon indicator when device tilt exceeds 2°",
                            checked = prefs.horizonTickEnabled
                        ) { onUpdatePrefs(prefs.copy(horizonTickEnabled = it)) }

                        SettingSwitchRow(
                            title = "Open Studio Bottom Drawer by Default",
                            subtitle = "Auto-open Monitor / Format / Diagnostics drawer when entering Studio Mode",
                            checked = prefs.defaultCinemaHudPro
                        ) { onUpdatePrefs(prefs.copy(defaultCinemaHudPro = it)) }

                        SettingSwitchRow(
                            title = "Left-Handed Rail Ergonomics",
                            subtitle = "Move multi-lens & infinity lock rail to the left thumb edge",
                            checked = prefs.leftHandedErgonomics
                        ) { onUpdatePrefs(prefs.copy(leftHandedErgonomics = it)) }

                        SettingSwitchRow(
                            title = "Tactile Haptic Detents",
                            subtitle = "Crisp vibration ticks on stepped ISO, Shutter, EV, MF & WB dials",
                            checked = prefs.hapticsEnabled
                        ) { onUpdatePrefs(prefs.copy(hapticsEnabled = it)) }
                    }

                    SettingsCard(ViewfinderFriendlyLabels.settingsExportHeading()) {
                        ExportFormat.entries.forEach { fmt ->
                            val selected = prefs.defaultExportFormat == fmt
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) EmberfrostColors.EmberPrimary.copy(alpha = 0.16f) else EmberfrostColors.SurfaceElevated)
                                    .border(1.dp, if (selected) EmberfrostColors.EmberPrimary else EmberfrostColors.HairlineBorder, RoundedCornerShape(8.dp))
                                    .clickable { onUpdatePrefs(prefs.copy(defaultExportFormat = fmt)) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(fmt.displayName, color = if (selected) EmberfrostColors.EmberPrimary else EmberfrostColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text(fmt.subtitle, color = EmberfrostColors.TextMuted, fontSize = 10.sp)
                                }
                                if (selected) Text("DEFAULT", color = EmberfrostColors.EmberPrimary, fontSize = 9.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                            }
                        }

                        SettingSwitchRow(
                            title = "Publish Exports to System Gallery",
                            subtitle = "Automatically register exported JPEG & DNG files in DCIM/EmberFrost via MediaStore",
                            checked = prefs.publishExportsToGallery
                        ) { onUpdatePrefs(prefs.copy(publishExportsToGallery = it)) }

                        SettingSwitchRow(
                            title = "Embed P1 C2PA JUMBF APP11 Proof",
                            subtitle = "Sign exported JPEGs with hardware-backed Android Keystore ECDSA P-256",
                            checked = prefs.embedC2paIntegrityProof
                        ) { onUpdatePrefs(prefs.copy(embedC2paIntegrityProof = it)) }
                    }

                    SettingsCard("Per-Lens Infinity Focus Calibration") {
                        var mainCal by remember { mutableStateOf(calibrationStore.getInfinityDiopters("0")) }
                        Text(
                            text = "Main Lens (ID 0) D_inf_cal = ${"%.3f".format(mainCal)} diopters",
                            color = EmberfrostColors.FrostCyan,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Slider(
                            value = mainCal,
                            onValueChange = {
                                mainCal = it
                                calibrationStore.saveInfinityDiopters("0", it)
                            },
                            valueRange = 0f..0.5f,
                            colors = SliderDefaults.colors(thumbColor = EmberfrostColors.FrostCyan, activeTrackColor = EmberfrostColors.FrostCyan)
                        )
                        Text(
                            text = "Fine-tune if stars appear slightly soft at 0.000 D on your lens unit.",
                            color = EmberfrostColors.TextMuted,
                            fontSize = 10.sp
                        )
                    }

                    SettingsCard("Quick Settings Tile & Lockscreen Shortcut") {
                        var tileStatus by remember { mutableStateOf<String?>(null) }
                        Text(
                            text = "Pin EmberFrost to Android Quick Settings for instant one-tap launch. Tiles are user-added by Android security policy.",
                            color = EmberfrostColors.TextSecondary,
                            fontSize = 10.sp
                        )
                        Button(
                            onClick = {
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                    val sbm = context.getSystemService(android.app.StatusBarManager::class.java)
                                    val cn = android.content.ComponentName(
                                        context,
                                        com.sniperoftdm.emberfrost.tile.EmberfrostQuickSettingsTile::class.java
                                    )
                                    sbm?.requestAddTileService(
                                        cn,
                                        "EmberFrost",
                                        android.graphics.drawable.Icon.createWithResource(context, android.R.drawable.ic_menu_camera),
                                        context.mainExecutor
                                    ) { resultCode ->
                                        tileStatus = when (resultCode) {
                                            android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Added EmberFrost tile to Quick Settings"
                                            android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "EmberFrost tile is already in Quick Settings"
                                            else -> "Long-press Quick Settings → Edit → drag EmberFrost tile"
                                        }
                                    }
                                } else {
                                    tileStatus = "Swipe down Quick Settings → Edit → drag EmberFrost tile to pin"
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Add EmberFrost to Quick Settings", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        tileStatus?.let {
                            Text(it, color = EmberfrostColors.FrostCyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }

                SettingsSectionTab.DIAGNOSTICS -> {
                    val quotaDecision = remember(activeTab) {
                        StorageQuotaGuard().evaluateForRoot(File(context.filesDir, "scenes"), 4000, 3000, 8)
                    }
                    val freeGb = quotaDecision.availableSpaceBytes / (1024.0 * 1024.0 * 1024.0)
                    val quotaOk = quotaDecision.status != StorageQuotaStatus.BLOCKED_QUOTA_EXCEEDED
                    val videoAudit = remember(activeTab, prefs.probeVendorCapabilities, prefs.enableVendorHighFps) {
                        runCatching {
                            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                            val backId = cm.cameraIdList.firstOrNull() ?: "0"
                            VideoCapabilitiesProber.probeCameraVideoCapabilities(
                                cameraManager = cm,
                                cameraId = backId,
                                codec = VideoCodecOption.HEVC,
                                probeVendorKeys = prefs.probeVendorCapabilities,
                                enableVendorHighFps = prefs.enableVendorHighFps
                            ).auditReport
                        }.getOrNull()
                    }

                    SettingsCard("Hardware Diagnostics (Developer View)") {
                        Text(
                            text = "Moved off the main viewfinder to keep shooting clean. Zero root required.",
                            color = EmberfrostColors.TextMuted,
                            fontSize = 10.sp
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DiagnosticMetricChip(
                                label = "RAW FREE",
                                value = "${"%.1f".format(freeGb)} GB${if (quotaOk) "" else " LOW"}",
                                accent = if (quotaOk) EmberfrostColors.EmeraldOk else EmberfrostColors.CrimsonClip
                            )
                            DiagnosticMetricChip(
                                label = "THERMAL",
                                value = telemetryNow.thermalStatusLabel,
                                accent = EmberfrostColors.FrostCyan
                            )
                            DiagnosticMetricChip(
                                label = "TIER",
                                value = tierReport.tier.displayName.substringBefore('(').trim(),
                                accent = EmberfrostColors.EmberPrimary
                            )
                            telemetryNow.visibleMetricPills().forEach { (k, v) ->
                                DiagnosticMetricChip(label = k, value = v, accent = EmberfrostColors.TextSecondary)
                            }
                        }
                    }

                    SettingsCard("Video Capability Intersection Audit") {
                        SettingSwitchRow(
                            title = "Probe vendor capabilities",
                            subtitle = "Inspect Camera2 session/request vendor keys (e.g. MediaTek hfpsMaxResolutions)",
                            checked = prefs.probeVendorCapabilities
                        ) { enabled ->
                            onUpdatePrefs(
                                prefs.copy(
                                    probeVendorCapabilities = enabled,
                                    enableVendorHighFps = if (!enabled) false else prefs.enableVendorHighFps
                                )
                            )
                        }

                        if (prefs.probeVendorCapabilities && videoAudit?.vendor4k60Available == true) {
                            SettingSwitchRow(
                                title = "Vendor high-FPS (MTK HEVC 4K60)",
                                subtitle = "Opt-in ordinary session + hfpsMode=1 + 60fps HEVC; auto-falls back to 4K30 if rejected",
                                checked = prefs.enableVendorHighFps
                            ) { onUpdatePrefs(prefs.copy(enableVendorHighFps = it)) }
                        }

                        if (videoAudit != null) {
                            Text(
                                text = "Codec: ${videoAudit.codec.label}\n" +
                                    "Sensor max: ${videoAudit.sensorMax.label}\n" +
                                    "High-speed max: ${videoAudit.highSpeedMax?.label ?: "None"}\n" +
                                    "Camcorder/EncoderProfiles max: ${videoAudit.camcorderMax?.label ?: "None"}\n" +
                                    "Codec max: ${videoAudit.codecMax.label}\n" +
                                    "Effective max: ${videoAudit.effectiveMax.label}\n" +
                                    "Vendor 4K60 available: ${videoAudit.vendor4k60Available}\n" +
                                    "Status: ${videoAudit.reasonIfClamped ?: "Unclamped (sensor matches encoder)"}",
                                color = EmberfrostColors.FrostCyan,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        } else {
                            Text(
                                text = "Camera sensor stream probe unavailable until camera permission is granted.",
                                color = EmberfrostColors.TextMuted,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                SettingsSectionTab.MODELS_TIER -> {
                    SettingsCard("${ViewfinderFriendlyLabels.plainNameForSpecCode("A3")} & ${ViewfinderFriendlyLabels.plainNameForSpecCode("R4")}") {
                        Text(tierReport.tier.displayName, color = EmberfrostColors.FrostCyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Detected ~${tierReport.marketedRamGb} GB RAM · Available ${tierReport.availRamBytes / (1024L * 1024L)} MB",
                            color = EmberfrostColors.TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "R4 Read-Only Thermal Status: ${telemetryNow.thermalStatusLabel} → ${telemetryNow.thermalAction.label}",
                            color = EmberfrostColors.EmeraldOk,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "Thermal override is permanently removed. Darkroom automatically pauses at Severe/Critical thermals.",
                            color = EmberfrostColors.TextMuted,
                            fontSize = 10.sp
                        )
                    }

                    SettingsCard("Offline ML Model Registry & SPDX License Guard") {
                        val registry = remember { OfflineModelRegistry(File(context.filesDir, "models")) }
                        Text(
                            text = "Directory: ${registry.modelsDir.absolutePath}",
                            color = EmberfrostColors.TextMuted,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "License Policy: Allows Apache-2.0 / MIT vision weights & Gemma-Terms for Gemma 4 E2B. Strictly blocks research-only / non-commercial weights (MobileCLIP2, CC-BY-NC).",
                            color = EmberfrostColors.AmberWarn,
                            fontSize = 10.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        ModelRole.entries.forEach { role ->
                            val status = remember(activeTab) { registry.resolveVerified(role, verifyChecksum = false) }
                            val (badge, col) = when (status) {
                                is ModelResolveResult.Verified -> "VERIFIED (${status.entry.spdxLicense})" to EmberfrostColors.EmeraldOk
                                is ModelResolveResult.Missing -> "NOT STAGED" to EmberfrostColors.TextMuted
                                is ModelResolveResult.Rejected -> "BLOCKED: ${status.reason}" to EmberfrostColors.CrimsonClip
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(EmberfrostColors.SurfaceElevated)
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(role.name, color = EmberfrostColors.TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                                    Text(role.defaultFileName, color = EmberfrostColors.TextMuted, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                }
                                Text(badge, color = col, fontSize = 9.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                SettingsSectionTab.ROOT_TURBO -> {
                    var activeDdrSession by remember { mutableStateOf<com.sniperoftdm.emberfrost.root.DdrPinSession?>(null) }
                    var rootActionStatus by remember { mutableStateOf<String?>(null) }
                    val ddrGovernor = remember(shell) { DdrFrequencyGovernor(shell) }

                    SettingsCard(ViewfinderFriendlyLabels.settingsRootAuditHeading()) {
                        Text(
                            text = "100% Optional · OFF by Default · Core App Never Needs Root",
                            color = EmberfrostColors.EmeraldOk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Every root file lives strictly inside core-root/ and is publicly documented in ROOT_TRANSPARENCY.md.\n" +
                                "• Zero overclocking (R1 pins ONLY kernel-advertised available_frequencies + crash watchdog restore)\n" +
                                "• Zero thermal override (R4 removed — read-only PowerManager monitoring only)\n" +
                                "• Zero tmpfs RAM disk (R6 removed)\n" +
                                "• P1 Integrity honestly flags rooted devices as LOWER_TRUST.",
                            color = EmberfrostColors.TextSecondary,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "su binary check (read-only): ${if (suPresent) "Detected on device" else "Not detected (standard unrooted Android)"}",
                            color = if (suPresent) EmberfrostColors.AmberWarn else EmberfrostColors.FrostCyan,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    SettingsCard("Read-Only ${ViewfinderFriendlyLabels.plainNameForSpecCode("R7")} (Zero Root Required)") {
                        SettingSwitchRow(
                            title = "Show Telemetry Strip in Cinema HUD Pro",
                            subtitle = "Auto-hides any metric blocked by SELinux or absent on your SoC",
                            checked = prefs.rootSettings.enableReadOnlyTelemetryStripR7
                        ) { on ->
                            onUpdatePrefs(prefs.copy(rootSettings = prefs.rootSettings.copy(enableReadOnlyTelemetryStripR7 = on)))
                        }
                        val pills = telemetryNow.visibleMetricPills()
                        Text(
                            text = if (pills.isEmpty()) "No restricted sysfs sensors exposed on this device (safely hidden)."
                            else "Readable now: " + pills.joinToString(" · ") { "${it.first}=${it.second}" },
                            color = EmberfrostColors.FrostCyan,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    SettingsCard("Optional Root Turbo Controls (Allowlisted & Reversible)") {
                        SettingSwitchRow(
                            title = "Master Root Turbo Opt-In",
                            subtitle = if (suPresent) "Must be explicitly enabled before any allowlisted helper below can activate"
                            else "Disabled: su binary not detected on this device (standard unrooted Android)",
                            checked = prefs.rootSettings.masterOptInEnabled && suPresent,
                            enabled = suPresent
                        ) { on ->
                            val nextRoot = prefs.rootSettings.copy(
                                masterOptInEnabled = on,
                                enableDdrFactoryPinningR1 = if (!on) false else prefs.rootSettings.enableDdrFactoryPinningR1
                            )
                            onUpdatePrefs(prefs.copy(rootSettings = nextRoot))
                            if (!on) {
                                activeDdrSession?.let { sess ->
                                    ddrGovernor.restoreOriginalFrequency(sess)
                                    activeDdrSession = null
                                    rootActionStatus = "Restored original DDR frequency"
                                }
                            }
                        }

                        if (suPresent && prefs.rootSettings.masterOptInEnabled) {
                            val canPinDdr = ddrNodes.isNotEmpty()
                            SettingSwitchRow(
                                title = ViewfinderFriendlyLabels.plainNameForSpecCode("R1"),
                                subtitle = if (canPinDdr) {
                                    "Discovered ${ddrNodes.size} devfreq DDR node(s) · Pins factory frequency with crash watchdog"
                                } else {
                                    "Disabled: no allowlisted devfreq DDR node exposed on this SoC"
                                },
                                checked = prefs.rootSettings.enableDdrFactoryPinningR1 && canPinDdr,
                                enabled = canPinDdr
                            ) { on ->
                                val nextRoot = prefs.rootSettings.copy(enableDdrFactoryPinningR1 = on)
                                onUpdatePrefs(prefs.copy(rootSettings = nextRoot))
                                if (on && ddrNodes.isNotEmpty()) {
                                    val node = ddrNodes.first()
                                    val targetFreq = node.availableFrequenciesHz.maxOrNull() ?: node.currentMinFreqHz
                                    val pinned = runCatching {
                                        ddrGovernor.pinToFactoryFrequency(
                                            node = node,
                                            targetFrequencyHz = targetFreq,
                                            settings = nextRoot,
                                            appPid = android.os.Process.myPid(),
                                            watchdogDir = File(context.cacheDir, "root_watchdog")
                                        )
                                    }.getOrNull()
                                    activeDdrSession = pinned
                                    rootActionStatus = if (pinned != null) {
                                        "Pinned ${node.nodeName} to factory ${targetFreq / 1_000_000L} MHz (watchdog active)"
                                    } else {
                                        "DDR pin denied by shell/SELinux — reverted"
                                    }
                                } else {
                                    activeDdrSession?.let { sess ->
                                        ddrGovernor.restoreOriginalFrequency(sess)
                                        activeDdrSession = null
                                        rootActionStatus = "Restored ${sess.node.nodeName} to ${sess.originalMinFreqHz / 1_000_000L} MHz"
                                    }
                                }
                            }

                            SettingSwitchRow(
                                title = ViewfinderFriendlyLabels.plainNameForSpecCode("R2"),
                                subtitle = "Disabled in this build: requires persistent vendor camera HAL resetprop service",
                                checked = false,
                                enabled = false
                            ) { }

                            SettingSwitchRow(
                                title = ViewfinderFriendlyLabels.plainNameForSpecCode("R3"),
                                subtitle = "Disabled in this build: requires live capture thread TID bridge to native sched_setscheduler",
                                checked = false,
                                enabled = false
                            ) { }

                            rootActionStatus?.let { msg ->
                                Text(msg, color = EmberfrostColors.FrostCyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }

                SettingsSectionTab.BENCHMARK_LAB -> {
                    SettingsCard("A4 .efhdr Storage Codec Benchmark (Zstd-L1 vs LZ4)") {
                        Text(
                            text = "Measures real on-device tiled 64×64 byte-shuffled RGB16F encode/decode throughput and compression ratio.",
                            color = EmberfrostColors.TextSecondary,
                            fontSize = 11.sp
                        )
                        Button(
                            enabled = !runningEfhdrBench,
                            onClick = {
                                runningEfhdrBench = true
                                scope.launch {
                                    val rep = withContext(Dispatchers.Default) {
                                        val w = 1024
                                        val h = 768
                                        val data = ShortArray(w * h * 3) { i -> ((i * 17) and 0x3FFF).toShort() }
                                        EfhdrBenchmarkRunner.runComparison(data, w, h, iterations = 3)
                                    }
                                    val mem = ProcessMemoryReader.readCurrentProcess()
                                    processMemText = "Current RSS: ${mem.currentRssKb / 1024L} MB · Peak VmHWM: ${mem.peakRssHwmKb / 1024L} MB"
                                    efhdrReport = rep
                                    runningEfhdrBench = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EmberfrostColors.EmberPrimary),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (runningEfhdrBench) {
                                CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.height(18.dp).width(18.dp))
                            } else {
                                Text("Run Live Zstd-L1 vs LZ4 Benchmark", color = Color.Black, fontWeight = FontWeight.Bold)
                            }
                        }

                        efhdrReport?.let { r ->
                            val z = r.zstdLevel1
                            val l = r.lz4Fast
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Frame: %dx%d RGB16F (%.1f MB raw)\n" +
                                        "• Zstd-L1: %.2fx ratio · Enc %.1f MB/s (%.1f ms) · Dec %.1f MB/s\n" +
                                        "• LZ4:     %.2fx ratio · Enc %.1f MB/s (%.1f ms) · Dec %.1f MB/s",
                                    r.width, r.height, z.rawBytes / (1024.0 * 1024.0),
                                    z.compressionRatio, z.encodeThroughputMbPerSec, z.encodeTimeMs, z.decodeThroughputMbPerSec,
                                    l.compressionRatio, l.encodeThroughputMbPerSec, l.encodeTimeMs, l.decodeThroughputMbPerSec
                                ),
                                color = EmberfrostColors.FrostCyan,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        processMemText?.let {
                            Text(it, color = EmberfrostColors.EmeraldOk, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        }
                    }

                    SettingsCard("P2 Camera2 Multi-Lens RAW16 Hardware Probe") {
                        Button(
                            onClick = {
                                val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                                probedLenses = MultiLensRegistry.discoverLenses(cm, calibrationStore)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EmberfrostColors.FrostCyan),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Probe Device Camera2 Sensors", color = Color.Black, fontWeight = FontWeight.Bold)
                        }

                        if (probedLenses.isNotEmpty()) {
                            probedLenses.forEach { lens ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(EmberfrostColors.SurfaceElevated)
                                        .padding(8.dp)
                                ) {
                                    Text(
                                        text = "ID ${lens.cameraId} · ${lens.zoomLabel} (${lens.role.name}) · ${"%.1f".format(lens.eq35mmFocalMm)}mm eq",
                                        color = EmberfrostColors.EmberPrimary,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "RAW16=${lens.capabilities.supportsRawSensor} · 3-Surf=${lens.capabilities.supportsThreeSurfaceRawSession} · " +
                                            "OIS=${lens.supportsOis} · MF=${lens.supportsManualFocus} · RT-Clock=${lens.capabilities.isRealtimeTimestamp}\n" +
                                            "ISO ${lens.isoRange.lower}–${lens.isoRange.upper} · Exp ${lens.exposureTimeRangeNs.lower / 1000}µs–${lens.exposureTimeRangeNs.upper / 1_000_000}ms",
                                        color = EmberfrostColors.TextSecondary,
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(EmberfrostColors.SurfaceDark)
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = EmberfrostColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                title,
                color = if (enabled) EmberfrostColors.TextPrimary else EmberfrostColors.TextMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Text(subtitle, color = EmberfrostColors.TextMuted, fontSize = 10.sp)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DiagnosticMetricChip(label: String, value: String, accent: Color) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(EmberfrostColors.SurfaceElevated)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(label, color = EmberfrostColors.TextMuted, fontSize = 8.sp, fontFamily = FontFamily.Monospace)
        Text(value, color = accent, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
    }
}
