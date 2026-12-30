package com.israeliradio.app.tv

import com.israeliradio.app.Diag
import com.israeliradio.app.data.saveText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** What the last check found out about one link. */
@Serializable
data class LinkState(val ok: Boolean, val why: LinkResult.Why? = null, /** the best picture it offers, in lines */ val height: Int? = null, val at: Long = 0)

/** The results of the channel check by [linkKey], and which links were still waiting when it was stopped. Holds no link itself. */
@Serializable
data class LinkBookData(val links: Map<String, LinkState> = emptyMap(), val waiting: List<String> = emptyList(), val asked: Int = 0, /** links of channels that you hid because they didn't answer */ val hidden: Set<String> = emptySet(), /** links that turned out to be web pages */ val pages: Set<String> = emptySet())

/**
 * Remembers what the channel check found, link by link, so a check can go on where it stopped and
 * dead links are tried last. Kept where Android's own backup doesn't reach.
 */
class LinkBook(private val file: File?) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = false }
    private val _data = MutableStateFlow(LinkBookData())
    val data: StateFlow<LinkBookData> = _data.asStateFlow()
    private val keys = ConcurrentHashMap<String, String>()
    /** [linkKey], worked out once for each link. */
    fun key(s: TvSource): String = keys.getOrPut(s.listed ?: s.url) { linkKey(s) }
    operator fun get(s: TvSource): LinkState? = _data.value.links[key(s)]

    fun load() {
        val f = file ?: return; if (!f.exists()) return
        runCatching { json.decodeFromString(LinkBookData.serializer(), f.readText()) }.onSuccess { _data.value = it }.onFailure { Diag.log("tv", "results of the channel check unreadable (${it.javaClass.simpleName})"); runCatching { f.delete() } }
    }

    private val saving = kotlinx.coroutines.sync.Mutex()
    suspend fun save() = withContext(Dispatchers.IO) { val f = file ?: return@withContext; saving.lock(); try { runCatching { f.saveText(json.encodeToString(LinkBookData.serializer(), _data.value)) }.onFailure { Diag.log("tv", "couldn't save the results of the channel check: ${it.javaClass.simpleName}") } } finally { saving.unlock() }; Unit }

    @Synchronized fun put(more: Map<String, LinkState>, waiting: List<String>? = null, asked: Int? = null) { _data.value = _data.value.let { d -> d.copy(links = if (more.isEmpty()) d.links else d.links + more, waiting = waiting ?: d.waiting, asked = asked ?: d.asked) } }

    @Synchronized fun hid(keys: Collection<String>) { _data.value = _data.value.let { it.copy(hidden = it.hidden + keys) } }

    /** The link leads to a web page and not to a broadcast (or it doesn't after all): from now on it is opened as one. */
    @Synchronized fun page(s: TvSource, on: Boolean) { val k = key(s); _data.value = _data.value.let { d -> if (on) d.copy(pages = d.pages + k, links = d.links - k) else if (k in d.pages) d.copy(pages = d.pages - k) else d } }

    /** The link just played: whatever the check said about it is out of date. */
    @Synchronized fun played(s: TvSource): Boolean { val k = key(s); val was = _data.value.links[k] ?: return false; if (was.ok) return false; _data.value = _data.value.let { it.copy(links = it.links - k) }; return true }

    /** Only what is known about links that are still in a list. False: nothing to forget. */
    @Synchronized fun keep(there: Set<String>): Boolean {
        val d = _data.value; val l = d.links.filterKeys { it in there }; val w = d.waiting.filter { it in there }; val h = d.hidden.filterTo(HashSet()) { it in there }; val p = d.pages.filterTo(HashSet()) { it in there }
        if (l.size == d.links.size && w.size == d.waiting.size && h.size == d.hidden.size && p.size == d.pages.size) return false
        _data.value = d.copy(links = l, waiting = w, hidden = h, pages = p); return true
    }

    companion object {
        /** After this long a dead link gets its old place back: it may be there again. */
        const val STALE_MS = 7 * 24 * 3600_000L
        fun dead(s: LinkState?, now: Long) = s != null && !s.ok && now - s.at < STALE_MS

        /** Channels of which every link was tried and none answered. */
        fun silent(channels: List<TvChannel>, links: Map<String, LinkState>, key: (TvSource) -> String): Set<String> =
            if (links.isEmpty()) emptySet() else channels.filterTo(ArrayList()) { c -> c.sources.isNotEmpty() && c.sources.all { s -> links[key(s)]?.ok == false } }.mapTo(HashSet()) { it.id }

        /**
         * How good a link is likely to be, to put the best first: by the picture it is known to have. One of which nothing is
         * known counts as HD, so it stands behind a sure Full HD and before a sure low one. A web page comes after a
         * broadcast (which can do more: sound alone, subtitles, statistics), unless its picture is said to be better.
         */
        fun worth(s: TvSource, height: Int?): Int = if (s.web != null) (s.quality?.let { TvQuality.step(it) } ?: 0) * 10 - 1 else height.let { if (it == null) TvQuality.HD else maxOf(TvQuality.step(it), 1) } * 10

        /** Which link of a channel to begin with: the best one that isn't known to be dead; of equals the first. */
        fun first(c: TvChannel, now: Long, height: (TvSource) -> Int? = { it.quality }, state: (TvSource) -> LinkState?): Int {
            val fine = c.sources.indices.filter { i -> !c.sources[i].special && !dead(state(c.sources[i]), now) }
            return fine.maxByOrNull { worth(c.sources[it], height(c.sources[it])) } ?: 0
        }
    }
}
