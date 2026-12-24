package com.israeliradio.app.data

import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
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

    /** A search as it grows: [more] while a directory hasn't answered yet, [offline] when none could be reached. */
    class Found(val stations: List<Station>, val more: Boolean, val offline: Boolean)

    /**
     * Name search: what the app and [mine] (your favorites and own stations) have, at once; then what
     * each directory adds, as it comes. A directory that can't be reached is not the same as "nothing found".
     */
    fun searching(query: String, mine: List<Station> = emptyList()): kotlinx.coroutines.flow.Flow<Found> = kotlinx.coroutines.flow.channelFlow {
        val q = Station.normalize(query)
        val local = merge(mine.filter { st -> q.isNotEmpty() && st.searchKeys().any { it.contains(q) } }.distinctBy { it.id }, builtInMatches(query))
        send(Found(remember(local), true, false))
        val client = tuneIn
        var rb: List<Station>? = null; var ti: List<Station>? = if (client == null) emptyList() else null
        var bad = 0; var left = if (client == null) 1 else 2; val asked = left
        val lock = kotlinx.coroutines.sync.Mutex()
        suspend fun came(set: () -> Unit, failed: Boolean) = lock.withLock {
            set(); left--; if (failed) bad++
            // Exact-name TuneIn hits that the community directory missed go near the top.
            val (strong, weak) = ti.orEmpty().partition { Station.normalize(it.name).contains(q) }
            send(Found(remember(merge(merge(merge(local, strong), rb.orEmpty()), weak)), left > 0, bad == asked))
        }
        suspend fun ask(load: suspend () -> List<Station>, to: (List<Station>) -> Unit) {
            val r = try { load() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            came({ to(r.orEmpty()) }, r == null)
        }
        launch { ask({ cached("s:$query") { browser.search(name = query, limit = 80) } }) { rb = it } }
        if (client != null) launch { ask({ cached("ti:$query") { client.search(query) } }) { ti = it } }
    }

    /** The whole search at once (voice requests, Android Auto, the TV box). */
    suspend fun search(query: String): List<Station> = searching(query).last().stations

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
