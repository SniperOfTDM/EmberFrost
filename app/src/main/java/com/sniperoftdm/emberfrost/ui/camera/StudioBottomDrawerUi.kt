package com.sniperoftdm.emberfrost.ui.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.camera.LightTrailCompositeMode
import com.sniperoftdm.emberfrost.camera.LiveTelemetryState
import com.sniperoftdm.emberfrost.camera.MeteringMode
import com.sniperoftdm.emberfrost.camera.SelfTimerMode
import com.sniperoftdm.emberfrost.gl.CinemaScopeAnalyzer
import com.sniperoftdm.emberfrost.gl.CinemaScopeSnapshot
import com.sniperoftdm.emberfrost.gl.FocusPeakingColor
import com.sniperoftdm.emberfrost.gl.PreviewMonitorState
import com.sniperoftdm.emberfrost.gl.WaveformDisplayMode
import com.sniperoftdm.emberfrost.ml.HardwareTierReport
import com.sniperoftdm.emberfrost.root.HardwareTelemetrySnapshot
import com.sniperoftdm.emberfrost.storage.export.ExportFormat
import com.sniperoftdm.emberfrost.storage.packet.StorageQuotaDecision
import com.sniperoftdm.emberfrost.storage.packet.StorageQuotaStatus
import com.sniperoftdm.emberfrost.ui.components.EmberfrostSheetDragHandle
import com.sniperoftdm.emberfrost.ui.components.FalseColorIreLegendBar
import com.sniperoftdm.emberfrost.ui.components.LiveHistogramCanvas
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import com.sniperoftdm.emberfrost.video.EffectiveVideoCapabilities

