package com.israeliradio.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The hand-picked stations behind the collections and the time-of-day row (assets/picks.json, made
 * by tools/picks.py, which plays every stream and opens every logo before a release). They are part
 * of the app, so these lists open at once and contain what their title says; the station
 * directory's own rankings can't promise either.
 */
@Serializable
data class PicksFile(val version: Int = 1, val lists: Map<String, List<String>> = emptyMap(), val stations: List<Station> = emptyList())

class Picks(private val file: PicksFile, private val catalog: StationCatalog) {
    private val byId = file.stations.associateBy { it.id }
    /** Newer details (links, plays) for the same stations, once the directory has answered. */
    @Volatile private var fresh: Map<String, Station> = emptyMap()

    val stations: List<Station> get() = file.stations.map { fresh[it.id] ?: it }

    fun list(id: String): List<Station> = file.lists[id].orEmpty().mapNotNull { catalog.byId(it) ?: fresh[it] ?: byId[it] }

    /** Links and logos stay the checked ones as long as the directory still lists them as working. */
    fun update(online: List<Station>) {
        fresh = online.mapNotNull { o ->
            val mine = byId[o.id] ?: return@mapNotNull null
            o.id to mine.copy(streams = (mine.streams.filter { it in o.streams } + o.streams + mine.streams).distinct().take(4), votes = o.votes, clicks = o.clicks, hls = o.hls)
        }.toMap()
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String, catalog: StationCatalog) = Picks(json.decodeFromString(PicksFile.serializer(), text), catalog)
    }
}
