package com.sniperoftdm.emberfrost.storage.export

import android.content.ContentValues
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.media.Image
import android.net.Uri
import android.provider.MediaStore
import com.sniperoftdm.emberfrost.storage.editor.EditRecipe
import com.sniperoftdm.emberfrost.storage.integrity.C2paJumbfBoxCodec
import com.sniperoftdm.emberfrost.storage.integrity.CaptureIntegrityProofService
import com.sniperoftdm.emberfrost.storage.integrity.CaptureMetadataForProof
import com.sniperoftdm.emberfrost.storage.integrity.JpegApp11Embedder
import com.sniperoftdm.emberfrost.storage.integrity.SignedCaptureIntegrityProof
import com.sniperoftdm.emberfrost.storage.integrity.TrustLevel
import com.sniperoftdm.emberfrost.storage.packet.AtomicFileWriter
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketPaths
import com.sniperoftdm.emberfrost.storage.packet.Sha256Hasher
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ExportFormat(val displayName: String, val subtitle: String) {
    JPEG_C2PA("JPEG + C2PA", "AgX sRGB JPEG with embedded P1 proof"),
    RAW_DNG("RAW DNG", "16-bit uncompressed linear Adobe DNG"),
    HYBRID_DNG_AND_JPEG("Hybrid DNG + JPEG", "Exports both RAW DNG and graded JPEG simultaneously")
}

enum class ExportColorSpace(val label: String) {
    SRGB("sRGB IEC61966-2.1"),
    DISPLAY_P3("Display P3")
}

data class HybridExportOptions(
    val format: ExportFormat = ExportFormat.HYBRID_DNG_AND_JPEG,
    val jpegQuality: Int = 95,
    val colorSpace: ExportColorSpace = ExportColorSpace.SRGB,
    val embedIntegrityProof: Boolean = true,
    val publishToSystemGallery: Boolean = true,
    val relativeGalleryPath: String = DEFAULT_GALLERY_PATH,
    val renderedThroughDarkroomGraph: Boolean = false
) {
    companion object {
        const val DEFAULT_GALLERY_PATH = "DCIM/EmberFrost"
    }
}

data class PublishedMediaEntry(
    val displayName: String,
    val mimeType: String,
    val contentUriString: String,
    val byteCount: Long
)

data class HybridExportResult(
    val format: ExportFormat,
    val localJpegFile: File? = null,
    val localDngFile: File? = null,
    val galleryJpegEntry: PublishedMediaEntry? = null,
    val galleryDngEntry: PublishedMediaEntry? = null,
    val signedProof: SignedCaptureIntegrityProof? = null,
    val jpegSha256Hex: String? = null,
    val dngSha256Hex: String? = null,
    val wasGraphRendered: Boolean = false
)

data class ExportedJpegVerificationReport(
    val hasEmbeddedProof: Boolean,
    val isCryptographicallyValid: Boolean,
    val trustLevel: TrustLevel?,
    val trustWarnings: List<String>,
    val proof: SignedCaptureIntegrityProof?,
    val failureReason: String? = null
)

/**
 * Abstraction for publishing exported photos into Android's MediaStore so they appear immediately
 * in the system gallery (DCIM/EmberFrost) while keeping export logic 100% JVM unit-testable.
 */
interface MediaStorePublisher {
    fun publishImage(
        displayName: String,
        mimeType: String,
        relativePath: String,
        bytes: ByteArray,
        dateTakenEpochMs: Long
    ): PublishedMediaEntry?
}

/**
 * Android API 29+ Scoped-Storage MediaStore publisher using IS_PENDING atomic visibility.
 * Requires zero WRITE_EXTERNAL_STORAGE runtime permissions on Android 10+.
 */