/**
 * Collapsible Blackmagic-pattern Studio bottom drawer with 3 tabs:
 * - Monitor: Histogram, Zebra, False IRE, Peaking, Scopes, AR Sky, Guides, Metering
 * - Format: Aspect ratio, Trails, Bracket, Capture Format (RAW+JPG / JPEG / DNG), Self-Timer, Sun Compass
 * - Diagnostics: RAW storage quota, CPU/mA/free RAM, thermal status, Video Capability Intersection Audit
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioBottomDrawer(
    selectedTab: StudioBottomDrawerTab,
    onSelectTab: (StudioBottomDrawerTab) -> Unit,
    onCloseDrawer: () -> Unit,
    telemetry: LiveTelemetryState,
    monitorState: PreviewMonitorState,
    onUpdateMonitorState: (PreviewMonitorState) -> Unit,
    showScopesOverlay: Boolean,
    onToggleScopes: () -> Unit,
    waveformMode: WaveformDisplayMode,
    onToggleWaveformMode: () -> Unit,
    showArSkyOverlay: Boolean,
    onToggleArSky: () -> Unit,
    showMonitorSheet: Boolean,
    onToggleMonitorSheet: () -> Unit,
    guideMode: FramingGuideMode,
    onSelectGuideMode: (FramingGuideMode) -> Unit,
    onSelectMeteringMode: (MeteringMode) -> Unit,
    lightTrailMode: LightTrailCompositeMode?,
    onCycleLightTrailMode: () -> Unit,
    selectedExportFormat: ExportFormat,
    onSelectExportFormat: (ExportFormat) -> Unit,
    selfTimer: SelfTimerMode,
    onCycleSelfTimer: () -> Unit,
    onOpenAstroCompass: () -> Unit,
    quotaDecision: StorageQuotaDecision,
    hwTelemetry: HardwareTelemetrySnapshot,
    tierReport: HardwareTierReport,
    effectiveVideoCapabilities: EffectiveVideoCapabilities,
    modifier: Modifier = Modifier
) {
    val drawerShape = RoundedCornerShape(24.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 340.dp)
            .clip(drawerShape)
            .background(EmberfrostColors.SheetFillBrush)
            .border(0.75.dp, EmberfrostColors.CardRimBrush, drawerShape)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        EmberfrostSheetDragHandle()
        // Unified Segmented Tab Bar + Solid Done Pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(EmberfrostColors.SurfaceDark)
                    .border(0.75.dp, EmberfrostColors.BorderSubtle, CircleShape)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                StudioBottomDrawerTab.entries.forEach { tab ->
                    val active = tab == selectedTab
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 34.dp)
                            .clip(CircleShape)
                            .background(if (active) EmberfrostColors.EmberPrimary else Color.Transparent)
                            .semantics { contentDescription = "${tab.label} tab${if (active) ", selected" else ""}" }
                            .clickable(role = Role.Tab) { onSelectTab(tab) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.label,
                            color = if (active) EmberfrostColors.TextOnAccent else EmberfrostColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 34.dp)
                    .clip(CircleShape)
                    .background(EmberfrostColors.SurfacePill)
                    .border(0.75.dp, EmberfrostColors.CardRimBrush, CircleShape)
                    .semantics { contentDescription = "Close Studio HUD drawer" }
                    .clickable(role = Role.Button, onClick = onCloseDrawer)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Done", color = EmberfrostColors.EmberPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        when (selectedTab) {
            StudioBottomDrawerTab.MONITOR -> {
                val activeHist = if (telemetry.isRawCaptureActive && telemetry.rawHistogram != null) {
                    telemetry.rawHistogram
                } else {
                    telemetry.histogram
                }
                LiveHistogramCanvas(snapshot = activeHist, modifier = Modifier.fillMaxWidth())

                if (monitorState.clippingMapEnabled) {
                    Text(
                        text = "CLIPPING MAP · ${telemetry.clippingStats.formatReadout()}${if (telemetry.clippingStats.isRawDomain) " (RAW)" else " (YUV)"}",
                        color = EmberfrostColors.CrimsonClip,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SheetSelectableChip("Zebra 95%", monitorState.zebraEnabled, EmberfrostColors.AmberWarn) {
                        onUpdateMonitorState(monitorState.copy(zebraEnabled = !monitorState.zebraEnabled))
                    }
                    SheetSelectableChip("Clip Map", monitorState.clippingMapEnabled, EmberfrostColors.CrimsonClip) {
                        onUpdateMonitorState(monitorState.copy(clippingMapEnabled = !monitorState.clippingMapEnabled))
                    }
                    SheetSelectableChip("False IRE", monitorState.falseColorEnabled, EmberfrostColors.FrostCyan) {
                        onUpdateMonitorState(monitorState.copy(falseColorEnabled = !monitorState.falseColorEnabled))
                    }
                    val peakLabel = if (monitorState.focusPeakingEnabled) {
                        "Peak ${monitorState.focusPeakingColor.label}"
                    } else "Peaking"
                    SheetSelectableChip(peakLabel, monitorState.focusPeakingEnabled, Color(monitorState.focusPeakingColor.argbHex)) {
                        if (!monitorState.focusPeakingEnabled) {
                            onUpdateMonitorState(monitorState.copy(focusPeakingEnabled = true))
                        } else {
                            val nextIdx = monitorState.focusPeakingColor.ordinal + 1
                            if (nextIdx >= FocusPeakingColor.entries.size) {
                                onUpdateMonitorState(monitorState.copy(focusPeakingEnabled = false, focusPeakingColor = FocusPeakingColor.EMBER))
                            } else {
                                onUpdateMonitorState(monitorState.copy(focusPeakingColor = FocusPeakingColor.entries[nextIdx]))
                            }
                        }
                    }
                    SheetSelectableChip("Scopes", showScopesOverlay, EmberfrostColors.FrostCyan, onToggleScopes)
                    SheetSelectableChip("AR Sky", showArSkyOverlay, EmberfrostColors.AmberWarn, onToggleArSky)
                    SheetSelectableChip("Palette & IRE", showMonitorSheet, EmberfrostColors.EmberPrimary, onToggleMonitorSheet)
                }

                if (monitorState.falseColorEnabled) {
                    FalseColorIreLegendBar()
                }

                if (showScopesOverlay) {
                    val scopeSnap = remember(telemetry.latestLumaSample64x48) {
                        telemetry.latestLumaSample64x48?.let {
                            CinemaScopeAnalyzer.analyzeLumaPlane(it, 64, 48, strideStep = 1)
                        } ?: CinemaScopeSnapshot()
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CompactWaveformMonitorPanel(
                            snapshot = scopeSnap,
                            mode = waveformMode,
                            onToggleMode = onToggleWaveformMode,
                            modifier = Modifier.weight(1f)
                        )
                        CompactVectorscopePanel(snapshot = scopeSnap)
                    }
                }

                if (showMonitorSheet) {
                    MonitoringStudioSheet(
                        monitorState = monitorState,
                        onUpdateState = onUpdateMonitorState,
                        onDismiss = onToggleMonitorSheet
                    )
                }

                SheetSectionTitle("Metering & Framing Guides")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MeteringModeSegmentedControl(
                        selectedMode = telemetry.manualControl.meteringMode,
                        onSelectMode = onSelectMeteringMode
                    )
                    FramingGuideMode.entries.forEach { gm ->
                        SheetSelectableChip("Guide ${gm.shortLabel}", guideMode == gm, EmberfrostColors.FrostCyan) {
                            onSelectGuideMode(gm)
                        }
                    }
                }
            }

            StudioBottomDrawerTab.FORMAT -> {
                SheetSectionTitle("Capture Format")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ExportFormat.entries.forEach { fmt ->
                        SheetSelectableChip(fmt.displayName, selectedExportFormat == fmt) {
                            onSelectExportFormat(fmt)
                        }
                    }
                }

                SheetSectionTitle("Aspect Ratio, Trails & Bracket")
                AspectRatioAndBracketStrip(
                    selectedAspect = monitorState.aspectRatioPreset,
                    onSelectAspect = { onUpdateMonitorState(monitorState.copy(aspectRatioPreset = it)) },
                    bracketRecipe = telemetry.bracketRecipe,
                    darkFrameStatus = null,
                    lightTrailMode = lightTrailMode,
                    onToggleLightTrailMode = onCycleLightTrailMode
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SheetSelectableChip("Timer: ${selfTimer.label}", selfTimer != SelfTimerMode.OFF, EmberfrostColors.EmberPrimary, onCycleSelfTimer)
                    SheetSelectableChip("Sun Compass Radar", false, EmberfrostColors.AmberWarn, onOpenAstroCompass)
                }
            }

            StudioBottomDrawerTab.DIAGNOSTICS -> {
                val freeGb = quotaDecision.availableSpaceBytes / (1024.0 * 1024.0 * 1024.0)
                val quotaOk = quotaDecision.status != StorageQuotaStatus.BLOCKED_QUOTA_EXCEEDED
                val audit = effectiveVideoCapabilities.auditReport

                SheetSectionTitle("Hardware & Storage Diagnostics")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DrawerStatBadge("RAW Free", "${"%.1f".format(freeGb)} GB${if (quotaOk) "" else " LOW"}", if (quotaOk) EmberfrostColors.EmeraldOk else EmberfrostColors.CrimsonClip)
                    DrawerStatBadge("Thermal", hwTelemetry.thermalStatusLabel, EmberfrostColors.FrostCyan)
                    DrawerStatBadge("Tier", tierReport.tier.displayName.substringBefore('(').trim(), EmberfrostColors.EmberPrimary)
                    DrawerStatBadge("Video Max", audit.effectiveMax.label, EmberfrostColors.EmeraldOk)
                    hwTelemetry.visibleMetricPills().forEach { (k, v) ->
                        DrawerStatBadge(k, v, EmberfrostColors.TextSecondary)
                    }
                }
                Text(
                    text = "Video audit (${audit.codec.label}): sensor ${audit.sensorMax.label} ∩ codec ${audit.codecMax.label} → ${audit.effectiveMax.label}" +
                        (audit.highSpeedMax?.let { " · HS ${it.label}" } ?: "") +
                        (audit.camcorderMax?.let { " · CC ${it.label}" } ?: "") +
                        (if (audit.vendor4k60Available) " · Vendor4K60" else ""),
                    color = EmberfrostColors.TextSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
private fun DrawerStatBadge(label: String, value: String, accent: Color) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(EmberfrostColors.SurfaceElevated)
            .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Text(label, color = EmberfrostColors.TextSecondary, fontSize = 8.sp, fontFamily = FontFamily.Monospace)
        Text(value, color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    }
}
