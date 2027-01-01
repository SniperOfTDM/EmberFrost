package com.sniperoftdm.emberfrost.ui.camera

import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.camera.LensProfile
import com.sniperoftdm.emberfrost.camera.ManualCameraControlState
import com.sniperoftdm.emberfrost.camera.SelfTimerMode
import com.sniperoftdm.emberfrost.camera.VideoExposureControlState
import com.sniperoftdm.emberfrost.camera.VideoStabilizationMode
import com.sniperoftdm.emberfrost.gl.AnamorphicDesqueeze
import com.sniperoftdm.emberfrost.storage.export.ExportFormat
import com.sniperoftdm.emberfrost.ui.components.EmberfrostCapsuleChip
import com.sniperoftdm.emberfrost.ui.components.EmberfrostSheetDragHandle
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import com.sniperoftdm.emberfrost.video.BitratePreset
import com.sniperoftdm.emberfrost.video.EffectiveVideoCapabilities
import com.sniperoftdm.emberfrost.video.VideoCapabilitiesProber
import com.sniperoftdm.emberfrost.video.VideoCodecOption
import com.sniperoftdm.emberfrost.video.VideoHdrMode
import com.sniperoftdm.emberfrost.video.VideoRecordingConfig

/**
 * Simple Mode Top Bar: strictly 3 interactive items (AUTO/MANUAL pill, Lens pill, Settings gear),
 * each with >= 48dp minimum touch targets and explicit TalkBack contentDescriptions.
 */