class AndroidMediaStorePublisher(
    private val context: Context
) : MediaStorePublisher {

    override fun publishImage(
        displayName: String,
        mimeType: String,
        relativePath: String,
        bytes: ByteArray,
        dateTakenEpochMs: Long
    ): PublishedMediaEntry? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Images.Media.DATE_TAKEN, dateTakenEpochMs)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val uri: Uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: throw IllegalStateException("Unable to open MediaStore output stream for $uri")

            val doneValues = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, doneValues, null, null)
            PublishedMediaEntry(
                displayName = displayName,
                mimeType = mimeType,
                contentUriString = uri.toString(),
                byteCount = bytes.size.toLong()
            )
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    /**
     * Checks whether a video with the exact displayName already exists in Android MediaStore.Video
     * (so bulk "Save All to Gallery" exports are idempotent and never create duplicates).
     */
    fun isVideoAlreadyInGallery(
        displayName: String,
        relativePath: String = HybridExportOptions.DEFAULT_GALLERY_PATH
    ): Boolean {
        val resolver = context.contentResolver
        val normalizedRel = if (relativePath.endsWith("/")) relativePath else "$relativePath/"
        val projection = arrayOf(MediaStore.Video.Media._ID)
        val selection = "${MediaStore.Video.Media.DISPLAY_NAME} = ? AND ${MediaStore.Video.Media.RELATIVE_PATH} = ?"
        val args = arrayOf(displayName, normalizedRel)
        return runCatching {
            resolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, projection, selection, args, null)?.use { c ->
                c.moveToFirst()
            } ?: false
        }.getOrDefault(false)
    }

    /**
     * Streams a finalized MP4/MOV video file into Android MediaStore.Video (`DCIM/EmberFrost`)
     * using atomic `IS_PENDING` visibility and a 256 KB copy buffer (safe for multi-GB 4K clips).
     */
    fun publishVideoFile(
        sourceFile: File,
        displayName: String = sourceFile.name,
        mimeType: String = "video/mp4",
        relativePath: String = HybridExportOptions.DEFAULT_GALLERY_PATH,
        dateTakenEpochMs: Long = System.currentTimeMillis()
    ): PublishedMediaEntry? {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return null
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, mimeType)
            put(MediaStore.Video.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Video.Media.DATE_TAKEN, dateTakenEpochMs)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }

        val uri: Uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            var copied = 0L
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        copied += n
                    }
                    out.flush()
                }
            } ?: throw IllegalStateException("Unable to open MediaStore video stream for $uri")

            val doneValues = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            resolver.update(uri, doneValues, null, null)
            PublishedMediaEntry(
                displayName = displayName,
                mimeType = mimeType,
                contentUriString = uri.toString(),
                byteCount = copied
            )
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }
}

/**
 * Bridges Camera2 RAW_SENSOR frames + CameraCharacteristics + TotalCaptureResult into compliant
 * 16-bit Adobe DNG byte streams via Android's built-in DngCreator.
 */
object AndroidDngCaptureWriter {

    fun encodeRawImageToDngBytes(
        characteristics: CameraCharacteristics,
        captureResult: TotalCaptureResult,
        rawImage: Image,
        exifOrientation: Int = android.media.ExifInterface.ORIENTATION_NORMAL,
        description: String = "EmberFrost Offline Computational RAW16"
    ): ByteArray {
        val out = ByteArrayOutputStream(16 * 1024 * 1024)
        DngCreator(characteristics, captureResult).use { creator ->
            creator.setOrientation(exifOrientation)
            creator.setDescription(description)
            creator.writeImage(out, rawImage)
        }
        return out.toByteArray()
    }
}

/**
 * Hybrid Photo Exporter supporting:
 *   1. Graded JPEG with embedded P1 C2PA JUMBF APP11 cryptographic integrity proof,
 *   2. 16-bit linear RAW DNG, or
 *   3. Both simultaneously (Hybrid DNG + JPEG).
 *
 * Writes atomically into the ScenePacket bundle and optionally publishes immediately to Android's
 * system gallery under DCIM/EmberFrost/.
 */
