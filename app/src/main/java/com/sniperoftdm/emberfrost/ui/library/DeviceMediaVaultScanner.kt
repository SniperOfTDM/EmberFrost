package com.sniperoftdm.emberfrost.ui.library

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketPaths
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketStore
import com.sniperoftdm.emberfrost.storage.packet.SceneTelemetryRecord
import com.sniperoftdm.emberfrost.storage.vault.IndexableMediaCandidate
import com.sniperoftdm.emberfrost.storage.vault.VaultMediaSource
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Unified 100% Offline Media Scanner collecting indexable candidates from:
 *   1. EmberFrost A4 ScenePacketStore (linear_hdr.efhdr + telemetry + P1 proofs)
 *   2. Android MediaStore.Images.Media (system gallery photos, screenshots, downloads, camera roll)
 *
 * Extracts tiny 64x64 ARGB thumbnails purely in RAM for OklabColorAnalyzer with zero cloud/network I/O.
 */
object DeviceMediaVaultScanner {

    private const val THUMB_DIM = 64
    private const val MAX_MEDIASTORE_SCAN = 600
    private val json = Json { ignoreUnknownKeys = true }

    fun collectAllCandidates(
        context: Context,
        packetStore: ScenePacketStore,
        includeSystemGallery: Boolean = true
    ): List<IndexableMediaCandidate> {
        val out = ArrayList<IndexableMediaCandidate>()
        out.addAll(scanScenePackets(packetStore))
        if (includeSystemGallery) {
            out.addAll(scanSystemMediaStore(context))
        }
        return out
    }

    fun scanScenePackets(packetStore: ScenePacketStore): List<IndexableMediaCandidate> {
        val packets = packetStore.listPackets()
        val list = ArrayList<IndexableMediaCandidate>(packets.size)
        for (dir in packets) {
            val manifest = runCatching { packetStore.readManifest(dir) }.getOrNull() ?: continue
            val telemetry = runCatching {
                val f = ScenePacketPaths.telemetryFile(dir)
                if (f.exists()) json.decodeFromString<SceneTelemetryRecord>(f.readText()) else null
            }.getOrNull()

            val jpgFile = ScenePacketPaths.exportJpgFile(dir)
            val dngFile = ScenePacketPaths.exportDngFile(dir)
            val hdrFile = ScenePacketPaths.linearHdrFile(dir)
            val thumb = if (jpgFile.exists()) decodeFileThumb64(jpgFile) else null

            list.add(
                IndexableMediaCandidate(
                    id = "packet_${manifest.sceneId}",
                    source = VaultMediaSource.SCENE_PACKET,
                    displayName = "EF_${manifest.sceneId}",
                    uriOrPath = jpgFile.takeIf { it.exists() }?.absolutePath ?: dir.absolutePath,
                    relativePathHint = "EmberFrost/ScenePacket",
                    packetDirPath = dir.absolutePath,
                    capturedEpochMs = manifest.createdEpochMs,
                    widthPx = telemetry?.widthPx ?: 4000,
                    heightPx = telemetry?.heightPx ?: 3000,
                    captureModeTag = if ((telemetry?.frameCount ?: 1) > 1) "HDR" else "PRO",
                    iso = telemetry?.isos?.firstOrNull(),
                    exposureTimeNs = telemetry?.exposureTimesNs?.firstOrNull(),
                    hasCameraExif = true,
                    hasP1IntegrityProof = !telemetry?.integrityProofJson.isNullOrBlank(),
                    hasLinearHdr = hdrFile.exists(),
                    hasRawDng = dngFile.exists(),
                    thumbnailArgb = thumb?.first,
                    thumbnailWidth = thumb?.second ?: 0,
                    thumbnailHeight = thumb?.third ?: 0
                )
            )
        }
        return list
    }

    fun scanSystemMediaStore(context: Context): List<IndexableMediaCandidate> {
        val resolver = context.contentResolver
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT
        )

        val candidates = ArrayList<IndexableMediaCandidate>()
        runCatching {
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val relCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)
                val takenCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)

                var count = 0
                while (cursor.moveToNext() && count < MAX_MEDIASTORE_SCAN) {
                    val mediaId = cursor.getLong(idCol)
                    val displayName = cursor.getString(nameCol) ?: "IMG_$mediaId"
                    val relPath = cursor.getString(relCol) ?: ""
                    val dateTaken = cursor.getLong(takenCol).takeIf { it > 0L }
                        ?: (cursor.getLong(addedCol) * 1000L)
                    val width = cursor.getInt(wCol).coerceAtLeast(1)
                    val height = cursor.getInt(hCol).coerceAtLeast(1)
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, mediaId)

                    val thumb = loadMediaStoreThumb64(context, uri)
                    val lower = "$displayName $relPath".lowercase()
                    val isCameraDir = lower.contains("dcim") || lower.contains("camera") || lower.contains("emberfrost")

                    candidates.add(
                        IndexableMediaCandidate(
                            id = "ms_$mediaId",
                            source = VaultMediaSource.SYSTEM_GALLERY,
                            displayName = displayName,
                            uriOrPath = uri.toString(),
                            relativePathHint = relPath,
                            capturedEpochMs = dateTaken,
                            widthPx = width,
                            heightPx = height,
                            captureModeTag = if (displayName.endsWith(".dng", ignoreCase = true)) "PRO" else null,
                            hasCameraExif = isCameraDir,
                            hasRawDng = displayName.endsWith(".dng", ignoreCase = true),
                            thumbnailArgb = thumb?.first,
                            thumbnailWidth = thumb?.second ?: 0,
                            thumbnailHeight = thumb?.third ?: 0
                        )
                    )
                    count++
                }
            }
        }
        return candidates
    }

    private fun loadMediaStoreThumb64(context: Context, uri: Uri): Triple<IntArray, Int, Int>? {
        return runCatching {
            val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(uri, Size(THUMB_DIM, THUMB_DIM), null)
            } else null
            bmp?.let { bitmapToScaledPixels(it) }
        }.getOrNull()
    }

    private fun decodeFileThumb64(file: File): Triple<IntArray, Int, Int>? {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            val maxDim = maxOf(opts.outWidth, opts.outHeight).coerceAtLeast(1)
            val sample = (maxDim / THUMB_DIM).coerceAtLeast(1)
            val decOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, decOpts) ?: return null
            bitmapToScaledPixels(bmp)
        }.getOrNull()
    }

    private fun bitmapToScaledPixels(src: Bitmap): Triple<IntArray, Int, Int> {
        val scaled = if (src.width > THUMB_DIM || src.height > THUMB_DIM) {
            Bitmap.createScaledBitmap(src, THUMB_DIM, THUMB_DIM, true)
        } else src
        val w = scaled.width.coerceAtLeast(1)
        val h = scaled.height.coerceAtLeast(1)
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        if (scaled !== src) scaled.recycle()
        src.recycle()
        return Triple(pixels, w, h)
    }
}
