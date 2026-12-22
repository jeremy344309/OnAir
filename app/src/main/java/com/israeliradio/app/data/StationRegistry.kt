package com.israeliradio.app.data

import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory lookup of every station the app has seen (built-ins, favorites,
 * recents, search and browse results), so the player service can turn a
 * media id coming from the phone UI, the widget or Android Auto back into a
 * playable station.
 */
class StationRegistry(builtIns: List<Station>) {
    private val map = ConcurrentHashMap<String, Station>()

    init {
        builtIns.forEach { map[it.id] = it }
    }

    operator fun get(id: String): Station? = map[id]

    fun remember(station: Station) {
        val existing = map[station.id]
        // Never let a directory copy overwrite a curated built-in entry.
        if (existing?.builtIn == true && !station.builtIn) return
        // Lists saved on the phone skip the directory's answer, so the player is told here which links are HLS.
        if (station.hls) station.streams.firstOrNull()?.let { com.israeliradio.app.playback.StreamResolver.markHls(it) }
        map[station.id] = station
    }

    fun rememberAll(stations: Collection<Station>) = stations.forEach { remember(it) }

    fun all(): Collection<Station> = map.values
}
