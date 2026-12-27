package com.israeliradio.app.viz

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The leading voice in a mix: which pitch stands out, with its overtones, and doesn't jump about.
 * It gives the line of a melody, not a score: chords and loud basses can still fool it.
 */
class Tune {
    companion object { const val STEPS = 118; private const val PER_OCTAVE = 36.0; private const val LOW = 110.0; const val KEEP = 180 }
    private var rate = 0; private var hz = 1.0; private val at = Array(STEPS) { IntArray(6) }; private val prior = FloatArray(STEPS); private var around = 0.0
    private var sum = FloatArray(0); private var white = FloatArray(0); private val now = FloatArray(STEPS); private var track = FloatArray(STEPS); private var next = FloatArray(STEPS); private val order = FloatArray(STEPS); private val five = FloatArray(5); private var fives = 0
    /** Steps of a third of a half tone above 110 Hz; and whether a melody is heard at all. */
    var pitch = 40f; private set
    var heard = false; private set
    /** 0..1 within what was sung lately: high and low as one hears it. */
    var height = .5f; private set
    /** 1 when a new note begins, then falling. */
    var fresh = 0f; private set
    /** Goes up by one with every new note. */
    var notes = 0; private set
    /** The half tone (0 = C … 11 = B) that sounds now. */
    val tone get() = Math.floorMod(Math.round(pitch / 3f) + 9, 12)
    private var hold = 0f; private var since = 1f; private var last = 40f; private var steady = 0f; private var lowest = 28f; private var highest = 58f
    /** The heights of the last seconds, newest last: what the ribbon in the sky is drawn from. Below 0: silence. */
    val past = FloatArray(KEEP) { -1f }; private var tick = 0f
    var moved = 0f; private set

    private fun prepare(rate: Int, n: Int, middle: Double) {
        if (rate != this.rate) { this.rate = rate; hz = rate.toDouble() / n; sum = FloatArray((5000 / hz).toInt() + 2); white = FloatArray(sum.size); for (c in 0 until STEPS) for (h in 0 until 6) at[c][h] = Math.round(LOW * 2.0.pow(c / PER_OCTAVE) * (h + 1) / hz).toInt(); around = 0.0 }
        if (middle != around) { around = middle; for (c in 0 until STEPS) prior[c] = exp(-.5 * (log2(LOW * 2.0.pow(c / PER_OCTAVE) / middle) / .9).pow(2)).toFloat() }
    }

    /** @param m how loud each frequency is, from [n] samples; @param middle where the voice usually is */
    fun listen(m: FloatArray, rate: Int, n: Int, dt: Float, middle: Double = 400.0) {
        prepare(rate, n, middle); val size = min(white.size, m.size); sum[0] = 0f; for (k in 1 until size) sum[k] = sum[k - 1] + m[k]
        var loud = 0f
        for (k in 2 until size - 1) { val a = max(1, (k / 1.26).toInt()); val b = min(size - 1, (k * 1.26).toInt() + 1); val mean = (sum[b] - sum[a - 1]) / (b - a + 1); white[k] = log2((m[k] + .02f) / (mean + .02f)).coerceIn(0f, 3f); loud = max(loud, m[k]) }
        fun e(k: Int): Float = if (k < 2 || k >= size - 2) 0f else max(white[k], max(white[k - 1], white[k + 1]))
        for (c in 0 until STEPS) { var s = 0f; var w = 1f; var all = 0f; for (h in 0 until 6) { s += w * e(at[c][h]); all += w; w *= .8f }; now[c] = s / all * (.6f + .4f * min(1f, (e(at[c][0]) + e(at[c][2])) / 2)) * prior[c] }
        // It may slide, but a far jump has to be worth it.
        var best = 0; for (c in 0 until STEPS) { var t = -9f; for (j in 0 until STEPS) t = max(t, track[j] - min(.02f * abs(c - j), .35f)); next[c] = now[c] + .85f * t; if (next[c] > next[best]) best = c }
        val base = next[best]; for (c in 0 until STEPS) track[c] = next[c] - base
        System.arraycopy(now, 0, order, 0, STEPS); order.sort(); val top = order[STEPS - 1]; val sure = (top - order[STEPS / 2]) / (top + .15f)
        if (loud > 1.2f && sure > (if (heard) .34f else .48f)) { heard = true; hold = .14f } else { hold -= dt; if (hold <= 0) heard = false }
        since += dt; fresh = max(0f, fresh - dt * 4); tick += dt
        if (heard) {
            five[fives++ % 5] = best.toFloat(); val s = five.copyOf(min(5, fives)); s.sort(); val p = s[s.size / 2]
            if (abs(p - last) > 2.2f) { steady += dt; if (steady > .05f && since > .11f) { last = p; steady = 0f; since = 0f; fresh = 1f; notes++ } } else steady = 0f
            pitch += (p - pitch) * min(1f, dt * 22)
            lowest += (min(lowest + .6f * dt, pitch) - lowest) * (if (pitch < lowest) min(1f, dt * 3) else 1f); highest += (max(highest - .6f * dt, pitch) - highest) * (if (pitch > highest) min(1f, dt * 3) else 1f)
            if (highest - lowest < 24) { val m2 = (highest + lowest) / 2; lowest = m2 - 12; highest = m2 + 12 }
            height += (((pitch - lowest) / (highest - lowest)).coerceIn(0f, 1f) - height) * min(1f, dt * 14)
        }
        while (tick >= STEP) { tick -= STEP; moved++; System.arraycopy(past, 1, past, 0, KEEP - 1); past[KEEP - 1] = if (heard) height else -1f }
    }
    /** A new picture. ([moved]: since the one before.) */
    fun begin() { moved = 0f }
    /** Nothing is heard. */
    fun rest(dt: Float) { heard = false; fresh = max(0f, fresh - dt * 4); tick += dt; while (tick >= STEP) { tick -= STEP; moved++; System.arraycopy(past, 1, past, 0, KEEP - 1); past[KEEP - 1] = -1f } }
}
/** Seconds between two points of [Tune.past]. */
internal const val STEP = 1f / 30

