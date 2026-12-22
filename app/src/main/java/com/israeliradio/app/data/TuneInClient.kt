package com.israeliradio.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Second station directory: TuneIn's public listing service (opml.radiotime.com, the same one
 * used by open-source players such as Mopidy and streamtuner2). It lists many big commercial
 * US stations (e.g. Magic 98.3) that the community directory lacks.
 *
 * This service is not officially documented; if it stops working, search simply falls back
 * to the community directory.
 *
 * Stations found here get stream links of the form `tunein:<id>#<n>`; [streams] turns them into
 * real stream links (the n-th best one) right before playback, because TuneIn's links expire.
 */
class TuneInClient(baseClient: OkHttpClient, private val userAgent: String) {
    private val http = baseClient.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private data class Tuned(val at: Long, val urls: List<String>)
    private val tuned = ConcurrentHashMap<String, Tuned>()

    private suspend fun get(path: String, params: Map<String, String>): JsonObject = withContext(Dispatchers.IO) {
        val url = "https://opml.radiotime.com/$path".toHttpUrl().newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
            addQueryParameter("render", "json")
        }.build()
        http.newCall(Request.Builder().url(url).header("User-Agent", userAgent).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            json.parseToJsonElement(r.body?.string() ?: throw IOException("empty")) as? JsonObject ?: throw IOException("bad json")
        }
    }

    /** Live stations matching [query]. */
    suspend fun search(query: String, limit: Int = 30): List<Station> {
        val body = get("Search.ashx", mapOf("query" to query, "types" to "station"))["body"] as? JsonArray ?: return emptyList()
        return parseSearch(body).take(limit)
    }

    /** Every station TuneIn lists for a country, with its genre (empty for countries it only lists by city). */
    suspend fun country(code: String): List<TuneInEntry> {
        val region = CountryPages.TUNEIN_REGIONS[code.uppercase()] ?: return emptyList()
        return parseCountry(get("Browse.ashx", mapOf("id" to region))["body"] as? JsonArray ?: return emptyList())
    }

    /** Real stream links for a TuneIn station, best first (cached for 10 minutes). */
    suspend fun streams(stationId: String): List<String> {
        tuned[stationId]?.takeIf { System.currentTimeMillis() - it.at < 10 * 60_000L }?.let { return it.urls }
        val body = get("Tune.ashx", mapOf("id" to stationId, "formats" to "mp3,aac,ogg,hls"))["body"] as? JsonArray
            ?: return emptyList()
        val urls = parseTune(body)
        if (urls.isNotEmpty()) tuned[stationId] = Tuned(System.currentTimeMillis(), urls)
        return urls
    }

    fun forget(stationId: String) { tuned.remove(stationId) }

    /** Rebuilds a station from its id (e.g. when the car asks for a station the app no longer has in memory). */
    suspend fun describe(stationId: String): Station? {
        val o = (get("Describe.ashx", mapOf("id" to stationId))["body"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val name = o.s("name") ?: return null
        return station(stationId, name, o.s("genre_name"))
    }

    companion object {
        const val PREFIX = "ti:"
        const val SCHEME = "tunein:"

        fun isTuneIn(url: String) = url.startsWith(SCHEME)

        /** `tunein:s31005#1` -> ("s31005", 1) */
        fun parseLink(url: String): Pair<String, Int> {
            val rest = url.removePrefix(SCHEME)
            return rest.substringBefore('#') to (rest.substringAfter('#', "0").toIntOrNull() ?: 0)
        }

        private fun JsonObject.s(k: String): String? =
            (this[k] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

        fun station(id: String, name: String, genre: String?, bitrate: Int = 0, codec: String? = null): Station = Station(
            id = PREFIX + id,
            name = name,
            // Three tries: TuneIn usually offers 2-4 links per station; failover walks through them.
            streams = (0 until 3).map { "$SCHEME$id#$it" },
            // This logo address works over https (the one in search results often doesn't).
            logo = "https://cdn-radiotime-logos.tunein.com/${id}q.png",
            tags = listOfNotNull(genre?.lowercase()),
            homepage = "https://tunein.com/radio/$id/",
            countryCode = null,
            bitrate = bitrate,
            codec = codec,
        )

        fun parseSearch(body: JsonArray): List<Station> = body.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            if (o.s("type") != "audio" || o.s("item") != "station") return@mapNotNull null
            val id = o.s("guide_id")?.takeIf { it.startsWith("s") } ?: return@mapNotNull null
            val url = o.s("URL") ?: return@mapNotNull null
            if ("nostream" in url || "notcompatible" in url || o.s("key") == "unavailable") return@mapNotNull null
            val name = o.s("text")?.replace(Regex("\\s+"), " ") ?: return@mapNotNull null
            if (name.endsWith("Not Supported")) return@mapNotNull null
            val formats = o.s("formats")?.lowercase().orEmpty()
            val codec = when {
                "aac" in formats -> "AAC"
                "mp3" in formats -> "MP3"
                "ogg" in formats -> "OGG"
                else -> null
            }
            station(id, name, null, o.s("bitrate")?.toIntOrNull() ?: 0, codec)
        }

        private val GENRE = Regex("\\s*\\|?\\s*\\(([^()]*)\\)\\s*$")

        /** Stations of a country list, at any depth: "Akaboozi FM 87.9 (News)" → name and genre. */
        fun parseCountry(body: JsonArray): List<TuneInEntry> = body.flatMap { e ->
            val o = e as? JsonObject ?: return@flatMap emptyList()
            (o["children"] as? JsonArray)?.let { return@flatMap parseCountry(it) }
            if (o.s("item") != "station") return@flatMap emptyList()
            val id = o.s("guide_id")?.takeIf { it.startsWith("s") } ?: return@flatMap emptyList()
            if (o.s("key") == "unavailable") return@flatMap emptyList()
            val text = o.s("text")?.replace(Regex("\\s+"), " ") ?: return@flatMap emptyList()
            val genre = GENRE.find(text)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
            val name = text.replace(GENRE, "").trim(' ', '|')
            if (name.isEmpty()) emptyList()
            else listOf(TuneInEntry(id, name, genre, o.s("reliability")?.toIntOrNull() ?: 0, o.s("bitrate")?.toIntOrNull() ?: 0, o.s("formats")?.substringBefore(',')?.uppercase()))
        }

        fun parseTune(body: JsonArray): List<String> = body.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val url = o.s("url")?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            if ("nostream" in url || "notcompatible" in url) return@mapNotNull null
            val rel = o.s("reliability")?.toIntOrNull() ?: 0
            val bitrate = o.s("bitrate")?.toIntOrNull() ?: 0
            Triple(url, rel, bitrate)
        }
            // Most reliable first, then higher quality.
            .sortedWith(compareByDescending<Triple<String, Int, Int>> { it.second }.thenByDescending { it.third })
            .map { it.first }
            .distinct()
    }
}
