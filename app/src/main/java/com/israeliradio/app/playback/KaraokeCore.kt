package com.israeliradio.app.playback

import com.israeliradio.app.analysis.Fft
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/** Tells which part of the sound is a singer's: [FRAMES] × [BINS] × 2 loudnesses in, as many shares (0..1) out. Always asked on the same thread. */
fun interface VoiceNet {
    fun run(loud: FloatBuffer, share: FloatBuffer)
    companion object { const val FRAMES = 128; const val BINS = 1024 }
}

/**
 * Takes the singer out of a finished mix, piece by piece. It needs about a second of sound ahead, and that
 * is there: a player reads ahead anyway. So what goes in comes out later, but every sample does come out,
 * exactly once and in order, or the player would lose its place.
 *
 * The player's thread only copies ([put], [take]); [work] does the calculating on a thread of its own.
 * When that one is late, the sound goes on as it was sent. Pure Kotlin, so it can be tested.
 */
class KaraokeCore {
    private val lock = Object()
    private var rate = 44_100; private var channels = 2
    /** The sound as it came, and what became of it: rings, counted in samples for all channels since the last [flush]. */
    private var orig = ShortArray(0); private var done = ShortArray(0)
    private var inAt = 0L; private var doneAt = 0L; private var outAt = 0L
    /** From here to [inAt] the original is kept; otherwise it simply passed through. */
    private var keptFrom = Long.MAX_VALUE; private var keptTo = Long.MAX_VALUE
    private var wanted = false; private var on = false; private var leaving = false; private var ended = false; private var generation = 0
    /** Pieces in a row that weren't ready in time. */
    @Volatile var late = 0; private set
    /** 1: the singer is taken out; 0: everything as sent. Changes come softly. */
    @Volatile var strength = 1f

    fun configure(rate: Int, channels: Int) = synchronized(lock) { this.rate = rate; this.channels = channels; drop() }
    /** This kind of sound can be worked on. */
    val fits: Boolean get() = channels in 1..2 && rate in 11_025..96_000
    /** The place in the sound has jumped. */
    fun flush() = synchronized(lock) { drop() }
    private fun drop() { generation++; inAt = 0; doneAt = 0; outAt = 0; keptFrom = Long.MAX_VALUE; keptTo = Long.MAX_VALUE; on = false; leaving = false; ended = false; late = 0; given = false; lock.notifyAll() }

    fun turn(on: Boolean) = synchronized(lock) { if (wanted && !on) offAt = System.nanoTime(); wanted = on; late = 0; lock.notifyAll() }
    private var offAt = 0L
    /** Something is held here, or soon will be. */
    val busy: Boolean get() = synchronized(lock) { on || inAt > outAt }
    val holds: Boolean get() = synchronized(lock) { inAt > outAt }
    val ready: Boolean get() = synchronized(lock) { doneAt > outAt }

    // ---- the player's side
    /** Whether the sound just passes through: nothing is held, nothing is wanted. */
    fun passes(): Boolean = synchronized(lock) { !on && inAt == outAt && !(wanted && fits) }
    /** [n] samples went by without coming in here. */
    fun passed(n: Int) = synchronized(lock) { inAt += n; doneAt = inAt; outAt = inAt }

