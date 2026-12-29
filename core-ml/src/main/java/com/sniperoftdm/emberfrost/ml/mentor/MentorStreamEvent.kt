package com.sniperoftdm.emberfrost.ml.mentor

/**
 * Streaming output events emitted by A1 Local Multimodal Mentor.
 */
sealed class MentorStreamEvent {
    data object LoadingModel : MentorStreamEvent()
    data class TokenChunk(val text: String) : MentorStreamEvent()
    data class Completed(val fullText: String, val benchmark: MentorBenchmarkMetrics) : MentorStreamEvent()
    data class Error(val message: String, val cause: Throwable? = null) : MentorStreamEvent()
}
