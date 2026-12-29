package com.sniperoftdm.emberfrost.ui.camera

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.sniperoftdm.emberfrost.camera.EmberfrostCameraController
import com.sniperoftdm.emberfrost.camera.EmberfrostCaptureMode
import com.sniperoftdm.emberfrost.camera.ExposurePriorityMode
import com.sniperoftdm.emberfrost.camera.SelfTimerMode
import com.sniperoftdm.emberfrost.field.NoaaSolarCalculator
import com.sniperoftdm.emberfrost.gl.FocusPeakingColor
import com.sniperoftdm.emberfrost.gl.PreviewLutRenderer
import com.sniperoftdm.emberfrost.gl.PreviewMonitorState
import com.sniperoftdm.emberfrost.ml.HardwareTier
import com.sniperoftdm.emberfrost.ml.HardwareTierReport
import com.sniperoftdm.emberfrost.root.HardwareTelemetrySnapshot
import com.sniperoftdm.emberfrost.root.ReadOnlyTelemetryCollector
import com.sniperoftdm.emberfrost.storage.packet.StorageQuotaGuard
import com.sniperoftdm.emberfrost.storage.packet.StorageQuotaStatus
import com.sniperoftdm.emberfrost.ui.components.FalseColorIreLegendBar
import com.sniperoftdm.emberfrost.ui.components.LiveHistogramCanvas
import com.sniperoftdm.emberfrost.ui.components.TactileSteppedRulerDial
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.Locale

private enum class ActiveManualDial(val label: String) {
    ISO("ISO"),
    SHUTTER("SHUTTER"),
    EV("EV"),
    FOCUS("MF"),
    WB("WB")
}

private val ISO_STEPS = listOf(50, 100, 160, 200, 320, 400, 640, 800, 1250, 1600, 3200, 6400)
private val SHUTTER_STEPS_NS = listOf(
    125_000L, 250_000L, 500_000L, 1_000_000L, 2_000_000L, 4_000_000L,
    8_000_000L, 16_666_667L, 33_333_333L, 66_666_667L, 125_000_000L,
    250_000_000L, 500_000_000L, 1_000_000_000L
)
private val EV_STEPS = (-9..9).toList() // 1/3 EV stops (-3.0 .. +3.0 EV)
private val KELVIN_STEPS = listOf(2500, 3000, 3500, 4000, 4500, 5000, 5500, 6000, 6500, 7200, 8000, 9000)

private data class QuickLookPreset(
    val id: String,
    val label: String,
    val accentHex: Long,
    val defaultStrength: Float
)

private val QUICK_LOOKS = listOf(
    QuickLookPreset("native", "Native", 0xFF94A3B8, 0.0f),
    QuickLookPreset("l1_ember_frost", "Ember & Frost", 0xFFE86A33, 0.85f),
    QuickLookPreset("l2_night_city", "Night City", 0xFF38BDF8, 0.85f),
    QuickLookPreset("cobalt_matte", "Cobalt Matte", 0xFF2563EB, 0.70f),
    QuickLookPreset("amber_tungsten", "Ember Film", 0xFFF59E0B, 0.75f)
)

/**
 * Hybrid Flagship Viewfinder (Q5-C):
 *   - Default: Clean Leica/Halide/Sony Mirrorless Precision layout.
 *   - 1-Tap "HUD Pro" (or swipe up): Full Cinema monitoring (256-bin histogram, Zebra stripes,
 *     11-Zone False Color IRE + legend, 3-color Focus Peaking, 4x Focus Loupe, RAW16 disk quota,
 *     and R7 read-only telemetry strip).
 *   - Single tap on preview toggles Pure Viewfinder mode.
 */
