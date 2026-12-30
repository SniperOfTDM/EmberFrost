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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.sniperoftdm.emberfrost.camera.ManualCameraControlState
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import java.util.Locale

/**
 * Studio Mode Top Header: Studio badge (tap to return to Simple), HUD Drawer pill, Lens pill, Settings.
 */
@Composable
fun StudioModeTopBar(
    lensLabel: String,
    drawerOpen: Boolean,
    onReturnToSimple: () -> Unit,
    onToggleDrawer: () -> Unit,
    onTapLens: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(EmberfrostColors.ObsidianBg)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(EmberfrostColors.FrostCyan.copy(alpha = 0.18f))
                    .border(1.dp, EmberfrostColors.FrostCyan.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .semantics { contentDescription = "Studio Mode active, tap to switch to Simple Mode" }
                    .clickable(role = Role.Button, onClick = onReturnToSimple)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "STUDIO",
                    color = EmberfrostColors.FrostCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }

            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (drawerOpen) EmberfrostColors.EmberPrimary.copy(alpha = 0.22f) else EmberfrostColors.SurfaceElevated)
                    .border(1.dp, if (drawerOpen) EmberfrostColors.EmberPrimary else EmberfrostColors.HairlineBorder, RoundedCornerShape(10.dp))
                    .semantics { contentDescription = if (drawerOpen) "Close HUD drawer" else "Open HUD drawer" }
                    .clickable(role = Role.Button, onClick = onToggleDrawer)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = null,
                    tint = if (drawerOpen) EmberfrostColors.EmberPrimary else EmberfrostColors.TextSecondary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "HUD",
                    color = if (drawerOpen) EmberfrostColors.EmberPrimary else EmberfrostColors.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(EmberfrostColors.SurfaceElevated)
                    .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(10.dp))
                    .semantics { contentDescription = "Active lens $lensLabel, tap to pick lens" }
                    .clickable(role = Role.Button, onClick = onTapLens)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = lensLabel,
                    color = EmberfrostColors.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace
                )
            }

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = "Camera settings",
                    tint = EmberfrostColors.TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * Tap-to-adjust Studio telemetry strip replacing the permanent 6-pill manual bar:
 * `ISO 12110 · 1/14s · +0.0 EV · WB Auto · Focus: Auto` + AE/AF lock toggle.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioTapToAdjustTelemetryStrip(
    manualControl: ManualCameraControlState,
    lastIso: Int,
    lastExposureNs: Long,
    activeSheet: ViewfinderSheetTarget,
    onTapField: (StudioTelemetryField) -> Unit,
    onToggleAeLock: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isoText = "ISO ${manualControl.manualIso ?: lastIso}"
    val shutterText = ViewfinderFriendlyLabels.shutterLabel(manualControl.manualExposureNs ?: lastExposureNs)
    val evText = String.format(Locale.US, "%+.1f EV", manualControl.evCompensationSteps / 3.0)
    val wbText = ViewfinderFriendlyLabels.whiteBalanceLabel(manualControl.manualKelvin)
    val focusText = ViewfinderFriendlyLabels.shortFocusChip(
        manualControl.manualFocusDiopters,
        manualControl.infinityLockEnabled
    )

    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(EmberfrostColors.SurfaceDark)
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TelemetryTapToken(
            text = isoText,
            isManual = manualControl.manualIso != null,
            selected = activeSheet == ViewfinderSheetTarget.ISO,
            contentDesc = "Tap to adjust ISO, currently $isoText"
        ) { onTapField(StudioTelemetryField.ISO) }

        TelemetryTapToken(
            text = shutterText,
            isManual = manualControl.manualExposureNs != null,
            selected = activeSheet == ViewfinderSheetTarget.SHUTTER,
            contentDesc = "Tap to adjust shutter speed, currently $shutterText"
        ) { onTapField(StudioTelemetryField.SHUTTER) }

        TelemetryTapToken(
            text = evText,
            isManual = manualControl.evCompensationSteps != 0,
            selected = activeSheet == ViewfinderSheetTarget.EV,
            contentDesc = "Tap to adjust exposure compensation, currently $evText"
        ) { onTapField(StudioTelemetryField.EV) }

        TelemetryTapToken(
            text = wbText,
            isManual = manualControl.manualKelvin != null,
            selected = activeSheet == ViewfinderSheetTarget.WB,
            contentDesc = "Tap to adjust white balance, currently $wbText"
        ) { onTapField(StudioTelemetryField.WB) }

        TelemetryTapToken(
            text = focusText,
            isManual = manualControl.manualFocusDiopters != null || manualControl.infinityLockEnabled,
            selected = activeSheet == ViewfinderSheetTarget.FOCUS,
            contentDesc = "Tap to adjust focus, currently $focusText"
        ) { onTapField(StudioTelemetryField.FOCUS) }

        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = 36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (manualControl.aeLocked) EmberfrostColors.AmberWarn.copy(alpha = 0.22f) else EmberfrostColors.SurfaceElevated)
                .border(
                    1.dp,
                    if (manualControl.aeLocked) EmberfrostColors.AmberWarn else EmberfrostColors.HairlineBorder,
                    RoundedCornerShape(8.dp)
                )
                .semantics {
                    contentDescription = if (manualControl.aeLocked) "Exposure locked, tap to unlock" else "Lock exposure and focus"
                }
                .clickable(role = Role.Switch, onClick = onToggleAeLock)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = if (manualControl.aeLocked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                contentDescription = null,
                tint = if (manualControl.aeLocked) EmberfrostColors.AmberWarn else EmberfrostColors.TextSecondary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = if (manualControl.aeLocked) "LOCKED" else "LOCK",
                color = if (manualControl.aeLocked) EmberfrostColors.AmberWarn else EmberfrostColors.TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun TelemetryTapToken(
    text: String,
    isManual: Boolean,
    selected: Boolean,
    contentDesc: String,
    onClick: () -> Unit
) {
    val bg = when {
        selected -> EmberfrostColors.EmberPrimary.copy(alpha = 0.24f)
        isManual -> EmberfrostColors.EmberPrimary.copy(alpha = 0.14f)
        else -> EmberfrostColors.SurfaceElevated
    }
    val borderColor = when {
        selected -> EmberfrostColors.EmberPrimary
        isManual -> EmberfrostColors.EmberPrimary.copy(alpha = 0.55f)
        else -> EmberfrostColors.HairlineBorder
    }
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .semantics { contentDescription = contentDesc }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (isManual) {
            Text(
                text = "M",
                color = Color.Black,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(EmberfrostColors.EmberPrimary)
                    .padding(horizontal = 3.dp, vertical = 1.dp)
            )
        }
        Text(
            text = text,
            color = if (selected || isManual) EmberfrostColors.TextPrimary else EmberfrostColors.TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1
        )
    }
}

