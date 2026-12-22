package com.israeliradio.app.analysis

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A musical key such as "A minor". [tonic] 0 = C … 11 = B. */
data class MusicKey(val tonic: Int, val minor: Boolean, val confidence: Float) {
    fun name(hebrew: Boolean = false): String {
        val n = (if (minor) MINOR_NAMES else MAJOR_NAMES)[tonic]
        // (The marks keep "B♭" in order inside Hebrew.)
        return if (hebrew) "\u2066$n\u2069 ${if (minor) "מינור" else "מז׳ור"}" else "$n ${if (minor) "minor" else "major"}"
    }
    /** The key with the same notes (C major ↔ A minor), which sound analysis often can't tell apart. */
    val relative: MusicKey get() = if (minor) MusicKey((tonic + 3) % 12, false, confidence) else MusicKey((tonic + 9) % 12, true, confidence)
    /** "C major / A minor", the detected one first. */
    fun pairName(hebrew: Boolean = false): String = name(hebrew) + " / " + relative.name(hebrew)
    /** The seven notes of the key, each spelled with its own letter (F♯ major: F♯ G♯ A♯ B C♯ D♯ E♯). */
    fun scaleNotes(): List<Pair<Int, String>> {
        val tonicName = (if (minor) MINOR_NAMES else MAJOR_NAMES)[tonic]
        val letters = "CDEFGAB"
        val natural = intArrayOf(0, 2, 4, 5, 7, 9, 11)
        val start = letters.indexOf(tonicName[0])
        val steps = if (minor) listOf(0, 2, 3, 5, 7, 8, 10) else listOf(0, 2, 4, 5, 7, 9, 11)
        return steps.mapIndexed { i, st ->
            val pc = (tonic + st) % 12
            val li = (start + i) % 7
            val diff = ((pc - natural[li]) % 12 + 12) % 12
            val acc = when (diff) { 0 -> ""; 1 -> "♯"; 2 -> "𝄪"; 11 -> "♭"; 10 -> "𝄫"; else -> "?" }
            pc to "${letters[li]}$acc"
        }
    }

    /** How a note is best written in this key: its scale spelling, else sharps or flats as the key prefers. */
    fun spell(pc: Int): String {
        scaleNotes().firstOrNull { it.first == pc }?.let { return it.second }
        val flats = scaleNotes().any { it.second.endsWith("♭") }
        return (if (flats) MAJOR_NAMES else SHARP_NAMES)[pc]
    }

    companion object {
        val SHARP_NAMES = listOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
        /** Pitch names for the wheel. */
        val NOTE_NAMES = listOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")
        /** How keys are usually spelled (B major / G♯ minor, D♭ major / B♭ minor). */
        val MAJOR_NAMES = listOf("C", "D♭", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")
        val MINOR_NAMES = listOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "G♯", "A", "B♭", "B")
    }
}

data class ToneResult(
    /** Average pitch-class energy, 12 values normalised so the largest is 1. */
    val chroma: FloatArray,
    val key: MusicKey?,
    val bpm: Float?,
    val bpmConfidence: Float,
    /** Loudness in dBFS (RMS). */
    val loudnessDb: Float,
    /** 0..1: how much of the sound is high frequencies (spectral centroid). */
    val brightness: Float,
    /** 0..1: how much the loudness changes beat to beat (punchiness). */
    val punch: Float,
)

/**
 * Key, tempo and energy from the sound itself (no AI model): chroma + key profiles for the key,
 * onset-strength autocorrelation for the tempo. Works on 16 kHz mono audio.
 */
object ToneAnalyzer {
    private const val SR = 16000
    // Key profiles (Temperley 2005 / Krumhansl-Kessler). Temperley does better on pop/rock.
    private val MAJOR_T = floatArrayOf(5.0f, 2.0f, 3.5f, 2.0f, 4.5f, 4.0f, 2.0f, 4.5f, 2.0f, 3.5f, 1.5f, 4.0f)
    private val MINOR_T = floatArrayOf(5.0f, 2.0f, 3.5f, 4.5f, 2.0f, 4.0f, 2.0f, 4.5f, 3.5f, 2.0f, 1.5f, 4.0f)
    private val MAJOR_K = floatArrayOf(6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f)
    private val MINOR_K = floatArrayOf(6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f)
    var profile = "temperley"

    private const val KEY_FFT = 8192
    private const val KEY_HOP = 2048
    private val keyWindow = FloatArray(KEY_FFT) { (0.5 - 0.5 * cos(2 * PI * it / (KEY_FFT - 1))).toFloat() }
    // Bin → pitch class (or -1 outside 55 Hz..2 kHz), with a weight that fades at both ends.
    private val binPc = IntArray(KEY_FFT / 2 + 1)
    private val binW = FloatArray(KEY_FFT / 2 + 1)
    init {
        for (k in binPc.indices) {
            val f = k * SR.toDouble() / KEY_FFT
            if (f < 55 || f > 2000) { binPc[k] = -1; continue }
            val midi = 69 + 12 * log2(f / 440.0)
            val near = midi.roundToInt()
            // Only bins close to a semitone centre count (reduces smearing between notes).
            if (abs(midi - near) > 0.35) { binPc[k] = -1; continue }
            binPc[k] = ((near % 12) + 12) % 12
            binW[k] = (if (f < 110) (f - 55) / 55.0 else if (f > 1000) (2000 - f) / 1000.0 else 1.0).toFloat()
        }
    }

