package com.israeliradio.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

@Serializable
data class Podcast(
    val id: String,
    val title: String,
    val author: String? = null,
    val artwork: String? = null,
    val feedUrl: String? = null,
    val description: String? = null,
    val genre: String? = null,
)

@Serializable
data class Episode(
    val id: String,
    val podcastId: String,
    val podcastTitle: String,
    val title: String,
    val audioUrl: String,
    val published: Long? = null,
    val durationSec: Int? = null,
    val description: String? = null,
    val artwork: String? = null,
) {
    /** The episode as something the player can play. */
    fun toStation(): Station = Station(
        id = mediaId(podcastId, id),
        name = title,
        streams = listOf(audioUrl),
        logo = artwork,
        kind = "episode",
        show = podcastTitle,
        durationSec = durationSec,
    )

    companion object {
        const val PREFIX = "ep:"
        fun mediaId(podcastId: String, episodeId: String) = "$PREFIX$podcastId:$episodeId"
    }
}

@Serializable
data class EpisodeProgress(val positionMs: Long, val durationMs: Long = 0, val updatedAt: Long = System.currentTimeMillis()) {
    // The last 30 s count as finished, but never more than the last 5% (a 45 s clip isn't "done" at 15 s).
    val finished: Boolean get() = durationMs > 0 && positionMs >= durationMs - minOf(30_000L, durationMs / 20)
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

@Serializable
data class PodcastState(
    val subscriptions: List<Podcast> = emptyList(),
    /** Episode media id → where you stopped. */
    val progress: Map<String, EpisodeProgress> = emptyMap(),
    /** Recently played episodes, newest first (for "Continue listening" and the car). */
    val recent: List<Episode> = emptyList(),
    /** Playback speed for podcasts (radio always plays at 1×). */
    val speed: Float = 1f,
)

/** Reads podcast feeds (RSS). Pure so it can be unit-tested. */
object PodcastFeed {
    data class Parsed(val podcast: Podcast, val episodes: List<Episode>)

    fun parse(xml: String, podcastId: String, feedUrl: String?, maxItems: Int = 300): Parsed {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val channel = doc.selectFirst("channel") ?: doc
        fun Element.tag(name: String): Element? = getElementsByTag(name).firstOrNull()
        fun Element.childText(name: String): String? =
            children().firstOrNull { it.tagName().equals(name, true) }?.text()?.trim()?.takeIf { it.isNotEmpty() }
        val showArt = channel.children().firstOrNull { it.tagName() == "itunes:image" }?.attr("href")?.takeIf { it.startsWith("http") }
            ?: channel.tag("image")?.childText("url")
        val podcast = Podcast(
            id = podcastId,
            title = channel.childText("title") ?: "Podcast",
            author = channel.childText("itunes:author"),
            artwork = showArt,
            feedUrl = feedUrl,
            description = (channel.childText("description") ?: channel.childText("itunes:summary"))?.let { cleanText(it) },
        )
        val episodes = channel.getElementsByTag("item").asSequence().take(maxItems).mapNotNull { item ->
            val enc = item.children().firstOrNull { it.tagName() == "enclosure" }
            val url = enc?.attr("url")?.takeIf { it.startsWith("http") }
                ?: item.children().firstOrNull { it.tagName() == "media:content" }?.attr("url")?.takeIf { it.startsWith("http") }
                ?: return@mapNotNull null
            val type = enc?.attr("type").orEmpty()
            if (type.startsWith("video")) return@mapNotNull null
            val title = item.childText("title") ?: return@mapNotNull null
            val guid = item.childText("guid") ?: url
            Episode(
                id = hash(guid),
                podcastId = podcastId,
                podcastTitle = podcast.title,
                title = title,
                audioUrl = url,
                published = item.childText("pubDate")?.let { parseDate(it) },
                durationSec = item.childText("itunes:duration")?.let { parseDuration(it) },
                description = (item.childText("description") ?: item.childText("itunes:summary") ?: item.childText("content:encoded"))
                    ?.let { cleanText(it) }?.take(4000),
                artwork = item.children().firstOrNull { it.tagName() == "itunes:image" }?.attr("href")?.takeIf { it.startsWith("http") } ?: showArt,
            )
        }.distinctBy { it.id }.toList()
        return Parsed(podcast, episodes)
    }

