package com.israeliradio.app.analysis

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.tanh

/** Converts IEEE half-precision bits to float (table-free, exact for normal, subnormal, inf, NaN). */
internal fun halfToFloat(h: Int): Float {
    val sign = (h ushr 15) and 1
    val exp = (h ushr 10) and 0x1f
    val mant = h and 0x3ff
    val bits = when {
        exp == 0 && mant == 0 -> sign shl 31
        exp == 0 -> {
            var m = mant; var e = -14
            while (m and 0x400 == 0) { m = m shl 1; e-- }
            (sign shl 31) or ((e + 127) shl 23) or ((m and 0x3ff) shl 13)
        }
        exp == 31 -> (sign shl 31) or (0xff shl 23) or (mant shl 13)
        else -> (sign shl 31) or ((exp - 15 + 127) shl 23) or (mant shl 13)
    }
    return java.lang.Float.intBitsToFloat(bits)
}

/** All 65536 half-precision values as floats (256 KB), for fast weight reads. */
internal val HALF_TABLE: FloatArray by lazy { FloatArray(65536) { halfToFloat(it) } }

/**
 * One dense layer: y = act(x·W + b), W stored rows=inputs, cols=outputs, kept as half-precision
 * (half the memory of floats) and widened while multiplying.
 */
class Dense(val inputs: Int, val outputs: Int, private val w: ShortArray, val b: FloatArray, val act: Int) {
    fun apply(x: FloatArray): FloatArray {
        require(x.size == inputs) { "expected $inputs inputs, got ${x.size}" }
        val t = HALF_TABLE
        val y = b.copyOf()
        for (i in 0 until inputs) {
            val xi = x[i]
            if (xi == 0f) continue
            val row = i * outputs
            for (j in 0 until outputs) y[j] += xi * t[w[row + j].toInt() and 0xffff]
        }
        when (act) {
            ACT_RELU -> for (j in y.indices) if (y[j] < 0f) y[j] = 0f
            ACT_SIGMOID -> for (j in y.indices) y[j] = (1.0 / (1.0 + exp(-y[j].toDouble()))).toFloat()
            ACT_TANH -> for (j in y.indices) y[j] = tanh(y[j].toDouble()).toFloat()
            ACT_SOFTMAX -> {
                val m = y.max(); var s = 0.0
                for (j in y.indices) { val e = exp((y[j] - m).toDouble()); y[j] = e.toFloat(); s += e }
                for (j in y.indices) y[j] = (y[j] / s).toFloat()
            }
        }
        return y
    }
    companion object { const val ACT_LINEAR = 0; const val ACT_RELU = 1; const val ACT_SIGMOID = 2; const val ACT_SOFTMAX = 3; const val ACT_TANH = 4 }
}

@Serializable
data class HeadInfo(val name: String, val offset: Int, val layers: Int, val classes: List<String> = emptyList(), val type: String? = null)
@Serializable
data class HeadsIndex(val embedding: Int, val heads: List<HeadInfo>)

/** A small classifier that reads the music model's embedding (e.g. instruments, moods). */
class Head(val name: String, val classes: List<String>, private val layers: List<Dense>) {
    val inputs: Int get() = layers.first().inputs
    fun predict(embedding: FloatArray): FloatArray {
        var x = embedding
        for (l in layers) x = l.apply(x)
        return x
    }
}

object HeadsLoader {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Reads heads.bin (layer header: inputs, outputs, activation as int32; W as float16; b as float32).
     * A head that can't be read is skipped (the others still work).
     */
    fun load(indexJson: String, bin: ByteArray, only: Set<String>? = null, onSkip: (String, Throwable) -> Unit = { _, _ -> }): Map<String, Head> {
        val index = json.decodeFromString(HeadsIndex.serializer(), indexJson)
        val buf = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        val out = LinkedHashMap<String, Head>()
        for (h in index.heads) {
            if (only != null && h.name !in only) continue
            try { out[h.name] = readHead(buf, h) } catch (e: Exception) { onSkip(h.name, e) }
        }
        return out
    }

    private fun readHead(buf: ByteBuffer, h: HeadInfo): Head {
            require(h.offset in 0 until buf.capacity()) { "bad offset" }
            buf.position(h.offset)
            val layers = ArrayList<Dense>()
            repeat(h.layers) {
                val inputs = buf.int; val outputs = buf.int; val act = buf.int
                require(inputs in 1..8192 && outputs in 1..8192 && act in 0..4) { "bad layer in ${h.name}" }
                val w = ShortArray(inputs * outputs) { buf.short }
                val b = FloatArray(outputs) { buf.float }
                layers += Dense(inputs, outputs, w, b, act)
            }
            for (k in 1 until layers.size) require(layers[k].inputs == layers[k - 1].outputs) { "shape mismatch in ${h.name}" }
            require(h.classes.isEmpty() || h.classes.size == layers.last().outputs) { "class count mismatch in ${h.name}" }
            return Head(h.name, h.classes, layers)
    }
}
