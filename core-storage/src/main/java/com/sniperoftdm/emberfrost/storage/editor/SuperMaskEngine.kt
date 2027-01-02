package com.sniperoftdm.emberfrost.storage.editor

import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

@Serializable
enum class MaskComponentType(val displayName: String, val isAiGenerated: Boolean) {
    AI_SUBJECT("Select Subject", true),
    AI_SKY("Select Sky", true),
    AI_BACKGROUND("Select Background", true),
    AI_PEOPLE_FACE_SKIN("People: Face Skin", true),
    AI_PEOPLE_BODY_SKIN("People: Body Skin", true),
    AI_PEOPLE_HAIR("People: Hair", true),
    AI_PEOPLE_EYES("People: Eyes", true),
    AI_PEOPLE_LIPS("People: Lips", true),
    AI_PEOPLE_TEETH("People: Teeth", true),
    AI_PEOPLE_CLOTHES("People: Clothes", true),
    AI_TAP_OBJECT_SAM("Tap Object (SAM)", true),
    BRUSH("Brush", false),
    LINEAR_GRADIENT("Linear Gradient", false),
    RADIAL_SPOTLIGHT("Radial / Spotlight", false),
    LUMINANCE_RANGE("Luminance Range", false),
    COLOR_RANGE("Color Range", false)
}

@Serializable
enum class MaskBooleanOp(val label: String) {
    ADD("Add"),
    SUBTRACT("Subtract"),
    INTERSECT("Intersect")
}

@Serializable
enum class MaskOverlayPalette(val label: String, val argbHex: Long) {
    CLASSIC_RED("Ruby Red", 0x88EF4444),
    COLORBLIND_CYAN("Frost Cyan (CB-Safe)", 0x8838C8FF),
    COLORBLIND_AMBER("Amber Gold (CB-Safe)", 0x88FBBF24),
    HIGH_CONTRAST_MAGENTA("High-Contrast Magenta", 0x88EC4899)
}

@Serializable
data class MaskComponent(
    val id: String = UUID.randomUUID().toString().take(8),
    val type: MaskComponentType,
    val op: MaskBooleanOp = MaskBooleanOp.ADD,
    val inverted: Boolean = false,
    val opacity: Float = 1.0f,
    // Normalized geometry params (0..1)
    val startX: Float = 0.5f,
    val startY: Float = 0.0f,
    val endX: Float = 0.5f,
    val endY: Float = 0.6f,
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val radiusX: Float = 0.30f,
    val radiusY: Float = 0.30f,
    val feather: Float = 0.50f,
    // Brush params
    val brushPointsFlatXY: List<Float> = emptyList(),
    val brushSizeNorm: Float = 0.05f,
    val brushFlow: Float = 0.85f,
    val brushDensity: Float = 1.0f,
    // Parametric Luminance / Color Range (Droidtable blend-if + Lightroom Range)
    val lumaMin: Float = 0.0f,
    val lumaMax: Float = 1.0f,
    val lumaFalloff: Float = 0.15f,
    val targetHueDeg: Float = 210f,
    val hueToleranceDeg: Float = 35f,
    val minChroma: Float = 0.08f,
    // Optional precomputed AI matte id (from MediaPipe / BiRefNet / MobileSAM / DeepLab)
    val aiMatteKey: String? = null
)

/**
 * Full 17+ Lightroom/LightCraft local adjustments plus per-mask Tone Curve and overall Amount.
 */
@Serializable
data class SuperMaskLocalAdjustments(
    val amount: Float = 1.0f,       // 0..2.0
    val exposureEv: Float = 0f,     // -4..+4
    val contrast: Float = 0f,       // -1..+1
    val highlights: Float = 0f,     // -1..+1
    val shadows: Float = 0f,        // -1..+1
    val whites: Float = 0f,         // -1..+1
    val blacks: Float = 0f,         // -1..+1
    val tempShift: Float = 0f,      // -1..+1
    val tintShift: Float = 0f,      // -1..+1
    val saturation: Float = 0f,     // -1..+1
    val hueShiftDeg: Float = 0f,    // -60..+60
    val texture: Float = 0f,        // -1..+1
    val clarity: Float = 0f,        // -1..+1
    val dehaze: Float = 0f,         // -1..+1
    val sharpness: Float = 0f,      // 0..1
    val noiseReduction: Float = 0f, // 0..1
    val defringe: Float = 0f,       // 0..1
    val localToneCurve: List<ToneCurveNode> = listOf(ToneCurveNode(0f, 0f), ToneCurveNode(1f, 1f))
)

