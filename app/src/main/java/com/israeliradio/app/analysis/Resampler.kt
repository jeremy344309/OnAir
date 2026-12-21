package com.israeliradio.app.analysis

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Converts audio to 16 kHz with a proper low-pass filter (windowed sinc), so sounds above 8 kHz
 * don't fold back into the analysed audio the way plain linear interpolation lets them.
 */
object Resampler {
    const val OUT_RATE = 16000
    private const val HALF_TAPS = 16

    private val cache = HashMap<Int, Array<FloatArray>>()
    private const val PHASES = 256

    /** Filter tables for [inRate] → 16 kHz: one row of 2·HALF_TAPS weights per fractional phase. */
    private fun tables(inRate: Int): Array<FloatArray> = synchronized(cache) {
        cache.getOrPut(inRate) {
            val ratio = OUT_RATE.toDouble() / inRate
            // Cut-off a little under the new Nyquist frequency (8 kHz).
            val cutoff = minOf(1.0, ratio) * 0.94
            Array(PHASES) { p ->
                val frac = p.toDouble() / PHASES
                val w = FloatArray(2 * HALF_TAPS)
                var sum = 0.0
                for (k in 0 until 2 * HALF_TAPS) {
                    val x = (k - HALF_TAPS + 1) - frac
                    val sinc = if (abs(x) < 1e-9) 1.0 else sin(PI * cutoff * x) / (PI * cutoff * x)
                    // Blackman window over the taps.
                    val n = (x + HALF_TAPS) / (2.0 * HALF_TAPS)
                    val win = if (n < 0 || n > 1) 0.0 else 0.42 - 0.5 * cos(2 * PI * n) + 0.08 * cos(4 * PI * n)
                    val v = sinc * win
                    w[k] = v.toFloat(); sum += v
                }
                for (k in w.indices) w[k] = (w[k] / sum).toFloat()
                w
            }
        }
    }

    /** [x] (mono, -1..1) at [inRate] as 16 kHz. */
    fun to16k(x: FloatArray, inRate: Int): FloatArray {
        if (inRate == OUT_RATE || inRate <= 0) return x.copyOf()
        val t = tables(inRate)
        val step = inRate.toDouble() / OUT_RATE
        val n = (x.size / step).toInt()
        val out = FloatArray(n)
        for (i in 0 until n) {
            val pos = i * step
            val base = floor(pos).toInt()
            val phase = ((pos - base) * PHASES).toInt().coerceIn(0, PHASES - 1)
            val w = t[phase]
            var acc = 0f
            var j = base - HALF_TAPS + 1
            for (k in w.indices) {
                if (j in x.indices) acc += x[j] * w[k]
                j++
            }
            out[i] = acc
        }
        return out
    }
}
