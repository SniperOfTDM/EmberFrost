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
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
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
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong

data class LiveTelemetryState(
    val availableLenses: List<LensProfile> = emptyList(),
    val activeLens: LensProfile? = null,
    val capability: CameraCapabilityReport? = null,
    val syncMode: TimestampSyncMode = TimestampSyncMode.REALTIME_DIRECT,
    val captureMode: EmberfrostCaptureMode = EmberfrostCaptureMode.HDR_M1,
    val manualControl: ManualCameraControlState = ManualCameraControlState(),
    val bracketRecipe: BracketRecipe? = null,
    val histogram: LiveHistogramSnapshot? = null,
    val horizonTilt: HorizonTiltState = HorizonTiltState(0.0, false),
    val lastIso: Int = 100,
    val lastExposureNs: Long = 10_000_000L,
    val lastFocusDistanceDiopters: Float = 0.0f,
    val lastRollingShutterSkewNs: Long = 20_000_000L,
    val omegaRmsRadPerSec: Double = 0.0,
    val zslSharpness: Double = 0.0,
    val infinityLock: InfinityLockConfig = InfinityLockConfig(),
    val burstProgressFraction: Float? = null,
    val statusMessage: String = "Idle"
)

/**
 * P2 + Max-Quality Multi-Lens 3-Surface Camera2 Pipeline & IMU Sync Controller.
 *
 * Surfaces:
 *   1. GLES Preview: SurfaceTexture -> GLES 3.2 shader -> SurfaceView
 *   2. Live Analyzer: 640x480 YUV_420_888 ImageReader (maxImages = 3, immediate close)
 *   3. Burst Capture: RAW_SENSOR ImageReader configured for maximum optical fidelity
 */
