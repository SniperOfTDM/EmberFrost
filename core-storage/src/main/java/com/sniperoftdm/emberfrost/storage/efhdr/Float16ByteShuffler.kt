package com.sniperoftdm.emberfrost.storage.efhdr

/**
 * 2-lane byte shuffle/unshuffle for IEEE-754 float16 (RGB16F) tiles.
 *
 * Groups all high bytes (sign + exponent + top mantissa bits) contiguously and all low bytes
 * contiguously, dramatically improving Zstd and LZ4 compression ratio on HDR linear radiance data.
 */
object Float16ByteShuffler {

    fun shuffle(halfWords: ShortArray): ByteArray {
        val count = halfWords.size
        val out = ByteArray(count * 2)
        for (i in 0 until count) {
            val bits = halfWords[i].toInt()
            out[i] = (bits and 0xFF).toByte()               // Low byte plane
            out[count + i] = ((bits ushr 8) and 0xFF).toByte() // High byte plane (exponents cluster)
        }
        return out
    }

    fun unshuffle(shuffledBytes: ByteArray): ShortArray {
        if (shuffledBytes.size % 2 != 0) {
            throw EfhdrException.InvalidDimensions(
                "Shuffled float16 buffer must have even byte count, got ${shuffledBytes.size}"
            )
        }
        val count = shuffledBytes.size / 2
        val out = ShortArray(count)
        for (i in 0 until count) {
            val lo = shuffledBytes[i].toInt() and 0xFF
            val hi = shuffledBytes[count + i].toInt() and 0xFF
            out[i] = ((hi shl 8) or lo).toShort()
        }
        return out
    }

    fun packUnshuffled(halfWords: ShortArray): ByteArray {
        val out = ByteArray(halfWords.size * 2)
        for (i in halfWords.indices) {
            val bits = halfWords[i].toInt()
            out[i * 2] = (bits and 0xFF).toByte()
            out[i * 2 + 1] = ((bits ushr 8) and 0xFF).toByte()
        }
        return out
    }

    fun unpackUnshuffled(rawBytes: ByteArray): ShortArray {
        if (rawBytes.size % 2 != 0) {
            throw EfhdrException.InvalidDimensions("Unshuffled float16 buffer must have even byte count")
        }
        val count = rawBytes.size / 2
        val out = ShortArray(count)
        for (i in 0 until count) {
            val lo = rawBytes[i * 2].toInt() and 0xFF
            val hi = rawBytes[i * 2 + 1].toInt() and 0xFF
            out[i] = ((hi shl 8) or lo).toShort()
        }
        return out
    }
}
