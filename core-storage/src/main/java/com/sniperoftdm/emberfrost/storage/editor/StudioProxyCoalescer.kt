package com.sniperoftdm.emberfrost.storage.editor

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/**
 * Throttled (15 Hz) RGB + Luma Histogram, RGB Parade, and Vectorscope snapshot for Studio Scopes.
 */
data class StudioScopeSnapshot(
    val lumaBins: IntArray = IntArray(256),
    val redBins: IntArray = IntArray(256),
    val greenBins: IntArray = IntArray(256),
    val blueBins: IntArray = IntArray(256),
    val paradeColumns: Int = 32,
    val paradeRed: FloatArray = FloatArray(32),
    val paradeGreen: FloatArray = FloatArray(32),
    val paradeBlue: FloatArray = FloatArray(32),
    val vectorscopePointsUv: FloatArray = FloatArray(0),
    val clippedHighlightFraction: Float = 0f,
    val crushedShadowFraction: Float = 0f
)

object StudioScopeAnalyzer {

    fun analyzeRgbFloat(rgb: FloatArray, width: Int, height: Int): StudioScopeSnapshot {
        val luma = IntArray(256)
        val rBins = IntArray(256)
        val gBins = IntArray(256)
        val bBins = IntArray(256)
        val cols = 32
        val pR = FloatArray(cols)
        val pG = FloatArray(cols)
        val pB = FloatArray(cols)
        val pCnt = IntArray(cols)
        val uvSamples = ArrayList<Float>(512)

        val step = maxOf(1, (width * height) / 4096)
        var clipped = 0
        var crushed = 0
        var sampled = 0

        for (i in 0 until width * height step step) {
            val off = i * 3
            val r = rgb[off].coerceIn(0f, 1f)
            val g = rgb[off + 1].coerceIn(0f, 1f)
            val b = rgb[off + 2].coerceIn(0f, 1f)
            val y = (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 1f)

            luma[(y * 255f).toInt()]++
            rBins[(r * 255f).toInt()]++
            gBins[(g * 255f).toInt()]++
            bBins[(b * 255f).toInt()]++

            if (r >= 0.99f || g >= 0.99f || b >= 0.99f) clipped++
            if (y <= 0.01f) crushed++
            sampled++

            val x = i % width
            val col = ((x.toFloat() / width.coerceAtLeast(1)) * cols).toInt().coerceIn(0, cols - 1)
            pR[col] += r
            pG[col] += g
            pB[col] += b
            pCnt[col]++

            if (uvSamples.size < 512) {
                val u = (-0.1146f * r - 0.3854f * g + 0.5f * b).coerceIn(-0.5f, 0.5f)
                val v = (0.5f * r - 0.4542f * g - 0.0458f * b).coerceIn(-0.5f, 0.5f)
                uvSamples.add(u)
                uvSamples.add(v)
            }
        }

        for (c in 0 until cols) {
            if (pCnt[c] > 0) {
                pR[c] /= pCnt[c]
                pG[c] /= pCnt[c]
                pB[c] /= pCnt[c]
            }
        }

        return StudioScopeSnapshot(
            lumaBins = luma,
            redBins = rBins,
            greenBins = gBins,
            blueBins = bBins,
            paradeColumns = cols,
            paradeRed = pR,
            paradeGreen = pG,
            paradeBlue = pB,
            vectorscopePointsUv = uvSamples.toFloatArray(),
            clippedHighlightFraction = clipped.toFloat() / sampled.coerceAtLeast(1),
            crushedShadowFraction = crushed.toFloat() / sampled.coerceAtLeast(1)
        )
    }
}

data class ProxyRenderOutput(
    val rgb: FloatArray,
    val width: Int,
    val height: Int,
    val isSettlePass: Boolean,
    val renderTimeMs: Long,
    val scopes: StudioScopeSnapshot?
)

