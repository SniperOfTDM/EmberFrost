package com.sniperoftdm.emberfrost.ml.registry

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Hardware-aware ML accelerator preference respecting Android 15/16 NNAPI deprecation.
 */
@Serializable
enum class MlAcceleratorPreference(val displayName: String) {
    AUTO("Auto (NPU -> GPU -> CPU)"),
    VENDOR_NPU("Vendor NPU (NeuroPilot / QNN / ENN)"),
    GPU("GPU Delegate"),
    CPU_XNNPACK("CPU (XNNPACK)"),
    LEGACY_NNAPI_API34("Legacy NNAPI (Android <= 14 only)")
}

/**
 * Persistent hardware-optional AI and Engine settings for EmberFrost Studio.
 * Allows low-RAM phones to disable heavy runtimes while flagship devices (e.g. POCO X7 Pro)
 * unlock ONNX Runtime + tiled FP16 vision pipelines.
 */
@Serializable
data class StudioEngineSettings(
    val schemaVersion: Int = 1,
    val enableLocalAi: Boolean = true,
    val enableLiteRtVision: Boolean = true,
    val enableOnnxRuntimeVision: Boolean = false,
    val enableLocalLlmAssistant: Boolean = false,
    val acceleratorPreference: MlAcceleratorPreference = MlAcceleratorPreference.AUTO,
    val engineRamCeilingMb: Int = 512,
    val tileSizePx: Int = 256,
    val thermalPauseEnabled: Boolean = true,
    val wifiOnlyDownloads: Boolean = true,
    val lastAcceptedManifestVersion: Int = 1,
    val activeModelSlots: Map<ModelPillar, String> = emptyMap(),
    val modelFailureCounts: Map<String, Int> = emptyMap(),
    val onboardingCompleted: Boolean = false
) {
    fun sanitized(): StudioEngineSettings = copy(
        engineRamCeilingMb = engineRamCeilingMb.coerceIn(256, 1536),
        tileSizePx = if (tileSizePx >= 512) 512 else 256,
        lastAcceptedManifestVersion = lastAcceptedManifestVersion.coerceAtLeast(1)
    )

    fun isModelCircuitBroken(modelId: String, threshold: Int = MAX_CONSECUTIVE_MODEL_FAILURES): Boolean =
        (modelFailureCounts[modelId] ?: 0) >= threshold

    fun resolveEffectiveAccelerator(sdkInt: Int): MlAcceleratorPreference {
        if (acceleratorPreference == MlAcceleratorPreference.LEGACY_NNAPI_API34 && sdkInt >= 35) {
            return MlAcceleratorPreference.AUTO
        }
        return acceleratorPreference
    }

    fun isRuntimeAllowed(backend: ModelRuntimeBackend): Boolean {
        if (!enableLocalAi) return false
        return when (backend) {
            ModelRuntimeBackend.LITERT -> enableLiteRtVision
            ModelRuntimeBackend.ONNX_RUNTIME -> enableOnnxRuntimeVision
            ModelRuntimeBackend.LITERT_LM -> enableLocalLlmAssistant
        }
    }

    companion object {
        const val MAX_CONSECUTIVE_MODEL_FAILURES: Int = 3

        fun recommendedForDeviceRamGb(marketedRamGb: Int): StudioEngineSettings {
            val flagship = marketedRamGb >= 8
            val light = marketedRamGb <= 4
            return StudioEngineSettings(
                enableLocalAi = true,
                enableLiteRtVision = true,
                enableOnnxRuntimeVision = flagship,
                enableLocalLlmAssistant = false,
                acceleratorPreference = MlAcceleratorPreference.AUTO,
                engineRamCeilingMb = when {
                    marketedRamGb >= 12 -> 1280
                    marketedRamGb >= 8 -> 1024
                    marketedRamGb >= 6 -> 512
                    else -> 256
                },
                tileSizePx = if (flagship) 512 else 256,
                thermalPauseEnabled = true,
                wifiOnlyDownloads = true,
                activeModelSlots = mapOf(
                    ModelPillar.PEOPLE_AND_FACE to if (light) "mediapipe-selfie-256" else "mediapipe-selfie-multiclass-256",
                    ModelPillar.SEMANTIC_AND_SUBJECT_MASKS to "mediapipe-deeplab-v3"
                )
            )
        }
    }
}

class StudioEngineSettingsStore(
    private val settingsFile: File
) {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun load(defaultRamGb: Int = 6): StudioEngineSettings {
        if (!settingsFile.exists()) {
            return StudioEngineSettings.recommendedForDeviceRamGb(defaultRamGb)
        }
        return runCatching {
            json.decodeFromString<StudioEngineSettings>(settingsFile.readText(Charsets.UTF_8)).sanitized()
        }.getOrElse {
            StudioEngineSettings.recommendedForDeviceRamGb(defaultRamGb)
        }
    }

    fun save(settings: StudioEngineSettings) {
        val clean = settings.sanitized()
        settingsFile.parentFile?.mkdirs()
        val tmp = File(settingsFile.parentFile, "${settingsFile.name}.tmp")
        tmp.writeText(json.encodeToString(clean), Charsets.UTF_8)
        if (settingsFile.exists()) settingsFile.delete()
        if (!tmp.renameTo(settingsFile)) {
            settingsFile.writeText(json.encodeToString(clean), Charsets.UTF_8)
            tmp.delete()
        }
    }
}
