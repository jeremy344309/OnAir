package com.israeliradio.app.songid

import android.util.Log
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.Instant
import kotlin.coroutines.coroutineContext

/** Settings → Identify songs. */
enum class SongIdMode {
    /** Never send fingerprints. */
    OFF,
    /** Only when the station doesn't say what's playing (default). */
    AUTO,
    /** Also double-check stations that do say; a fresh recognition wins. */
    ALWAYS,
}

/** The latest recognition for a station. */
data class Identified(val stationId: String, val match: ShazamMatch, val at: Instant)

/**
 * Decides when to fingerprint the audio that is playing and asks Shazam what it is.
 *
 * Pacing (to stay light on Shazam and on the phone):
 *  - waits for 12 s of audio from the current station;
 *  - after a match, checks again once the song should be over (or after ~75 s if its length is unknown);
 *  - after no match (talk, ads), waits longer each time: 20 s, 45 s, 90 s, then every 3 min;
 *  - if Shazam refuses (rate limit), pauses for 20 minutes.
 */
class SongIdentifier(
    private val tap: AudioTap,
    private val client: ShazamClient,
) {
    companion object {
        private const val TAG = "SongId"
        const val CLIP_SECONDS = 12.0
    }

    @Volatile var current: Identified? = null
        private set

    /** The last recognition and the clip it was made from: tells where in the song the sound is now. */
    @Volatile var heard: Pair<ShazamMatch, AudioTap.Mark>? = null
        private set
    /** Length of the identified song, filled in later by the catalog lookups. */
    @Volatile private var durationMs: Long? = null
    @Volatile private var pokeAt = 0L
    @Volatile private var pausedUntil = 0L
    /** The listener asked to check the song now (tap on the song): listen even if not otherwise needed. */
    @Volatile private var forced = false

    /** False while Shazam has asked us to slow down. */
    val available: Boolean get() = System.currentTimeMillis() >= pausedUntil

    /** Listen as soon as a full clip is ready, whatever the station says. */
    fun requestNow() { forced = true; pokeAt = System.currentTimeMillis() }

    /**
     * Seconds into the recording that is being heard now, if the last recognition was of a song
     * [isIt] accepts and the sound hasn't jumped since. Counted in samples played, so pauses and
     * buffering don't throw it off.
     */
    fun positionSec(isIt: (ShazamMatch) -> Boolean): Double? {
        val (m, mark) = heard ?: return null
        val gone = tap.since(mark) ?: return null
        if (gone > 15 * 60 || !isIt(m)) return null
        return m.offsetSec + gone - com.israeliradio.app.ui.VisualizerEngine.DELAY_SECONDS
    }
    @Volatile var lastAttempt: String? = null
        private set
    /** Recent results: time and whether Shazam found a song. */
    private val results = java.util.concurrent.ConcurrentLinkedDeque<Pair<Long, Boolean>>()

    /** Consecutive "no match" results since [since] (a match resets the count). */
    fun missesSince(since: Instant): Int {
        var n = 0
        for ((t, ok) in results.descendingIterator()) {
            if (t < since.toEpochMilli()) break
            if (ok) break else n++
        }
        return n
    }

    private fun record(ok: Boolean) {
        results.addLast(System.currentTimeMillis() to ok)
        while (results.size > 30) results.pollFirst()
    }

    fun reset() {
        forced = false
        current = null
        heard = null
        durationMs = null
        results.clear()
    }

    fun setDuration(title: String, ms: Long?) {
        if (ms != null && current?.match?.title == title) durationMs = ms
    }

    /** Check soon (e.g. the station just announced a new song and we double-check). */
    fun poke() { pokeAt = System.currentTimeMillis() + 14_000L }

    /**
     * Runs while [stationId] is the current station.
     * @param wanted whether identification is needed right now (setting + whether the station names its songs)
     * @param playing whether audio is actually playing
     * @param onChange called when [current] changes
     */
    /**
     * @param allowed false when the listener turned identification off: nothing is sent then,
     *   not even a request made earlier with a tap.
     */
    suspend fun run(stationId: String, wanted: () -> Boolean, playing: () -> Boolean, allowed: () -> Boolean = { true }, onChange: () -> Unit) {
        // (Reset happens when the station changes, so a pause doesn't wipe the identified song.)
        var misses = 0
        var dueAt = System.currentTimeMillis()
        forced = false // a request from before a pause doesn't carry over
        while (coroutineContext.isActive) {
            delay(2_000)
            val now = System.currentTimeMillis()
            if (now < pausedUntil) continue
            if (!allowed()) { forced = false; pokeAt = 0L; continue }
            if (!playing() || !(wanted() || forced)) continue
            val poked = pokeAt in 1..now
            if (now < dueAt && !poked) continue
            if (tap.available() < CLIP_SECONDS) continue
            val (clip, mark) = tap.snapshotMarked(CLIP_SECONDS) ?: continue
            pokeAt = 0L
            val wasForced = forced
            forced = false

            // Turned Off meanwhile (the request can wait up to 15 s for its turn): nothing is sent.
            val result = runCatching { client.recognize(clip, allowed) }
            if (!allowed()) continue // an answer that came back after Off is ignored
            val err = result.exceptionOrNull()
            if (err is RecognitionSkipped) continue
            if (err != null) {
                Log.w(TAG, "recognition failed: $err")
                lastAttempt = "error: $err"
                dueAt = System.currentTimeMillis() + if (err is ShazamThrottled) 0L else 60_000L
                if (err is ShazamThrottled) pausedUntil = System.currentTimeMillis() + 20 * 60_000L
                continue
            }
            val m = result.getOrNull()
            val t = System.currentTimeMillis()
            record(m != null)
            com.israeliradio.app.Diag.log("shazam", if (m != null) "match: ${m.artist} – ${m.title}" else "no match")
            if (m != null) {
                if (m.hasOffset) heard = m to mark
                lastAttempt = "match: ${m.artist} - ${m.title}"
                misses = 0
                val same = current?.match?.let { it.title == m.title && it.artist == m.artist } == true
                if (!same) durationMs = null
                current = Identified(stationId, m, Instant.ofEpochMilli(t))
                // After a tap to re-check, report even the same song so it's shown right away.
                if (!same || wasForced) onChange()
                // Next check: shortly after the song should end, if we know its length.
                dueAt = nextAfterMatch(t, m.offsetSec)
            } else {
                lastAttempt = "no match"
                misses++
                if (current != null && misses >= 2) current = null
                // Let the screen say the song couldn't be recognised (and keep trying).
                onChange()
                // Keep listening at a steady pace: a station without song names relies on this.
                dueAt = t + when (misses) {
                    1 -> 20_000L
                    2 -> 40_000L
                    else -> 60_000L
                }
            }
        }
    }

    private suspend fun nextAfterMatch(matchedAt: Long, offsetSec: Double): Long {
        // The catalog lookup (song length) usually finishes within a few seconds.
        delay(6_000)
        val dur = durationMs
        val wait = if (dur != null && dur > 30_000) {
            // offset = where the 12 s clip started within the song; check once a full clip
            // of whatever comes next is available.
            (dur - (offsetSec * 1000).toLong() + 4_000L).coerceIn(30_000L, 6 * 60_000L)
        } else {
            75_000L
        }
        return matchedAt + wait
    }
}
