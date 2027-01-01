package com.sniperoftdm.emberfrost.ui.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraCharacteristics
import android.media.ThumbnailUtils
import android.os.StatFs
import android.util.Size
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.material3.Button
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.sniperoftdm.emberfrost.camera.AfRackFocusController
import com.sniperoftdm.emberfrost.camera.AfRackFocusPreset
import com.sniperoftdm.emberfrost.camera.EmberfrostCameraController
import com.sniperoftdm.emberfrost.camera.ExposurePriorityMode
import com.sniperoftdm.emberfrost.camera.LightTrailCompositeMode
import com.sniperoftdm.emberfrost.camera.LiveTelemetryState
import com.sniperoftdm.emberfrost.camera.MainsFrequencyHz
import com.sniperoftdm.emberfrost.camera.ManualCameraControlState
import com.sniperoftdm.emberfrost.camera.RackFocusEasing
import com.sniperoftdm.emberfrost.camera.SelfTimerMode
import com.sniperoftdm.emberfrost.camera.ShutterAngleEvaluation
import com.sniperoftdm.emberfrost.field.ArSkyProjector
import com.sniperoftdm.emberfrost.field.NoaaSolarCalculator
import com.sniperoftdm.emberfrost.gl.PreviewLutRenderer
import com.sniperoftdm.emberfrost.gl.PreviewMonitorState
import com.sniperoftdm.emberfrost.gl.WaveformDisplayMode
import com.sniperoftdm.emberfrost.ml.HardwareTier
import com.sniperoftdm.emberfrost.ml.HardwareTierReport
import com.sniperoftdm.emberfrost.root.HardwareTelemetrySnapshot
import com.sniperoftdm.emberfrost.root.ReadOnlyTelemetryCollector
import com.sniperoftdm.emberfrost.storage.export.AndroidMediaStorePublisher
import com.sniperoftdm.emberfrost.storage.export.ExportFormat
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketStore
import com.sniperoftdm.emberfrost.storage.packet.StorageQuotaGuard
import com.sniperoftdm.emberfrost.storage.vault.VideoClipMarkerSidecar
import com.sniperoftdm.emberfrost.storage.vault.VideoClipSidecarRecord
import com.sniperoftdm.emberfrost.storage.vault.VideoClipVaultStore
import com.sniperoftdm.emberfrost.ui.astro.OfflineDeviceLocationHelper
import com.sniperoftdm.emberfrost.ui.components.TactileSteppedRulerDial
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import com.sniperoftdm.emberfrost.video.AudioCaptureConfig
import com.sniperoftdm.emberfrost.video.BitrateCalculator
import com.sniperoftdm.emberfrost.video.EmberfrostVideoRecorder
import com.sniperoftdm.emberfrost.video.ProAudioCaptureEngine
import com.sniperoftdm.emberfrost.video.VideoCapabilitiesProber
import com.sniperoftdm.emberfrost.video.VideoCodecOption
import com.sniperoftdm.emberfrost.video.VideoHdrMode
import com.sniperoftdm.emberfrost.video.VideoPauseResumeController
import com.sniperoftdm.emberfrost.video.VideoRecordTransportState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import kotlin.math.abs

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
 * Simplified Progressive-Disclosure Viewfinder (`v2.1.0-simple-ui`):
 * - Simple Mode default on first launch: 3 top items, 3 thumb pills (or 1 Video summary chip),
 *   hardware lens strip, 3 mode families (`Photo · Video · Studio`), Gallery | Shutter | Flip.
 * - Studio Mode: tap-to-adjust telemetry strip, dynamic active-override chips + Reset all,
 *   collapsible 3-tab HUD bottom drawer (Monitor / Format / Diagnostics), 4 summary video chips
 *   with grouped sheets, swipe-down HUD collapse (1st swipe hides HUD, 2nd returns to Simple).
 * - Cinema Mode: REC tally, SMPTE timecode, VU/PPM meters only during active recording,
 *   low-storage (<20%) countdown guard, zero capability lies (sensor ∩ codec intersection).
 */
