package com.israeliradio.app.viz

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class Side { BOTH, LEFT, RIGHT }

/** Sound as it is being heard right now. */
interface VizSource {
    val rate: Int
    /** Once a picture, [dt] seconds after the last one. False: there is nothing to hear. */
    fun next(dt: Float): Boolean
    /** The last out.size samples (-1..1) up to [back] seconds ago. */
    fun copy(out: FloatArray, side: Side, back: Float = 0f)
}

/** The spectrum of [n] samples. The sines are looked up, not added up. */
internal class Spectrum(private val n: Int) {
    private val c = FloatArray(n / 2) { cos(-2 * PI * it / n).toFloat() }; private val s = FloatArray(n / 2) { sin(-2 * PI * it / n).toFloat() }
    private val order = IntArray(n).also { r -> var j = 0; for (i in 1 until n) { var b = n shr 1; while (j and b != 0) { j = j xor b; b = b shr 1 }; j = j xor b; r[i] = j } }
    private val window = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * it / (n - 1))).toFloat() }
    private val x = FloatArray(n); private val y = FloatArray(n)
    /** How loud each frequency is, from the samples [from] (they stay as they are). */
    fun of(from: FloatArray, out: FloatArray) {
        for (i in 0 until n) { val j = order[i]; x[j] = from[i] * window[i]; y[j] = 0f }
        var size = 2
        while (size <= n) {
            val half = size / 2; val step = n / size; var i = 0
            while (i < n) {
                var k = 0
                for (m in 0 until half) {
                    val wr = c[k]; val wi = s[k]; val a = i + m; val b = a + half; val br = x[b] * wr - y[b] * wi; val bi = x[b] * wi + y[b] * wr
                    x[b] = x[a] - br; y[b] = y[a] - bi; x[a] += br; y[a] += bi; k += step
                }
                i += size
            }
            size = size shl 1
        }
        for (k in 0 until min(out.size, n / 2)) out[k] = sqrt(x[k] * x[k] + y[k] * y[k])
    }
}

/**
 * What the moving pictures need to know about the sound: bands, beats, notes, left and right.
 * One for each picture, used by one thread; only what [wants] asks for is worked out.
 */
class Hearing(val source: VizSource, private val wants: Set<Want> = emptySet()) {
    enum class Want { NOTES, SIDES, NEEDLES, WAVE, TUNE }
    companion object { const val BANDS = 48; const val LOWEST = 36; const val NOTES = 49; private const val N = 2048; private const val LONG = 8192 }

    /** Seconds since the last picture. */
    var dt = 1f / 60; private set
    val bands = FloatArray(BANDS); val left = FloatArray(BANDS); val right = FloatArray(BANDS)
    var low = 0f; private set
    var mid = 0f; private set
    var high = 0f; private set
    /** 1 on a beat, then falling to 0. */
    var hit = 0f; private set
    /** Whether the beat came just now. */
    var struck = false; private set
    private val beats = com.israeliradio.app.ui.BeatFinder()
    /** The two needles (0..1.12), whether each side is too loud, how far they are apart. */
    val needles = FloatArray(2); val hot = FloatArray(2); private val speed = FloatArray(2)
    var width = 0f; private set
    /** Makes quiet music fill the scope too. */
    var gain = 1f; private set
    val waveL = FloatArray(1600); val waveR = FloatArray(1600); private val vl = FloatArray(2205); private val vr = FloatArray(2205)
    /** How strongly each note sounds, C2 to C6. */
    val notes = FloatArray(NOTES); private val wanted = FloatArray(NOTES)

    private val samples = FloatArray(N); private val mags = FloatArray(N / 2); private val fft = Spectrum(N)
    private val longSamples by lazy { FloatArray(LONG) }; private val longMags by lazy { FloatArray(LONG / 2) }; private val longFft by lazy { Spectrum(LONG) }
    private val picSamples by lazy { FloatArray(4096) }; private val picMags by lazy { FloatArray(2048) }; private val picFft by lazy { Spectrum(4096) }
    private var count = 0
    var playing = true; private set
    /** The song that plays, as far as it is known. */
    @Volatile var song = SongTraits()
    /** The leading voice, and where in the song we are (with [Want.TUNE]). */
    /** Nothing moves: what would come little by little is there at once. */
    var settle = false
    val tune = Tune(); val parts = Parts(); private var hop = 0f
    /** 1 when a cymbal or a snare cracks, then falling; the bass; what lies where voices are: all quick. */
    var snap = 0f; private set
    var bass = 0f; private set
    var lead = 0f; private set
    private var usualHigh = 0f; private var busy = 0f; private var usualLead = 0f; private var usualBass = 0f; private val face = FloatArray(20)
    /** Counts beats, at the song's tempo when that is known, and stays in step with the drums. */
    var clock = 0.0; private set
    /** Where a bow is that moves faster the more there is to play. */
    var bowed = 0.0; private set
    private var gap = .55f; private var sinceHit = 0f

