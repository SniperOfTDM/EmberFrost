package com.sniperoftdm.emberfrost.video

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.sniperoftdm.emberfrost.nativecore.EmberfrostNative
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

enum class AudioInputRoute(val label: String) {
    INTERNAL_MIC("Internal Mic"),
    USB_AUDIO("USB Audio"),
    BLUETOOTH_HFP_LE("Bluetooth Mic")
}

enum class AudioChannelMode(val channelCount: Int, val label: String) {
    MONO(1, "Mono"),
    STEREO(2, "Stereo")
}

enum class AudioSampleRate(val hz: Int, val label: String) {
    HZ_44100(44100, "44.1 kHz"),
    HZ_48000(48000, "48 kHz"),
    HZ_96000(96000, "96 kHz")
}

data class AudioCaptureConfig(
    val inputRoute: AudioInputRoute = AudioInputRoute.INTERNAL_MIC,
    val channelMode: AudioChannelMode = AudioChannelMode.STEREO,
    val sampleRate: AudioSampleRate = AudioSampleRate.HZ_48000,
    val clipGuardEnabled: Boolean = true,
    val clipGuardCeilingDbfs: Float = -1.0f,
    val muted: Boolean = false,
    val audioOnlyMode: Boolean = false
)

data class AudioTelemetryState(
    val vuLeftDbfs: Float = -96f,
    val vuRightDbfs: Float = -96f,
    val ppmLeftDbfs: Float = -96f,
    val ppmRightDbfs: Float = -96f,
    val peakHoldLeftDbfs: Float = -96f,
    val peakHoldRightDbfs: Float = -96f,
    val clippedLeft: Boolean = false,
    val clippedRight: Boolean = false,
    val gainReductionDb: Float = 0f,
    val activeRoute: AudioInputRoute = AudioInputRoute.INTERNAL_MIC,
    val hotPlugFallbackMessage: String? = null,
    val avSyncDriftMs: Double = 0.0,
    val isCapturing: Boolean = false
)

/**
 * Zero-Drift Monotonic Audio-to-Video Clock Aligner.
 *
 * AudioRecord runs on the audio codec's hardware quartz crystal, which can drift 100–300 ms over
 * 30+ minutes relative to the camera/video CLOCK_MONOTONIC timebase. By periodically sampling
 * `AudioRecord.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC)`, we anchor PCM frame counts
 * directly to the video monotonic clock and smoothly eliminate cumulative A/V sync drift.
 */
class AudioSyncClockAligner(
    private val sampleRateHz: Int
) {
    private var initialMonotonicNs: Long = -1L
    private var initialFramePosition: Long = 0L
    private var latestMonotonicNs: Long = -1L
    private var latestFramePosition: Long = 0L
    private var currentDriftNs: Long = 0L

    val measuredDriftMs: Double
        get() = currentDriftNs / 1_000_000.0

    fun observeHardwareTimestamp(framePosition: Long, monotonicTimeNs: Long) {
        if (initialMonotonicNs < 0L) {
            initialMonotonicNs = monotonicTimeNs
            initialFramePosition = framePosition
            latestMonotonicNs = monotonicTimeNs
            latestFramePosition = framePosition
            currentDriftNs = 0L
            return
        }
        val expectedElapsedNs = ((framePosition - initialFramePosition).toDouble() / sampleRateHz.coerceAtLeast(8000) * 1_000_000_000.0).toLong()
        val actualElapsedNs = monotonicTimeNs - initialMonotonicNs
        currentDriftNs = actualElapsedNs - expectedElapsedNs
        latestMonotonicNs = monotonicTimeNs
        latestFramePosition = framePosition
    }

    /**
     * Converts a cumulative audio frame index into a drift-corrected monotonic MediaCodec PTS (us).
     */
    fun computeCorrectedPtsUs(totalFramesCaptured: Long, recordingStartMonotonicNs: Long): Long {
        val correctedNs = if (latestMonotonicNs >= 0L) {
            val fromLatestFrames = totalFramesCaptured - latestFramePosition
            val fromLatestNs = (fromLatestFrames.toDouble() / sampleRateHz.coerceAtLeast(8000) * 1_000_000_000.0).toLong()
            (latestMonotonicNs + fromLatestNs) - recordingStartMonotonicNs
        } else {
            val nominalOffsetNs = (totalFramesCaptured.toDouble() / sampleRateHz.coerceAtLeast(8000) * 1_000_000_000.0).toLong()
            nominalOffsetNs + currentDriftNs
        }
        return (correctedNs / 1000L).coerceAtLeast(0L)
    }

    fun reset() {
        initialMonotonicNs = -1L
        initialFramePosition = 0L
        latestMonotonicNs = -1L
        latestFramePosition = 0L
        currentDriftNs = 0L
    }
}