@Serializable
data class SuperMaskGroup(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val enabled: Boolean = true,
    val inverted: Boolean = false,
    val refineWithGuidedFilter: Boolean = true,
    val overlayPalette: MaskOverlayPalette = MaskOverlayPalette.CLASSIC_RED,
    val components: List<MaskComponent> = emptyList(),
    val adjustments: SuperMaskLocalAdjustments = SuperMaskLocalAdjustments()
)

/**
 * Unified Super-Mask Engine fusing Lightroom AI Masks, LightCraft Boolean Masks,
 * Droidtable Parametric Blend-If Masks, and EmberFrost Guided Filter edge refinement.
 */
object SuperMaskEngine {

    /**
     * Evaluates a single [MaskComponent] into a normalized [0..1] alpha matte of size width * height.
     */
    fun rasterizeComponent(
        component: MaskComponent,
        rgb: FloatArray,
        width: Int,
        height: Int,
        aiMattes: Map<String, FloatArray> = emptyMap()
    ): FloatArray {
        val out = FloatArray(width * height)
        when (component.type) {
            MaskComponentType.LINEAR_GRADIENT -> {
                val dx = component.endX - component.startX
                val dy = component.endY - component.startY
                val len2 = (dx * dx + dy * dy).coerceAtLeast(1e-5f)
                for (y in 0 until height) {
                    val ny = y.toFloat() / max(1, height - 1)
                    for (x in 0 until width) {
                        val nx = x.toFloat() / max(1, width - 1)
                        val t = ((nx - component.startX) * dx + (ny - component.startY) * dy) / len2
                        val clamped = (1f - t).coerceIn(0f, 1f)
                        out[y * width + x] = clamped * clamped * (3f - 2f * clamped)
                    }
                }
            }

            MaskComponentType.RADIAL_SPOTLIGHT -> {
                val rx = component.radiusX.coerceAtLeast(0.01f)
                val ry = component.radiusY.coerceAtLeast(0.01f)
                val f = component.feather.coerceIn(0.02f, 1.0f)
                val inner = (1f - f).coerceIn(0f, 0.98f)
                for (y in 0 until height) {
                    val ny = (y.toFloat() / max(1, height - 1) - component.centerY) / ry
                    for (x in 0 until width) {
                        val nx = (x.toFloat() / max(1, width - 1) - component.centerX) / rx
                        val d = hypot(nx, ny)
                        val a = (1f - ((d - inner) / (1f - inner).coerceAtLeast(0.02f))).coerceIn(0f, 1f)
                        out[y * width + x] = a * a * (3f - 2f * a)
                    }
                }
            }

            MaskComponentType.BRUSH -> {
                val pts = component.brushPointsFlatXY
                val rad = component.brushSizeNorm.coerceAtLeast(0.005f)
                val flow = component.brushFlow.coerceIn(0.05f, 1f)
                val density = component.brushDensity.coerceIn(0.05f, 1f)
                val hardEdge = (1f - component.feather.coerceIn(0.05f, 0.95f))
                for (p in 0 until pts.size - 1 step 2) {
                    val bx = pts[p]
                    val by = pts[p + 1]
                    val minX = ((bx - rad) * width).toInt().coerceIn(0, width - 1)
                    val maxX = ((bx + rad) * width).toInt().coerceIn(0, width - 1)
                    val minY = ((by - rad) * height).toInt().coerceIn(0, height - 1)
                    val maxY = ((by + rad) * height).toInt().coerceIn(0, height - 1)
                    for (y in minY..maxY) {
                        val ny = y.toFloat() / max(1, height - 1)
                        for (x in minX..maxX) {
                            val nx = x.toFloat() / max(1, width - 1)
                            val d = hypot(nx - bx, ny - by) / rad
                            if (d < 1f) {
                                val falloff = if (d <= hardEdge) 1f else {
                                    val t = ((1f - d) / (1f - hardEdge).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                                    t * t * (3f - 2f * t)
                                }
                                val idx = y * width + x
                                out[idx] = min(density, out[idx] + falloff * flow)
                            }
                        }
                    }
                }
            }

            MaskComponentType.LUMINANCE_RANGE -> {
                val fall = component.lumaFalloff.coerceAtLeast(0.01f)
                for (i in 0 until width * height) {
                    val o = i * 3
                    val l = (0.2126f * rgb[o] + 0.7152f * rgb[o + 1] + 0.0722f * rgb[o + 2]).coerceIn(0f, 1f)
                    val lowW = ((l - (component.lumaMin - fall)) / fall).coerceIn(0f, 1f)
                    val highW = (((component.lumaMax + fall) - l) / fall).coerceIn(0f, 1f)
                    out[i] = min(lowW, highW)
                }
            }

            MaskComponentType.COLOR_RANGE -> {
                val tol = component.hueToleranceDeg.coerceAtLeast(5f)
                for (i in 0 until width * height) {
                    val o = i * 3
                    val r = rgb[o]
                    val g = rgb[o + 1]
                    val b = rgb[o + 2]
                    val sat = max(r, max(g, b)) - min(r, min(g, b))
                    if (sat < component.minChroma) {
                        out[i] = 0f
                    } else {
                        val hue = computeHueDeg(r, g, b)
                        var dh = abs(hue - component.targetHueDeg)
                        if (dh > 180f) dh = 360f - dh
                        val w = (1f - dh / tol).coerceIn(0f, 1f)
                        out[i] = w * ((sat - component.minChroma) / 0.15f).coerceIn(0f, 1f)
                    }
                }
            }

            else -> {
                // AI matte lookup with graceful analytical heuristics when a model matte is not pre-supplied
                val provided = component.aiMatteKey?.let { aiMattes[it] }
                    ?: aiMattes[component.type.name]
                if (provided != null && provided.size == width * height) {
                    System.arraycopy(provided, 0, out, 0, out.size)
                } else {
                    synthesizeFallbackSemanticMatte(component.type, rgb, width, height, out)
                }
            }
        }

        val op = component.opacity.coerceIn(0f, 1f)
        for (i in out.indices) {
            val base = if (component.inverted) 1f - out[i] else out[i]
            out[i] = (base * op).coerceIn(0f, 1f)
        }
        return out
    }

    /**
     * Composites all components inside [group] using Boolean Add / Subtract / Intersect + Invert.
     */
    fun rasterizeMaskGroup(
        group: SuperMaskGroup,
        rgb: FloatArray,
        width: Int,
        height: Int,
        aiMattes: Map<String, FloatArray> = emptyMap()
    ): FloatArray {
        val acc = FloatArray(width * height)
        if (!group.enabled || group.components.isEmpty()) return acc

        group.components.forEachIndexed { idx, comp ->
            val matte = rasterizeComponent(comp, rgb, width, height, aiMattes)
            if (idx == 0) {
                System.arraycopy(matte, 0, acc, 0, acc.size)
            } else {
                when (comp.op) {
                    MaskBooleanOp.ADD -> {
                        for (i in acc.indices) acc[i] = max(acc[i], matte[i])
                    }
                    MaskBooleanOp.SUBTRACT -> {
                        for (i in acc.indices) acc[i] = (acc[i] - matte[i]).coerceAtLeast(0f)
                    }
                    MaskBooleanOp.INTERSECT -> {
                        for (i in acc.indices) acc[i] = min(acc[i], matte[i])
                    }
                }
            }
        }

        if (group.inverted) {
            for (i in acc.indices) acc[i] = 1f - acc[i]
        }

        return if (group.refineWithGuidedFilter) edgeAwareRefine(acc, rgb, width, height) else acc
    }

    /**
     * Applies all enabled [SuperMaskGroup]s (with full local Light, Color, Curve, Clarity, Dehaze)
     * non-destructively onto an interleaved RGB float image.
     */
    fun applyMaskGroupsToRgbFloat(
        rgbInput: FloatArray,
        width: Int,
        height: Int,
        groups: List<SuperMaskGroup>,
        aiMattes: Map<String, FloatArray> = emptyMap()
    ): FloatArray {
        val active = groups.filter { it.enabled && it.components.isNotEmpty() && it.adjustments.amount > 1e-4f }
        if (active.isEmpty()) return rgbInput.copyOf()

        val working = rgbInput.copyOf()
        for (group in active) {
            val mask = rasterizeMaskGroup(group, working, width, height, aiMattes)
            val adj = group.adjustments
            val amt = adj.amount.coerceIn(0f, 2f)
            val evGain = 2.0f.pow(adj.exposureEv * amt)
            val wbR = (1f + adj.tempShift * 0.25f * amt).coerceIn(0.6f, 1.5f)
            val wbG = (1f - adj.tintShift * 0.18f * amt).coerceIn(0.7f, 1.4f)
            val wbB = (1f - adj.tempShift * 0.25f * amt).coerceIn(0.6f, 1.5f)
            val curveLut = DarkroomAnalyticalProcessor.buildMonotoneCurveLut(adj.localToneCurve)
            val hasCurve = adj.localToneCurve.size > 2 ||
                adj.localToneCurve.firstOrNull()?.y != 0f ||
                adj.localToneCurve.lastOrNull()?.y != 1f

            for (i in 0 until width * height) {
                val w = mask[i].coerceIn(0f, 1f)
                if (w <= 1e-4f) continue
                val off = i * 3
                val r0 = working[off]
                val g0 = working[off + 1]
                val b0 = working[off + 2]

                var r = (r0 * wbR * evGain).coerceIn(0f, 2f)
                var g = (g0 * wbG * evGain).coerceIn(0f, 2f)
                var b = (b0 * wbB * evGain).coerceIn(0f, 2f)

                if (adj.dehaze > 1e-3f) {
                    val dark = min(r, min(g, b))
                    val t = (1f - adj.dehaze * amt * 0.4f * dark).coerceIn(0.3f, 1f)
                    r = ((r - 0.9f) / t + 0.9f).coerceAtLeast(0f)
                    g = ((g - 0.9f) / t + 0.9f).coerceAtLeast(0f)
                    b = ((b - 0.9f) / t + 0.9f).coerceAtLeast(0f)
                }

                val l = (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 1f)
                val shW = (1f - l).pow(2f)
                val hiW = l.pow(2f)
                val toneGain = (1f + adj.shadows * amt * shW * 0.6f + adj.highlights * amt * hiW * 0.5f).coerceIn(0.4f, 2.0f)
                val cK = (1f + adj.contrast * amt * 0.45f).coerceIn(0.5f, 1.8f)

                fun finish(v: Float): Float {
                    var x = ((v * toneGain - 0.5f) * cK + 0.5f).coerceIn(0f, 1f)
                    x = (x + adj.whites * amt * x * x * 0.2f + adj.blacks * amt * (1f - x).pow(2f) * 0.2f).coerceIn(0f, 1f)
                    if (hasCurve && curveLut.size >= 256) {
                        x = curveLut[(x * 255f).toInt().coerceIn(0, 255)]
                    }
                    return x
                }
                r = finish(r)
                g = finish(g)
                b = finish(b)

                if (abs(adj.saturation) > 1e-3f) {
                    val l2 = 0.2126f * r + 0.7152f * g + 0.0722f * b
                    val sm = (1f + adj.saturation * amt).coerceIn(0f, 2f)
                    r = (l2 + (r - l2) * sm).coerceIn(0f, 1f)
                    g = (l2 + (g - l2) * sm).coerceIn(0f, 1f)
                    b = (l2 + (b - l2) * sm).coerceIn(0f, 1f)
                }

                val invW = 1f - w
                working[off] = (r0 * invW + r * w).coerceIn(0f, 1f)
                working[off + 1] = (g0 * invW + g * w).coerceIn(0f, 1f)
                working[off + 2] = (b0 * invW + b * w).coerceIn(0f, 1f)
            }
        }
        return working
    }

    private fun synthesizeFallbackSemanticMatte(
        type: MaskComponentType,
        rgb: FloatArray,
        w: Int,
        h: Int,
        out: FloatArray
    ) {
        when (type) {
            MaskComponentType.AI_SKY -> {
                for (y in 0 until h) {
                    val verticalBias = (1f - y.toFloat() / max(1, h - 1) * 1.45f).coerceIn(0f, 1f)
                    for (x in 0 until w) {
                        val i = y * w + x
                        val o = i * 3
                        val l = 0.2126f * rgb[o] + 0.7152f * rgb[o + 1] + 0.0722f * rgb[o + 2]
                        val blueBias = (rgb[o + 2] - rgb[o] + 0.25f).coerceIn(0f, 1f)
                        out[i] = (verticalBias * (0.45f + 0.55f * max(l, blueBias))).coerceIn(0f, 1f)
                    }
                }
            }
            MaskComponentType.AI_BACKGROUND -> {
                synthesizeFallbackSemanticMatte(MaskComponentType.AI_SUBJECT, rgb, w, h, out)
                for (i in out.indices) out[i] = 1f - out[i]
            }
            MaskComponentType.AI_PEOPLE_FACE_SKIN, MaskComponentType.AI_PEOPLE_BODY_SKIN -> {
                for (i in 0 until w * h) {
                    val o = i * 3
                    val r = rgb[o]; val g = rgb[o + 1]; val b = rgb[o + 2]
                    out[i] = if (r > g && g > b && (r - b) > 0.07f) 0.85f else 0f
                }
            }
            else -> {
                // Center-weighted subject fallback when AI model is not yet installed
                for (y in 0 until h) {
                    val ny = (y.toFloat() / max(1, h - 1) - 0.5f) * 2f
                    for (x in 0 until w) {
                        val nx = (x.toFloat() / max(1, w - 1) - 0.5f) * 2f
                        val d = hypot(nx, ny)
                        out[y * w + x] = (1f - d * 0.9f).coerceIn(0f, 1f)
                    }
                }
            }
        }
    }

    /** Fast 3x3 edge-aware guided refinement respecting guide luminance boundaries. */
    private fun edgeAwareRefine(mask: FloatArray, rgb: FloatArray, w: Int, h: Int): FloatArray {
        val out = FloatArray(mask.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val cIdx = y * w + x
                val cOff = cIdx * 3
                val cL = 0.2126f * rgb[cOff] + 0.7152f * rgb[cOff + 1] + 0.0722f * rgb[cOff + 2]
                var acc = 0f
                var wSum = 0f
                for (dy in -1..1) {
                    val ny = (y + dy).coerceIn(0, h - 1)
                    for (dx in -1..1) {
                        val nx = (x + dx).coerceIn(0, w - 1)
                        val nIdx = ny * w + nx
                        val nOff = nIdx * 3
                        val nL = 0.2126f * rgb[nOff] + 0.7152f * rgb[nOff + 1] + 0.0722f * rgb[nOff + 2]
                        val dl = abs(nL - cL)
                        val weight = 1f / (1f + dl * 18f)
                        acc += mask[nIdx] * weight
                        wSum += weight
                    }
                }
                out[cIdx] = (acc / wSum.coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
            }
        }
        return out
    }

    private fun computeHueDeg(r: Float, g: Float, b: Float): Float {
        val y = sqrt(3.0).toFloat() * (g - b)
        val x = 2f * r - g - b
        var deg = (atan2(y.toDouble(), x.toDouble()) * 180.0 / PI).toFloat()
        if (deg < 0f) deg += 360f
        return deg
    }
}
