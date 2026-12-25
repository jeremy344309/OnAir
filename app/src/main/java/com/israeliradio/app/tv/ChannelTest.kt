package com.israeliradio.app.tv

import com.israeliradio.app.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** One link that was tried. [ok] means a piece of the broadcast really arrived. */
data class LinkResult(val channel: TvChannel, val source: Int, val ok: Boolean, val why: Why? = null) {
    /** Why not, for the list of failed links. */
    enum class Why { REFUSED, WEB_PAGE, NOT_THERE, NO_BROADCAST }
}

/** "Check channels": opens every link just far enough to see that the broadcast comes, on your own connection. */
class ChannelTest(http: OkHttpClient, private val repo: TvRepository? = null, private val scope: CoroutineScope? = null, /** null: no network; else whether Android has found the internet behind it */ private val network: () -> Boolean? = { true }) {
    private val http = http.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()

    /** A check that runs or has run: what was asked for stays the same while it lasts. */
    data class Run(val total: Int = 0, val done: Int = 0, val running: Boolean = false, val bad: List<LinkResult> = emptyList(), val finishedAt: Long = 0, val cancelled: Boolean = false, /** the internet went away: nothing was concluded */ val offline: Boolean = false)
    private val _run = MutableStateFlow(Run())
    val state: StateFlow<Run> = _run.asStateFlow()
    private var job: Job? = null
    /** Which run the state belongs to: a stopped one has nothing more to say. */
    @Volatile private var number = 0

    /** Checks every link of [channels]; the channels where none answers are remembered for the filter. */
    fun start(channels: List<TvChannel>) = begin(channels.flatMap { c -> c.sources.indices.map { c to it } }, emptyList(), channels.map { it.id }.toSet(), channels.size)

    /** Only the links that failed last time. */
    fun retryFailed() { val bad = _run.value.bad; if (bad.isNotEmpty()) begin(bad.map { it.channel to it.source }, bad, bad.map { it.channel.id }.toSet(), null) }

    /** The lists changed: what was found out about their old links says nothing any more. */
    fun forget() { cancel(); _run.value = Run() }

    fun cancel() { if (job?.isActive != true) return; number++; job?.cancel(); job = null; _run.update { it.copy(running = false, cancelled = it.running) } }

    private fun begin(links: List<Pair<TvChannel, Int>>, before: List<LinkResult>, about: Set<String>, checked: Int?) {
        val sc = scope ?: return
        job?.cancel(); val me = ++number
        // (Some networks never let Android confirm that they work: only one that was fine and isn't any more counts as lost.)
        val fine = network(); val lost = { val n = network(); n == null || fine == true && n == false }
        _run.value = Run(links.size, 0, true)
        job = sc.launch {
            val all = ConcurrentHashMap<String, Boolean>()
            val results = ArrayList<LinkResult>()
            run(links) { r ->
                if (me != number) return@run
                // (Without internet every link looks dead: the check ends there and says so.)
                if (!r.ok && lost()) { number++; _run.update { it.copy(running = false, offline = true) }; Diag.log("tv", "channel check stopped: no internet"); throw kotlinx.coroutines.CancellationException("offline") }
                synchronized(results) { results += r }; _run.update { s -> s.copy(done = s.done + 1, bad = if (r.ok) s.bad else s.bad + r) }; if (r.ok) all[r.channel.id] = true
            }
            if (me != number) return@launch
            val now = System.currentTimeMillis()
            _run.update { it.copy(running = false, finishedAt = now) }
            // Silent: no link of it answered (on a second try, a link that was fine the first time counts too).
            val badLinks = before.groupBy { it.channel.id }
            val silent = about.filter { id -> all[id] != true && (checked != null || badLinks[id].orEmpty().let { b -> b.isNotEmpty() && b.size >= b[0].channel.sources.size }) }.toSet()
            repo?.checked(about, silent, now, checked)
            Diag.log("tv", "channel check: ${results.count { it.ok }} of ${links.size} links answered; refused ${results.count { it.why == LinkResult.Why.REFUSED }}, web page ${results.count { it.why == LinkResult.Why.WEB_PAGE }}, not there ${results.count { it.why == LinkResult.Why.NOT_THERE }}, no broadcast ${results.count { it.why == LinkResult.Why.NO_BROADCAST }}")
        }
    }