@Composable
fun EmberfrostViewfinderScreen(
    hasCameraPermission: Boolean,
    tierReport: HardwareTierReport,
    leftHandedErgonomics: Boolean,
    defaultCinemaHudPro: Boolean,
    hapticsEnabled: Boolean,
    showTelemetryStripR7: Boolean,
    vaultCount: Int,
    onRequestCameraPermission: () -> Unit,
    onOpenVault: () -> Unit,
    onOpenAstroCompass: () -> Unit,
    onOpenSettings: () -> Unit,
    onBurstTriggered: (EmberfrostCaptureMode, Int) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    if (tierReport.tier == HardwareTier.UNSUPPORTED) {
        UnsupportedTierGuardScreen(tierReport)
        return
    }
    if (!hasCameraPermission) {
        CameraPermissionScreen(onRequestCameraPermission)
        return
    }

    val cameraController = remember { EmberfrostCameraController(context) }
    val previewRenderer = remember { PreviewLutRenderer(context) }
    val telemetry by cameraController.telemetry.collectAsState()

    var hudDensity by remember(defaultCinemaHudPro) {
        mutableStateOf(
            if (defaultCinemaHudPro) ViewfinderHudDensity.CINEMA_HUD_PRO
            else ViewfinderHudDensity.MIRRORLESS_PRECISION
        )
    }
    var guideMode by remember { mutableStateOf(FramingGuideMode.RULE_OF_THIRDS) }
    var activeDial by remember { mutableStateOf<ActiveManualDial?>(null) }
    var showLookStrip by remember { mutableStateOf(false) }
    var selectedLook by remember { mutableStateOf(QUICK_LOOKS.first()) }
    var selfTimer by remember { mutableStateOf(SelfTimerMode.OFF) }
    var countdownSeconds by remember { mutableIntStateOf(0) }
    var tapFocusPoint by remember { mutableStateOf<Pair<Float, Float>?>(null) }

    var monitorState by remember { mutableStateOf(PreviewMonitorState(lutStrength = 0.0f)) }
    var hwTelemetry by remember { mutableStateOf(HardwareTelemetrySnapshot()) }

    val quotaGuard = remember { StorageQuotaGuard() }
    val quotaDecision = remember(telemetry.statusMessage) {
        quotaGuard.evaluateForRoot(java.io.File(context.filesDir, "scenes"), 4000, 3000, 8)
    }
    val solarSnapshot = remember {
        NoaaSolarCalculator.calculate(Instant.now(), 41.0082, 28.9784)
    }

    // Sync GLES 3.2 preview monitor uniforms whenever state changes
    LaunchedEffect(monitorState) {
        previewRenderer.applyMonitorState(monitorState)
    }

    // Refresh R7 read-only telemetry every 2.5s only when Cinema HUD Pro is active
    LaunchedEffect(hudDensity, showTelemetryStripR7) {
        while (hudDensity == ViewfinderHudDensity.CINEMA_HUD_PRO && showTelemetryStripR7) {
            hwTelemetry = ReadOnlyTelemetryCollector.sample(context)
            delay(2500L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            cameraController.stop()
            previewRenderer.stop()
        }
    }

    fun executeShutter() {
        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (selfTimer == SelfTimerMode.OFF) {
            val plan = cameraController.triggerBracketedRawBurst()
            onBurstTriggered(telemetry.captureMode, plan?.directives?.size ?: 3)
        } else if (countdownSeconds == 0) {
            scope.launch {
                for (sec in selfTimer.seconds downTo 1) {
                    countdownSeconds = sec
                    delay(1000L)
                }
                countdownSeconds = 0
                val plan = cameraController.triggerBracketedRawBurst()
                onBurstTriggered(telemetry.captureMode, plan?.directives?.size ?: 3)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(hudDensity) {
                detectVerticalDragGestures { _, dragAmount ->
                    if (dragAmount < -28f && hudDensity == ViewfinderHudDensity.MIRRORLESS_PRECISION) {
                        hudDensity = ViewfinderHudDensity.CINEMA_HUD_PRO
                    } else if (dragAmount > 28f && hudDensity == ViewfinderHudDensity.CINEMA_HUD_PRO) {
                        hudDensity = ViewfinderHudDensity.MIRRORLESS_PRECISION
                    }
                }
            }
    ) {
        // 1. Live 60 FPS GLES 3.2 OES -> 33^3 LUT + Zebra + False Color + 3-Color Peaking + Loupe
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(hudDensity) {
                    detectTapGestures(
                        onTap = { offset ->
                            val nx = (offset.x / size.width.toFloat()).coerceIn(0.05f, 0.95f)
                            val ny = (offset.y / size.height.toFloat()).coerceIn(0.05f, 0.95f)
                            tapFocusPoint = Pair(nx, ny)
                            cameraController.setTapMetering(nx, ny)
                            monitorState = monitorState.copy(focusLoupeCenterX = nx, focusLoupeCenterY = ny)
                        },
                        onDoubleTap = {
                            hudDensity = if (hudDensity == ViewfinderHudDensity.PURE_VIEWFINDER) {
                                ViewfinderHudDensity.MIRRORLESS_PRECISION
                            } else {
                                ViewfinderHudDensity.PURE_VIEWFINDER
                            }
                        }
                    )
                },
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            previewRenderer.start(
                                outputSurface = holder.surface,
                                width = width.coerceAtLeast(1080),
                                height = height.coerceAtLeast(1920)
                            ) { surfaceTexture ->
                                cameraController.start(surfaceTexture)
                            }
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            previewRenderer.updateViewport(width, height)
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            cameraController.stop()
                            previewRenderer.stop()
                        }
                    })
                }
            }
        )

        // 2. Optical Framing Guides, N7 Horizon Level & Focus Reticle
        ViewfinderOpticalOverlays(
            guideMode = guideMode,
            rollDeg = telemetry.horizonTilt.rollDeg,
            isTiltedAlert = telemetry.horizonTilt.isTiltedAlert,
            tapFocusNormalized = tapFocusPoint,
            aeLocked = telemetry.manualControl.aeLocked,
            showFullGuides = hudDensity != ViewfinderHudDensity.PURE_VIEWFINDER
        )

        // Self-timer big countdown badge
        if (countdownSeconds > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(Color(0xBB06080D))
                    .border(2.dp, EmberfrostColors.EmberPrimary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "$countdownSeconds",
                    color = EmberfrostColors.TextPrimary,
                    fontSize = 42.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        // 3. Top Precision Telemetry & Cinema HUD Pro Deck
        AnimatedVisibility(
            visible = hudDensity != ViewfinderHudDensity.PURE_VIEWFINDER,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x9E06080D))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Slim Mirrorless Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isCinemaPro = hudDensity == ViewfinderHudDensity.CINEMA_HUD_PRO
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val rawTag = if (telemetry.capability?.supportsThreeSurfaceRawSession == true) "RAW16" else "YUV"
                        TelemetryBadge(rawTag, EmberfrostColors.EmberPrimary)
                        TelemetryBadge(
                            text = if (isCinemaPro) "HUD PRO" else "MIRRORLESS",
                            accent = if (isCinemaPro) EmberfrostColors.FrostCyan else EmberfrostColors.TextSecondary,
                            onClick = {
                                hudDensity = if (isCinemaPro) {
                                    ViewfinderHudDensity.MIRRORLESS_PRECISION
                                } else {
                                    ViewfinderHudDensity.CINEMA_HUD_PRO
                                }
                            }
                        )
                        TelemetryBadge(
                            text = "${solarSnapshot.lightBand.name.replace('_', ' ')} ${"%.0f°".format(solarSnapshot.elevationDeg)}",
                            accent = EmberfrostColors.AmberWarn,
                            onClick = onOpenAstroCompass
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { guideMode = guideMode.next() },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Outlined.GridOn,
                                contentDescription = "Framing Guide",
                                tint = if (guideMode == FramingGuideMode.NONE) EmberfrostColors.TextMuted else EmberfrostColors.TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                val nextOrd = (selfTimer.ordinal + 1) % SelfTimerMode.entries.size
                                selfTimer = SelfTimerMode.entries[nextOrd]
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Timer,
                                contentDescription = "Self Timer",
                                tint = if (selfTimer == SelfTimerMode.OFF) EmberfrostColors.TextMuted else EmberfrostColors.EmberPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = onOpenAstroCompass, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Outlined.Explore,
                                contentDescription = "Sun Compass",
                                tint = EmberfrostColors.AmberWarn,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = onOpenSettings, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Outlined.Settings,
                                contentDescription = "Settings",
                                tint = EmberfrostColors.TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Live Exposure Readout + M1 Bracket Recipe + Horizon Tilt
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val shutterStr = formatShutterNs(telemetry.lastExposureNs)
                    val evStr = "%+.1f EV".format(telemetry.manualControl.evCompensationSteps / 3.0)
                    Text(
                        text = "ISO ${telemetry.lastIso} · $shutterStr · $evStr · ${"%+.1f°".format(telemetry.horizonTilt.rollDeg)}",
                        color = EmberfrostColors.TextPrimary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    telemetry.bracketRecipe?.let { r ->
                        Text(
                            text = String.format(Locale.US, "[%.1f / 0 / +%.1f]", r.evShort, r.evLong),
                            color = EmberfrostColors.FrostCyan,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                // Expanded Cinema Pro HUD Tools (Histogram, Zebra, False Color, 3-Color Peaking, Quota, R7)
                AnimatedVisibility(visible = hudDensity == ViewfinderHudDensity.CINEMA_HUD_PRO) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LiveHistogramCanvas(
                                snapshot = telemetry.histogram,
                                modifier = Modifier.weight(1f)
                            )
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                horizontalAlignment = Alignment.End
                            ) {
                                MonitorToggleChip(
                                    label = "ZEBRA 95%",
                                    active = monitorState.zebraEnabled,
                                    accent = EmberfrostColors.AmberWarn
                                ) {
                                    monitorState = monitorState.copy(zebraEnabled = !monitorState.zebraEnabled)
                                }
                                MonitorToggleChip(
                                    label = "FALSE IRE",
                                    active = monitorState.falseColorEnabled,
                                    accent = EmberfrostColors.FrostCyan
                                ) {
                                    monitorState = monitorState.copy(falseColorEnabled = !monitorState.falseColorEnabled)
                                }
                                MonitorToggleChip(
                                    label = if (monitorState.focusPeakingEnabled) {
                                        "PEAK ${monitorState.focusPeakingColor.label.uppercase()}"
                                    } else "PEAKING",
                                    active = monitorState.focusPeakingEnabled,
                                    accent = Color(monitorState.focusPeakingColor.argbHex)
                                ) {
                                    if (!monitorState.focusPeakingEnabled) {
                                        monitorState = monitorState.copy(focusPeakingEnabled = true)
                                    } else {
                                        val nextIdx = (monitorState.focusPeakingColor.ordinal + 1)
                                        if (nextIdx >= FocusPeakingColor.entries.size) {
                                            monitorState = monitorState.copy(
                                                focusPeakingEnabled = false,
                                                focusPeakingColor = FocusPeakingColor.EMBER
                                            )
                                        } else {
                                            monitorState = monitorState.copy(
                                                focusPeakingColor = FocusPeakingColor.entries[nextIdx]
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (monitorState.falseColorEnabled) {
                            FalseColorIreLegendBar()
                        }

                        // RAW16 Quota + R7 Read-Only Hardware Telemetry Strip (auto-hides unavailable sensors)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val freeGb = quotaDecision.availableSpaceBytes / (1024.0 * 1024.0 * 1024.0)
                            val quotaOk = quotaDecision.status != StorageQuotaStatus.BLOCKED_QUOTA_EXCEEDED
                            TelemetryBadge(
                                text = "RAW QUOTA ${"%.1f".format(freeGb)} GB (${quotaDecision.status.name.substringBefore('_')})",
                                accent = if (quotaOk) EmberfrostColors.EmeraldOk else EmberfrostColors.CrimsonClip
                            )
                            if (showTelemetryStripR7) {
                                hwTelemetry.visibleMetricPills().forEach { (k, v) ->
                                    TelemetryBadge("$k $v", EmberfrostColors.TextSecondary)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Side Multi-Lens Optical Switcher Rail (Flippable Left/Right for Single-Thumb Ergonomics)
        AnimatedVisibility(
            visible = hudDensity != ViewfinderHudDensity.PURE_VIEWFINDER,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(if (leftHandedErgonomics) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 10.dp)
        ) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0x9906080D))
                    .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(22.dp))
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val lenses = telemetry.availableLenses
                if (lenses.isEmpty()) {
                    LensPill("1×", selected = true) {}
                } else {
                    lenses.forEach { lens ->
                        val selected = telemetry.activeLens?.cameraId == lens.cameraId
                        LensPill(lens.zoomLabel, selected = selected) {
                            if (!selected) {
                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                cameraController.switchLens(lens.cameraId)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                // N6 Zero-Hunt Infinity Lock quick pill
                LensPill(
                    label = "∞",
                    selected = telemetry.manualControl.infinityLockEnabled,
                    accent = EmberfrostColors.FrostCyan
                ) {
                    val next = !telemetry.manualControl.infinityLockEnabled
                    cameraController.setInfinityLock(next)
                }
            }
        }

        // 5. Bottom Control Deck (Tactile Manual Dial + Look Strip + Mode Carousel + Shutter Row)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    if (hudDensity == ViewfinderHudDensity.PURE_VIEWFINDER) Color.Transparent
                    else Color(0xC806080D)
                )
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (hudDensity != ViewfinderHudDensity.PURE_VIEWFINDER) {
                // Active Manual Tactile Ruler Dial
                activeDial?.let { dial ->
                    ActiveManualDialPanel(
                        dial = dial,
                        telemetry = telemetry,
                        hapticsEnabled = hapticsEnabled,
                        onUpdateManual = { transform -> cameraController.updateManualControl(transform) },
                        onFocusLoupeChange = { enabled ->
                            monitorState = monitorState.copy(focusLoupeEnabled = enabled)
                        }
                    )
                }

                // Quick Look DNA 33^3 LUT Filmstrip
                AnimatedVisibility(visible = showLookStrip) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(EmberfrostColors.SurfaceGlass)
                            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            QUICK_LOOKS.forEach { preset ->
                                val active = selectedLook.id == preset.id
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (active) Color(preset.accentHex).copy(alpha = 0.24f) else EmberfrostColors.SurfaceElevated)
                                        .border(
                                            1.dp,
                                            if (active) Color(preset.accentHex) else EmberfrostColors.HairlineBorder,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable {
                                            selectedLook = preset
                                            monitorState = monitorState.copy(lutStrength = preset.defaultStrength)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = preset.label,
                                        color = if (active) Color(preset.accentHex) else EmberfrostColors.TextSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                        if (selectedLook.id != "native") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("LUT ${(monitorState.lutStrength * 100).toInt()}%", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = EmberfrostColors.TextSecondary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Slider(
                                    value = monitorState.lutStrength,
                                    onValueChange = { monitorState = monitorState.copy(lutStrength = it) },
                                    modifier = Modifier.weight(1f),
                                    colors = SliderDefaults.colors(
                                        thumbColor = EmberfrostColors.EmberPrimary,
                                        activeTrackColor = EmberfrostColors.EmberPrimary
                                    )
                                )
                            }
                        }
                    }
                }

                // Compact Mirrorless Manual Control Parameter Bar (ISO | S | EV | MF | WB | AE-L)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val mc = telemetry.manualControl
                    ManualParamPill(
                        title = "ISO",
                        value = mc.manualIso?.toString() ?: "A",
                        selected = activeDial == ActiveManualDial.ISO,
                        isManual = mc.manualIso != null,
                        modifier = Modifier.weight(1f)
                    ) { activeDial = if (activeDial == ActiveManualDial.ISO) null else ActiveManualDial.ISO }

                    ManualParamPill(
                        title = "S",
                        value = mc.manualExposureNs?.let { formatShutterNs(it) } ?: "A",
                        selected = activeDial == ActiveManualDial.SHUTTER,
                        isManual = mc.manualExposureNs != null,
                        modifier = Modifier.weight(1f)
                    ) { activeDial = if (activeDial == ActiveManualDial.SHUTTER) null else ActiveManualDial.SHUTTER }

                    ManualParamPill(
                        title = "EV",
                        value = "%+.1f".format(mc.evCompensationSteps / 3.0),
                        selected = activeDial == ActiveManualDial.EV,
                        isManual = mc.evCompensationSteps != 0,
                        modifier = Modifier.weight(1f)
                    ) { activeDial = if (activeDial == ActiveManualDial.EV) null else ActiveManualDial.EV }

                    ManualParamPill(
                        title = "MF",
                        value = when {
                            mc.infinityLockEnabled -> "∞"
                            mc.manualFocusDiopters != null -> "%.1fD".format(mc.manualFocusDiopters)
                            else -> "AF"
                        },
                        selected = activeDial == ActiveManualDial.FOCUS,
                        isManual = mc.manualFocusDiopters != null || mc.infinityLockEnabled,
                        modifier = Modifier.weight(1f)
                    ) {
                        val opening = activeDial != ActiveManualDial.FOCUS
                        activeDial = if (opening) ActiveManualDial.FOCUS else null
                        monitorState = monitorState.copy(focusLoupeEnabled = opening)
                    }

                    ManualParamPill(
                        title = "WB",
                        value = mc.manualKelvin?.let { "${it}K" } ?: "AWB",
                        selected = activeDial == ActiveManualDial.WB,
                        isManual = mc.manualKelvin != null,
                        modifier = Modifier.weight(1f)
                    ) { activeDial = if (activeDial == ActiveManualDial.WB) null else ActiveManualDial.WB }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (mc.aeLocked) EmberfrostColors.AmberWarn.copy(alpha = 0.22f) else EmberfrostColors.SurfaceElevated)
                            .border(
                                1.dp,
                                if (mc.aeLocked) EmberfrostColors.AmberWarn else EmberfrostColors.HairlineBorder,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable { cameraController.updateManualControl { it.copy(aeLocked = !it.aeLocked) } }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Outlined.Lock,
                            contentDescription = "AE Lock",
                            tint = if (mc.aeLocked) EmberfrostColors.AmberWarn else EmberfrostColors.TextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // 6-Mode Computational Capture Carousel (HDR | NIGHT | FOCUS | V-ND | V-GND | PRO)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    EmberfrostCaptureMode.entries.forEach { mode ->
                        val active = telemetry.captureMode == mode
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) EmberfrostColors.EmberPrimary.copy(alpha = 0.18f) else Color.Transparent)
                                .clickable {
                                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    cameraController.setCaptureMode(mode)
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = mode.shortLabel,
                                color = if (active) EmberfrostColors.EmberPrimary else EmberfrostColors.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                fontFamily = FontFamily.Monospace
                            )
                            if (active) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Box(
                                    modifier = Modifier
                                        .width(16.dp)
                                        .height(2.dp)
                                        .background(EmberfrostColors.EmberPrimary, CircleShape)
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Shutter Row (Vault Thumbnail | Ember Shutter + Burst Ring | Look DNA + Pure Toggle)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hudDensity != ViewfinderHudDensity.PURE_VIEWFINDER) {
                    // Vault / Gallery Companion shortcut with indexed count badge
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(EmberfrostColors.SurfaceElevated)
                            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenVault),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Outlined.PhotoLibrary,
                                contentDescription = "Open Gallery Vault",
                                tint = EmberfrostColors.FrostCyan,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "$vaultCount",
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                color = EmberfrostColors.TextSecondary
                            )
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.size(52.dp))
                }

                // Tactile Ember Shutter Button with Multi-Frame Progress Ring
                Box(
                    modifier = Modifier
                        .size(78.dp)
                        .clickable { executeShutter() },
                    contentAlignment = Alignment.Center
                ) {
                    val progress = telemetry.burstProgressFraction
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCircle(
                            color = EmberfrostColors.EmberPrimary.copy(alpha = 0.35f),
                            style = Stroke(width = 3.5.dp.toPx())
                        )
                        if (progress != null) {
                            drawArc(
                                color = EmberfrostColors.FrostCyan,
                                startAngle = -90f,
                                sweepAngle = progress * 360f,
                                useCenter = false,
                                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                            )
                        } else {
                            drawCircle(
                                color = EmberfrostColors.EmberPrimary,
                                style = Stroke(width = 3.dp.toPx())
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(
                                if (telemetry.burstProgressFraction != null) EmberfrostColors.EmberPrimary
                                else Color(0xFFF8FAFC)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (selfTimer != SelfTimerMode.OFF) {
                            Text(
                                text = selfTimer.label,
                                color = Color.Black,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }

                if (hudDensity != ViewfinderHudDensity.PURE_VIEWFINDER) {
                    // Quick Look DNA Strip button
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (showLookStrip) EmberfrostColors.EmberPrimary.copy(alpha = 0.22f) else EmberfrostColors.SurfaceElevated)
                            .border(
                                1.dp,
                                if (showLookStrip) EmberfrostColors.EmberPrimary else EmberfrostColors.HairlineBorder,
                                RoundedCornerShape(14.dp)
                            )
                            .clickable { showLookStrip = !showLookStrip },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                if (showLookStrip) Icons.Outlined.Tune else Icons.Outlined.AutoAwesome,
                                contentDescription = "Look DNA LUT Strip",
                                tint = if (showLookStrip) EmberfrostColors.EmberPrimary else EmberfrostColors.TextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "LOOK",
                                fontSize = 8.sp,
                                fontFamily = FontFamily.Monospace,
                                color = EmberfrostColors.TextSecondary
                            )
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.size(52.dp))
                }
            }

            if (hudDensity != ViewfinderHudDensity.PURE_VIEWFINDER) {
                Text(
                    text = "${telemetry.statusMessage} · ${tierReport.tier.displayName} · Double-tap preview for Pure View",
                    color = EmberfrostColors.TextMuted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ActiveManualDialPanel(
    dial: ActiveManualDial,
    telemetry: com.sniperoftdm.emberfrost.camera.LiveTelemetryState,
    hapticsEnabled: Boolean,
    onUpdateManual: ((com.sniperoftdm.emberfrost.camera.ManualCameraControlState) -> com.sniperoftdm.emberfrost.camera.ManualCameraControlState) -> Unit,
    onFocusLoupeChange: (Boolean) -> Unit
) {
    val mc = telemetry.manualControl
    when (dial) {
        ActiveManualDial.ISO -> {
            val idx = ISO_STEPS.indexOf(mc.manualIso ?: telemetry.lastIso).let { if (it >= 0) it else 1 }
            TactileSteppedRulerDial(
                label = "ISO",
                formattedValue = mc.manualIso?.toString() ?: "AUTO (${telemetry.lastIso})",
                isAuto = mc.manualIso == null,
                stepLabels = ISO_STEPS.map { it.toString() },
                selectedIndex = idx,
                hapticsEnabled = hapticsEnabled,
                onSelectIndex = { i ->
                    onUpdateManual {
                        it.copy(
                            manualIso = ISO_STEPS[i],
                            exposureMode = if (it.manualExposureNs != null) ExposurePriorityMode.FULL_MANUAL else ExposurePriorityMode.ISO_PRIORITY
                        )
                    }
                },
                onResetAuto = {
                    onUpdateManual {
                        it.copy(
                            manualIso = null,
                            exposureMode = if (it.manualExposureNs != null) ExposurePriorityMode.SHUTTER_PRIORITY else ExposurePriorityMode.AUTO
                        )
                    }
                }
            )
        }
        ActiveManualDial.SHUTTER -> {
            val curNs = mc.manualExposureNs ?: telemetry.lastExposureNs
            val idx = SHUTTER_STEPS_NS.indices.minByOrNull { kotlin.math.abs(SHUTTER_STEPS_NS[it] - curNs) } ?: 6
            TactileSteppedRulerDial(
                label = "SHUTTER",
                formattedValue = mc.manualExposureNs?.let { formatShutterNs(it) } ?: "AUTO (${formatShutterNs(telemetry.lastExposureNs)})",
                isAuto = mc.manualExposureNs == null,
                stepLabels = SHUTTER_STEPS_NS.map { formatShutterNs(it) },
                selectedIndex = idx,
                hapticsEnabled = hapticsEnabled,
                onSelectIndex = { i ->
                    onUpdateManual {
                        it.copy(
                            manualExposureNs = SHUTTER_STEPS_NS[i],
                            exposureMode = if (it.manualIso != null) ExposurePriorityMode.FULL_MANUAL else ExposurePriorityMode.SHUTTER_PRIORITY
                        )
                    }
                },
                onResetAuto = {
                    onUpdateManual {
                        it.copy(
                            manualExposureNs = null,
                            exposureMode = if (it.manualIso != null) ExposurePriorityMode.ISO_PRIORITY else ExposurePriorityMode.AUTO
                        )
                    }
                }
            )
        }
        ActiveManualDial.EV -> {
            val idx = EV_STEPS.indexOf(mc.evCompensationSteps).let { if (it >= 0) it else 9 }
            TactileSteppedRulerDial(
                label = "EXPOSURE COMP",
                formattedValue = "%+.1f EV".format(mc.evCompensationSteps / 3.0),
                isAuto = mc.evCompensationSteps == 0,
                stepLabels = EV_STEPS.map { "%+.1f".format(it / 3.0) },
                selectedIndex = idx,
                hapticsEnabled = hapticsEnabled,
                onSelectIndex = { i -> onUpdateManual { it.copy(evCompensationSteps = EV_STEPS[i]) } },
                onResetAuto = { onUpdateManual { it.copy(evCompensationSteps = 0) } }
            )
        }
        ActiveManualDial.FOCUS -> {
            val maxD = (telemetry.activeLens?.capabilities?.minimumFocusDistanceDiopters ?: 10f).coerceAtLeast(1f)
            val steps = (0..20).map { (it / 20f) * maxD }
            val curD = mc.manualFocusDiopters ?: 0f
            val idx = steps.indices.minByOrNull { kotlin.math.abs(steps[it] - curD) } ?: 0
            TactileSteppedRulerDial(
                label = "MANUAL FOCUS (4× LOUPE)",
                formattedValue = if (mc.manualFocusDiopters == null) "CONTINUOUS AF"
                else if (curD < 0.05f) "∞ INFINITY" else "%.2f D".format(curD),
                isAuto = mc.manualFocusDiopters == null && !mc.infinityLockEnabled,
                stepLabels = steps.map { "%.1fD".format(it) },
                selectedIndex = idx,
                hapticsEnabled = hapticsEnabled,
                onSelectIndex = { i ->
                    onFocusLoupeChange(true)
                    onUpdateManual { it.copy(infinityLockEnabled = false, manualFocusDiopters = steps[i]) }
                },
                onResetAuto = {
                    onFocusLoupeChange(false)
                    onUpdateManual { it.copy(infinityLockEnabled = false, manualFocusDiopters = null) }
                }
            )
        }
        ActiveManualDial.WB -> {
            val idx = KELVIN_STEPS.indexOf(mc.manualKelvin ?: 6500).let { if (it >= 0) it else 8 }
            TactileSteppedRulerDial(
                label = "WHITE BALANCE",
                formattedValue = mc.manualKelvin?.let { "${it}K" } ?: "AUTO AWB",
                isAuto = mc.manualKelvin == null,
                stepLabels = KELVIN_STEPS.map { "${it}K" },
                selectedIndex = idx,
                hapticsEnabled = hapticsEnabled,
                onSelectIndex = { i -> onUpdateManual { it.copy(manualKelvin = KELVIN_STEPS[i]) } },
                onResetAuto = { onUpdateManual { it.copy(manualKelvin = null) } }
            )
        }
    }
}

@Composable
private fun ManualParamPill(
    title: String,
    value: String,
    selected: Boolean,
    isManual: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val border = when {
        selected -> EmberfrostColors.EmberPrimary
        isManual -> EmberfrostColors.EmberPrimary.copy(alpha = 0.55f)
        else -> EmberfrostColors.HairlineBorder
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) EmberfrostColors.EmberPrimary.copy(alpha = 0.16f) else EmberfrostColors.SurfaceElevated)
            .border(1.dp, border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, fontSize = 8.sp, fontFamily = FontFamily.Monospace, color = EmberfrostColors.TextMuted)
        Text(
            text = value,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = if (isManual || selected) EmberfrostColors.EmberPrimary else EmberfrostColors.TextPrimary,
            maxLines = 1
        )
    }
}

@Composable
private fun LensPill(
    label: String,
    selected: Boolean,
    accent: Color = EmberfrostColors.EmberPrimary,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (selected) accent.copy(alpha = 0.24f) else Color.Transparent)
            .border(1.dp, if (selected) accent else EmberfrostColors.HairlineBorder, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) accent else EmberfrostColors.TextSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun TelemetryBadge(
    text: String,
    accent: Color,
    onClick: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = accent,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun MonitorToggleChip(
    label: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (active) accent.copy(alpha = 0.24f) else Color(0xAA0E131F))
            .border(1.dp, if (active) accent else EmberfrostColors.HairlineBorder, RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = if (active) accent else EmberfrostColors.TextSecondary,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun UnsupportedTierGuardScreen(tierReport: HardwareTierReport) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EmberfrostColors.ObsidianBg)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "Unsupported Device Memory Tier",
                style = MaterialTheme.typography.titleLarge,
                color = EmberfrostColors.EmberPrimary
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "EmberFrost requires at least 4 GB RAM for RAW16 computational bursts. " +
                    "Detected ~${tierReport.marketedRamGb} GB.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun CameraPermissionScreen(onRequestCameraPermission: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EmberfrostColors.ObsidianBg)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "Camera Access Required",
                style = MaterialTheme.typography.titleLarge,
                color = EmberfrostColors.EmberPrimary
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "EmberFrost operates 100% offline with zero network permissions and zero generative pixel fill.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onRequestCameraPermission) {
                Text("Grant Camera Permission")
            }
        }
    }
}

private fun formatShutterNs(exposureNs: Long): String {
    if (exposureNs <= 0L) return "1/100s"
    return if (exposureNs >= 500_000_000L) {
        "%.1fs".format(exposureNs / 1_000_000_000.0)
    } else {
        val denom = (1_000_000_000L / exposureNs).coerceAtLeast(1L)
        "1/${denom}s"
    }
}
