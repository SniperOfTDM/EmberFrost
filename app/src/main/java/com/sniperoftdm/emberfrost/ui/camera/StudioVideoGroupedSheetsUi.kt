package com.sniperoftdm.emberfrost.ui.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.camera.ExposurePriorityMode
import com.sniperoftdm.emberfrost.camera.VideoAfMode
import com.sniperoftdm.emberfrost.camera.VideoExposureControlState
import com.sniperoftdm.emberfrost.camera.VideoStabilizationMode
import com.sniperoftdm.emberfrost.gl.AnamorphicDesqueeze
import com.sniperoftdm.emberfrost.gl.LogPreviewProfile
import com.sniperoftdm.emberfrost.gl.MonitorLutMode
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import com.sniperoftdm.emberfrost.video.AudioCaptureConfig
import com.sniperoftdm.emberfrost.video.AudioChannelMode
import com.sniperoftdm.emberfrost.video.AudioInputRoute
import com.sniperoftdm.emberfrost.video.AudioSampleRate
import com.sniperoftdm.emberfrost.video.BitrateCalculator
import com.sniperoftdm.emberfrost.video.BitratePreset
import com.sniperoftdm.emberfrost.video.EffectiveVideoCapabilities
import com.sniperoftdm.emberfrost.video.VideoCapabilitiesProber
import com.sniperoftdm.emberfrost.video.VideoCodecOption
import com.sniperoftdm.emberfrost.video.VideoContainerFormat
import com.sniperoftdm.emberfrost.video.VideoHdrMode
import com.sniperoftdm.emberfrost.video.VideoRecordingConfig

