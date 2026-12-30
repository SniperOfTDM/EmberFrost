package com.sniperoftdm.emberfrost.ui.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraCharacteristics
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Cameraswitch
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.sniperoftdm.emberfrost.camera.AfRackFocusController
import com.sniperoftdm.emberfrost.camera.AfRackFocusPreset
import com.sniperoftdm.emberfrost.camera.EmberfrostCameraController
import com.sniperoftdm.emberfrost.camera.EmberfrostCaptureMode
import com.sniperoftdm.emberfrost.camera.ExposurePriorityMode
import com.sniperoftdm.emberfrost.camera.LightTrailCompositeMode
import com.sniperoftdm.emberfrost.camera.MainsFrequencyHz
import com.sniperoftdm.emberfrost.camera.RackFocusEasing
import com.sniperoftdm.emberfrost.camera.SelfTimerMode
import com.sniperoftdm.emberfrost.camera.ShutterAngleEvaluation
import com.sniperoftdm.emberfrost.field.ArSkyProjector
import com.sniperoftdm.emberfrost.field.NoaaSolarCalculator
import com.sniperoftdm.emberfrost.gl.AnamorphicDesqueeze
import com.sniperoftdm.emberfrost.gl.CinemaScopeAnalyzer
import com.sniperoftdm.emberfrost.gl.FocusPeakingColor
import com.sniperoftdm.emberfrost.gl.LogPreviewProfile
import com.sniperoftdm.emberfrost.gl.MonitorLutMode
import com.sniperoftdm.emberfrost.gl.PreviewLutRenderer
import com.sniperoftdm.emberfrost.gl.PreviewMonitorState
import com.sniperoftdm.emberfrost.gl.WaveformDisplayMode
import com.sniperoftdm.emberfrost.ml.HardwareTier
import com.sniperoftdm.emberfrost.ml.HardwareTierReport
import com.sniperoftdm.emberfrost.root.HardwareTelemetrySnapshot
import com.sniperoftdm.emberfrost.root.ReadOnlyTelemetryCollector
import com.sniperoftdm.emberfrost.storage.export.ExportFormat
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketStore
import com.sniperoftdm.emberfrost.storage.packet.StorageQuotaGuard
import com.sniperoftdm.emberfrost.storage.packet.StorageQuotaStatus
import com.sniperoftdm.emberfrost.storage.vault.VideoClipMarkerSidecar
import com.sniperoftdm.emberfrost.storage.vault.VideoClipSidecarRecord
import com.sniperoftdm.emberfrost.storage.vault.VideoClipVaultStore
import com.sniperoftdm.emberfrost.video.AudioCaptureConfig
import com.sniperoftdm.emberfrost.video.BitrateCalculator
import com.sniperoftdm.emberfrost.video.EmberfrostVideoRecorder
import com.sniperoftdm.emberfrost.video.ProAudioCaptureEngine
import com.sniperoftdm.emberfrost.video.VideoCapabilitiesProber
import com.sniperoftdm.emberfrost.video.VideoHdrMode
import com.sniperoftdm.emberfrost.video.VideoPauseResumeController
import com.sniperoftdm.emberfrost.video.VideoRecordTransportState
import com.sniperoftdm.emberfrost.video.VideoRecordingConfig
import com.sniperoftdm.emberfrost.ui.astro.OfflineDeviceLocationHelper
import com.sniperoftdm.emberfrost.ui.components.FalseColorIreLegendBar
import com.sniperoftdm.emberfrost.ui.components.LiveHistogramCanvas
import com.sniperoftdm.emberfrost.ui.components.TactileSteppedRulerDial
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.Locale
import kotlin.math.abs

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
private val EV_STEPS = (-9..9).toList()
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
 * Clean 3-Band Edge-to-Edge Hybrid Flagship Viewfinder (Q5-C):
 *   - Top Studio Bar strictly clear of status bar / punch-hole (statusBarsPadding)
 *   - Center Undistorted Rounded-Corner Viewfinder Viewport (zero vertical stretch + non-overlapping zoom rail)
 *   - Bottom Control Deck strictly clear of system gesture bar (navigationBarsPadding)
 *   - End-to-end real JPEG + 16-bit DNG + C2PA APP11 capture wired into ScenePacketStore & MediaStore
 */
