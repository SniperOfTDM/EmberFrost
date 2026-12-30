package com.sniperoftdm.emberfrost.storage.editor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CustomLutStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun saveAndLoadAtomic_roundTripsRgba16fLutAndRejectsInvalidSizes() {
        CustomLutStore.clearMemoryCache()
        val dir = tempFolder.newFolder("pkt_lut")
        val lutSize = 5
        val lut = ShortArray(lutSize * lutSize * lutSize * 4) { (it and 0x3FFF).toShort() }

        assertFalse(CustomLutStore.isValidLut(1, lut))
        assertFalse(CustomLutStore.isValidLut(5, ShortArray(10)))
        assertTrue(CustomLutStore.isValidLut(5, lut))

        val saved = CustomLutStore.saveToPacketAtomic(dir, "custom_reinhard_5", lutSize, lut)
        assertNotNull(saved)
        assertTrue(saved!!.exists())

        // Clear memory cache so load must read from disk .eflut file
        CustomLutStore.clearMemoryCache()
        assertNull(CustomLutStore.getFromMemory("custom_reinhard_5"))

        val loaded = CustomLutStore.loadFromPacketOrMemory(dir, "custom_reinhard_5")
        assertNotNull(loaded)
        assertEquals(lutSize, loaded!!.first)
        assertArrayEquals(lut, loaded.second)
    }
}
