package com.sniperoftdm.emberfrost.storage.darkroom

import android.content.Context
import android.graphics.Bitmap
import com.sniperoftdm.emberfrost.gl.DarkroomGlGraph
import com.sniperoftdm.emberfrost.gl.DarkroomRenderConfig
import com.sniperoftdm.emberfrost.storage.editor.CustomLutStore
import com.sniperoftdm.emberfrost.storage.editor.DarkroomPixelPipeline
import com.sniperoftdm.emberfrost.storage.editor.DarkroomRecipeLutBaker
import com.sniperoftdm.emberfrost.storage.editor.EditRecipe
import com.sniperoftdm.emberfrost.storage.efhdr.EfhdrDecoder
import com.sniperoftdm.emberfrost.storage.packet.Depth16BinaryCodec
import com.sniperoftdm.emberfrost.storage.packet.Masks8BinaryCodec
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketPaths
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer

enum class DarkroomRenderBackend(val label: String) {
    GLES_TILED_GRAPH("GLES 3.2 Tiled 256×256"),
    GLES_LUT_FAST("GLES 3.2 33³ LUT"),
    CPU_ANALYTICAL_FALLBACK("CPU Analytical Fallback")
}

data class DarkroomRenderResult(
    val bitmap: Bitmap,
    val width: Int,
    val height: Int,
    val renderTimeMs: Long,
    val backend: DarkroomRenderBackend,
    val usedHeavySpatialPasses: Boolean
) {
    val estimatedFps: Float
        get() = if (renderTimeMs > 0L) (1000f / renderTimeMs.toFloat()).coerceIn(0.1f, 120f) else 60f
}

/**
 * Orchestrates real GPU rendering of any EditRecipe through DarkroomGlGraph (256x256 tiles +
 * glFenceSync) for both:
 *   1. Interactive downscaled preview (max 1024px long edge, LUT fast path when heavy passes are default)
 *   2. Full-resolution export baking (preferring linear_hdr.efhdr when present, else linearizing source Bitmap)
 *
 * Falls back transparently to DarkroomPixelPipeline.renderRgba8Deterministic if an EGL context
 * cannot be initialized (e.g., headless environments), guaranteeing edits are ALWAYS baked.
 */
