package com.sniperoftdm.emberfrost.storage.integrity

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class ParsedC2paJumbfBox(
    val uuid: ByteArray,
    val label: String,
    val jsonPayloadUtf8: String
)

/**
 * P1 C2PA JUMBF Superbox Encoder & Parser (ISO/IEC 19566-5).
 *
 * Structure:
 *   [jumb superbox]
 *     [jumd description box: 16-byte C2PA UUID + toggles(1B) + null-terminated UTF-8 label]
 *     [json content box: UTF-8 serialized SignedCaptureIntegrityProof JSON]
 */
object C2paJumbfBoxCodec {

    private const val TOGGLE_REQUESTABLE_AND_LABEL = 0x03.toByte()

    fun encode(jsonPayloadUtf8: String, label: String = C2paJumbfConstants.DEFAULT_LABEL): ByteArray {
        val labelBytes = (label + "\u0000").toByteArray(Charsets.UTF_8)
        val jumdPayloadLen = 16 + 1 + labelBytes.size
        val jumdTotalLen = 8 + jumdPayloadLen

        val jsonBytes = jsonPayloadUtf8.toByteArray(Charsets.UTF_8)
        val jsonTotalLen = 8 + jsonBytes.size

        val superTotalLen = 8 + jumdTotalLen + jsonTotalLen
        val buf = ByteBuffer.allocate(superTotalLen).order(ByteOrder.BIG_ENDIAN)

        // Outer 'jumb' box
        buf.putInt(superTotalLen)
        buf.putInt(C2paJumbfConstants.BOX_JUMB)

        // Inner 'jumd' box
        buf.putInt(jumdTotalLen)
        buf.putInt(C2paJumbfConstants.BOX_JUMD)
        buf.put(C2paJumbfConstants.C2PA_MANIFEST_UUID)
        buf.put(TOGGLE_REQUESTABLE_AND_LABEL)
        buf.put(labelBytes)

        // Inner 'json' box
        buf.putInt(jsonTotalLen)
        buf.putInt(C2paJumbfConstants.BOX_JSON)
        buf.put(jsonBytes)

        return buf.array()
    }

    fun decode(bytes: ByteArray): ParsedC2paJumbfBox {
        require(bytes.size >= 33) { "JUMBF box truncated" }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)

        val superLen = buf.int
        val superType = buf.int
        require(superType == C2paJumbfConstants.BOX_JUMB) { "Expected 'jumb' superbox" }
        require(superLen == bytes.size) { "JUMBF length $superLen != actual ${bytes.size}" }

        // Read 'jumd'
        val jumdLen = buf.int
        val jumdType = buf.int
        require(jumdType == C2paJumbfConstants.BOX_JUMD) { "Expected 'jumd' description box" }
        require(jumdLen >= 26 && 8 + jumdLen < superLen) { "Invalid jumd box length: $jumdLen" }

        val uuid = ByteArray(16)
        buf.get(uuid)
        require(uuid.contentEquals(C2paJumbfConstants.C2PA_MANIFEST_UUID)) { "UUID is not C2PA manifest UUID" }

        val toggles = buf.get()
        val labelLen = jumdLen - 8 - 16 - 1
        val labelBytes = ByteArray(labelLen)
        buf.get(labelBytes)
        val label = if ((toggles.toInt() and 0x02) != 0 && labelBytes.isNotEmpty()) {
            val end = labelBytes.indexOf(0.toByte()).let { if (it < 0) labelBytes.size else it }
            String(labelBytes, 0, end, Charsets.UTF_8)
        } else {
            ""
        }

        // Read 'json'
        val jsonBoxLen = buf.int
        val jsonBoxType = buf.int
        require(jsonBoxType == C2paJumbfConstants.BOX_JSON) { "Expected 'json' content box" }
        val payloadLen = jsonBoxLen - 8
        require(payloadLen >= 0 && buf.remaining() >= payloadLen) { "Invalid json box length: $jsonBoxLen" }
        val jsonBytes = ByteArray(payloadLen)
        buf.get(jsonBytes)

        return ParsedC2paJumbfBox(uuid, label, String(jsonBytes, Charsets.UTF_8))
    }
}