/**
 * Pro Offline Audio Capture & Metering Engine:
 *   - Supports Internal Mic, USB Audio, and Android 12+ Bluetooth Mic (with BLUETOOTH_CONNECT check)
 *   - Automatic hot-plug disconnect fallback to Internal Mic via AudioDeviceCallback
 *   - Hardware monotonic clock alignment via AudioRecord.getTimestamp() for zero 30+ min A/V drift
 *   - Native C++20 IEC 60268-10 VU/PPM metering + Soft-Knee Audio Clip Guard (-1.0 dBFS ceiling)
 *   - Supports Mute track and Audio-Only recording modes
 */
class ProAudioCaptureEngine(
    private val context: Context
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var audioRecord: AudioRecord? = null
    private var captureThread: Thread? = null
    private var deviceCallback: AudioDeviceCallback? = null

    @Volatile private var running: Boolean = false
    @Volatile private var activeConfig: AudioCaptureConfig = AudioCaptureConfig()

    private val _telemetry = MutableStateFlow(AudioTelemetryState())
    val telemetry: StateFlow<AudioTelemetryState> = _telemetry.asStateFlow()

    var onPcmBlockCaptured: ((pcm16: ShortArray, frameCount: Int, ptsUs: Long) -> Unit)? = null

    fun hasRequiredPermissions(route: AudioInputRoute): Boolean {
        val hasRecord = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasRecord) return false
        if (route == AudioInputRoute.BLUETOOTH_HFP_LE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    fun findPreferredDevice(route: AudioInputRoute): AudioDeviceInfo? {
        val am = audioManager ?: return null
        val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
        return when (route) {
            AudioInputRoute.USB_AUDIO -> inputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
            AudioInputRoute.BLUETOOTH_HFP_LE -> inputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
            AudioInputRoute.INTERNAL_MIC -> inputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun start(
        config: AudioCaptureConfig,
        recordingStartMonotonicNs: Long = System.nanoTime()
    ): Boolean {
        stop()
        if (!hasRequiredPermissions(config.inputRoute)) {
            _telemetry.value = _telemetry.value.copy(
                hotPlugFallbackMessage = if (config.inputRoute == AudioInputRoute.BLUETOOTH_HFP_LE) {
                    "Grant RECORD_AUDIO + BLUETOOTH_CONNECT to capture Bluetooth mic"
                } else "Grant RECORD_AUDIO permission to enable audio capture"
            )
            return false
        }

        activeConfig = config
        val channelMask = if (config.channelMode == AudioChannelMode.STEREO) {
            AudioFormat.CHANNEL_IN_STEREO
        } else {
            AudioFormat.CHANNEL_IN_MONO
        }
        val minBuf = AudioRecord.getMinBufferSize(config.sampleRate.hz, channelMask, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(4096)

        val rec = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.UNPROCESSED,
                config.sampleRate.hz,
                channelMask,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        }.getOrElse {
            AudioRecord(
                MediaRecorder.AudioSource.CAMCORDER,
                config.sampleRate.hz,
                channelMask,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        }

        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { rec.release() }
            return false
        }

        val preferred = findPreferredDevice(config.inputRoute)
        val effectiveRoute = if (preferred != null) {
            rec.setPreferredDevice(preferred)
            config.inputRoute
        } else {
            AudioInputRoute.INTERNAL_MIC
        }

        registerHotPlugFallbackCallback(rec)
        audioRecord = rec
        running = true
        _telemetry.value = _telemetry.value.copy(
            activeRoute = effectiveRoute,
            hotPlugFallbackMessage = if (effectiveRoute != config.inputRoute) {
                "${config.inputRoute.label} not connected — fell back to Internal Mic"
            } else null,
            isCapturing = true
        )

        val clockAligner = AudioSyncClockAligner(config.sampleRate.hz)
        val blockFrames = (config.sampleRate.hz / 50).coerceIn(512, 2048) // ~20 ms meter cadence
        val pcmBuf = ShortArray(blockFrames * config.channelMode.channelCount)
        val tsObj = AudioTimestamp()

        rec.startRecording()
        captureThread = Thread({
            var totalFrames = 0L
            var blockIdx = 0
            while (running) {
                val readSamples = rec.read(pcmBuf, 0, pcmBuf.size)
                if (readSamples <= 0) continue
                val readFrames = readSamples / config.channelMode.channelCount
                if (readFrames <= 0) continue

                // Poll hardware AudioTimestamp every ~10 blocks (~200ms) for zero A/V sync drift
                if (blockIdx % 10 == 0) {
                    val status = rec.getTimestamp(tsObj, AudioTimestamp.TIMEBASE_MONOTONIC)
                    if (status == AudioRecord.SUCCESS && tsObj.nanoTime > 0L) {
                        clockAligner.observeHardwareTimestamp(tsObj.framePosition, tsObj.nanoTime)
                    }
                }
                blockIdx++

                val cfg = activeConfig
                if (cfg.muted) {
                    pcmBuf.fill(0, 0, readSamples)
                }

                var grDb = 0f
                if (!cfg.muted && cfg.clipGuardEnabled) {
                    val guardRes = runCatching {
                        EmberfrostNative.applyPcm16ClipGuardInPlace(
                            pcm16InOut = pcmBuf,
                            frameCount = readFrames,
                            channels = cfg.channelMode.channelCount,
                            ceilingDbfs = cfg.clipGuardCeilingDbfs,
                            sampleRateHz = cfg.sampleRate.hz
                        )
                    }.getOrNull()
                    if (guardRes != null && guardRes.isNotEmpty()) {
                        grDb = guardRes[0]
                    }
                }

                val prev = _telemetry.value
                val meters = runCatching {
                    EmberfrostNative.measurePcm16VuPpm(
                        pcm16 = pcmBuf,
                        frameCount = readFrames,
                        channels = cfg.channelMode.channelCount,
                        prevPpmL = prev.ppmLeftDbfs,
                        prevPpmR = prev.ppmRightDbfs,
                        prevHoldL = prev.peakHoldLeftDbfs,
                        prevHoldR = prev.peakHoldRightDbfs,
                        sampleRateHz = cfg.sampleRate.hz
                    )
                }.getOrNull()

                if (meters != null && meters.size >= 8) {
                    _telemetry.value = prev.copy(
                        vuLeftDbfs = meters[0],
                        vuRightDbfs = meters[1],
                        ppmLeftDbfs = meters[2],
                        ppmRightDbfs = meters[3],
                        peakHoldLeftDbfs = meters[4],
                        peakHoldRightDbfs = meters[5],
                        clippedLeft = meters[6] > 0.5f,
                        clippedRight = meters[7] > 0.5f,
                        gainReductionDb = grDb,
                        avSyncDriftMs = clockAligner.measuredDriftMs
                    )
                }

                val ptsUs = clockAligner.computeCorrectedPtsUs(totalFrames, recordingStartMonotonicNs)
                totalFrames += readFrames
                // Zero-allocation audio callback: pass reused pcmBuf directly (consumer copies synchronously)
                onPcmBlockCaptured?.invoke(pcmBuf, readFrames, ptsUs)
            }
        }, "EmberfrostAudioCapture").also { it.start() }

        return true
    }

    fun setMuted(muted: Boolean) {
        activeConfig = activeConfig.copy(muted = muted)
    }

    fun setClipGuardEnabled(enabled: Boolean) {
        activeConfig = activeConfig.copy(clipGuardEnabled = enabled)
    }

    private fun registerHotPlugFallbackCallback(rec: AudioRecord) {
        val am = audioManager ?: return
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                val active = _telemetry.value.activeRoute
                if (active == AudioInputRoute.INTERNAL_MIC) return
                val stillPresent = findPreferredDevice(active) != null
                if (!stillPresent) {
                    val builtin = findPreferredDevice(AudioInputRoute.INTERNAL_MIC)
                    runCatching { rec.setPreferredDevice(builtin) }
                    _telemetry.value = _telemetry.value.copy(
                        activeRoute = AudioInputRoute.INTERNAL_MIC,
                        hotPlugFallbackMessage = "${active.label} disconnected — switched seamlessly to Internal Mic"
                    )
                }
            }
        }
        deviceCallback = cb
        am.registerAudioDeviceCallback(cb, Handler(Looper.getMainLooper()))
    }

    fun stop() {
        running = false
        deviceCallback?.let { cb -> runCatching { audioManager?.unregisterAudioDeviceCallback(cb) } }
        deviceCallback = null
        runCatching { audioRecord?.stop() }
        runCatching { captureThread?.join(400L) }
        captureThread = null
        runCatching { audioRecord?.release() }
        audioRecord = null
        _telemetry.value = _telemetry.value.copy(isCapturing = false)
    }

    companion object {
        /** Pure JVM fallback VU/PPM calculator used in headless unit tests when JNI is absent. */
        fun computeJvmFallbackPeakDbfs(pcm16: ShortArray): Float {
            if (pcm16.isEmpty()) return -96f
            var peak = 0
            for (s in pcm16) {
                val a = abs(s.toInt())
                if (a > peak) peak = a
            }
            val lin = peak / 32768f
            return if (lin <= 1.58e-5f) -96f else (20f * log10(lin)).coerceIn(-96f, 0f)
        }

        fun computeJvmFallbackRmsDbfs(pcm16: ShortArray): Float {
            if (pcm16.isEmpty()) return -96f
            var sumSq = 0.0
            for (s in pcm16) {
                val f = s / 32768.0
                sumSq += f * f
            }
            val rms = sqrt(sumSq / pcm16.size).toFloat()
            return if (rms <= 1.58e-5f) -96f else (20f * log10(rms)).coerceIn(-96f, 0f)
        }
    }
}
