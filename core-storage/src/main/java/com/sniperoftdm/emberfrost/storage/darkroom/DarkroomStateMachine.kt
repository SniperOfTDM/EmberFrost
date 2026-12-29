package com.sniperoftdm.emberfrost.storage.darkroom

import com.sniperoftdm.emberfrost.ml.HardwareTier
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketStore

/**
 * A2 Persistent Checkpoint State Machine for the isolated :darkroom process.
 *
 * Persists every stage transition atomically into ScenePacket manifest.json before advancing.
 * If the process is killed mid-job, re-running executeOrResume() skips already-completed
 * stages and resumes cleanly from the exact next incomplete stage while preserving strict
 * resource close/destroy boundaries in finally blocks.
 */
class DarkroomStateMachine(
    private val packetStore: ScenePacketStore,
    private val handlers: DarkroomStageHandlers,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() }
) {

    fun loadCheckpoint(job: DarkroomJobSpec): DarkroomCheckpoint {
        val manifest = packetStore.readManifest(job.packetDir)
        val completed = manifest.completedStages
            .mapNotNull { name -> DarkroomStage.entries.firstOrNull { it.name == name } }
            .toSet()
        return DarkroomCheckpoint(
            sceneId = manifest.sceneId,
            currentStage = DarkroomStage.fromNameOrDefault(manifest.currentStage),
            completedStages = completed,
            attemptCount = manifest.attemptCount,
            lastError = manifest.lastError,
            updatedEpochMs = manifest.updatedEpochMs
        )
    }

    suspend fun executeOrResume(job: DarkroomJobSpec): DarkroomCheckpoint {
        require(job.hardwareTier != HardwareTier.UNSUPPORTED) {
            "Refusing to run Darkroom job on UNSUPPORTED (< 4 GB) hardware tier"
        }

        var checkpoint = loadCheckpoint(job)
        if (checkpoint.isFinished) {
            return checkpoint
        }

        checkpoint = persistCheckpoint(
            job,
            checkpoint.copy(
                attemptCount = checkpoint.attemptCount + 1,
                lastError = null,
                updatedEpochMs = clockEpochMs()
            )
        )

        for (stage in DarkroomStage.entries) {
            if (stage in checkpoint.completedStages) {
                continue
            }

            if (!DarkroomTierPolicy.shouldExecuteStage(stage, job)) {
                checkpoint = persistCheckpoint(
                    job,
                    checkpoint.copy(
                        currentStage = stage,
                        completedStages = checkpoint.completedStages + stage,
                        skippedStages = checkpoint.skippedStages + stage,
                        updatedEpochMs = clockEpochMs()
                    )
                )
                continue
            }

            checkpoint = persistCheckpoint(
                job,
                checkpoint.copy(currentStage = stage, updatedEpochMs = clockEpochMs())
            )

            try {
                runStage(stage, job)
            } catch (t: Throwable) {
                // Guarantee native/EGL/LLM cleanup on mid-stage error before rethrowing
                cleanupAfterFailure(stage, job)
                persistCheckpoint(
                    job,
                    checkpoint.copy(
                        currentStage = stage,
                        lastError = "${stage.name}: ${t.message ?: t::class.simpleName}",
                        updatedEpochMs = clockEpochMs()
                    )
                )
                throw t
            }

            checkpoint = persistCheckpoint(
                job,
                checkpoint.copy(
                    currentStage = stage,
                    completedStages = checkpoint.completedStages + stage,
                    updatedEpochMs = clockEpochMs()
                )
            )
        }

        return checkpoint
    }

    private suspend fun runStage(stage: DarkroomStage, job: DarkroomJobSpec) {
        when (stage) {
            DarkroomStage.CAPTURE -> Unit // Already captured & staged before Darkroom handoff
            DarkroomStage.DRAIN -> handlers.drainCaptureFrames(job)
            DarkroomStage.CAMERA_CLOSED -> handlers.awaitCameraClosed(job)
            DarkroomStage.DEPTH_SEGMENT -> handlers.runDepthAndSegmentation(job)
            DarkroomStage.DEPTH_CLOSED -> handlers.closeDepthAndSegmentation(job)
            DarkroomStage.RENDER -> {
                handlers.runTiledGlRender(job)
                if (job.purgeRawStagingAfterMerge) {
                    packetStore.purgeRawStagingAndRecord(job.packetDir)
                }
            }
            DarkroomStage.EGL_DESTROYED -> handlers.destroyEglContext(job)
            DarkroomStage.LLM_LOAD -> handlers.loadLocalMentorLlm(job)
            DarkroomStage.INFER -> handlers.runMentorInference(job)
            DarkroomStage.LLM_CLOSED -> handlers.closeLocalMentorLlm(job)
            DarkroomStage.EXIT -> Unit
        }
    }

    private suspend fun cleanupAfterFailure(failedStage: DarkroomStage, job: DarkroomJobSpec) {
        when (failedStage) {
            DarkroomStage.DEPTH_SEGMENT -> runCatching { handlers.closeDepthAndSegmentation(job) }
            DarkroomStage.RENDER -> runCatching { handlers.destroyEglContext(job) }
            DarkroomStage.LLM_LOAD, DarkroomStage.INFER -> runCatching { handlers.closeLocalMentorLlm(job) }
            else -> Unit
        }
    }

    private fun persistCheckpoint(job: DarkroomJobSpec, cp: DarkroomCheckpoint): DarkroomCheckpoint {
        val cur = packetStore.readManifest(job.packetDir)
        val updated = cur.copy(
            currentStage = cp.currentStage.name,
            completedStages = cp.completedStages.sortedBy { it.order }.map { it.name },
            attemptCount = cp.attemptCount,
            lastError = cp.lastError,
            updatedEpochMs = cp.updatedEpochMs
        )
        packetStore.writeManifestAtomic(job.packetDir, updated)
        return cp
    }
}