class HybridPhotoExporter(
    private val integrityService: CaptureIntegrityProofService? = null,
    private val mediaStorePublisher: MediaStorePublisher? = null
) {
    private val proofJson = Json {
        prettyPrint = false
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun export(
        packetDir: File,
        sceneId: String,
        options: HybridExportOptions = HybridExportOptions(),
        jpegBytes: ByteArray? = null,
        rawDngBytes: ByteArray? = null,
        captureMetadata: CaptureMetadataForProof? = null,
        recipe: EditRecipe = EditRecipe.DEFAULT,
        captureModeTag: String = "HDR",
        utcEpochMs: Long = System.currentTimeMillis()
    ): HybridExportResult {
        val wantJpeg = options.format == ExportFormat.JPEG_C2PA || options.format == ExportFormat.HYBRID_DNG_AND_JPEG
        val wantDng = options.format == ExportFormat.RAW_DNG || options.format == ExportFormat.HYBRID_DNG_AND_JPEG

        if (wantJpeg) require(jpegBytes != null && jpegBytes.size >= 4) { "Valid JPEG bytes required for ${options.format}" }
        if (wantDng) require(rawDngBytes != null && rawDngBytes.isNotEmpty()) { "Valid DNG bytes required for ${options.format}" }

        val baseName = buildBaseFileName(sceneId, captureModeTag, utcEpochMs)

        var localJpeg: File? = null
        var galleryJpeg: PublishedMediaEntry? = null
        var signedProof: SignedCaptureIntegrityProof? = null
        var jpegShaHex: String? = null

        if (wantJpeg && jpegBytes != null) {
            val finalJpegBytes = if (options.embedIntegrityProof && integrityService != null && captureMetadata != null) {
                val proof = integrityService.signCapture(
                    metadata = captureMetadata,
                    finalImageBytes = jpegBytes,
                    shaderParamsJson = recipe.canonicalJson(),
                    signedAtEpochMs = utcEpochMs
                )
                signedProof = proof
                val jumbfBox = C2paJumbfBoxCodec.encode(proofJson.encodeToString(proof))
                JpegApp11Embedder.embedSingleSegment(jpegBytes, jumbfBox)
            } else {
                jpegBytes
            }

            val dst = ScenePacketPaths.exportJpgFile(packetDir)
            AtomicFileWriter.writeBytesAtomic(dst, finalJpegBytes)
            if (options.renderedThroughDarkroomGraph) {
                AtomicFileWriter.writeBytesAtomic(ScenePacketPaths.renderedExportJpgFile(packetDir), finalJpegBytes)
            }
            localJpeg = dst
            jpegShaHex = Sha256Hasher.sha256Hex(finalJpegBytes)

            if (options.publishToSystemGallery && mediaStorePublisher != null) {
                galleryJpeg = mediaStorePublisher.publishImage(
                    displayName = "$baseName.jpg",
                    mimeType = MIME_JPEG,
                    relativePath = options.relativeGalleryPath,
                    bytes = finalJpegBytes,
                    dateTakenEpochMs = utcEpochMs
                )
            }
        }

        var localDng: File? = null
        var galleryDng: PublishedMediaEntry? = null
        var dngShaHex: String? = null

        if (wantDng && rawDngBytes != null) {
            val dst = ScenePacketPaths.exportDngFile(packetDir)
            AtomicFileWriter.writeBytesAtomic(dst, rawDngBytes)
            localDng = dst
            dngShaHex = Sha256Hasher.sha256Hex(rawDngBytes)

            if (options.publishToSystemGallery && mediaStorePublisher != null) {
                galleryDng = mediaStorePublisher.publishImage(
                    displayName = "$baseName.dng",
                    mimeType = MIME_DNG,
                    relativePath = options.relativeGalleryPath,
                    bytes = rawDngBytes,
                    dateTakenEpochMs = utcEpochMs
                )
            }
        }

        return HybridExportResult(
            format = options.format,
            localJpegFile = localJpeg,
            localDngFile = localDng,
            galleryJpegEntry = galleryJpeg,
            galleryDngEntry = galleryDng,
            signedProof = signedProof,
            jpegSha256Hex = jpegShaHex,
            dngSha256Hex = dngShaHex,
            wasGraphRendered = options.renderedThroughDarkroomGraph
        )
    }

    /**
     * Extracts and cryptographically verifies an embedded C2PA JUMBF APP11 P1 proof from an
     * exported EmberFrost JPEG file.
     */
    fun verifyExportedJpeg(
        exportedJpegBytes: ByteArray,
        recipe: EditRecipe,
        verifier: CaptureIntegrityProofService
    ): ExportedJpegVerificationReport {
        val jumbfBytes = JpegApp11Embedder.extractJumbfBox(exportedJpegBytes)
            ?: return ExportedJpegVerificationReport(
                hasEmbeddedProof = false,
                isCryptographicallyValid = false,
                trustLevel = null,
                trustWarnings = emptyList(),
                proof = null,
                failureReason = "No C2PA JUMBF APP11 segment present"
            )

        val parsed = runCatching { C2paJumbfBoxCodec.decode(jumbfBytes) }.getOrNull()
            ?: return ExportedJpegVerificationReport(
                hasEmbeddedProof = true,
                isCryptographicallyValid = false,
                trustLevel = null,
                trustWarnings = emptyList(),
                proof = null,
                failureReason = "Malformed C2PA JUMBF container"
            )

        val proof = runCatching {
            proofJson.decodeFromString<SignedCaptureIntegrityProof>(parsed.jsonPayloadUtf8)
        }.getOrNull() ?: return ExportedJpegVerificationReport(
            hasEmbeddedProof = true,
            isCryptographicallyValid = false,
            trustLevel = null,
            trustWarnings = emptyList(),
            proof = null,
            failureReason = "Malformed SignedCaptureIntegrityProof JSON"
        )

        val strippedJpeg = JpegApp11Embedder.stripApp11JumbfSegment(exportedJpegBytes)
        val result = verifier.verifyCapture(proof, strippedJpeg, recipe.canonicalJson())
        return ExportedJpegVerificationReport(
            hasEmbeddedProof = true,
            isCryptographicallyValid = result.isValid,
            trustLevel = result.trustLevel,
            trustWarnings = proof.record.trustWarnings.map { it.name },
            proof = proof,
            failureReason = result.failureReason
        )
    }

    companion object {
        const val MIME_JPEG = "image/jpeg"
        const val MIME_DNG = "image/x-adobe-dng"

        private val FILE_TIME_FMT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US).withZone(ZoneOffset.UTC)

        fun buildBaseFileName(sceneId: String, captureModeTag: String, utcEpochMs: Long): String {
            val stamp = FILE_TIME_FMT.format(Instant.ofEpochMilli(utcEpochMs))
            val safeMode = captureModeTag.uppercase(Locale.US).replace(Regex("[^A-Z0-9]+"), "")
                .ifBlank { "SHOT" }
            val safeId = sceneId.replace(Regex("[^A-Za-z0-9]+"), "").take(8).ifBlank { "0000" }
            return "EF_${stamp}_${safeMode}_${safeId}"
        }
    }
}
