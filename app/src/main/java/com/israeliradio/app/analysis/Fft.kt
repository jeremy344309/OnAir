package com.israeliradio.app.analysis

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** In-place iterative radix-2 FFT with precomputed tables (size must be a power of two). */
class Fft(val size: Int) {
    init { require(size >= 2 && size and (size - 1) == 0) { "FFT size must be a power of two" } }
    private val cosT = FloatArray(size / 2) { cos(-2 * PI * it / size).toFloat() }
    private val sinT = FloatArray(size / 2) { sin(-2 * PI * it / size).toFloat() }
    private val rev = IntArray(size).also { r ->
        var j = 0
        for (i in 1 until size) {
            var bit = size shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            r[i] = j
        }
    }

    fun transform(re: FloatArray, im: FloatArray) {
        for (i in 1 until size) {
            val j = rev[i]
            if (i < j) { val t = re[i]; re[i] = re[j]; re[j] = t; val u = im[i]; im[i] = im[j]; im[j] = u }
        }
        var len = 2
        while (len <= size) {
            val half = len / 2
            val step = size / len
            var i = 0
            while (i < size) {
                var k = 0
                for (m in 0 until half) {
                    val wr = cosT[k]; val wi = sinT[k]
                    val a = i + m; val b = a + half
                    val br = re[b] * wr - im[b] * wi
                    val bi = re[b] * wi + im[b] * wr
                    re[b] = re[a] - br; im[b] = im[a] - bi
                    re[a] += br; im[a] += bi
                    k += step
                }
                i += len
            }
            len = len shl 1
        }
    }

    /** Magnitudes of bins 0..size/2 of a real signal (re is overwritten). */
    fun magnitudes(re: FloatArray, im: FloatArray, out: FloatArray) {
        java.util.Arrays.fill(im, 0f)
        transform(re, im)
        for (k in 0..size / 2) out[k] = kotlin.math.sqrt(re[k] * re[k] + im[k] * im[k])
    }
}