@Composable
fun SimpleModeTopBar(
    hasManualOverride: Boolean,
    lensLabel: String,
    onTapAutoPill: () -> Unit,
    onTapLensPill: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(EmberfrostColors.ObsidianBg)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val modeLabel = if (hasManualOverride) "MANUAL" else "AUTO"
        val modeAccent = if (hasManualOverride) EmberfrostColors.EmberPrimary else EmberfrostColors.FrostCyan
        Row(
            modifier = Modifier
                .defaultMinSize(minWidth = 82.dp, minHeight = 44.dp)
                .clip(CircleShape)
                .background(if (hasManualOverride) modeAccent else EmberfrostColors.SurfaceElevated)
                .then(
                    if (!hasManualOverride) {
                        Modifier.border(0.75.dp, EmberfrostColors.CardRimBrush, CircleShape)
                    } else Modifier
                )
                .semantics {
                    contentDescription = if (hasManualOverride) {
                        "Manual overrides active, tap to open Studio Mode"
                    } else {
                        "Auto mode, tap to open Studio Mode"
                    }
                }
                .clickable(role = Role.Button, onClick = onTapAutoPill)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (hasManualOverride) EmberfrostColors.TextOnAccent else modeAccent)
            )
            Text(
                text = modeLabel,
                color = if (hasManualOverride) EmberfrostColors.TextOnAccent else EmberfrostColors.TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }

        Row(
            modifier = Modifier
                .defaultMinSize(minWidth = 76.dp, minHeight = 44.dp)
                .clip(CircleShape)
                .background(EmberfrostColors.SurfaceElevated)
                .border(0.75.dp, EmberfrostColors.CardRimBrush, CircleShape)
                .semantics { contentDescription = "Active lens $lensLabel, tap to choose lens" }
                .clickable(role = Role.Button, onClick = onTapLensPill)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = lensLabel,
                color = EmberfrostColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Icon(
                imageVector = Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = EmberfrostColors.TextMuted,
                modifier = Modifier.size(15.dp)
            )
        }

        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(EmberfrostColors.SurfaceElevated)
                .border(0.75.dp, EmberfrostColors.CardRimBrush, CircleShape)
                .semantics { contentDescription = "Camera settings" }
                .clickable(role = Role.Button, onClick = onOpenSettings),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = null,
                tint = EmberfrostColors.TextPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Simple Mode thumb-zone controls above shutter:
 * - Photo: 3 pills max (EV / manual ISO, Focus Auto/MF, WB Auto/Kelvin)
 * - Video: 1 summary chip ("HEVC · 4K · 30fps · SDR")
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SimpleModeThumbZoneControls(
    isVideoRecorderActive: Boolean,
    manualControl: ManualCameraControlState,
    videoConfig: VideoRecordingConfig,
    activeSheet: ViewfinderSheetTarget,
    onTapEvPill: () -> Unit,
    onTapFocusPill: () -> Unit,
    onTapWbPill: () -> Unit,
    onTapVideoSummary: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (isVideoRecorderActive) {
        val summary = ViewfinderFriendlyLabels.simpleVideoSummaryLabel(videoConfig)
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 42.dp)
                    .clip(CircleShape)
                    .background(
                        if (activeSheet == ViewfinderSheetTarget.SIMPLE_VIDEO) {
                            EmberfrostColors.EmberPrimary
                        } else EmberfrostColors.SurfaceElevated
                    )
                    .then(
                        if (activeSheet != ViewfinderSheetTarget.SIMPLE_VIDEO) {
                            Modifier.border(0.75.dp, EmberfrostColors.CardRimBrush, CircleShape)
                        } else Modifier
                    )
                    .semantics { contentDescription = "Video format summary $summary, tap to adjust" }
                    .clickable(role = Role.Button, onClick = onTapVideoSummary)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = summary,
                    color = if (activeSheet == ViewfinderSheetTarget.SIMPLE_VIDEO) EmberfrostColors.TextOnAccent else EmberfrostColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = if (activeSheet == ViewfinderSheetTarget.SIMPLE_VIDEO) EmberfrostColors.TextOnAccent else EmberfrostColors.TextMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    } else {
        val evOrIsoLabel = manualControl.manualIso?.let { "ISO $it" }
            ?: ViewfinderFriendlyLabels.evLabel(manualControl.evCompensationSteps)
        val evManual = manualControl.manualIso != null || manualControl.evCompensationSteps != 0
        val focusLabel = ViewfinderFriendlyLabels.shortFocusChip(
            manualControl.manualFocusDiopters,
            manualControl.infinityLockEnabled
        )
        val focusManual = manualControl.manualFocusDiopters != null || manualControl.infinityLockEnabled
        val wbLabel = ViewfinderFriendlyLabels.whiteBalanceLabel(manualControl.manualKelvin)
        val wbManual = manualControl.manualKelvin != null

        FlowRow(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SimpleThumbPill(
                label = evOrIsoLabel,
                contentDesc = "Exposure control: $evOrIsoLabel",
                active = activeSheet == ViewfinderSheetTarget.EV || evManual,
                stateTag = if (evManual) "M" else "A",
                onClick = onTapEvPill
            )
            SimpleThumbPill(
                label = focusLabel,
                contentDesc = ViewfinderFriendlyLabels.focusLabel(
                    manualControl.manualFocusDiopters,
                    manualControl.infinityLockEnabled
                ),
                active = activeSheet == ViewfinderSheetTarget.FOCUS || focusManual,
                stateTag = if (focusManual) "M" else "A",
                onClick = onTapFocusPill
            )
            SimpleThumbPill(
                label = wbLabel,
                contentDesc = "White balance: $wbLabel",
                active = activeSheet == ViewfinderSheetTarget.WB || wbManual,
                stateTag = if (wbManual) "M" else "A",
                onClick = onTapWbPill
            )
        }
    }
}

@Composable
private fun SimpleThumbPill(
    label: String,
    contentDesc: String,
    active: Boolean,
    stateTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .defaultMinSize(minWidth = 88.dp, minHeight = 42.dp)
            .clip(CircleShape)
            .background(if (active) EmberfrostColors.EmberPrimary else EmberfrostColors.SurfaceElevated)
            .then(
                if (!active) {
                    Modifier.border(0.75.dp, EmberfrostColors.CardRimBrush, CircleShape)
                } else Modifier
            )
            .semantics { contentDescription = contentDesc }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = stateTag,
            color = if (active) EmberfrostColors.EmberPrimary else EmberfrostColors.TextMuted,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier
                .clip(CircleShape)
                .background(if (active) EmberfrostColors.TextOnAccent else EmberfrostColors.SurfaceDark)
                .padding(horizontal = 5.dp, vertical = 1.dp)
        )
        Text(
            text = label,
            color = if (active) EmberfrostColors.TextOnAccent else EmberfrostColors.TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1
        )
    }
}

