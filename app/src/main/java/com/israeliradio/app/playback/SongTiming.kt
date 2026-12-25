package com.israeliradio.app.playback

import com.israeliradio.app.songinfo.RawSong
import java.time.Duration
import java.time.Instant

/** A length to assume for a song whose own length isn't known. */
private const val USUAL_MS = 6 * 60_000L

/**
 * May a song Shazam heard at [at] (its clip starting [offsetSec] into the song) still be what's
 * playing? Not when the station has begun a song of its own since ([lastSongAt]), and not once the
 * song must be over.
 */
fun shazamStillOn(at: Instant, offsetSec: Double, lastSongAt: Instant, now: Instant, durationMs: Long?): Boolean {
    if (!at.isAfter(lastSongAt)) return false
    val left = if (durationMs != null && durationMs > 30_000) durationMs - (offsetSec.coerceAtLeast(0.0) * 1000).toLong() else USUAL_MS
    return Duration.between(at, now).toMillis() <= left.coerceAtLeast(30_000L) + 45_000L
}

/**
 * Keeps the station's song through a short hole in its feed (one or two empty answers), so the
 * song doesn't go off and on again. A song that is over, or that the feed has moved on from, ends at once.
 */
class SongGap(private val holdMs: Long = 45_000L) {
    private var since: Instant? = null
    val bridging: Boolean get() = since != null

    fun reset() { since = null }

    fun next(raw: RawSong?, current: RawSong?, currentSince: Instant, durationMs: Long?, over: Boolean, now: Instant): RawSong? {
        if (raw != null) { since = null; return raw }
        if (current == null || over) { since = null; return null }
        if (durationMs != null && durationMs > 30_000 && Duration.between(currentSince, now).toMillis() > durationMs) { since = null; return null }
        val from = since ?: now.also { since = it }
        if (Duration.between(from, now).toMillis() < holdMs) return current
        since = null
        return null
    }
}

/**
 * A feed's newest song often has no end time: it stays "the newest" until the next one is posted.
 * Its time is up after its length (or a usual one) and a little more. From then on that item stays
 * over, however often the feed repeats it, until the feed names another one. (Without remembering
 * it, the song's length is forgotten with the song, and the same item counts as playing again.)
 */
class OpenEnded(private val graceMs: Long = 45_000L) {
    private var ended: String? = null
    fun reset() { ended = null }
    /** This item is known to be over. */
    fun end(start: Instant, key: String) { ended = "$start|$key" }

    fun over(start: Instant, key: String, durationMs: Long?, now: Instant): Boolean {
        if (ended == "$start|$key") return true
        if (!now.isAfter(start.plusMillis((durationMs ?: USUAL_MS) + graceMs))) return false
        end(start, key)
        return true
    }
}

/** Stations that send "Title - Artist", remembered on the phone. */
class SwappedStations(private val prefs: android.content.SharedPreferences?) {
    private val ids: MutableSet<String> = java.util.Collections.synchronizedSet(LinkedHashSet(prefs?.getStringSet(KEY, null).orEmpty()))
    operator fun contains(id: String) = id in ids

    /** Changes what is remembered for [id]; true when its titles are now turned around. */
    fun toggle(id: String): Boolean {
        val on = if (id in ids) { ids.remove(id); false } else { ids.add(id); true }
        prefs?.edit()?.putStringSet(KEY, ids.toSet())?.apply()
        return on
    }
    private companion object { const val KEY = "swapped_titles" }
}
