package com.israeliradio.app.win

import kotlin.math.abs

/** Speech faster or slower without another pitch: pieces are laid over each other where they fit best. */
class Tempo(private val rate: Int, private val ch: Int, private val speed: Float) {
    private val win = rate / 50 * ch * 2; private val hop = win / 2; private val seek = rate / 100 * ch
    private var buf = ShortArray(win * 8); private var n = 0; private var pos = 0.0; private var tail: ShortArray? = null
    fun put(x: ShortArray, len: Int): ShortArray {
        if (abs(speed - 1f) < .01f) return if (len == x.size) x else x.copyOf(len)
        if (n + len > buf.size) buf = buf.copyOf((n + len) * 2); System.arraycopy(x, 0, buf, n, len); n += len
        var out = ShortArray((len / speed).toInt() + win * 2); var o = 0
        while (true) {
            var at = (pos / ch).toInt() * ch; if (at + win + seek * 2 > n) break
            val t = tail
            if (t != null) { var best = 0; var score = -Double.MAX_VALUE; var s = 0; while (s <= seek * 2) { var sum = 0.0; var e = 1.0; var i = 0; while (i < hop) { val a = buf[at + s + i].toDouble(); sum += a * t[i]; e += a * a; i += ch * 4 }; val v = sum / Math.sqrt(e); if (v > score) { score = v; best = s }; s += ch }; at += best }
            if (o + hop > out.size) out = out.copyOf(out.size * 2)
            for (i in 0 until hop) { val f = i.toFloat() / hop; out[o + i] = (if (t == null) buf[at + i].toFloat() else t[i] * (1 - f) + buf[at + i] * f).toInt().toShort() }
            o += hop; tail = buf.copyOfRange(at + hop, at + hop + hop); pos += hop * speed.toDouble()
        }
        val used = (pos / ch).toInt() * ch - win; if (used > 0) { val k = minOf(used, n); System.arraycopy(buf, k, buf, 0, n - k); n -= k; pos -= k }
        return out.copyOf(o)
    }
}
