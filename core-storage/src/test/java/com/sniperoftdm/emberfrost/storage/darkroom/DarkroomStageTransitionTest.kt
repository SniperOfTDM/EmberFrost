package com.sniperoftdm.emberfrost.storage.darkroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DarkroomStageTransitionTest {

    @Test
    fun stageOrder_followsExactSerializedSpecSequence() {
        val expected = listOf(
            DarkroomStage.CAPTURE,
            DarkroomStage.DRAIN,
            DarkroomStage.CAMERA_CLOSED,
            DarkroomStage.DEPTH_SEGMENT,
            DarkroomStage.DEPTH_CLOSED,
            DarkroomStage.RENDER,
            DarkroomStage.EGL_DESTROYED,
            DarkroomStage.LLM_LOAD,
            DarkroomStage.INFER,
            DarkroomStage.LLM_CLOSED,
            DarkroomStage.EXIT
        )
        assertEquals(expected, DarkroomStage.entries.sortedBy { it.order })
        assertEquals(DarkroomStage.CAMERA_CLOSED, DarkroomStage.DRAIN.next())
        assertNull(DarkroomStage.EXIT.next())
    }
}
