package com.sniperoftdm.emberfrost.ml.mentor

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A1 Local Multimodal Mentor interface (single lazily loaded instance, AutoCloseable).
 */
interface LocalMultimodalMentor : AutoCloseable {
    val isLoaded: Boolean

    fun streamCritique(
        downscaledJpegBytes: ByteArray,
        telemetry: MentorTelemetryPayload,
        userQuestion: String? = null
    ): Flow<MentorStreamEvent>
}

/**
 * Enforces the A1 single lazily-loaded instance rule across the :darkroom process so two
 * 2.58 GB Gemma 4 E2B instances can never be resident simultaneously.
 */
class LazySingleMentorHolder(
    private val factory: () -> LocalMultimodalMentor
) : AutoCloseable {

    private val mutex = Mutex()
    @Volatile
    private var activeInstance: LocalMultimodalMentor? = null

    val isActive: Boolean get() = activeInstance != null

    suspend fun getOrCreate(): LocalMultimodalMentor = mutex.withLock {
        activeInstance ?: factory().also { activeInstance = it }
    }

    suspend fun release() = mutex.withLock {
        activeInstance?.let { runCatching { it.close() } }
        activeInstance = null
    }

    override fun close() {
        activeInstance?.let { runCatching { it.close() } }
        activeInstance = null
    }
}
