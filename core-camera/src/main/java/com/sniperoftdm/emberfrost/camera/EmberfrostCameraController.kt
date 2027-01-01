package com.sniperoftdm.emberfrost.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ExifInterface
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import com.sniperoftdm.emberfrost.field.HorizonTiltCalculator
import com.sniperoftdm.emberfrost.field.HorizonTiltState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong

data class ZoomStopOption(
    val label: String,
    val zoomRatio: Float
)

data class CapturedBurstArtifact(
    val jpegBytes: ByteArray?,
    val dngBytes: ByteArray?,
    val rawMetadata: ExtractedRawFrameMetadata?,
    val mode: EmberfrostCaptureMode,
    val lensProfile: LensProfile,
    val frameCount: Int,
    val widthPx: Int,
    val heightPx: Int,
    val exposureTimesNs: List<Long>,
    val isos: List<Int>,
    val focusDistancesDiopters: List<Float>,
    val tiltDeg: Double,
    val utcEpochMs: Long = System.currentTimeMillis(),
    val collectedRawFrames: List<CollectedRawFrame> = emptyList(),
    val clippedPct: Double = 0.0,
    val omegaRmsRadPerSec: Double = 0.0
)

data class LiveTelemetryState(
    val availableLenses: List<LensProfile> = emptyList(),
    val activeLens: LensProfile? = null,
    val zoomStops: List<ZoomStopOption> = emptyList(),
    val capability: CameraCapabilityReport? = null,
    val syncMode: TimestampSyncMode = TimestampSyncMode.REALTIME_DIRECT,
    val captureMode: EmberfrostCaptureMode = EmberfrostCaptureMode.HDR_M1,
    val manualControl: ManualCameraControlState = ManualCameraControlState(),
    val bracketRecipe: BracketRecipe? = null,
    val histogram: LiveHistogramSnapshot? = null,
    val rawHistogram: LiveHistogramSnapshot? = null,
    val clippingStats: SensorClippingStats = SensorClippingStats(),
    val lastVendorKeyLog: List<MtkVendorHighFpsHelper.KeyWriteLogEntry> = emptyList(),
    val horizonTilt: HorizonTiltState = HorizonTiltState(0.0, false),
    val lastIso: Int = 100,
    val lastExposureNs: Long = 10_000_000L,
    val lastFocusDistanceDiopters: Float = 0.0f,
    val lastRollingShutterSkewNs: Long = 20_000_000L,
    val omegaRmsRadPerSec: Double = 0.0,
    val zslSharpness: Double = 0.0,
    val focusQuality: FocusQualityReading = FocusQualityReading(),
    val latestLumaSample64x48: ByteArray? = null,
    val infinityLock: InfinityLockConfig = InfinityLockConfig(),
    val burstProgressFraction: Float? = null,
    val mergedProgressChip: String? = null,
    val isRawCaptureActive: Boolean = false,
    val isVideoSessionActive: Boolean = false,
    val videoControl: VideoExposureControlState = VideoExposureControlState(),
    val lastSolvedVideoExposure: SolvedManualExposure? = null,
    val statusMessage: String = "Idle"
)

/**
 * P2 + Max-Quality Multi-Lens Camera2 Pipeline & End-to-End JPEG + RAW16 DNG Capture Controller.
 *
 * Surfaces:
 *   1. GLES Preview: SurfaceTexture -> GLES 3.2 shader -> SurfaceView
 *   2. Live Analyzer: 640x480 YUV_420_888 ImageReader (maxImages = 3, immediate close)
 *   3. Still JPEG Capture: Full-res ImageFormat.JPEG ImageReader (always enabled on back + front)
 *   4. Burst RAW16 Capture: RAW_SENSOR ImageReader (attached on FULL/LEVEL_3 with automatic 3-surface fallback)
 */