    /** Once a picture. False: nothing is heard (everything sinks to rest). */
    fun next(seconds: Float): Boolean {
        dt = seconds.coerceIn(0.001f, 0.1f); count++; struck = false; tune.begin(); bowed += dt * (1.7 + 2.2 * lead)
        playing = source.next(dt); if (!playing) { rest(); return false }
        source.copy(samples, Side.BOTH); fft.of(samples, mags); val rate = source.rate
        val top = min(16_000.0, rate / 2.0 * 0.95)
        for (b in 0 until BANDS) { val level = level(mags, b, top, rate, 512f); val cur = bands[b]; bands[b] = if (level > cur) cur + (level - cur) * min(1f, dt * 28f) else cur - (cur - level) * min(1f, dt * 7f) }
        val k = min(1f, dt * 9)
        low += (average(0, 12) - low) * k; mid += (average(12, 32) - mid) * k; high += (average(32, 48) - high) * k
        val before = hit; hit = beats.next(max(max(bands[1], bands[2]), max(bands[3], bands[4])), dt); struck = hit == 1f && before < 1f
        if (Want.TUNE in wants) follow(rate)
        if (Want.SIDES in wants) { val l = count % 2 == 0; source.copy(samples, if (l) Side.LEFT else Side.RIGHT); fft.of(samples, mags); val out = if (l) left else right
            for (b in 0 until BANDS) { val level = level(mags, b, 16_000.0, rate, 512f); out[b] += (level - out[b]) * min(1f, dt * 2 * (if (level > out[b]) 24f else 6f)) } }
        if (Want.NEEDLES in wants) { source.copy(vl, Side.LEFT); source.copy(vr, Side.RIGHT); swing(vl, 0); swing(vr, 1) }
        if (Want.WAVE in wants) wave()
        if (Want.NOTES in wants && count % 2 == 0) { source.copy(longSamples, Side.BOTH); longFft.of(longSamples, longMags); findNotes(rate, dt * 2) }
        return true
    }

    private fun follow(rate: Int) {
        val h = average(39, 48); if (h > usualHigh + .055f) { if (snap < .5f) busy += 1f; snap = 1f } else snap = max(0f, snap - dt * 5.5f); usualHigh += (h - usualHigh) * min(1f, dt * 6)
        // Measured against what is usual in this song: loud mixes would otherwise always be at the top.
        val b = average(0, 11); usualBass += (b - usualBass) * min(1f, dt * .35f); val l = average(16, 34); usualLead += (l - usualLead) * min(1f, dt * .35f); bass += ((.5f + (b - usualBass) * 2.6f).coerceIn(0f, 1f) * min(1f, b * 3) - bass) * min(1f, dt * 16); lead += ((.5f + (l - usualLead) * 3f).coerceIn(0f, 1f) * min(1f, l * 3) - lead) * min(1f, dt * 16)
        sinceHit += dt; if (struck) { if (sinceHit in .3f..1.2f) gap += (sinceHit - gap) * .12f; sinceHit = 0f; busy += 1f }; busy *= 1 - min(1f, dt * .5f)
        clock += dt * (song.bpm?.let { it / 60 } ?: (1 / gap)); if (struck) { val off = clock - Math.round(clock); clock -= off * .16 }
        hop += dt; if (hop >= .030f) { source.copy(longSamples, Side.BOTH, -LONG / 2f / rate); longFft.of(longSamples, longMags); tune.listen(longMags, rate, LONG, hop, when (song.voice) { Voice.MAN -> 230.0; Voice.WOMAN -> 370.0; else -> 330.0 }); hop = 0f }
        for (i in 0 until 8) { var x = 0f; for (k in 0 until 6) x += bands[i * 6 + k]; face[i] = x / 6 }; for (i in 8 until 20) face[i] *= 1 - min(1f, dt); if (tune.heard) face[8 + tune.tone] += dt
        parts.next(dt, (low + mid + high) / 3, high / (low + mid + .05f), busy, b, face, struck)
    }

