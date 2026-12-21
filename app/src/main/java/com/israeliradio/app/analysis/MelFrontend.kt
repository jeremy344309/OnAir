package com.israeliradio.app.analysis

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10

/**
 * Mel spectrogram exactly as Essentia's TensorflowInputMusiCNN computes it (the input the
 * Discogs-EffNet music model was trained on): 16 kHz mono, 512-sample Hann frames every 256
 * samples, power spectrum, 96 Slaney-mel triangular bands (unit_tri), then log10(1 + 10000·x).
 */
object MelFrontend {
    const val SAMPLE_RATE = 16000
    const val FRAME = 512
    const val HOP = 256
    const val BANDS = 96
    /** Frames per model input (about 2 seconds). */
    const val PATCH = 128
    /** Samples needed for one patch. */
    const val PATCH_SAMPLES = (PATCH - 1) * HOP + FRAME

    private val window = FloatArray(FRAME) { (0.5 - 0.5 * cos(2 * PI * it / (FRAME - 1))).toFloat() }
    private class Band(val start: Int, val weights: FloatArray)
    private val bands: Array<Band> = buildBands()

    internal fun hzToMel(hz: Double): Double =
        if (hz < 1000.0) hz * 3.0 / 200.0 else 15.0 + ln(hz / 1000.0) / (ln(6.4) / 27.0)
    internal fun melToHz(mel: Double): Double =
        if (mel < 15.0) mel * 200.0 / 3.0 else 1000.0 * exp(ln(6.4) / 27.0 * (mel - 15.0))

    private fun buildBands(): Array<Band> {
        val lo = hzToMel(0.0); val hi = hzToMel(SAMPLE_RATE / 2.0)
        val inc = (hi - lo) / (BANDS + 1)
        val freqs = DoubleArray(BANDS + 2) { melToHz(lo + inc * it) }
        val size = FRAME / 2 + 1
        val scale = (SAMPLE_RATE / 2.0) / (size - 1)
        return Array(BANDS) { i ->
            val f0 = freqs[i]; val f1 = freqs[i + 1]; val f2 = freqs[i + 2]
            val jb = ceil(f0 / scale).toInt(); val je = floor(f2 / scale).toInt().coerceAtMost(size - 1)
            val norm = ((f1 - f0) + (f2 - f1)) / 2.0
            val w = FloatArray((je - jb + 1).coerceAtLeast(0)) { k ->
                val b = (jb + k) * scale
                val v = if (b < f1) (b - f0) / (f1 - f0) else (f2 - b) / (f2 - f1)
                (v / norm).toFloat()
            }
            Band(jb, w)
        }
    }

    /** Number of whole frames in [n] samples. */
    fun frameCount(n: Int): Int = if (n < FRAME) 0 else 1 + (n - FRAME) / HOP

    /**
     * Mel frames of [x] (16 kHz mono, -1..1), row-major [frames × 96] written into [out]
     * starting at row 0. Returns the number of frames written.
     */
    fun compute(x: FloatArray, out: FloatArray, maxFrames: Int = Int.MAX_VALUE): Int {
        val n = minOf(frameCount(x.size), maxFrames, out.size / BANDS)
        val fft = fftLocal.get()!!
        val re = FloatArray(FRAME); val im = FloatArray(FRAME); val mag = FloatArray(FRAME / 2 + 1)
        for (f in 0 until n) {
            val off = f * HOP
            for (i in 0 until FRAME) re[i] = x[off + i] * window[i]
            fft.magnitudes(re, im, mag)
            val row = f * BANDS
            for (b in 0 until BANDS) {
                val band = bands[b]
                var s = 0.0
                for (k in band.weights.indices) { val m = mag[band.start + k]; s += m.toDouble() * m * band.weights[k] }
                out[row + b] = log10(1.0 + 10000.0 * s).toFloat()
            }
        }
        return n
    }

    private val fftLocal = ThreadLocal.withInitial { Fft(FRAME) }
}
