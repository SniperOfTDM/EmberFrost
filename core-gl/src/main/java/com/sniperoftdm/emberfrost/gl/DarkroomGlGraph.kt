package com.sniperoftdm.emberfrost.gl

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLES32
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.pow

enum class DarkroomNodeStage(val displayName: String, val specId: String, val precisionTag: String) {
    LINEAR_INPUT("Linear Radiance Input", "A4 .efhdr", "GL_RGBA16F"),
    N4_DEHAZE_GLARE("Dehaze & Software Glare", "N4", "GL_RGBA16F"),
    M4_MATERIAL_DSP("Material Anti-Slop DSP", "M4", "GL_RGBA16F"),
    M3_VIRTUAL_GLASS("Virtual Glass & 3D Light", "M3", "GL_RGBA16F"),
    M3_FILM_HALATION("Dual Kawase Halation", "M3", "GL_RGBA16F"),
    N5_AGX_TONEMAP("AgX Highlight Roll-Off", "N5", "Linear → sRGB"),
    M2_OKLAB_LUT("33³ OKLab 3D LUT", "M2", "sRGB RGBA8")
}

data class DarkroomNodeDescriptor(
    val stage: DarkroomNodeStage,
    val isActive: Boolean,
    val summary: String,
    val tileCount256: Int
)

/**
 * Complete configuration passed to the offscreen tiled Darkroom GLES 3.2 render graph.
 */
