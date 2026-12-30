package com.sniperoftdm.emberfrost.gl

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLES32
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.sniperoftdm.emberfrost.nativecore.EmberfrostNative
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer

/**
 * M2 + N6 Live Preview Pipeline:
 *   Camera2 -> SurfaceTexture (OES) -> GLES 3.2 Fragment Shader (33^3 3D LUT + Focus Peaking) -> SurfaceView
 */
class PreviewLutRenderer(
    private val context: Context
) {
    private var glThread: HandlerThread? = null
    private var glHandler: Handler? = null

    private var eglCore: EglCore? = null
    private var windowSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var programId: Int = 0
    private var oesTexId: Int = 0
    private var lutTexId: Int = 0
    private var lutSize: Int = 33

    private var cameraSurfaceTexture: SurfaceTexture? = null
    private val texMatrix = FloatArray(16)

    @Volatile var lutStrength: Float = 1.0f
    @Volatile var focusPeakingEnabled: Boolean = false
    @Volatile var focusPeakingThreshold: Float = 0.22f
    @Volatile var focusPeakingIntensity: Float = 0.88f
    @Volatile var focusPeakingColor: FocusPeakingColor = FocusPeakingColor.EMBER
    @Volatile var zebraEnabled: Boolean = false
    @Volatile var zebraThresholdIre: Float = 0.95f
    @Volatile var exposurePeaking: ExposurePeakingConfig = ExposurePeakingConfig()
    @Volatile var falseColorEnabled: Boolean = false
    @Volatile var falseColorPalette: FalseColorPalette = FalseColorPalette.EMBERFROST_STUDIO
    @Volatile var focusLoupeEnabled: Boolean = false
    @Volatile var focusLoupeCenterX: Float = 0.5f
    @Volatile var focusLoupeCenterY: Float = 0.5f
    @Volatile var focusLoupeZoom: Float = 4.0f
    @Volatile var desqueezeFactor: Float = 1.0f
    @Volatile var logPreviewProfile: LogPreviewProfile = LogPreviewProfile.REC709_NONE
    @Volatile var clippingMapEnabled: Boolean = false
    private var zebraPhase: Float = 0.0f

    fun applyMonitorState(state: PreviewMonitorState) {
        lutStrength = state.lutStrength
        focusPeakingEnabled = state.effectiveFocusPeakingActive
        focusPeakingThreshold = state.focusPeakingThreshold
        focusPeakingIntensity = state.focusPeakingIntensity
        focusPeakingColor = state.focusPeakingColor
        zebraEnabled = state.zebraEnabled
        zebraThresholdIre = state.zebraThresholdIre
        exposurePeaking = state.exposurePeaking
        falseColorEnabled = state.falseColorEnabled
        falseColorPalette = state.falseColorPalette
        focusLoupeEnabled = state.focusLoupeEnabled
        focusLoupeCenterX = state.focusLoupeCenterX
        focusLoupeCenterY = state.focusLoupeCenterY
        focusLoupeZoom = state.focusLoupeZoom
        desqueezeFactor = state.anamorphicDesqueeze.factor
        logPreviewProfile = state.logPreviewProfile
        clippingMapEnabled = state.clippingMapEnabled
    }

    private var viewportW: Int = 1080
    private var viewportH: Int = 1920
    @Volatile private var cameraBufferW: Int = 1920
    @Volatile private var cameraBufferH: Int = 1440
    @Volatile private var sensorOrientationDeg: Int = 90

    fun setCameraPreviewDimensions(width: Int, height: Int, sensorOrientation: Int = 90) {
        if (width > 0 && height > 0) {
            cameraBufferW = width
            cameraBufferH = height
            sensorOrientationDeg = sensorOrientation
        }
    }

    private val quadVertices: FloatBuffer = ByteBuffer.allocateDirect(4 * 4 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            // x, y, u, v (triangle strip)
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

    fun start(outputSurface: Surface, width: Int, height: Int, onSurfaceTextureReady: (SurfaceTexture) -> Unit) {
        stop()
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)

        val thread = HandlerThread("EmberfrostGLPreview").also { it.start() }
        val handler = Handler(thread.looper)
        glThread = thread
        glHandler = handler

        handler.post {
            val core = EglCore().also { it.init() }
            eglCore = core
            windowSurface = core.createWindowSurface(outputSurface)
            core.makeCurrent(windowSurface)

            programId = compileProgram(
                readAssetText("shaders/preview_lut.vert"),
                readAssetText("shaders/preview_lut.frag")
            )
            oesTexId = createOesTexture()
            val identityLut = EmberfrostNative.createIdentityLutRgba16f(lutSize)
                ?: error("Failed to create identity LUT for size $lutSize")
            lutTexId = createLut3dTexture(identityLut, lutSize)

            val st = SurfaceTexture(oesTexId).apply {
                setOnFrameAvailableListener({ renderFrame() }, handler)
            }
            cameraSurfaceTexture = st
            onSurfaceTextureReady(st)
        }
    }

    fun updateViewport(width: Int, height: Int) {
        glHandler?.post {
            viewportW = width.coerceAtLeast(1)
            viewportH = height.coerceAtLeast(1)
        }
    }

    /**
     * Uploads a packed RGBA16F 3D LUT to GL_TEXTURE_3D.
     * Validates size in [2, 129] and rgba16f.size == size^3 * 4 using 64-bit math.
     * Returns false and ignores the upload if validation fails.
     */
    fun uploadLutRgba16f(rgba16f: ShortArray, size: Int = 33): Boolean {
        if (!isValidLutUpload(rgba16f.size, size)) {
            return false
        }
        glHandler?.post {
            if (lutTexId == 0) return@post
            lutSize = size
            val buf: ShortBuffer = ByteBuffer.allocateDirect(rgba16f.size * 2)
                .order(ByteOrder.nativeOrder())
                .asShortBuffer()
                .apply {
                    put(rgba16f)
                    position(0)
                }
            GLES32.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
            GLES30.glTexImage3D(
                GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA16F,
                size, size, size, 0, GLES32.GL_RGBA, GLES30.GL_HALF_FLOAT, buf
            )
            GLES32.glBindTexture(GLES30.GL_TEXTURE_3D, 0)
        }
        return true
    }

    private fun renderFrame() {
        val st = cameraSurfaceTexture ?: return
        val core = eglCore ?: return
        if (windowSurface == EGL14.EGL_NO_SURFACE || programId == 0) return

        st.updateTexImage()
        st.getTransformMatrix(texMatrix)

        GLES32.glViewport(0, 0, viewportW, viewportH)
        GLES32.glUseProgram(programId)

        GLES32.glUniformMatrix4fv(GLES32.glGetUniformLocation(programId, "uTexMatrix"), 1, false, texMatrix, 0)
        // Compute exact center-crop UV scale so preview has 1:1 geometry with ZERO stretch
        val rotated = (sensorOrientationDeg % 180) != 0
        val camW = if (rotated) cameraBufferH.toFloat() else cameraBufferW.toFloat()
        val camH = if (rotated) cameraBufferW.toFloat() else cameraBufferH.toFloat()
        val camAspect = (camW / camH.coerceAtLeast(1f)).coerceAtLeast(0.1f)
        val viewAspect = (viewportW.toFloat() / viewportH.coerceAtLeast(1).toFloat()).coerceAtLeast(0.1f)
        val cropX = if (camAspect > viewAspect) (viewAspect / camAspect).coerceIn(0.2f, 1.0f) else 1.0f
        val cropY = if (viewAspect > camAspect) (camAspect / viewAspect).coerceIn(0.2f, 1.0f) else 1.0f
        GLES32.glUniform2f(GLES32.glGetUniformLocation(programId, "uCropScale"), cropX, cropY)
        GLES32.glUniform1f(GLES32.glGetUniformLocation(programId, "uLutSize"), lutSize.toFloat())
        GLES32.glUniform1f(GLES32.glGetUniformLocation(programId, "uLutStrength"), lutStrength)
        GLES32.glUniform1i(GLES32.glGetUniformLocation(programId, "uFocusPeakingOn"), if (focusPeakingEnabled) 1 else 0)
        GLES32.glUniform1f(GLES32.glGetUniformLocation(programId, "uPeakThreshold"), focusPeakingThreshold)
        GLES32.glUniform1f(GLES32.glGetUniformLocation(programId, "uPeakIntensity"), focusPeakingIntensity.coerceIn(0.2f, 1.0f))
        val pc = focusPeakingColor
        GLES32.glUniform3f(GLES32.glGetUniformLocation(programId, "uPeakingColor"), pc.r, pc.g, pc.b)
        GLES32.glUniform1i(GLES32.glGetUniformLocation(programId, "uZebraOn"), if (zebraEnabled) 1 else 0)
        GLES32.glUniform1f(GLES32.glGetUniformLocation(programId, "uZebraThreshold"), zebraThresholdIre.coerceIn(0.65f, 0.995f))
        zebraPhase = (zebraPhase + 0.03f) % 1.0f
        GLES32.glUniform1f(GLES32.glGetUniformLocation(programId, "uZebraPhase"), zebraPhase)
        val ep = exposurePeaking
        GLES32.glUniform1i(GLES32.glGetUniformLocation(programId, "uExpPeakOn"), if (ep.enabled) 1 else 0)
        GLES32.glUniform1f(GLES32.glGetUniformLocation(programId, "uExpPeakThreshold"), ep.thresholdIre.coerceIn(0.70f, 0.995f))
        GLES32.glUniform3f(GLES32.glGetUniformLocation(programId, "uExpPeakColor"), ep.highlightR, ep.highlightG, ep.highlightB)
        GLES32.glUniform1i(GLES32.glGetUniformLocation(programId, "uExpPeakShadowOn"), if (ep.shadowCrushEnabled) 1 else 0)
        GLES32.glUniform1f(GLES32.glGetUniformLocation(programId, "uExpPeakShadowThresh"), ep.shadowThresholdIre.coerceIn(0.005f, 0.12f))
        GLES32.glUniform1i(GLES32.glGetUniformLocation(programId, "uFalseColorOn"), if (falseColorEnabled) 1 else 0)
        val palette = falseColorPalette
        GLES32.glUniform1fv(GLES32.glGetUniformLocation(programId, "uFcThresholds"), 10, palette.toShaderThresholds(), 0)
        GLES32.glUniform3fv(GLES32.glGetUniformLocation(programId, "uFcColors"), 11, palette.toShaderRgbTriples(), 0)
        GLES32.glUniform1i(GLES32.glGetUniformLocation(programId, "uLoupeOn"), if (focusLoupeEnabled) 1 else 0)
        GLES32.glUniform2f(GLES32.glGetUniformLocation(programId, "uLoupeCenter"), focusLoupeCenterX, focusLoupeCenterY)
        GLES32.glUniform1f(GLES32.glGetUniformLocation(programId, "uLoupeZoom"), focusLoupeZoom.coerceIn(2.0f, 8.0f))
        GLES32.glUniform2f(
            GLES32.glGetUniformLocation(programId, "uTexelSize"),
            1.0f / viewportW.toFloat(),
            1.0f / viewportH.toFloat()
        )
        GLES32.glUniform1f(GLES32.glGetUniformLocation(programId, "uDesqueezeFactor"), desqueezeFactor.coerceIn(1.0f, 2.5f))
        GLES32.glUniform1i(GLES32.glGetUniformLocation(programId, "uLogPreviewMode"), logPreviewProfile.shaderId)
        GLES32.glUniform1i(GLES32.glGetUniformLocation(programId, "uClippingMapOn"), if (clippingMapEnabled) 1 else 0)

        GLES32.glActiveTexture(GLES32.GL_TEXTURE0)
        GLES32.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
        GLES32.glUniform1i(GLES32.glGetUniformLocation(programId, "uCameraTex"), 0)

        GLES32.glActiveTexture(GLES32.GL_TEXTURE1)
        GLES32.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
        GLES32.glUniform1i(GLES32.glGetUniformLocation(programId, "uLutTex"), 1)

        quadVertices.position(0)
        GLES32.glEnableVertexAttribArray(0)
        GLES32.glVertexAttribPointer(0, 2, GLES32.GL_FLOAT, false, 16, quadVertices)

        quadVertices.position(2)
        GLES32.glEnableVertexAttribArray(1)
        GLES32.glVertexAttribPointer(1, 2, GLES32.GL_FLOAT, false, 16, quadVertices)

        GLES32.glDrawArrays(GLES32.GL_TRIANGLE_STRIP, 0, 4)

        GLES32.glDisableVertexAttribArray(0)
        GLES32.glDisableVertexAttribArray(1)
        core.swapBuffers(windowSurface)
    }

    fun stop() {
        val handler = glHandler
        if (handler != null) {
            handler.post {
                runCatching { cameraSurfaceTexture?.release() }
                cameraSurfaceTexture = null
                if (oesTexId != 0) GLES32.glDeleteTextures(1, intArrayOf(oesTexId), 0)
                if (lutTexId != 0) GLES32.glDeleteTextures(1, intArrayOf(lutTexId), 0)
                if (programId != 0) GLES32.glDeleteProgram(programId)
                oesTexId = 0
                lutTexId = 0
                programId = 0
                eglCore?.destroySurface(windowSurface)
                windowSurface = EGL14.EGL_NO_SURFACE
                eglCore?.release()
                eglCore = null
            }
        }
        glThread?.quitSafely()
        glThread = null
        glHandler = null
    }

    private fun readAssetText(path: String): String =
        context.assets.open(path).bufferedReader().use { it.readText() }

    private fun createOesTexture(): Int {
        val ids = IntArray(1)
        GLES32.glGenTextures(1, ids, 0)
        GLES32.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, ids[0])
        GLES32.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES32.GL_TEXTURE_MIN_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES32.GL_TEXTURE_MAG_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES32.GL_TEXTURE_WRAP_S, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES32.GL_TEXTURE_WRAP_T, GLES32.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    private fun createLut3dTexture(rgba16f: ShortArray, size: Int): Int {
        require(isValidLutUpload(rgba16f.size, size)) {
            "Invalid 3D LUT buffer: size=$size, shorts=${rgba16f.size}"
        }
        val ids = IntArray(1)
        GLES32.glGenTextures(1, ids, 0)
        val tex = ids[0]
        val buf = ByteBuffer.allocateDirect(rgba16f.size * 2)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
            .apply {
                put(rgba16f)
                position(0)
            }
        GLES32.glBindTexture(GLES30.GL_TEXTURE_3D, tex)
        GLES32.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES32.GL_TEXTURE_MIN_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES32.GL_TEXTURE_MAG_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES32.GL_TEXTURE_WRAP_S, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES32.GL_TEXTURE_WRAP_T, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES32.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA16F,
            size, size, size, 0, GLES32.GL_RGBA, GLES30.GL_HALF_FLOAT, buf
        )
        GLES32.glBindTexture(GLES30.GL_TEXTURE_3D, 0)
        return tex
    }

    private fun compileProgram(vertSrc: String, fragSrc: String): Int {
        val vs = compileShader(GLES32.GL_VERTEX_SHADER, vertSrc)
        val fs = compileShader(GLES32.GL_FRAGMENT_SHADER, fragSrc)
        val prog = GLES32.glCreateProgram()
        GLES32.glAttachShader(prog, vs)
        GLES32.glAttachShader(prog, fs)
        GLES32.glLinkProgram(prog)
        val status = IntArray(1)
        GLES32.glGetProgramiv(prog, GLES32.GL_LINK_STATUS, status, 0)
        check(status[0] != 0) { "Shader link failed: ${GLES32.glGetProgramInfoLog(prog)}" }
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
        check(status[0] != 0) { "Shader compile failed: ${GLES32.glGetShaderInfoLog(shader)}" }
        return shader
    }

    companion object {
        const val MIN_LUT_SIZE = 2
        const val MAX_LUT_SIZE = 129

        fun isValidLutUpload(shortArrayLength: Int, lutSize: Int): Boolean {
            if (lutSize !in MIN_LUT_SIZE..MAX_LUT_SIZE || shortArrayLength <= 0) {
                return false
            }
            val s = lutSize.toLong()
            val expectedShorts = s * s * s * 4L
            return shortArrayLength.toLong() == expectedShorts
        }
    }
}