    fun put(x: ShortArray, n: Int) = synchronized(lock) {
        if (orig.size < rate * channels * 5) { orig = ShortArray(rate * channels * 5); done = ShortArray(orig.size) }
        if (!on && !leaving && wanted && fits && inAt == outAt) { on = true; given = false; keptFrom = inAt; keptTo = Long.MAX_VALUE; doneAt = inAt; generation++ }
        copyIn(orig, inAt, x, n); if (!on) { copyIn(done, inAt, x, n); doneAt = inAt + n }
        inAt += n; putAt = System.nanoTime(); lock.notifyAll()
    }
    private var putAt = 0L; private var given = false
    /** Sound is still coming in, though none goes out yet: it fills up. (Only at the start, and not when nothing comes any more.) */
    fun filling(): Boolean = synchronized(lock) { on && !ended && !given && inAt - outAt < hand() && System.nanoTime() - putAt < 300_000_000L }
    /** So much is kept in hand: with it the worker has most of a piece's own length for the next one. */
    private fun hand() = (FIRST + UNIT) * hop().toLong() * channels
    /** Up to [most] finished samples; 0: none yet, or first more has to come in. (A player that is given everything finished takes nothing in until it is short of sound.) */
    fun take(x: ShortArray, most: Int): Int = synchronized(lock) {
        if (on && !ended && inAt - outAt < hand()) return 0
        val n = minOf(most.toLong(), doneAt - outAt).toInt() / channels * channels; if (n <= 0) return 0
        copyOut(done, outAt, x, n); outAt += n; given = true; if (!on && inAt == outAt) { leaving = false; keptTo = outAt }; n
    }
    /** So much is held that the next piece must be finished first. */
    fun full(): Boolean = synchronized(lock) { on && doneAt <= outAt && inAt > outAt && (ended || inAt - outAt >= hand()) }
    /** Nothing more comes: what is held is finished without waiting for what follows. */
    fun end() = synchronized(lock) { ended = true; lock.notifyAll() }
    /** The player needs sound now: the next piece goes on as it was sent. True: that happened too often. */
    fun rescue(): Boolean = synchronized(lock) {
        if (!on || doneAt > outAt || inAt == outAt) return false
        val to = minOf(inAt, doneAt + UNIT * hop().toLong() * channels); var i = doneAt; while (i < to) { done[(i % done.size).toInt()] = orig[(i % orig.size).toInt()]; i++ }; doneAt = to
        ++late >= 3
    }
    /** The one who does the work is gone: everything held goes on as it was sent. */
    fun giveBack() = synchronized(lock) { wanted = false; if (on) release() }
    private fun release() { while (doneAt < inAt) { done[(doneAt % done.size).toInt()] = orig[(doneAt % orig.size).toInt()]; doneAt++ }; on = false; leaving = true; if (outAt == inAt) { leaving = false; keptTo = outAt } }
    /** The original of the samples [from]..: false when those only passed through. (For the ones who listen along.) */
    fun original(from: Long, x: ShortArray, n: Int): Boolean = synchronized(lock) { if (from < keptFrom || from + n > minOf(keptTo, outAt) || inAt - from > orig.size) false else { copyOut(orig, from, x, n); true } }

    private fun copyIn(ring: ShortArray, at: Long, x: ShortArray, n: Int) { val p = (at % ring.size).toInt(); val a = minOf(n, ring.size - p); System.arraycopy(x, 0, ring, p, a); if (n > a) System.arraycopy(x, a, ring, 0, n - a) }
    private fun copyOut(ring: ShortArray, at: Long, x: ShortArray, n: Int) { val p = (at % ring.size).toInt(); val a = minOf(n, ring.size - p); System.arraycopy(ring, p, x, 0, a); if (n > a) System.arraycopy(ring, 0, x, a, n - a) }

    // ---- the worker's side
    private fun hop() = frame(rate) / 4
    private var mine = -1; private var start = 0L; private var step = 0; private var parts: Parts? = null

    /** One piece of work, or a wait of up to [ms] for one. False: there was nothing to do. */
    fun work(net: VoiceNet, ms: Long = 200): Boolean {
        val from: Long; val need: Int; val have: Int; val gen: Int; val p: Parts; val ch: Int; val last: Boolean
        synchronized(lock) {
            if (!on) { if (ms > 0) lock.wait(ms); if (!on) return false }
            if (mine != generation) { mine = generation; start = doneAt; step = 0; val q = parts; if (q == null || q.rate != rate) parts = Parts(rate) else q.clear() }
            p = parts!!; ch = channels; gen = generation
            // (The first time the piece before the look ahead has to be filled as well.)
            val blocks = if (step == 0) FIRST else UNIT; from = start + p.taken.toLong() * ch; need = blocks * p.hop; val there = ((inAt - from) / ch).toInt()
            if (there < need && !ended) {
                // (Closed while nothing plays: it doesn't wait for sound that may not come.)
                if (!wanted && System.nanoTime() - offAt > 1_500_000_000L) { release(); return true }
                if (ms > 0) lock.wait(ms); return false
            }
            have = there.coerceIn(0, need); last = !wanted; copyOut(orig, from, p.room(need * ch), have * ch)
        }
        p.listen(net, have, need, ch, if (last) 0f else strength); step++
        synchronized(lock) {
            if (gen != generation || !on) return true
            // What the player was given meanwhile, because it couldn't wait, stays as it is.
            val end = minOf(inAt, start + p.made.toLong() * ch); var i = maxOf(doneAt, end - p.finished.toLong() * ch); val first = start + (p.made - p.finished).toLong() * ch
            if (doneAt < end) { if (doneAt <= maxOf(first, start)) late = 0; 
                // (After such a piece it comes in softly.)
                val soft = if (i > first && i > start) 512L * ch else 0L; val i0 = i
                while (i < end) { val v = p.out[(i - first).toInt()]; done[(i % done.size).toInt()] = if (i - i0 >= soft) v else { val w = (i - i0) / soft.toFloat(); (v * w + orig[(i % orig.size).toInt()] * (1 - w)).toInt().toShort() }; i++ }; doneAt = end }
            if (last && p.quiet || ended && doneAt >= inAt) { // back to the sound as it is sent
                release()
            }
        }
        return true
    }

