package com.israeliradio.app.data

import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** A station that plays what you look for. [since]: about when the song began (epoch ms), when that is known. */
data class SongHit(val station: Station, val artist: String, val title: String, val since: Long?, val match: Int, val source: Source) { enum class Source { TUNEPING, VIBOPLR, OWN } }

/**
 * Which stations play a song or an artist right now. The stations announce their songs themselves; two public
 * services read that along and can be asked (Tuneping, tens of thousands of stations; Viboplr, several hundred, asked
 * when the first one doesn't answer). [own]: what the app itself knows about your favorites and the Israeli stations.
 */
class SongsOnAir(base: OkHttpClient, private val agent: String, private val browser: RadioBrowserClient) {
    /** [more]: somebody hasn't answered yet; [failed]: nobody could be asked; [tuneping]: its results are among them (then it is named). */
    class Found(val hits: List<SongHit>, val more: Boolean, val failed: Boolean, val tuneping: Boolean)

    private val http = base.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }
    /** "Too many questions": not asked again before this time. */
    @Volatile private var restUntil = 0L
    /** Logos and spare links, once looked up. */
    private val known = java.util.concurrent.ConcurrentHashMap<String, Station>()

    fun search(q: String, own: suspend () -> List<SongHit>): Flow<Found> = channelFlow {
        val lock = Mutex(); var mine = emptyList<SongHit>(); var theirs = emptyList<SongHit>(); var left = 2; var failed = false
        suspend fun tell(set: () -> Unit) = lock.withLock { set(); val all = sort(theirs + mine); send(Found(all, left > 0, failed && all.isEmpty(), theirs.any { it.source == SongHit.Source.TUNEPING })) }
        launch { val r = try { own() } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }; tell { mine = r; left-- } }
        val r = try { ask(q) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        tell { theirs = r.orEmpty().map { h -> h.copy(station = known[h.station.id] ?: h.station) }; failed = r == null; left-- }
        // Then their logos, from the directory (a station that failed its last check there stays as it is).
        val bare = theirs.map { it.station.id }.filter { !known.containsKey(it) && it.startsWith(RadioBrowserClient.PREFIX) }.distinct()
        if (bare.isNotEmpty()) {
            val full = try { browser.byUuids(bare.map { it.removePrefix(RadioBrowserClient.PREFIX) }) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
            if (known.size > 3_000) known.clear(); full.forEach { known[it.id] = it }
            if (full.isNotEmpty()) tell { theirs = theirs.map { h -> h.copy(station = known[h.station.id] ?: h.station) } }
        }
    }

    private suspend fun ask(q: String): List<SongHit> = try {
        if (System.currentTimeMillis() < restUntil) throw IOException("resting")
        tuneping(q)
    } catch (e: CancellationException) { throw e } catch (e: Exception) { viboplr(q) }

    private suspend fun get(url: okhttp3.HttpUrl): JsonObject = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).header("User-Agent", agent).header("Accept", "application/json").build()).execute().use { r ->
            if (r.code == 429 || r.code == 503) restUntil = System.currentTimeMillis() + (r.header("Retry-After")?.toLongOrNull() ?: 60).coerceIn(5, 86_400) * 1000
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            json.parseToJsonElement(r.body?.string().orEmpty()) as? JsonObject ?: throw IOException("no answer")
        }
    }

    private suspend fun tuneping(q: String) = readTuneping(q, get("https://api.tuneping.com/v1/now-playing/search".toHttpUrl().newBuilder().addQueryParameter("q", q.trim().take(120)).addQueryParameter("limit", "100").build()))

    private suspend fun viboplr(q: String): List<SongHit> {
        val r = readViboplr(q, get("https://radio.viboplr.com/json/search/now".toHttpUrl().newBuilder().addQueryParameter("q", q.trim().take(120)).addQueryParameter("limit", "60").addQueryParameter("seen_within_s", "300").build()))
        // (It gives no links: the directory has them.)
        val full = browser.byUuids(r.map { it.station.id.removePrefix(RadioBrowserClient.PREFIX) }).associateBy { it.id }; full.forEach { (k, v) -> known[k] = v }
        return r.mapNotNull { h -> full[h.station.id]?.let { h.copy(station = it) } }
    }

    companion object {
        /** Best answers first; among equals the song that began last, because most of it is still to come. */
        fun sort(l: List<SongHit>): List<SongHit> = l.sortedWith(compareByDescending<SongHit> { when { it.match == WordMatch.SAME -> 3; it.match >= WordMatch.WORDS -> 2; else -> it.match } }.thenByDescending { it.since ?: 0L }.thenByDescending { it.station.bitrate })
            .distinctBy { it.station.id }.distinctBy { Station.normalize(it.station.name) + "|" + it.station.countryCode + "|" + WordMatch.norm(it.title) }

        private val JOINED = Regex("(?i)\\s*(?:[,;/&+]|\\bfeat\\.?|\\bft\\.?|\\bfeaturing\\b|\\bwith\\b|\\bx\\b|\\bvs\\.?)\\s*")
        private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null }
        private fun time(s: String?) = s?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
        private fun score(q: String, artist: String, title: String): Int = maxOf(WordMatch.score(q, "$artist $title"), WordMatch.score(q, artist), WordMatch.score(q, title), WordMatch.score(q, "$title $artist"),
            // ("Queen & David Bowie", "X feat. Queen": the artist itself, before "Caribbean Queen".)
            artist.split(JOINED).maxOfOrNull { WordMatch.score(q, it, typos = false).takeIf { s -> s == WordMatch.SAME } ?: 0 } ?: 0)

        fun readTuneping(q: String, o: JsonObject): List<SongHit> = (o["data"] as? JsonArray).orEmpty().mapNotNull { e ->
            val r = e as? JsonObject ?: return@mapNotNull null; val st = r["station"] as? JsonObject ?: return@mapNotNull null
            val id = st.s("id") ?: return@mapNotNull null; val url = st.s("stream_url")?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            val title = r.s("title") ?: return@mapNotNull null; val artist = r.s("artist").orEmpty(); val name = st.s("name")?.let { StationNames.clean(it) }?.ifEmpty { null } ?: return@mapNotNull null
            val hls = (st["is_hls"] as? JsonPrimitive)?.booleanOrNull == true; if (hls) com.israeliradio.app.playback.StreamResolver.markHls(url)
            // (What only resembles the words by chance is left out: the service answers generously.)
            val m = score(q, artist, title); if (m == WordMatch.NONE && ((r["similarity"] as? JsonPrimitive)?.doubleOrNull ?: 0.0) < .6) return@mapNotNull null
            SongHit(Station(id = RadioBrowserClient.PREFIX + id, name = name, streams = listOf(url), countryCode = st.s("country")?.uppercase(), homepage = st.s("homepage"), codec = st.s("codec"), bitrate = (st["bitrate"] as? JsonPrimitive)?.intOrNull ?: 0, hls = hls), artist, title, time(r.s("started_at")), m, SongHit.Source.TUNEPING)
        }

        fun readViboplr(q: String, o: JsonObject): List<SongHit> = (o["stations"] as? JsonArray).orEmpty().mapNotNull { e ->
            val r = e as? JsonObject ?: return@mapNotNull null; val now = r["now"] as? JsonObject ?: return@mapNotNull null; val id = r.s("stationuuid") ?: return@mapNotNull null
            val title = now.s("title") ?: return@mapNotNull null; val artist = now.s("artist").orEmpty()
            SongHit(Station(id = RadioBrowserClient.PREFIX + id, name = r.s("name") ?: return@mapNotNull null, streams = emptyList()), artist, title, time(now.s("since")), score(q, artist, title), SongHit.Source.VIBOPLR)
        }
    }
}