    private fun average(a: Int, b: Int): Float { var s = 0f; for (i in a until b) s += bands[i]; return s / (b - a) }
    /** How loud band [b] is, 0..1. */
    private fun level(m: FloatArray, b: Int, top: Double, rate: Int, full: Float): Float {
        val hz = rate.toDouble() / N; val i0 = max(1, (40 * (top / 40).pow(b.toDouble() / BANDS) / hz).toInt()); val i1 = max(i0 + 1, (40 * (top / 40).pow((b + 1.0) / BANDS) / hz).toInt()); var g = 0f
        for (k in i0 until min(i1, N / 2)) if (m[k] > g) g = m[k]
        return ((20 * log10((g / full).coerceAtLeast(1e-6f)) + 3f * b / BANDS + 62f) / 56f).coerceIn(0f, 1f)
    }
    /** A needle follows the voltage with some weight, like a real one. */
    private fun swing(a: FloatArray, c: Int) {
        var s = 0f; var p = 0f; for (x in a) { val y = abs(x); s += y; if (y > p) p = y }
        val target = min(1.12f, s / a.size * 1.11f / 0.316f * 0.708f); val h = dt / 4
        repeat(4) { speed[c] += (260 * (target - needles[c]) - 26 * speed[c]) * h; needles[c] = max(0f, needles[c] + speed[c] * h) }
        hot[c] = if (p > 0.985f) 1f else max(0f, hot[c] - dt * 2.2f)
    }
    private fun wave() {
        source.copy(waveL, Side.LEFT); source.copy(waveR, Side.RIGHT); var m = 1e-9f; var s = 0f; var peak = 1e-3f
        for (i in waveL.indices) { val a = waveL[i] + waveR[i]; val b = waveL[i] - waveR[i]; m += a * a; s += b * b; peak = max(peak, abs(a)) }
        width += (min(1f, sqrt(s / (m + s)) * 1.35f) - width) * min(1f, dt * 2.5f); val want = 1.7f / peak
        gain += (min(6f, want) - gain) * min(1f, dt * (if (want < gain) 8f else 0.8f))
    }
    /** The spectrum [back] seconds ago, for the sound picture: 2048 steps up to half the rate. */
    fun spectrum(back: Float): FloatArray { source.copy(picSamples, Side.BOTH, back); picFft.of(picSamples, picMags); return picMags }

    private class Found(val n: Int, val f: Double, val m: Float)
    /** The peaks of the long spectrum, without the overtones of a note already found. */
    private fun findNotes(rate: Int, dt: Float) {
        val m = longMags; val hz = rate.toDouble() / LONG; var top = 1e-6f; for (k in 10 until 260) if (m[k] > top) top = m[k]
        val loud = ((20 * log10(top / 2048) + 58) / 22).coerceIn(0f, 1f); val found = ArrayList<Found>(); wanted.fill(0f)
        for (k in 11 until 260) if (m[k] > m[k - 1] && m[k] >= m[k + 1] && m[k] > top * 0.10f) {
            val d = 0.5 * (m[k - 1] - m[k + 1]) / (m[k - 1] - 2 * m[k] + m[k + 1]); val f = (k + d) * hz; val n = (69 + 12 * log2(f / 440)).roundToInt() - LOWEST
            if (n !in 0 until NOTES) continue
            if (found.any { o -> val r = f / o.f; val h = Math.round(r); h > 1 && abs(r - h) < 0.035 * h && m[k] < o.m * 1.15f }) continue
            found += Found(n, f, m[k]); wanted[n] = max(wanted[n], (m[k] / top).pow(0.45f) * loud)
        }
        for (i in 0 until NOTES) notes[i] += (wanted[i] - notes[i]) * min(1f, dt * (if (wanted[i] > notes[i]) 26f else 8f))
    }

    private fun rest() {
        fun sink(a: FloatArray, by: Float) { for (i in a.indices) a[i] = max(0f, a[i] - dt * by) }
        sink(bands, 1.5f); sink(left, 1.5f); sink(right, 1.5f); sink(notes, 2f); sink(hot, 2f); needles[0] *= 1 - min(1f, dt * 5); needles[1] *= 1 - min(1f, dt * 5); speed.fill(0f)
        snap = max(0f, snap - dt * 3); bass = max(0f, bass - dt * 2); lead = max(0f, lead - dt * 2); if (Want.TUNE in wants) tune.rest(dt); low = max(0f, low - dt); mid = max(0f, mid - dt); high = max(0f, high - dt); hit = max(0f, hit - dt * 3); for (i in waveL.indices) { waveL[i] *= .8f; waveR[i] *= .8f }
    }
}