class EmberfrostCameraController(
    private val context: Context
) : SensorEventListener, VideoSurfaceHandoff {

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val calibrationStore = LensCalibrationStore(context)
    private val perLensFocusStore = PerLensFocusCalibrationStore(context)

    private var activeVideoBundle: VideoSurfaceBundle? = null
    private var activeVideoUseHighSpeed: Boolean = false
    private var activeVideoUseMtkVendorHfps: Boolean = false
    private var activeVideoAttachAnalyzer: Boolean = false
    private var solvedVideoIso: Int? = null
    private var solvedVideoExpNs: Long? = null
    private var lastClosedLoopUpdateMs: Long = 0L

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurfaceTextureRef: SurfaceTexture? = null
    private var previewSurface: Surface? = null
    private var analyzerReader: ImageReader? = null
    private var jpegCaptureReader: ImageReader? = null
    private var rawBurstReader: ImageReader? = null
    private var sessionIncludesRaw: Boolean = false

    private var activeLensProfile: LensProfile? = null
    private var activeCharacteristics: CameraCharacteristics? = null
    private var activeArraySize: Rect? = null

    private var closedSignal: CompletableDeferred<Unit>? = null
    private val sessionGeneration = AtomicLong(0L)
    private var imuBuffer: ImuSyncBuffer = ImuSyncBuffer(isRealtimeCameraClock = true)
    private var prevAnalyzerY: ByteArray? = null
    private val yuvSampleLock = Any()
    private var lastAnalyzerY: ByteArray? = null
    private var lastAnalyzerU: ByteArray? = null
    private var lastAnalyzerV: ByteArray? = null
    private var lastAnalyzerW: Int = 0
    private var lastAnalyzerH: Int = 0
    private var lastAnalyzerURowStride: Int = 0
    private var lastAnalyzerUPixelStride: Int = 1
    private var lastAnalyzerVRowStride: Int = 0
    private var lastAnalyzerVPixelStride: Int = 1
    private val rawBurstCollector = RawBurstCollector(maxBurstFrames = 16)
    private val focusQualityMeter = ContrastAfQualityMeter()

    fun setMeteringMode(mode: MeteringMode) {
        updateManualControl { it.copy(meteringMode = mode) }
    }

    fun setShutterAngle(angleDeg: Float?, fps: Float = 24f, mainsHz: MainsFrequencyHz = MainsFrequencyHz.HZ_50): ShutterAngleEvaluation? {
        if (angleDeg == null) {
            updateManualControl { it.copy(shutterAngleDeg = null) }
            return null
        }
        val cap = activeLensProfile?.capabilities
        val eval = ShutterAngleController.evaluate(
            angleDeg = angleDeg,
            fps = fps,
            mainsHz = mainsHz,
            omegaRmsRadSec = _telemetry.value.omegaRmsRadPerSec,
            minExposureNs = cap?.exposureTimeRangeNs?.first ?: 100_000L,
            maxExposureNs = cap?.maxLongExposureNs ?: 30_000_000_000L
        )
        updateManualControl {
            it.copy(
                shutterAngleDeg = eval.angleDeg,
                manualExposureNs = eval.exposureTimeNs,
                exposureMode = if (it.manualIso != null) ExposurePriorityMode.FULL_MANUAL else ExposurePriorityMode.SHUTTER_PRIORITY
            )
        }
        return eval
    }

    fun setDirectFocusDiopter(diopters: Float) {
        val maxD = activeLensProfile?.capabilities?.minimumFocusDistanceDiopters?.coerceAtLeast(0.1f) ?: 10f
        updateManualControl {
            it.copy(
                infinityLockEnabled = false,
                manualFocusDiopters = diopters.coerceIn(0f, maxD)
            )
        }
    }

    /** Samples a real 9x9 block from the latest 640x480 YUV preview at normalized tap (nx, ny) -> [r, g, b] in 0..1. */
    fun sampleWbPatchAt(normX: Float, normY: Float): FloatArray {
        synchronized(yuvSampleLock) {
            val y = lastAnalyzerY ?: return floatArrayOf(0.5f, 0.5f, 0.5f)
            val u = lastAnalyzerU ?: return floatArrayOf(0.5f, 0.5f, 0.5f)
            val v = lastAnalyzerV ?: return floatArrayOf(0.5f, 0.5f, 0.5f)
            return sampleYuv9x9BlockRgb(
                yBytes = y,
                uBytes = u,
                vBytes = v,
                width = lastAnalyzerW,
                height = lastAnalyzerH,
                uRowStride = lastAnalyzerURowStride,
                uPixelStride = lastAnalyzerUPixelStride,
                vRowStride = lastAnalyzerVRowStride,
                vPixelStride = lastAnalyzerVPixelStride,
                normX = normX,
                normY = normY
            )
        }
    }

    /** Samples a neutral white/gray RGB patch (0..1) and applies solved Planckian Kelvin + Tint. */
    fun applyWbEyedropperSample(r: Float, g: Float, b: Float): WhiteBalanceSolution {
        val sol = PlanckianWhiteBalanceSolver.sampleNeutralPatch(
            sampleR = r,
            sampleG = g,
            sampleB = b,
            colorCorrectionTransform3x3 = activeLensProfile?.capabilities?.colorCorrectionTransform3x3
        )
        updateManualControl {
            it.copy(manualKelvin = sol.kelvin, manualTint = sol.duvTint)
        }
        return sol
    }
    private var displayRotationDeg: Int = 0

    private val _telemetry = MutableStateFlow(LiveTelemetryState())
    val telemetry: StateFlow<LiveTelemetryState> = _telemetry.asStateFlow()

    var onPreviewSizeSelected: ((width: Int, height: Int, sensorOrientationDeg: Int) -> Unit)? = null
    var onRawBurstFrameCaptured: ((Image, ExtractedRawFrameMetadata?, TotalCaptureResult?) -> Unit)? = null
    var onBurstArtifactCaptured: ((CapturedBurstArtifact) -> Unit)? = null

    private data class PendingBurstAssembly(
        val mode: EmberfrostCaptureMode,
        val lens: LensProfile,
        val expectedFrames: Int,
        val expectRawDng: Boolean,
        val tiltDeg: Double,
        val exposureTimesNs: MutableList<Long> = mutableListOf(),
        val isos: MutableList<Int> = mutableListOf(),
        val focusDiopters: MutableList<Float> = mutableListOf(),
        var jpegBytes: ByteArray? = null,
        var dngBytes: ByteArray? = null,
        var rawMetadata: ExtractedRawFrameMetadata? = null,
        var pendingRawImage: Image? = null,
        var pendingRawTimestamp: Long = -1L,
        var matchingRawResult: TotalCaptureResult? = null,
        var completedFrames: Int = 0,
        var emitted: Boolean = false
    )

    private val assemblyLock = Any()
    private var activeBurst: PendingBurstAssembly? = null

    private val latestResults = object : LinkedHashMap<Long, TotalCaptureResult>(24, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, TotalCaptureResult>?): Boolean =
            size > 24
    }

    fun setDisplayRotation(rotationDegrees: Int) {
        displayRotationDeg = rotationDegrees
    }

    fun setCaptureMode(mode: EmberfrostCaptureMode) {
        _telemetry.value = _telemetry.value.copy(
            captureMode = mode,
            statusMessage = "${mode.title} (${mode.specId})"
        )
    }

    fun setZoomRatio(ratio: Float) {
        val cap = activeLensProfile?.capabilities ?: return
        val clamped = ratio.coerceIn(cap.minZoomRatio, cap.maxZoomRatio)
        updateManualControl { it.copy(zoomRatio = clamped) }
    }

    fun updateManualControl(transform: (ManualCameraControlState) -> ManualCameraControlState) {
        val next = transform(_telemetry.value.manualControl)
        _telemetry.value = _telemetry.value.copy(
            manualControl = next,
            infinityLock = InfinityLockConfig(
                enabled = next.infinityLockEnabled,
                calibratedInfinityDiopters = activeLensProfile?.calibratedInfinityDiopters ?: 0.0f
            )
        )
        if (activeVideoBundle != null) {
            applyVideoRepeatingRequest()
        } else {
            applyRepeatingPreviewRequest()
        }
    }

    fun updateVideoControl(transform: (VideoExposureControlState) -> VideoExposureControlState) {
        val next = transform(_telemetry.value.videoControl)
        _telemetry.value = _telemetry.value.copy(videoControl = next)
        if (activeVideoBundle != null) {
            applyVideoRepeatingRequest()
        }
    }

    fun setVideoStabilization(mode: VideoStabilizationMode) {
        updateVideoControl { it.copy(stabilizationMode = mode) }
    }

    fun setVideoAfMode(mode: VideoAfMode) {
        updateVideoControl { it.copy(afMode = mode) }
    }

    fun setSplitAeRegion(normX: Float, normY: Float, lockAe: Boolean = true) {
        val x = normX.coerceIn(0.05f, 0.95f)
        val y = normY.coerceIn(0.05f, 0.95f)
        val nextSplit = _telemetry.value.videoControl.splitAeAf.copy(
            aeNormX = x,
            aeNormY = y,
            aeLocked = lockAe
        )
        _telemetry.value = _telemetry.value.copy(
            manualControl = _telemetry.value.manualControl.copy(splitAeAf = nextSplit, aeLocked = lockAe),
            videoControl = _telemetry.value.videoControl.copy(splitAeAf = nextSplit)
        )
        if (activeVideoBundle != null) applyVideoRepeatingRequest() else applyRepeatingPreviewRequest()
    }

    fun clearSplitAeAf() {
        val empty = SplitAeAfState()
        _telemetry.value = _telemetry.value.copy(
            manualControl = _telemetry.value.manualControl.copy(splitAeAf = empty, aeLocked = false),
            videoControl = _telemetry.value.videoControl.copy(splitAeAf = empty)
        )
        if (activeVideoBundle != null) applyVideoRepeatingRequest() else applyRepeatingPreviewRequest()
    }

    fun savePerLensInfinityCalibration(diopters: Float) {
        val lens = activeLensProfile ?: return
        perLensFocusStore.saveInfinityDiopters(lens.cameraId, diopters)
        calibrationStore.saveInfinityDiopters(lens.cameraId, diopters)
        activeLensProfile = lens.copy(calibratedInfinityDiopters = diopters)
    }

    override fun attachVideoRecordSurfaces(
        bundle: VideoSurfaceBundle,
        onSessionActive: () -> Unit,
        onSessionError: (String) -> Unit
    ) {
        val device = cameraDevice
        val prevSurf = previewSurface
        val handler = cameraHandler
        if (device == null || prevSurf == null || handler == null) {
            onSessionError("Camera device or preview surface not ready for video session")
            return
        }
        val generation = sessionGeneration.incrementAndGet()
        val lensCap = activeLensProfile?.capabilities
        val hsMatchSize = if (bundle.requiresHighSpeedSession || bundle.targetFps >= 120) {
            VideoCamera2SessionHelper.resolveHighSpeedMatchingSize(
                requestedWidth = bundle.width,
                requestedHeight = bundle.height,
                requestedFps = bundle.targetFps,
                highSpeedCapabilities = lensCap?.highSpeedVideoCapabilities.orEmpty()
            )
        } else null

        val useHighSpeed = hsMatchSize != null
        val vendor4k60 = lensCap?.vendorHighFpsProbe?.vendor4k60Available == true
        val useMtkVendor = !useHighSpeed && bundle.targetFps >= 60 && MtkVendorHighFpsHelper.isEligible(
            enableVendorHfps = bundle.enableMtkVendorHfps,
            vendor4k60Available = vendor4k60,
            codecMimeType = bundle.codecMimeType
        )

        // High-speed sessions require preview & recording to use the exact same size from getHighSpeedVideoSizes()
        if (useHighSpeed && hsMatchSize != null) {
            previewSurfaceTextureRef?.setDefaultBufferSize(hsMatchSize.first, hsMatchSize.second)
        } else if (bundle.requiresHighSpeedSession && !useHighSpeed) {
            android.util.Log.w(
                "EmberfrostCamera2",
                "High-speed size ${bundle.width}x${bundle.height}@${bundle.targetFps} unavailable on lens ${activeLensProfile?.cameraId}; downgrading to normal session"
            )
        }

        val effectiveBundle = if (useHighSpeed) {
            bundle.copy(requiresHighSpeedSession = true, proxyRecordSurface = null)
        } else {
            bundle.copy(requiresHighSpeedSession = false)
        }

        activeVideoBundle = effectiveBundle
        activeVideoUseHighSpeed = useHighSpeed
        activeVideoUseMtkVendorHfps = useMtkVendor
        activeVideoAttachAnalyzer = !useHighSpeed && effectiveBundle.proxyRecordSurface == null && analyzerReader?.surface != null
        solvedVideoIso = null
        solvedVideoExpNs = null

        val executor = Executor { cmd -> handler.post(cmd) }
        val sessionCallback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (sessionGeneration.get() != generation) {
                    runCatching { session.close() }
                    return
                }
                captureSession = session
                val modeTag = when {
                    useHighSpeed -> "HS"
                    useMtkVendor -> "MTK-HFPS"
                    else -> if (effectiveBundle.enableHlg10DynamicRange) "HLG10" else "SDR"
                }
                _telemetry.value = _telemetry.value.copy(
                    isVideoSessionActive = true,
                    statusMessage = "REC ${effectiveBundle.targetFps}fps $modeTag"
                )
                applyVideoRepeatingRequest(generation)
                onSessionActive()
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                runCatching { session.close() }
                if (useHighSpeed || useMtkVendor || effectiveBundle.proxyRecordSurface != null || analyzerReader?.surface != null) {
                    // Fall back gracefully to a guaranteed 2-surface Preview + MainRecord regular session
                    // if HAL rejects high-speed, MTK vendor HFPS session params, or 3-surface combinations.
                    activeVideoUseHighSpeed = false
                    activeVideoUseMtkVendorHfps = false
                    activeVideoAttachAnalyzer = false
                    val minimalBundle = effectiveBundle.copy(
                        requiresHighSpeedSession = false,
                        proxyRecordSurface = null
                    )
                    activeVideoBundle = minimalBundle
                    val regularConfig = VideoCamera2SessionHelper.buildSessionConfiguration(
                        previewSurface = prevSurf,
                        bundle = minimalBundle,
                        executor = executor,
                        analyzerSurface = null,
                        callback = object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(fallbackSession: CameraCaptureSession) {
                                if (sessionGeneration.get() != generation) {
                                    runCatching { fallbackSession.close() }
                                    return
                                }
                                captureSession = fallbackSession
                                _telemetry.value = _telemetry.value.copy(
                                    isVideoSessionActive = true,
                                    statusMessage = "REC ${minimalBundle.targetFps}fps (2-stream fallback)"
                                )
                                applyVideoRepeatingRequest(generation)
                                onSessionActive()
                            }

                            override fun onConfigureFailed(fallbackSession: CameraCaptureSession) {
                                runCatching { fallbackSession.close() }
                                activeVideoBundle = null
                                _telemetry.value = _telemetry.value.copy(
                                    isVideoSessionActive = false,
                                    statusMessage = "Video session configure failed"
                                )
                                onSessionError("Camera2 rejected video surface configuration")
                            }
                        }
                    )
                    runCatching { device.createCaptureSession(regularConfig) }.onFailure {
                        activeVideoBundle = null
                        onSessionError("Failed to start fallback video session: ${it.message}")
                    }
                    return
                }
                activeVideoBundle = null
                _telemetry.value = _telemetry.value.copy(
                    isVideoSessionActive = false,
                    statusMessage = "Video session configure failed"
                )
                onSessionError("Camera2 rejected video surface configuration")
            }
        }

        // MediaTek HFPS requires `hfpsMode = int[]{1}` in SessionConfiguration.sessionParameters
        // (listed in CameraCharacteristics.availableSessionKeys) as well as repeating requests!
        val mtkSessionParams = if (useMtkVendor) {
            runCatching {
                device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                    MtkVendorHighFpsHelper.applyToRequestBuilder(this, effectiveBundle.targetFps)
                }.build()
            }.getOrNull()
        } else null

        val sessionConfig = VideoCamera2SessionHelper.buildSessionConfiguration(
            previewSurface = prevSurf,
            bundle = effectiveBundle,
            executor = executor,
            analyzerSurface = if (useHighSpeed || useMtkVendor) null else analyzerReader?.surface,
            callback = sessionCallback,
            sessionParametersRequest = mtkSessionParams
        )
        if (useMtkVendor) {
            activeVideoAttachAnalyzer = false
        }

        try {
            if (useHighSpeed) {
                @Suppress("DEPRECATION")
                runCatching { device.createCaptureSession(sessionConfig) }.recoverCatching {
                    device.createConstrainedHighSpeedCaptureSession(
                        listOf(prevSurf, effectiveBundle.mainRecordSurface),
                        sessionCallback,
                        handler
                    )
                }.getOrThrow()
            } else {
                device.createCaptureSession(sessionConfig)
            }
        } catch (e: Exception) {
            activeVideoBundle = null
            activeVideoUseHighSpeed = false
            activeVideoUseMtkVendorHfps = false
            onSessionError("Failed to start video session: ${e.message}")
        }
    }

    override fun detachVideoRecordSurfaces() {
        runCatching { captureSession?.stopRepeating() }
        val prevCap = activeLensProfile?.capabilities
        if (activeVideoUseHighSpeed && prevCap != null) {
            previewSurfaceTextureRef?.setDefaultBufferSize(prevCap.previewSize.width, prevCap.previewSize.height)
        }
        activeVideoBundle = null
        activeVideoUseHighSpeed = false
        activeVideoUseMtkVendorHfps = false
        activeVideoAttachAnalyzer = false
        solvedVideoIso = null
        solvedVideoExpNs = null
        _telemetry.value = _telemetry.value.copy(
            isVideoSessionActive = false,
            lastSolvedVideoExposure = null
        )
        val device = cameraDevice ?: return
        val handler = cameraHandler ?: return
        val generation = sessionGeneration.incrementAndGet()
        createCaptureSessionWithFallback(device, handler, generation, includeRaw = rawBurstReader != null)
    }

    private fun applyVideoRepeatingRequest(expectedGeneration: Long = sessionGeneration.get()) {
        if (sessionGeneration.get() != expectedGeneration) return
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val prevSurf = previewSurface ?: return
        val bundle = activeVideoBundle ?: return
        val lens = activeLensProfile ?: return
        val handler = cameraHandler ?: return

        val state = _telemetry.value
        val vc = state.videoControl
        val wantClosedLoop = vc.priorityMode != ExposurePriorityMode.AUTO
        val reqIso = if (wantClosedLoop) (solvedVideoIso ?: vc.lockedIso ?: state.lastIso) else null
        val reqExp = if (wantClosedLoop) (solvedVideoExpNs ?: vc.lockedExposureNs ?: state.lastExposureNs) else null

        val captureCb = object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(
                session: CameraCaptureSession,
                request: CaptureRequest,
                result: TotalCaptureResult
            ) {
                if (sessionGeneration.get() != expectedGeneration) return
                val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: _telemetry.value.lastIso
                val expNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: _telemetry.value.lastExposureNs
                val focus = result.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: _telemetry.value.lastFocusDistanceDiopters
                _telemetry.value = _telemetry.value.copy(
                    lastIso = iso,
                    lastExposureNs = expNs,
                    lastFocusDistanceDiopters = focus
                )
            }
        }

        try {
            val reqBuilder = VideoCamera2SessionHelper.buildVideoRepeatingRequestBuilder(
                device = device,
                previewSurface = prevSurf,
                bundle = bundle,
                availableFpsRanges = lens.capabilities.availableTargetFpsRanges,
                manualIso = reqIso,
                manualExposureNs = reqExp,
                lens = lens,
                manualControl = state.manualControl,
                videoControl = vc,
                activeArraySize = activeArraySize,
                analyzerSurface = if (activeVideoAttachAnalyzer) analyzerReader?.surface else null,
                useHighSpeedMode = activeVideoUseHighSpeed
            )

            if (activeVideoUseMtkVendorHfps) {
                val writeLog = MtkVendorHighFpsHelper.applyToRequestBuilder(reqBuilder, bundle.targetFps)
                _telemetry.value = _telemetry.value.copy(lastVendorKeyLog = writeLog)
                if (writeLog.any { !it.succeeded }) {
                    // Fallback to standard 30fps range cleanly if vendor key write fails
                    activeVideoUseMtkVendorHfps = false
                    reqBuilder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, android.util.Range(30, 30))
                    _telemetry.value = _telemetry.value.copy(
                        statusMessage = "Vendor high-FPS unsupported — using 4K30"
                    )
                }
            }

            val req = reqBuilder.build()
            if (activeVideoUseHighSpeed && session is CameraConstrainedHighSpeedCaptureSession) {
                val burstList = session.createHighSpeedRequestList(req)
                session.setRepeatingBurst(burstList, captureCb, handler)
            } else {
                session.setRepeatingRequest(req, captureCb, handler)
            }
        } catch (e: Exception) {
            _telemetry.value = _telemetry.value.copy(statusMessage = "Video repeating request error: ${e.message}")
        }
    }

    fun setInfinityLock(enabled: Boolean, calibratedDiopters: Float? = null) {
        val lens = activeLensProfile
        if (lens != null && calibratedDiopters != null) {
            calibrationStore.saveInfinityDiopters(lens.cameraId, calibratedDiopters)
            activeLensProfile = lens.copy(calibratedInfinityDiopters = calibratedDiopters)
        }
        updateManualControl { it.copy(infinityLockEnabled = enabled, manualFocusDiopters = null) }
    }

    fun setTapMetering(normX: Float, normY: Float) {
        updateManualControl {
            it.copy(
                infinityLockEnabled = false,
                manualFocusDiopters = null,
                meteringNormalizedX = normX.coerceIn(0.05f, 0.95f),
                meteringNormalizedY = normY.coerceIn(0.05f, 0.95f)
            )
        }
    }

    fun switchLens(cameraId: String) {
        val st = previewSurfaceTextureRef ?: return
        // Reset zoom ratio cleanly to 1.0x when switching physical/facing camera
        _telemetry.value = _telemetry.value.copy(
            manualControl = _telemetry.value.manualControl.copy(zoomRatio = 1.0f)
        )
        start(st, preferredCameraId = cameraId)
    }

    fun getImuBuffer(): ImuSyncBuffer = imuBuffer

    @SuppressLint("MissingPermission")
    fun start(previewSurfaceTexture: SurfaceTexture, preferredCameraId: String? = null) {
        stop()
        previewSurfaceTextureRef = previewSurfaceTexture
        val generation = sessionGeneration.incrementAndGet()

        val lenses = MultiLensRegistry.discoverLenses(cameraManager, calibrationStore)
        val chosen = preferredCameraId?.let { id -> lenses.firstOrNull { it.cameraId == id } }
            ?: lenses.firstOrNull { it.role == LensRole.MAIN }
            ?: lenses.firstOrNull()

        if (chosen == null) {
            _telemetry.value = _telemetry.value.copy(statusMessage = "No camera device available")
            return
        }

        activeLensProfile = chosen
        activeCharacteristics = runCatching { cameraManager.getCameraCharacteristics(chosen.cameraId) }.getOrNull()
        activeArraySize = activeCharacteristics?.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)

        val cap = chosen.capabilities
        val zoomStops = buildZoomStops(chosen)
        imuBuffer = ImuSyncBuffer(isRealtimeCameraClock = cap.isRealtimeTimestamp)
        _telemetry.value = _telemetry.value.copy(
            availableLenses = lenses,
            activeLens = chosen,
            zoomStops = zoomStops,
            capability = cap,
            syncMode = imuBuffer.syncMode,
            infinityLock = InfinityLockConfig(
                enabled = _telemetry.value.manualControl.infinityLockEnabled,
                calibratedInfinityDiopters = chosen.calibratedInfinityDiopters
            ),
            isRawCaptureActive = false,
            statusMessage = "Opening ${chosen.zoomLabel} lens (ID ${chosen.cameraId})"
        )

        onPreviewSizeSelected?.invoke(cap.previewSize.width, cap.previewSize.height, cap.sensorOrientationDeg)

        val thread = HandlerThread("EmberfrostCamera2").also { it.start() }
        val handler = Handler(thread.looper)
        cameraThread = thread
        cameraHandler = handler

        registerImuSensors(handler)

        previewSurfaceTexture.setDefaultBufferSize(cap.previewSize.width, cap.previewSize.height)
        previewSurface = Surface(previewSurfaceTexture)

        analyzerReader = ImageReader.newInstance(
            cap.analyzerSize.width,
            cap.analyzerSize.height,
            ImageFormat.YUV_420_888,
            3
        ).apply {
            setOnImageAvailableListener({ reader ->
                val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    processAnalyzerImage(img, cap)
                } finally {
                    img.close()
                }
            }, handler)
        }

        // Full-res JPEG still capture reader (ALWAYS available on back & front cameras!)
        jpegCaptureReader = ImageReader.newInstance(
            cap.jpegSize.width,
            cap.jpegSize.height,
            ImageFormat.JPEG,
            4
        ).apply {
            setOnImageAvailableListener({ reader ->
                val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val buf = img.planes[0].buffer
                    val bytes = ByteArray(buf.remaining())
                    buf.get(bytes)
                    handleCapturedJpegBytes(bytes)
                } finally {
                    img.close()
                }
            }, handler)
        }

        if (cap.supportsThreeSurfaceRawSession && cap.rawSize != null) {
            rawBurstReader = ImageReader.newInstance(
                cap.rawSize.width,
                cap.rawSize.height,
                ImageFormat.RAW_SENSOR,
                6
            ).apply {
                setOnImageAvailableListener({ reader ->
                    val img = reader.acquireNextImage() ?: return@setOnImageAvailableListener
                    handleCapturedRawImage(img)
                }, handler)
            }
        }

        closedSignal = CompletableDeferred()
        try {
            cameraManager.openCamera(cap.cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (sessionGeneration.get() != generation) {
                        runCatching { camera.close() }
                        return
                    }
                    cameraDevice = camera
                    val tryRaw = rawBurstReader != null
                    createCaptureSessionWithFallback(camera, handler, generation, includeRaw = tryRaw)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    runCatching { camera.close() }
                    if (cameraDevice === camera) cameraDevice = null
                    _telemetry.value = _telemetry.value.copy(statusMessage = "Camera disconnected")
                }

                override fun onClosed(camera: CameraDevice) {
                    if (cameraDevice === camera) cameraDevice = null
                    closedSignal?.complete(Unit)
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    runCatching { camera.close() }
                    if (cameraDevice === camera) cameraDevice = null
                    closedSignal?.complete(Unit)
                    _telemetry.value = _telemetry.value.copy(statusMessage = "Camera error $error")
                }
            }, handler)
        } catch (e: CameraAccessException) {
            handleCameraStartFailure("Camera access error: ${e.reason}")
        } catch (e: SecurityException) {
            handleCameraStartFailure("Camera permission denied")
        } catch (e: IllegalArgumentException) {
            handleCameraStartFailure("Invalid camera configuration: ${e.message}")
        }
    }

    private fun buildZoomStops(lens: LensProfile): List<ZoomStopOption> {
        if (lens.lensFacing == CameraCharacteristics.LENS_FACING_FRONT) return emptyList()
        val cap = lens.capabilities
        val stops = mutableListOf<ZoomStopOption>()
        if (cap.minZoomRatio <= 0.72f) {
            val label = "%.1f×".format(cap.minZoomRatio).replace(".0×", "×")
            stops.add(ZoomStopOption(label, cap.minZoomRatio))
        }
        stops.add(ZoomStopOption("1×", 1.0f))
        if (cap.maxZoomRatio >= 2.0f) {
            stops.add(ZoomStopOption("2×", 2.0f))
        }
        if (cap.maxZoomRatio >= 5.0f) {
            stops.add(ZoomStopOption("3×", 3.0f))
        }
        return stops
    }

    private fun handleCameraStartFailure(message: String) {
        closedSignal?.complete(Unit)
        stop()
        _telemetry.value = _telemetry.value.copy(statusMessage = message)
    }

    private fun createCaptureSessionWithFallback(
        camera: CameraDevice,
        handler: Handler,
        generation: Long,
        includeRaw: Boolean
    ) {
        if (sessionGeneration.get() != generation) {
            runCatching { camera.close() }
            return
        }
        val surfaces = mutableListOf<Surface>()
        previewSurface?.let { surfaces.add(it) }
        analyzerReader?.surface?.let { surfaces.add(it) }
        jpegCaptureReader?.surface?.let { surfaces.add(it) }
        if (includeRaw) {
            rawBurstReader?.surface?.let { surfaces.add(it) }
        }
        if (surfaces.isEmpty()) {
            _telemetry.value = _telemetry.value.copy(statusMessage = "No valid output surfaces")
            return
        }

        val outputConfigs = surfaces.map { OutputConfiguration(it) }
        val executor = Executor { cmd -> handler.post(cmd) }
        val sessionConfig = SessionConfiguration(
            SessionConfiguration.SESSION_REGULAR,
            outputConfigs,
            executor,
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (sessionGeneration.get() != generation) {
                        runCatching { session.close() }
                        return
                    }
                    captureSession = session
                    sessionIncludesRaw = includeRaw && rawBurstReader != null
                    val lensLabel = activeLensProfile?.zoomLabel ?: "1×"
                    val fmtTag = if (sessionIncludesRaw) "RAW16+JPEG" else "JPEG"
                    _telemetry.value = _telemetry.value.copy(
                        isRawCaptureActive = sessionIncludesRaw,
                        statusMessage = "$lensLabel Live · $fmtTag Ready"
                    )
                    applyRepeatingPreviewRequest(generation)
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    runCatching { session.close() }
                    if (includeRaw) {
                        // Graceful automatic fallback to 3-surface Preview + Analyzer + Full-Res JPEG
                        createCaptureSessionWithFallback(camera, handler, generation, includeRaw = false)
                    } else {
                        _telemetry.value = _telemetry.value.copy(statusMessage = "Session configure failed")
                    }
                }
            }
        )
        try {
            camera.createCaptureSession(sessionConfig)
        } catch (e: CameraAccessException) {
            _telemetry.value = _telemetry.value.copy(statusMessage = "Session creation failed: ${e.reason}")
        } catch (e: IllegalStateException) {
            _telemetry.value = _telemetry.value.copy(statusMessage = "Camera closed during session setup")
        } catch (e: IllegalArgumentException) {
            if (includeRaw) {
                createCaptureSessionWithFallback(camera, handler, generation, includeRaw = false)
            } else {
                _telemetry.value = _telemetry.value.copy(statusMessage = "Unsupported surface configuration")
            }
        }
    }

    private fun applyRepeatingPreviewRequest(expectedGeneration: Long = sessionGeneration.get()) {
        if (sessionGeneration.get() != expectedGeneration) return
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val prevSurf = previewSurface ?: return
        val lens = activeLensProfile ?: return
        val handler = cameraHandler ?: return

        val targets = buildList {
            add(prevSurf)
            analyzerReader?.surface?.let { add(it) }
        }

        try {
            val req = MaxQualityCaptureRequestFactory.buildPreviewRequest(
                device = device,
                lens = lens,
                control = _telemetry.value.manualControl,
                activeArraySize = activeArraySize,
                targets = targets,
                autoBaseExposureNs = _telemetry.value.lastExposureNs,
                autoBaseIso = _telemetry.value.lastIso
            )

            session.setRepeatingRequest(
                req,
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult
                    ) {
                        if (sessionGeneration.get() != expectedGeneration) return
                        val ts = result.get(CaptureResult.SENSOR_TIMESTAMP)
                        if (ts != null) {
                            imuBuffer.observeCameraClockPair(ts, SystemClock.elapsedRealtimeNanos())
                            synchronized(latestResults) { latestResults[ts] = result }
                        }
                        val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: _telemetry.value.lastIso
                        val expNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: _telemetry.value.lastExposureNs
                        val focus = result.get(CaptureResult.LENS_FOCUS_DISTANCE)
                            ?: _telemetry.value.lastFocusDistanceDiopters
                        val skew = result.get(CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW)
                            ?: _telemetry.value.lastRollingShutterSkewNs
                        _telemetry.value = _telemetry.value.copy(
                            syncMode = imuBuffer.syncMode,
                            lastIso = iso,
                            lastExposureNs = expNs,
                            lastFocusDistanceDiopters = focus,
                            lastRollingShutterSkewNs = skew
                        )
                    }
                },
                handler
            )
        } catch (e: CameraAccessException) {
            _telemetry.value = _telemetry.value.copy(statusMessage = "Preview request failed: ${e.reason}")
        } catch (e: IllegalStateException) {
            _telemetry.value = _telemetry.value.copy(statusMessage = "Capture session closed")
        } catch (e: IllegalArgumentException) {
            _telemetry.value = _telemetry.value.copy(statusMessage = "Invalid preview request target")
        }
    }

    private fun computeJpegOrientationDeg(lens: LensProfile): Int {
        val sensorOrientation = lens.capabilities.sensorOrientationDeg
        return if (lens.lensFacing == CameraCharacteristics.LENS_FACING_FRONT) {
            (sensorOrientation + displayRotationDeg) % 360
        } else {
            (sensorOrientation - displayRotationDeg + 360) % 360
        }
    }

    private fun exifOrientationFromDegrees(deg: Int): Int = when (((deg % 360) + 360) % 360) {
        90 -> ExifInterface.ORIENTATION_ROTATE_90
        180 -> ExifInterface.ORIENTATION_ROTATE_180
        270 -> ExifInterface.ORIENTATION_ROTATE_270
        else -> ExifInterface.ORIENTATION_NORMAL
    }

    /**
     * Triggers an end-to-end JPEG + optional RAW16 DNG capture across ALL 6 modes and ALL lenses
     * (Back 0.6x/1x/2x + Front Selfie), delivering a complete CapturedBurstArtifact to persist
     * into ScenePacketStore & Android MediaStore (DCIM/EmberFrost).
     */
    fun triggerBracketedRawBurst(): BurstCapturePlan? {
        val device = cameraDevice ?: return null
        val session = captureSession ?: return null
        val jpegSurf = jpegCaptureReader?.surface ?: return null
        val rawSurf = if (sessionIncludesRaw) rawBurstReader?.surface else null
        val lens = activeLensProfile ?: return null
        val handler = cameraHandler ?: return null

        val state = _telemetry.value
        val plan = CaptureModeOrchestrator.planBurst(
            mode = state.captureMode,
            baseExposureNs = state.manualControl.manualExposureNs ?: state.lastExposureNs,
            baseIso = state.manualControl.manualIso ?: state.lastIso,
            minExposureNs = lens.exposureTimeRangeNs.lower,
            maxExposureNs = lens.exposureTimeRangeNs.upper,
            minIso = lens.isoRange.lower,
            maxIso = lens.isoRange.upper,
            bracketRecipe = state.bracketRecipe,
            supportsManualFocus = lens.supportsManualFocus,
            minFocusDistanceDiopters = lens.capabilities.minimumFocusDistanceDiopters
        )

        val jpegOrient = computeJpegOrientationDeg(lens)

        // Release any stale pending RAW image from an interrupted previous burst
        synchronized(assemblyLock) {
            runCatching { activeBurst?.pendingRawImage?.close() }
            if (rawSurf != null && lens.capabilities.rawSize != null) {
                rawBurstCollector.beginBurst(
                    width = lens.capabilities.rawSize.width,
                    height = lens.capabilities.rawSize.height,
                    expectedFrames = plan.directives.size.coerceAtLeast(1)
                )
            } else {
                rawBurstCollector.resetForNextBurst()
            }
            activeBurst = PendingBurstAssembly(
                mode = plan.mode,
                lens = lens,
                expectedFrames = plan.directives.size.coerceAtLeast(1),
                expectRawDng = rawSurf != null,
                tiltDeg = state.horizonTilt.rollDeg
            )
        }

        try {
            val requests = plan.directives.mapIndexed { idx, d ->
                val isRefFrame = (idx == plan.referenceIndex)
                // Always target JPEG on reference frame for guaranteed crisp full-res output;
                // target RAW16 on all frames (or reference frame) when RAW session is active
                val frameJpegSurf = if (isRefFrame) jpegSurf else null
                val frameRawSurf = rawSurf
                // If neither would be set (non-RAW lens on non-ref frame), capture JPEG on ref only
                val finalJpegSurf = frameJpegSurf ?: if (frameRawSurf == null && idx == 0) jpegSurf else null
                MaxQualityCaptureRequestFactory.buildRawBurstFrameRequest(
                    device = device,
                    lens = lens,
                    control = state.manualControl,
                    rawSurface = frameRawSurf,
                    jpegSurface = finalJpegSurf,
                    jpegOrientationDeg = jpegOrient,
                    overrideExposureNs = if (rawSurf != null) d.exposureNs else null,
                    overrideIso = if (rawSurf != null) d.iso else null,
                    overrideFocusDiopters = d.focusDistanceDiopters,
                    lockAeAwb = d.lockAeAwb,
                    autoBaseExposureNs = state.lastExposureNs,
                    autoBaseIso = state.lastIso
                )
            }.filter { true }

            // On non-RAW lenses (e.g., Front camera), issue a clean single high-quality reference shot
            val executableRequests = if (rawSurf == null) {
                listOf(requests[plan.referenceIndex.coerceIn(requests.indices)])
            } else {
                requests
            }

            synchronized(assemblyLock) {
                activeBurst = activeBurst?.copy(expectedFrames = executableRequests.size)
            }

            val total = executableRequests.size.coerceAtLeast(1)
            _telemetry.value = state.copy(
                burstProgressFraction = 0.08f,
                statusMessage = "Capturing ${plan.mode.shortLabel} ($total ${if (total == 1) "frame" else "frames"})..."
            )

            session.captureBurst(
                executableRequests,
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult
                    ) {
                        val ts = result.get(CaptureResult.SENSOR_TIMESTAMP)
                        if (ts != null) {
                            synchronized(latestResults) { latestResults[ts] = result }
                        }
                        handleBurstCaptureResult(result)
                    }
                },
                handler
            )

            // Safety timeout: if RAW DNG lags beyond 1.5s, emit JPEG artifact cleanly so shutter never hangs
            handler.postDelayed({ finalizePendingBurstIfReady(forceEmit = true) }, 1600L)
            return plan
        } catch (e: CameraAccessException) {
            _telemetry.value = _telemetry.value.copy(burstProgressFraction = null, statusMessage = "Capture failed: ${e.reason}")
        } catch (e: IllegalStateException) {
            _telemetry.value = _telemetry.value.copy(burstProgressFraction = null, statusMessage = "Camera session closed")
        }
        return null
    }

    private fun handleCapturedJpegBytes(bytes: ByteArray) {
        synchronized(assemblyLock) {
            val burst = activeBurst ?: return
            burst.jpegBytes = bytes
        }
        finalizePendingBurstIfReady(forceEmit = false)
    }

    private fun handleCapturedRawImage(img: Image) {
        val ts = img.timestamp
        var keepImageOpen = false
        var collectedCountNow = 0
        var expectedNow = 1
        synchronized(assemblyLock) {
            val burst = activeBurst
            val result = synchronized(latestResults) { latestResults[ts] }
            val chars = activeCharacteristics

            if (result != null && chars != null) {
                val extracted = MaxQualityCaptureRequestFactory.extractRawMetadata(result, chars)
                onRawBurstFrameCaptured?.invoke(img, extracted, result)
                val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: _telemetry.value.lastIso
                val expNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: _telemetry.value.lastExposureNs
                val focus = result.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: 0f
                val imuTs = imuBuffer.cameraToImuTimestampNs(ts)
                val shakeRad = if (imuTs != null) imuBuffer.integrateShakeAngleRad(imuTs - expNs, imuTs) else 0.0

                // Collect EVERY RAW frame into reused pool buffers (frames 2..N are NEVER discarded!)
                rawBurstCollector.collectFromImage(img, iso, expNs, focus, extracted, shakeRad)
                collectedCountNow = rawBurstCollector.collectedCount()
                expectedNow = burst?.expectedFrames ?: 1

                if (burst != null && burst.dngBytes == null) {
                    burst.rawMetadata = extracted
                    burst.dngBytes = encodeDngSafely(chars, result, img, burst.lens)
                    // Update RAW histogram & RAW clipping telemetry from reference RAW frame
                    rawBurstCollector.snapshotCollectedFrames().firstOrNull()?.let { refRaw ->
                        val (rawHist, rawClip) = LiveHistogramSnapshot.fromRaw16(
                            rawPixels = refRaw.rawCfa,
                            width = refRaw.width,
                            height = refRaw.height,
                            whiteLevel = extracted.whiteLevel.toInt().coerceAtLeast(255),
                            blackLevel = extracted.dynamicBlackLevel4.average().toInt().coerceAtLeast(0),
                            stride = 8
                        )
                        _telemetry.value = _telemetry.value.copy(rawHistogram = rawHist, clippingStats = rawClip)
                    }
                }
            } else if (burst != null) {
                // Image arrived slightly before TotalCaptureResult: copy into pool immediately so ImageReader never stalls
                val iso = _telemetry.value.lastIso
                val expNs = _telemetry.value.lastExposureNs
                val focus = _telemetry.value.lastFocusDistanceDiopters
                rawBurstCollector.collectFromImage(img, iso, expNs, focus, null, 0.0)
                collectedCountNow = rawBurstCollector.collectedCount()
                expectedNow = burst.expectedFrames
                if (burst.dngBytes == null && burst.pendingRawImage == null) {
                    burst.pendingRawImage = img
                    burst.pendingRawTimestamp = ts
                    keepImageOpen = true
                }
            }
        }
        if (!keepImageOpen) {
            runCatching { img.close() }
        }
        if (collectedCountNow > 0 && expectedNow > 1) {
            _telemetry.value = _telemetry.value.copy(
                mergedProgressChip = "MERGED $collectedCountNow/$expectedNow"
            )
        }
        finalizePendingBurstIfReady(forceEmit = false)
    }

    private fun handleBurstCaptureResult(result: TotalCaptureResult) {
        val ts = result.get(CaptureResult.SENSOR_TIMESTAMP) ?: -1L
        val exp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: _telemetry.value.lastExposureNs
        val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: _telemetry.value.lastIso
        val focus = result.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: 0f

        var completedNow = 0
        var totalExpected = 1
        var modeLabel = "HDR"

        synchronized(assemblyLock) {
            val burst = activeBurst ?: return
            burst.completedFrames++
            burst.exposureTimesNs.add(exp)
            burst.isos.add(iso)
            burst.focusDiopters.add(focus)
            completedNow = burst.completedFrames
            totalExpected = burst.expectedFrames
            modeLabel = burst.mode.shortLabel

            val chars = activeCharacteristics
            val heldImg = burst.pendingRawImage
            if (heldImg != null && chars != null && (burst.pendingRawTimestamp == ts || burst.dngBytes == null)) {
                val extracted = MaxQualityCaptureRequestFactory.extractRawMetadata(result, chars)
                onRawBurstFrameCaptured?.invoke(heldImg, extracted, result)
                burst.rawMetadata = extracted
                burst.dngBytes = encodeDngSafely(chars, result, heldImg, burst.lens)
                runCatching { heldImg.close() }
                burst.pendingRawImage = null
            }
        }

        val frac = (completedNow.toFloat() / totalExpected.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        _telemetry.value = _telemetry.value.copy(
            burstProgressFraction = if (completedNow >= totalExpected) null else frac,
            statusMessage = if (completedNow >= totalExpected) {
                "Saving $modeLabel photo..."
            } else {
                "Capturing $modeLabel ($completedNow/$totalExpected)..."
            }
        )
        finalizePendingBurstIfReady(forceEmit = false)
    }

    private fun finalizePendingBurstIfReady(forceEmit: Boolean) {
        val artifactToEmit: CapturedBurstArtifact? = synchronized(assemblyLock) {
            val burst = activeBurst ?: return
            if (burst.emitted) return

            val haveJpeg = burst.jpegBytes != null
            val haveDngOrNotNeeded = !burst.expectRawDng || burst.dngBytes != null
            val doneFrames = burst.completedFrames >= burst.expectedFrames

            val ready = (haveJpeg && haveDngOrNotNeeded && doneFrames) || (forceEmit && (haveJpeg || burst.dngBytes != null))
            if (!ready) return

            burst.emitted = true
            runCatching { burst.pendingRawImage?.close() }
            burst.pendingRawImage = null

            val cap = burst.lens.capabilities
            val rawFrames = rawBurstCollector.snapshotCollectedFrames()
            val tState = _telemetry.value
            CapturedBurstArtifact(
                jpegBytes = burst.jpegBytes,
                dngBytes = burst.dngBytes,
                rawMetadata = burst.rawMetadata,
                mode = burst.mode,
                lensProfile = burst.lens,
                frameCount = maxOf(burst.completedFrames, rawFrames.size).coerceAtLeast(1),
                widthPx = cap.jpegSize.width,
                heightPx = cap.jpegSize.height,
                exposureTimesNs = burst.exposureTimesNs.ifEmpty { listOf(tState.lastExposureNs) },
                isos = burst.isos.ifEmpty { listOf(tState.lastIso) },
                focusDistancesDiopters = burst.focusDiopters.ifEmpty { listOf(0f) },
                tiltDeg = burst.tiltDeg,
                collectedRawFrames = rawFrames,
                clippedPct = maxOf(tState.clippingStats.redClipPct, tState.clippingStats.greenClipPct, tState.clippingStats.blueClipPct),
                omegaRmsRadPerSec = tState.omegaRmsRadPerSec
            )
        }

        if (artifactToEmit != null) {
            _telemetry.value = _telemetry.value.copy(
                burstProgressFraction = null,
                statusMessage = "${artifactToEmit.lensProfile.zoomLabel} Live · ${if (sessionIncludesRaw) "RAW16+JPG" else "JPEG"} Ready"
            )
            onBurstArtifactCaptured?.invoke(artifactToEmit)
        }
    }

    private fun encodeDngSafely(
        chars: CameraCharacteristics,
        result: TotalCaptureResult,
        rawImage: Image,
        lens: LensProfile
    ): ByteArray? = runCatching {
        val out = ByteArrayOutputStream(8 * 1024 * 1024)
        DngCreator(chars, result).use { creator ->
            creator.setOrientation(exifOrientationFromDegrees(computeJpegOrientationDeg(lens)))
            creator.setDescription("EmberFrost Offline Computational RAW16")
            creator.writeImage(out, rawImage)
        }
        out.toByteArray()
    }.getOrNull()

    private fun processAnalyzerImage(image: Image, cap: CameraCapabilityReport) {
        val plane = image.planes[0]
        val w = image.width
        val h = image.height
        val yBytes = extractTightYPlane(plane, w, h)

        val clipStats = if (image.planes.size >= 3) {
            val uPlane = image.planes[1]
            val vPlane = image.planes[2]
            val uBytes = extractPlaneRawBytes(uPlane)
            val vBytes = extractPlaneRawBytes(vPlane)
            synchronized(yuvSampleLock) {
                lastAnalyzerY = yBytes
                lastAnalyzerU = uBytes
                lastAnalyzerV = vBytes
                lastAnalyzerW = w
                lastAnalyzerH = h
                lastAnalyzerURowStride = uPlane.rowStride
                lastAnalyzerUPixelStride = uPlane.pixelStride
                lastAnalyzerVRowStride = vPlane.rowStride
                lastAnalyzerVPixelStride = vPlane.pixelStride
            }
            SensorClippingStats.fromYuv420Planes(
                yBytes = yBytes,
                uBytes = uBytes,
                vBytes = vBytes,
                width = w,
                height = h,
                uRowStride = uPlane.rowStride,
                uPixelStride = uPlane.pixelStride,
                vRowStride = vPlane.rowStride,
                vPixelStride = vPlane.pixelStride,
                rgbThreshold = 250,
                step = 2
            )
        } else {
            SensorClippingStats()
        }

        val hist = PreShutterBracketPlanner.computeHistogramStats(yBytes)
        val liveHist = LiveHistogramSnapshot.fromYPlane(yBytes, stride = 2)
        val motion = PreShutterBracketPlanner.computeSubjectMotion(yBytes, prevAnalyzerY, w, h)
        val sharp = ZslRingBuffer.computeLaplacianVariance(yBytes, w, h, stride = 4)
        val mc = _telemetry.value.manualControl
        val focusQ = focusQualityMeter.analyzeLumaRoi(
            luma = yBytes,
            width = w,
            height = h,
            roiCenterNormX = mc.meteringNormalizedX ?: 0.5f,
            roiCenterNormY = mc.meteringNormalizedY ?: 0.5f
        )
        // Downsample 64x48 luma thumbnail for real-time HUD Waveform without retaining 300 KB per frame
        val thumb64x48 = ByteArray(64 * 48)
        for (ty in 0 until 48) {
            val sy = ((ty * h) / 48).coerceIn(0, h - 1) * w
            val dy = ty * 64
            for (tx in 0 until 64) {
                val sx = ((tx * w) / 64).coerceIn(0, w - 1)
                thumb64x48[dy + tx] = yBytes[sy + sx]
            }
        }
        prevAnalyzerY = yBytes

        val omegaRms = imuBuffer.recentOmegaRms()
        val fx = cap.intrinsicCalibration?.getOrNull(0)?.toDouble()
            ?: ((cap.focalLengthMm / cap.sensorPhysicalWidthMm) * (cap.rawSize?.width ?: cap.previewSize.width)).toDouble()
        val baseShutterSec = _telemetry.value.lastExposureNs * 1e-9

        val recipe = PreShutterBracketPlanner.plan(
            histogram = hist,
            baseShutterSec = baseShutterSec,
            fxPx = fx,
            omegaRmsRadPerSec = omegaRms,
            motionScore = motion
        )

        _telemetry.value = _telemetry.value.copy(
            bracketRecipe = recipe,
            histogram = liveHist,
            clippingStats = clipStats,
            omegaRmsRadPerSec = omegaRms,
            zslSharpness = sharp,
            focusQuality = focusQ,
            latestLumaSample64x48 = thumb64x48
        )

        // Closed-loop Shutter-Priority / ISO-Priority solver during active video session
        val vBundle = activeVideoBundle
        val vc = _telemetry.value.videoControl
        val lens = activeLensProfile
        if (vBundle != null && lens != null &&
            (vc.priorityMode == ExposurePriorityMode.SHUTTER_PRIORITY || vc.priorityMode == ExposurePriorityMode.ISO_PRIORITY)
        ) {
            val nowMs = SystemClock.elapsedRealtime()
            if (nowMs - lastClosedLoopUpdateMs >= 120L) {
                val solved = ClosedLoopExposurePrioritySolver.solveStep(
                    state = vc,
                    measuredMeanLuma01 = (liveHist.meanLuma / 255.0).toFloat(),
                    currentIso = solvedVideoIso ?: _telemetry.value.lastIso,
                    currentExposureNs = solvedVideoExpNs ?: _telemetry.value.lastExposureNs,
                    targetFps = vBundle.targetFps,
                    hardwareIsoMin = lens.isoRange.lower,
                    hardwareIsoMax = lens.isoRange.upper,
                    hardwareExpMinNs = lens.exposureTimeRangeNs.lower,
                    hardwareExpMaxNs = lens.exposureTimeRangeNs.upper
                )
                val prevIso = solvedVideoIso ?: _telemetry.value.lastIso
                val prevExp = solvedVideoExpNs ?: _telemetry.value.lastExposureNs
                val isoChanged = kotlin.math.abs(solved.iso - prevIso) >= (prevIso * 0.03f).toInt().coerceAtLeast(5)
                val expChanged = kotlin.math.abs(solved.exposureTimeNs - prevExp) >= (prevExp * 0.03).toLong().coerceAtLeast(100_000L)
                if (isoChanged || expChanged) {
                    solvedVideoIso = solved.iso
                    solvedVideoExpNs = solved.exposureTimeNs
                    lastClosedLoopUpdateMs = nowMs
                    _telemetry.value = _telemetry.value.copy(lastSolvedVideoExposure = solved)
                    applyVideoRepeatingRequest()
                }
            }
        }
    }

    private fun extractPlaneRawBytes(plane: Image.Plane): ByteArray {
        val buf = plane.buffer
        val dup = buf.duplicate()
        val out = ByteArray(dup.remaining())
        dup.get(out)
        return out
    }

    private fun extractTightYPlane(plane: Image.Plane, width: Int, height: Int): ByteArray {
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val out = ByteArray(width * height)
        if (rowStride == width) {
            buf.get(out, 0, out.size)
        } else {
            val rowBuf = ByteArray(rowStride)
            for (y in 0 until height) {
                val remaining = buf.remaining()
                val toRead = minOf(rowStride, remaining)
                buf.get(rowBuf, 0, toRead)
                System.arraycopy(rowBuf, 0, out, y * width, minOf(width, toRead))
            }
        }
        return out
    }

    private fun registerImuSensors(handler: Handler) {
        val gyro = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE_UNCALIBRATED)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val gravity = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        gyro?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST, handler) }
        gravity?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI, handler) }
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE_UNCALIBRATED, Sensor.TYPE_GYROSCOPE -> {
                imuBuffer.pushGyro(
                    timestampNs = event.timestamp,
                    wx = event.values[0].toDouble(),
                    wy = event.values[1].toDouble(),
                    wz = event.values[2].toDouble()
                )
            }
            Sensor.TYPE_GRAVITY -> {
                val tilt = HorizonTiltCalculator.compute(
                    gx = event.values[0],
                    gy = event.values[1],
                    gz = event.values[2],
                    displayRotationDegrees = displayRotationDeg
                )
                _telemetry.value = _telemetry.value.copy(horizonTilt = tilt)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    fun stop() {
        sessionGeneration.incrementAndGet()
        activeVideoBundle = null
        solvedVideoIso = null
        solvedVideoExpNs = null
        sensorManager.unregisterListener(this)
        synchronized(assemblyLock) {
            runCatching { activeBurst?.pendingRawImage?.close() }
            activeBurst = null
        }
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { analyzerReader?.close() }
        analyzerReader = null
        runCatching { jpegCaptureReader?.close() }
        jpegCaptureReader = null
        runCatching { rawBurstReader?.close() }
        rawBurstReader = null
        runCatching { previewSurface?.release() }
        previewSurface = null
        sessionIncludesRaw = false
        cameraThread?.quitSafely()
        cameraThread = null
        cameraHandler = null
        prevAnalyzerY = null
    }

    suspend fun awaitCameraClosed() {
        stop()
        closedSignal?.await()
    }

    companion object {
        /**
         * Pure JVM-testable 9x9 YUV_420_888 block averager for White Balance eyedropper sampling.
         * Returns normalized [R, G, B] in [0.0..1.0].
         */
        fun sampleYuv9x9BlockRgb(
            yBytes: ByteArray,
            uBytes: ByteArray,
            vBytes: ByteArray,
            width: Int,
            height: Int,
            uRowStride: Int,
            uPixelStride: Int,
            vRowStride: Int,
            vPixelStride: Int,
            normX: Float,
            normY: Float
        ): FloatArray {
            if (width <= 0 || height <= 0 || yBytes.size < width * height) {
                return floatArrayOf(0.5f, 0.5f, 0.5f)
            }
            val cx = (normX.coerceIn(0f, 1f) * (width - 1)).toInt()
            val cy = (normY.coerceIn(0f, 1f) * (height - 1)).toInt()
            var sumR = 0.0
            var sumG = 0.0
            var sumB = 0.0
            var count = 0
            for (dy in -4..4) {
                val py = (cy + dy).coerceIn(0, height - 1)
                val yRow = py * width
                val uvY = py shr 1
                val uRow = uvY * uRowStride
                val vRow = uvY * vRowStride
                for (dx in -4..4) {
                    val px = (cx + dx).coerceIn(0, width - 1)
                    val yVal = yBytes[yRow + px].toInt() and 0xFF
                    val uvX = px shr 1
                    val uIdx = uRow + uvX * uPixelStride
                    val vIdx = vRow + uvX * vPixelStride
                    val uVal = if (uIdx in uBytes.indices) (uBytes[uIdx].toInt() and 0xFF) - 128 else 0
                    val vVal = if (vIdx in vBytes.indices) (vBytes[vIdx].toInt() and 0xFF) - 128 else 0
                    val r = (yVal + ((359 * vVal) shr 8)).coerceIn(0, 255)
                    val g = (yVal - ((88 * uVal + 183 * vVal) shr 8)).coerceIn(0, 255)
                    val b = (yVal + ((454 * uVal) shr 8)).coerceIn(0, 255)
                    sumR += r / 255.0
                    sumG += g / 255.0
                    sumB += b / 255.0
                    count++
                }
            }
            if (count == 0) return floatArrayOf(0.5f, 0.5f, 0.5f)
            return floatArrayOf(
                (sumR / count).toFloat().coerceIn(0.01f, 1.0f),
                (sumG / count).toFloat().coerceIn(0.01f, 1.0f),
                (sumB / count).toFloat().coerceIn(0.01f, 1.0f)
            )
        }
    }
}
