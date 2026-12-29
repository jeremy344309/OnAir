package com.israeliradio.app.check

import org.bytedeco.javacpp.Loader
import java.io.File

/** Sound made here: chords and a beat, nobody's music. */
object Media {
    private fun ffmpeg(vararg a: String) { val p = ProcessBuilder(listOf(Loader.load(org.bytedeco.ffmpeg.ffmpeg::class.java), "-nostdin", "-hide_banner", "-loglevel", "error", "-y") + a).inheritIO().start(); check(p.waitFor() == 0) { "ffmpeg: ${a.joinToString(" ")}" } }
    private const val SONG = "0.16*sin(2*PI*t*(220+36*gte(mod(t,8),4)))*(0.6+0.4*sin(2*PI*2*t))+0.12*sin(2*PI*t*(277+53*gte(mod(t,8),4)))+0.1*sin(2*PI*t*330)+0.25*sin(2*PI*55*t)*exp(-6*mod(t,0.5))"
    fun radio(): ByteArray { val f = File.createTempFile("radio", ".mp3"); ffmpeg("-f", "lavfi", "-i", "aevalsrc='$SONG|$SONG':s=44100:d=60", "-c:a", "libmp3lame", "-b:a", "128k", f.path); return f.readBytes() }
    fun song(f: File, title: String, artist: String) { ffmpeg("-f", "lavfi", "-i", "aevalsrc='$SONG':s=44100:d=20", "-metadata", "title=$title", "-metadata", "artist=$artist", "-metadata", "album=Made for a test", "-metadata", "date=2020", "-c:a", if (f.extension == "flac") "flac" else "libmp3lame", f.path) }
}