/**
 * Replaces the ~25-chip permanent Cinema Video Deck with 4 clean summary chips in Studio Video mode.
 * Tapping any chip opens its focused grouped bottom sheet.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioVideoSummaryChipRow(
    config: VideoRecordingConfig,
    videoControl: VideoExposureControlState,
    desqueeze: AnamorphicDesqueeze,
    activeSheet: ViewfinderSheetTarget,
    onSelectGroup: (StudioVideoSummaryGroup) -> Unit,
    modifier: Modifier = Modifier
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        VideoSummaryChip(
            label = "Format: ${config.codec.label} · ${config.resolution.label} · ${config.fps}fps",
            selected = activeSheet == ViewfinderSheetTarget.STUDIO_VIDEO_FORMAT,
            contentDesc = "Edit video format, codec, resolution, frame rate, and audio"
        ) { onSelectGroup(StudioVideoSummaryGroup.FORMAT) }

        VideoSummaryChip(
            label = "Color: ${config.hdrMode.label}",
            selected = activeSheet == ViewfinderSheetTarget.STUDIO_VIDEO_COLOR,
            contentDesc = "Edit video color space and preview LUT"
        ) { onSelectGroup(StudioVideoSummaryGroup.COLOR) }

        VideoSummaryChip(
            label = "Stab: ${videoControl.stabilizationMode.label}",
            selected = activeSheet == ViewfinderSheetTarget.STUDIO_VIDEO_STAB,
            contentDesc = "Edit video stabilization mode"
        ) { onSelectGroup(StudioVideoSummaryGroup.STABILIZATION) }

        VideoSummaryChip(
            label = "Anamorphic: ${desqueeze.label}",
            selected = activeSheet == ViewfinderSheetTarget.STUDIO_VIDEO_ANAMORPHIC,
            contentDesc = "Edit anamorphic desqueeze ratio"
        ) { onSelectGroup(StudioVideoSummaryGroup.ANAMORPHIC) }
    }
}

@Composable
private fun VideoSummaryChip(
    label: String,
    selected: Boolean,
    contentDesc: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 38.dp)
            .clip(CircleShape)
            .background(if (selected) EmberfrostColors.EmberPrimary else EmberfrostColors.SurfaceElevated)
            .then(
                if (!selected) {
                    Modifier.border(0.75.dp, EmberfrostColors.CardRimBrush, CircleShape)
                } else Modifier
            )
            .semantics { contentDescription = contentDesc }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) EmberfrostColors.TextOnAccent else EmberfrostColors.TextPrimary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

/**
 * Grouped Video Format Sheet: Codec, sensor-clamped Resolution/FPS, Bitrate, Container, Proxy,
 * Exposure Priority, Video AF, and Audio settings.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioVideoFormatSheet(
    config: VideoRecordingConfig,
    audioConfig: AudioCaptureConfig,
    videoControl: VideoExposureControlState,
    effectiveCapabilities: EffectiveVideoCapabilities,
    onUpdateConfig: (VideoRecordingConfig) -> Unit,
    onUpdateAudio: (AudioCaptureConfig) -> Unit,
    onUpdateVideoControl: (VideoExposureControlState) -> Unit,
    onCapabilityClampNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val bitrateMbps = BitrateCalculator.computeBitrateBps(config) / 1_000_000f
    val supportedRes = effectiveCapabilities.supportedResolutions
    val supportedFps = effectiveCapabilities.supportedFpsFor(config.resolution).ifEmpty { listOf(30) }

    SheetCardContainer(
        title = "Video Format · ${"%.0f".format(bitrateMbps)} Mbps (Max ${effectiveCapabilities.auditReport.effectiveMax.label})",
        onDismiss = onDismiss
    ) {
        SheetSectionTitle("Codec & Sensor-Verified Resolution / FPS")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            VideoCodecOption.entries.forEach { c ->
                SheetSelectableChip(c.label, config.codec == c) {
                    val clamped = VideoCapabilitiesProber.clampConfig(config.copy(codec = c), effectiveCapabilities)
                    onUpdateConfig(clamped.config)
                    clamped.friendlyNotice?.let(onCapabilityClampNotice)
                }
            }
            supportedRes.forEach { r ->
                SheetSelectableChip(r.label, config.resolution == r) {
                    val clamped = VideoCapabilitiesProber.clampConfig(config.copy(resolution = r), effectiveCapabilities)
                    onUpdateConfig(clamped.config)
                    clamped.friendlyNotice?.let(onCapabilityClampNotice)
                }
            }
            supportedFps.forEach { fps ->
                SheetSelectableChip("${fps}fps", config.fps == fps) {
                    val clamped = VideoCapabilitiesProber.clampConfig(config.copy(fps = fps), effectiveCapabilities)
                    onUpdateConfig(clamped.config)
                    clamped.friendlyNotice?.let(onCapabilityClampNotice)
                }
            }
        }

        SheetSectionTitle("Bitrate, Container & Proxy")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BitratePreset.entries.forEach { bp ->
                SheetSelectableChip(bp.label, config.bitratePreset == bp) {
                    onUpdateConfig(config.copy(bitratePreset = bp))
                }
            }
            VideoContainerFormat.supportedEntries().forEach { ct ->
                SheetSelectableChip(ct.label, config.container == ct) {
                    onUpdateConfig(config.copy(container = ct))
                }
            }
            SheetSelectableChip("1080p Proxy", config.enableProxy1080p, EmberfrostColors.FrostCyan) {
                onUpdateConfig(config.copy(enableProxy1080p = !config.enableProxy1080p))
            }
        }
        Text(
            text = "Container: MP4 only (MOV & fMP4 hidden — Android MediaMuxer outputs standard MP4)",
            color = EmberfrostColors.TextMuted,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace
        )

        SheetSectionTitle("Exposure Priority & Video AF")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ExposurePriorityMode.entries.forEach { pm ->
                SheetSelectableChip(pm.label, videoControl.priorityMode == pm) {
                    onUpdateVideoControl(videoControl.copy(priorityMode = pm))
                }
            }
            VideoAfMode.entries.forEach { af ->
                SheetSelectableChip(af.label, videoControl.afMode == af, EmberfrostColors.FrostCyan) {
                    onUpdateVideoControl(videoControl.copy(afMode = af))
                }
            }
        }

        SheetSectionTitle("Audio Routing & Limiter")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AudioInputRoute.entries.forEach { route ->
                SheetSelectableChip(route.label, audioConfig.inputRoute == route) {
                    onUpdateAudio(audioConfig.copy(inputRoute = route))
                }
            }
            AudioChannelMode.entries.forEach { ch ->
                SheetSelectableChip(ch.label, audioConfig.channelMode == ch) {
                    onUpdateAudio(audioConfig.copy(channelMode = ch))
                }
            }
            AudioSampleRate.entries.forEach { sr ->
                SheetSelectableChip(sr.label, audioConfig.sampleRate == sr) {
                    onUpdateAudio(audioConfig.copy(sampleRate = sr))
                }
            }
            SheetSelectableChip("Clip Guard", audioConfig.clipGuardEnabled, EmberfrostColors.EmeraldOk) {
                onUpdateAudio(audioConfig.copy(clipGuardEnabled = !audioConfig.clipGuardEnabled))
            }
            SheetSelectableChip("Mute", audioConfig.muted, EmberfrostColors.CrimsonClip) {
                onUpdateAudio(audioConfig.copy(muted = !audioConfig.muted))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioVideoColorSheet(
    config: VideoRecordingConfig,
    logPreview: LogPreviewProfile,
    lutMode: MonitorLutMode,
    onUpdateConfig: (VideoRecordingConfig) -> Unit,
    onSelectLogPreview: (LogPreviewProfile) -> Unit,
    onSelectLutMode: (MonitorLutMode) -> Unit,
    onDismiss: () -> Unit
) {
    SheetCardContainer(title = "Video Color & Preview LUT", onDismiss = onDismiss) {
        SheetSectionTitle("Dynamic Range")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            VideoHdrMode.entries.forEach { h ->
                SheetSelectableChip(h.label, config.hdrMode == h) {
                    onUpdateConfig(config.copy(hdrMode = h))
                    if (h != VideoHdrMode.SDR_8BIT && logPreview == LogPreviewProfile.REC709_NONE) {
                        onSelectLogPreview(LogPreviewProfile.HLG10_TO_SDR)
                    } else if (h == VideoHdrMode.SDR_8BIT && logPreview == LogPreviewProfile.HLG10_TO_SDR) {
                        onSelectLogPreview(LogPreviewProfile.REC709_NONE)
                    }
                }
            }
        }

        SheetSectionTitle("Log Preview Curve")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LogPreviewProfile.entries.forEach { lp ->
                SheetSelectableChip(lp.label, logPreview == lp, EmberfrostColors.FrostCyan) {
                    onSelectLogPreview(lp)
                }
            }
        }

        SheetSectionTitle("Monitor LUT Mode")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MonitorLutMode.entries.forEach { lm ->
                SheetSelectableChip(lm.label, lutMode == lm) { onSelectLutMode(lm) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioVideoStabilizationSheet(
    videoControl: VideoExposureControlState,
    onUpdateVideoControl: (VideoExposureControlState) -> Unit,
    onDismiss: () -> Unit
) {
    SheetCardContainer(title = "Video Stabilization", onDismiss = onDismiss) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            VideoStabilizationMode.entries.forEach { st ->
                SheetSelectableChip(st.label, videoControl.stabilizationMode == st) {
                    onUpdateVideoControl(videoControl.copy(stabilizationMode = st))
                    onDismiss()
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioVideoAnamorphicSheet(
    desqueeze: AnamorphicDesqueeze,
    onSelectDesqueeze: (AnamorphicDesqueeze) -> Unit,
    onDismiss: () -> Unit
) {
    SheetCardContainer(title = "Anamorphic Desqueeze", onDismiss = onDismiss) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AnamorphicDesqueeze.entries.forEach { d ->
                SheetSelectableChip(d.label, desqueeze == d, EmberfrostColors.FrostCyan) {
                    onSelectDesqueeze(d)
                    onDismiss()
                }
            }
        }
    }
}

/**
 * Sub-mode selector sheet for the 3 mode families (Photo / Video / Studio),
 * ensuring every v1.9.0 mode (HDR, NIGHT, FOCUS, V-ND, V-GND, PRO, VIDEO) stays reachable.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModeFamilySubModeSheet(
    target: ViewfinderSheetTarget,
    uiState: ViewfinderUiState,
    onSelectPhotoSubMode: (PhotoSubMode) -> Unit,
    onSelectVideoSubMode: (VideoSubMode) -> Unit,
    onSelectStudioSubMode: (StudioSubMode) -> Unit,
    onDismiss: () -> Unit
) {
    when (target) {
        ViewfinderSheetTarget.PHOTO_SUBMODES -> {
            SheetCardContainer(title = "Photo Modes", onDismiss = onDismiss) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PhotoSubMode.entries.forEach { sm ->
                        SheetSelectableChip(sm.label, uiState.photoSubMode == sm) {
                            onSelectPhotoSubMode(sm)
                            onDismiss()
                        }
                    }
                }
            }
        }
        ViewfinderSheetTarget.VIDEO_SUBMODES -> {
            SheetCardContainer(title = "Video & Motion Modes", onDismiss = onDismiss) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoSubMode.entries.forEach { sm ->
                        SheetSelectableChip(sm.label, uiState.videoSubMode == sm, EmberfrostColors.CrimsonClip) {
                            onSelectVideoSubMode(sm)
                            onDismiss()
                        }
                    }
                }
            }
        }
        ViewfinderSheetTarget.STUDIO_SUBMODES -> {
            SheetCardContainer(title = "Studio Capture Engines", onDismiss = onDismiss) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudioSubMode.entries.forEach { sm ->
                        SheetSelectableChip(sm.label, uiState.studioSubMode == sm, EmberfrostColors.FrostCyan) {
                            onSelectStudioSubMode(sm)
                            onDismiss()
                        }
                    }
                }
            }
        }
        else -> Unit
    }
}
