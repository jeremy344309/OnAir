package com.israeliradio.app.analysis

import android.content.Context
import com.israeliradio.app.win.AvInput

/** Reads one of your music files as 16 kHz mono sound, faster than playing it (for the music analysis; nothing is heard). Use from one thread and [close] it. */
class FileDecoder(context: Context, uri: String) : java.io.Closeable {
    private val a = AvInput(AvInput.linkOf(uri), mapOf("protocol_whitelist" to "file,crypto,data")).also { try { it.open().sound(16_000, 1) } catch (e: Exception) { it.close(); throw e } }
    val durationSec: Double = a.seconds
    private var buf = FloatArray(32_000); private var n = 0; private var end = false
    fun seek(sec: Double) { a.seek((sec * 1000).toLong()); n = 0; end = false }
    /** The next [seconds] of sound at 16 kHz (shorter at the end of the file); null when nothing is left. */
    fun next(seconds: Double): FloatArray? {
        val want = (seconds * 16_000).toInt()
        while (n < want && !end) { val x = a.next(); if (x == null) end = true else { if (n + x.size > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, n + x.size)); for (s in x) buf[n++] = s / 32768f } }
        val k = minOf(n, want); if (k < 8_000) return null; val out = buf.copyOf(k); System.arraycopy(buf, k, buf, 0, n - k); n -= k; return out
    }
    override fun close() = a.close()
}