/** Two bars of invented music for the previews, when nothing is playing. It is never heard. */
object SampleSound {
    const val RATE = 22_050; private const val BEAT = 0.5
    /** Left and right, 8 seconds that go round. */
    val both: Pair<FloatArray, FloatArray> by lazy {
        val n = (RATE * BEAT * 16).toInt(); val l = FloatArray(n); val r = FloatArray(n); val noise = java.util.Random(7)
        fun hz(note: Int) = 440 * 2.0.pow((note - 69) / 12.0)
        fun play(at: Double, long: Double, note: Int, loud: Double, pan: Double, soft: Double) {
            val a = (at * BEAT * RATE).toInt(); val m = (long * BEAT * RATE).toInt(); val f = hz(note)
            for (i in 0 until m) { val t = i / RATE.toDouble(); val e = min(1.0, t * 120) * kotlin.math.exp(-t * soft) * min(1.0, (m - i) / 400.0); val s = loud * e * (sin(TAU * f * t) + .45 * sin(2 * TAU * f * t) + .22 * sin(3 * TAU * f * t) + .1 * sin(5 * TAU * f * t)); val k = (a + i) % n; l[k] += (s * (1 - pan)).toFloat(); r[k] += (s * (1 + pan)).toFloat() }
        }
        val chords = listOf(listOf(45, 57, 60, 64), listOf(41, 57, 60, 65), listOf(48, 55, 60, 64), listOf(43, 55, 59, 62)); val tune = listOf(76, 74, 72, 69, 72, 74, 76, 79, 77, 76, 74, 72, 74, 71, 67, 71)
        for (bar in 0 until 4) { val c = chords[bar]; val at = bar * 4.0
            for (h in 0 until 8) play(at + h * .5, .45, c[0] - (if (h % 4 == 3) 0 else 12), .20, 0.0, 4.0); for (x in c.drop(1)) play(at, 3.9, x, .055, if (x % 2 == 0) -.6 else .6, .9)
            for (q in 0 until 4) { val a = ((at + q) * BEAT * RATE).toInt()
                for (i in 0 until RATE / 5) { val t = i / RATE.toDouble(); val s = .55 * kotlin.math.exp(-t * 16) * sin(TAU * (48 * t + 6 * (1 - kotlin.math.exp(-t * 30)))); l[(a + i) % n] += s.toFloat(); r[(a + i) % n] += s.toFloat() }
                if (q % 2 == 1) for (i in 0 until RATE / 6) { val s = (noise.nextGaussian() * .10 * kotlin.math.exp(-i / (RATE * .05))).toFloat(); l[(a + i) % n] += s; r[(a + i) % n] += s }
                for (e in 0 until 2) { val b = a + (e * BEAT * RATE / 2).toInt(); for (i in 0 until RATE / 22) { val s = (noise.nextGaussian() * .05 * kotlin.math.exp(-i / (RATE * .012))).toFloat(); l[(b + i) % n] += s * .5f; r[(b + i) % n] += s * 1.2f } } }
        }
        tune.forEachIndexed { i, x -> play(i.toDouble(), .95, x, .13, if (i % 4 < 2) .35 else -.35, 2.2) }
        val top = max(l.maxOf { abs(it) }, r.maxOf { abs(it) }); for (i in 0 until n) { l[i] = l[i] / top * .85f; r[i] = r[i] / top * .85f }; l to r
    }
}

/** Goes round and round a clip. */
class LoopSource(private val l: FloatArray, private val r: FloatArray, override val rate: Int) : VizSource {
    private var at = 0.0
    override fun next(dt: Float): Boolean { at = (at + dt * rate) % l.size; return true }
    override fun copy(out: FloatArray, side: Side, back: Float) {
        val n = l.size; var p = Math.floorMod(at.toInt() - out.size - (back * rate).roundToInt(), n)
        for (i in out.indices) { out[i] = when (side) { Side.LEFT -> l[p]; Side.RIGHT -> r[p]; Side.BOTH -> (l[p] + r[p]) / 2 }; if (++p == n) p = 0 }
    }
}

/** What the app's own player hands out. The sound arrives in lumps; the picture's clock runs evenly beside it. */
class TapSource(private val tap: com.israeliradio.app.songid.AudioTap, private val live: () -> Boolean) : VizSource {
    override var rate = 44_100; private set
    private var at = 0.0; private var epoch = -1
    override fun next(dt: Float): Boolean {
        val r = tap.sampleRate; if (!live() || r <= 0) { epoch = -1; return false }
        rate = r; val want = tap.framesWritten - com.israeliradio.app.ui.VisualizerEngine.DELAY_SECONDS * r
        at += dt * r; val off = want - at
        if (tap.epoch != epoch || abs(off) > .15 * r) { at = want; epoch = tap.epoch } else at += off * min(1f, dt)
        return tap.has(at.toLong(), 8192)
    }
    override fun copy(out: FloatArray, side: Side, back: Float) { tap.copyAt(out, side, at.toLong() - (back * rate).toLong()) }
}
