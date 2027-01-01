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
import android.util.Log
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
    @Volatile var activeSampleRateHz: Int = 48_000
        private set
    @Volatile var activeChannelCount: Int = 2
        private set
    @Volatile private var activeRecordingStartNs: Long = 0L
    @Volatile private var resetClockRequested: Boolean = false

    private val _telemetry = MutableStateFlow(AudioTelemetryState())
    val telemetry: StateFlow<AudioTelemetryState> = _telemetry.asStateFlow()

    var onPcmBlockCaptured: ((pcm16: ShortArray, frameCount: Int, ptsUs: Long) -> Unit)? = null

    /**
     * Re-anchors the live audio stream to a fresh Camera2 recording start timestamp so
     * pre-warmed AudioRecord starts emitting 0-based PTS aligned with video frame 0.
     */
    fun resetClockAnchor(recordingStartMonotonicNs: Long) {
        activeRecordingStartNs = recordingStartMonotonicNs
        resetClockRequested = true
    }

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
        val candidates = buildAudioInitCandidates(
            requestedSampleRateHz = config.sampleRate.hz,
            requestedChannels = config.channelMode.channelCount
        )

        var rec: AudioRecord? = null
        var chosenCandidate: AudioRecordInitCandidate? = null
        for (cand in candidates) {
            val channelMask = if (cand.channels == 2) {
                AudioFormat.CHANNEL_IN_STEREO
            } else {
                AudioFormat.CHANNEL_IN_MONO
            }
            val minBuf = AudioRecord.getMinBufferSize(cand.sampleRateHz, channelMask, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) continue
            val candidateRec = runCatching {
                AudioRecord(
                    cand.audioSource,
                    cand.sampleRateHz,
                    channelMask,
                    AudioFormat.ENCODING_PCM_16BIT,
                    (minBuf * 2).coerceAtLeast(8192)
                )
            }.getOrNull()
            if (candidateRec != null && candidateRec.state == AudioRecord.STATE_INITIALIZED) {
                rec = candidateRec
                chosenCandidate = cand
                break
            } else {
                runCatching { candidateRec?.release() }
            }
        }

        if (rec == null || chosenCandidate == null) {
            Log.e(TAG, "AudioRecord failed to initialize across all ${candidates.size} fallback candidates")
            _telemetry.value = _telemetry.value.copy(
                hotPlugFallbackMessage = "Microphone unavailable — recording video only",
                isCapturing = false
            )
            return false
        }

        val actualRate = chosenCandidate.sampleRateHz
        val actualChannels = chosenCandidate.channels
        activeSampleRateHz = actualRate
        activeChannelCount = actualChannels

        // Only pin setPreferredDevice for external routes (USB / Bluetooth).
        // For INTERNAL_MIC, leave routing to CAMCORDER HAL so multi-mic stereo array works natively.
        val effectiveRoute = if (config.inputRoute != AudioInputRoute.INTERNAL_MIC) {
            val preferred = findPreferredDevice(config.inputRoute)
            if (preferred != null) {
                rec.setPreferredDevice(preferred)
                config.inputRoute
            } else {
                AudioInputRoute.INTERNAL_MIC
            }
        } else {
            AudioInputRoute.INTERNAL_MIC
        }

        registerHotPlugFallbackCallback(rec)
        audioRecord = rec
        activeRecordingStartNs = recordingStartMonotonicNs
        resetClockRequested = false
        running = true

        val fallbackNotes = mutableListOf<String>()
        if (effectiveRoute != config.inputRoute) {
            fallbackNotes += "${config.inputRoute.label} not connected — using Internal Mic"
        }
        if (actualRate != config.sampleRate.hz || actualChannels != config.channelMode.channelCount) {
            fallbackNotes += "Audio adjusted to ${actualRate / 1000}kHz ${if (actualChannels == 2) "Stereo" else "Mono"}"
        }

        _telemetry.value = _telemetry.value.copy(
            activeRoute = effectiveRoute,
            hotPlugFallbackMessage = fallbackNotes.takeIf { it.isNotEmpty() }?.joinToString(" · "),
            isCapturing = true
        )

        val clockAligner = AudioSyncClockAligner(actualRate)
        val blockFrames = (actualRate / 50).coerceIn(512, 2048) // ~20 ms meter cadence
        val pcmBuf = ShortArray(blockFrames * actualChannels)
        val tsObj = AudioTimestamp()

        runCatching { rec.startRecording() }.onFailure { err ->
            Log.e(TAG, "AudioRecord.startRecording() failed: ${err.message}")
            stop()
            return false
        }
        if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            Log.e(TAG, "AudioRecord did not enter RECORDSTATE_RECORDING (state=${rec.recordingState})")
            stop()
            return false
        }

        Log.i(
            TAG,
            "AudioRecord started: source=${chosenCandidate.audioSource} rate=${actualRate}Hz ch=$actualChannels route=${effectiveRoute.label}"
        )

        captureThread = Thread({
            var totalFrames = 0L
            var blockIdx = 0
            while (running) {
                if (resetClockRequested) {
                    resetClockRequested = false
                    clockAligner.reset()
                    totalFrames = 0L
                    blockIdx = 0
                }
                val readSamples = rec.read(pcmBuf, 0, pcmBuf.size)
                if (readSamples <= 0) continue
                val readFrames = readSamples / actualChannels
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
                            channels = actualChannels,
                            ceilingDbfs = cfg.clipGuardCeilingDbfs,
                            sampleRateHz = actualRate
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
                        channels = actualChannels,
                        prevPpmL = prev.ppmLeftDbfs,
                        prevPpmR = prev.ppmRightDbfs,
                        prevHoldL = prev.peakHoldLeftDbfs,
                        prevHoldR = prev.peakHoldRightDbfs,
                        sampleRateHz = actualRate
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

                val ptsUs = clockAligner.computeCorrectedPtsUs(totalFrames, activeRecordingStartNs)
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

    data class AudioRecordInitCandidate(
        val audioSource: Int,
        val sampleRateHz: Int,
        val channels: Int
    )

    companion object {
        private const val TAG = "EmberfrostAudio"

        /**
         * Ordered AudioRecord initialization fallback ladder:
         * 1. Prefer CAMCORDER (calibrated video-recording gain + dual-mic stereo array),
         *    falling back to MIC and DEFAULT if HAL rejects CAMCORDER.
         * 2. Prefer requested sample rate, falling back to 48 kHz -> 44.1 kHz (e.g. if built-in mic rejects 96 kHz).
         * 3. Prefer requested channel count, falling back to MONO if stereo capture fails to initialize.
         */
        fun buildAudioInitCandidates(
            requestedSampleRateHz: Int,
            requestedChannels: Int
        ): List<AudioRecordInitCandidate> {
            val sources = listOf(
                MediaRecorder.AudioSource.CAMCORDER,
                MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.DEFAULT
            )
            val rates = linkedSetOf(requestedSampleRateHz.coerceIn(8_000, 96_000), 48_000, 44_100).toList()
            val channels = linkedSetOf(requestedChannels.coerceIn(1, 2), 1).toList()
            val out = ArrayList<AudioRecordInitCandidate>(sources.size * rates.size * channels.size)
            for (ch in channels) {
                for (rate in rates) {
                    for (src in sources) {
                        out.add(AudioRecordInitCandidate(src, rate, ch))
                    }
                }
            }
            return out
        }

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
