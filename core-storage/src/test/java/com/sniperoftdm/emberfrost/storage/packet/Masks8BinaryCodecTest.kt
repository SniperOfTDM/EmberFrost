package com.sniperoftdm.emberfrost.storage.packet

import org.junit.Assert.assertEquals
import org.junit.Test

class Masks8BinaryCodecTest {

    @Test
    fun encodeAndDecode_roundTripsAllFiveSemanticChannels() {
        val w = 16
        val h = 12
        val n = w * h
        val masks = DecodedSemanticMasks(
            width = w,
            height = h,
            sky = FloatArray(n) { 0.9f },
            water = FloatArray(n) { 0.1f },
            skin = FloatArray(n) { 0.25f },
            foliage = FloatArray(n) { 0.6f },
            structure = FloatArray(n) { 0.4f }
        )
        val encoded = Masks8BinaryCodec.encode(masks)
        val decoded = Masks8BinaryCodec.decode(encoded)

        assertEquals(w, decoded.width)
        assertEquals(h, decoded.height)
        assertEquals(0.9f, decoded.sky[0], 0.01f)
        assertEquals(0.1f, decoded.water[0], 0.01f)
        assertEquals(0.25f, decoded.skin[0], 0.01f)
        assertEquals(0.6f, decoded.foliage[0], 0.01f)
        assertEquals(0.4f, decoded.structure[0], 0.01f)
    }
}
