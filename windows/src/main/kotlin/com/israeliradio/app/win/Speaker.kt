package com.israeliradio.app.win

import com.israeliradio.app.Diag
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine

/** Where finished sound goes. The tests listen in with one of their own. */
interface Speaker {
    /** Ready for sound of this kind; the same line goes on when nothing changed. */
    fun open(rate: Int, channels: Int)
    /** Hands sound over; waits while there is enough. */
    fun play(x: ByteArray, n: Int)
    /** What was handed over but not heard yet, in milliseconds. */
    val behind: Long
    fun hold(); fun go()
    /** Forgets what isn't heard yet. */
    fun drop()
    /** Lets everything be heard. */
    fun finish()
    fun close()
}

/** The computer's own speaker, through Windows. It follows by itself when headphones are put in. */
class LineSpeaker : Speaker {
    private var line: SourceDataLine? = null; private var rate = 0; private var channels = 0; private var given = 0L; private var trouble = 0L
    override fun open(rate: Int, channels: Int) {
        if (line != null && rate == this.rate && channels == this.channels) return
        close(); this.rate = rate; this.channels = channels; given = 0
        val f = AudioFormat(rate.toFloat(), 16, channels, true, false)
        try { val l = AudioSystem.getLine(DataLine.Info(SourceDataLine::class.java, f)) as SourceDataLine; l.open(f, rate * channels * 2 * BUFFER_MS / 1000); l.start(); line = l }
        catch (e: Exception) { val now = System.currentTimeMillis(); if (now - trouble > 60_000) { trouble = now; Diag.log("sound", "no speaker: ${e.message}") }; line = null }
    }
    override fun play(x: ByteArray, n: Int) {
        val l = line
        if (l == null) { Thread.sleep((n * 1000L / (rate * channels * 2).coerceAtLeast(1))); given += n; if (System.currentTimeMillis() - looked > 3_000) { looked = System.currentTimeMillis(); val r = rate; val c = channels; rate = 0; open(r, c) }; return }
        var at = 0; while (at < n) { val k = l.write(x, at, n - at); if (k <= 0) { if (!l.isOpen) { line = null; return }; break }; at += k }
        given += n
    }
    private var looked = 0L
    override val behind: Long get() = line?.let { ((it.bufferSize - it.available()).toLong() * 1000 / (rate * channels * 2).coerceAtLeast(1)) } ?: 0
    override fun hold() { line?.stop() }
    override fun go() { line?.start() }
    override fun drop() { line?.flush() }
    override fun finish() { line?.drain() }
    override fun close() { line?.let { runCatching { it.stop(); it.flush(); it.close() } }; line = null; rate = 0 }
    private companion object { const val BUFFER_MS = 160 }
}
