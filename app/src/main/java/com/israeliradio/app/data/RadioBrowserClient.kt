package com.israeliradio.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** WordPress placeholder icons (not a station logo). Compiled once: used for thousands of stations. */
private val WP_ICON = Regex("(?i)s\\.w\\.org|wordpress\\.(org|com)/|wp-includes/images")

data class Country(val code: String, val name: String, val stationCount: Int)
data class Tag(val name: String, val stationCount: Int)
data class Language(val name: String, val iso: String?, val stationCount: Int)

/**
 * Client for the free, community-run radio-browser.info directory
 * (about 50,000 stations). Tries several mirror servers in turn.
 */
class RadioBrowserClient(baseClient: OkHttpClient, private val userAgent: String) {
    private val http = baseClient.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private val hosts = listOf(
        "de1.api.radio-browser.info",
        "fi1.api.radio-browser.info",
        // The project's own "whichever is up" name, for when these two are replaced one day.
        "all.api.radio-browser.info",
    )
    @Volatile private var preferred = 0

    private suspend fun getArray(path: String, params: Map<String, String?> = emptyMap()): JsonArray =
        withContext(Dispatchers.IO) {
            var last: Exception? = null
            for (k in hosts.indices) {
                val idx = (preferred + k) % hosts.size
                val url: HttpUrl = "https://${hosts[idx]}/$path".toHttpUrl().newBuilder().apply {
                    params.forEach { (key, v) -> if (v != null) addQueryParameter(key, v) }
                }.build()
                try {
                    val req = Request.Builder().url(url).header("User-Agent", userAgent).build()
                    http.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                        val body = resp.body?.string() ?: throw IOException("empty body")
                        preferred = idx
                        return@withContext json.parseToJsonElement(body).jsonArray
                    }
                } catch (e: Exception) {
                    last = e
                }
            }
            throw last ?: IOException("radio-browser unavailable")
        }

    suspend fun search(
        name: String? = null,
        countryCode: String? = null,
        tag: String? = null,
        limit: Int = 60,
    ): List<Station> = getArray(
        "json/stations/search",
        mapOf(
            "name" to name?.takeIf { it.isNotBlank() },
            "countrycode" to countryCode,
            "tag" to tag,
            "tagExact" to if (tag != null) "true" else null,
            "hidebroken" to "true",
            "order" to "clickcount",
            "reverse" to "true",
            "limit" to limit.toString(),
        ),
    ).mapNotNull { toStation(it) }.dedupe()

    suspend fun byCountry(countryCode: String, limit: Int = 100): List<Station> =
        getArray(
            "json/stations/bycountrycodeexact/${countryCode.uppercase()}",
            mapOf("hidebroken" to "true", "order" to "clickcount", "reverse" to "true", "limit" to limit.toString()),
        ).mapNotNull { toStation(it) }.dedupe()

    /** Any station search, e.g. order=votes, language=hebrew, tag=jazz. */
    suspend fun stations(params: Map<String, String?>, limit: Int = 60): List<Station> =
        getArray("json/stations/search", params + mapOf("hidebroken" to "true", "limit" to limit.toString()))
            .mapNotNull { toStation(it) }.dedupe()

    /** Most played stations over the last day. */
    suspend fun topClick(limit: Int = 100): List<Station> =
        getArray("json/stations/topclick/$limit", mapOf("hidebroken" to "true")).mapNotNull { toStation(it) }.dedupe()

    suspend fun languages(limit: Int = 80): List<Language> =
        getArray("json/languages", mapOf("order" to "stationcount", "reverse" to "true", "hidebroken" to "true", "limit" to limit.toString()))
            .mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val n = o.str("name")?.takeIf { it.length in 2..30 } ?: return@mapNotNull null
                Language(n, o.str("iso_639"), o.int("stationcount"))
            }

    suspend fun byLanguage(language: String, limit: Int = 120): List<Station> =
        getArray(
            "json/stations/bylanguageexact/${language.lowercase()}",
            mapOf("hidebroken" to "true", "order" to "clickcount", "reverse" to "true", "limit" to limit.toString()),
        ).mapNotNull { toStation(it) }.dedupe()

    suspend fun byUuid(uuid: String): Station? =
        getArray("json/stations/byuuid/$uuid").firstNotNullOfOrNull { toStation(it) }

    /** Several stations at once; ones whose last check failed are left out. */
    suspend fun byUuids(uuids: List<String>): List<Station> = uuids.chunked(60).flatMap { part ->
        getArray("json/stations/byuuid", mapOf("uuids" to part.joinToString(",")))
            .filter { ((it as? JsonObject)?.int("lastcheckok") ?: 0) == 1 }.mapNotNull { toStation(it) }
    }

    suspend fun countries(): List<Country> =
        getArray("json/countries", mapOf("order" to "stationcount", "reverse" to "true", "hidebroken" to "true"))
            .mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val code = o.str("iso_3166_1") ?: return@mapNotNull null
                if (code.length != 2) return@mapNotNull null
                Country(code.uppercase(), o.str("name") ?: code, o.int("stationcount"))
            }
            .filter { it.stationCount >= 5 }

    suspend fun tags(limit: Int = 150): List<Tag> =
        getArray(
            "json/tags",
            mapOf("order" to "stationcount", "reverse" to "true", "hidebroken" to "true", "limit" to limit.toString()),
        ).mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val n = o.str("name")?.trim()?.takeIf { it.length in 2..30 } ?: return@mapNotNull null
            Tag(n, o.int("stationcount"))
        }

    /** Tells the directory a station was played (it counts plays). One request; the answer is an object, not a list. */
    suspend fun reportClick(stationId: String) {
        if (!stationId.startsWith(PREFIX)) return
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "https://${hosts[preferred % hosts.size]}/json/url/${stationId.removePrefix(PREFIX)}"
                http.newCall(Request.Builder().url(url).header("User-Agent", userAgent).build()).execute().close()
            }
        }
    }

    private fun JsonObject.str(k: String): String? = (this[k]?.jsonPrimitive?.contentOrNull)?.trim()?.takeIf { it.isNotEmpty() }
    private fun JsonObject.int(k: String): Int = this[k]?.jsonPrimitive?.intOrNull ?: 0

    private fun toStation(e: JsonElement): Station? {
        val o = e as? JsonObject ?: return null
        val uuid = o.str("stationuuid") ?: return null
        val url = o.str("url_resolved") ?: o.str("url") ?: return null
        if (!url.startsWith("http")) return null
        val name = o.str("name")?.let { StationNames.clean(it) }?.takeIf { it.isNotEmpty() } ?: return null
        val cc = o.str("countrycode")?.uppercase()
        // The directory knows HLS streams even when the link has no ".m3u8".
        if (o.int("hls") == 1) com.israeliradio.app.playback.StreamResolver.markHls(url)
        return Station(
            id = PREFIX + uuid,
            name = name,
            streams = listOfNotNull(url, o.str("url")?.takeIf { it != url && it.startsWith("http") }),
            // Skip generic website-builder icons (e.g. the WordPress "W"), which aren't station logos.
            logo = o.str("favicon")?.takeIf { it.startsWith("http") && !WP_ICON.containsMatchIn(it) && !StationNames.foreignLogo(it) },
            countryCode = cc,
            tags = o.str("tags")?.split(',')?.map { it.trim() }?.filter { StationNames.usefulTag(it, cc) }?.take(12) ?: emptyList(),
            homepage = o.str("homepage"),
            codec = o.str("codec")?.takeIf { it != "UNKNOWN" },
            bitrate = o.int("bitrate"),
            language = o.str("language")?.split(',')?.map { it.trim().replaceFirstChar { c -> c.uppercase() } }
                ?.filter { it.isNotEmpty() }?.joinToString(", ")?.takeIf { it.isNotEmpty() },
            region = o.str("state")?.takeIf { it.isNotBlank() },
            votes = o.int("votes"),
            clicks = o.int("clickcount"),
            lat = o["geo_lat"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull(),
            lon = o["geo_long"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull(),
            hls = o.int("hls") == 1,
        )
    }

    private fun List<Station>.dedupe(): List<Station> =
        distinctBy { StationNames.linkKey(it.streams.first()) }
            .distinctBy { Station.normalize(it.name) + "|" + (it.countryCode ?: "") }

    companion object {
        const val PREFIX = "rb:"
    }
}
