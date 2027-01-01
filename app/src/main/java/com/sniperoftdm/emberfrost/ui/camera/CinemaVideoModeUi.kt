package com.sniperoftdm.emberfrost.ui.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
import com.sniperoftdm.emberfrost.video.AudioTelemetryState
import com.sniperoftdm.emberfrost.video.BitrateCalculator
import com.sniperoftdm.emberfrost.video.BitratePreset
import com.sniperoftdm.emberfrost.video.EffectiveVideoCapabilities
import com.sniperoftdm.emberfrost.video.VideoCapabilitiesProber
import com.sniperoftdm.emberfrost.video.VideoCodecOption
import com.sniperoftdm.emberfrost.video.VideoContainerFormat
import com.sniperoftdm.emberfrost.video.VideoHdrMode
import com.sniperoftdm.emberfrost.video.VideoRecordTransportState
import com.sniperoftdm.emberfrost.video.VideoRecordingConfig
import com.sniperoftdm.emberfrost.video.VideoResolutionPreset

/**
 * Cinema Video Viewfinder Tally, SMPTE Timecode, Stereo VU/PPM Audio Meters & Pause/Marker HUD.
 * Strictly renders during active recording (RECORDING / PAUSED):
 * - Top-left REC tally (red dot + SMPTE HH:MM:SS:FF)
 * - Compact stereo VU/PPM meters + Pause/+Marker when HUD is not hidden
 * - Storage countdown ONLY when free space < 20% or user toggles it
 * - Swipe-down hides extra HUD while preserving REC tally + timecode
 */
@Composable
fun CinemaVideoOverlayHud(
    transportState: VideoRecordTransportState,
    smpteTimecode: String,
    recordingConfig: VideoRecordingConfig,
    audioTelemetry: AudioTelemetryState,
    remainingStorageSec: Long,
    markerCount: Int,
    vfrWarning: Boolean,
    logPreviewProfile: LogPreviewProfile,
    desqueeze: AnamorphicDesqueeze,
    onPauseResume: () -> Unit,
    onAddMarker: () -> Unit,
    storageFreeFraction: Float = 1.0f,
    showStorageCountdownToggle: Boolean = false,
    hudHidden: Boolean = false,
    modifier: Modifier = Modifier
) {
    val hudDesc = ViewfinderStateReducer.buildCinemaHudDescriptor(
        transportState = transportState,
        storageFreeFraction = storageFreeFraction,
        showStorageCountdownToggle = showStorageCountdownToggle,
        hudHidden = hudHidden
    )
    if (!hudDesc.isRecordingActive) return

    val isRec = transportState == VideoRecordTransportState.RECORDING
    val isPaused = transportState == VideoRecordTransportState.PAUSED

    Box(modifier = modifier.fillMaxSize()) {
        // Red/Amber Cinema Tally Border while actively recording or paused (matches 24dp viewport)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(
                    width = 2.5.dp,
                    color = (if (isRec) EmberfrostColors.CrimsonClip else EmberfrostColors.AmberWarn).copy(alpha = 0.85f),
                    shape = RoundedCornerShape(24.dp)
                )
        )

        // Top-Left REC Tally + SMPTE Timecode (always kept visible even when extra HUD is swiped away)
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(EmberfrostColors.SurfaceGlass)
                    .border(
                        1.dp,
                        (if (isRec) EmberfrostColors.CrimsonClip else EmberfrostColors.AmberWarn).copy(alpha = 0.7f),
                        CircleShape
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (isRec) EmberfrostColors.CrimsonClip else EmberfrostColors.AmberWarn)
                )
                Text(
                    text = if (isRec) "REC" else "PAUSED",
                    color = if (isRec) EmberfrostColors.CrimsonClip else EmberfrostColors.AmberWarn,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = smpteTimecode,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                if (hudDesc.showStorageCountdown) {
                    Text(
                        text = formatRemainingTime(remainingStorageSec),
                        color = if (remainingStorageSec < 120L || storageFreeFraction < 0.20f) {
                            EmberfrostColors.AmberWarn
                        } else EmberfrostColors.EmeraldOk,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            if (!hudHidden) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VideoMiniBadge(
                        "${recordingConfig.codec.label} · ${recordingConfig.resolution.label}${recordingConfig.fps}",
                        EmberfrostColors.FrostCyan
                    )
                    logPreviewProfile.badgeText?.let { badge ->
                        VideoMiniBadge(badge, EmberfrostColors.AmberWarn)
                    }
                    if (desqueeze != AnamorphicDesqueeze.OFF) {
                        VideoMiniBadge("DESQ ${desqueeze.label}", EmberfrostColors.FrostCyan)
                    }
                    if (vfrWarning) {
                        VideoMiniBadge("VFR JITTER", EmberfrostColors.CrimsonClip)
                    }
                    if (markerCount > 0) {
                        VideoMiniBadge("M:$markerCount", EmberfrostColors.EmberPrimary)
                    }
                }
                audioTelemetry.hotPlugFallbackMessage?.let { notice ->
                    VideoMiniBadge(notice, EmberfrostColors.AmberWarn)
                }
            }
        }

        // Bottom-Left Stereo VU/PPM Audio Level Meter + Live Pause / +Marker controls (hidden when HUD swiped away)
        if (hudDesc.showVuMeters) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (hudDesc.showPauseAndMarker) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (isPaused) "RESUME" else "PAUSE",
                            color = EmberfrostColors.TextOnAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(EmberfrostColors.AmberWarn)
                                .semantics {
                                    contentDescription = if (isPaused) "Resume video recording" else "Pause video recording"
                                }
                                .clickable(role = Role.Button, onClick = onPauseResume)
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                        Text(
                            text = "+ MARKER",
                            color = EmberfrostColors.TextOnAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(EmberfrostColors.EmberPrimary)
                                .semantics { contentDescription = "Add timeline marker" }
                                .clickable(role = Role.Button, onClick = onAddMarker)
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }

                StereoAudioVuPpmMeterCard(telemetry = audioTelemetry)
            }
        }
    }
}