    /** Eight links at a time, but one after the other on the same website: some services allow a single connection, and a second one would make good channels look dead. */
    suspend fun run(links: List<Pair<TvChannel, Int>>, onDone: (LinkResult) -> Unit) = coroutineScope {
        val gate = Semaphore(8); val sites = ConcurrentHashMap<String, Semaphore>()
        links.map { (c, i) -> async(Dispatchers.IO) {
            sites.getOrPut(TvGuide.siteOf(c.sources[i].url)) { Semaphore(1) }.withPermit { gate.withPermit { onDone(check(c.sources[i]).let { w -> LinkResult(c, i, w == null, w) }) } }
        } }.awaitAll()
        Unit
    }

    /** Null when the broadcast came. */
    private suspend fun check(s: TvSource): LinkResult.Why? = try {
        when (val a = fetch(s.url, s)) {
            is Answer.Bad -> a.why
            is Answer.Data -> null
            is Answer.Playlist -> if (HlsText.isMaster(a.text)) {
                // One broken version doesn't make a channel silent: the next ones are tried as well.
                val v = HlsText.versions(a.text, a.url).distinctBy { it.url }.sortedBy { it.bandwidth }
                var why: LinkResult.Why? = LinkResult.Why.NO_BROADCAST
                for (x in v.take(3)) { why = piece(fetch(x.url, s), s); // (A refusal is the service's answer: its other versions aren't asked for.)
                    if (why == null || why == LinkResult.Why.REFUSED) break }
                why
            } else piece(a, s)
        }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { LinkResult.Why.NOT_THERE }

    private suspend fun piece(a: Answer, s: TvSource): LinkResult.Why? = when (a) {
        is Answer.Bad -> a.why
        is Answer.Data -> null
        is Answer.Playlist -> when (val u = HlsText.media(a.text, a.url).pieces.lastOrNull()?.part?.url) {
            null -> LinkResult.Why.NO_BROADCAST
            else -> when (val d = fetch(u, s)) { is Answer.Data -> null; is Answer.Bad -> d.why; is Answer.Playlist -> LinkResult.Why.NO_BROADCAST }
        }
    }

    private sealed interface Answer {
        /** [url]: where it really came from, after any forwarding (the links in it start from there). */
        class Playlist(val text: String, val url: String) : Answer
        object Data : Answer
        class Bad(val why: LinkResult.Why) : Answer
    }

    private suspend fun fetch(url: String, s: TvSource): Answer = withCalls { calls ->
        val req = Request.Builder().url(url).apply { s.userAgent?.let { header("User-Agent", it) }; s.referrer?.let { header("Referer", it) } }.build()
        calls.add(http.newCall(req)).execute().use { r ->
            if (!r.isSuccessful) return@use Answer.Bad(if (r.code in REFUSALS) LinkResult.Why.REFUSED else LinkResult.Why.NOT_THERE)
            val src = r.body?.source() ?: return@use Answer.Bad(LinkResult.Why.NO_BROADCAST)
            src.request(4 * 1024)
            val head = String(src.buffer.clone().readByteArray(minOf(src.buffer.size, 4 * 1024L)), Charsets.UTF_8)
            when {
                head.isEmpty() -> Answer.Bad(LinkResult.Why.NO_BROADCAST)
                HlsText.isPlaylist(head) -> { src.request(1024 * 1024); Answer.Playlist(String(src.buffer.clone().readByteArray(minOf(src.buffer.size, 1024 * 1024L)), Charsets.UTF_8), r.request.url.toString()) }
                HlsText.isWebPage(head, r.header("Content-Type")) -> Answer.Bad(LinkResult.Why.WEB_PAGE)
                else -> Answer.Data
            }
        }
    }
}
