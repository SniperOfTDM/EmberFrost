package com.sniperoftdm.emberfrost.ml.mentor

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ThinkingConfig
import com.sniperoftdm.emberfrost.ml.registry.ModelResolveResult
import com.sniperoftdm.emberfrost.ml.registry.ModelRole
import com.sniperoftdm.emberfrost.ml.registry.OfflineModelRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File

/**
 * A1 Local Multimodal Mentor backed by Google AI Edge LiteRT-LM 0.20 + gemma-4-E2B-it.litertlm.
 *
 * Enforces:
 *   - Single lazily initialized Engine instance (initialized on first critique off the main thread)
 *   - ThinkingConfig(enableThinking = false)
 *   - Streaming token output via Kotlin Flow
 *   - Real measured cold load time, TTFT with image input, decode tok/s, and peak RSS (VmHWM)
 */
class LiteRtLmGemmaMentor(
    private val modelFile: File,
    private val cacheDir: File? = null,
    private val preferGpu: Boolean = true
) : LocalMultimodalMentor {

    @Volatile
    private var engine: Engine? = null
    private var measuredColdLoadMs: Double = 0.0

    override val isLoaded: Boolean get() = engine != null

    private fun ensureEngineLoaded(): Engine {
        engine?.let { return it }
        synchronized(this) {
            engine?.let { return it }
            val t0 = System.nanoTime()
            val textBackend: Backend = if (preferGpu) Backend.GPU() else Backend.CPU()
            val visionBackend: Backend = if (preferGpu) Backend.GPU() else Backend.CPU()
            val cfg = EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = textBackend,
                visionBackend = visionBackend,
                maxNumTokens = 1024,
                maxNumImages = 1,
                cacheDir = cacheDir?.absolutePath
            )
            val created = Engine(cfg)
            created.initialize()
            measuredColdLoadMs = (System.nanoTime() - t0) * 1e-6
            engine = created
            return created
        }
    }

    @OptIn(ExperimentalApi::class)
    override fun streamCritique(
        downscaledJpegBytes: ByteArray,
        telemetry: MentorTelemetryPayload,
        userQuestion: String?
    ): Flow<MentorStreamEvent> = flow {
        try {
            if (!isLoaded) {
                emit(MentorStreamEvent.LoadingModel)
            }
            val loadedEngine = ensureEngineLoaded()
            val thinkingDisabled = ThinkingConfig(enableThinking = false)

            val convConfig = ConversationConfig(
                systemInstruction = Contents.of(MentorPromptBuilder.SYSTEM_INSTRUCTION),
                maxOutputToken = 512,
                thinkingConfig = thinkingDisabled
            )

            val promptText = MentorPromptBuilder.buildCritiquePrompt(telemetry, userQuestion)
            val multimodalContents = Contents.of(
                Content.ImageBytes(downscaledJpegBytes),
                Content.Text(promptText)
            )

            val tStartNs = System.nanoTime()
            var firstTokenNs: Long? = null
            val fullText = StringBuilder()

            loadedEngine.createConversation(convConfig).use { conversation ->
                conversation.sendMessageAsync(
                    contents = multimodalContents,
                    thinkingConfig = thinkingDisabled
                ).collect { msg ->
                    val chunk = msg.toString()
                    if (chunk.isNotEmpty()) {
                        if (firstTokenNs == null) {
                            firstTokenNs = System.nanoTime()
                        }
                        fullText.append(chunk)
                        emit(MentorStreamEvent.TokenChunk(chunk))
                    }
                }

                val tEndNs = System.nanoTime()
                val nativeBench = runCatching { conversation.getBenchmarkInfo() }.getOrNull()
                val mem = ProcessMemoryReader.readCurrentProcess()

                val ttftMs = nativeBench?.let { it.timeToFirstTokenInSecond * 1000.0 }
                    ?: firstTokenNs?.let { (it - tStartNs) * 1e-6 }
                    ?: ((tEndNs - tStartNs) * 1e-6)

                val metrics = MentorBenchmarkMetrics(
                    coldLoadTimeMs = measuredColdLoadMs,
                    ttftWithImageMs = ttftMs,
                    totalGenerationMs = (tEndNs - tStartNs) * 1e-6,
                    decodeTokensPerSec = nativeBench?.lastDecodeTokensPerSecond ?: 0.0,
                    prefillTokenCount = nativeBench?.lastPrefillTokenCount ?: 0,
                    decodeTokenCount = nativeBench?.lastDecodeTokenCount ?: 0,
                    peakRssKb = mem.peakRssHwmKb,
                    thinkingEnabled = false
                )
                emit(MentorStreamEvent.Completed(fullText.toString(), metrics))
            }
        } catch (t: Throwable) {
            emit(MentorStreamEvent.Error(t.message ?: "LiteRT-LM inference error", t))
        }
    }.flowOn(Dispatchers.IO)

    override fun close() {
        synchronized(this) {
            engine?.let { runCatching { it.close() } }
            engine = null
        }
    }

    companion object {
        fun fromRegistry(
            registry: OfflineModelRegistry,
            cacheDir: File? = null,
            preferGpu: Boolean = true
        ): LiteRtLmGemmaMentor {
            return when (val res = registry.resolveVerified(ModelRole.GEMMA_4_E2B_MENTOR)) {
                is ModelResolveResult.Verified -> LiteRtLmGemmaMentor(res.file, cacheDir, preferGpu)
                is ModelResolveResult.Missing -> throw IllegalStateException(res.detail)
                is ModelResolveResult.Rejected -> throw SecurityException(res.reason)
            }
        }
    }
}
