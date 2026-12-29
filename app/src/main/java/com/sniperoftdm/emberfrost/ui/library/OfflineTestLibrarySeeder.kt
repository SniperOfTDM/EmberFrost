package com.sniperoftdm.emberfrost.ui.library

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import com.sniperoftdm.emberfrost.storage.editor.EditRecipe
import com.sniperoftdm.emberfrost.storage.editor.ScenePacketRecipeStore
import com.sniperoftdm.emberfrost.storage.export.ExportFormat
import com.sniperoftdm.emberfrost.storage.export.HybridExportOptions
import com.sniperoftdm.emberfrost.storage.export.HybridPhotoExporter
import com.sniperoftdm.emberfrost.storage.integrity.AndroidKeystoreIntegrityKeyProvider
import com.sniperoftdm.emberfrost.storage.integrity.CaptureIntegrityProofService
import com.sniperoftdm.emberfrost.storage.integrity.CaptureMetadataForProof
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketStore
import com.sniperoftdm.emberfrost.storage.packet.SceneTelemetryRecord
import java.io.ByteArrayOutputStream
import java.time.Instant

/**
 * Optional, explicitly user-triggered offline test seeder for Android emulators or fresh devices.
 * Generates genuine A4 ScenePacket bundles (tiled RGB16F .efhdr + JPEG with embedded P1 C2PA proof
 * + telemetry.json) across Blue Hour, Golden Hour, Forest, and Night scenes so every search,
 * split-curtain, Darkroom, and P1 proof verification path can be verified without physical camera hardware.
 */
object OfflineTestLibrarySeeder {

    private data class SeedSpec(
        val sceneId: String,
        val topColor: Int,
        val midColor: Int,
        val bottomColor: Int,
        val iso: Int,
        val exposureNs: Long,
        val frameCount: Int,
        val utcIso: String
    )

    private val SEEDS = listOf(
        SeedSpec(
            sceneId = "bluehour01",
            topColor = Color.rgb(16, 46, 138),
            midColor = Color.rgb(37, 99, 235),
            bottomColor = Color.rgb(12, 74, 110),
            iso = 200,
            exposureNs = 25_000_000L,
            frameCount = 3,
            utcIso = "2026-06-21T18:22:00Z"
        ),
        SeedSpec(
            sceneId = "embergold02",
            topColor = Color.rgb(180, 62, 22),
            midColor = Color.rgb(232, 106, 51),
            bottomColor = Color.rgb(245, 158, 11),
            iso = 100,
            exposureNs = 4_000_000L,
            frameCount = 3,
            utcIso = "2026-06-21T17:15:00Z"
        ),
        SeedSpec(
            sceneId = "alpinegreen03",
            topColor = Color.rgb(56, 189, 248),
            midColor = Color.rgb(22, 163, 74),
            bottomColor = Color.rgb(20, 83, 45),
            iso = 100,
            exposureNs = 8_000_000L,
            frameCount = 4,
            utcIso = "2026-06-21T10:30:00Z"
        ),
        SeedSpec(
            sceneId = "nightcity04",
            topColor = Color.rgb(10, 14, 34),
            midColor = Color.rgb(88, 28, 135),
            bottomColor = Color.rgb(20, 184, 166),
            iso = 3200,
            exposureNs = 100_000_000L,
            frameCount = 8,
            utcIso = "2026-06-21T21:40:00Z"
        )
    )

    fun seedOfflineScenePackets(packetStore: ScenePacketStore, softwareVersion: String): Int {
        val proofService = runCatching {
            CaptureIntegrityProofService(AndroidKeystoreIntegrityKeyProvider())
        }.getOrNull()
        val exporter = HybridPhotoExporter(integrityService = proofService, mediaStorePublisher = null)
        var created = 0

        for (spec in SEEDS) {
            val targetDir = packetStore.packetDir(spec.sceneId)
            if (targetDir.exists()) continue

            val epochMs = Instant.parse(spec.utcIso).toEpochMilli()
            val telemetry = SceneTelemetryRecord(
                sceneId = spec.sceneId,
                cameraId = "0",
                captureUtcIso = spec.utcIso,
                widthPx = 512,
                heightPx = 512,
                frameCount = spec.frameCount,
                exposureTimesNs = List(spec.frameCount) { spec.exposureNs },
                isos = List(spec.frameCount) { spec.iso },
                focusDistancesDiopters = List(spec.frameCount) { 0.5f },
                gyroVarianceRad2PerSec2 = 0.0003,
                tiltDeg = 0.12,
                backlightEv = -0.3,
                clippedPct = 0.4,
                lookMatchPct = 88.0,
                softwareVersion = softwareVersion,
                integrityProofJson = "embedded_c2pa_app11"
            )

            val dir = packetStore.createPacketAtomic(spec.sceneId, telemetry, nowEpochMs = epochMs)

            // Write genuine tiled RGB16F .efhdr linear buffer (128x128 for instant demo load)
            val rgb16f = ShortArray(128 * 128 * 3) { idx ->
                val ch = idx % 3
                val px = idx / 3
                val yFrac = (px / 128) / 128f
                val baseColor = if (yFrac < 0.5f) spec.topColor else spec.bottomColor
                val v = when (ch) {
                    0 -> Color.red(baseColor) / 255f
                    1 -> Color.green(baseColor) / 255f
                    else -> Color.blue(baseColor) / 255f
                }
                floatToHalfBits(v * v) // linear radiance approximation
            }
            packetStore.writeLinearHdrAtomic(dir, rgb16f, 128, 128)

            val recipe = EditRecipe.DEFAULT
            ScenePacketRecipeStore.saveAtomic(dir, recipe)

            // Render crisp gradient card JPEG and embed real hardware-backed P1 C2PA APP11 proof
            val jpgBytes = renderGradientJpeg(spec.topColor, spec.midColor, spec.bottomColor, 512, 512)
            exporter.export(
                packetDir = dir,
                sceneId = spec.sceneId,
                options = HybridExportOptions(
                    format = ExportFormat.JPEG_C2PA,
                    embedIntegrityProof = proofService != null,
                    publishToSystemGallery = false
                ),
                jpegBytes = jpgBytes,
                captureMetadata = CaptureMetadataForProof(
                    frameCount = spec.frameCount,
                    perFrameExposureNs = telemetry.exposureTimesNs,
                    perFrameIso = telemetry.isos,
                    perFrameFocusDiopters = telemetry.focusDistancesDiopters,
                    gyroVarianceRad2PerSec2 = telemetry.gyroVarianceRad2PerSec2,
                    softwareVersion = softwareVersion
                ),
                recipe = recipe,
                captureModeTag = "HDR",
                utcEpochMs = epochMs
            )
            created++
        }
        return created
    }

    private fun renderGradientJpeg(c1: Int, c2: Int, c3: Int, w: Int, h: Int): ByteArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(c1, c2, c3),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        val out = ByteArrayOutputStream(32 * 1024)
        bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun floatToHalfBits(f: Float): Short {
        val bits = java.lang.Float.floatToRawIntBits(f.coerceIn(0f, 65504f))
        val sign = (bits ushr 16) and 0x8000
        val exp = ((bits ushr 23) and 0xFF) - 112
        val mant = (bits ushr 13) and 0x03FF
        return when {
            exp <= 0 -> sign.toShort()
            exp >= 31 -> (sign or 0x7BFF).toShort()
            else -> (sign or (exp shl 10) or mant).toShort()
        }
    }
}