    private const val ON_FFT = 1024
    private const val ON_HOP = 256
    private val onWindow = FloatArray(ON_FFT) { (0.5 - 0.5 * cos(2 * PI * it / (ON_FFT - 1))).toFloat() }

    /** Chroma summed over the audio (not normalised), or null if too short. */
    fun chroma(x: FloatArray): FloatArray? {
        if (x.size < KEY_FFT) return null
        val fft = Fft(KEY_FFT)
        val re = FloatArray(KEY_FFT); val im = FloatArray(KEY_FFT); val mag = FloatArray(KEY_FFT / 2 + 1)
        val acc = FloatArray(12)
        var off = 0
        val frame = FloatArray(12)
        while (off + KEY_FFT <= x.size) {
            for (i in 0 until KEY_FFT) re[i] = x[off + i] * keyWindow[i]
            fft.magnitudes(re, im, mag)
            java.util.Arrays.fill(frame, 0f)
            for (k in mag.indices) { val pc = binPc[k]; if (pc >= 0) frame[pc] += binW[k] * ln(1f + 100f * mag[k]) }
            // Each frame counts by its own shape, so loud parts don't dominate.
            val m = frame.max()
            if (m > 1e-3f) for (p in 0 until 12) acc[p] += frame[p] / m
            off += KEY_HOP
        }
        return acc
    }

    /** Chroma of each 0.5 s frame (hop 0.128 s), each scaled so its strongest note is 1; quiet frames are all zero. */
    fun chromaFrames(x: FloatArray): List<FloatArray> {
        if (x.size < KEY_FFT) return emptyList()
        val fft = Fft(KEY_FFT)
        val re = FloatArray(KEY_FFT); val im = FloatArray(KEY_FFT); val mag = FloatArray(KEY_FFT / 2 + 1)
        val out = ArrayList<FloatArray>()
        var off = 0
        while (off + KEY_FFT <= x.size) {
            for (i in 0 until KEY_FFT) re[i] = x[off + i] * keyWindow[i]
            fft.magnitudes(re, im, mag)
            val frame = FloatArray(12)
            for (k in mag.indices) { val pc = binPc[k]; if (pc >= 0) frame[pc] += binW[k] * ln(1f + 100f * mag[k]) }
            val m = frame.max()
            if (m > 1e-3f) for (p in 0 until 12) frame[p] /= m else java.util.Arrays.fill(frame, 0f)
            out += frame
            off += KEY_HOP
        }
        return out
    }

    /** Seconds of audio between two chroma frames. */
    val FRAME_HOP_S: Float = KEY_HOP.toFloat() / SR

    fun keyFromChroma(acc: FloatArray): MusicKey? {
        val total = acc.sum()
        if (total <= 0f) return null
        val (maj, min) = if (profile == "krumhansl") MAJOR_K to MINOR_K else MAJOR_T to MINOR_T
        var best = -2.0; var second = -2.0; var bestKey = 0; var bestMinor = false
        for (minor in listOf(false, true)) for (t in 0 until 12) {
            val p = if (minor) min else maj
            val r = pearson(acc) { p[(it - t + 12) % 12] }
            if (r > best) { second = best; best = r; bestKey = t; bestMinor = minor } else if (r > second) second = r
        }
        if (best < 0.3) return null
        val conf = ((best - second) * 4 + (best - 0.3)).toFloat().coerceIn(0f, 1f)
        return MusicKey(bestKey, bestMinor, conf)
    }

    private inline fun pearson(a: FloatArray, b: (Int) -> Float): Double {
        var ma = 0.0; var mb = 0.0
        for (i in 0 until 12) { ma += a[i]; mb += b(i) }
        ma /= 12; mb /= 12
        var num = 0.0; var da = 0.0; var db = 0.0
        for (i in 0 until 12) { val x = a[i] - ma; val y = b(i) - mb; num += x * y; da += x * x; db += y * y }
        return if (da <= 0 || db <= 0) 0.0 else num / sqrt(da * db)
    }

    /** Onset strength envelope (one value per 16 ms). */
    fun onsetEnvelope(x: FloatArray): FloatArray {
        val n = if (x.size < ON_FFT) 0 else 1 + (x.size - ON_FFT) / ON_HOP
        val env = FloatArray(n)
        if (n == 0) return env
        val fft = Fft(ON_FFT)
        val re = FloatArray(ON_FFT); val im = FloatArray(ON_FFT); val mag = FloatArray(ON_FFT / 2 + 1)
        val prev = FloatArray(ON_FFT / 2 + 1)
        for (f in 0 until n) {
            for (i in 0 until ON_FFT) re[i] = x[f * ON_HOP + i] * onWindow[i]
            fft.magnitudes(re, im, mag)
            var s = 0f
            for (k in 2 until mag.size) {
                val v = ln(1f + 1000f * mag[k])
                if (f > 0) { val d = v - prev[k]; if (d > 0) s += d }
                prev[k] = v
            }
            env[f] = s
        }
        return env
    }