@Composable
fun StereoAudioVuPpmMeterCard(
    telemetry: AudioTelemetryState,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(164.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(EmberfrostColors.SurfaceGlass)
            .border(0.75.dp, EmberfrostColors.CardRimBrush, RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = telemetry.activeRoute.label.uppercase(),
                color = EmberfrostColors.TextSecondary,
                fontSize = 8.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            val gr = telemetry.gainReductionDb
            Text(
                text = if (gr > 0.2f) "LIM -${"%.1f".format(gr)}dB" else "${"%.0f".format(telemetry.ppmLeftDbfs)} dBFS",
                color = if (telemetry.clippedLeft || telemetry.clippedRight) {
                    EmberfrostColors.CrimsonClip
                } else if (gr > 0.2f) {
                    EmberfrostColors.AmberWarn
                } else EmberfrostColors.FrostCyan,
                fontSize = 8.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        AudioMeterChannelBar("L", telemetry.vuLeftDbfs, telemetry.ppmLeftDbfs, telemetry.peakHoldLeftDbfs, telemetry.clippedLeft)
        AudioMeterChannelBar("R", telemetry.vuRightDbfs, telemetry.ppmRightDbfs, telemetry.peakHoldRightDbfs, telemetry.clippedRight)
    }
}

@Composable
private fun AudioMeterChannelBar(
    channel: String,
    vuDbfs: Float,
    ppmDbfs: Float,
    peakHoldDbfs: Float,
    clipped: Boolean
) {
    fun norm(db: Float): Float = ((db + 60f) / 60f).coerceIn(0f, 1f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(channel, color = EmberfrostColors.TextMuted, fontSize = 8.sp, fontFamily = FontFamily.Monospace)
        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
        ) {
            drawRoundRect(Color(0xFF1E293B), cornerRadius = CornerRadius(3f, 3f))
            val ppmW = size.width * norm(ppmDbfs)
            val vuW = size.width * norm(vuDbfs)
            val barColor = when {
                ppmDbfs >= -1.5f -> Color(0xFFEF4444)
                ppmDbfs >= -9.0f -> Color(0xFFF59E0B)
                else -> Color(0xFF22C55E)
            }
            if (ppmW > 1f) {
                drawRoundRect(barColor.copy(alpha = 0.55f), size = Size(ppmW, size.height), cornerRadius = CornerRadius(3f, 3f))
            }
            if (vuW > 1f) {
                drawRoundRect(barColor, size = Size(vuW, size.height), cornerRadius = CornerRadius(3f, 3f))
            }
            val holdX = (size.width * norm(peakHoldDbfs)).coerceIn(1f, size.width - 2f)
            drawLine(Color.White, Offset(holdX, 0f), Offset(holdX, size.height), strokeWidth = 2f)
        }
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (clipped) EmberfrostColors.CrimsonClip else Color(0xFF1E293B))
        )
    }
}

