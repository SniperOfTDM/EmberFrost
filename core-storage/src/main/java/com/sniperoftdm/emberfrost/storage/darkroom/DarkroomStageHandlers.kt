package com.sniperoftdm.emberfrost.storage.darkroom

/**
 * Suspending stage hooks injected into DarkroomStateMachine.
 * Explicit close/destroy hooks guarantee Camera2, Depth/Seg interpreters, EGL context,
 * and Gemma 4 E2B weights never overlap in RAM.
 */
interface DarkroomStageHandlers {
    suspend fun drainCaptureFrames(job: DarkroomJobSpec) {}
    suspend fun awaitCameraClosed(job: DarkroomJobSpec) {}
    suspend fun runDepthAndSegmentation(job: DarkroomJobSpec) {}
    suspend fun closeDepthAndSegmentation(job: DarkroomJobSpec) {}
    suspend fun runTiledGlRender(job: DarkroomJobSpec) {}
    suspend fun destroyEglContext(job: DarkroomJobSpec) {}
    suspend fun loadLocalMentorLlm(job: DarkroomJobSpec) {}
    suspend fun runMentorInference(job: DarkroomJobSpec) {}
    suspend fun closeLocalMentorLlm(job: DarkroomJobSpec) {}
}
