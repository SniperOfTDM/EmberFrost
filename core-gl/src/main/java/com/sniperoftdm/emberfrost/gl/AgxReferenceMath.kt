package com.sniperoftdm.emberfrost.gl

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

data class SrgbPixel(val r: Double, val g: Double, val b: Double)

/**
 * N5: Exact CPU reference implementation of the AgX Highlight Roll-Off GLSL pipeline
 * for automated JVM verification against shaders/agx_tonemap.frag.
 */
object AgxReferenceMath {

    private const val MIN_EV = -12.47393
    private const val MAX_EV = 4.026069
    private val INV_LN2 = 1.0 / ln(2.0)

    fun tonemapLinearToSrgb(rLin: Double, gLin: Double, bLin: Double): SrgbPixel {
        val r0 = max(rLin, 0.0)
        val g0 = max(gLin, 0.0)
        val b0 = max(bLin, 0.0)

        // Step 1: M_inset
        val wr = 0.842479062253094 * r0 + 0.0784335999999992 * g0 + 0.0792237451477643 * b0
        val wg = 0.0423282422610123 * r0 + 0.878468636469772 * g0 + 0.0791661274605434 * b0
        val wb = 0.0423756549057051 * r0 + 0.0784336 * g0 + 0.879142973793104 * b0

        // Step 2: Log2 encoding
        val xr = ((ln(max(wr, 1e-6)) * INV_LN2 - MIN_EV) / (MAX_EV - MIN_EV)).coerceIn(0.0, 1.0)
        val xg = ((ln(max(wg, 1e-6)) * INV_LN2 - MIN_EV) / (MAX_EV - MIN_EV)).coerceIn(0.0, 1.0)
        val xb = ((ln(max(wb, 1e-6)) * INV_LN2 - MIN_EV) / (MAX_EV - MIN_EV)).coerceIn(0.0, 1.0)

        // Step 3: 6th-order sigmoid
        val yr = sigmoid6(xr)
        val yg = sigmoid6(xg)
        val yb = sigmoid6(xb)

        // Step 4: M_outset (exact inverse of M_inset, preserving neutral gray identity)
        val mr = (1.19687900512017 * yr - 0.0980208811401368 * yg - 0.0990297440797205 * yb).coerceIn(0.0, 1.0)
        val mg = (-0.0528968517574562 * yr + 1.15190312990417 * yg - 0.0989611768448433 * yb).coerceIn(0.0, 1.0)
        val mb = (-0.0529716355144438 * yr - 0.0980434501171241 * yg + 1.15107367264116 * yb).coerceIn(0.0, 1.0)

        // Step 5: Exact sRGB piecewise OETF
        return SrgbPixel(srgbOetf(mr), srgbOetf(mg), srgbOetf(mb))
    }

    private fun sigmoid6(x: Double): Double {
        val x2 = x * x
        val x4 = x2 * x2
        return 15.5 * x4 * x2 - 40.14 * x4 * x + 31.96 * x4 -
            6.868 * x2 * x + 0.4298 * x2 + 0.1191 * x - 0.00232
    }

    private fun srgbOetf(u: Double): Double {
        val c = u.coerceIn(0.0, 1.0)
        return if (c <= 0.0031308) 12.92 * c else 1.055 * c.pow(1.0 / 2.4) - 0.055
    }
}
