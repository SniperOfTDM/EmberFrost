package com.sniperoftdm.emberfrost.storage.darkroom

/**
 * A2 Serialized :darkroom Lifecycle State Machine Stages.
 *
 * Exact resource-isolated order:
 *   CAPTURE -> DRAIN -> CAMERA_CLOSED (await CameraDevice.onClosed)
 *   -> DEPTH_SEGMENT -> DEPTH_CLOSED (close ML interpreters)
 *   -> RENDER -> EGL_DESTROYED (destroy EGL context before LLM)
 *   -> LLM_LOAD -> INFER -> LLM_CLOSED (close Gemma engine) -> EXIT
 */
enum class DarkroomStage(val order: Int) {
    CAPTURE(0),
    DRAIN(1),
    CAMERA_CLOSED(2),
    DEPTH_SEGMENT(3),
    DEPTH_CLOSED(4),
    RENDER(5),
    EGL_DESTROYED(6),
    LLM_LOAD(7),
    INFER(8),
    LLM_CLOSED(9),
    EXIT(10);

    fun next(): DarkroomStage? = entries.firstOrNull { it.order == this.order + 1 }

    companion object {
        fun fromNameOrDefault(name: String): DarkroomStage =
            entries.firstOrNull { it.name == name } ?: CAPTURE
    }
}
