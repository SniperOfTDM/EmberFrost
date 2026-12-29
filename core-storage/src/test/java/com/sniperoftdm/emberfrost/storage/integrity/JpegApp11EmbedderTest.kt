package com.sniperoftdm.emberfrost.storage.integrity

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class JpegApp11EmbedderTest {

    @Test
    fun embedAndExtract_roundTripsC2paJumbfInsideJpegApp11() {
        // Minimal valid JPEG skeleton: SOI (FFD8) + SOS (FFDA) + dummy scan + EOI (FFD9)
        val minimalJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),
            0xFF.toByte(), 0xDA.toByte(),
            0x00, 0x04, 0x11, 0x22,
            0xFF.toByte(), 0xD9.toByte()
        )
        val jumbf = C2paJumbfBoxCodec.encode("""{"proof":"ok"}""")
        val embedded = JpegApp11Embedder.embedSingleSegment(minimalJpeg, jumbf)

        val extracted = JpegApp11Embedder.extractJumbfBox(embedded)
        assertNotNull(extracted)
        assertArrayEquals(jumbf, extracted)
    }
}
