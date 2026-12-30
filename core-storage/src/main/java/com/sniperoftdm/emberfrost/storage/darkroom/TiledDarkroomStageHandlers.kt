package com.sniperoftdm.emberfrost.storage.darkroom

import android.content.Context
import android.graphics.Bitmap
import com.sniperoftdm.emberfrost.gl.DarkroomGlGraph
import com.sniperoftdm.emberfrost.gl.DarkroomRenderConfig
import com.sniperoftdm.emberfrost.storage.editor.CustomLutStore
import com.sniperoftdm.emberfrost.storage.editor.DarkroomPixelPipeline
import com.sniperoftdm.emberfrost.storage.editor.DarkroomRecipeLutBaker
import com.sniperoftdm.emberfrost.storage.editor.EditRecipe
import com.sniperoftdm.emberfrost.storage.editor.ScenePacketRecipeStore
import com.sniperoftdm.emberfrost.storage.efhdr.EfhdrDecoder
import com.sniperoftdm.emberfrost.storage.export.AndroidMediaStorePublisher
import com.sniperoftdm.emberfrost.storage.export.ExportFormat
import com.sniperoftdm.emberfrost.storage.export.HybridExportOptions
import com.sniperoftdm.emberfrost.storage.export.HybridPhotoExporter
import com.sniperoftdm.emberfrost.storage.integrity.AndroidKeystoreIntegrityKeyProvider
import com.sniperoftdm.emberfrost.storage.integrity.CaptureIntegrityProofService
import com.sniperoftdm.emberfrost.storage.integrity.CaptureMetadataForProof
import com.sniperoftdm.emberfrost.storage.packet.DecodedSemanticMasks
import com.sniperoftdm.emberfrost.storage.packet.Depth16BinaryCodec
import com.sniperoftdm.emberfrost.storage.packet.Masks8BinaryCodec
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketPaths
import com.sniperoftdm.emberfrost.storage.packet.SceneTelemetryRecord
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Concrete A2 :darkroom stage implementation connecting:
 *   EfhdrDecoder (RGB16F) + Depth16 + Masks8 + EditRecipe -> Tiled GLES 3.2 DarkroomGlGraph
 *   -> sRGB RGBA8 -> JPEG + embedded P1 C2PA JUMBF APP11 -> MediaStore (DCIM/EmberFrost).
 */
