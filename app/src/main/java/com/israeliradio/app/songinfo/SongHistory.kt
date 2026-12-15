package com.israeliradio.app.songinfo

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant

data class HistoryEntry(val stationId: String, val song: SongInfo, val at: Instant)

/** Recently played songs per station (kept while the app is running). */
class SongHistory(private val max: Int = 30) {
    private val lock = Any()
    private val byStation = HashMap<String, MutableList<HistoryEntry>>()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun add(stationId: String, song: SongInfo, at: Instant = Instant.now()) {
        synchronized(lock) {
            val list = byStation.getOrPut(stationId) { mutableListOf() }
            // Skip if this song was already recorded within the last 20 minutes (same airing),
            // including the same song under its other-language name (station vs. Shazam).
            val dup = list.any { kotlin.math.abs(it.at.epochSecond - at.epochSecond) < 20 * 60 && sameSong(it.song, song) }
            if (dup) return
            list += HistoryEntry(stationId, song, at)
            list.sortByDescending { it.at }
            while (list.size > max) list.removeAt(list.lastIndex)
        }
        _version.update { it + 1 }
    }

    /** Replaces a song with a more detailed version of itself. */
    fun update(stationId: String, song: SongInfo) {
        var changed = false
        synchronized(lock) {
            val list = byStation[stationId] ?: return
            list.replaceAll { e -> if (e.song.key == song.key && e.song != song) { changed = true; e.copy(song = song) } else e }
            // Details that arrived later (e.g. the Hebrew name) can reveal that two entries are
            // the same airing; keep the earlier one (usually the station's own version).
            if (changed) {
                val keep = mutableListOf<HistoryEntry>()
                for (e in list.sortedBy { it.at }) {
                    val twin = keep.any { k -> kotlin.math.abs(k.at.epochSecond - e.at.epochSecond) < 20 * 60 && sameSong(k.song, e.song) }
                    if (!twin) keep += e
                }
                if (keep.size != list.size) {
                    list.clear(); list.addAll(keep.sortedByDescending { it.at })
                }
            }
        }
        if (changed) _version.update { it + 1 }
    }

    fun list(stationId: String): List<HistoryEntry> = synchronized(lock) { byStation[stationId]?.toList() ?: emptyList() }
}
