package com.sniperoftdm.emberfrost.ml.runtime

import com.sniperoftdm.emberfrost.ml.registry.LocalModelHubRepository
import com.sniperoftdm.emberfrost.ml.registry.ModelCatalogEntry
import com.sniperoftdm.emberfrost.ml.registry.ModelPillar
import com.sniperoftdm.emberfrost.ml.registry.SignedModelHubManifest
import com.sniperoftdm.emberfrost.ml.registry.StudioEngineSettings
import java.io.File

data class ResolvedMlCandidate(
    val entry: ModelCatalogEntry,
    val file: File
)

data class StageExecutionProvenance(
    val stageName: String,
    val usedLocalAi: Boolean,
    val modelId: String? = null,
    val fallbackReason: String? = null
)

/**
 * Resolves the active local model candidate for a given AI pillar with full fallback ladder:
 *   Active slot -> Fallback chain (e.g. FP16 -> INT8) -> Analytical DSP fallback.
 *
 * Strictly enforces StudioEngineSettings runtime switches and local crash-rate circuit breakers.
 */
object MlFallbackOrchestrator {

    fun resolveCandidateChain(
        pillar: ModelPillar,
        manifest: SignedModelHubManifest,
        repo: LocalModelHubRepository,
        settings: StudioEngineSettings
    ): List<ResolvedMlCandidate> {
        if (!settings.enableLocalAi) return emptyList()
        val byId = manifest.models.associateBy { it.id }
        val activeId = settings.activeModelSlots[pillar]
            ?: manifest.models.firstOrNull { it.pillar == pillar && repo.resolveInstalledFile(it.id) != null }?.id
            ?: return emptyList()

        val chain = mutableListOf<ResolvedMlCandidate>()
        val visited = HashSet<String>()
        var cursorId: String? = activeId

        while (cursorId != null && visited.add(cursorId)) {
            val entry = byId[cursorId] ?: break
            if (settings.isRuntimeAllowed(entry.runtime) && !settings.isModelCircuitBroken(entry.id)) {
                val file = repo.resolveInstalledFile(entry.id)
                if (file != null) {
                    chain += ResolvedMlCandidate(entry, file)
                }
            }
            cursorId = entry.fallbackModelId
        }
        return chain
    }

    /**
     * Executes a model-backed computation across the fallback chain, recording per-model failures
     * and gracefully invoking [analyticalFallback] if no local model succeeds.
     */
    fun <T> executeWithFallback(
        stageName: String,
        candidates: List<ResolvedMlCandidate>,
        onRecordModelFailure: (modelId: String) -> Unit,
        runModel: (candidate: ResolvedMlCandidate) -> T,
        analyticalFallback: () -> T
    ): Pair<T, StageExecutionProvenance> {
        var lastError: String? = null
        for (candidate in candidates) {
            try {
                val output = runModel(candidate)
                return output to StageExecutionProvenance(
                    stageName = stageName,
                    usedLocalAi = true,
                    modelId = candidate.entry.id,
                    fallbackReason = null
                )
            } catch (t: Throwable) {
                lastError = "${candidate.entry.id}: ${t.javaClass.simpleName} (${t.message})"
                onRecordModelFailure(candidate.entry.id)
            }
        }
        val fallbackOut = analyticalFallback()
        return fallbackOut to StageExecutionProvenance(
            stageName = stageName,
            usedLocalAi = false,
            modelId = null,
            fallbackReason = lastError ?: "No installed/enabled model for $stageName; used analytical DSP"
        )
    }
}
