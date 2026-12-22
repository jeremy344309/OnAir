package com.israeliradio.app.data

import kotlinx.coroutines.async
import java.util.concurrent.ConcurrentHashMap

/** One-stop station lookup that merges the curated list with the online directory. */
class StationDirectory(
    private val catalog: StationCatalog,
    private val browser: RadioBrowserClient,
    private val registry: StationRegistry,
    private val tuneIn: TuneInClient? = null,
) {
    private data class Cached<T>(val at: Long, val value: T)
    private val cache = ConcurrentHashMap<String, Cached<Any>>()
    private val ttlMs = 30 * 60 * 1000L

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cached(key: String, load: suspend () -> T): T {
        val hit = cache[key]
        if (hit != null && System.currentTimeMillis() - hit.at < ttlMs) return hit.value as T
        val v = load()
        cache[key] = Cached(System.currentTimeMillis(), v)
        return v
    }

    private fun remember(list: List<Station>): List<Station> = list.also { registry.rememberAll(it) }

    fun builtInMatches(query: String): List<Station> {
        val q = Station.normalize(query)
        if (q.isEmpty()) return emptyList()
        return catalog.stations.filter { st -> st.searchKeys().any { it.contains(q) || (q.length >= 3 && q.contains(it)) } }
    }

    /** Name search across built-ins and the whole directory. */
    suspend fun search(query: String): List<Station> = kotlinx.coroutines.coroutineScope {
        val local = builtInMatches(query)
        // Both directories are asked at the same time; TuneIn adds big commercial stations
        // (e.g. Magic 98.3) that the community directory lacks.
        val rb = async { runCatching { cached("s:$query") { browser.search(name = query, limit = 80) } }.getOrElse { emptyList() } }
        val ti = async {
            val client = tuneIn
            if (client == null) emptyList()
            else runCatching { cached("ti:$query") { client.search(query) } }.getOrElse { emptyList() }
        }
        val remote = rb.await()
        val extra = ti.await()
        // Exact-name TuneIn hits that the community directory missed go near the top.
        val q = Station.normalize(query)
        val (strong, weak) = extra.partition { Station.normalize(it.name).contains(q) }
        remember(merge(merge(merge(local, strong), remote), weak))
    }

    /** Israeli stations: the curated list first, then the most popular others from the directory. */
    suspend fun israel(): List<Station> {
        val remote = runCatching { cached("c:IL") { browser.byCountry("IL", 120) } }.getOrElse { emptyList() }
        return remember(merge(catalog.stations, remote))
    }

    suspend fun country(code: String): List<Station> {
        if (code.equals("IL", true)) return israel()
        return remember(cached("c:$code") { browser.byCountry(code, 150) })
    }

    suspend fun category(tag: String, countryCode: String? = null): List<Station> {
        val remote = cached("t:$tag:${countryCode ?: ""}") { browser.search(tag = tag, countryCode = countryCode, limit = 120) }
        val local = if (countryCode == null || countryCode == "IL") catalog.stations.filter { tag in it.tags } else emptyList()
        return remember(merge(local, remote))
    }

    suspend fun countries(): List<Country> = cached("countries") { browser.countries() }

    suspend fun tags(): List<Tag> = cached("tags") { browser.tags() }

    /** Resolves a media id that isn't in memory (e.g. after the app restarted while in the car). */
    suspend fun resolve(id: String): Station? {
        registry[id]?.let { return it }
        val ti = tuneIn
        if (id.startsWith(TuneInClient.PREFIX) && ti != null) {
            return runCatching { ti.describe(id.removePrefix(TuneInClient.PREFIX)) }.getOrNull()
                ?.also { registry.remember(it) }
        }
        if (id.startsWith(RadioBrowserClient.PREFIX)) {
            return runCatching { browser.byUuid(id.removePrefix(RadioBrowserClient.PREFIX)) }.getOrNull()
                ?.also { registry.remember(it) }
        }
        return null
    }

    /** Best match for a spoken request like "play Reshet Bet". */
    suspend fun findForVoice(query: String, favorites: List<Station>): Station? {
        val q = Station.normalize(query)
        if (q.isEmpty()) return null
        val pool = (favorites + catalog.stations).distinctBy { it.id }
        pool.firstOrNull { st -> st.searchKeys().any { it == q } }?.let { return it }
        pool.firstOrNull { st -> st.searchKeys().any { it.contains(q) || q.contains(it) } }?.let { return it }
        return search(query).firstOrNull()
    }

    /** [first] then the stations of [second] that aren't already in it (same link or same name). */
    fun mergeLists(first: List<Station>, second: List<Station>): List<Station> = merge(first, second)

    private fun merge(first: List<Station>, second: List<Station>): List<Station> {
        val seenUrls = first.flatMap { s -> s.streams.map { StationNames.linkKey(it) } }.toMutableSet()
        val seenKeys = first.flatMap { it.searchKeys() }.toMutableSet()
        // By id too: a hand-picked station has its own name here, and its link in the directory changes.
        val seenIds = first.mapTo(HashSet()) { it.id }
        val out = first.toMutableList()
        for (s in second) {
            val url = StationNames.linkKey(s.streams.first())
            val key = Station.normalize(s.name)
            if (url in seenUrls || key in seenKeys || !seenIds.add(s.id)) continue
            seenUrls += url; seenKeys += key
            out += s
        }
        return out
    }
}
