package com.israeliradio.app.data

import android.content.Context
import kotlinx.serialization.json.Json

/** The curated built-in station list shipped in assets/stations.json. */
class StationCatalog(private val file: StationCatalogFile) {
    val stations: List<Station> = file.stations
    private val byId = stations.associateBy { it.id }

    fun byId(id: String): Station? = byId[id]

    fun defaultFavorites(): List<Station> = file.defaultFavorites.mapNotNull { byId[it] }

    fun withSchedule(): List<Station> = stations.filter { it.schedule != null || it.live != null }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): StationCatalog =
            StationCatalog(json.decodeFromString(StationCatalogFile.serializer(), text))

        fun load(context: Context): StationCatalog =
            parse(context.assets.open("stations.json").bufferedReader().use { it.readText() })
    }
}
