package com.sniperoftdm.emberfrost.storage.handoff

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class EmberfrostHandoffContractTest {

    @Test
    fun payloadRoundTrip_andForwardCompatibilityWithUnknownFields() {
        val payload = StudioHandoffPayload(
            contractVersion = EmberfrostHandoffContract.CONTRACT_VERSION,
            packetSchemaVersion = 2,
            mediaType = HandoffMediaType.PHOTO_SCENE_PACKET,
            sceneId = "scene_20270102_201000",
            captureMode = "NIGHT_STACK",
            displayTitle = "Night Stack 12F",
            hasLinearHdr = true,
            hasDngSource = true,
            evBracketSteps = listOf(-2.0f, 0.0f, 1.5f)
        )
        val encoded = EmberfrostHandoffContract.encodePayload(payload)
        val decoded = EmberfrostHandoffContract.decodePayload(encoded)
        assertEquals(payload, decoded)

        // Simulate a newer Camera app sending extra JSON fields to an older Studio app
        val futureJson = """
            {
              "contractVersion": 2,
              "packetSchemaVersion": 3,
              "mediaType": "RAW_DNG",
              "sceneId": "future_scene_01",
              "captureMode": "PRO_BAYER",
              "futureCameraMatrix": [1.0, 0.0, 0.0]
            }
        """.trimIndent()
        val futureDecoded = EmberfrostHandoffContract.decodePayload(futureJson)
        assertNotNull(futureDecoded)
        assertEquals("future_scene_01", futureDecoded?.sceneId)
        assertEquals(HandoffMediaType.RAW_DNG, futureDecoded?.mediaType)

        assertNull(EmberfrostHandoffContract.decodePayload("not-json"))
        assertNull(EmberfrostHandoffContract.decodePayload(""))
    }
}