@Composable
fun EmberfrostViewfinderScreen(
    hasCameraPermission: Boolean,
    hasAudioPermission: Boolean = true,
    tierReport: HardwareTierReport,
    packetStore: ScenePacketStore,
    defaultExportFormat: ExportFormat,
    publishExportsToGallery: Boolean,
    embedC2paIntegrityProof: Boolean,
    leftHandedErgonomics: Boolean,
    defaultCinemaHudPro: Boolean,
    defaultSimpleMode: Boolean = true,
    gridLinesEnabled: Boolean = false,
    horizonTickEnabled: Boolean = true,
    hapticsEnabled: Boolean,
    showTelemetryStripR7: Boolean,
    probeVendorCapabilities: Boolean = false,
    enableVendorHighFps: Boolean = false,
    vaultCount: Int,
    onUpdateExportFormat: (ExportFormat) -> Unit = {},
    onRequestCameraPermission: () -> Unit,
    onRequestAudioPermission: () -> Unit = {},
    onOpenVault: () -> Unit,
    onOpenAstroCompass: () -> Unit,
    onOpenSettings: () -> Unit,
    onPhotoSaved: (SavedCaptureResult) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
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

    var uiState by remember(defaultSimpleMode, gridLinesEnabled, horizonTickEnabled, defaultCinemaHudPro) {
        mutableStateOf(
            ViewfinderStateReducer.initialFirstLaunchState().copy(
                experienceMode = if (defaultSimpleMode) ViewfinderExperienceMode.SIMPLE else ViewfinderExperienceMode.STUDIO,
                activeFamily = if (defaultSimpleMode) CaptureModeFamily.PHOTO else CaptureModeFamily.STUDIO,
                studioDrawerOpen = !defaultSimpleMode && defaultCinemaHudPro,
                gridEnabled = gridLinesEnabled,
                horizonTickEnabled = horizonTickEnabled
            )
        )
    }

    var guideMode by remember(gridLinesEnabled) {
        mutableStateOf(if (gridLinesEnabled) FramingGuideMode.RULE_OF_THIRDS else FramingGuideMode.NONE)
    }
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
    var lastMergedChip by remember { mutableStateOf<String?>(null) }
    var lightTrailMode by remember { mutableStateOf<LightTrailCompositeMode?>(null) }

    // Cinema Video Recording State (100% offline Camera2 -> MediaCodec + Pro Audio + ISOBMFF tmcd)
    var videoConfig by remember { mutableStateOf(ViewfinderFriendlyLabels.defaultSimpleVideoConfig()) }
    var audioConfig by remember { mutableStateOf(AudioCaptureConfig()) }
    var videoTransportState by remember { mutableStateOf(VideoRecordTransportState.IDLE) }
    var isStartingVideo by remember { mutableStateOf(false) }
    var liveSmpteTimecode by remember { mutableStateOf("00:00:00:00") }
    var videoMarkerCount by remember { mutableIntStateOf(0) }
    var videoVfrWarning by remember { mutableStateOf(false) }
    var requestedAudioPermForVideo by remember { mutableStateOf(false) }
    val videoRecorder = remember(cameraController) { EmberfrostVideoRecorder(cameraController) }
    val proAudioEngine = remember(context) { ProAudioCaptureEngine(context.applicationContext) }
    val audioTelemetry by proAudioEngine.telemetry.collectAsState()
    val videoVaultStore = remember(context) { VideoClipVaultStore(File(context.filesDir, "video_vault")) }
    var pauseResumeController by remember { mutableStateOf(VideoPauseResumeController()) }
    val probedVideoCodecs = remember { runCatching { VideoCapabilitiesProber.probeHardwareCodecs() }.getOrDefault(emptyList()) }

    // Proactively request RECORD_AUDIO permission the first time the user enters Video mode
    LaunchedEffect(uiState.isVideoRecordingFamilyActive, hasAudioPermission) {
        if (uiState.isVideoRecordingFamilyActive && !hasAudioPermission && !requestedAudioPermForVideo) {
            requestedAudioPermForVideo = true
            onRequestAudioPermission()
        }
    }

    val effectiveVideoCapabilities = remember(
        telemetry.activeLens?.cameraId,
        videoConfig.codec,
        probedVideoCodecs,
        probeVendorCapabilities,
        enableVendorHighFps
    ) {
        val activeCap = telemetry.activeLens?.capabilities ?: telemetry.capability
        val sensorStreams = activeCap?.videoOutputCapabilities.orEmpty()
        val hsStreams = activeCap?.highSpeedVideoCapabilities.orEmpty()
        val ccStreams = activeCap?.camcorderVideoCapabilities.orEmpty()
        val vendor4k60 = probeVendorCapabilities && (activeCap?.vendorHighFpsProbe?.vendor4k60Available == true)
        val codecInfo = probedVideoCodecs.firstOrNull { it.codec == videoConfig.codec }
        VideoCapabilitiesProber.intersectFromProbed(
            codec = videoConfig.codec,
            sensorStreams = sensorStreams,
            probedCodec = codecInfo,
            highSpeedStreams = hsStreams,
            camcorderStreams = ccStreams,
            vendor4k60Available = vendor4k60,
            enableVendorHighFps = enableVendorHighFps && videoConfig.codec == VideoCodecOption.HEVC
        )
    }

    LaunchedEffect(effectiveVideoCapabilities) {
        val clamped = VideoCapabilitiesProber.clampConfig(videoConfig, effectiveVideoCapabilities)
        if (clamped.wasClamped) {
            videoConfig = clamped.config
            clamped.friendlyNotice?.let { savedToastMessage = it }
        }
    }

    // Keep camera controller capture mode synced with active family & sub-mode
    LaunchedEffect(uiState.activeCaptureMode) {
        cameraController.setCaptureMode(uiState.activeCaptureMode)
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
                    if (saved.mergedBadge != null) {
                        lastMergedChip = saved.mergedBadge
                    }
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
    val quotaDecision = remember(telemetry.statusMessage, uiState.studioDrawerOpen) {
        quotaGuard.evaluateForRoot(File(context.filesDir, "scenes"), 4000, 3000, 8)
    }
    val storageFreeFraction = remember(quotaDecision.availableSpaceBytes) {
        runCatching {
            val sf = StatFs(context.filesDir.absolutePath)
            val total = sf.totalBytes.coerceAtLeast(1L).toFloat()
            (sf.availableBytes.toFloat() / total).coerceIn(0f, 1f)
        }.getOrDefault(0.5f)
    }

    val deviceLoc = remember { OfflineDeviceLocationHelper.resolveOrFallback(context) }
    val solarSnapshot = remember(deviceLoc) {
        NoaaSolarCalculator.calculate(Instant.now(), deviceLoc.latitudeDeg, deviceLoc.longitudeDeg)
    }

    LaunchedEffect(monitorState) {
        previewRenderer.applyMonitorState(monitorState)
    }

    LaunchedEffect(selectedLook.id) {
        val lutShorts = withContext(Dispatchers.Default) {
            QuickLookLutFactory.buildRgba16fForPreset(selectedLook.id)
        }
        previewRenderer.uploadLutRgba16f(lutShorts, QuickLookLutFactory.PREVIEW_LUT_SIZE)
    }

    // Sample hardware telemetry ONLY when Diagnostics tab is actively open in Studio drawer
    LaunchedEffect(uiState.studioDrawerOpen, uiState.studioDrawerTab, showTelemetryStripR7) {
        while (uiState.studioDrawerOpen && uiState.studioDrawerTab == StudioBottomDrawerTab.DIAGNOSTICS && showTelemetryStripR7) {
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
        if (videoTransportState == VideoRecordTransportState.STOPPED) {
            savedToastMessage = "Finalizing video…"
            return
        }
        if (isStartingVideo) {
            return
        }
        if (videoTransportState == VideoRecordTransportState.RECORDING || videoTransportState == VideoRecordTransportState.PAUSED) {
            val markers = pauseResumeController.getMarkers()
            val activeMs = pauseResumeController.activeDurationMs()
            val markersJson = pauseResumeController.exportMarkersMetadataJson()
            proAudioEngine.onPcmBlockCaptured = null
            proAudioEngine.stop()
            videoTransportState = VideoRecordTransportState.STOPPED
            val clipId = "vid_${System.currentTimeMillis()}"
            scope.launch {
                val clipRes = withContext(Dispatchers.IO) {
                    videoRecorder.stopAndPatchTimecode(
                        metadataJson = markersJson,
                        onPostRecordProxyReady = { proxyReadyFile ->
                            videoVaultStore.updateProxyPath(clipId, proxyReadyFile.absolutePath)
                        }
                    )
                }
                pauseResumeController.stop()
                videoTransportState = VideoRecordTransportState.IDLE
                videoMarkerCount = 0
                uiState = uiState.copy(activeSheet = ViewfinderSheetTarget.NONE)
                if (clipRes != null && clipRes.isValidOutput) {
                    videoVfrWarning = clipRes.vfrWarningDetected
                    var publishedToGallery = false
                    var videoThumb: Bitmap? = null
                    withContext(Dispatchers.IO) {
                        videoVaultStore.registerClip(
                            VideoClipSidecarRecord(
                                clipId = clipId,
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
                        if (publishExportsToGallery) {
                            val pub = AndroidMediaStorePublisher(context.applicationContext)
                                .publishVideoFile(sourceFile = clipRes.masterFile)
                            publishedToGallery = pub != null
                        }
                        videoThumb = runCatching {
                            ThumbnailUtils.createVideoThumbnail(clipRes.masterFile, Size(256, 256), null)
                        }.getOrNull()
                    }
                    if (videoThumb != null) {
                        lastThumbBitmap = videoThumb
                    }
                    val audioTag = if (clipRes.audioTrackIncluded) " + AAC" else " (No Audio)"
                    val tcTag = if (clipRes.tmcdPatched) " + TC" else ""
                    val proxyTag = if (clipRes.proxyDeferredToPostRecord) " (1080p proxy queued)" else ""
                    val galleryTag = if (publishedToGallery) " → Gallery" else ""
                    savedToastMessage = "Saved ${clipRes.codec.label} ${clipRes.width}x${clipRes.height} ${clipRes.fps}fps$audioTag$tcTag$proxyTag$galleryTag"
                } else if (clipRes != null) {
                    withContext(Dispatchers.IO) {
                        runCatching { clipRes.masterFile.delete() }
                    }
                    savedToastMessage = clipRes.muxerError ?: "Video save failed (0 frames encoded)"
                } else {
                    savedToastMessage = "Video recording stopped"
                }
            }
        } else {
            val wantsAudio = !audioConfig.muted
            val hasPermNow = proAudioEngine.hasRequiredPermissions(audioConfig.inputRoute)
            if (wantsAudio && !hasPermNow && !hasAudioPermission) {
                onRequestAudioPermission()
                savedToastMessage = "Allow microphone permission, then tap Record for audio"
                return
            }

            isStartingVideo = true
            val clamped = VideoCapabilitiesProber.clampConfig(videoConfig, effectiveVideoCapabilities)
            if (clamped.wasClamped) {
                videoConfig = clamped.config
                clamped.friendlyNotice?.let { savedToastMessage = it }
            }
            val safeCfg = clamped.config
            val videoDir = File(context.filesDir, "videos").apply { mkdirs() }
            val stamp = System.currentTimeMillis()
            val ext = safeCfg.container.extension
            val masterFile = File(videoDir, "EF_VID_$stamp.$ext")
            val proxyFile = if (safeCfg.enableProxy1080p) File(videoDir, "EF_VID_${stamp}_proxy.mp4") else null
            pauseResumeController = VideoPauseResumeController(safeCfg.fps, safeCfg.dropFrameTimecode)
            videoMarkerCount = 0
            videoVfrWarning = false
            uiState = uiState.copy(activeSheet = ViewfinderSheetTarget.NONE, studioDrawerOpen = false)

            // Pre-start ProAudioCaptureEngine BEFORE configuring MediaCodec/Camera2 so we know the exact
            // opened sample rate & channel count (handling 96kHz/Stereo fallbacks) and avoid startup races.
            val preStartNs = System.nanoTime()
            proAudioEngine.onPcmBlockCaptured = null
            val audioStarted = if (wantsAudio && hasPermNow) {
                proAudioEngine.start(audioConfig, preStartNs)
            } else {
                false
            }
            if (wantsAudio && !audioStarted) {
                savedToastMessage = proAudioEngine.telemetry.value.hotPlugFallbackMessage
                    ?: "Microphone unavailable — recording video only"
            }

            val effectiveSampleRate = if (audioStarted) proAudioEngine.activeSampleRateHz else audioConfig.sampleRate.hz
            val effectiveChannels = if (audioStarted) proAudioEngine.activeChannelCount else audioConfig.channelMode.channelCount

            videoRecorder.startRecording(
                masterOutputFile = masterFile,
                proxyOutputFile = proxyFile,
                config = safeCfg,
                probedCodecs = probedVideoCodecs,
                requiresHighSpeedSession = effectiveVideoCapabilities.requiresHighSpeedSession(safeCfg.resolution, safeCfg.fps),
                enableMtkVendorHfps = probeVendorCapabilities && enableVendorHighFps && safeCfg.codec == VideoCodecOption.HEVC && safeCfg.fps >= 60,
                enableAudio = audioStarted,
                audioSampleRateHz = effectiveSampleRate,
                audioChannels = effectiveChannels,
                orientationHintDegrees = telemetry.activeLens?.capabilities?.sensorOrientationDeg ?: 90,
                pauseResumeController = pauseResumeController,
                onStarted = {
                    val startNs = System.nanoTime()
                    pauseResumeController.start(startNs)
                    videoRecorder.setRecordingAnchorNs(startNs)
                    if (audioStarted) {
                        proAudioEngine.resetClockAnchor(startNs)
                        proAudioEngine.onPcmBlockCaptured = { pcm, frames, ptsUs ->
                            videoRecorder.feedAudioPcm16(pcm, frames, ptsUs)
                        }
                    }
                    scope.launch {
                        isStartingVideo = false
                        videoTransportState = VideoRecordTransportState.RECORDING
                    }
                },
                onError = { err ->
                    proAudioEngine.onPcmBlockCaptured = null
                    proAudioEngine.stop()
                    scope.launch {
                        isStartingVideo = false
                        videoTransportState = VideoRecordTransportState.IDLE
                        savedToastMessage = err
                    }
                }
            )
        }
    }

    val isRecActive = videoTransportState == VideoRecordTransportState.RECORDING ||
        videoTransportState == VideoRecordTransportState.PAUSED
    val lensLabel = telemetry.activeLens?.zoomLabel ?: "1×"
    val mc = telemetry.manualControl
    val hasManualOverride = mc.manualIso != null ||
        mc.manualExposureNs != null ||
        mc.manualKelvin != null ||
        mc.manualFocusDiopters != null ||
        mc.infinityLockEnabled

    val otherFacingLens = telemetry.availableLenses.firstOrNull {
        it.lensFacing != telemetry.activeLens?.lensFacing
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(EmberfrostColors.ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // =========================================================================
        // BAND 1: TOP BAR (Simple: strictly 3 items | Studio: Studio + HUD + Lens + Settings)
        // =========================================================================
        AnimatedVisibility(
            visible = !(uiState.isStudioMode && uiState.studioHudHidden),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            if (uiState.isSimpleMode) {
                SimpleModeTopBar(
                    hasManualOverride = hasManualOverride,
                    lensLabel = lensLabel,
                    onTapAutoPill = {
                        uiState = ViewfinderStateReducer.toggleExperienceMode(uiState)
                    },
                    onTapLensPill = {
                        uiState = uiState.copy(
                            activeSheet = if (uiState.activeSheet == ViewfinderSheetTarget.LENS) ViewfinderSheetTarget.NONE
                            else ViewfinderSheetTarget.LENS
                        )
                    },
                    onOpenSettings = onOpenSettings
                )
            } else {
                StudioModeTopBar(
                    lensLabel = lensLabel,
                    drawerOpen = uiState.studioDrawerOpen,
                    onReturnToSimple = {
                        uiState = ViewfinderStateReducer.toggleExperienceMode(uiState)
                    },
                    onToggleDrawer = {
                        uiState = uiState.copy(
                            studioDrawerOpen = !uiState.studioDrawerOpen,
                            activeSheet = ViewfinderSheetTarget.NONE
                        )
                    },
                    onTapLens = {
                        uiState = uiState.copy(
                            activeSheet = if (uiState.activeSheet == ViewfinderSheetTarget.LENS) ViewfinderSheetTarget.NONE
                            else ViewfinderSheetTarget.LENS
                        )
                    },
                    onOpenSettings = onOpenSettings
                )
            }
        }

        // =========================================================================
        // BAND 2: UNDISTORTED CAMERA VIEWPORT + SWIPE-DOWN HUD GESTURE
        // =========================================================================
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color.Black)
                .border(0.75.dp, EmberfrostColors.CardRimBrush, RoundedCornerShape(24.dp))
                .pointerInput(uiState) {
                    var cumulativeDragPx = 0f
                    detectVerticalDragGestures(
                        onDragStart = { cumulativeDragPx = 0f },
                        onVerticalDrag = { _, dragAmount -> cumulativeDragPx += dragAmount },
                        onDragEnd = {
                            val deltaDp = with(density) { cumulativeDragPx.toDp().value }
                            val next = ViewfinderStateReducer.onVerticalSwipe(uiState, deltaDp)
                            if (next != uiState) {
                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                uiState = next
                            }
                            cumulativeDragPx = 0f
                        }
                    )
                }
        ) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(wbEyedropperActive) {
                        detectTapGestures(
                            onTap = { offset ->
                                val nx = (offset.x / size.width.toFloat()).coerceIn(0.05f, 0.95f)
                                val ny = (offset.y / size.height.toFloat()).coerceIn(0.05f, 0.95f)
                                if (wbEyedropperActive) {
                                    val sampled = cameraController.sampleWbPatchAt(nx, ny)
                                    val sol = cameraController.applyWbEyedropperSample(sampled[0], sampled[1], sampled[2])
                                    savedToastMessage = "WB Picked (${"%.2f".format(sampled[0])},${"%.2f".format(sampled[1])},${"%.2f".format(sampled[2])}): ${sol.kelvin}K (${"%+.2f".format(sol.duvTint)} tint)"
                                    wbEyedropperActive = false
                                } else {
                                    tapFocusPoint = Pair(nx, ny)
                                    cameraController.setTapMetering(nx, ny)
                                    monitorState = monitorState.copy(focusLoupeCenterX = nx, focusLoupeCenterY = ny)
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

            // Framing Guides & Roll-Gated Horizon Tick (Simple) or Dual-Axis Level (Studio)
            ViewfinderOpticalOverlays(
                guideMode = if (uiState.isSimpleMode) {
                    if (uiState.gridEnabled) FramingGuideMode.RULE_OF_THIRDS else FramingGuideMode.NONE
                } else guideMode,
                rollDeg = telemetry.horizonTilt.rollDeg,
                isTiltedAlert = telemetry.horizonTilt.isTiltedAlert,
                tapFocusNormalized = tapFocusPoint,
                aeLocked = mc.aeLocked,
                showFullGuides = !(uiState.isStudioMode && uiState.studioHudHidden),
                simpleHorizonTickOnly = uiState.isSimpleMode,
                horizonTickEnabled = uiState.horizonTickEnabled
            )

            // AR Sky Overlay (Studio Monitor drawer opt-in)
            if (showArSkyOverlay && uiState.isStudioMode) {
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

            // Cinema Mode Overlay: ONLY visible during active recording (REC / PAUSED)
            if (isRecActive) {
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
                    storageFreeFraction = storageFreeFraction,
                    showStorageCountdownToggle = uiState.showStorageCountdownToggle,
                    hudHidden = uiState.studioHudHidden,
                    onPauseResume = {
                        val nowNs = System.nanoTime()
                        if (videoTransportState == VideoRecordTransportState.RECORDING) {
                            if (pauseResumeController.pause(nowNs)) {
                                videoRecorder.pause(nowNs)
                                videoTransportState = VideoRecordTransportState.PAUSED
                            }
                        } else if (videoTransportState == VideoRecordTransportState.PAUSED) {
                            if (pauseResumeController.resume(nowNs)) {
                                videoRecorder.resume(nowNs)
                                videoTransportState = VideoRecordTransportState.RECORDING
                            }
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

            // Live Computational Merge Progress Chip ("MERGED 3/12", project-camera pattern)
            val activeMergeChip = telemetry.mergedProgressChip ?: lastMergedChip
            if (activeMergeChip != null && !isRecActive) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .clip(CircleShape)
                        .background(EmberfrostColors.SurfaceGlass)
                        .border(0.75.dp, EmberfrostColors.FrostCyan.copy(alpha = 0.65f), CircleShape)
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = activeMergeChip,
                        color = EmberfrostColors.FrostCyan,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            // Live Sensor Clipping Map readout pill (when enabled in Monitor drawer)
            if (monitorState.clippingMapEnabled) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .clip(CircleShape)
                        .background(EmberfrostColors.SurfaceGlass)
                        .border(0.75.dp, EmberfrostColors.CrimsonClip.copy(alpha = 0.65f), CircleShape)
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = telemetry.clippingStats.formatReadout(),
                        color = EmberfrostColors.TextPrimary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            // Crisp shutter flash
            if (flashAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.White.copy(alpha = flashAlpha))
                )
            }

            // Friendly toast banner (captures, capability clamp notices, WB picks)
            savedToastMessage?.let { msg ->
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 14.dp, start = 18.dp, end = 18.dp)
                        .clip(CircleShape)
                        .background(EmberfrostColors.SurfaceGlass)
                        .border(0.75.dp, EmberfrostColors.CardRimBrush, CircleShape)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = msg,
                        color = EmberfrostColors.TextPrimary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Self-timer countdown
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
        }

        // =========================================================================
        // BAND 3: PROGRESSIVE BOTTOM CONTROL DECK
        // =========================================================================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(EmberfrostColors.ObsidianBg)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Active adjustment or grouped sheet
            if (uiState.activeSheet != ViewfinderSheetTarget.NONE) {
                ActiveViewfinderSheetHost(
                    sheetTarget = uiState.activeSheet,
                    uiState = uiState,
                    telemetry = telemetry,
                    videoConfig = videoConfig,
                    audioConfig = audioConfig,
                    monitorState = monitorState,
                    effectiveVideoCapabilities = effectiveVideoCapabilities,
                    defaultExportFormat = defaultExportFormat,
                    solarLightBandName = solarSnapshot.lightBand.name,
                    mainsHz = mainsHz,
                    shutterAngleEval = shutterAngleEval,
                    rackFocusPreset = rackFocusPreset,
                    rackPullProgress = rackPullProgress,
                    wbEyedropperActive = wbEyedropperActive,
                    hapticsEnabled = hapticsEnabled,
                    onUpdateManual = { transform -> cameraController.updateManualControl(transform) },
                    onFocusLoupeChange = { enabled ->
                        monitorState = monitorState.copy(focusLoupeEnabled = enabled, isDraggingManualFocus = enabled)
                    },
                    onToggleMainsHz = {
                        mainsHz = if (mainsHz == MainsFrequencyHz.HZ_50) MainsFrequencyHz.HZ_60 else MainsFrequencyHz.HZ_50
                        mc.shutterAngleDeg?.let { a ->
                            shutterAngleEval = cameraController.setShutterAngle(a, 24f, mainsHz)
                        }
                    },
                    onSelectShutterAngle = { deg ->
                        shutterAngleEval = cameraController.setShutterAngle(deg, 24f, mainsHz)
                    },
                    onUpdateRackPreset = { rackFocusPreset = it },
                    onTriggerRackPull = { forward ->
                        scope.launch {
                            val maxD = telemetry.activeLens?.capabilities?.minimumFocusDistanceDiopters ?: 10f
                            val startMs = System.currentTimeMillis()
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
                    },
                    onToggleWbEyedropper = { wbEyedropperActive = !wbEyedropperActive },
                    onOpenAstroCompass = onOpenAstroCompass,
                    onSelectLens = { lens ->
                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        cameraController.switchLens(lens.cameraId)
                    },
                    onSelectExportFormat = onUpdateExportFormat,
                    onUpdateVideoConfig = { videoConfig = it },
                    onUpdateAudioConfig = {
                        audioConfig = it
                        proAudioEngine.setMuted(it.muted)
                        proAudioEngine.setClipGuardEnabled(it.clipGuardEnabled)
                    },
                    onUpdateVideoControl = { vc -> cameraController.updateVideoControl { vc } },
                    onUpdateMonitorState = { monitorState = it },
                    onCapabilityClampNotice = { savedToastMessage = it },
                    onSelectPhotoSubMode = { sm -> uiState = uiState.copy(photoSubMode = sm) },
                    onSelectVideoSubMode = { sm -> uiState = uiState.copy(videoSubMode = sm) },
                    onSelectStudioSubMode = { sm -> uiState = uiState.copy(studioSubMode = sm) },
                    onDismiss = {
                        monitorState = monitorState.copy(focusLoupeEnabled = false, isDraggingManualFocus = false)
                        uiState = uiState.copy(activeSheet = ViewfinderSheetTarget.NONE)
                    }
                )
            }

            // Collapsible 3-tab Studio HUD Bottom Drawer (Monitor / Format / Diagnostics)
            if (uiState.isStudioMode && uiState.studioDrawerOpen && !uiState.studioHudHidden) {
                StudioBottomDrawer(
                    selectedTab = uiState.studioDrawerTab,
                    onSelectTab = { uiState = uiState.copy(studioDrawerTab = it) },
                    onCloseDrawer = { uiState = uiState.copy(studioDrawerOpen = false) },
                    telemetry = telemetry,
                    monitorState = monitorState,
                    onUpdateMonitorState = { monitorState = it },
                    showScopesOverlay = showScopesOverlay,
                    onToggleScopes = { showScopesOverlay = !showScopesOverlay },
                    waveformMode = waveformMode,
                    onToggleWaveformMode = {
                        waveformMode = if (waveformMode == WaveformDisplayMode.LUMA) {
                            WaveformDisplayMode.RGB_PARADE
                        } else WaveformDisplayMode.LUMA
                    },
                    showArSkyOverlay = showArSkyOverlay,
                    onToggleArSky = { showArSkyOverlay = !showArSkyOverlay },
                    showMonitorSheet = showMonitorSheet,
                    onToggleMonitorSheet = { showMonitorSheet = !showMonitorSheet },
                    guideMode = guideMode,
                    onSelectGuideMode = { guideMode = it },
                    onSelectMeteringMode = { cameraController.setMeteringMode(it) },
                    lightTrailMode = lightTrailMode,
                    onCycleLightTrailMode = {
                        lightTrailMode = when (lightTrailMode) {
                            null -> LightTrailCompositeMode.MAX_BRIGHTEN
                            LightTrailCompositeMode.MAX_BRIGHTEN -> LightTrailCompositeMode.LINEAR_MEAN
                            LightTrailCompositeMode.LINEAR_MEAN -> null
                        }
                    },
                    selectedExportFormat = defaultExportFormat,
                    onSelectExportFormat = onUpdateExportFormat,
                    selfTimer = selfTimer,
                    onCycleSelfTimer = {
                        selfTimer = SelfTimerMode.entries[(selfTimer.ordinal + 1) % SelfTimerMode.entries.size]
                    },
                    onOpenAstroCompass = onOpenAstroCompass,
                    quotaDecision = quotaDecision,
                    hwTelemetry = hwTelemetry,
                    tierReport = tierReport,
                    effectiveVideoCapabilities = effectiveVideoCapabilities
                )
            }

            // Studio Look DNA Strip (optional toggle from right button in Studio Mode)
            AnimatedVisibility(visible = uiState.isStudioMode && showLookStrip && !uiState.studioHudHidden) {
                QuickLookStripPanel(
                    selectedLook = selectedLook,
                    lutStrength = monitorState.lutStrength,
                    onSelectLook = { preset ->
                        selectedLook = preset
                        monitorState = monitorState.copy(lutStrength = preset.defaultStrength)
                    },
                    onChangeStrength = { monitorState = monitorState.copy(lutStrength = it) }
                )
            }

            // Mode-specific above-shutter controls
            if (uiState.isSimpleMode) {
                if (!isRecActive) {
                    SimpleModeThumbZoneControls(
                        isVideoRecorderActive = uiState.isVideoRecordingFamilyActive,
                        manualControl = mc,
                        videoConfig = videoConfig,
                        activeSheet = uiState.activeSheet,
                        onTapEvPill = {
                            uiState = uiState.copy(
                                activeSheet = if (uiState.activeSheet == ViewfinderSheetTarget.EV) ViewfinderSheetTarget.NONE
                                else ViewfinderSheetTarget.EV
                            )
                        },
                        onTapFocusPill = {
                            val isManualFocus = mc.manualFocusDiopters != null || mc.infinityLockEnabled
                            if (isManualFocus && uiState.activeSheet != ViewfinderSheetTarget.FOCUS) {
                                // Quick toggle back to AF or open sheet
                                uiState = uiState.copy(activeSheet = ViewfinderSheetTarget.FOCUS)
                            } else {
                                val opening = uiState.activeSheet != ViewfinderSheetTarget.FOCUS
                                uiState = uiState.copy(
                                    activeSheet = if (opening) ViewfinderSheetTarget.FOCUS else ViewfinderSheetTarget.NONE
                                )
                                monitorState = monitorState.copy(focusLoupeEnabled = opening)
                            }
                        },
                        onTapWbPill = {
                            uiState = uiState.copy(
                                activeSheet = if (uiState.activeSheet == ViewfinderSheetTarget.WB) ViewfinderSheetTarget.NONE
                                else ViewfinderSheetTarget.WB
                            )
                        },
                        onTapVideoSummary = {
                            uiState = uiState.copy(
                                activeSheet = if (uiState.activeSheet == ViewfinderSheetTarget.SIMPLE_VIDEO) ViewfinderSheetTarget.NONE
                                else ViewfinderSheetTarget.SIMPLE_VIDEO
                            )
                        }
                    )

                    HardwareLensPickerStrip(
                        availableLenses = telemetry.availableLenses,
                        activeLensId = telemetry.activeLens?.cameraId,
                        onSelectLens = { lens ->
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            cameraController.switchLens(lens.cameraId)
                        }
                    )
                }
            } else if (!uiState.studioHudHidden) {
                // Studio Mode: Tap-to-adjust telemetry strip + dynamic active-override chips
                StudioTapToAdjustTelemetryStrip(
                    manualControl = mc,
                    lastIso = telemetry.lastIso,
                    lastExposureNs = telemetry.lastExposureNs,
                    activeSheet = uiState.activeSheet,
                    onTapField = { field ->
                        val next = ViewfinderStateReducer.onTapTelemetryField(uiState, field)
                        uiState = next.copy(studioDrawerOpen = false)
                        if (field == StudioTelemetryField.FOCUS) {
                            monitorState = monitorState.copy(focusLoupeEnabled = next.activeSheet == ViewfinderSheetTarget.FOCUS)
                        }
                    },
                    onToggleAeLock = {
                        cameraController.updateManualControl { it.copy(aeLocked = !it.aeLocked) }
                    }
                )

                DynamicActiveOverrideStrip(
                    manualControl = mc,
                    onClearOverride = { kind ->
                        cameraController.updateManualControl { ViewfinderStateReducer.clearOverride(it, kind) }
                    },
                    onResetAll = {
                        cameraController.updateManualControl { ViewfinderStateReducer.resetAllOverrides(it) }
                    }
                )

                // Studio Video mode: 4 summary chips (never the permanent 25-chip grid!)
                if (uiState.isVideoRecordingFamilyActive && !isRecActive) {
                    StudioVideoSummaryChipRow(
                        config = videoConfig,
                        videoControl = telemetry.videoControl,
                        desqueeze = monitorState.anamorphicDesqueeze,
                        activeSheet = uiState.activeSheet,
                        onSelectGroup = { group ->
                            val target = when (group) {
                                StudioVideoSummaryGroup.FORMAT -> ViewfinderSheetTarget.STUDIO_VIDEO_FORMAT
                                StudioVideoSummaryGroup.COLOR -> ViewfinderSheetTarget.STUDIO_VIDEO_COLOR
                                StudioVideoSummaryGroup.STABILIZATION -> ViewfinderSheetTarget.STUDIO_VIDEO_STAB
                                StudioVideoSummaryGroup.ANAMORPHIC -> ViewfinderSheetTarget.STUDIO_VIDEO_ANAMORPHIC
                            }
                            uiState = uiState.copy(
                                studioDrawerOpen = false,
                                activeSheet = if (uiState.activeSheet == target) ViewfinderSheetTarget.NONE else target
                            )
                        }
                    )
                }
            }

            // 3-Family Mode Carousel: Photo · Video · Studio (never clips off-screen)
            if (!isRecActive && !(uiState.isStudioMode && uiState.studioHudHidden)) {
                ModeFamilyCarousel(
                    uiState = uiState,
                    onSelectFamily = { family ->
                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        uiState = ViewfinderStateReducer.selectFamily(uiState, family)
                    },
                    onOpenSubModeSheet = { family ->
                        val sheet = when (family) {
                            CaptureModeFamily.PHOTO -> ViewfinderSheetTarget.PHOTO_SUBMODES
                            CaptureModeFamily.VIDEO -> ViewfinderSheetTarget.VIDEO_SUBMODES
                            CaptureModeFamily.STUDIO -> ViewfinderSheetTarget.STUDIO_SUBMODES
                        }
                        uiState = uiState.copy(
                            studioDrawerOpen = false,
                            activeSheet = if (uiState.activeSheet == sheet) ViewfinderSheetTarget.NONE else sheet
                        )
                    }
                )
            }

            // Bottom Action Row: Gallery | Shutter / REC | Flip (Simple) or Look (Studio)
            ViewfinderShutterActionRow(
                isSimpleMode = uiState.isSimpleMode,
                isVideoRecorderActive = uiState.isVideoRecordingFamilyActive,
                isRecordingActive = isRecActive,
                burstProgressFraction = telemetry.burstProgressFraction,
                selfTimer = selfTimer,
                vaultCount = vaultCount,
                lastThumbBitmap = lastThumbBitmap,
                showLookStrip = showLookStrip,
                canFlipCamera = otherFacingLens != null,
                onOpenVault = onOpenVault,
                onShutterClick = {
                    if (uiState.isVideoRecordingFamilyActive) toggleVideoRecording() else executeShutter()
                },
                onShutterLongPress = {
                    uiState = uiState.copy(activeSheet = ViewfinderSheetTarget.FORMAT)
                },
                onFlipCamera = {
                    otherFacingLens?.let { lens ->
                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        cameraController.switchLens(lens.cameraId)
                    }
                },
                onToggleLookStrip = { showLookStrip = !showLookStrip }
            )
        }
    }
}

@Composable
private fun ActiveViewfinderSheetHost(
    sheetTarget: ViewfinderSheetTarget,
    uiState: ViewfinderUiState,
    telemetry: LiveTelemetryState,
    videoConfig: com.sniperoftdm.emberfrost.video.VideoRecordingConfig,
    audioConfig: AudioCaptureConfig,
    monitorState: PreviewMonitorState,
    effectiveVideoCapabilities: com.sniperoftdm.emberfrost.video.EffectiveVideoCapabilities,
    defaultExportFormat: ExportFormat,
    solarLightBandName: String,
    mainsHz: MainsFrequencyHz,
    shutterAngleEval: ShutterAngleEvaluation?,
    rackFocusPreset: AfRackFocusPreset,
    rackPullProgress: Float?,
    wbEyedropperActive: Boolean,
    hapticsEnabled: Boolean,
    onUpdateManual: ((ManualCameraControlState) -> ManualCameraControlState) -> Unit,
    onFocusLoupeChange: (Boolean) -> Unit,
    onToggleMainsHz: () -> Unit,
    onSelectShutterAngle: (Float?) -> Unit,
    onUpdateRackPreset: (AfRackFocusPreset) -> Unit,
    onTriggerRackPull: (Boolean) -> Unit,
    onToggleWbEyedropper: () -> Unit,
    onOpenAstroCompass: () -> Unit,
    onSelectLens: (com.sniperoftdm.emberfrost.camera.LensProfile) -> Unit,
    onSelectExportFormat: (ExportFormat) -> Unit,
    onUpdateVideoConfig: (com.sniperoftdm.emberfrost.video.VideoRecordingConfig) -> Unit,
    onUpdateAudioConfig: (AudioCaptureConfig) -> Unit,
    onUpdateVideoControl: (com.sniperoftdm.emberfrost.camera.VideoExposureControlState) -> Unit,
    onUpdateMonitorState: (PreviewMonitorState) -> Unit,
    onCapabilityClampNotice: (String) -> Unit,
    onSelectPhotoSubMode: (PhotoSubMode) -> Unit,
    onSelectVideoSubMode: (VideoSubMode) -> Unit,
    onSelectStudioSubMode: (StudioSubMode) -> Unit,
    onDismiss: () -> Unit
) {
    val mc = telemetry.manualControl
    when (sheetTarget) {
        ViewfinderSheetTarget.ISO -> {
            val idx = ISO_STEPS.indexOf(mc.manualIso ?: telemetry.lastIso).let { if (it >= 0) it else 1 }
            SheetCardContainer(title = "ISO Sensitivity", onDismiss = onDismiss) {
                TactileSteppedRulerDial(
                    label = "ISO",
                    formattedValue = mc.manualIso?.toString() ?: "Auto (${telemetry.lastIso})",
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
        }

        ViewfinderSheetTarget.SHUTTER -> {
            val curNs = mc.manualExposureNs ?: telemetry.lastExposureNs
            val idx = SHUTTER_STEPS_NS.indices.minByOrNull { abs(SHUTTER_STEPS_NS[it] - curNs) } ?: 6
            SheetCardContainer(title = "Shutter Speed & Angle", onDismiss = onDismiss) {
                ShutterAngleSelectorBar(
                    activeAngleDeg = mc.shutterAngleDeg,
                    evaluation = shutterAngleEval,
                    mainsHz = mainsHz,
                    onToggleMainsHz = onToggleMainsHz,
                    onSelectAngle = onSelectShutterAngle
                )
                TactileSteppedRulerDial(
                    label = "SHUTTER",
                    formattedValue = mc.manualExposureNs?.let { ViewfinderFriendlyLabels.shutterLabel(it) }
                        ?: "Auto (${ViewfinderFriendlyLabels.shutterLabel(telemetry.lastExposureNs)})",
                    isAuto = mc.manualExposureNs == null,
                    stepLabels = SHUTTER_STEPS_NS.map { ViewfinderFriendlyLabels.shutterLabel(it) },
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
                                shutterAngleDeg = null,
                                exposureMode = if (it.manualIso != null) ExposurePriorityMode.ISO_PRIORITY else ExposurePriorityMode.AUTO
                            )
                        }
                    }
                )
            }
        }

        ViewfinderSheetTarget.EV -> {
            if (uiState.isSimpleMode) {
                SimpleEvSliderSheet(
                    evCompensationSteps = mc.evCompensationSteps,
                    onChangeEvSteps = { steps -> onUpdateManual { it.copy(evCompensationSteps = steps) } },
                    onResetEv = { onUpdateManual { it.copy(evCompensationSteps = 0) } },
                    onDismiss = onDismiss
                )
            } else {
                val idx = EV_STEPS.indexOf(mc.evCompensationSteps).let { if (it >= 0) it else 9 }
                SheetCardContainer(title = "Exposure Compensation", onDismiss = onDismiss) {
                    TactileSteppedRulerDial(
                        label = "EV",
                        formattedValue = "%+.1f EV".format(mc.evCompensationSteps / 3.0),
                        isAuto = mc.evCompensationSteps == 0,
                        stepLabels = EV_STEPS.map { "%+.1f".format(it / 3.0) },
                        selectedIndex = idx,
                        hapticsEnabled = hapticsEnabled,
                        onSelectIndex = { i -> onUpdateManual { it.copy(evCompensationSteps = EV_STEPS[i]) } },
                        onResetAuto = { onUpdateManual { it.copy(evCompensationSteps = 0) } }
                    )
                }
            }
        }

        ViewfinderSheetTarget.WB -> {
            val idx = KELVIN_STEPS.indexOf(mc.manualKelvin ?: 5500).let { if (it >= 0) it else 6 }
            SheetCardContainer(title = "White Balance", onDismiss = onDismiss) {
                WbTintAndEyedropperBar(
                    tint = mc.manualTint,
                    eyedropperActive = wbEyedropperActive,
                    onTintChange = { t -> onUpdateManual { it.copy(manualTint = t, manualKelvin = it.manualKelvin ?: 5600) } },
                    onResetTint = { onUpdateManual { it.copy(manualTint = 0f) } },
                    onToggleEyedropper = onToggleWbEyedropper,
                    autoSceneLabel = ViewfinderFriendlyLabels.autoSceneLabel(solarLightBandName),
                    onAutoSceneClick = onOpenAstroCompass
                )
                TactileSteppedRulerDial(
                    label = "KELVIN",
                    formattedValue = ViewfinderFriendlyLabels.whiteBalanceLabel(mc.manualKelvin),
                    isAuto = mc.manualKelvin == null,
                    stepLabels = KELVIN_STEPS.map { "${it}K" },
                    selectedIndex = idx,
                    hapticsEnabled = hapticsEnabled,
                    onSelectIndex = { i -> onUpdateManual { it.copy(manualKelvin = KELVIN_STEPS[i]) } },
                    onResetAuto = { onUpdateManual { it.copy(manualKelvin = null, manualTint = 0f) } }
                )
            }
        }

        ViewfinderSheetTarget.FOCUS -> {
            val maxD = (telemetry.activeLens?.capabilities?.minimumFocusDistanceDiopters ?: 10f).coerceAtLeast(1f)
            val steps = (0..20).map { (it / 20f) * maxD }
            val curD = mc.manualFocusDiopters ?: 0f
            val idx = steps.indices.minByOrNull { abs(steps[it] - curD) } ?: 0
            SheetCardContainer(title = ViewfinderFriendlyLabels.focusLabel(mc.manualFocusDiopters, mc.infinityLockEnabled), onDismiss = onDismiss) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SheetSelectableChip("Auto Focus", mc.manualFocusDiopters == null && !mc.infinityLockEnabled) {
                        onFocusLoupeChange(false)
                        onUpdateManual { it.copy(manualFocusDiopters = null, infinityLockEnabled = false) }
                    }
                    SheetSelectableChip("∞ Lock", mc.infinityLockEnabled, EmberfrostColors.FrostCyan) {
                        onFocusLoupeChange(false)
                        onUpdateManual { it.copy(infinityLockEnabled = !it.infinityLockEnabled, manualFocusDiopters = null) }
                    }
                }
                TactileSteppedRulerDial(
                    label = "FOCUS DISTANCE",
                    formattedValue = ViewfinderFriendlyLabels.focusLabel(mc.manualFocusDiopters, mc.infinityLockEnabled),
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
                if (uiState.isStudioMode) {
                    FocusQualityBarGraph(reading = telemetry.focusQuality, modifier = Modifier.fillMaxWidth())
                    AfRackFocusPullPanel(
                        preset = rackFocusPreset,
                        currentDiopters = mc.manualFocusDiopters ?: telemetry.lastFocusDistanceDiopters,
                        pullProgress = rackPullProgress,
                        onSetPointA = { onUpdateRackPreset(rackFocusPreset.copy(pointADiopters = it)) },
                        onSetPointB = { onUpdateRackPreset(rackFocusPreset.copy(pointBDiopters = it)) },
                        onUpdateDuration = { onUpdateRackPreset(rackFocusPreset.copy(durationSec = it)) },
                        onToggleEasing = {
                            onUpdateRackPreset(
                                rackFocusPreset.copy(
                                    easing = if (rackFocusPreset.easing == RackFocusEasing.SMOOTH_HERMITE) {
                                        RackFocusEasing.LINEAR
                                    } else RackFocusEasing.SMOOTH_HERMITE
                                )
                            )
                        },
                        onTriggerPull = onTriggerRackPull
                    )
                }
            }
        }

        ViewfinderSheetTarget.LENS -> LensPickerSheet(
            availableLenses = telemetry.availableLenses,
            activeLensId = telemetry.activeLens?.cameraId,
            onSelectLens = onSelectLens,
            onDismiss = onDismiss
        )

        ViewfinderSheetTarget.FORMAT -> CaptureFormatSelectorSheet(
            selectedFormat = defaultExportFormat,
            onSelectFormat = onSelectExportFormat,
            onDismiss = onDismiss
        )

        ViewfinderSheetTarget.SIMPLE_VIDEO -> SimpleVideoGroupedSheet(
            config = videoConfig,
            videoControl = telemetry.videoControl,
            desqueeze = monitorState.anamorphicDesqueeze,
            effectiveCapabilities = effectiveVideoCapabilities,
            onUpdateConfig = onUpdateVideoConfig,
            onUpdateVideoControl = onUpdateVideoControl,
            onSelectDesqueeze = { d -> onUpdateMonitorState(monitorState.copy(anamorphicDesqueeze = d)) },
            onCapabilityClampNotice = onCapabilityClampNotice,
            onDismiss = onDismiss
        )

        ViewfinderSheetTarget.STUDIO_VIDEO_FORMAT -> StudioVideoFormatSheet(
            config = videoConfig,
            audioConfig = audioConfig,
            videoControl = telemetry.videoControl,
            effectiveCapabilities = effectiveVideoCapabilities,
            onUpdateConfig = onUpdateVideoConfig,
            onUpdateAudio = onUpdateAudioConfig,
            onUpdateVideoControl = onUpdateVideoControl,
            onCapabilityClampNotice = onCapabilityClampNotice,
            onDismiss = onDismiss
        )

        ViewfinderSheetTarget.STUDIO_VIDEO_COLOR -> StudioVideoColorSheet(
            config = videoConfig,
            logPreview = monitorState.logPreviewProfile,
            lutMode = monitorState.monitorLutMode,
            onUpdateConfig = onUpdateVideoConfig,
            onSelectLogPreview = { lp -> onUpdateMonitorState(monitorState.copy(logPreviewProfile = lp)) },
            onSelectLutMode = { lm -> onUpdateMonitorState(monitorState.copy(monitorLutMode = lm)) },
            onDismiss = onDismiss
        )

        ViewfinderSheetTarget.STUDIO_VIDEO_STAB -> StudioVideoStabilizationSheet(
            videoControl = telemetry.videoControl,
            onUpdateVideoControl = onUpdateVideoControl,
            onDismiss = onDismiss
        )

        ViewfinderSheetTarget.STUDIO_VIDEO_ANAMORPHIC -> StudioVideoAnamorphicSheet(
            desqueeze = monitorState.anamorphicDesqueeze,
            onSelectDesqueeze = { d -> onUpdateMonitorState(monitorState.copy(anamorphicDesqueeze = d)) },
            onDismiss = onDismiss
        )

        ViewfinderSheetTarget.PHOTO_SUBMODES,
        ViewfinderSheetTarget.VIDEO_SUBMODES,
        ViewfinderSheetTarget.STUDIO_SUBMODES -> ModeFamilySubModeSheet(
            target = sheetTarget,
            uiState = uiState,
            onSelectPhotoSubMode = onSelectPhotoSubMode,
            onSelectVideoSubMode = onSelectVideoSubMode,
            onSelectStudioSubMode = onSelectStudioSubMode,
            onDismiss = onDismiss
        )

        ViewfinderSheetTarget.NONE -> Unit
    }
}

@Composable
private fun QuickLookStripPanel(
    selectedLook: QuickLookPreset,
    lutStrength: Float,
    onSelectLook: (QuickLookPreset) -> Unit,
    onChangeStrength: (Float) -> Unit
) {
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
                        .clickable { onSelectLook(preset) }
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
                Text("Look ${(lutStrength * 100).toInt()}%", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = EmberfrostColors.TextSecondary)
                Spacer(modifier = Modifier.width(8.dp))
                Slider(
                    value = lutStrength,
                    onValueChange = onChangeStrength,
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
                text = "EmberFrost runs 100% offline with zero cloud uploads. Allow camera access to start shooting.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onRequestCameraPermission) {
                Text("Allow Camera")
            }
        }
    }
}