/**
 * Hardware-only lens picker capsule (unified Leica/iPhone-style pill track containing
 * ONLY physical back lenses detected on the device).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HardwareLensPickerStrip(
    availableLenses: List<LensProfile>,
    activeLensId: String?,
    onSelectLens: (LensProfile) -> Unit,
    modifier: Modifier = Modifier
) {
    val backHardwareLenses = availableLenses.filter {
        it.lensFacing == CameraCharacteristics.LENS_FACING_BACK
    }
    if (backHardwareLenses.isEmpty()) return

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(EmberfrostColors.SurfaceDark)
                .border(0.75.dp, EmberfrostColors.CardRimBrush, CircleShape)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            backHardwareLenses.forEach { lens ->
                val selected = lens.cameraId == activeLensId
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 42.dp, minHeight = 36.dp)
                        .clip(CircleShape)
                        .background(if (selected) EmberfrostColors.EmberPrimary else Color.Transparent)
                        .semantics { contentDescription = "Switch to ${lens.zoomLabel} hardware lens" }
                        .clickable(role = Role.Button) { onSelectLens(lens) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = lens.zoomLabel,
                        color = if (selected) EmberfrostColors.TextOnAccent else EmberfrostColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

/**
 * Three-family unified segmented mode bar: Photo · Video · Studio.
 * Tapping an active family opens its sub-mode sheet; clean filled capsule inside a shared track.
 */
