package com.sniperoftdm.emberfrost.ml.mentor

/**
 * Builds deterministic, grounded photography critique prompts for A1 Gemma 4 E2B
 * using measured capture telemetry JSON and the downscaled frame.
 */
object MentorPromptBuilder {

    const val SYSTEM_INSTRUCTION =
        "You are EmberFrost's offline photography mentor. Give concise, actionable composition, " +
            "exposure, and lighting advice strictly grounded in the provided image and capture telemetry JSON. " +
            "Never invent unmeasured camera parameters or suggest generative pixel edits."

    fun buildCritiquePrompt(telemetry: MentorTelemetryPayload, userQuestion: String? = null): String {
        val telemetryJson = telemetry.toJsonString()
        val extra = userQuestion?.takeIf { it.isNotBlank() }?.let { "\nPhotographer question: $it" } ?: ""
        return "Capture telemetry JSON:\n$telemetryJson\n" +
            "Provide 3 concise bullet points covering exposure/highlights, horizon/depth composition, " +
            "and lighting/look alignment.$extra"
    }
}