/** What a film, a series or a thing is called in other languages ("Minions" is "מיניונים" in a Hebrew guide). Asked of Wikidata once for each word. */
class TitleNames(base: OkHttpClient, private val agent: String) {
    private val http = base.newBuilder().callTimeout(8, TimeUnit.SECONDS).build(); private val json = Json { ignoreUnknownKeys = true }
    private val known = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

    suspend fun of(q: String): List<String> = coroutineScope {
        val key = WordMatch.norm(q); if (key.length < 3) return@coroutineScope emptyList(); known[key]?.let { return@coroutineScope it }
        val he = q.any { it in '\u05D0'..'\u05EA' }
        withContext(Dispatchers.IO) {
            val ids = async { ids(get("action" to "wbsearchentities", "search" to q.trim(), "language" to if (he) "he" else "en", "uselang" to "en", "type" to "item", "limit" to "7"), key) }.await()
            val names = if (ids.isEmpty()) emptyList() else names(get("action" to "wbgetentities", "ids" to ids.take(3).joinToString("|"), "props" to "labels", "languages" to LANGUAGES), key)
            if (known.size > 200) known.clear(); names.also { known[key] = it }
        }
    }

    private fun get(vararg p: Pair<String, String>): JsonObject {
        val url = "https://www.wikidata.org/w/api.php".toHttpUrl().newBuilder().apply { p.forEach { (k, v) -> addQueryParameter(k, v) }; addQueryParameter("format", "json") }.build()
        return http.newCall(Request.Builder().url(url).header("User-Agent", agent).build()).execute().use { r -> if (!r.isSuccessful) throw IOException("HTTP ${r.code}"); json.parseToJsonElement(r.body?.string().orEmpty()) as JsonObject }
    }

    companion object {
        private const val LANGUAGES = "en|he|es|fr|de|it|pt|nl|pl|tr|ar|ru|ro|el|sv"
        /** Only entries that are called exactly what was typed. */
        fun ids(o: JsonObject, key: String): List<String> = (o["search"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { x ->
            listOf((x["label"] as? JsonPrimitive)?.contentOrNull, ((x["match"] as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull).any { it != null && WordMatch.norm(it) == key }
        }.mapNotNull { (it["id"] as? JsonPrimitive)?.contentOrNull }
        fun names(o: JsonObject, key: String): List<String> = (o["entities"] as? JsonObject)?.values.orEmpty().flatMap { e -> ((e as? JsonObject)?.get("labels") as? JsonObject)?.values.orEmpty().mapNotNull { ((it as? JsonObject)?.get("value") as? JsonPrimitive)?.contentOrNull } }
            .filter { it.length >= 3 && WordMatch.norm(it).let { n -> n.isNotEmpty() && n != key } }.distinctBy { WordMatch.norm(it) }.take(24)
    }
}
