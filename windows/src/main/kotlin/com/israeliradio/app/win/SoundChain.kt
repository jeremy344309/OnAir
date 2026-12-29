package com.israeliradio.app.win

import com.israeliradio.app.playback.EqualizerEngine
import com.israeliradio.app.playback.Karaoke
import com.israeliradio.app.playback.Leveler
import com.israeliradio.app.songid.AudioTap

/**
 * What happens to the sound between a station and the speaker, in the same order and with the same parts as on
 * the phone: the singer out (karaoke), whoever listens along, the equalizer, the even loudness, and the volume.
 */
class SoundChain(private val tap: AudioTap, private val karaoke: Karaoke, private val eq: EqualizerEngine, private val leveler: Leveler, private val speaker: Speaker) {
    private val core get() = karaoke.core
    private var rate = 0; private var ch = 0; private var tapAt = 0L; private var levelAt = 0L
    private var heard = ShortArray(0); private var level = ShortArray(0); private var bytes = ByteArray(0); private val piece = ShortArray(2048)
    /** 0..1: the user's volume and the soft beginnings and ends. Changes are spread over a few milliseconds: no clicks. */
    @Volatile var volume = 1f; private var now = 0f; private var since = 0L

    /** Other sound begins: another station, or another place in a file. [soft]: from silence. */
    fun begin(rate: Int, ch: Int, soft: Boolean = true) {
        this.rate = rate; this.ch = ch; tapAt = 0; levelAt = 0; core.configure(rate, ch); tap.configure(rate); eq.configure(rate, ch); leveler.configure(rate); speaker.open(rate, ch); if (soft) now = 0f
    }
    fun put(x: ShortArray, n: Int = x.size) {
        if (core.passes()) { core.passed(n); out(x, n); return }
        core.put(x, n); give()
    }
    /** What karaoke has finished. Waits a moment for the next piece, and lets it go on as sent when that takes too long. */
    private fun give() {
        while (true) {
            var k = core.take(piece, piece.size - piece.size % ch); while (k > 0) { out(piece, k); k = core.take(piece, piece.size - piece.size % ch) }
            if (!core.full()) { since = 0; return }
            if (since == 0L) since = System.nanoTime(); if (System.nanoTime() - since > 150_000_000L) { since = 0; if (core.rescue()) karaoke.tooSlow() } else Thread.sleep(4)
        }
    }
    /** Nothing more comes: what is held is played. */
    fun end() { core.end(); val t = System.nanoTime(); while (core.holds && System.nanoTime() - t < 3_000_000_000L) { give(); if (core.holds) Thread.sleep(5) } }

    private fun out(x: ShortArray, n: Int) {
        if (heard.size < n) { heard = ShortArray(n); level = ShortArray(n); bytes = ByteArray(n * 2) }
        if (core.original(tapAt, heard, n)) tap.write(heard, n, ch) else tap.write(x, n, ch); tapAt += n
        eq.process(x, n)
        val changed = core.original(levelAt, level, n); levelAt += n; leveler.process(x, ch, n, if (changed) level else x)
        val want = volume.coerceIn(0f, 1f); val step = 1f / (rate * .012f)
        var i = 0; while (i < n) { if (now != want) now = if (now < want) minOf(want, now + step) else maxOf(want, now - step); for (c in 0 until ch) { val v = if (now == 1f) x[i + c].toInt() else (x[i + c] * now).toInt(); bytes[(i + c) * 2] = v.toByte(); bytes[(i + c) * 2 + 1] = (v shr 8).toByte() }; i += ch }
        speaker.play(bytes, n * 2)
    }
}
