package com.sniperoftdm.emberfrost.storage.editor

import com.sniperoftdm.emberfrost.storage.packet.AtomicFileWriter
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

/**
 * Persists and caches baked 33³ OKLab Reinhard Look DNA RGBA16F LUTs produced by
 * `EmberfrostNative.bakeReinhardLutRgba16f` so Darkroom preview, TiledDarkroomStageHandlers,
 * and full-res export actually apply the baked LUT instead of discarding it.
 */
object CustomLutStore {

    private const val MAGIC = 0x45464C54 // "EFLT"
    private const val CUSTOM_LUT_FILENAME = "custom_look_lut.eflut"

    private val memoryCache = ConcurrentHashMap<String, Pair<Int, ShortArray>>()

    fun isValidLut(lutSize: Int, rgba16f: ShortArray): Boolean {
        if (lutSize !in 2..65) return false
        val expected = lutSize.toLong() * lutSize.toLong() * lutSize.toLong() * 4L
        return rgba16f.size.toLong() == expected
    }

    fun putInMemory(lutId: String, lutSize: Int, rgba16f: ShortArray): Boolean {
        if (!isValidLut(lutSize, rgba16f)) return false
        memoryCache[lutId] = lutSize to rgba16f.copyOf()
        return true
    }

    fun getFromMemory(lutId: String): Pair<Int, ShortArray>? = memoryCache[lutId]

    fun saveToPacketAtomic(packetDir: File, lutId: String, lutSize: Int, rgba16f: ShortArray): File? {
        if (!isValidLut(lutSize, rgba16f)) return null
        putInMemory(lutId, lutSize, rgba16f)
        val outFile = File(packetDir, CUSTOM_LUT_FILENAME)
        val buf = ByteBuffer.allocate(8 + rgba16f.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(MAGIC)
        buf.putInt(lutSize)
        for (s in rgba16f) buf.putShort(s)
        AtomicFileWriter.writeBytesAtomic(outFile, buf.array())
        return outFile
    }

    fun loadFromPacketOrMemory(packetDir: File?, lutId: String): Pair<Int, ShortArray>? {
        memoryCache[lutId]?.let { return it }
        if (packetDir == null) return null
        val file = File(packetDir, CUSTOM_LUT_FILENAME)
        if (!file.exists() || file.length() < 8L) return null
        val bytes = file.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (buf.int != MAGIC) return null
        val size = buf.int
        val count = size * size * size * 4
        if (size !in 2..65 || bytes.size != 8 + count * 2) return null
        val shorts = ShortArray(count) { buf.short }
        val pair = size to shorts
        memoryCache[lutId] = pair
        return pair
    }

    fun clearMemoryCache() {
        memoryCache.clear()
    }
}