    /** "01:02:03", "62:03", "3723" → seconds. */
    fun parseDuration(s: String): Int? {
        val parts = s.trim().split(':').map { it.trim().toDoubleOrNull() ?: return null }
        return when (parts.size) {
            1 -> parts[0].toInt()
            2 -> (parts[0] * 60 + parts[1]).toInt()
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]).toInt()
            else -> null
        }?.takeIf { it > 0 }
    }

    fun parseDate(s: String): Long? {
        val t = s.trim().replace(Regex("\\s+"), " ")
        val patterns = listOf("EEE, d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm:ss z", "d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm Z")
        runCatching { return ZonedDateTime.parse(t, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        for (p in patterns) {
            runCatching { return ZonedDateTime.parse(t, DateTimeFormatter.ofPattern(p, Locale.ENGLISH)).toInstant().toEpochMilli() }
        }
        return runCatching { ZonedDateTime.parse(t).toInstant().toEpochMilli() }.getOrNull()
    }

    private fun cleanText(s: String): String = Jsoup.parse(s).text().trim()

    fun hash(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
}

/**
 * Podcasts from Apple's free charts and search (no account or key), episodes from each
 * show's own public feed. Subscriptions and listening progress are kept on the phone.
 */
class PodcastRepository(context: Context, baseClient: OkHttpClient, private val userAgent: String) {
    private val http = baseClient.newBuilder().callTimeout(30, TimeUnit.SECONDS).build()
    /** For Apple's newer chart service, which sometimes hangs instead of failing. */
    private val quickHttp = baseClient.newBuilder().callTimeout(6, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val file = File(context.filesDir, "podcasts.json")
    private val feedDir = File(context.filesDir, "feeds").apply { mkdirs() }
    private val chartDir = File(context.filesDir, "charts").apply { mkdirs() }
    /** Kept between app starts: the newer service fails for a whole country for days at a time. */
    private val downPrefs = context.applicationContext.getSharedPreferences("charts", Context.MODE_PRIVATE)
    private val lock = Mutex()
    // Read from the phone in the background (not while the app is starting up); anything that
    // changes or depends on saved progress waits for it, so nothing is overwritten by an empty list.
    private val _state = MutableStateFlow(PodcastState())
    val state: StateFlow<PodcastState> = _state
    private val ready = kotlinx.coroutines.CompletableDeferred<Unit>()

    init {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO).launch {
            try { _state.value = load() } finally { ready.complete(Unit) }
        }
    }

    /** Waits until the saved subscriptions and progress have been read. */
    suspend fun awaitLoaded() = ready.await()

    /** Subscriptions, listening progress and speed, for a backup file. */
    suspend fun exportState(): kotlinx.serialization.json.JsonElement {
        ready.await()
        return json.encodeToJsonElement(PodcastState.serializer(), _state.value)
    }

    /** Reads podcasts from a backup (throws if damaged; changes nothing). */
    fun decodeState(e: kotlinx.serialization.json.JsonElement): PodcastState = json.decodeFromJsonElement(PodcastState.serializer(), e)

    /** Replaces subscriptions and progress with those from a backup; throws if it couldn't be saved. */
    suspend fun replaceState(restored: PodcastState) = update(strict = true) { restored }
    private data class Cached<T>(val at: Long, val value: T)
    private val charts = ConcurrentHashMap<String, Cached<List<Podcast>>>()
    private val feeds = ConcurrentHashMap<String, Cached<PodcastFeed.Parsed>>()

    private fun load(): PodcastState =
        runCatching { json.decodeFromString(PodcastState.serializer(), file.readText()) }.getOrElse { PodcastState() }

    /**
     * Saves first, then shows the change. With [strict] (restoring a backup) a failed save throws
     * and nothing changes; otherwise the change is kept in memory for this run.
     */
    private suspend fun update(strict: Boolean = false, block: (PodcastState) -> PodcastState) = ready.await().let { lock.withLock {
        val next = block(_state.value)
        val saved = withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File(file.path + ".tmp")
                tmp.writeText(json.encodeToString(PodcastState.serializer(), next))
                if (!tmp.renameTo(file)) {
                    file.delete()
                    if (!tmp.renameTo(file)) throw IOException("couldn't replace the podcasts file")
                }
            }
        }
        saved.onFailure {
            com.israeliradio.app.Diag.log("podcasts", "couldn't save: $it")
            if (strict) throw it
        }
        _state.value = next
    } }

    private suspend fun getText(url: String, maxBytes: Long = 4_000_000, client: OkHttpClient = http): String = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).header("User-Agent", userAgent).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val body = r.body ?: throw IOException("empty")
            body.source().use { src ->
                src.request(maxBytes)
                val n = minOf(src.buffer.size, maxBytes)
                src.buffer.readString(n, Charsets.UTF_8)
            }
        }
    }

    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun fromItunes(o: JsonObject): Podcast? {
        val id = o.s("collectionId") ?: o.s("trackId") ?: return null
        return Podcast(
            id = id,
            title = o.s("collectionName") ?: o.s("trackName") ?: return null,
            author = o.s("artistName"),
            artwork = o.s("artworkUrl600") ?: o.s("artworkUrl100"),
            feedUrl = o.s("feedUrl"),
            genre = o.s("primaryGenreName"),
        )
    }

    /**
     * Top podcasts in a country ("us", "il"), with their feed links. Apple has two chart services;
     * the newer one is sometimes down for a country (502s for Israel), so the older one is the
     * fallback, and the last good chart is kept on the phone for when both fail.
     */
    suspend fun top(country: String): List<Podcast> {
        charts[country]?.let { if (System.currentTimeMillis() - it.at < 6 * 3600_000L) return it.value }
        val saved = File(chartDir, "top_$country.json")
        val list = try {
            val ids = chartIds(country)
            coroutineScope {
                ids.chunked(25).map { chunk -> async { lookup(chunk, country) } }.awaitAll().flatten()
                    .let { found -> ids.mapNotNull { id -> found.firstOrNull { it.id == id } } }
            }.also { if (it.isEmpty()) throw IOException("empty chart") }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            com.israeliradio.app.Diag.log("podcasts", "top $country failed: ${e.message}; saved copy=${saved.exists()}")
            val old = runCatching { withContext(Dispatchers.IO) { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(Podcast.serializer()), saved.readText()) } }.getOrNull()
            if (old.isNullOrEmpty()) throw e
            return old // shown, and tried again next time
        }
        charts[country] = Cached(System.currentTimeMillis(), list)
        runCatching { withContext(Dispatchers.IO) { saved.writeText(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Podcast.serializer()), list)) } }
        return list
    }

    /** Show ids of a country's chart: Apple's current chart service (if it answered lately), else its older one. */
    private suspend fun chartIds(country: String): List<String> {
        val skipNew = System.currentTimeMillis().let { now -> downPrefs.getLong("down_$country", 0L).let { now < it && it - now < 7 * 3600_000L } }
        if (!skipNew) {
            val ids = runCatching {
                json.parseToJsonElement(getText("https://rss.applemarketingtools.com/api/v2/$country/podcasts/top/50/podcasts.json", client = quickHttp))
                    .let { (it as JsonObject)["feed"] as JsonObject }["results"].let { it as JsonArray }
                    .mapNotNull { (it as? JsonObject)?.s("id") }
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it // you left the page: nothing failed
                com.israeliradio.app.Diag.log("podcasts", "chart $country (new service) failed: ${it.message}")
            }.getOrNull()
            if (!ids.isNullOrEmpty()) return ids
            // It's been failing for whole countries at a time: don't wait on it again for a while.
            downPrefs.edit().putLong("down_$country", System.currentTimeMillis() + 6 * 3600_000L).apply()
        }
        // Older iTunes chart feed: {"feed":{"entry":[{"id":{"attributes":{"im:id":"123"}}}, ...]}}
        val feed = (json.parseToJsonElement(com.israeliradio.app.songinfo.Gates.apple.run { getText("https://itunes.apple.com/$country/rss/toppodcasts/limit=50/json") }) as JsonObject)["feed"] as? JsonObject
        val entries = when (val e = feed?.get("entry")) { is JsonArray -> e.toList(); is JsonObject -> listOf(e); else -> emptyList() }
        return entries.mapNotNull { e ->
            (((e as? JsonObject)?.get("id") as? JsonObject)?.get("attributes") as? JsonObject)?.s("im:id")
        }.also { com.israeliradio.app.Diag.log("podcasts", "chart $country from older service: ${it.size}") }
    }

    private suspend fun lookup(ids: List<String>, country: String): List<Podcast> {
        val url = "https://itunes.apple.com/lookup".toHttpUrl().newBuilder()
            .addQueryParameter("id", ids.joinToString(",")).addQueryParameter("entity", "podcast")
            .addQueryParameter("country", country).build().toString()
        // Background requests to Apple share the song lookups' pace (a search you type is not held back).
        val root = json.parseToJsonElement(com.israeliradio.app.songinfo.Gates.apple.run { getText(url) }) as JsonObject
        return (root["results"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::fromItunes) }.filter { it.feedUrl != null }
    }

    /** Search in Israel's and the US catalogs at once (Hebrew and English shows). */
    suspend fun search(term: String): List<Podcast> = coroutineScope {
        val hebrew = term.any { it in '֐'..'׿' }
        val countries = if (hebrew) listOf("IL", "US") else listOf("US", "IL")
        countries.map { cc ->
            async {
                runCatching {
                    val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
                        .addQueryParameter("media", "podcast").addQueryParameter("term", term)
                        .addQueryParameter("country", cc).addQueryParameter("limit", "30").build().toString()
                    val root = json.parseToJsonElement(getText(url)) as JsonObject
                    (root["results"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::fromItunes) }
                }.getOrElse { emptyList() }
            }
        }.awaitAll().flatten().filter { it.feedUrl != null }.distinctBy { it.id }
    }

    /** A show and its episodes (newest first), from its feed; falls back to the copy saved on the phone. */
    suspend fun feed(p: Podcast, force: Boolean = false): PodcastFeed.Parsed {
        val url = p.feedUrl ?: throw IOException("no feed")
        if (!force) feeds[p.id]?.let { if (System.currentTimeMillis() - it.at < 30 * 60_000L) return it.value }
        val saved = File(feedDir, PodcastFeed.hash(p.id) + ".xml")
        val parsed = try {
            val xml = getText(url)
            withContext(Dispatchers.IO) { saved.writeText(xml) }
            withContext(Dispatchers.Default) { PodcastFeed.parse(xml, p.id, url) }
        } catch (e: Exception) {
            if (!saved.exists()) throw e
            withContext(Dispatchers.Default) { PodcastFeed.parse(saved.readText(), p.id, url) }
        }
        val merged = parsed.copy(podcast = parsed.podcast.copy(artwork = p.artwork ?: parsed.podcast.artwork, author = parsed.podcast.author ?: p.author, genre = p.genre))
        feeds[p.id] = Cached(System.currentTimeMillis(), merged)
        // Keep the feed files of shows you don't follow from piling up.
        ready.await()
        val keep = _state.value.subscriptions.map { PodcastFeed.hash(it.id) + ".xml" }.toSet()
        feedDir.listFiles()?.takeIf { it.size > 60 }?.filter { it.name !in keep }?.sortedBy { it.lastModified() }?.take(20)?.forEach { it.delete() }
        return merged
    }

    fun isSubscribed(id: String) = _state.value.subscriptions.any { it.id == id }

    suspend fun toggleSubscription(p: Podcast) = update { s ->
        if (s.subscriptions.any { it.id == p.id }) s.copy(subscriptions = s.subscriptions.filterNot { it.id == p.id })
        else s.copy(subscriptions = listOf(p.copy(description = p.description?.take(500))) + s.subscriptions)
    }

    /** Remembers an episode you started (for "Continue listening" and to resolve it in the car). */
    suspend fun started(e: Episode) = update { s ->
        s.copy(recent = (listOf(e) + s.recent.filterNot { it.id == e.id && it.podcastId == e.podcastId }).take(40))
    }

    suspend fun saveProgress(mediaId: String, positionMs: Long, durationMs: Long) = update { s ->
        val map = s.progress + (mediaId to EpisodeProgress(positionMs, durationMs))
        // Keep the 300 most recent.
        s.copy(progress = if (map.size > 300) map.entries.sortedByDescending { it.value.updatedAt }.take(300).associate { it.key to it.value } else map)
    }

    suspend fun setSpeed(speed: Float) = update { it.copy(speed = speed) }

    fun progress(mediaId: String): EpisodeProgress? = _state.value.progress[mediaId]

    /** Episodes you started and didn't finish, newest first. */
    fun continueListening(): List<Episode> {
        val s = _state.value
        return s.recent.filter { e -> s.progress[Episode.mediaId(e.podcastId, e.id)]?.let { !it.finished && it.positionMs > 15_000 } == true }
    }

    /** Finds an episode by its media id (from recent plays or saved feeds), e.g. after a restart in the car. */
    suspend fun findEpisode(mediaId: String): Episode? {
        ready.await()
        val rest = mediaId.removePrefix(Episode.PREFIX)
        val podcastId = rest.substringBefore(':')
        val episodeId = rest.substringAfter(':')
        _state.value.recent.firstOrNull { it.podcastId == podcastId && it.id == episodeId }?.let { return it }
        feeds[podcastId]?.value?.episodes?.firstOrNull { it.id == episodeId }?.let { return it }
        val sub = _state.value.subscriptions.firstOrNull { it.id == podcastId } ?: return null
        return runCatching { feed(sub) }.getOrNull()?.episodes?.firstOrNull { it.id == episodeId }
    }
}
