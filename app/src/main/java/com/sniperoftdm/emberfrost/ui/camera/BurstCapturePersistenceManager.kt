package com.sniperoftdm.emberfrost.ui.camera

import android.content.Context
import com.sniperoftdm.emberfrost.BuildConfig
import com.sniperoftdm.emberfrost.camera.CapturedBurstArtifact
import com.sniperoftdm.emberfrost.storage.editor.EditRecipe
import com.sniperoftdm.emberfrost.storage.editor.ScenePacketRecipeStore
import com.sniperoftdm.emberfrost.storage.export.AndroidMediaStorePublisher
import com.sniperoftdm.emberfrost.storage.export.ExportFormat
import com.sniperoftdm.emberfrost.storage.export.HybridExportOptions
import com.sniperoftdm.emberfrost.storage.export.HybridPhotoExporter
import com.sniperoftdm.emberfrost.storage.integrity.AndroidKeystoreIntegrityKeyProvider
import com.sniperoftdm.emberfrost.storage.integrity.CaptureIntegrityProofService
import com.sniperoftdm.emberfrost.storage.integrity.CaptureMetadataForProof
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketStore
import com.sniperoftdm.emberfrost.storage.packet.SceneTelemetryRecord
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

data class SavedCaptureResult(
    val sceneId: String,
    val summaryMessage: String,
    val savedJpegPath: String?,
    val savedDngPath: String?,
    val publishedToGallery: Boolean
)

/**
 * End-to-end capture persistence pipeline saving every Camera2 shutter capture into:
 *   1. An atomic A4 ScenePacket bundle (manifest.json, telemetry.json, edit_recipe.json, export_final.jpg / .dng)
 *   2. Hardware-backed P1 ECDSA P-256 + C2PA JUMBF APP11 proof inside the JPEG
 *   3. Android MediaStore (DCIM/EmberFrost/) so photos appear immediately in the system gallery & Vault
 */
object BurstCapturePersistenceManager {

    private val UTC_FMT = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC)

    fun persistCapture(
        context: Context,
        packetStore: ScenePacketStore,
        artifact: CapturedBurstArtifact,
        preferredFormat: ExportFormat,
        embedC2paProof: Boolean,
        publishToGallery: Boolean,
        activeLutId: String? = null,
        activeLutStrength: Float = 0.0f
    ): SavedCaptureResult {
        val shortUid = UUID.randomUUID().toString().replace("-", "").take(6)
        val sceneId = "${artifact.mode.shortLabel.lowercase(Locale.US).replace("-", "")}_${artifact.utcEpochMs % 100000}_$shortUid"

        val telemetry = SceneTelemetryRecord(
            sceneId = sceneId,
            cameraId = artifact.lensProfile.cameraId,
            captureUtcIso = UTC_FMT.format(Instant.ofEpochMilli(artifact.utcEpochMs)),
            widthPx = artifact.widthPx,
            heightPx = artifact.heightPx,
            frameCount = artifact.frameCount,
            exposureTimesNs = artifact.exposureTimesNs,
            isos = artifact.isos,
            focusDistancesDiopters = artifact.focusDistancesDiopters,
            gyroVarianceRad2PerSec2 = 0.0002,
            tiltDeg = artifact.tiltDeg,
            backlightEv = 0.0,
            clippedPct = 0.0,
            lookMatchPct = 100.0,
            softwareVersion = BuildConfig.VERSION_NAME,
            integrityProofJson = if (embedC2paProof) "embedded_c2pa_app11" else null
        )

        val packetDir = packetStore.createPacketAtomic(sceneId, telemetry, nowEpochMs = artifact.utcEpochMs)
        val initialRecipe = EditRecipe(
            lutAssetId = activeLutId?.takeIf { it != "native" },
            lutStrength = if (activeLutId != null && activeLutId != "native") activeLutStrength else 0.0f
        )
        ScenePacketRecipeStore.saveAtomic(packetDir, initialRecipe)

        val jpeg = artifact.jpegBytes
        val dng = artifact.dngBytes
        val hasJpeg = jpeg != null && jpeg.size >= 4
        val hasDng = dng != null && dng.isNotEmpty()

        val effectiveFormat = when {
            preferredFormat == ExportFormat.HYBRID_DNG_AND_JPEG && hasJpeg && hasDng -> ExportFormat.HYBRID_DNG_AND_JPEG
            preferredFormat == ExportFormat.RAW_DNG && hasDng -> ExportFormat.RAW_DNG
            hasJpeg -> ExportFormat.JPEG_C2PA
            hasDng -> ExportFormat.RAW_DNG
            else -> throw IllegalStateException("Camera returned neither JPEG nor DNG bytes")
        }

        val proofService = if (embedC2paProof) {
            runCatching { CaptureIntegrityProofService(AndroidKeystoreIntegrityKeyProvider()) }.getOrNull()
        } else null

        val exporter = HybridPhotoExporter(
            integrityService = proofService,
            mediaStorePublisher = if (publishToGallery) AndroidMediaStorePublisher(context) else null
        )

        val exportResult = exporter.export(
            packetDir = packetDir,
            sceneId = sceneId,
            options = HybridExportOptions(
                format = effectiveFormat,
                embedIntegrityProof = embedC2paProof && proofService != null,
                publishToSystemGallery = publishToGallery
            ),
            jpegBytes = artifact.jpegBytes,
            rawDngBytes = artifact.dngBytes,
            captureMetadata = CaptureMetadataForProof(
                frameCount = artifact.frameCount,
                perFrameExposureNs = artifact.exposureTimesNs,
                perFrameIso = artifact.isos,
                perFrameFocusDiopters = artifact.focusDistancesDiopters,
                gyroVarianceRad2PerSec2 = 0.0002,
                softwareVersion = BuildConfig.VERSION_NAME
            ),
            recipe = initialRecipe,
            captureModeTag = artifact.mode.shortLabel,
            utcEpochMs = artifact.utcEpochMs
        )

        val savedParts = buildList {
            if (exportResult.localJpegFile != null) add(if (exportResult.signedProof != null) "JPEG+C2PA" else "JPEG")
            if (exportResult.localDngFile != null) add("16-bit DNG")
        }
        val galleryTag = if (exportResult.galleryJpegEntry != null || exportResult.galleryDngEntry != null) {
            " → DCIM/EmberFrost"
        } else ""

        return SavedCaptureResult(
            sceneId = sceneId,
            summaryMessage = "Saved ${savedParts.joinToString(" + ")}$galleryTag",
            savedJpegPath = exportResult.localJpegFile?.absolutePath,
            savedDngPath = exportResult.localDngFile?.absolutePath,
            publishedToGallery = exportResult.galleryJpegEntry != null || exportResult.galleryDngEntry != null
        )
    }
}