    /** The calculation for one rate: short spectra, the share of the singer in each, and back to sound. */
    private class Parts(val rate: Int) {
        val size = frame(rate); val hop = size / 4; private val fft = Fft(size); private val window = FloatArray(size) { (.5 - .5 * cos(2 * PI * it / size)).toFloat() }
        private val re = FloatArray(size); private val im = FloatArray(size)
        /** The last sound, one frame long; and spectra still to be turned back: left in the real part, right in the other. */
        private val left = FloatArray(size); private val right = FloatArray(size); private val keep = UNIT + AHEAD + 4
        private val specRe = Array(keep) { FloatArray(size) }; private val specIm = Array(keep) { FloatArray(size) }; private var frames = 0; private var turned = 0
        private val loud = java.nio.ByteBuffer.allocateDirect(VoiceNet.FRAMES * WIDE * 4).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer(); private val share = java.nio.ByteBuffer.allocateDirect(VoiceNet.FRAMES * WIDE * 4).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
        private val past = FloatArray(VoiceNet.FRAMES * WIDE); private val power = FloatArray(VoiceNet.FRAMES); private val result = FloatArray(VoiceNet.FRAMES * WIDE); private val tail = FloatArray(AHEAD * WIDE); private var hasTail = false
        private val sum = Array(2) { FloatArray(size + UNIT * hop) }; private var input = ShortArray(0); val out = ShortArray((UNIT + 1) * hop * 2); private val gain = Array(2) { FloatArray(size / 2 + 1) }; private var level = 0f
        /** Frames of sound taken in, made in all, and made this time; [quiet]: this piece ended as it was sent. */
        var taken = 0; private set
        var made = 0; private set
        var finished = 0; private set
        var quiet = false; private set
        /** Where the network's lines of 10.8 Hz lie in this spectrum. */
        private val per = (rate.toDouble() / size) / (44_100.0 / 4096); private val scale = 4096f / size

        fun clear() { left.fill(0f); right.fill(0f); past.fill(0f); power.fill(0f); frames = 0; turned = 0; hasTail = false; for (s in sum) s.fill(0f); taken = 0; made = 0; finished = 0; level = 0f; quiet = false }
        fun room(n: Int): ShortArray { if (input.size < n) input = ShortArray(n); return input }

        /** @param have frames of sound that are there, of [need]; the rest is silence */
        fun listen(net: VoiceNet, have: Int, need: Int, ch: Int, strength: Float) {
            for (b in 0 until need / hop) {
                System.arraycopy(left, hop, left, 0, size - hop); System.arraycopy(right, hop, right, 0, size - hop); var e = 0f
                for (i in 0 until hop) { val k = b * hop + i; val l = if (k < have) input[k * ch] / 32768f else 0f; val r = if (k >= have) 0f else if (ch == 2) input[k * 2 + 1] / 32768f else l; left[size - hop + i] = l; right[size - hop + i] = r; e += l * l + r * r }
                System.arraycopy(power, 1, power, 0, power.size - 1); power[power.size - 1] = e / (2 * hop)
                spectrum()
            }
            // (The network judges best what is about as loud as a finished song: a quiet station is shown to it louder.)
            var n = 0; var all = 0f; for (q in power) if (q > 1e-7f) { all += q; n++ }; val lift = if (n == 0) 1f else (AS_LOUD / sqrt(all / n)).coerceIn(.2f, 30f)
            taken += need; loud.clear(); for (i in past.indices) loud.put(i, past[i] * lift); share.clear(); net.run(loud, share); share.clear(); share.get(result); share.clear()
            // The newest ones are only looked at: what follows them is still missing. Their first judgement fades over into the next.
            val first = VoiceNet.FRAMES - AHEAD - UNIT
            if (hasTail) for (f in 0 until AHEAD) { val w = (f + 1f) / (AHEAD + 1); for (i in 0 until WIDE) result[(first + f) * WIDE + i] = result[(first + f) * WIDE + i] * w + tail[f * WIDE + i] * (1 - w) }
            System.arraycopy(result, (first + UNIT) * WIDE, tail, 0, AHEAD * WIDE); hasTail = true
            finished = 0; val was = level; for (f in 0 until UNIT) { level = was + (strength - was) * (f + 1) / UNIT; back((first + f) * WIDE, ch) }; quiet = level == 0f
        }
        private fun spectrum() {
            for (i in 0 until size) { re[i] = left[i] * window[i]; im[i] = right[i] * window[i] }; fft.transform(re, im)
            val s = frames++ % keep; System.arraycopy(re, 0, specRe[s], 0, size); System.arraycopy(im, 0, specIm[s], 0, size)
            System.arraycopy(past, WIDE, past, 0, past.size - WIDE); val o = past.size - WIDE; val half = size / 2
            for (j in 0 until VoiceNet.BINS) { val g = j / per; val k = g.toInt(); if (k >= half) { past[o + j * 2] = 0f; past[o + j * 2 + 1] = 0f; continue }; val u = (g - k).toFloat(); past[o + j * 2] = (size(k, 1f) * (1 - u) + (if (u > 0) size(k + 1, 1f) * u else 0f)) * scale; past[o + j * 2 + 1] = (size(k, -1f) * (1 - u) + (if (u > 0) size(k + 1, -1f) * u else 0f)) * scale }
        }
        /** How loud line [k] is on the left (1) or the right (-1): both lie in one spectrum. */
        private fun size(k: Int, side: Float): Float { val m = (size - k) % size; return if (side > 0) { val a = (re[k] + re[m]) / 2; val b = (im[k] - im[m]) / 2; sqrt(a * a + b * b) } else { val a = (im[k] + im[m]) / 2; val b = (re[m] - re[k]) / 2; sqrt(a * a + b * b) } }