/** Where in the song we are: something quiet, the verse, or the big part; and when a new part begins. */
class Parts {
    enum class Part { CALM, EVEN, BIG }
    var part = Part.EVEN; private set
    /** 0 calm … 1 big, without jerks. */
    var level = .5f; private set
    /** Tension: it gets brighter and busier while the bass is gone. */
    var rising = 0f; private set
    /** True for one picture when a new part of the song begins. */
    var turned = false; private set
    var count = 0; private set
    private val old = ArrayList<FloatArray>(); private var tick = 0f; private var held = 0f; private var over = 0f; private var x = .5f; private var due = false; private var quiet = 99f; private val ago = ArrayDeque<FloatArray>(); private val shifts = ArrayDeque<Float>()
    private fun rank(i: Int, v: Float): Float { var n = 0; for (o in old) if (o[i] < v) n++; return if (old.isEmpty()) .5f else n / old.size.toFloat() }
    /** @param face the bands and notes of now: what the music looks like */
    fun next(dt: Float, loud: Float, bright: Float, busy: Float, bass: Float, face: FloatArray, beat: Boolean) {
        turned = false; tick += dt; held += dt; quiet += dt; level += ((when (part) { Part.CALM -> 0f; Part.EVEN -> .5f; Part.BIG -> 1f }) - level) * min(1f, dt * 1.2f)
        if (due && (beat || quiet > 12f)) { due = false; turned = true; count++; quiet = 0f }
        if (tick < .5f) return; tick = 0f
        val v = floatArrayOf(loud, bright, busy, bass)
        val r = FloatArray(4) { rank(it, v[it]) }; old += v; if (old.size > 180) old.removeAt(0)
        x += (.25f * r[0] + .25f * r[1] + .3f * r[2] + .2f * r[3] - x) * .28f
        if (old.size > 24 && held > 8f) { val want = when { part != Part.BIG && x > .68f -> Part.BIG; part == Part.BIG && x < .5f -> Part.EVEN; part != Part.CALM && x < .27f -> Part.CALM; part == Part.CALM && x > .4f -> Part.EVEN; else -> part }; if (want != part) { over += .5f; if (over >= 1.5f) { part = want; held = 0f; over = 0f; if (quiet > 6f) due = true } } else over = 0f }
        rising += ((if (r[3] < .3f && r[1] > .6f && r[2] > .55f && old.size > 24) 1f else 0f) - rising) * .3f
        ago.addLast(face.copyOf()); if (ago.size > 24) ago.removeFirst()
        if (ago.size == 24) {
            fun mean(a: Int, b: Int) = FloatArray(face.size) { i -> var s = 0f; for (k in a until b) s += ago[k][i]; s / (b - a) }
            val a = mean(0, 16); val b = mean(16, 24); var ab = 0f; var aa = 1e-6f; var bb = 1e-6f; for (i in a.indices) { ab += a[i] * b[i]; aa += a[i] * a[i]; bb += b[i] * b[i] }
            val d = 1 - ab / sqrt(aa * bb); shifts.addLast(d); if (shifts.size > 120) shifts.removeFirst(); val s = shifts.sorted(); val mid = s[s.size / 2]; val dev = s.map { abs(it - mid) }.sorted()[s.size / 2]; if (shifts.size > 16 && d > mid + 3.2f * dev && d > .03f && quiet > 10f) due = true }
    }
    fun reset() { old.clear(); ago.clear(); shifts.clear(); part = Part.EVEN; x = .5f; held = 0f; due = false; quiet = 0f }
}
