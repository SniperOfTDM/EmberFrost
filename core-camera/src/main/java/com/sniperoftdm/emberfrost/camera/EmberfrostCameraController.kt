package com.sniperoftdm.emberfrost.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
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
    val capability: CameraCapabilityReport? = null,
    val syncMode: TimestampSyncMode = TimestampSyncMode.REALTIME_DIRECT,
    val bracketRecipe: BracketRecipe? = null,
    val horizonTilt: HorizonTiltState = HorizonTiltState(0.0, false),
    val lastIso: Int = 100,
    val lastExposureNs: Long = 10_000_000L,
    val lastFocusDistanceDiopters: Float = 0.0f,
    val omegaRmsRadPerSec: Double = 0.0,
    val zslSharpness: Double = 0.0,
    val infinityLock: InfinityLockConfig = InfinityLockConfig(),
    val statusMessage: String = "Idle"
)

/**
 * P2: Clean-room 3-Surface Camera2 Pipeline & IMU Sync Controller.
 *
 * Surfaces:
 *   1. GLES Preview: SurfaceTexture -> GLES shader -> SurfaceView
 *   2. Live Analyzer: 640x480 YUV_420_888 ImageReader (maxImages = 3, immediate close)
 *   3. Burst Capture: RAW_SENSOR ImageReader (when supported by device hardware)
 */