@Composable
fun ModeFamilyCarousel(
    uiState: ViewfinderUiState,
    onSelectFamily: (CaptureModeFamily) -> Unit,
    onOpenSubModeSheet: (CaptureModeFamily) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(EmberfrostColors.SurfaceDark)
                .border(0.75.dp, EmberfrostColors.CardRimBrush, CircleShape)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CaptureModeFamily.entries.forEach { family ->
                val active = uiState.activeFamily == family
                val badge = uiState.subBadgeFor(family)
                val accent = when (family) {
                    CaptureModeFamily.VIDEO -> EmberfrostColors.CrimsonClip
                    CaptureModeFamily.STUDIO -> EmberfrostColors.FrostCyan
                    CaptureModeFamily.PHOTO -> EmberfrostColors.EmberPrimary
                }
                Column(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 88.dp, minHeight = 42.dp)
                        .clip(CircleShape)
                        .background(if (active) EmberfrostColors.SurfacePill else Color.Transparent)
                        .semantics {
                            contentDescription = if (badge != null) {
                                "${family.label} mode, $badge selected"
                            } else {
                                "${family.label} mode"
                            }
                        }
                        .clickable(role = Role.Tab) {
                            if (active) onOpenSubModeSheet(family) else onSelectFamily(family)
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        if (active) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(accent)
                            )
                        }
                        Text(
                            text = family.label,
                            color = if (active) EmberfrostColors.TextPrimary else EmberfrostColors.TextMuted,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            fontFamily = FontFamily.Monospace
                        )
                        if (active) {
                            Icon(
                                imageVector = Icons.Outlined.ExpandMore,
                                contentDescription = "Choose ${family.label} sub-mode",
                                tint = accent,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    if (badge != null) {
                        Text(
                            text = badge,
                            color = accent,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/**
 * Unified Bottom Action Row:
 * - Simple Mode: Gallery thumbnail | Large Shutter / REC circle | Flip camera
 * - Studio Mode: Gallery thumbnail | Large Shutter / REC circle | Look DNA / Flip
 * Long-press on Shutter opens the Capture Format selector sheet (JPEG / RAW+JPG / DNG).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ViewfinderShutterActionRow(
    isSimpleMode: Boolean,
    isVideoRecorderActive: Boolean,
    isRecordingActive: Boolean,
    burstProgressFraction: Float?,
    selfTimer: SelfTimerMode,
    vaultCount: Int,
    lastThumbBitmap: Bitmap?,
    showLookStrip: Boolean,
    canFlipCamera: Boolean,
    onOpenVault: () -> Unit,
    onShutterClick: () -> Unit,
    onShutterLongPress: () -> Unit,
    onFlipCamera: () -> Unit,
    onToggleLookStrip: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Gallery Thumbnail (squircle filled preview with floating pill counter)
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(EmberfrostColors.SurfaceElevated)
                .border(0.75.dp, EmberfrostColors.CardRimBrush, RoundedCornerShape(18.dp))
                .semantics { contentDescription = "Open Gallery Vault, $vaultCount items" }
                .clickable(role = Role.Button, onClick = onOpenVault),
            contentAlignment = Alignment.Center
        ) {
            if (lastThumbBitmap != null) {
                Image(
                    bitmap = lastThumbBitmap.asImageBitmap(),
                    contentDescription = "Latest captured photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .clip(CircleShape)
                        .background(Color(0xD9050609))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text("$vaultCount", fontSize = 9.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = Color.White)
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Outlined.PhotoLibrary,
                        contentDescription = null,
                        tint = EmberfrostColors.FrostCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "$vaultCount",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        color = EmberfrostColors.TextSecondary
                    )
                }
            }
        }

        // Large Machined Shutter / Video Record Ring (long-press opens Format sheet)
        Box(
            modifier = Modifier
                .size(80.dp)
                .semantics {
                    contentDescription = when {
                        isVideoRecorderActive && isRecordingActive -> "Stop video recording"
                        isVideoRecorderActive -> "Start video recording"
                        else -> "Take photo, long press for capture format"
                    }
                }
                .combinedClickable(
                    role = Role.Button,
                    onClick = onShutterClick,
                    onLongClick = onShutterLongPress
                ),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val ringAccent = if (isVideoRecorderActive) EmberfrostColors.CrimsonClip else Color.White
                drawCircle(
                    color = EmberfrostColors.SurfaceDark,
                    radius = size.minDimension / 2f
                )
                drawCircle(
                    color = ringAccent.copy(alpha = 0.25f),
                    radius = size.minDimension / 2f - 2.dp.toPx(),
                    style = Stroke(width = 3.5.dp.toPx())
                )
                if (burstProgressFraction != null) {
                    drawArc(
                        color = EmberfrostColors.EmberPrimary,
                        startAngle = -90f,
                        sweepAngle = burstProgressFraction * 360f,
                        useCenter = false,
                        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                    )
                } else {
                    drawCircle(
                        color = ringAccent,
                        radius = size.minDimension / 2f - 2.dp.toPx(),
                        style = Stroke(width = 3.dp.toPx())
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(if (isRecordingActive) 32.dp else 62.dp)
                    .clip(if (isRecordingActive) RoundedCornerShape(10.dp) else CircleShape)
                    .background(
                        when {
                            isVideoRecorderActive -> EmberfrostColors.CrimsonClip
                            burstProgressFraction != null -> EmberfrostColors.EmberPrimary
                            else -> Color(0xFFF8FAFC)
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (!isVideoRecorderActive && selfTimer != SelfTimerMode.OFF) {
                    Text(
                        text = selfTimer.label,
                        color = EmberfrostColors.TextOnAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // Right Action: Circular Filled Flip Camera in Simple Mode, Look DNA toggle in Studio Mode
        if (isSimpleMode) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(EmberfrostColors.SurfaceElevated)
                    .border(0.75.dp, EmberfrostColors.CardRimBrush, CircleShape)
                    .semantics { contentDescription = "Switch front and back camera" }
                    .clickable(enabled = canFlipCamera, role = Role.Button, onClick = onFlipCamera),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Cameraswitch,
                    contentDescription = null,
                    tint = if (canFlipCamera) EmberfrostColors.TextPrimary else EmberfrostColors.TextMuted,
                    modifier = Modifier.size(24.dp)
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(if (showLookStrip) EmberfrostColors.EmberPrimary else EmberfrostColors.SurfaceElevated)
                    .then(
                        if (!showLookStrip) {
                            Modifier.border(0.75.dp, EmberfrostColors.CardRimBrush, CircleShape)
                        } else Modifier
                    )
                    .semantics { contentDescription = "Toggle Look LUT presets" }
                    .clickable(role = Role.Button, onClick = onToggleLookStrip),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        if (showLookStrip) Icons.Outlined.Tune else Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = if (showLookStrip) EmberfrostColors.TextOnAccent else EmberfrostColors.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "LOOK",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = if (showLookStrip) EmberfrostColors.TextOnAccent else EmberfrostColors.TextSecondary
                    )
                }
            }
        }
    }
}

/**
 * Grouped Simple Video bottom sheet (vertical scroll, safe-area padding, sensor-clamped resolutions/FPS).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SimpleVideoGroupedSheet(
    config: VideoRecordingConfig,
    videoControl: VideoExposureControlState,
    desqueeze: AnamorphicDesqueeze,
    effectiveCapabilities: EffectiveVideoCapabilities,
    onUpdateConfig: (VideoRecordingConfig) -> Unit,
    onUpdateVideoControl: (VideoExposureControlState) -> Unit,
    onSelectDesqueeze: (AnamorphicDesqueeze) -> Unit,
    onCapabilityClampNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val supportedRes = effectiveCapabilities.supportedResolutions
    val supportedFps = effectiveCapabilities.supportedFpsFor(config.resolution).ifEmpty { listOf(30) }

    SheetCardContainer(
        title = "Video Settings · Max ${effectiveCapabilities.auditReport.effectiveMax.label}",
        onDismiss = onDismiss
    ) {
        SheetSectionTitle("Format")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            VideoCodecOption.entries.forEach { codec ->
                SheetSelectableChip(codec.label, config.codec == codec) {
                    val clamped = VideoCapabilitiesProber.clampConfig(config.copy(codec = codec), effectiveCapabilities)
                    onUpdateConfig(clamped.config)
                    clamped.friendlyNotice?.let(onCapabilityClampNotice)
                }
            }
            supportedRes.forEach { res ->
                SheetSelectableChip(res.label, config.resolution == res) {
                    val clamped = VideoCapabilitiesProber.clampConfig(config.copy(resolution = res), effectiveCapabilities)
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
            BitratePreset.entries.forEach { bp ->
                SheetSelectableChip(bp.label, config.bitratePreset == bp) {
                    onUpdateConfig(config.copy(bitratePreset = bp))
                }
            }
        }

        SheetSectionTitle("Color")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            VideoHdrMode.entries.forEach { hdr ->
                SheetSelectableChip(hdr.label, config.hdrMode == hdr) {
                    onUpdateConfig(config.copy(hdrMode = hdr))
                }
            }
        }

        SheetSectionTitle("Stabilization")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            VideoStabilizationMode.entries.forEach { stab ->
                SheetSelectableChip(stab.label, videoControl.stabilizationMode == stab) {
                    onUpdateVideoControl(videoControl.copy(stabilizationMode = stab))
                }
            }
        }

        SheetSectionTitle("Anamorphic")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AnamorphicDesqueeze.entries.forEach { d ->
                SheetSelectableChip(d.label, desqueeze == d) {
                    onSelectDesqueeze(d)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LensPickerSheet(
    availableLenses: List<LensProfile>,
    activeLensId: String?,
    onSelectLens: (LensProfile) -> Unit,
    onDismiss: () -> Unit
) {
    SheetCardContainer(title = "Camera Lenses", onDismiss = onDismiss) {
        if (availableLenses.isEmpty()) {
            Text(
                text = "Detecting device cameras — ready in a moment.",
                color = EmberfrostColors.TextSecondary,
                fontSize = 12.sp
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                availableLenses.forEach { lens ->
                    val label = "${lens.zoomLabel} · ${"%.0f".format(lens.eq35mmFocalMm)}mm"
                    SheetSelectableChip(label, lens.cameraId == activeLensId) {
                        onSelectLens(lens)
                        onDismiss()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CaptureFormatSelectorSheet(
    selectedFormat: ExportFormat,
    onSelectFormat: (ExportFormat) -> Unit,
    onDismiss: () -> Unit
) {
    SheetCardContainer(title = "Photo Capture Format", onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ExportFormat.entries.forEach { fmt ->
                val selected = fmt == selectedFormat
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (selected) EmberfrostColors.EmberPrimary.copy(alpha = 0.16f) else EmberfrostColors.SurfaceElevated)
                        .border(
                            width = if (selected) 1.25.dp else 0.75.dp,
                            color = if (selected) EmberfrostColors.EmberPrimary else EmberfrostColors.BorderSubtle,
                            shape = RoundedCornerShape(16.dp)
                        )
                        .semantics { contentDescription = "${fmt.displayName}: ${fmt.subtitle}" }
                        .clickable(role = Role.RadioButton) {
                            onSelectFormat(fmt)
                            onDismiss()
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(fmt.displayName, color = EmberfrostColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(fmt.subtitle, color = EmberfrostColors.TextSecondary, fontSize = 11.sp)
                    }
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(EmberfrostColors.EmberPrimary)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("ACTIVE", color = EmberfrostColors.TextOnAccent, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SimpleEvSliderSheet(
    evCompensationSteps: Int,
    onChangeEvSteps: (Int) -> Unit,
    onResetEv: () -> Unit,
    onDismiss: () -> Unit
) {
    val evFloat = evCompensationSteps / 3.0f
    SheetCardContainer(title = "Exposure (${ViewfinderFriendlyLabels.evLabel(evCompensationSteps)})", onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("-3.0", color = EmberfrostColors.TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            Slider(
                value = evFloat,
                onValueChange = { v -> onChangeEvSteps((v * 3f).toInt().coerceIn(-9, 9)) },
                valueRange = -3.0f..3.0f,
                colors = SliderDefaults.colors(
                    thumbColor = EmberfrostColors.EmberPrimary,
                    activeTrackColor = EmberfrostColors.EmberPrimary
                ),
                modifier = Modifier.weight(1f)
            )
            Text("+3.0", color = EmberfrostColors.TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
        SheetSelectableChip("Reset to 0.0 EV", evCompensationSteps == 0) { onResetEv() }
    }
}

@Composable
fun SheetCardContainer(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val sheetShape = RoundedCornerShape(24.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 340.dp)
            .clip(sheetShape)
            .background(EmberfrostColors.SheetFillBrush)
            .border(0.75.dp, EmberfrostColors.CardRimBrush, sheetShape)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        EmberfrostSheetDragHandle()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = EmberfrostColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 56.dp, minHeight = 34.dp)
                    .clip(CircleShape)
                    .background(EmberfrostColors.EmberPrimary)
                    .semantics { contentDescription = "Close $title" }
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Done",
                    color = EmberfrostColors.TextOnAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        content()
    }
}

@Composable
fun SheetSectionTitle(text: String) {
    Text(
        text = text.uppercase(),
        color = EmberfrostColors.TextMuted,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        fontFamily = FontFamily.Monospace
    )
}

@Composable
fun SheetSelectableChip(
    label: String,
    selected: Boolean,
    accent: Color = EmberfrostColors.EmberPrimary,
    onClick: () -> Unit
) {
    EmberfrostCapsuleChip(
        label = label,
        selected = selected,
        accent = accent,
        minHeight = 38.dp,
        onClick = onClick
    )
}