/**
 * Latest-wins conflated (depth = 1) render coalescer guaranteeing 60fps interactive drag
 * on a bounded proxy texture followed by a 150ms debounced crisp settle render,
 * with 15 Hz throttled scope recomputation and 256 MB LRU disk proxy cache management.
 */
class StudioProxyCoalescer(
    private val scope: CoroutineScope,
    private val renderFn: (recipe: HybridStudioRecipe, highQuality: Boolean) -> Pair<FloatArray, Pair<Int, Int>>
) {
    private val dragChannel = Channel<HybridStudioRecipe>(
        capacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private var settleJob: Job? = null
    private var lastScopeUpdateMs: Long = 0L

    private val _latestOutput = MutableStateFlow<ProxyRenderOutput?>(null)
    val latestOutput: StateFlow<ProxyRenderOutput?> = _latestOutput.asStateFlow()

    init {
        scope.launch(Dispatchers.Default) {
            for (recipe in dragChannel) {
                val t0 = System.nanoTime()
                val (rgb, wh) = renderFn(recipe, false)
                val dtMs = (System.nanoTime() - t0) / 1_000_000L
                val now = System.currentTimeMillis()
                val scopes = if (now - lastScopeUpdateMs >= SCOPE_THROTTLE_MS) {
                    lastScopeUpdateMs = now
                    StudioScopeAnalyzer.analyzeRgbFloat(rgb, wh.first, wh.second)
                } else {
                    _latestOutput.value?.scopes
                }
                _latestOutput.value = ProxyRenderOutput(
                    rgb = rgb,
                    width = wh.first,
                    height = wh.second,
                    isSettlePass = false,
                    renderTimeMs = dtMs,
                    scopes = scopes
                )
            }
        }
    }

    fun submitDragRecipe(recipe: HybridStudioRecipe) {
        dragChannel.trySend(recipe)
        settleJob?.cancel()
        settleJob = scope.launch(Dispatchers.Default) {
            delay(SETTLE_DEBOUNCE_MS)
            val t0 = System.nanoTime()
            val (rgb, wh) = renderFn(recipe, true)
            val dtMs = (System.nanoTime() - t0) / 1_000_000L
            val scopes = StudioScopeAnalyzer.analyzeRgbFloat(rgb, wh.first, wh.second)
            lastScopeUpdateMs = System.currentTimeMillis()
            _latestOutput.value = ProxyRenderOutput(
                rgb = rgb,
                width = wh.first,
                height = wh.second,
                isSettlePass = true,
                renderTimeMs = dtMs,
                scopes = scopes
            )
        }
    }

    fun close() {
        settleJob?.cancel()
        dragChannel.close()
    }

    companion object {
        const val SCOPE_THROTTLE_MS: Long = 66L // ~15 Hz
        const val SETTLE_DEBOUNCE_MS: Long = 150L
        const val MAX_PROXY_CACHE_BYTES: Long = 256L * 1024L * 1024L

        /** Evicts oldest proxy cache files when cacheDir/proxies exceeds 256 MB. */
        fun enforceLruProxyCacheCap(proxyCacheDir: File, maxBytes: Long = MAX_PROXY_CACHE_BYTES) {
            if (!proxyCacheDir.exists()) return
            val files = proxyCacheDir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return
            var total = files.sumOf { it.length() }
            for (f in files) {
                if (total <= maxBytes) break
                val len = f.length()
                if (f.delete()) total -= len
            }
        }

        fun computeProxyDimensions(srcW: Int, srcH: Int, maxLongEdge: Int): Pair<Int, Int> {
            val longest = maxOf(srcW, srcH).coerceAtLeast(1)
            if (longest <= maxLongEdge) return srcW to srcH
            val scale = maxLongEdge.toFloat() / longest.toFloat()
            return (srcW * scale).toInt().coerceAtLeast(1) to (srcH * scale).toInt().coerceAtLeast(1)
        }
    }
}