class EmberfrostCameraController(
    private val context: Context
) : SensorEventListener {

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var analyzerReader: ImageReader? = null
    private var rawBurstReader: ImageReader? = null

    private var closedSignal: CompletableDeferred<Unit>? = null
    private val sessionGeneration = AtomicLong(0L)
    private var imuBuffer: ImuSyncBuffer = ImuSyncBuffer(isRealtimeCameraClock = true)
    private var prevAnalyzerY: ByteArray? = null
    private var latestCapabilities: CameraCapabilityReport? = null
    private var displayRotationDeg: Int = 0
    private var infinityLockConfig: InfinityLockConfig = InfinityLockConfig()

    private val _telemetry = MutableStateFlow(LiveTelemetryState())
    val telemetry: StateFlow<LiveTelemetryState> = _telemetry.asStateFlow()

    var onRawBurstFrameCaptured: ((Image, TotalCaptureResult?) -> Unit)? = null

    private val latestResults = object : LinkedHashMap<Long, TotalCaptureResult>(16, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, TotalCaptureResult>?): Boolean =
            size > 12
    }

    fun setDisplayRotation(rotationDegrees: Int) {
        displayRotationDeg = rotationDegrees
    }

    fun setInfinityLock(enabled: Boolean, calibratedDiopters: Float = 0.0f) {
        infinityLockConfig = InfinityLockConfig(enabled, calibratedDiopters)
        _telemetry.value = _telemetry.value.copy(infinityLock = infinityLockConfig)
        applyRepeatingPreviewRequest()
    }

    fun getImuBuffer(): ImuSyncBuffer = imuBuffer

    @SuppressLint("MissingPermission")
    fun start(previewSurfaceTexture: SurfaceTexture) {
        stop()
        val generation = sessionGeneration.incrementAndGet()

        val cap = runCatching { CameraCapabilitiesProbe.probeBackPrimaryCamera(cameraManager) }.getOrNull()
        if (cap == null) {
            _telemetry.value = _telemetry.value.copy(statusMessage = "No camera device available")
            return
        }
        latestCapabilities = cap
        imuBuffer = ImuSyncBuffer(isRealtimeCameraClock = cap.isRealtimeTimestamp)
        _telemetry.value = _telemetry.value.copy(
            capability = cap,
            syncMode = imuBuffer.syncMode,
            statusMessage = "Opening camera ${cap.cameraId}"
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
                        val meta = synchronized(latestResults) { latestResults[ts] }
                        onRawBurstFrameCaptured?.invoke(img, meta)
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
                        // stop() or a newer start() already ran before onOpened arrived: close immediately
                        runCatching { camera.close() }
                        return
                    }
                    cameraDevice = camera
                    createThreeSurfaceSession(camera, handler, generation)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    runCatching { camera.close() }
                    if (cameraDevice === camera) {
                        cameraDevice = null
                    }
                    _telemetry.value = _telemetry.value.copy(statusMessage = "Camera disconnected")
                }

                override fun onClosed(camera: CameraDevice) {
                    if (cameraDevice === camera) {
                        cameraDevice = null
                    }
                    closedSignal?.complete(Unit)
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    runCatching { camera.close() }
                    if (cameraDevice === camera) {
                        cameraDevice = null
                    }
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
                    _telemetry.value = _telemetry.value.copy(statusMessage = "Live 60 FPS Preview")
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
        val handler = cameraHandler ?: return

        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(prevSurf)
                analyzerReader?.surface?.let { addTarget(it) }
                if (infinityLockConfig.enabled) {
                    set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                    set(CaptureRequest.LENS_FOCUS_DISTANCE, infinityLockConfig.calibratedInfinityDiopters)
                } else {
                    set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                }
                set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            }

            session.setRepeatingRequest(
                builder.build(),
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
                        val focus = result.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: _telemetry.value.lastFocusDistanceDiopters
                        _telemetry.value = _telemetry.value.copy(
                            syncMode = imuBuffer.syncMode,
                            lastIso = iso,
                            lastExposureNs = expNs,
                            lastFocusDistanceDiopters = focus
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
     * Triggers an M1 bracketed RAW burst using the latest Pre-Shutter Bracket Planner recipe.
     */
    fun triggerBracketedRawBurst() {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val rawSurf = rawBurstReader?.surface ?: return
        val handler = cameraHandler ?: return
        val recipe = _telemetry.value.bracketRecipe
        val baseExpNs = _telemetry.value.lastExposureNs.coerceAtLeast(100_000L)
        val baseIso = _telemetry.value.lastIso.coerceAtLeast(50)

        val evOffsets = buildList {
            if (recipe != null && recipe.evShort < -0.25) add(recipe.evShort)
            add(0.0)
            if (recipe != null && recipe.evLong > 0.25) add(recipe.evLong)
        }

        try {
            val requests = evOffsets.map { ev ->
                device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(rawSurf)
                    set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
                    val scaledExp = (baseExpNs.toDouble() * Math.pow(2.0, ev)).toLong().coerceIn(50_000L, 1_000_000_000L)
                    set(CaptureRequest.SENSOR_EXPOSURE_TIME, scaledExp)
                    set(CaptureRequest.SENSOR_SENSITIVITY, baseIso)
                    if (infinityLockConfig.enabled) {
                        set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                        set(CaptureRequest.LENS_FOCUS_DISTANCE, infinityLockConfig.calibratedInfinityDiopters)
                    }
                }.build()
            }
            session.captureBurst(requests, null, handler)
        } catch (e: CameraAccessException) {
            _telemetry.value = _telemetry.value.copy(statusMessage = "Burst capture failed: ${e.reason}")
        } catch (e: IllegalStateException) {
            _telemetry.value = _telemetry.value.copy(statusMessage = "Session closed before burst")
        }
    }

    private fun processAnalyzerImage(image: Image, cap: CameraCapabilityReport) {
        val plane = image.planes[0]
        val w = image.width
        val h = image.height
        val yBytes = extractTightYPlane(plane, w, h)

        val hist = PreShutterBracketPlanner.computeHistogramStats(yBytes)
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
        // Bump generation first so any late onOpened / onConfigured callback closes immediately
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

    /**
     * A2 Lifecycle Guard: Suspends until CameraDevice.StateCallback.onClosed has fired.
     */
    suspend fun awaitCameraClosed() {
        stop()
        closedSignal?.await()
    }
}
