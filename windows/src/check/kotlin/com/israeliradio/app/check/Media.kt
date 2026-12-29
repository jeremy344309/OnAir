package com.israeliradio.app.check

import org.bytedeco.javacpp.Loader
import java.io.File

/** Sound made here: chords and a beat, nobody's music. */
object Media {
    private fun ffmpeg(vararg a: String) { val p = ProcessBuilder(listOf(Loader.load(org.bytedeco.ffmpeg.ffmpeg::class.java), "-nostdin", "-hide_banner", "-loglevel", "error", "-y") + a).inheritIO().start(); check(p.waitFor() == 0) { "ffmpeg: ${a.joinToString(" ")}" } }
    // Four chords with overtones, a bass and a brush: a plain tone isn't music to the model, and rightly so.
    private val SONG = run {
        val bars = listOf(listOf(261.6, 329.6, 392.0), listOf(220.0, 261.6, 329.6), listOf(174.6, 220.0, 261.6), listOf(196.0, 247.0, 293.6))
        val voices = (0..2).joinToString("+") { v -> val f = bars.indices.joinToString("+", "(", ")") { b -> "${bars[b][v]}*between(mod(t,8),${b * 2},${b * 2}+1.99999)" }; (1..4).joinToString("+") { h -> "${0.05 / h}*sin(2*PI*mod(t,2)*$h*$f)" } }
        "($voices)*exp(-3*mod(t,0.5))+0.3*sin(2*PI*55*t)*exp(-9*mod(t,0.5))+0.08*(random(0)*2-1)*exp(-40*mod(t+0.25,0.5))"
    }
    fun radio(): ByteArray { val f = File.createTempFile("radio", ".mp3"); ffmpeg("-f", "lavfi", "-i", "aevalsrc='$SONG|$SONG':s=44100:d=60", "-c:a", "libmp3lame", "-b:a", "128k", f.path); return f.readBytes() }
    fun song(f: File, title: String, artist: String) { ffmpeg("-f", "lavfi", "-i", "aevalsrc='$SONG':s=44100:d=20", "-metadata", "title=$title", "-metadata", "artist=$artist", "-metadata", "album=Made for a test", "-metadata", "date=2020", "-c:a", if (f.extension == "flac") "flac" else "libmp3lame", f.path) }
}
