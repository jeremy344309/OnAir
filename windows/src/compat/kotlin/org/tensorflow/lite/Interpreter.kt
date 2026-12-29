package org.tensorflow.lite

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** The phone's way of asking a network, answered by the computer's library. The networks are the same ones, turned into its form. */
class Interpreter(model: ByteBuffer, o: Options = Options()) : AutoCloseable {
    class Options { internal var threads = 2; fun setNumThreads(n: Int) = apply { threads = n } }
    class Tensor internal constructor(private val n: Int) { fun numElements() = n }
    private val session: OrtSession = OrtSession.SessionOptions().use { s -> s.setIntraOpNumThreads(o.threads); s.setInterOpNumThreads(1); s.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT); s.addConfigEntry("session.intra_op.allow_spinning", "0")
        val b = ByteArray(model.remaining()); model.duplicate().get(b); env.createSession(b, s) }
    private fun shape(i: ai.onnxruntime.NodeInfo) = (i.info as ai.onnxruntime.TensorInfo).shape.let { a -> LongArray(a.size) { if (a[it] < 1) 1 else a[it] } }
    private val inName = session.inputNames.first(); private val inShape = shape(session.inputInfo[inName]!!); private val outNames = session.outputNames.toList(); private val outShapes = outNames.map { shape(session.outputInfo[it]!!) }
    private fun count(a: LongArray) = a.fold(1L) { x, y -> x * y }.toInt()
    fun getInputTensor(i: Int) = Tensor(count(inShape)); fun getOutputTensor(i: Int) = Tensor(count(outShapes[i])); val outputTensorCount: Int get() = outNames.size
    private val room = ByteBuffer.allocateDirect(count(inShape) * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    fun run(x: Any, y: Any) = runForMultipleInputsOutputs(arrayOf(x), mapOf(0 to y))
    fun runForMultipleInputsOutputs(x: Array<Any>, out: Map<Int, Any>) {
        val a = x[0]; val f = if (a is FloatBuffer && a.isDirect && a.position() == 0) a else { room.clear(); pour(a, room); room.flip(); room }
        OnnxTensor.createTensor(env, f.duplicate().apply { limit(count(inShape)) }, inShape).use { t -> session.run(mapOf(inName to t)).use { r -> for ((i, y) in out) (r.get(i) as OnnxTensor).floatBuffer.let { fill(it, y) } } }
    }
    private fun pour(a: Any, to: FloatBuffer) { when (a) { is FloatArray -> to.put(a); is FloatBuffer -> to.put(a.duplicate()); is ByteBuffer -> to.put(a.duplicate().order(ByteOrder.nativeOrder()).also { it.rewind() }.asFloatBuffer()); is Array<*> -> a.forEach { pour(it!!, to) }; else -> error("unexpected input") } }
    private fun fill(from: FloatBuffer, a: Any) { when (a) { is FloatArray -> from.get(a); is FloatBuffer -> { val n = minOf(from.remaining(), a.remaining()); val p = a.position(); a.put(from.duplicate().apply { limit(position() + n) }); a.position(p) }; is ByteBuffer -> { a.duplicate().order(ByteOrder.nativeOrder()).asFloatBuffer().put(from) }; is Array<*> -> a.forEach { fill(from, it!!) }; else -> error("unexpected output") } }
    override fun close() = session.close()
    private companion object { val env: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() } }
}
