package com.sniperoftdm.emberfrost.ml.mentor

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMultimodalMentorLifecycleTest {

    @Test
    fun lazySingleMentorHolder_enforcesSingleInstanceAndCleanClose() = runBlocking {
        var creations = 0
        var closes = 0
        val holder = LazySingleMentorHolder {
            creations++
            object : LocalMultimodalMentor {
                override var isLoaded: Boolean = true
                override fun streamCritique(
                    downscaledJpegBytes: ByteArray,
                    telemetry: MentorTelemetryPayload,
                    userQuestion: String?
                ): Flow<MentorStreamEvent> = flowOf(MentorStreamEvent.TokenChunk("ok"))
                override fun close() {
                    isLoaded = false
                    closes++
                }
            }
        }

        assertFalse(holder.isActive)
        val a = holder.getOrCreate()
        val b = holder.getOrCreate()
        assertSame(a, b)
        assertEquals(1, creations)
        assertTrue(holder.isActive)

        holder.release()
        assertFalse(holder.isActive)
        assertEquals(1, closes)
    }
}
