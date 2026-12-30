package com.sniperoftdm.emberfrost.storage.packet

import java.io.File

/**
 * A4 Non-Destructive ScenePacket directory bundle layout constants.
 */
object ScenePacketPaths {
    const val MANIFEST_JSON = "manifest.json"
    const val LINEAR_HDR_EFHDR = "linear_hdr.efhdr"
    const val DEPTH16_BIN = "depth16.bin"
    const val MASKS_BIN = "masks.bin"
    const val TELEMETRY_JSON = "telemetry.json"
    const val RAW_STAGING_DIR = "raw_staging"
    const val EDIT_RECIPE_JSON = "edit_recipe.json"
    const val SOURCE_ORIGINAL_JPG = "source_original.jpg"
    const val RENDERED_EXPORT_JPG = "export_rendered.jpg"
    const val FINAL_EXPORT_JPG = "export_final.jpg"
    const val FINAL_EXPORT_DNG = "export_final.dng"

    fun manifestFile(packetDir: File) = File(packetDir, MANIFEST_JSON)
    fun linearHdrFile(packetDir: File) = File(packetDir, LINEAR_HDR_EFHDR)
    fun depth16File(packetDir: File) = File(packetDir, DEPTH16_BIN)
    fun masksFile(packetDir: File) = File(packetDir, MASKS_BIN)
    fun telemetryFile(packetDir: File) = File(packetDir, TELEMETRY_JSON)
    fun rawStagingDir(packetDir: File) = File(packetDir, RAW_STAGING_DIR)
    fun editRecipeFile(packetDir: File) = File(packetDir, EDIT_RECIPE_JSON)
    fun sourceOriginalJpgFile(packetDir: File) = File(packetDir, SOURCE_ORIGINAL_JPG)
    fun renderedExportJpgFile(packetDir: File) = File(packetDir, RENDERED_EXPORT_JPG)
    fun exportJpgFile(packetDir: File) = File(packetDir, FINAL_EXPORT_JPG)
    fun exportDngFile(packetDir: File) = File(packetDir, FINAL_EXPORT_DNG)
}