class TiledDarkroomStageHandlers(
    private val context: Context,
    private val lutLoader: (String) -> Pair<Int, ShortArray>? = { null }
) : DarkroomStageHandlers {

    private val telemetryJson = Json { ignoreUnknownKeys = true }

    override suspend fun runTiledGlRender(job: DarkroomJobSpec) {
        val packetDir = job.packetDir
        val efhdrFile = ScenePacketPaths.linearHdrFile(packetDir)
        val fallbackSrcJpg = ScenePacketPaths.exportJpgFile(packetDir)
        if (!efhdrFile.exists() && !fallbackSrcJpg.exists()) return

        val recipe = ScenePacketRecipeStore.loadOrDefault(packetDir)
        val customLut = recipe.lutAssetId?.let { id ->
            lutLoader(id) ?: CustomLutStore.loadFromPacketOrMemory(packetDir, id)
        }
        val bakedRecipeLut = if (DarkroomRecipeLutBaker.needsColorLutBake(recipe, customLut?.second)) {
            DarkroomRecipeLutBaker.DEFAULT_LUT_SIZE to DarkroomRecipeLutBaker.bakeRecipeLutRgba16f(
                recipe = recipe,
                lutSize = DarkroomRecipeLutBaker.DEFAULT_LUT_SIZE,
                includeExposureInLut = false,
                baseCustomLutRgba16f = customLut?.second,
                baseCustomLutSize = customLut?.first ?: DarkroomRecipeLutBaker.DEFAULT_LUT_SIZE
            )
        } else customLut

        val width: Int
        val height: Int
        val rgba16f: ShortArray
        if (efhdrFile.exists()) {
            val decoded = EfhdrDecoder.decode(efhdrFile.readBytes())
            width = decoded.header.width
            height = decoded.header.height
            rgba16f = expandRgb16fToRgba16f(decoded.rgb16f, width, height)
        } else {
            val bmp = android.graphics.BitmapFactory.decodeFile(fallbackSrcJpg.absolutePath) ?: return
            width = bmp.width
            height = bmp.height
            val buf = ByteBuffer.allocate(width * height * 4)
            bmp.copyPixelsToBuffer(buf)
            bmp.recycle()
            rgba16f = DarkroomPixelPipeline.rgba8ToLinearRgba16f(buf.array(), width, height)
        }

        val depthFile = ScenePacketPaths.depth16File(packetDir)
        val depthFloats = if (depthFile.exists()) {
            runCatching { Depth16BinaryCodec.decode(depthFile.readBytes()).relativeDepth }.getOrNull()
        } else null

        val masksFile = ScenePacketPaths.masksFile(packetDir)
        val packedMasks = if (masksFile.exists()) {
            runCatching { packMasksForGl(Masks8BinaryCodec.decode(masksFile.readBytes())) }.getOrNull()
        } else null

        val config = buildRenderConfig(recipe) { bakedRecipeLut }.copy(
            lutStrength = if (bakedRecipeLut != null) 1.0f else 0.0f,
            softProofMode = recipe.softProofTarget.ordinal
        )

        // Runs full tiled 256x256 offscreen GLES 3.2 pipeline and tears down EGL before returning
        val rgba8 = DarkroomGlGraph(context).renderOffscreenToRgba8(
            width = width,
            height = height,
            linearRgba16f = rgba16f,
            config = config,
            depthR16f = depthFloats,
            maskA8 = packedMasks?.first,
            maskB8 = packedMasks?.second
        )

        val jpegBytes = encodeRgba8ToJpeg(rgba8, width, height, quality = 95)
        val telemetry = runCatching {
            val file = ScenePacketPaths.telemetryFile(packetDir)
            if (file.exists()) telemetryJson.decodeFromString<SceneTelemetryRecord>(file.readText()) else null
        }.getOrNull()

        val proofMetadata = telemetry?.let {
            CaptureMetadataForProof(
                frameCount = it.frameCount,
                perFrameExposureNs = it.exposureTimesNs,
                perFrameIso = it.isos,
                perFrameFocusDiopters = it.focusDistancesDiopters,
                gyroVarianceRad2PerSec2 = it.gyroVarianceRad2PerSec2,
                softwareVersion = it.softwareVersion
            )
        }

        val integrityService = runCatching {
            CaptureIntegrityProofService(AndroidKeystoreIntegrityKeyProvider())
        }.getOrNull()

        val exporter = HybridPhotoExporter(
            integrityService = integrityService,
            mediaStorePublisher = AndroidMediaStorePublisher(context)
        )

        val existingDng = ScenePacketPaths.exportDngFile(packetDir).takeIf { it.exists() }?.readBytes()
        val format = if (existingDng != null) ExportFormat.HYBRID_DNG_AND_JPEG else ExportFormat.JPEG_C2PA

        exporter.export(
            packetDir = packetDir,
            sceneId = job.sceneId,
            options = HybridExportOptions(
                format = format,
                embedIntegrityProof = proofMetadata != null && integrityService != null,
                publishToSystemGallery = true
            ),
            jpegBytes = jpegBytes,
            rawDngBytes = existingDng,
            captureMetadata = proofMetadata,
            recipe = recipe
        )
    }

    private fun encodeRgba8ToJpeg(rgba8: ByteArray, width: Int, height: Int, quality: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(rgba8))
        val out = ByteArrayOutputStream(width * height / 3)
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(75, 100), out)
        bitmap.recycle()
        return out.toByteArray()
    }

    companion object {
        // IEEE-754 binary16 representation of 1.0f = 0x3C00
        private const val HALF_FLOAT_ONE: Short = 0x3C00

        /**
         * Expands tightly packed RGB16F (3 shorts/pixel) into GL_RGBA16F (4 shorts/pixel, alpha = 1.0h).
         */
        fun expandRgb16fToRgba16f(rgb16f: ShortArray, width: Int, height: Int): ShortArray {
            val n64 = width.toLong() * height.toLong()
            require(rgb16f.size.toLong() == n64 * 3L) {
                "Expected ${n64 * 3L} RGB16F shorts, got ${rgb16f.size}"
            }
            val n = n64.toInt()
            val out = ShortArray(n * 4)
            var src = 0
            var dst = 0
            for (i in 0 until n) {
                out[dst++] = rgb16f[src++]
                out[dst++] = rgb16f[src++]
                out[dst++] = rgb16f[src++]
                out[dst++] = HALF_FLOAT_ONE
            }
            return out
        }

        /**
         * Packs 5 float semantic mask planes into GPU texture formats expected by m4_material_dsp.frag
         * and n4_dehaze_glare.frag:
         *   maskA8 (RGBA8): R=sky, G=water, B=skin, A=foliage
         *   maskB8 (R8):    R=structure
         */
        fun packMasksForGl(masks: DecodedSemanticMasks): Pair<ByteArray, ByteArray> {
            val n = masks.width * masks.height
            val maskA = ByteArray(n * 4)
            val maskB = ByteArray(n)
            var dstA = 0
            for (i in 0 until n) {
                maskA[dstA++] = (masks.sky[i].coerceIn(0f, 1f) * 255f).roundToInt().toByte()
                maskA[dstA++] = (masks.water[i].coerceIn(0f, 1f) * 255f).roundToInt().toByte()
                maskA[dstA++] = (masks.skin[i].coerceIn(0f, 1f) * 255f).roundToInt().toByte()
                maskA[dstA++] = (masks.foliage[i].coerceIn(0f, 1f) * 255f).roundToInt().toByte()
                maskB[i] = (masks.structure[i].coerceIn(0f, 1f) * 255f).roundToInt().toByte()
            }
            return Pair(maskA, maskB)
        }

        fun buildRenderConfig(
            recipe: EditRecipe,
            lutLoader: (String) -> Pair<Int, ShortArray>? = { null }
        ): DarkroomRenderConfig {
            val safe = recipe.sanitized()
            val loadedLut = safe.lutAssetId?.let { lutLoader(it) }
            return DarkroomRenderConfig(
                exposureEv = safe.exposureEv,
                dehazeGlare = safe.toDehazeGlareParams(),
                materialDsp = safe.toMaterialDspParams(),
                virtualGlass = safe.toVirtualGlassParams(),
                keyLightPos = floatArrayOf(safe.keyLightX, safe.keyLightY, safe.keyLightZ),
                keyLightColor = argbHexToFloatRgb(safe.keyLightColorHex),
                rimLightDir = floatArrayOf(safe.rimLightX, safe.rimLightY, safe.rimLightZ),
                rimLightColor = argbHexToFloatRgb(safe.rimLightColorHex),
                lutStrength = if (loadedLut != null) safe.lutStrength else 0.0f,
                lutSize = loadedLut?.first ?: 33,
                lutRgba16f = loadedLut?.second
            )
        }

        private fun argbHexToFloatRgb(argb: Long): FloatArray = floatArrayOf(
            ((argb ushr 16) and 0xFFL) / 255.0f,
            ((argb ushr 8) and 0xFFL) / 255.0f,
            (argb and 0xFFL) / 255.0f
        )
    }
}
