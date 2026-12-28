package com.sniperoftdm.emberfrost.gl

import android.opengl.GLES30
import android.opengl.GLES32
import java.nio.Buffer

data class GlTileRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)

/**
 * Section 7 Graphics Pipeline Constraint:
 *   - OpenGL ES 3.2 exclusively at first (fragment + compute shaders).
 *   - Tile heavy passes in 256x256 or 512x512 sub-tiles with glFlush/fence
 *     to guarantee zero GPU watchdog resets on mobile drivers.
 *   - GL_RGBA16F for image textures; GL_RGBA32F strictly for linear accumulation buffers.
 */
object TiledGlExecutor {

    const val DEFAULT_TILE_SIZE = 256
    const val LARGE_TILE_SIZE = 512
    private const val FENCE_TIMEOUT_NS = 1_000_000_000L // 1 second per tile

    fun partitionTiles(imageWidth: Int, imageHeight: Int, tileSize: Int = DEFAULT_TILE_SIZE): List<GlTileRect> {
        if (imageWidth <= 0 || imageHeight <= 0) return emptyList()
        val step = tileSize.coerceIn(64, 1024)
        val tiles = ArrayList<GlTileRect>()
        var y = 0
        while (y < imageHeight) {
            val h = minOf(step, imageHeight - y)
            var x = 0
            while (x < imageWidth) {
                val w = minOf(step, imageWidth - x)
                tiles.add(GlTileRect(x, y, w, h))
                x += step
            }
            y += step
        }
        return tiles
    }

    /**
     * Executes a full-resolution fragment pass in [tileSize]x[tileSize] scissored sub-tiles,
     * issuing glFlush + glFenceSync between tiles so the mobile GPU watchdog never trips.
     */
    fun dispatchTiledFragmentPass(
        targetWidth: Int,
        targetHeight: Int,
        tileSize: Int = DEFAULT_TILE_SIZE,
        drawFullQuad: (GlTileRect) -> Unit
    ) {
        GLES32.glViewport(0, 0, targetWidth, targetHeight)
        GLES32.glEnable(GLES32.GL_SCISSOR_TEST)
        try {
            val tiles = partitionTiles(targetWidth, targetHeight, tileSize)
            for (tile in tiles) {
                GLES32.glScissor(tile.x, tile.y, tile.width, tile.height)
                drawFullQuad(tile)
                flushWithFence()
            }
        } finally {
            GLES32.glDisable(GLES32.GL_SCISSOR_TEST)
        }
    }

    /**
     * Allocates a GL_RGBA16F image texture (standard intermediate image precision).
     */
    fun createRgba16fTexture(width: Int, height: Int, data: Buffer? = null): Int {
        val ids = IntArray(1)
        GLES32.glGenTextures(1, ids, 0)
        val tex = ids[0]
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, tex)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MIN_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MAG_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_S, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_T, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexImage2D(
            GLES32.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F,
            width, height, 0, GLES32.GL_RGBA, GLES30.GL_HALF_FLOAT, data
        )
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, 0)
        return tex
    }

    /**
     * Allocates a GL_RGBA32F texture strictly for linear accumulation buffers
     * (HDR radiance sums, ND temporal sums, Bayer sums).
     */
    fun createRgba32fAccumulationTexture(width: Int, height: Int, data: Buffer? = null): Int {
        val ids = IntArray(1)
        GLES32.glGenTextures(1, ids, 0)
        val tex = ids[0]
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, tex)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MIN_FILTER, GLES32.GL_NEAREST)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MAG_FILTER, GLES32.GL_NEAREST)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_S, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_T, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexImage2D(
            GLES32.GL_TEXTURE_2D, 0, GLES30.GL_RGBA32F,
            width, height, 0, GLES32.GL_RGBA, GLES32.GL_FLOAT, data
        )
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, 0)
        return tex
    }

    private fun flushWithFence() {
        val sync = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        GLES32.glFlush()
        if (sync != 0L) {
            GLES30.glClientWaitSync(sync, GLES30.GL_SYNC_FLUSH_COMMANDS_BIT, FENCE_TIMEOUT_NS)
            GLES30.glDeleteSync(sync)
        }
    }
}