class EmberfrostCameraController(
    private val context: Context
) : SensorEventListener {

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val calibrationStore = LensCalibrationStore(context)

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurfaceTextureRef: SurfaceTexture? = null
    private var previewSurface: Surface? = null
    private var analyzerReader: ImageReader? = null
    private var rawBurstReader: ImageReader? = null

    private var activeLensProfile: LensProfile? = null
    private var activeCharacteristics: CameraCharacteristics? = null
    private var activeArraySize: Rect? = null

    private var closedSignal: CompletableDeferred<Unit>? = null
    private val sessionGeneration = AtomicLong(0L)
    private var imuBuffer: ImuSyncBuffer = ImuSyncBuffer(isRealtimeCameraClock = true)
    private var prevAnalyzerY: ByteArray? = null
    private var displayRotationDeg: Int = 0

    private val _telemetry = MutableStateFlow(LiveTelemetryState())
    val telemetry: StateFlow<LiveTelemetryState> = _telemetry.asStateFlow()

    var onRawBurstFrameCaptured: ((Image, ExtractedRawFrameMetadata?, TotalCaptureResult?) -> Unit)? = null

    private val latestResults = object : LinkedHashMap<Long, TotalCaptureResult>(24, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, TotalCaptureResult>?): Boolean =
            size > 20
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

    fun updateManualControl(transform: (ManualCameraControlState) -> ManualCameraControlState) {
        val next = transform(_telemetry.value.manualControl)
        _telemetry.value = _telemetry.value.copy(
            manualControl = next,
            infinityLock = InfinityLockConfig(
                enabled = next.infinityLockEnabled,
                calibratedInfinityDiopters = activeLensProfile?.calibratedInfinityDiopters ?: 0.0f
            )
        )
        applyRepeatingPreviewRequest()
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
        imuBuffer = ImuSyncBuffer(isRealtimeCameraClock = cap.isRealtimeTimestamp)
        _telemetry.value = _telemetry.value.copy(
            availableLenses = lenses,
            activeLens = chosen,
            capability = cap,
            syncMode = imuBuffer.syncMode,
            infinityLock = InfinityLockConfig(
                enabled = _telemetry.value.manualControl.infinityLockEnabled,
                calibratedInfinityDiopters = chosen.calibratedInfinityDiopters
            ),
            statusMessage = "Opening ${chosen.zoomLabel} lens (ID ${chosen.cameraId})"
        )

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
            3 // Strictly maxImages = 3 with immediate close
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

        if (cap.supportsThreeSurfaceRawSession && cap.rawSize != null) {
            rawBurstReader = ImageReader.newInstance(
                cap.rawSize.width,
                cap.rawSize.height,
                ImageFormat.RAW_SENSOR,
                8
            ).apply {
                setOnImageAvailableListener({ reader ->
                    val img = reader.acquireNextImage() ?: return@setOnImageAvailableListener
                    try {
                        val ts = img.timestamp
                        val result = synchronized(latestResults) { latestResults[ts] }
                        val chars = activeCharacteristics
                        val extracted = if (result != null && chars != null) {
                            MaxQualityCaptureRequestFactory.extractRawMetadata(result, chars)
                        } else null
                        onRawBurstFrameCaptured?.invoke(img, extracted, result)
                    } finally {
                        img.close()
                    }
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
                    createThreeSurfaceSession(camera, handler, generation)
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

    private fun handleCameraStartFailure(message: String) {
        closedSignal?.complete(Unit)
        stop()
        _telemetry.value = _telemetry.value.copy(statusMessage = message)
    }

    private fun createThreeSurfaceSession(camera: CameraDevice, handler: Handler, generation: Long) {
        if (sessionGeneration.get() != generation) {
            runCatching { camera.close() }
            return
        }
        val surfaces = mutableListOf<Surface>()
        previewSurface?.let { surfaces.add(it) }
        analyzerReader?.surface?.let { surfaces.add(it) }
        rawBurstReader?.surface?.let { surfaces.add(it) }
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
                    val lensLabel = activeLensProfile?.zoomLabel ?: "1×"
                    _telemetry.value = _telemetry.value.copy(statusMessage = "$lensLabel Live 60 FPS")
                    applyRepeatingPreviewRequest(generation)
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    runCatching { session.close() }
                    _telemetry.value = _telemetry.value.copy(statusMessage = "Session configure failed")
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
            _telemetry.value = _telemetry.value.copy(statusMessage = "Unsupported surface configuration")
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

    /**
     * Triggers a mode-planned max-quality RAW16 burst (M1 HDR, N1 GND, N2 Focus Stack,
     * N3 Virtual ND, N6 Night Stack, or P4 Pre-Demosaic Bayer Pro).
     */
    fun triggerBracketedRawBurst(): BurstCapturePlan? {
        val device = cameraDevice ?: return null
        val session = captureSession ?: return null
        val rawSurf = rawBurstReader?.surface ?: return null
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

        try {
            val requests = plan.directives.map { d ->
                MaxQualityCaptureRequestFactory.buildRawBurstFrameRequest(
                    device = device,
                    lens = lens,
                    control = state.manualControl,
                    rawSurface = rawSurf,
                    overrideExposureNs = d.exposureNs,
                    overrideIso = d.iso,
                    overrideFocusDiopters = d.focusDistanceDiopters,
                    lockAeAwb = d.lockAeAwb,
                    autoBaseExposureNs = state.lastExposureNs,
                    autoBaseIso = state.lastIso
                )
            }

            val total = requests.size.coerceAtLeast(1)
            var completed = 0
            _telemetry.value = state.copy(
                burstProgressFraction = 0.05f,
                statusMessage = "Capturing ${plan.mode.shortLabel} ($total frames)..."
            )

            session.captureBurst(
                requests,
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
                        completed++
                        val frac = (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        _telemetry.value = _telemetry.value.copy(
                            burstProgressFraction = if (completed >= total) null else frac,
                            statusMessage = if (completed >= total) {
                                "${plan.mode.shortLabel} burst complete ($total frames)"
                            } else {
                                "Capturing ${plan.mode.shortLabel} ($completed/$total)"
                            }
                        )
                    }
                },
                handler
            )
            return plan
        } catch (e: CameraAccessException) {
            _telemetry.value = _telemetry.value.copy(burstProgressFraction = null, statusMessage = "Burst failed: ${e.reason}")
        } catch (e: IllegalStateException) {
            _telemetry.value = _telemetry.value.copy(burstProgressFraction = null, statusMessage = "Session closed before burst")
        }
        return null
    }

    private fun processAnalyzerImage(image: Image, cap: CameraCapabilityReport) {
        val plane = image.planes[0]
        val w = image.width
        val h = image.height
        val yBytes = extractTightYPlane(plane, w, h)

        val hist = PreShutterBracketPlanner.computeHistogramStats(yBytes)
        val liveHist = LiveHistogramSnapshot.fromYPlane(yBytes, stride = 2)
        val motion = PreShutterBracketPlanner.computeSubjectMotion(yBytes, prevAnalyzerY, w, h)
        val sharp = ZslRingBuffer.computeLaplacianVariance(yBytes, w, h, stride = 4)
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
            omegaRmsRadPerSec = omegaRms,
            zslSharpness = sharp
        )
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
        sensorManager.unregisterListener(this)
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { analyzerReader?.close() }
        analyzerReader = null
        runCatching { rawBurstReader?.close() }
        rawBurstReader = null
        runCatching { previewSurface?.release() }
        previewSurface = null
        cameraThread?.quitSafely()
        cameraThread = null
        cameraHandler = null
        prevAnalyzerY = null
    }

    suspend fun awaitCameraClosed() {
        stop()
        closedSignal?.await()
    }
}
