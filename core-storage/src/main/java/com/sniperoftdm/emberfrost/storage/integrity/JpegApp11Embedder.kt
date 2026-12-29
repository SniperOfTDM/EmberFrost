package com.sniperoftdm.emberfrost.storage.integrity

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Embeds and extracts C2PA JUMBF superboxes inside JPEG APP11 (0xFFEB) marker segments
 * immediately following SOI (0xFFD8), leaving image entropy scan data untouched.
 */
object JpegApp11Embedder {

    private const val MAX_SINGLE_SEGMENT_PAYLOAD = 60_000

    fun embedSingleSegment(jpegBytes: ByteArray, jumbfBox: ByteArray): ByteArray {
        require(jpegBytes.size >= 4) { "Invalid JPEG stream" }
        require(
            (jpegBytes[0].toInt() and 0xFF) == 0xFF &&
                (jpegBytes[1].toInt() and 0xFF) == 0xD8
        ) { "Stream does not start with JPEG SOI (0xFFD8)" }
        require(jumbfBox.size <= MAX_SINGLE_SEGMENT_PAYLOAD) {
            "JUMBF payload ${jumbfBox.size} exceeds single APP11 segment limit"
        }

        // APP11 segment header: marker(2) + length(2) + CI 'JP'(2) + En(2) + Z(4) + jumbfBox
        val segmentLengthField = 2 + 2 + 2 + 4 + jumbfBox.size
        val header = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN).apply {
            putShort(C2paJumbfConstants.JPEG_APP11_MARKER.toShort())
            putShort(segmentLengthField.toShort())
            putShort(C2paJumbfConstants.JPEG_XT_COMMON_ID)
            putShort(1) // Box instance En = 1
            putInt(1)   // Packet sequence Z = 1
        }.array()

        val out = ByteArrayOutputStream(jpegBytes.size + header.size + jumbfBox.size)
        out.write(jpegBytes, 0, 2) // SOI
        out.write(header)
        out.write(jumbfBox)
        out.write(jpegBytes, 2, jpegBytes.size - 2)
        return out.toByteArray()
    }

    fun extractJumbfBox(jpegBytes: ByteArray): ByteArray? {
        if (jpegBytes.size < 4) return null
        if ((jpegBytes[0].toInt() and 0xFF) != 0xFF || (jpegBytes[1].toInt() and 0xFF) != 0xD8) return null

        var pos = 2
        while (pos + 4 <= jpegBytes.size) {
            if ((jpegBytes[pos].toInt() and 0xFF) != 0xFF) break
            val marker = ((jpegBytes[pos].toInt() and 0xFF) shl 8) or (jpegBytes[pos + 1].toInt() and 0xFF)
            pos += 2
            if (marker == 0xFFDA || marker == 0xFFD9) break // Start of Scan or EOI

            val segLen = ((jpegBytes[pos].toInt() and 0xFF) shl 8) or (jpegBytes[pos + 1].toInt() and 0xFF)
            if (segLen < 2 || pos + segLen > jpegBytes.size) break

            if (marker == C2paJumbfConstants.JPEG_APP11_MARKER && segLen >= 10) {
                val ci = ((jpegBytes[pos + 2].toInt() and 0xFF) shl 8) or (jpegBytes[pos + 3].toInt() and 0xFF)
                if (ci == C2paJumbfConstants.JPEG_XT_COMMON_ID.toInt()) {
                    val payloadStart = pos + 10
                    val payloadLen = segLen - 10
                    return jpegBytes.copyOfRange(payloadStart, payloadStart + payloadLen)
                }
            }
            pos += segLen
        }
        return null
    }

    /**
     * Removes the first C2PA JPEG-XT ('JP') APP11 segment to recover the exact unsigned
     * JPEG byte stream for cryptographic SHA-256 + ECDSA verification.
     */
    fun stripApp11JumbfSegment(jpegBytes: ByteArray): ByteArray {
        if (jpegBytes.size < 4) return jpegBytes
        if ((jpegBytes[0].toInt() and 0xFF) != 0xFF || (jpegBytes[1].toInt() and 0xFF) != 0xD8) return jpegBytes

        var pos = 2
        while (pos + 4 <= jpegBytes.size) {
            if ((jpegBytes[pos].toInt() and 0xFF) != 0xFF) break
            val markerStart = pos
            val marker = ((jpegBytes[pos].toInt() and 0xFF) shl 8) or (jpegBytes[pos + 1].toInt() and 0xFF)
            pos += 2
            if (marker == 0xFFDA || marker == 0xFFD9) break

            val segLen = ((jpegBytes[pos].toInt() and 0xFF) shl 8) or (jpegBytes[pos + 1].toInt() and 0xFF)
            if (segLen < 2 || pos + segLen > jpegBytes.size) break

            if (marker == C2paJumbfConstants.JPEG_APP11_MARKER && segLen >= 10) {
                val ci = ((jpegBytes[pos + 2].toInt() and 0xFF) shl 8) or (jpegBytes[pos + 3].toInt() and 0xFF)
                if (ci == C2paJumbfConstants.JPEG_XT_COMMON_ID.toInt()) {
                    val segEnd = pos + segLen
                    val out = ByteArrayOutputStream(jpegBytes.size - (segEnd - markerStart))
                    out.write(jpegBytes, 0, markerStart)
                    out.write(jpegBytes, segEnd, jpegBytes.size - segEnd)
                    return out.toByteArray()
                }
            }
            pos += segLen
        }
        return jpegBytes
    }
}