/**
 * Compact Cinema Video Configuration Strip (Codec, Res/FPS, HDR, Container, Proxy, Stab, Desqueeze, Log LUT & Audio).
 * Strictly filters resolution and FPS chips against effective intersected sensor+codec capabilities
 * and uses FlowRow wrapping so no option ever clips off-screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CinemaVideoSettingsDrawer(
    config: VideoRecordingConfig,
    audioConfig: AudioCaptureConfig,
    videoControl: VideoExposureControlState,
    desqueeze: AnamorphicDesqueeze,
    logPreview: LogPreviewProfile,
    lutMode: MonitorLutMode,
    onUpdateConfig: (VideoRecordingConfig) -> Unit,
    onUpdateAudio: (AudioCaptureConfig) -> Unit,
    onUpdateVideoControl: (VideoExposureControlState) -> Unit,
    onSelectDesqueeze: (AnamorphicDesqueeze) -> Unit,
    onSelectLogPreview: (LogPreviewProfile) -> Unit,
    onSelectLutMode: (MonitorLutMode) -> Unit,
    effectiveCapabilities: EffectiveVideoCapabilities = VideoCapabilitiesProber.intersectFromProbed(config.codec, emptyList(), null),
    onCapabilityClampNotice: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val bitrateMbps = BitrateCalculator.computeBitrateBps(config) / 1_000_000f
    val supportedRes = effectiveCapabilities.supportedResolutions
    val supportedFps = effectiveCapabilities.supportedFpsFor(config.resolution).ifEmpty { listOf(30) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xEE0D121D))
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "VIDEO SETTINGS · MAX ${effectiveCapabilities.auditReport.effectiveMax.label}",
                color = EmberfrostColors.EmberPrimary,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            Text("${"%.0f".format(bitrateMbps)} Mbps · ${config.container.label}", color = EmberfrostColors.FrostCyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        }

        // Group 1: Codec + Sensor-Clamped Resolution + FPS
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            VideoCodecOption.entries.forEach { c ->
                VideoSettingChip(c.label, config.codec == c) {
                    val clamped = VideoCapabilitiesProber.clampConfig(config.copy(codec = c), effectiveCapabilities)
                    onUpdateConfig(clamped.config)
                    clamped.friendlyNotice?.let(onCapabilityClampNotice)
                }
            }
            supportedRes.forEach { r ->
                VideoSettingChip(r.label, config.resolution == r) {
                    val clamped = VideoCapabilitiesProber.clampConfig(config.copy(resolution = r), effectiveCapabilities)
                    onUpdateConfig(clamped.config)
                    clamped.friendlyNotice?.let(onCapabilityClampNotice)
                }
            }
            supportedFps.forEach { fps ->
                VideoSettingChip("${fps}fps", config.fps == fps) {
                    val clamped = VideoCapabilitiesProber.clampConfig(config.copy(fps = fps), effectiveCapabilities)
                    onUpdateConfig(clamped.config)
                    clamped.friendlyNotice?.let(onCapabilityClampNotice)
                }
            }
        }

        // Group 2: HDR + Bitrate + Container + 1080p Proxy
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            VideoHdrMode.entries.forEach { h ->
                VideoSettingChip(h.label, config.hdrMode == h) {
                    onUpdateConfig(config.copy(hdrMode = h))
                    if (h != VideoHdrMode.SDR_8BIT && logPreview == LogPreviewProfile.REC709_NONE) {
                        onSelectLogPreview(LogPreviewProfile.HLG10_TO_SDR)
                    } else if (h == VideoHdrMode.SDR_8BIT && logPreview == LogPreviewProfile.HLG10_TO_SDR) {
                        onSelectLogPreview(LogPreviewProfile.REC709_NONE)
                    }
                }
            }
            BitratePreset.entries.forEach { bp ->
                VideoSettingChip(bp.label, config.bitratePreset == bp) { onUpdateConfig(config.copy(bitratePreset = bp)) }
            }
            VideoContainerFormat.supportedEntries().forEach { ct ->
                VideoSettingChip(ct.label, config.container == ct) { onUpdateConfig(config.copy(container = ct)) }
            }
            VideoSettingChip("1080p Proxy", config.enableProxy1080p) {
                onUpdateConfig(config.copy(enableProxy1080p = !config.enableProxy1080p))
            }
        }

        // Group 3: Stabilization + Exposure Priority + Video AF
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            VideoStabilizationMode.entries.forEach { st ->
                VideoSettingChip("Stab: ${st.label}", videoControl.stabilizationMode == st) {
                    onUpdateVideoControl(videoControl.copy(stabilizationMode = st))
                }
            }
            ExposurePriorityMode.entries.forEach { pm ->
                VideoSettingChip("Exp: ${pm.label}", videoControl.priorityMode == pm) {
                    onUpdateVideoControl(videoControl.copy(priorityMode = pm))
                }
            }
            VideoAfMode.entries.forEach { af ->
                VideoSettingChip(af.label, videoControl.afMode == af) {
                    onUpdateVideoControl(videoControl.copy(afMode = af))
                }
            }
        }

        // Group 4: Desqueeze + Log Preview + LUT Bake/Monitor + Audio Route/Guard/Mute
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            AnamorphicDesqueeze.entries.forEach { d ->
                VideoSettingChip("Anam: ${d.label}", desqueeze == d) { onSelectDesqueeze(d) }
            }
            LogPreviewProfile.entries.forEach { lp ->
                VideoSettingChip(lp.label, logPreview == lp) { onSelectLogPreview(lp) }
            }
            MonitorLutMode.entries.forEach { lm ->
                VideoSettingChip(lm.label, lutMode == lm) { onSelectLutMode(lm) }
            }
            AudioInputRoute.entries.forEach { r ->
                VideoSettingChip(r.label, audioConfig.inputRoute == r) { onUpdateAudio(audioConfig.copy(inputRoute = r)) }
            }
            AudioChannelMode.entries.forEach { ch ->
                VideoSettingChip(ch.label, audioConfig.channelMode == ch) { onUpdateAudio(audioConfig.copy(channelMode = ch)) }
            }
            AudioSampleRate.entries.forEach { sr ->
                VideoSettingChip(sr.label, audioConfig.sampleRate == sr) { onUpdateAudio(audioConfig.copy(sampleRate = sr)) }
            }
            VideoSettingChip("Clip Guard", audioConfig.clipGuardEnabled) {
                onUpdateAudio(audioConfig.copy(clipGuardEnabled = !audioConfig.clipGuardEnabled))
            }
            VideoSettingChip("Mute", audioConfig.muted) {
                onUpdateAudio(audioConfig.copy(muted = !audioConfig.muted))
            }
        }
    }
}

@Composable
private fun VideoMiniBadge(text: String, accent: Color) {
    Text(
        text = text,
        color = accent,
        fontSize = 9.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xCC06080D))
            .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun VideoSettingChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        color = if (selected) Color.Black else EmberfrostColors.TextSecondary,
        fontSize = 9.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) EmberfrostColors.EmberPrimary else EmberfrostColors.SurfaceElevated)
            .border(1.dp, if (selected) EmberfrostColors.EmberPrimary else EmberfrostColors.HairlineBorder, RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 4.dp)
    )
}

private fun formatRemainingTime(sec: Long): String {
    val s = sec.coerceAtLeast(0L)
    val h = s / 3600L
    val m = (s % 3600L) / 60L
    return if (h > 0) "${h}h${"%02d".format(m)}m" else "${m}m${"%02d".format(s % 60L)}s"
}