data class DarkroomRenderConfig(
    val exposureEv: Float = 0.0f,
    val dehazeGlare: DehazeGlareParams = DehazeGlareParams(),
    val atmosphericLightRgb: FloatArray = floatArrayOf(0.85f, 0.88f, 0.94f),
    val materialDsp: MaterialDspParams = MaterialDspParams(),
    val virtualGlass: VirtualGlassParams = VirtualGlassParams(maxBokehRadiusPx = 0.0f, halationStrength = 0.0f),
    val keyLightPos: FloatArray = floatArrayOf(0.35f, 0.40f, 0.90f),
    val keyLightColor: FloatArray = floatArrayOf(1.0f, 0.78f, 0.56f),
    val rimLightDir: FloatArray = floatArrayOf(-0.6f, 0.35f, 0.55f),
    val rimLightColor: FloatArray = floatArrayOf(0.22f, 0.74f, 0.97f),
    val lutStrength: Float = 0.0f,
    val lutSize: Int = 33,
    val lutRgba16f: ShortArray? = null,
    val softProofMode: Int = 0, // 0 = Off, 1 = sRGB, 2 = Display-P3
    val tileSize: Int = TiledGlExecutor.DEFAULT_TILE_SIZE
) {
    /**
     * Returns true when any heavy spatial GPU pass (dehaze, glare, material anti-slop,
     * virtual glass bokeh, 3D relight, or halation) is non-default.
     */
    fun hasHeavySpatialPasses(): Boolean {
        val n4Active = dehazeGlare.dehazeBeta > 1e-4f || dehazeGlare.softwareGlareSuppression > 1e-4f
        val m4Active = materialDsp.structureMicroContrast > 1e-4f ||
            materialDsp.grainStrength > 1e-5f ||
            materialDsp.skinTextureKeep < 0.949f
        val m3GlassActive = virtualGlass.maxBokehRadiusPx > 0.35f ||
            virtualGlass.keyIntensity > 1e-4f ||
            virtualGlass.rimIntensity > 1e-4f
        val m3HalActive = virtualGlass.halationStrength > 1e-4f
        return n4Active || m4Active || m3GlassActive || m3HalActive
    }

    /**
     * Pure JVM-testable inspection of every stage in the linear-to-AgX pipeline, powering the
     * Darkroom Visual Node-Graph UI and ensuring zero redundant GPU passes are dispatched.
     */
    fun describePipelineNodes(width: Int, height: Int): List<DarkroomNodeDescriptor> {
        val tiles = TiledGlExecutor.partitionTiles(width, height, tileSize).size
        val n4Active = dehazeGlare.dehazeBeta > 1e-4f || dehazeGlare.softwareGlareSuppression > 1e-4f
        val m4Active = materialDsp.structureMicroContrast > 1e-4f ||
            materialDsp.grainStrength > 1e-5f ||
            materialDsp.skinTextureKeep < 0.999f ||
            materialDsp.skySigS > 0.5f
        val m3GlassActive = virtualGlass.maxBokehRadiusPx > 0.35f ||
            virtualGlass.keyIntensity > 1e-4f ||
            virtualGlass.rimIntensity > 1e-4f
        val m3HalActive = virtualGlass.halationStrength > 1e-4f
        val m2LutActive = lutStrength > 1e-4f && lutRgba16f != null

        return listOf(
            DarkroomNodeDescriptor(
                DarkroomNodeStage.LINEAR_INPUT,
                isActive = true,
                summary = "${width}×${height} RGB16F Linear Radiance",
                tileCount256 = tiles
            ),
            DarkroomNodeDescriptor(
                DarkroomNodeStage.N4_DEHAZE_GLARE,
                isActive = n4Active,
                summary = if (n4Active) {
                    "β=${"%.2f".format(dehazeGlare.dehazeBeta)} · Glare ${(dehazeGlare.softwareGlareSuppression * 100).toInt()}%"
                } else "Bypassed",
                tileCount256 = if (n4Active) tiles else 0
            ),
            DarkroomNodeDescriptor(
                DarkroomNodeStage.M4_MATERIAL_DSP,
                isActive = m4Active,
                summary = if (m4Active) {
                    "Skin ${(materialDsp.skinTextureKeep * 100).toInt()}% · Struct ${"%.2f".format(materialDsp.structureMicroContrast)}"
                } else "Bypassed",
                tileCount256 = if (m4Active) tiles else 0
            ),
            DarkroomNodeDescriptor(
                DarkroomNodeStage.M3_VIRTUAL_GLASS,
                isActive = m3GlassActive,
                summary = if (m3GlassActive) {
                    "${virtualGlass.lensProfile.displayName} · CoC ${virtualGlass.maxBokehRadiusPx.toInt()}px"
                } else "Bypassed",
                tileCount256 = if (m3GlassActive) tiles else 0
            ),
            DarkroomNodeDescriptor(
                DarkroomNodeStage.M3_FILM_HALATION,
                isActive = m3HalActive,
                summary = if (m3HalActive) {
                    "T=${"%.2f".format(virtualGlass.halationThreshold)} · k=${"%.2f".format(virtualGlass.halationStrength)}"
                } else "Bypassed",
                tileCount256 = if (m3HalActive) tiles else 0
            ),
            DarkroomNodeDescriptor(
                DarkroomNodeStage.N5_AGX_TONEMAP,
                isActive = true,
                summary = "EV ${"%+.2f".format(exposureEv)} · AgX Inset→Sigmoid→Outset→sRGB",
                tileCount256 = tiles
            ),
            DarkroomNodeDescriptor(
                DarkroomNodeStage.M2_OKLAB_LUT,
                isActive = m2LutActive,
                summary = if (m2LutActive) {
                    "${lutSize}³ OKLab LUT @ ${(lutStrength * 100).toInt()}%"
                } else "Bypassed (Identity)",
                tileCount256 = if (m2LutActive) tiles else 0
            )
        )
    }

    companion object {
        const val DEFAULT_PREVIEW_MAX_EDGE_PX = 1024

        /**
         * Computes aspect-preserving preview dimensions bounded by [maxLongEdgePx] (default 1024px)
         * for fast tiled DarkroomGlGraph interactive preview rendering.
         */
        fun computePreviewDimensions(
            srcWidth: Int,
            srcHeight: Int,
            maxLongEdgePx: Int = DEFAULT_PREVIEW_MAX_EDGE_PX
        ): Pair<Int, Int> {
            val w = srcWidth.coerceAtLeast(1)
            val h = srcHeight.coerceAtLeast(1)
            val maxEdge = maxOf(w, h)
            if (maxEdge <= maxLongEdgePx) return w to h
            val scale = maxLongEdgePx.toFloat() / maxEdge.toFloat()
            val outW = (w * scale).toInt().coerceAtLeast(1)
            val outH = (h * scale).toInt().coerceAtLeast(1)
            return outW to outH
        }
    }
}