class DarkroomRenderEngine(
    private val context: Context,
    private val customLutResolver: (File?, String) -> Pair<Int, ShortArray>? = { dir, id ->
        CustomLutStore.loadFromPacketOrMemory(dir, id)
    }
) {

    fun renderBitmap(
        sourceBitmap: Bitmap,
        recipe: EditRecipe,
        packetDir: File? = null,
        maxLongEdgePx: Int? = DarkroomRenderConfig.DEFAULT_PREVIEW_MAX_EDGE_PX,
        preferLinearEfhdr: Boolean = false
    ): DarkroomRenderResult {
        val t0 = System.nanoTime()
        val safe = recipe.sanitized()
        val hasHeavy = DarkroomPixelPipeline.hasHeavySpatialPasses(safe)

        // Resolve custom Look DNA 33^3 LUT if selected, then compose with recipe curves/wheels/HSL/WB
        val baseCustom = safe.lutAssetId?.let { customLutResolver(packetDir, it) }
        val lutSize = DarkroomRecipeLutBaker.DEFAULT_LUT_SIZE
        val bakedRecipeLut = if (DarkroomRecipeLutBaker.needsColorLutBake(safe, baseCustom?.second)) {
            DarkroomRecipeLutBaker.bakeRecipeLutRgba16f(
                recipe = safe,
                lutSize = lutSize,
                includeExposureInLut = false,
                baseCustomLutRgba16f = baseCustom?.second,
                baseCustomLutSize = baseCustom?.first ?: lutSize
            )
        } else null

        val renderConfig = TiledDarkroomStageHandlers.buildRenderConfig(safe) { _ ->
            bakedRecipeLut?.let { lutSize to it }
        }.copy(
            lutStrength = if (bakedRecipeLut != null) 1.0f else 0.0f,
            lutSize = lutSize,
            lutRgba16f = bakedRecipeLut,
            softProofMode = safe.softProofTarget.ordinal
        )

        // Load optional depth & semantic masks from ScenePacket when present
        val depthFloats = packetDir?.let { dir ->
            val f = ScenePacketPaths.depth16File(dir)
            if (f.exists()) runCatching { Depth16BinaryCodec.decode(f.readBytes()).relativeDepth }.getOrNull() else null
        }
        val packedMasks = packetDir?.let { dir ->
            val f = ScenePacketPaths.masksFile(dir)
            if (f.exists()) runCatching {
                TiledDarkroomStageHandlers.packMasksForGl(Masks8BinaryCodec.decode(f.readBytes()))
            }.getOrNull() else null
        }

        // Full-res export prefers linear_hdr.efhdr directly when available
        if (preferLinearEfhdr && packetDir != null) {
            val efhdrFile = ScenePacketPaths.linearHdrFile(packetDir)
            if (efhdrFile.exists()) {
                val glRes = runCatching {
                    val decoded = EfhdrDecoder.decode(efhdrFile.readBytes())
                    val w = decoded.header.width
                    val h = decoded.header.height
                    val rgba16f = TiledDarkroomStageHandlers.expandRgb16fToRgba16f(decoded.rgb16f, w, h)
                    val rgba8 = DarkroomGlGraph(context).renderOffscreenToRgba8(
                        width = w,
                        height = h,
                        linearRgba16f = rgba16f,
                        config = renderConfig,
                        depthR16f = depthFloats,
                        maskA8 = packedMasks?.first,
                        maskB8 = packedMasks?.second
                    )
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.copyPixelsFromBuffer(ByteBuffer.wrap(rgba8))
                    val dtMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
                    DarkroomRenderResult(
                        bitmap = bmp,
                        width = w,
                        height = h,
                        renderTimeMs = dtMs,
                        backend = if (hasHeavy) DarkroomRenderBackend.GLES_TILED_GRAPH else DarkroomRenderBackend.GLES_LUT_FAST,
                        usedHeavySpatialPasses = hasHeavy
                    )
                }.getOrNull()
                if (glRes != null) return glRes
            }
        }

        // Downscale to preview size (1024px) or keep full-res
        val targetBitmap = if (maxLongEdgePx != null) {
            val (tw, th) = DarkroomRenderConfig.computePreviewDimensions(
                sourceBitmap.width, sourceBitmap.height, maxLongEdgePx
            )
            if (tw != sourceBitmap.width || th != sourceBitmap.height) {
                Bitmap.createScaledBitmap(sourceBitmap, tw, th, true)
            } else sourceBitmap
        } else {
            sourceBitmap
        }

        val w = targetBitmap.width
        val h = targetBitmap.height
        val srcRgba8 = bitmapToRgba8(targetBitmap)
        if (targetBitmap !== sourceBitmap) {
            targetBitmap.recycle()
        }

        // Primary path: Tiled 256x256 GLES 3.2 DarkroomGlGraph (with glFenceSync)
        val gpuRgba8 = runCatching {
            val linear16f = DarkroomPixelPipeline.rgba8ToLinearRgba16f(srcRgba8, w, h)
            DarkroomGlGraph(context).renderOffscreenToRgba8(
                width = w,
                height = h,
                linearRgba16f = linear16f,
                config = renderConfig,
                depthR16f = if (depthFloats != null && depthFloats.size == w * h) depthFloats else null,
                maskA8 = if (packedMasks != null && packedMasks.first.size == w * h * 4) packedMasks.first else null,
                maskB8 = if (packedMasks != null && packedMasks.second.size == w * h) packedMasks.second else null
            )
        }.getOrNull()

        val (finalBytes, backend) = if (gpuRgba8 != null && gpuRgba8.size == w * h * 4) {
            gpuRgba8 to (if (hasHeavy) DarkroomRenderBackend.GLES_TILED_GRAPH else DarkroomRenderBackend.GLES_LUT_FAST)
        } else {
            val cpuBytes = DarkroomPixelPipeline.renderRgba8Deterministic(
                srcRgba8 = srcRgba8,
                width = w,
                height = h,
                recipe = safe,
                customLutRgba16f = baseCustom?.second,
                customLutSize = baseCustom?.first ?: lutSize,
                lutSize = 17
            )
            cpuBytes to DarkroomRenderBackend.CPU_ANALYTICAL_FALLBACK
        }

        val outBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        outBmp.copyPixelsFromBuffer(ByteBuffer.wrap(finalBytes))
        val dtMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
        return DarkroomRenderResult(
            bitmap = outBmp,
            width = w,
            height = h,
            renderTimeMs = dtMs,
            backend = backend,
            usedHeavySpatialPasses = hasHeavy
        )
    }

    fun encodeBitmapToJpeg(bitmap: Bitmap, quality: Int = 95): ByteArray {
        val out = ByteArrayOutputStream((bitmap.width * bitmap.height / 4).coerceAtLeast(64 * 1024))
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(75, 100), out)
        return out.toByteArray()
    }

    private fun bitmapToRgba8(bmp: Bitmap): ByteArray {
        val argbBmp = if (bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false)
        val buf = ByteBuffer.allocate(argbBmp.width * argbBmp.height * 4)
        argbBmp.copyPixelsToBuffer(buf)
        if (argbBmp !== bmp) argbBmp.recycle()
        return buf.array()
    }
}