    /** Tempo in BPM with a 0..1 confidence, from an onset envelope (hop 16 ms). */
    fun tempo(env: FloatArray): Pair<Float, Float>? {
        val fps = SR.toDouble() / ON_HOP
        if (env.size < fps * 5) return null
        // Remove the slow trend so only the pulses remain.
        val w = (fps * 0.5).toInt()
        val hp = FloatArray(env.size)
        var run = 0.0
        for (i in env.indices) {
            run += env[i]; if (i >= w) run -= env[i - w]
            val mean = run / minOf(i + 1, w)
            hp[i] = max(0.0, env[i] - mean).toFloat()
        }
        val minLag = (fps * 60 / 200).toInt(); val maxLag = (fps * 60 / 55).toInt()
        // Lags out to twice the range, so every tempo can be checked against its half tempo the same way.
        val top = minOf(maxLag * 2 + 2, hp.size / 2)
        if (top <= maxLag + 1) return null
        val ac = DoubleArray(top + 1)
        for (lag in minLag..top) {
            var s = 0.0
            for (i in lag until hp.size) s += hp[i] * hp[i - lag]
            ac[lag] = s / (hp.size - lag)
        }
        // Weight towards the tempi people tap along to (log-normal around 115 BPM), and reward a lag
        // whose double also lines up (real beats repeat).
        var best = -1.0; var bestLag = 0
        var mean = 0.0
        for (lag in minLag..maxLag) {
            val bpm = 60 * fps / lag
            val prior = kotlin.math.exp(-0.5 * (log2(bpm / 115.0) / 0.9).let { it * it })
            val v = (ac[lag] + 0.5 * ac[minOf(lag * 2, top)]) * prior
            mean += ac[lag]
            if (v > best) { best = v; bestLag = lag }
        }
        mean /= (maxLag - minLag + 1)
        if (bestLag == 0 || mean <= 0) return null
        // Parabolic interpolation for a finer tempo.
        val a = if (bestLag > minLag) ac[bestLag - 1] else ac[bestLag]; val b = ac[bestLag]; val c = ac[bestLag + 1]
        val d = a - 2 * b + c
        val shift = if (d != 0.0) (0.5 * (a - c) / d).coerceIn(-0.5, 0.5) else 0.0
        val bpm = (60 * fps / (bestLag + shift)).toFloat()
        val conf = ((ac[bestLag] / mean - 1.0) / 3.0).toFloat().coerceIn(0f, 1f)
        return bpm to conf
    }

    /** Everything at once for a stretch of audio (ideally 8–15 s). */
    fun analyze(x: FloatArray, chromaOfX: FloatArray? = null): ToneResult {
        // The chroma of this same audio when the caller already has it (saves doing it twice).
        val acc = chromaOfX?.copyOf() ?: chroma(x) ?: FloatArray(12)
        val key = keyFromChroma(acc)
        val env = onsetEnvelope(x)
        val t = tempo(env)
        var sum = 0.0
        for (v in x) sum += v.toDouble() * v
        val rms = sqrt(sum / max(1, x.size))
        val loud = (20 * log10(max(rms, 1e-6))).toFloat()
        val bright = brightness(x)
        // Punch: spread of the onset envelope relative to its mean.
        val punch = if (env.isEmpty()) 0f else {
            val m = env.average()
            val sd = sqrt(env.sumOf { (it - m) * (it - m) } / env.size)
            if (m <= 0) 0f else (sd / m / 1.5).toFloat().coerceIn(0f, 1f)
        }
        val mx = acc.max()
        val norm = FloatArray(12) { if (mx > 0) acc[it] / mx else 0f }
        return ToneResult(norm, key, t?.first, t?.second ?: 0f, loud, bright, punch)
    }

    private fun brightness(x: FloatArray): Float {
        if (x.size < ON_FFT) return 0f
        val fft = Fft(ON_FFT)
        val re = FloatArray(ON_FFT); val im = FloatArray(ON_FFT); val mag = FloatArray(ON_FFT / 2 + 1)
        var num = 0.0; var den = 0.0
        var off = 0
        val step = max(ON_FFT, x.size / 40)
        while (off + ON_FFT <= x.size) {
            for (i in 0 until ON_FFT) re[i] = x[off + i] * onWindow[i]
            fft.magnitudes(re, im, mag)
            for (k in 1 until mag.size) { val f = k * SR.toDouble() / ON_FFT; num += f * mag[k]; den += mag[k] }
            off += step
        }
        if (den <= 0) return 0f
        val centroid = num / den
        // ~800 Hz is dark, ~3500 Hz is very bright.
        return ((centroid - 800) / 2700).toFloat().coerceIn(0f, 1f)
    }
}
