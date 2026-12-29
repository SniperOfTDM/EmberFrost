package com.sniperoftdm.emberfrost.storage.integrity

/**
 * ISO/IEC 19566-5 JUMBF & C2PA manifest box constants for P1 compatibility evaluation.
 */
object C2paJumbfConstants {
    const val BOX_JUMB: Int = 0x6A756D62 // 'jumb' JUMBF superbox
    const val BOX_JUMD: Int = 0x6A756D64 // 'jumd' JUMBF description box
    const val BOX_JSON: Int = 0x6A736F6E // 'json' JUMBF JSON content box

    // Official C2PA Manifest Store UUID: 63327061-0011-0010-8000-00aa00389b71 ("c2pa")
    val C2PA_MANIFEST_UUID: ByteArray = byteArrayOf(
        0x63, 0x32, 0x70, 0x61, 0x00, 0x11, 0x00, 0x10,
        0x80.toByte(), 0x00, 0x00, 0xAA.toByte(), 0x00, 0x38, 0x9B.toByte(), 0x71
    )

    const val DEFAULT_LABEL = "c2pa.emberfrost.integrity"
    const val JPEG_SOI_MARKER: Int = 0xFFD8
    const val JPEG_APP11_MARKER: Int = 0xFFEB
    const val JPEG_XT_COMMON_ID: Short = 0x4A50 // 'JP' JPEG XT Box identifier
}
