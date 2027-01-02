package com.sniperoftdm.emberfrost.studio.ui.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sniperoftdm.emberfrost.ml.HardwareTierReport
import com.sniperoftdm.emberfrost.ml.registry.MlAcceleratorPreference
import com.sniperoftdm.emberfrost.ml.registry.StudioEngineSettings
import com.sniperoftdm.emberfrost.studio.BuildConfig
import com.sniperoftdm.emberfrost.studio.ui.theme.StudioColors
import kotlin.math.roundToInt

@Composable
fun StudioEngineSettingsScreen(
    tierReport: HardwareTierReport,
    settings: StudioEngineSettings,
    onUpdateSettings: (StudioEngineSettings) -> Unit,
    onResetCircuitBreakers: () -> Unit,
    onExportDebugLog: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Optional AI & Engine Settings", style = MaterialTheme.typography.titleLarge)
            Text(
                "Hardware-optional ML runtimes · Device: ${tierReport.marketedRamGb} GB RAM (${tierReport.tier.name}) · API ${Build.VERSION.SDK_INT}",
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.FrostCyan
            )
        }

        item {
            ToggleSettingRow(
                title = "Enable Local AI Features",
                subtitle = "Master switch. Turn OFF for pure analytical GLES/C++20 darkroom with 0 MB ML runtime load.",
                checked = settings.enableLocalAi,
                onCheckedChange = { onUpdateSettings(settings.copy(enableLocalAi = it)) }
            )
        }

        item {
            ToggleSettingRow(
                title = "LiteRT Vision Backend",
                subtitle = "Lightweight backend for MediaPipe People Parts, Face Landmarker, DeepLabV3, and QuickSRNet.",
                checked = settings.enableLiteRtVision && settings.enableLocalAi,
                enabled = settings.enableLocalAi,
                onCheckedChange = { onUpdateSettings(settings.copy(enableLiteRtVision = it)) }
            )
        }

        item {
            ToggleSettingRow(
                title = "ONNX Runtime Vision (Optional)",
                subtitle = "Unlocks Depth Anything V2, BiRefNet, MobileSAM, NAFNet, AOT-GAN, and SigLIP 2. Recommended on 8 GB+ phones (e.g., POCO X7 Pro).",
                checked = settings.enableOnnxRuntimeVision && settings.enableLocalAi,
                enabled = settings.enableLocalAi,
                onCheckedChange = { onUpdateSettings(settings.copy(enableOnnxRuntimeVision = it)) }
            )
        }

        item {
            ToggleSettingRow(
                title = "Local Multimodal LLM Assistant (Opt-In)",
                subtitle = "Strictly optional (Gemma 4 E2B / 3n E2B). Never bundled or initialized unless enabled here.",
                checked = settings.enableLocalLlmAssistant && settings.enableLocalAi,
                enabled = settings.enableLocalAi,
                onCheckedChange = { onUpdateSettings(settings.copy(enableLocalLlmAssistant = it)) }
            )
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Hardware Accelerator", style = MaterialTheme.typography.titleMedium)
                    val effective = settings.resolveEffectiveAccelerator(Build.VERSION.SDK_INT)
                    Text(
                        "Effective on API ${Build.VERSION.SDK_INT}: ${effective.displayName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioColors.FrostCyan
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(MlAcceleratorPreference.entries) { pref ->
                            val disallowedApi35 = pref == MlAcceleratorPreference.LEGACY_NNAPI_API34 && Build.VERSION.SDK_INT >= 35
                            FilterChip(
                                selected = settings.acceleratorPreference == pref,
                                enabled = !disallowedApi35,
                                onClick = { onUpdateSettings(settings.copy(acceleratorPreference = pref)) },
                                label = { Text(pref.displayName) }
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Isolated :darkroom RAM Ceiling: ${settings.engineRamCeilingMb} MB",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Slider(
                        value = settings.engineRamCeilingMb.toFloat(),
                        onValueChange = {
                            val snapped = ((it / 128f).roundToInt() * 128).coerceIn(256, 1536)
                            onUpdateSettings(settings.copy(engineRamCeilingMb = snapped))
                        },
                        valueRange = 256f..1536f,
                        steps = 9
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = settings.tileSizePx == 256,
                            onClick = { onUpdateSettings(settings.copy(tileSizePx = 256)) },
                            label = { Text("256x256 Tiles (Safe)") }
                        )
                        FilterChip(
                            selected = settings.tileSizePx == 512,
                            onClick = { onUpdateSettings(settings.copy(tileSizePx = 512)) },
                            label = { Text("512x512 Tiles (Fast)") }
                        )
                    }
                }
            }
        }

        item {
            ToggleSettingRow(
                title = "Thermal Pause Guard",
                subtitle = "Pauses heavy tiled ML/export jobs cleanly if device reaches severe thermal status.",
                checked = settings.thermalPauseEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(thermalPauseEnabled = it)) }
            )
        }

        if (BuildConfig.HAS_MODEL_HUB_NETWORK) {
            item {
                ToggleSettingRow(
                    title = "Wi-Fi Only Model Downloads",
                    subtitle = "Prevents accidental large model downloads over metered mobile data.",
                    checked = settings.wifiOnlyDownloads,
                    onCheckedChange = { onUpdateSettings(settings.copy(wifiOnlyDownloads = it)) }
                )
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Local Diagnostics (Zero Telemetry)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Export a local diagnostics snapshot via Android SAF to inspect hardware capabilities, model hashes, and engine health.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onExportDebugLog) {
                            Text("Export Debug Log (.txt)")
                        }
                        if (settings.modelFailureCounts.isNotEmpty()) {
                            OutlinedButton(onClick = onResetCircuitBreakers) {
                                Text("Reset Model Faults")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
                .semantics { contentDescription = title },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium)
            }
            Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
        }
    }
}
