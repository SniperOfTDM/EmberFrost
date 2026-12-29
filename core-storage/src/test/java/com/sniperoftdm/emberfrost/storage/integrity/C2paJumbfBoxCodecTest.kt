package com.sniperoftdm.emberfrost.storage.integrity

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class C2paJumbfBoxCodecTest {

    @Test
    fun encodeAndDecode_preservesC2paUuidLabelAndJsonPayload() {
        val payload = """{"trustLevel":"HARDWARE_BACKED","imageSha256":"abc123"}"""
        val box = C2paJumbfBoxCodec.encode(payload)
        val parsed = C2paJumbfBoxCodec.decode(box)

        assertArrayEquals(C2paJumbfConstants.C2PA_MANIFEST_UUID, parsed.uuid)
        assertEquals(C2paJumbfConstants.DEFAULT_LABEL, parsed.label)
        assertEquals(payload, parsed.jsonPayloadUtf8)
    }
}