/**
 * Offscreen Tiled OpenGL ES 3.2 Darkroom Render Graph.
 *
 * Chains all linear-light stages in GL_RGBA16F ping-pong FBOs using 256×256 scissored sub-tiles
 * with glFenceSync + glFlush (Section 7 watchdog protection), deferring AgX tone-mapping strictly
 * to Stage 3 before applying the final 33³ OKLab 3D LUT and reading back sRGB RGBA8 bytes.
 */
class DarkroomGlGraph(
    private val context: Context
) {
    private val quadVertices: FloatBuffer = ByteBuffer.allocateDirect(4 * 4 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(
                floatArrayOf(
                    -1f, -1f, 0f, 0f,
                     1f, -1f, 1f, 0f,
                    -1f,  1f, 0f, 1f,
                     1f,  1f, 1f, 1f
                )
            )
            position(0)
        }

    /**
     * Executes the complete linear-to-AgX-to-LUT pipeline in an isolated offscreen EGL Pbuffer context
     * and destroys EGL immediately on exit (matching A2 :darkroom lifecycle: RENDER -> destroy EGL).
     *
     * @param linearRgba16f packed RGBA16F half-float linear radiance pixels (width * height * 4 shorts)
     * @param depthR16f optional relative inverse depth (width * height floats in [0, 1])
     * @param maskA8 optional packed RGBA8 masks (R=sky, G=water, B=skin, A=foliage)
     * @param maskB8 optional packed R8 structure mask
     * @return sRGB RGBA8 byte array (width * height * 4 bytes) ready for JPEG encoding
     */
    fun renderOffscreenToRgba8(
        width: Int,
        height: Int,
        linearRgba16f: ShortArray,
        config: DarkroomRenderConfig,
        depthR16f: FloatArray? = null,
        maskA8: ByteArray? = null,
        maskB8: ByteArray? = null
    ): ByteArray {
        require(width > 0 && height > 0) { "Invalid render dimensions ${width}x${height}" }
        val expectedPixels = width.toLong() * height.toLong()
        require(linearRgba16f.size.toLong() == expectedPixels * 4L) {
            "linearRgba16f length ${linearRgba16f.size} != ${expectedPixels * 4L}"
        }

        val egl = EglCore().also { it.init() }
        var pbuffer: EGLSurface = EGL14.EGL_NO_SURFACE
        val allocatedTextures = mutableListOf<Int>()
        val allocatedFbos = mutableListOf<Int>()
        val allocatedPrograms = mutableListOf<Int>()

        try {
            pbuffer = egl.createOffscreenPbufferSurface(16, 16)
            egl.makeCurrent(pbuffer)

            val vertSrc = readAsset("shaders/preview_lut.vert")
            val identityMat = floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f
            )

            // Upload input linear RGBA16F texture & allocate ping-pong RGBA16F textures
            val texPing = uploadRgba16f(width, height, linearRgba16f).also { allocatedTextures.add(it) }
            val texPong = TiledGlExecutor.createRgba16fTexture(width, height).also { allocatedTextures.add(it) }
            val texDepth = uploadDepthOrFallback(width, height, depthR16f).also { allocatedTextures.add(it) }
            val texMaskA = uploadMaskRgba8OrFallback(width, height, maskA8).also { allocatedTextures.add(it) }
            val texMaskB = uploadMaskR8OrFallback(width, height, maskB8).also { allocatedTextures.add(it) }

            val fboPing = createFbo(texPing).also { allocatedFbos.add(it) }
            val fboPong = createFbo(texPong).also { allocatedFbos.add(it) }

            var srcTex = texPing
            var dstTex = texPong
            var dstFbo = fboPong

            fun swapPingPong() {
                if (srcTex == texPing) {
                    srcTex = texPong
                    dstTex = texPing
                    dstFbo = fboPing
                } else {
                    srcTex = texPing
                    dstTex = texPong
                    dstFbo = fboPong
                }
            }

            // Pass 1: N4 Depth-Scaled Koschmieder Dehaze & Software Specular Glare Suppression
            if (config.dehazeGlare.dehazeBeta > 1e-4f || config.dehazeGlare.softwareGlareSuppression > 1e-4f) {
                val prog = compileProgram(vertSrc, readAsset("shaders/n4_dehaze_glare.frag"))
                    .also { allocatedPrograms.add(it) }
                GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, dstFbo)
                GLES32.glUseProgram(prog)
                GLES32.glUniformMatrix4fv(GLES32.glGetUniformLocation(prog, "uTexMatrix"), 1, false, identityMat, 0)
                GLES32.glUniform2f(GLES32.glGetUniformLocation(prog, "uCropScale"), 1f, 1f)
                bind2d(prog, "uLinearTex", 0, srcTex)
                bind2d(prog, "uDepthTex", 1, texDepth)
                bind2d(prog, "uMaskTexA", 2, texMaskA)
                GLES32.glUniform3fv(GLES32.glGetUniformLocation(prog, "uAtmosphericLight"), 1, config.atmosphericLightRgb, 0)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uDehazeBeta"), config.dehazeGlare.dehazeBeta)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uTransmissionFloor"), config.dehazeGlare.transmissionFloor)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uGlareSuppression"), config.dehazeGlare.softwareGlareSuppression)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uAlphaDiffuse"), config.dehazeGlare.alphaDiffuse)
                TiledGlExecutor.dispatchTiledFragmentPass(width, height, config.tileSize) { drawFullscreenQuad() }
                swapPingPong()
            }

            // Pass 2: M4 Material-Aware Anti-Slop DSP
            val m4 = config.materialDsp
            if (m4.structureMicroContrast > 1e-4f || m4.grainStrength > 1e-5f || m4.skinTextureKeep < 0.999f) {
                val prog = compileProgram(vertSrc, readAsset("shaders/m4_material_dsp.frag"))
                    .also { allocatedPrograms.add(it) }
                GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, dstFbo)
                GLES32.glUseProgram(prog)
                GLES32.glUniformMatrix4fv(GLES32.glGetUniformLocation(prog, "uTexMatrix"), 1, false, identityMat, 0)
                GLES32.glUniform2f(GLES32.glGetUniformLocation(prog, "uCropScale"), 1f, 1f)
                bind2d(prog, "uLinearTex", 0, srcTex)
                bind2d(prog, "uMaskTexA", 1, texMaskA)
                bind2d(prog, "uMaskTexB", 2, texMaskB)
                GLES32.glUniform2f(GLES32.glGetUniformLocation(prog, "uTexelSize"), 1f / width, 1f / height)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uSkySigS"), m4.skySigS)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uSkySigR"), m4.skySigR)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uSkinTextureKeep"), m4.skinTextureKeep)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uMicroContrast"), m4.structureMicroContrast)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uHaloClamp"), m4.haloClamp)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uGrainStrength"), m4.grainStrength)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uGrainSeed"), 13.37f)
                TiledGlExecutor.dispatchTiledFragmentPass(width, height, config.tileSize) { drawFullscreenQuad() }
                swapPingPong()
            }

            // Pass 3: M3 Virtual Glass & 3D Key/Rim Relighting
            val vg = config.virtualGlass
            if (vg.maxBokehRadiusPx > 0.35f || vg.keyIntensity > 1e-4f || vg.rimIntensity > 1e-4f) {
                val prog = compileProgram(vertSrc, readAsset("shaders/m3_virtual_glass_relight.frag"))
                    .also { allocatedPrograms.add(it) }
                GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, dstFbo)
                GLES32.glUseProgram(prog)
                GLES32.glUniformMatrix4fv(GLES32.glGetUniformLocation(prog, "uTexMatrix"), 1, false, identityMat, 0)
                GLES32.glUniform2f(GLES32.glGetUniformLocation(prog, "uCropScale"), 1f, 1f)
                bind2d(prog, "uLinearTex", 0, srcTex)
                bind2d(prog, "uDepthTex", 1, texDepth)
                GLES32.glUniform2f(GLES32.glGetUniformLocation(prog, "uTexelSize"), 1f / width, 1f / height)
                GLES32.glUniform1i(GLES32.glGetUniformLocation(prog, "uLensProfile"), vg.lensProfile.shaderId)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uFocusDepth"), vg.focusDepth)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uMaxBokehRadiusPx"), vg.maxBokehRadiusPx)
                GLES32.glUniform1i(GLES32.glGetUniformLocation(prog, "uNumSamples"), vg.numSamples)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uCatsEyeStrength"), vg.catsEyeStrength)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uSwirlStrength"), vg.swirlStrength)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uReliefScale"), 2.4f)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uZScale"), 0.85f)
                GLES32.glUniform3fv(GLES32.glGetUniformLocation(prog, "uKeyLightPos"), 1, config.keyLightPos, 0)
                GLES32.glUniform3fv(GLES32.glGetUniformLocation(prog, "uKeyLightColor"), 1, config.keyLightColor, 0)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uKeyIntensity"), vg.keyIntensity)
                GLES32.glUniform3fv(GLES32.glGetUniformLocation(prog, "uRimLightDir"), 1, config.rimLightDir, 0)
                GLES32.glUniform3fv(GLES32.glGetUniformLocation(prog, "uRimLightColor"), 1, config.rimLightColor, 0)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uRimIntensity"), vg.rimIntensity)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(prog, "uRimPower"), 2.5f)
                TiledGlExecutor.dispatchTiledFragmentPass(width, height, config.tileSize) { drawFullscreenQuad() }
                swapPingPong()
            }

            // Pass 4: M3 Dual Kawase Film Halation (Extract -> Down -> Up -> Additive Composite)
            if (vg.halationStrength > 1e-4f) {
                val halProg = compileProgram(vertSrc, readAsset("shaders/m3_film_halation.frag"))
                    .also { allocatedPrograms.add(it) }
                val halfW = (width / 2).coerceAtLeast(1)
                val halfH = (height / 2).coerceAtLeast(1)
                val halTexA = TiledGlExecutor.createRgba16fTexture(halfW, halfH).also { allocatedTextures.add(it) }
                val halTexB = TiledGlExecutor.createRgba16fTexture(halfW, halfH).also { allocatedTextures.add(it) }
                val halFboA = createFbo(halTexA).also { allocatedFbos.add(it) }
                val halFboB = createFbo(halTexB).also { allocatedFbos.add(it) }

                GLES32.glUseProgram(halProg)
                GLES32.glUniformMatrix4fv(GLES32.glGetUniformLocation(halProg, "uTexMatrix"), 1, false, identityMat, 0)
                GLES32.glUniform2f(GLES32.glGetUniformLocation(halProg, "uCropScale"), 1f, 1f)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(halProg, "uHalationThreshold"), vg.halationThreshold)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(halProg, "uHalationStrength"), vg.halationStrength)

                // Mode 0: Threshold extract to half-res
                GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, halFboA)
                GLES32.glUniform1i(GLES32.glGetUniformLocation(halProg, "uPassMode"), 0)
                bind2d(halProg, "uPrimaryTex", 0, srcTex)
                TiledGlExecutor.dispatchTiledFragmentPass(halfW, halfH, config.tileSize) { drawFullscreenQuad() }

                // Mode 1: Kawase Downsample
                GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, halFboB)
                GLES32.glUniform1i(GLES32.glGetUniformLocation(halProg, "uPassMode"), 1)
                GLES32.glUniform2f(GLES32.glGetUniformLocation(halProg, "uTexelSize"), 1f / halfW, 1f / halfH)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(halProg, "uKawaseOffset"), 1.5f)
                bind2d(halProg, "uPrimaryTex", 0, halTexA)
                TiledGlExecutor.dispatchTiledFragmentPass(halfW, halfH, config.tileSize) { drawFullscreenQuad() }

                // Mode 2: Kawase Upsample
                GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, halFboA)
                GLES32.glUniform1i(GLES32.glGetUniformLocation(halProg, "uPassMode"), 2)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(halProg, "uKawaseOffset"), 2.0f)
                bind2d(halProg, "uPrimaryTex", 0, halTexB)
                TiledGlExecutor.dispatchTiledFragmentPass(halfW, halfH, config.tileSize) { drawFullscreenQuad() }

                // Mode 3: Additive composite onto full-res linear buffer
                GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, dstFbo)
                GLES32.glUniform1i(GLES32.glGetUniformLocation(halProg, "uPassMode"), 3)
                bind2d(halProg, "uPrimaryTex", 0, srcTex)
                bind2d(halProg, "uHalationBlurTex", 1, halTexA)
                TiledGlExecutor.dispatchTiledFragmentPass(width, height, config.tileSize) { drawFullscreenQuad() }
                swapPingPong()
            }

            // Pass 5 (Stage 3): N5 AgX Highlight Roll-Off -> sRGB
            val agxProg = compileProgram(vertSrc, readAsset("shaders/agx_tonemap.frag"))
                .also { allocatedPrograms.add(it) }
            val srgbTex = createRgba8Texture(width, height).also { allocatedTextures.add(it) }
            val srgbFbo = createFbo(srgbTex).also { allocatedFbos.add(it) }

            GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, srgbFbo)
            GLES32.glUseProgram(agxProg)
            GLES32.glUniformMatrix4fv(GLES32.glGetUniformLocation(agxProg, "uTexMatrix"), 1, false, identityMat, 0)
            GLES32.glUniform2f(GLES32.glGetUniformLocation(agxProg, "uCropScale"), 1f, 1f)
            bind2d(agxProg, "uLinearRadianceTex", 0, srcTex)
            GLES32.glUniform1f(GLES32.glGetUniformLocation(agxProg, "uExposureScale"), 2.0.pow(config.exposureEv.toDouble()).toFloat())
            TiledGlExecutor.dispatchTiledFragmentPass(width, height, config.tileSize) { drawFullscreenQuad() }

            var finalFbo = srgbFbo

            // Pass 6: M2 33^3 OKLab 3D LUT (optional)
            val lutData = config.lutRgba16f
            if (config.lutStrength > 1e-4f && lutData != null && PreviewLutRenderer.isValidLutUpload(lutData.size, config.lutSize)) {
                val lutProg = compileProgram(vertSrc, readAsset("shaders/darkroom_lut_output.frag"))
                    .also { allocatedPrograms.add(it) }
                val lutTex3d = uploadLut3d(lutData, config.lutSize).also { allocatedTextures.add(it) }
                val outTex = createRgba8Texture(width, height).also { allocatedTextures.add(it) }
                val outFbo = createFbo(outTex).also { allocatedFbos.add(it) }

                GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, outFbo)
                GLES32.glUseProgram(lutProg)
                GLES32.glUniformMatrix4fv(GLES32.glGetUniformLocation(lutProg, "uTexMatrix"), 1, false, identityMat, 0)
                GLES32.glUniform2f(GLES32.glGetUniformLocation(lutProg, "uCropScale"), 1f, 1f)
                bind2d(lutProg, "uSrgbTex", 0, srgbTex)
                GLES32.glActiveTexture(GLES32.GL_TEXTURE1)
                GLES32.glBindTexture(GLES30.GL_TEXTURE_3D, lutTex3d)
                GLES32.glUniform1i(GLES32.glGetUniformLocation(lutProg, "uLutTex"), 1)
                GLES32.glUniform1f(GLES32.glGetUniformLocation(lutProg, "uLutSize"), config.lutSize.toFloat())
                GLES32.glUniform1f(GLES32.glGetUniformLocation(lutProg, "uLutStrength"), config.lutStrength)
                GLES32.glUniform1i(GLES32.glGetUniformLocation(lutProg, "uSoftProofMode"), config.softProofMode)
                TiledGlExecutor.dispatchTiledFragmentPass(width, height, config.tileSize) { drawFullscreenQuad() }
                finalFbo = outFbo
            }

            // Readback sRGB RGBA8 buffer
            GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, finalFbo)
            val outBuf = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
            GLES32.glReadPixels(0, 0, width, height, GLES32.GL_RGBA, GLES32.GL_UNSIGNED_BYTE, outBuf)
            val result = ByteArray(width * height * 4)
            outBuf.position(0)
            outBuf.get(result)
            return result
        } finally {
            if (allocatedFbos.isNotEmpty()) GLES32.glDeleteFramebuffers(allocatedFbos.size, allocatedFbos.toIntArray(), 0)
            if (allocatedTextures.isNotEmpty()) GLES32.glDeleteTextures(allocatedTextures.size, allocatedTextures.toIntArray(), 0)
            allocatedPrograms.forEach { GLES32.glDeleteProgram(it) }
            egl.destroySurface(pbuffer)
            egl.release()
        }
    }

    private fun drawFullscreenQuad() {
        quadVertices.position(0)
        GLES32.glEnableVertexAttribArray(0)
        GLES32.glVertexAttribPointer(0, 2, GLES32.GL_FLOAT, false, 16, quadVertices)
        quadVertices.position(2)
        GLES32.glEnableVertexAttribArray(1)
        GLES32.glVertexAttribPointer(1, 2, GLES32.GL_FLOAT, false, 16, quadVertices)
        GLES32.glDrawArrays(GLES32.GL_TRIANGLE_STRIP, 0, 4)
        GLES32.glDisableVertexAttribArray(0)
        GLES32.glDisableVertexAttribArray(1)
    }

    private fun bind2d(prog: Int, uniform: String, unit: Int, texId: Int) {
        GLES32.glActiveTexture(GLES32.GL_TEXTURE0 + unit)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, texId)
        GLES32.glUniform1i(GLES32.glGetUniformLocation(prog, uniform), unit)
    }

    private fun createFbo(colorTexId: Int): Int {
        val ids = IntArray(1)
        GLES32.glGenFramebuffers(1, ids, 0)
        GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, ids[0])
        GLES32.glFramebufferTexture2D(
            GLES32.GL_FRAMEBUFFER, GLES32.GL_COLOR_ATTACHMENT0,
            GLES32.GL_TEXTURE_2D, colorTexId, 0
        )
        GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, 0)
        return ids[0]
    }

    private fun createRgba8Texture(width: Int, height: Int): Int {
        val ids = IntArray(1)
        GLES32.glGenTextures(1, ids, 0)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, ids[0])
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MIN_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MAG_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_S, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_T, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexImage2D(
            GLES32.GL_TEXTURE_2D, 0, GLES32.GL_RGBA8,
            width, height, 0, GLES32.GL_RGBA, GLES32.GL_UNSIGNED_BYTE, null
        )
        return ids[0]
    }

    private fun uploadRgba16f(width: Int, height: Int, shorts: ShortArray): Int {
        val buf: ShortBuffer = ByteBuffer.allocateDirect(shorts.size * 2)
            .order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(shorts); position(0) }
        return TiledGlExecutor.createRgba16fTexture(width, height, buf)
    }

    private fun uploadDepthOrFallback(width: Int, height: Int, depth: FloatArray?): Int {
        val w = if (depth != null && depth.size == width * height) width else 1
        val h = if (depth != null && depth.size == width * height) height else 1
        val data = depth?.takeIf { it.size == w * h } ?: floatArrayOf(0.5f)
        val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(data); position(0) }
        val ids = IntArray(1)
        GLES32.glGenTextures(1, ids, 0)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, ids[0])
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MIN_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MAG_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_S, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_T, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexImage2D(GLES32.GL_TEXTURE_2D, 0, GLES30.GL_R32F, w, h, 0, GLES30.GL_RED, GLES32.GL_FLOAT, buf)
        return ids[0]
    }

    private fun uploadMaskRgba8OrFallback(width: Int, height: Int, bytes: ByteArray?): Int {
        val valid = bytes != null && bytes.size == width * height * 4
        val w = if (valid) width else 1
        val h = if (valid) height else 1
        val data = if (valid) bytes else byteArrayOf(0, 0, 0, 0)
        val buf = ByteBuffer.allocateDirect(data.size).order(ByteOrder.nativeOrder()).apply { put(data); position(0) }
        val ids = IntArray(1)
        GLES32.glGenTextures(1, ids, 0)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, ids[0])
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MIN_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MAG_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_S, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_T, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexImage2D(GLES32.GL_TEXTURE_2D, 0, GLES32.GL_RGBA8, w, h, 0, GLES32.GL_RGBA, GLES32.GL_UNSIGNED_BYTE, buf)
        return ids[0]
    }

    private fun uploadMaskR8OrFallback(width: Int, height: Int, bytes: ByteArray?): Int {
        val valid = bytes != null && bytes.size == width * height
        val w = if (valid) width else 1
        val h = if (valid) height else 1
        val data = if (valid) bytes else byteArrayOf(0)
        val buf = ByteBuffer.allocateDirect(data.size).order(ByteOrder.nativeOrder()).apply { put(data); position(0) }
        val ids = IntArray(1)
        GLES32.glGenTextures(1, ids, 0)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, ids[0])
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MIN_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MAG_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_S, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_T, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexImage2D(GLES32.GL_TEXTURE_2D, 0, GLES30.GL_R8, w, h, 0, GLES30.GL_RED, GLES32.GL_UNSIGNED_BYTE, buf)
        return ids[0]
    }

    private fun uploadLut3d(rgba16f: ShortArray, size: Int): Int {
        val buf = ByteBuffer.allocateDirect(rgba16f.size * 2).order(ByteOrder.nativeOrder())
            .asShortBuffer().apply { put(rgba16f); position(0) }
        val ids = IntArray(1)
        GLES32.glGenTextures(1, ids, 0)
        GLES32.glBindTexture(GLES30.GL_TEXTURE_3D, ids[0])
        GLES32.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES32.GL_TEXTURE_MIN_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES32.GL_TEXTURE_MAG_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES32.GL_TEXTURE_WRAP_S, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES32.GL_TEXTURE_WRAP_T, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES32.GL_TEXTURE_WRAP_R, GLES32.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA16F,
            size, size, size, 0, GLES32.GL_RGBA, GLES30.GL_HALF_FLOAT, buf
        )
        return ids[0]
    }

    private fun readAsset(path: String): String =
        context.assets.open(path).bufferedReader().use { it.readText() }

    private fun compileProgram(vertSrc: String, fragSrc: String): Int {
        val vs = compileShader(GLES32.GL_VERTEX_SHADER, vertSrc)
        val fs = compileShader(GLES32.GL_FRAGMENT_SHADER, fragSrc)
        val prog = GLES32.glCreateProgram()
        GLES32.glAttachShader(prog, vs)
        GLES32.glAttachShader(prog, fs)
        GLES32.glLinkProgram(prog)
        val status = IntArray(1)
        GLES32.glGetProgramiv(prog, GLES32.GL_LINK_STATUS, status, 0)
        check(status[0] != 0) { "Darkroom shader link failed: ${GLES32.glGetProgramInfoLog(prog)}" }
        GLES32.glDeleteShader(vs)
        GLES32.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES32.glCreateShader(type)
        GLES32.glShaderSource(shader, src)
        GLES32.glCompileShader(shader)
        val status = IntArray(1)
        GLES32.glGetShaderiv(shader, GLES32.GL_COMPILE_STATUS, status, 0)
        check(status[0] != 0) { "Darkroom shader compile failed: ${GLES32.glGetShaderInfoLog(shader)}" }
        return shader
    }
}
