package com.israeliradio.app.playback

import com.israeliradio.app.analysis.MusicGlossary
import com.israeliradio.app.analysis.MusicState
import com.israeliradio.app.analysis.MusicText
import com.israeliradio.app.data.ListeningLog
import com.israeliradio.app.data.LocalFiles
import com.israeliradio.app.data.Heard
import com.israeliradio.app.songinfo.SongInfo

/** Counts how long each song is really heard, and hands over the ones worth keeping. Called every few seconds from one thread. */
class ListeningMeter(private val save: (Heard) -> Unit) {
    private var song: SongInfo? = null
    private var station: String? = null
    private var seconds = 0f
    private var quiet = false
    private var since = 0L
    private var style: String? = null
    private var mood: String? = null

    fun tick(np: NowPlaying?, playing: Boolean, music: MusicState?, elapsedSec: Float, now: Long = System.currentTimeMillis()) {
        // A test of the device: what came before it is written down now, and what it plays never.
        if (com.israeliradio.app.data.Quiet.on) { if (!quiet) { quiet = true; finish() } else { song = null; seconds = 0f }; return }
        quiet = false
        val s = np?.song
        if (s?.key != song?.key || np?.stationId != station) {
            finish()
            song = s; station = np?.stationId; seconds = 0f; since = now; style = null; mood = null
        }
        if (s == null) return
        song = s // details arrive while the song plays
        if (playing) seconds += elapsedSec.coerceIn(0f, 5f)
        music?.takeIf { it.songKey == s.key }?.summary?.takeIf { it.ready }?.let { m ->
            style = m.styles.firstOrNull { !it.label.startsWith("Non-Music") }?.let { MusicText.genreOf(it.label) } ?: style
            mood = MusicGlossary.moodKey(m) ?: mood
        }
    }

    /** The song ended, or the player closes. */
    fun finish() {
        val s = song ?: return
        if (seconds >= ListeningLog.MIN_SECONDS) save(ListeningLog.of(s, seconds.toInt(), station?.takeIf { !it.startsWith(LocalFiles.PREFIX) }, style, mood, since))
        song = null; station = null; seconds = 0f
    }
}
