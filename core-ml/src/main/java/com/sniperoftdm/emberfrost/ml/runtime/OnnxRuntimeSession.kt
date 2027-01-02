package com.sniperoftdm.emberfrost.ml.runtime

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.sniperoftdm.emberfrost.ml.registry.MlAcceleratorPreference
import java.io.File
import java.nio.FloatBuffer

/**
 * Lazy ONNX Runtime session wrapper.
 * OrtEnvironment is NEVER touched unless ONNX Runtime is explicitly enabled in StudioEngineSettings.
 */
class OnnxRuntimeSession private constructor(
    private val env: OrtEnvironment,
    private val session: OrtSession,
    val inputName: String,
    val outputName: String
) : AutoCloseable {

    fun runNchwFloat(nchwInput: FloatArray, shape: LongArray): FloatArray {
        OnnxTensor.createTensor(env, FloatBuffer.wrap(nchwInput), shape).use { inputTensor ->
            session.run(mapOf(inputName to inputTensor)).use { result ->
                val raw = result[0].value
                return flattenTensorValue(raw)
            }
        }
    }

    fun runInt64Tokens(inputIds: LongArray, shape: LongArray): FloatArray {
        OnnxTensor.createTensor(env, java.nio.LongBuffer.wrap(inputIds), shape).use { inputTensor ->
            session.run(mapOf(inputName to inputTensor)).use { result ->
                return flattenTensorValue(result[0].value)
            }
        }
    }

    override fun close() {
        runCatching { session.close() }
    }

    private fun flattenTensorValue(value: Any?): FloatArray {
        val out = ArrayList<Float>()
        fun walk(node: Any?) {
            when (node) {
                is FloatArray -> for (v in node) out.add(v)
                is Array<*> -> for (child in node) walk(child)
                is Number -> out.add(node.toFloat())
            }
        }
        walk(value)
        return out.toFloatArray()
    }

    companion object {
        fun open(
            modelFile: File,
            accelerator: MlAcceleratorPreference,
            sdkInt: Int,
            intraOpThreads: Int = 4
        ): OnnxRuntimeSession {
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(intraOpThreads.coerceIn(1, 8))
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                val effective = if (accelerator == MlAcceleratorPreference.LEGACY_NNAPI_API34 && sdkInt >= 35) {
                    MlAcceleratorPreference.AUTO
                } else {
                    accelerator
                }
                if (effective == MlAcceleratorPreference.LEGACY_NNAPI_API34 && sdkInt <= 34) {
                    runCatching { addNnapi() }
                } else if (effective == MlAcceleratorPreference.AUTO || effective == MlAcceleratorPreference.VENDOR_NPU) {
                    // Prefer XNNPACK / QNN / CPU EP on Android 15+ without touching deprecated NNAPI
                    runCatching { addXnnpack(mapOf("intra_op_num_threads" to intraOpThreads.toString())) }
                }
            }
            val session = env.createSession(modelFile.absolutePath, opts)
            val inName = session.inputNames.first()
            val outName = session.outputNames.first()
            return OnnxRuntimeSession(env, session, inName, outName)
        }
    }
}