        private fun back(at: Int, ch: Int) {
            val s = turned++ % keep; val a = specRe[s]; val b = specIm[s]; val half = size / 2
            for (c in 0..1) { var high = 0f; for (j in 800 until VoiceNet.BINS) high += stays(result[at + j * 2 + c]); high /= VoiceNet.BINS - 800; val g = gain[c]
                for (k in 0..half) { val q = k * per; val j = q.toInt(); g[k] = 1 - level * (1 - if (j >= VoiceNet.BINS - 1) high else { val u = (q - j).toFloat(); stays(result[at + j * 2 + c]) * (1 - u) + (if (u > 0) stays(result[at + j * 2 + 2 + c]) * u else 0f) }) } }
            if (ch == 1) for (k in 0..half) { val m = (gain[0][k] + gain[1][k]) / 2; gain[0][k] = m; gain[1][k] = m }
            // Left and right apart, each made quieter where the singer is, and together again.
            for (k in 0..half) { val m = (size - k) % size; val lr = (a[k] + a[m]) / 2 * gain[0][k]; val li = (b[k] - b[m]) / 2 * gain[0][k]; val rr = (b[k] + b[m]) / 2 * gain[1][k]; val ri = (a[m] - a[k]) / 2 * gain[1][k]; re[k] = lr - ri; im[k] = li + rr; re[m] = lr + ri; im[m] = rr - li }
            fft.transform(im, re) // (with the two changed over: back from the spectrum)
            val x = 1f / (size * 1.5f); for (c in 0..1) { val from = if (c == 0) re else im; val to = sum[c]; for (i in 0 until size) to[i] += from[i] * window[i] * x }
            // The oldest quarter is complete now; before the sound began there is nothing to give.
            if (turned > 3) { val o = finished * ch; for (i in 0 until hop) for (c in 0 until ch) { val v = if (ch == 1) (sum[0][i] + sum[1][i]) / 2 else sum[c][i]; out[o + i * ch + c] = Math.round(v * 32768f).coerceIn(-32768, 32767).toShort() }; finished += hop; made += hop }
            for (c in 0..1) { System.arraycopy(sum[c], hop, sum[c], 0, size - hop); sum[c].fill(0f, size - hop, size) }
        }
        private fun stays(voice: Float): Float { val m = (1 - voice).coerceIn(0f, 1f); return m * m }
    }

    companion object {
        /** Frames that come with each run, and those it hears ahead of them. */
        const val UNIT = 32; const val AHEAD = 8; const val FIRST = UNIT + AHEAD; private const val WIDE = VoiceNet.BINS * 2; /** -16 dB */ private const val AS_LOUD = .158f
        /** How many samples a spectrum is made of: about a tenth of a second. */
        fun frame(rate: Int) = when { rate > 64_000 -> 8192; rate >= 30_000 -> 4096; rate >= 15_000 -> 2048; else -> 1024 }
    }
}
