package com.sniperoftdm.emberfrost.storage.efhdr

import java.util.zip.CRC32

/**
 * CRC-32 helper used to guard both .efhdr headers and individual compressed tile payloads.
 */
object Crc32Util {
    fun compute(data: ByteArray, offset: Int = 0, length: Int = data.size): Int {
        val crc = CRC32()
        crc.update(data, offset, length)
        return crc.value.toInt()
    }
}