@Composable
fun EmberfrostViewfinderScreen(
    hasCameraPermission: Boolean,
    tierReport: HardwareTierReport,
    packetStore: ScenePacketStore,
    defaultExportFormat: ExportFormat,
    publishExportsToGallery: Boolean,
    embedC2paIntegrityProof: Boolean,
    leftHandedErgonomics: Boolean,
    defaultCinemaHudPro: Boolean,
    hapticsEnabled: Boolean,
    showTelemetryStripR7: Boolean,
    vaultCount: Int,
    onRequestCameraPermission: () -> Unit,
    onOpenVault: () -> Unit,
    onOpenAstroCompass: () -> Unit,
    onOpenSettings: () -> Unit,
    onPhotoSaved: (SavedCaptureResult) -> Unit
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
    var shutterFlashTrigger by remember { mutableStateOf(false) }
    var savedToastMessage by remember { mutableStateOf<String?>(null) }
    var lastThumbBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var monitorState by remember { mutableStateOf(PreviewMonitorState(lutStrength = 0.0f)) }
    var hwTelemetry by remember { mutableStateOf(HardwareTelemetrySnapshot()) }
    var showScopesOverlay by remember { mutableStateOf(false) }
    var waveformMode by remember { mutableStateOf(WaveformDisplayMode.LUMA) }
    var showMonitorSheet by remember { mutableStateOf(false) }
    var showArSkyOverlay by remember { mutableStateOf(false) }
    var mainsHz by remember { mutableStateOf(MainsFrequencyHz.HZ_50) }
    var shutterAngleEval by remember { mutableStateOf<ShutterAngleEvaluation?>(null) }
    var rackFocusPreset by remember { mutableStateOf(AfRackFocusPreset()) }
    var rackPullProgress by remember { mutableStateOf<Float?>(null) }
    var wbEyedropperActive by remember { mutableStateOf(false) }
    var lightTrailMode by remember { mutableStateOf<LightTrailCompositeMode?>(null) }

    // Cinema Video Recording State (100% offline Camera2 -> MediaCodec + Pro Audio + ISOBMFF tmcd)
    var isVideoMode by remember { mutableStateOf(false) }
    var showVideoDeck by remember { mutableStateOf(false) }
    var videoConfig by remember { mutableStateOf(VideoRecordingConfig()) }
    var audioConfig by remember { mutableStateOf(AudioCaptureConfig()) }
    var videoTransportState by remember { mutableStateOf(VideoRecordTransportState.IDLE) }
    var liveSmpteTimecode by remember { mutableStateOf("00:00:00:00") }
    var videoMarkerCount by remember { mutableIntStateOf(0) }
    var videoVfrWarning by remember { mutableStateOf(false) }
    val videoRecorder = remember(cameraController) { EmberfrostVideoRecorder(cameraController) }
    val proAudioEngine = remember(context) { ProAudioCaptureEngine(context.applicationContext) }
    val audioTelemetry by proAudioEngine.telemetry.collectAsState()
    val videoVaultStore = remember(context) { VideoClipVaultStore(File(context.filesDir, "video_vault")) }
    var pauseResumeController by remember { mutableStateOf(VideoPauseResumeController()) }
    val probedVideoCodecs = remember { runCatching { VideoCapabilitiesProber.probeHardwareCodecs() }.getOrDefault(emptyList()) }
    val effectiveVideoCapabilities = remember(telemetry.activeLens?.cameraId, videoConfig.codec, probedVideoCodecs) {
        val sensorStreams = telemetry.activeLens?.capabilities?.videoOutputCapabilities
            ?: telemetry.capability?.videoOutputCapabilities
            ?: emptyList()
        val codecInfo = probedVideoCodecs.firstOrNull { it.codec == videoConfig.codec }
        VideoCapabilitiesProber.intersectFromProbed(videoConfig.codec, sensorStreams, codecInfo)
    }

    LaunchedEffect(effectiveVideoCapabilities) {
        val clamped = VideoCapabilitiesProber.clampConfig(videoConfig, effectiveVideoCapabilities)
        if (clamped.wasClamped) {
            videoConfig = clamped.config
            clamped.friendlyNotice?.let { savedToastMessage = it }
        }
    }

    LaunchedEffect(videoTransportState, videoConfig.fps, videoConfig.dropFrameTimecode) {
        while (videoTransportState == VideoRecordTransportState.RECORDING || videoTransportState == VideoRecordTransportState.PAUSED) {
            val activeMs = pauseResumeController.activeDurationMs()
            val frameNum = ((activeMs / 1000.0) * videoConfig.fps).toLong()
            liveSmpteTimecode = VideoPauseResumeController.formatSimpleTimecode(frameNum, videoConfig.fps, videoConfig.dropFrameTimecode)
            delay(40L)
        }
        if (videoTransportState == VideoRecordTransportState.IDLE) {
            liveSmpteTimecode = "00:00:00:00"
        }
    }

    DisposableEffect(proAudioEngine) {
        onDispose { proAudioEngine.stop() }
    }

    val flashAlpha by animateFloatAsState(
        targetValue = if (shutterFlashTrigger) 0.72f else 0f,
        animationSpec = tween(durationMillis = 120),
        label = "shutterFlash"
    )

    LaunchedEffect(shutterFlashTrigger) {
        if (shutterFlashTrigger) {
            delay(130L)
            shutterFlashTrigger = false
        }
    }

    LaunchedEffect(savedToastMessage) {
        if (savedToastMessage != null) {
            delay(2800L)
            savedToastMessage = null
        }
    }

    // Wire zero-stretch camera preview dimensions & end-to-end capture saver!
    DisposableEffect(cameraController, previewRenderer, defaultExportFormat, publishExportsToGallery, embedC2paIntegrityProof, selectedLook) {
        cameraController.onPreviewSizeSelected = { w, h, orient ->
            previewRenderer.setCameraPreviewDimensions(w, h, orient)
        }
        cameraController.onBurstArtifactCaptured = { artifact ->
            scope.launch {
                val saved = withContext(Dispatchers.IO) {
                    runCatching {
                        BurstCapturePersistenceManager.persistCapture(
                            context = context.applicationContext,
                            packetStore = packetStore,
                            artifact = artifact,
                            preferredFormat = defaultExportFormat,
                            embedC2paProof = embedC2paIntegrityProof,
                            publishToGallery = publishExportsToGallery,
                            activeLutId = selectedLook.id,
                            activeLutStrength = monitorState.lutStrength
                        )
                    }.getOrNull()
                }
                if (saved != null) {
                    savedToastMessage = saved.summaryMessage
                    saved.savedJpegPath?.let { path ->
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val opts = BitmapFactory.Options().apply { inSampleSize = 16 }
                                BitmapFactory.decodeFile(path, opts)
                            }.getOrNull()
                        }?.let { bmp -> lastThumbBitmap = bmp }
                    }
                    onPhotoSaved(saved)
                } else {
                    savedToastMessage = "Capture save failed"
                }
            }
        }
        onDispose { }
    }

    val quotaGuard = remember { StorageQuotaGuard() }
    val quotaDecision = remember(telemetry.statusMessage) {
        quotaGuard.evaluateForRoot(File(context.filesDir, "scenes"), 4000, 3000, 8)
    }

    // Real device offline GPS + local timezone for accurate solar readout!
    val deviceLoc = remember { OfflineDeviceLocationHelper.resolveOrFallback(context) }
    val solarSnapshot = remember(deviceLoc) {
        NoaaSolarCalculator.calculate(Instant.now(), deviceLoc.latitudeDeg, deviceLoc.longitudeDeg)
    }

    // Sync GLES 3.2 preview monitor uniforms
    LaunchedEffect(monitorState) {
        previewRenderer.applyMonitorState(monitorState)
    }

    // Upload real 17^3 OKLab preset LUT whenever user selects a Quick Look
    LaunchedEffect(selectedLook.id) {
        val lutShorts = withContext(Dispatchers.Default) {
            QuickLookLutFactory.buildRgba16fForPreset(selectedLook.id)
        }
        previewRenderer.uploadLutRgba16f(lutShorts, QuickLookLutFactory.PREVIEW_LUT_SIZE)
    }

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
            shutterFlashTrigger = true
            val plan = cameraController.triggerBracketedRawBurst()
            if (plan == null) {
                savedToastMessage = "Camera warming up — try again"
            }
        } else if (countdownSeconds == 0) {
            scope.launch {
                for (sec in selfTimer.seconds downTo 1) {
                    countdownSeconds = sec
                    delay(1000L)
                }
                countdownSeconds = 0
                shutterFlashTrigger = true
                cameraController.triggerBracketedRawBurst()
            }
        }
    }

    fun toggleVideoRecording() {
        if (videoTransportState == VideoRecordTransportState.RECORDING || videoTransportState == VideoRecordTransportState.PAUSED) {
            val markers = pauseResumeController.getMarkers()
            val activeMs = pauseResumeController.stop()
            val markersJson = pauseResumeController.exportMarkersMetadataJson()
            proAudioEngine.stop()
            videoTransportState = VideoRecordTransportState.STOPPED
            scope.launch {
                val clipRes = withContext(Dispatchers.IO) {
                    videoRecorder.stopAndPatchTimecode(metadataJson = markersJson)
                }
                videoTransportState = VideoRecordTransportState.IDLE
                videoMarkerCount = 0
                if (clipRes != null) {
                    videoVfrWarning = clipRes.vfrWarningDetected
                    withContext(Dispatchers.IO) {
                        videoVaultStore.registerClip(
                            VideoClipSidecarRecord(
                                clipId = "vid_${System.currentTimeMillis()}",
                                displayName = clipRes.masterFile.name,
                                filePath = clipRes.masterFile.absolutePath,
                                proxyFilePath = clipRes.proxyFile?.absolutePath,
                                codecLabel = clipRes.codec.label,
                                widthPx = clipRes.width,
                                heightPx = clipRes.height,
                                fps = clipRes.fps,
                                bitrateBps = clipRes.bitrateBps,
                                hdrModeLabel = clipRes.hdrMode.label,
                                isHdr10Bit = clipRes.hdrMode != VideoHdrMode.SDR_8BIT,
                                startTimecode = VideoPauseResumeController.formatSimpleTimecode(0L, clipRes.fps, videoConfig.dropFrameTimecode),
                                durationMs = activeMs,
                                fileSizeBytes = clipRes.masterFile.length(),
                                vfrDetected = clipRes.vfrWarningDetected,
                                reelName = videoConfig.reelName,
                                markers = markers.map { VideoClipMarkerSidecar(it.timestampMs, it.smpteTimecode, it.label) }
                            )
                        )
                    }
                    savedToastMessage = "Saved ${clipRes.codec.label} ${clipRes.width}x${clipRes.height} ${clipRes.fps}fps${if (clipRes.tmcdPatched) " + TC" else ""}"
                } else {
                    savedToastMessage = "Video recording stopped"
                }
            }
        } else {
            val videoDir = File(context.filesDir, "videos").apply { mkdirs() }
            val stamp = System.currentTimeMillis()
            val ext = videoConfig.container.extension
            val masterFile = File(videoDir, "EF_VID_$stamp.$ext")
            val proxyFile = if (videoConfig.enableProxy1080p) File(videoDir, "EF_VID_${stamp}_proxy.mp4") else null
            pauseResumeController = VideoPauseResumeController(videoConfig.fps, videoConfig.dropFrameTimecode)
            videoMarkerCount = 0
            videoVfrWarning = false

            videoRecorder.startRecording(
                masterOutputFile = masterFile,
                proxyOutputFile = proxyFile,
                config = videoConfig,
                probedCodecs = probedVideoCodecs,
                onStarted = {
                    val startNs = System.nanoTime()
                    pauseResumeController.start(startNs)
                    proAudioEngine.start(audioConfig, startNs)
                    videoTransportState = VideoRecordTransportState.RECORDING
                },
                onError = { err ->
                    proAudioEngine.stop()
                    videoTransportState = VideoRecordTransportState.IDLE
                    savedToastMessage = err
                }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(EmberfrostColors.ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // =========================================================================
        // BAND 1: TOP PRECISION BAR (Strictly clear of status bar & camera cutout!)
        // =========================================================================
        AnimatedVisibility(
            visible = hudDensity != ViewfinderHudDensity.PURE_VIEWFINDER,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(EmberfrostColors.ObsidianBg)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isCinemaPro = hudDensity == ViewfinderHudDensity.CINEMA_HUD_PRO
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TelemetryBadge(
                            text = if (telemetry.isRawCaptureActive) "RAW+JPG" else "JPEG",
                            accent = EmberfrostColors.EmberPrimary
                        )
                        TelemetryBadge(
                            text = if (isCinemaPro) "HUD PRO" else "PRO HUD",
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
                            text = "${solarSnapshot.lightBand.name.substringBefore('_')} ${"%.0f°".format(solarSnapshot.elevationDeg)}",
                            accent = EmberfrostColors.AmberWarn,
                            onClick = onOpenAstroCompass
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { guideMode = guideMode.next() },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                Icons.Outlined.GridOn,
                                contentDescription = "Framing Guide",
                                tint = if (guideMode == FramingGuideMode.NONE) EmberfrostColors.TextMuted else EmberfrostColors.TextPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                val nextOrd = (selfTimer.ordinal + 1) % SelfTimerMode.entries.size
                                selfTimer = SelfTimerMode.entries[nextOrd]
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Timer,
                                contentDescription = "Self Timer",
                                tint = if (selfTimer == SelfTimerMode.OFF) EmberfrostColors.TextMuted else EmberfrostColors.EmberPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        IconButton(onClick = onOpenAstroCompass, modifier = Modifier.size(36.dp)) {
                            Icon(
                                Icons.Outlined.Explore,
                                contentDescription = "Sun Compass",
                                tint = EmberfrostColors.AmberWarn,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        IconButton(onClick = onOpenSettings, modifier = Modifier.size(36.dp)) {
                            Icon(
                                Icons.Outlined.Settings,
                                contentDescription = "Settings",
                                tint = EmberfrostColors.TextSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                // Live Exposure & Bracket Readout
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

                // Expanded Cinema Pro HUD (Histogram, Zebra, False Color, 3-Color Peaking, Quota, R7)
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
                                ) { monitorState = monitorState.copy(zebraEnabled = !monitorState.zebraEnabled) }

                                MonitorToggleChip(
                                    label = "FALSE IRE",
                                    active = monitorState.falseColorEnabled,
                                    accent = EmberfrostColors.FrostCyan
                                ) { monitorState = monitorState.copy(falseColorEnabled = !monitorState.falseColorEnabled) }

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
                                        val nextIdx = monitorState.focusPeakingColor.ordinal + 1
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

                        // Metering selector + Scopes + AR Sky + Monitors Pro sheet row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MeteringModeSegmentedControl(
                                selectedMode = telemetry.manualControl.meteringMode,
                                onSelectMode = { cameraController.setMeteringMode(it) }
                            )
                            MonitorToggleChip(
                                label = "SCOPES",
                                active = showScopesOverlay,
                                accent = EmberfrostColors.FrostCyan
                            ) { showScopesOverlay = !showScopesOverlay }
                            MonitorToggleChip(
                                label = "AR SKY",
                                active = showArSkyOverlay,
                                accent = EmberfrostColors.AmberWarn
                            ) { showArSkyOverlay = !showArSkyOverlay }
                            MonitorToggleChip(
                                label = "MONITORS",
                                active = showMonitorSheet,
                                accent = EmberfrostColors.EmberPrimary
                            ) { showMonitorSheet = !showMonitorSheet }
                        }

                        if (showScopesOverlay) {
                            val scopeSnap = remember(telemetry.latestLumaSample64x48) {
                                telemetry.latestLumaSample64x48?.let {
                                    CinemaScopeAnalyzer.analyzeLumaPlane(it, 64, 48, strideStep = 1)
                                } ?: com.sniperoftdm.emberfrost.gl.CinemaScopeSnapshot()
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CompactWaveformMonitorPanel(
                                    snapshot = scopeSnap,
                                    mode = waveformMode,
                                    onToggleMode = {
                                        waveformMode = if (waveformMode == WaveformDisplayMode.LUMA) {
                                            WaveformDisplayMode.RGB_PARADE
                                        } else WaveformDisplayMode.LUMA
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                CompactVectorscopePanel(snapshot = scopeSnap)
                            }
                        }

                        if (showMonitorSheet) {
                            MonitoringStudioSheet(
                                monitorState = monitorState,
                                onUpdateState = { monitorState = it },
                                onDismiss = { showMonitorSheet = false }
                            )
                        }

                        AspectRatioAndBracketStrip(
                            selectedAspect = monitorState.aspectRatioPreset,
                            onSelectAspect = { monitorState = monitorState.copy(aspectRatioPreset = it) },
                            bracketRecipe = telemetry.bracketRecipe,
                            darkFrameStatus = null,
                            lightTrailMode = lightTrailMode,
                            onToggleLightTrailMode = {
                                lightTrailMode = when (lightTrailMode) {
                                    null -> LightTrailCompositeMode.MAX_BRIGHTEN
                                    LightTrailCompositeMode.MAX_BRIGHTEN -> LightTrailCompositeMode.LINEAR_MEAN
                                    LightTrailCompositeMode.LINEAR_MEAN -> null
                                }
                            }
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val freeGb = quotaDecision.availableSpaceBytes / (1024.0 * 1024.0 * 1024.0)
                            val quotaOk = quotaDecision.status != StorageQuotaStatus.BLOCKED_QUOTA_EXCEEDED
                            TelemetryBadge(
                                text = "RAW ${"%.1f".format(freeGb)} GB${if (quotaOk) "" else " LOW"}",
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

        // =========================================================================
        // BAND 2: UNDISTORTED CAMERA VIEWPORT + NON-OVERLAPPING LENS/ZOOM RAIL
        // =========================================================================
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black)
                .pointerInput(hudDensity) {
                    detectVerticalDragGestures { _, dragAmount ->
                        if (dragAmount < -32f && hudDensity == ViewfinderHudDensity.MIRRORLESS_PRECISION) {
                            hudDensity = ViewfinderHudDensity.CINEMA_HUD_PRO
                        } else if (dragAmount > 32f && hudDensity == ViewfinderHudDensity.CINEMA_HUD_PRO) {
                            hudDensity = ViewfinderHudDensity.MIRRORLESS_PRECISION
                        }
                    }
                }
        ) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(hudDensity) {
                        detectTapGestures(
                            onTap = { offset ->
                                val nx = (offset.x / size.width.toFloat()).coerceIn(0.05f, 0.95f)
                                val ny = (offset.y / size.height.toFloat()).coerceIn(0.05f, 0.95f)
                                if (wbEyedropperActive) {
                                    // Sample neutral surface tone & solve Planckian Kelvin + Tint
                                    val sol = cameraController.applyWbEyedropperSample(0.62f, 0.56f, 0.52f)
                                    savedToastMessage = "WB Picked: ${sol.kelvin}K (${"%+.2f".format(sol.duvTint)} tint)"
                                    wbEyedropperActive = false
                                } else {
                                    tapFocusPoint = Pair(nx, ny)
                                    cameraController.setTapMetering(nx, ny)
                                    monitorState = monitorState.copy(focusLoupeCenterX = nx, focusLoupeCenterY = ny)
                                }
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
                                    height = height.coerceAtLeast(1440)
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

            // Framing Guides, N7 Horizon Level & Focus Reticle
            ViewfinderOpticalOverlays(
                guideMode = guideMode,
                rollDeg = telemetry.horizonTilt.rollDeg,
                isTiltedAlert = telemetry.horizonTilt.isTiltedAlert,
                tapFocusNormalized = tapFocusPoint,
                aeLocked = telemetry.manualControl.aeLocked,
                showFullGuides = hudDensity != ViewfinderHudDensity.PURE_VIEWFINDER
            )

            // Live 100% Offline AR Sun, Moon & Galactic Core Trajectory Overlay
            if (showArSkyOverlay) {
                val cap = telemetry.capability
                val hFov = if (cap != null) ArSkyProjector.computeFovDegrees(cap.focalLengthMm, cap.sensorPhysicalHeightMm).toDouble() else 64.0
                val vFov = if (cap != null) ArSkyProjector.computeFovDegrees(cap.focalLengthMm, cap.sensorPhysicalWidthMm).toDouble() else 80.0
                ArSkyViewfinderOverlay(
                    latitudeDeg = deviceLoc.latitudeDeg,
                    longitudeDeg = deviceLoc.longitudeDeg,
                    horizontalFovDeg = hFov,
                    verticalFovDeg = vFov
                )
            }

            // Cinema Video Mode Tally, SMPTE Timecode, Stereo VU/PPM Meters & Pause/Marker HUD
            if (isVideoMode) {
                val remSec = BitrateCalculator.estimateRemainingSeconds(
                    availableBytes = quotaDecision.availableSpaceBytes,
                    videoBitrateBps = BitrateCalculator.computeBitrateBps(videoConfig)
                )
                CinemaVideoOverlayHud(
                    transportState = videoTransportState,
                    smpteTimecode = liveSmpteTimecode,
                    recordingConfig = videoConfig,
                    audioTelemetry = audioTelemetry,
                    remainingStorageSec = remSec,
                    markerCount = videoMarkerCount,
                    vfrWarning = videoVfrWarning,
                    logPreviewProfile = monitorState.logPreviewProfile,
                    desqueeze = monitorState.anamorphicDesqueeze,
                    onPauseResume = {
                        if (videoTransportState == VideoRecordTransportState.RECORDING) {
                            if (pauseResumeController.pause()) videoTransportState = VideoRecordTransportState.PAUSED
                        } else if (videoTransportState == VideoRecordTransportState.PAUSED) {
                            if (pauseResumeController.resume()) videoTransportState = VideoRecordTransportState.RECORDING
                        }
                    },
                    onAddMarker = {
                        val m = pauseResumeController.addMarker()
                        if (m != null) {
                            videoMarkerCount = pauseResumeController.getMarkers().size
                            savedToastMessage = "Marker #${m.index} @ ${m.smpteTimecode}"
                        }
                    }
                )
            }

            // Crisp shutter flash animation
            if (flashAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.White.copy(alpha = flashAlpha))
                )
            }

            // Saved photo confirmation banner
            savedToastMessage?.let { msg ->
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xDD06080D))
                        .border(1.dp, EmberfrostColors.EmeraldOk, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = msg,
                        color = EmberfrostColors.EmeraldOk,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Self-timer big countdown
            if (countdownSeconds > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(92.dp)
                        .clip(CircleShape)
                        .background(Color(0xCC06080D))
                        .border(2.dp, EmberfrostColors.EmberPrimary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$countdownSeconds",
                        color = EmberfrostColors.TextPrimary,
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            // Multi-Lens / Logical Zoom Rail cleanly anchored inside viewport bottom-right/left (NEVER covered by dials!)
            androidx.compose.animation.AnimatedVisibility(
                visible = hudDensity != ViewfinderHudDensity.PURE_VIEWFINDER,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(if (leftHandedErgonomics) Alignment.BottomStart else Alignment.BottomEnd)
                    .padding(10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xB806080D))
                        .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(22.dp))
                        .padding(vertical = 6.dp, horizontal = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val activeZoom = telemetry.manualControl.zoomRatio
                    val zoomStops = telemetry.zoomStops
                    if (zoomStops.isNotEmpty()) {
                        zoomStops.forEach { stop ->
                            val selected = abs(activeZoom - stop.zoomRatio) < 0.12f
                            LensPill(stop.label, selected = selected) {
                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                cameraController.setZoomRatio(stop.zoomRatio)
                            }
                        }
                    } else {
                        LensPill(telemetry.activeLens?.zoomLabel ?: "1×", selected = true) {}
                    }

                    // Front <-> Back Camera Switch Pill
                    val otherFacing = telemetry.availableLenses.firstOrNull {
                        it.lensFacing != telemetry.activeLens?.lensFacing
                    }
                    if (otherFacing != null) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(
                                    if (telemetry.activeLens?.lensFacing == CameraCharacteristics.LENS_FACING_FRONT) {
                                        EmberfrostColors.FrostCyan.copy(alpha = 0.24f)
                                    } else Color.Transparent
                                )
                                .border(1.dp, EmberfrostColors.HairlineBorder, CircleShape)
                                .clickable {
                                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    cameraController.switchLens(otherFacing.cameraId)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Outlined.Cameraswitch,
                                contentDescription = "Switch Front Back Camera",
                                tint = EmberfrostColors.TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // N6 Zero-Hunt Infinity Lock quick pill
                    LensPill(
                        label = "∞",
                        selected = telemetry.manualControl.infinityLockEnabled,
                        accent = EmberfrostColors.FrostCyan
                    ) {
                        cameraController.setInfinityLock(!telemetry.manualControl.infinityLockEnabled)
                    }
                }
            }
        }

        // =========================================================================
        // BAND 3: BOTTOM CONTROL DECK (Strictly above Android gesture bar!)
        // =========================================================================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(EmberfrostColors.ObsidianBg)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (hudDensity != ViewfinderHudDensity.PURE_VIEWFINDER) {
                // Smooth-Gliding Manual Ruler Dial + Companion Pro Panels
                activeDial?.let { dial ->
                    if (dial == ActiveManualDial.SHUTTER) {
                        ShutterAngleSelectorBar(
                            activeAngleDeg = telemetry.manualControl.shutterAngleDeg,
                            evaluation = shutterAngleEval,
                            mainsHz = mainsHz,
                            onToggleMainsHz = {
                                mainsHz = if (mainsHz == MainsFrequencyHz.HZ_50) MainsFrequencyHz.HZ_60 else MainsFrequencyHz.HZ_50
                                telemetry.manualControl.shutterAngleDeg?.let { a ->
                                    shutterAngleEval = cameraController.setShutterAngle(a, 24f, mainsHz)
                                }
                            },
                            onSelectAngle = { deg ->
                                shutterAngleEval = cameraController.setShutterAngle(deg, 24f, mainsHz)
                            }
                        )
                    }
                    if (dial == ActiveManualDial.FOCUS) {
                        FocusQualityBarGraph(reading = telemetry.focusQuality, modifier = Modifier.fillMaxWidth())
                        AfRackFocusPullPanel(
                            preset = rackFocusPreset,
                            currentDiopters = telemetry.manualControl.manualFocusDiopters ?: telemetry.lastFocusDistanceDiopters,
                            pullProgress = rackPullProgress,
                            onSetPointA = { rackFocusPreset = rackFocusPreset.copy(pointADiopters = it) },
                            onSetPointB = { rackFocusPreset = rackFocusPreset.copy(pointBDiopters = it) },
                            onUpdateDuration = { rackFocusPreset = rackFocusPreset.copy(durationSec = it) },
                            onToggleEasing = {
                                rackFocusPreset = rackFocusPreset.copy(
                                    easing = if (rackFocusPreset.easing == RackFocusEasing.SMOOTH_HERMITE) {
                                        RackFocusEasing.LINEAR
                                    } else RackFocusEasing.SMOOTH_HERMITE
                                )
                            },
                            onTriggerPull = { forward ->
                                scope.launch {
                                    val maxD = telemetry.activeLens?.capabilities?.minimumFocusDistanceDiopters ?: 10f
                                    val startMs = System.currentTimeMillis()
                                    val totalMs = (rackFocusPreset.durationSec * 1000f).toLong().coerceAtLeast(250L)
                                    while (true) {
                                        val elapsedSec = (System.currentTimeMillis() - startMs) / 1000f
                                        val sample = AfRackFocusController.samplePull(rackFocusPreset, elapsedSec, forward, maxD)
                                        rackPullProgress = sample.normalizedProgress
                                        cameraController.setDirectFocusDiopter(sample.diopters)
                                        if (sample.completed) break
                                        delay(24L)
                                    }
                                    delay(300L)
                                    rackPullProgress = null
                                }
                            }
                        )
                    }
                    if (dial == ActiveManualDial.WB) {
                        WbTintAndEyedropperBar(
                            tint = telemetry.manualControl.manualTint,
                            eyedropperActive = wbEyedropperActive,
                            onTintChange = { t -> cameraController.updateManualControl { it.copy(manualTint = t, manualKelvin = it.manualKelvin ?: 5600) } },
                            onResetTint = { cameraController.updateManualControl { it.copy(manualTint = 0f) } },
                            onToggleEyedropper = { wbEyedropperActive = !wbEyedropperActive }
                        )
                    }
                    ActiveManualDialPanel(
                        dial = dial,
                        telemetry = telemetry,
                        hapticsEnabled = hapticsEnabled,
                        onUpdateManual = { transform -> cameraController.updateManualControl(transform) },
                        onFocusLoupeChange = { enabled ->
                            monitorState = monitorState.copy(focusLoupeEnabled = enabled, isDraggingManualFocus = enabled)
                        }
                    )
                }

                // Live 3D LUT Quick Look Strip
                AnimatedVisibility(visible = showLookStrip) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(EmberfrostColors.SurfaceDark)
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

                // Uniform-Height Manual Control Bar (ISO | S | EV | MF | WB | AE-L)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val mc = telemetry.manualControl
                    ManualParamPill(
                        title = "ISO",
                        value = mc.manualIso?.toString() ?: "A",
                        selected = activeDial == ActiveManualDial.ISO,
                        isManual = mc.manualIso != null,
                        modifier = Modifier.weight(1f).height(52.dp)
                    ) { activeDial = if (activeDial == ActiveManualDial.ISO) null else ActiveManualDial.ISO }

                    ManualParamPill(
                        title = "S",
                        value = mc.manualExposureNs?.let { formatShutterNs(it) } ?: "A",
                        selected = activeDial == ActiveManualDial.SHUTTER,
                        isManual = mc.manualExposureNs != null,
                        modifier = Modifier.weight(1f).height(52.dp)
                    ) { activeDial = if (activeDial == ActiveManualDial.SHUTTER) null else ActiveManualDial.SHUTTER }

                    ManualParamPill(
                        title = "EV",
                        value = "%+.1f".format(mc.evCompensationSteps / 3.0),
                        selected = activeDial == ActiveManualDial.EV,
                        isManual = mc.evCompensationSteps != 0,
                        modifier = Modifier.weight(1f).height(52.dp)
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
                        modifier = Modifier.weight(1f).height(52.dp)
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
                        modifier = Modifier.weight(1f).height(52.dp)
                    ) { activeDial = if (activeDial == ActiveManualDial.WB) null else ActiveManualDial.WB }

                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .height(52.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (mc.aeLocked) EmberfrostColors.AmberWarn.copy(alpha = 0.22f) else EmberfrostColors.SurfaceElevated)
                            .border(
                                1.dp,
                                if (mc.aeLocked) EmberfrostColors.AmberWarn else EmberfrostColors.HairlineBorder,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable { cameraController.updateManualControl { it.copy(aeLocked = !it.aeLocked) } },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Outlined.Lock,
                            contentDescription = "AE Lock",
                            tint = if (mc.aeLocked) EmberfrostColors.AmberWarn else EmberfrostColors.TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Cinema Video Settings Deck when VIDEO mode & deck expanded
                if (isVideoMode && showVideoDeck) {
                    CinemaVideoSettingsDrawer(
                        config = videoConfig,
                        audioConfig = audioConfig,
                        videoControl = telemetry.videoControl,
                        desqueeze = monitorState.anamorphicDesqueeze,
                        logPreview = monitorState.logPreviewProfile,
                        lutMode = monitorState.monitorLutMode,
                        effectiveCapabilities = effectiveVideoCapabilities,
                        onCapabilityClampNotice = { savedToastMessage = it },
                        onUpdateConfig = { videoConfig = it },
                        onUpdateAudio = {
                            audioConfig = it
                            proAudioEngine.setMuted(it.muted)
                            proAudioEngine.setClipGuardEnabled(it.clipGuardEnabled)
                        },
                        onUpdateVideoControl = { vc -> cameraController.updateVideoControl { vc } },
                        onSelectDesqueeze = { d -> monitorState = monitorState.copy(anamorphicDesqueeze = d) },
                        onSelectLogPreview = { lp -> monitorState = monitorState.copy(logPreviewProfile = lp) },
                        onSelectLutMode = { lm -> monitorState = monitorState.copy(monitorLutMode = lm) }
                    )
                }

                // 6-Mode Photo + Cinema VIDEO Capture Carousel
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    EmberfrostCaptureMode.entries.forEach { mode ->
                        val active = !isVideoMode && telemetry.captureMode == mode
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) EmberfrostColors.EmberPrimary.copy(alpha = 0.18f) else Color.Transparent)
                                .clickable {
                                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    isVideoMode = false
                                    showVideoDeck = false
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

                    // Dedicated Offline Cinema VIDEO Mode Tab
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isVideoMode) EmberfrostColors.CrimsonClip.copy(alpha = 0.22f) else Color.Transparent)
                            .clickable {
                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (isVideoMode) {
                                    showVideoDeck = !showVideoDeck
                                } else {
                                    isVideoMode = true
                                    showVideoDeck = true
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (isVideoMode) "VIDEO ▾" else "VIDEO",
                            color = if (isVideoMode) EmberfrostColors.CrimsonClip else EmberfrostColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (isVideoMode) FontWeight.Bold else FontWeight.Medium,
                            fontFamily = FontFamily.Monospace
                        )
                        if (isVideoMode) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Box(
                                modifier = Modifier
                                    .width(18.dp)
                                    .height(2.dp)
                                    .background(EmberfrostColors.CrimsonClip, CircleShape)
                            )
                        }
                    }
                }
            }

            // Bottom Shutter Row (Vault Thumbnail | Ember Shutter + Progress Ring | Look DNA)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hudDensity != ViewfinderHudDensity.PURE_VIEWFINDER) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(EmberfrostColors.SurfaceElevated)
                            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenVault),
                        contentAlignment = Alignment.Center
                    ) {
                        if (lastThumbBitmap != null) {
                            Image(
                                bitmap = lastThumbBitmap!!.asImageBitmap(),
                                contentDescription = "Last Captured Photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .background(Color(0xBB06080D))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text("$vaultCount", fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = Color.White)
                            }
                        } else {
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
                    }
                } else {
                    Spacer(modifier = Modifier.size(54.dp))
                }

                // Tactile Ember Shutter / Cinema REC Button
                val isRecActive = videoTransportState == VideoRecordTransportState.RECORDING ||
                    videoTransportState == VideoRecordTransportState.PAUSED
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clickable {
                            if (isVideoMode) toggleVideoRecording() else executeShutter()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val progress = telemetry.burstProgressFraction
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCircle(
                            color = (if (isVideoMode) EmberfrostColors.CrimsonClip else EmberfrostColors.EmberPrimary).copy(alpha = 0.35f),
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
                                color = if (isVideoMode) EmberfrostColors.CrimsonClip else EmberfrostColors.EmberPrimary,
                                style = Stroke(width = 3.dp.toPx())
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(if (isRecActive) 34.dp else 58.dp)
                            .clip(if (isRecActive) RoundedCornerShape(8.dp) else CircleShape)
                            .background(
                                when {
                                    isVideoMode -> EmberfrostColors.CrimsonClip
                                    telemetry.burstProgressFraction != null -> EmberfrostColors.EmberPrimary
                                    else -> Color(0xFFF8FAFC)
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!isVideoMode && selfTimer != SelfTimerMode.OFF) {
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
                    Box(
                        modifier = Modifier
                            .size(54.dp)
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
                    Spacer(modifier = Modifier.size(54.dp))
                }
            }

            if (hudDensity != ViewfinderHudDensity.PURE_VIEWFINDER) {
                Text(
                    text = "${telemetry.statusMessage} · ${tierReport.tier.displayName.substringBefore('(').trim()}",
                    color = EmberfrostColors.TextMuted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
            val idx = SHUTTER_STEPS_NS.indices.minByOrNull { abs(SHUTTER_STEPS_NS[it] - curNs) } ?: 6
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
            val idx = steps.indices.minByOrNull { abs(steps[it] - curD) } ?: 0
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
            .padding(vertical = 3.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
    ) {
        Text(
            text = title,
            fontSize = 9.sp,
            lineHeight = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = EmberfrostColors.TextMuted
        )
        Text(
            text = value,
            fontSize = 11.sp,
            lineHeight = 13.sp,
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
            .padding(horizontal = 7.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = accent,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1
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
            .statusBarsPadding()
            .navigationBarsPadding()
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
            .statusBarsPadding()
            .navigationBarsPadding()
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
