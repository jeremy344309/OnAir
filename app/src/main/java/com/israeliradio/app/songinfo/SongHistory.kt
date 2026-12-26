package com.israeliradio.app.songinfo

import com.israeliradio.app.data.saveText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant

data class HistoryEntry(val stationId: String, val song: SongInfo, val at: Instant)

@kotlinx.serialization.Serializable
private data class StoredEntry(val s: String, val song: SongInfo, val at: Long)

/**
 * Recently played songs per station. With a [file] the list is kept on the phone (the last day),
 * so it survives Android closing the app in the background.
 */
class SongHistory(private val max: Int = 30, private val file: java.io.File? = null) {
    private val lock = Any()
    private val byStation = HashMap<String, MutableList<HistoryEntry>>()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val io = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "history").apply { isDaemon = true } }
    private val saveQueued = java.util.concurrent.atomic.AtomicBoolean(false)

    init {
        if (file != null) io.execute { load() }
    }

    private fun load() {
        val f = file ?: return
        val stored = runCatching { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(StoredEntry.serializer()), f.readText()) }.getOrNull() ?: return
        val since = Instant.now().minusSeconds(24 * 3600)
        synchronized(lock) {
            for (e in stored) {
                val at = Instant.ofEpochMilli(e.at)
                if (at.isBefore(since)) continue
                val list = byStation.getOrPut(e.s) { mutableListOf() }
                if (list.none { it.at == at && it.song.key == e.song.key }) list += HistoryEntry(e.s, e.song, at)
            }
            byStation.values.forEach { l -> l.sortByDescending { it.at }; while (l.size > max) l.removeAt(l.lastIndex) }
        }
        _version.update { it + 1 }
    }

    /** Saves a few seconds after a change (one write for a burst of changes). */
    private fun scheduleSave() {
        val f = file ?: return
        if (!saveQueued.compareAndSet(false, true)) return
        io.schedule({
            saveQueued.set(false)
            val all = synchronized(lock) { byStation.values.flatten().map { StoredEntry(it.stationId, it.song, it.at.toEpochMilli()) } }
            runCatching {
                f.saveText(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(StoredEntry.serializer()), all))
            }
        }, 3, java.util.concurrent.TimeUnit.SECONDS)
    }

    fun add(stationId: String, song: SongInfo, at: Instant = Instant.now()) {
        if (com.israeliradio.app.data.Quiet.on) return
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
        scheduleSave()
    }

    /** Takes out the newest entry of a song that turned out to be read wrong. */
    fun remove(stationId: String, key: String) {
        if (com.israeliradio.app.data.Quiet.on) return
        val gone = synchronized(lock) {
            val list = byStation[stationId] ?: return
            val i = list.indexOfFirst { it.song.key == key }
            if (i >= 0) list.removeAt(i)
            i >= 0
        }
        if (gone) { _version.update { it + 1 }; scheduleSave() }
    }

    /** Replaces a song with a more detailed version of itself. */
    fun update(stationId: String, song: SongInfo) {
        if (com.israeliradio.app.data.Quiet.on) return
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
        if (changed) { _version.update { it + 1 }; scheduleSave() }
    }

    fun list(stationId: String): List<HistoryEntry> = synchronized(lock) { byStation[stationId]?.toList() ?: emptyList() }
}