/**
 * Dynamic active-override chips:
 * - All auto -> single clean AUTO badge
 * - Any manual override -> chip per active override (`ISO 800 ✕`, `WB 5600K ✕`, etc.) + `Reset all`
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DynamicActiveOverrideStrip(
    manualControl: ManualCameraControlState,
    onClearOverride: (ManualOverrideKind) -> Unit,
    onResetAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val chips = ViewfinderStateReducer.buildActiveOverrideChips(manualControl)
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (chips.isEmpty() && !manualControl.aeLocked) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(EmberfrostColors.FrostCyan.copy(alpha = 0.14f))
                    .border(1.dp, EmberfrostColors.FrostCyan.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "AUTO · Tap any value above to adjust",
                    color = EmberfrostColors.FrostCyan,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium
                )
            }
        } else {
            chips.forEach { chip ->
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(EmberfrostColors.EmberPrimary.copy(alpha = 0.20f))
                        .border(1.dp, EmberfrostColors.EmberPrimary, RoundedCornerShape(8.dp))
                        .semantics { contentDescription = chip.clearDescription }
                        .clickable(role = Role.Button) { onClearOverride(chip.kind) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = chip.label,
                        color = EmberfrostColors.TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(EmberfrostColors.SurfaceElevated)
                    .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(8.dp))
                    .semantics { contentDescription = "Reset all manual overrides to Auto" }
                    .clickable(role = Role.Button, onClick = onResetAll)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Reset all",
                    color = EmberfrostColors.FrostCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}
