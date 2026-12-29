package com.sniperoftdm.emberfrost.storage.efhdr

/**
 * Slices and reassembles 64x64 edge-clipped RGB16F tiles from interleaved half-float frames.
 */
object EfhdrTileSlicer {

    fun tileDimensions(header: EfhdrHeader, tileX: Int, tileY: Int): Pair<Int, Int> {
        val x0 = tileX * header.tileSize
        val y0 = tileY * header.tileSize
        val tw = minOf(header.tileSize, header.width - x0)
        val th = minOf(header.tileSize, header.height - y0)
        return Pair(tw, th)
    }

    fun extractTileRgb16f(
        frameRgb16f: ShortArray,
        header: EfhdrHeader,
        tileX: Int,
        tileY: Int
    ): ShortArray {
        val (tw, th) = tileDimensions(header, tileX, tileY)
        val x0 = tileX * header.tileSize
        val y0 = tileY * header.tileSize
        val out = ShortArray(tw * th * EfhdrConstants.CHANNELS_RGB)
        val rowShorts = tw * EfhdrConstants.CHANNELS_RGB
        val frameRowShorts = header.width * EfhdrConstants.CHANNELS_RGB

        for (row in 0 until th) {
            val srcOff = (y0 + row) * frameRowShorts + x0 * EfhdrConstants.CHANNELS_RGB
            val dstOff = row * rowShorts
            System.arraycopy(frameRgb16f, srcOff, out, dstOff, rowShorts)
        }
        return out
    }

    fun scatterTileRgb16f(
        tileRgb16f: ShortArray,
        dstFrameRgb16f: ShortArray,
        header: EfhdrHeader,
        tileX: Int,
        tileY: Int
    ) {
        val (tw, th) = tileDimensions(header, tileX, tileY)
        val x0 = tileX * header.tileSize
        val y0 = tileY * header.tileSize
        val rowShorts = tw * EfhdrConstants.CHANNELS_RGB
        val frameRowShorts = header.width * EfhdrConstants.CHANNELS_RGB

        for (row in 0 until th) {
            val srcOff = row * rowShorts
            val dstOff = (y0 + row) * frameRowShorts + x0 * EfhdrConstants.CHANNELS_RGB
            System.arraycopy(tileRgb16f, srcOff, dstFrameRgb16f, dstOff, rowShorts)
        }
    }
}
