package com.sniperoftdm.emberfrost.ml.vision

import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.TensorBuffer
import java.io.File

/**
 * Reusable AutoCloseable wrapper around Google AI Edge LiteRT 2.4 CompiledModel.
 * Pre-allocates input/output TensorBuffers and explicitly releases native handles on close()
 * so :darkroom DEPTH_CLOSED guarantees zero RAM overlap with EGL or Gemma 4 E2B.
 */
class LiteRtModelSession(
    modelFile: File,
    preferGpu: Boolean = true
) : AutoCloseable {

    private val model: CompiledModel
    private val inputBuffers: List<TensorBuffer>
    private val outputBuffers: List<TensorBuffer>
    @Volatile private var closed = false

    init {
        val options = if (preferGpu) {
            CompiledModel.Options(Accelerator.GPU, Accelerator.CPU)
        } else {
            CompiledModel.Options(Accelerator.CPU)
        }
        model = CompiledModel.create(modelFile.absolutePath, options)
        inputBuffers = model.createInputBuffers()
        outputBuffers = model.createOutputBuffers()
    }

    fun runFloat(input: FloatArray): FloatArray {
        check(!closed) { "LiteRtModelSession is already closed" }
        require(inputBuffers.isNotEmpty() && outputBuffers.isNotEmpty()) {
            "Model missing expected input or output tensor buffers"
        }
        inputBuffers[0].writeFloat(input)
        model.run(inputBuffers, outputBuffers)
        return outputBuffers[0].readFloat()
    }

    fun lastInferenceDurationMs(): Double =
        model.lastNativeInferenceDurationNanoseconds * 1e-6

    override fun close() {
        if (closed) return
        closed = true
        inputBuffers.forEach { runCatching { it.close() } }
        outputBuffers.forEach { runCatching { it.close() } }
        runCatching { model.close() }
    }
}
