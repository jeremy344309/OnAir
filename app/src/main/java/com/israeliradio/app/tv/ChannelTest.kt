package com.israeliradio.app.tv

import com.israeliradio.app.Diag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** One link that was tried. [ok] means a piece of the broadcast really arrived. */
data class LinkResult(val channel: TvChannel, val source: Int, val ok: Boolean, val why: Why? = null, /** the best picture it offers, in lines */ val height: Int? = null) {
    /** Why not, for the list of failed links. */
    enum class Why { REFUSED, WEB_PAGE, NOT_THERE, NO_BROADCAST }
}

/** What trying one link came to. */
sealed interface Tried {
    data class Fine(val height: Int?) : Tried
    data class Bad(val why: LinkResult.Why, /** it is a real page of its website */ val page: Boolean = false) : Tried
    /** No answer at all: the link may be dead, or this device had no internet just then. */
    data class Silence(/** there is no such website */ val nowhere: Boolean = false) : Tried
    /** "Too many requests": the website gets a rest and is then asked more slowly; when that doesn't help, its links stay unchecked. */
    data class NotNow(/** how long it asked for */ val waitMs: Long? = null) : Tried
    /** Broken off by the app: the website is wanted for something else just now. */
    data object BrokenOff : Tried
}

/**
 * Goes through links, [atOnce] at a time but one after the other on the same website: some services
 * allow a single connection, and a second one would make good channels look dead.
 *
 * Silence is never taken for an answer by itself. Android cuts the internet of an app that isn't on
 * the screen, and then every link looks dead: only when another website answers afterwards, or an
 * address that is always there ([control]), does it count. Otherwise the round waits and tries those links again.
 *
 * @param leave websites in use just now (the channel you watch): their links come later
 * @param restMs the first rest of a website that said "too many requests"; each one after it is twice as long
 */
class LinkRound<L>(
    private val site: (L) -> String, private val host: (L) -> String, private val atOnce: Int = 8,
    private val waitMs: Long = 10_000, private val patienceMs: Long = 10 * 60_000L, private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val restMs: Long = 20_000, private val leaveMs: Long = 15 * 60_000L, private val leave: () -> Set<String> = { emptySet() }, private val together: () -> Int = { atOnce }, private val mostRests: Int = 6,
    private val control: suspend () -> Boolean, private val check: suspend (L) -> Tried,
) {
    /** The internet didn't come back. */
    class Offline : Exception()
    private class Answer<L>(val link: L, val what: Tried, val began: Long, val ended: Long)

    private val running = java.util.concurrent.ConcurrentHashMap<String, Job>()
    /** The website is wanted now: what is being asked of it stops, and that link has its turn later. */
    fun makeWay(site: String) { running[site]?.cancel() }

    /** @param onWait true while the round waits for the internet */
    suspend fun run(links: List<L>, onWait: (Boolean) -> Unit = {}, /** true: what is left belongs to websites that rest or are in use */ onRest: (Boolean) -> Unit = {}, onDone: suspend (L, Tried) -> Unit) = coroutineScope {
        val queue = ArrayDeque(links); val busy = HashSet<String>(); val answers = Channel<Answer<L>>(Channel.UNLIMITED); val silent = ArrayList<Answer<L>>()
        val nowhere = HashMap<String, Int>()
        // Times in a row a website said "too many", when it may be asked again, and the pause it needs between two links.
        val tooMany = HashMap<String, Int>(); val free = HashMap<String, Long>(); val pause = HashMap<String, Long>(); var leftSince = 0L; var rests = false
        var active = 0; var blockedUntil = Long.MIN_VALUE
        val again = HashSet<L>()
        // (Silent once is asked once more: a short hole in the connection also makes good links silent. And without a connection
        // no website is found either: those are asked again right away, before the rest of their website is.)
        suspend fun dead(l: List<Answer<L>>) {
            for (a in l) {
                val gone = (a.what as Tried.Silence).nowhere
                if (again.add(a.link)) { if (gone) queue.addFirst(a.link) else queue.addLast(a.link); continue }
                if (gone) nowhere.merge(host(a.link), 1, Int::plus)
                onDone(a.link, Tried.Bad(LinkResult.Why.NOT_THERE))
            }
        }
        suspend fun settle() {
            if (control()) { val l = silent.toList(); silent.clear(); dead(l); return }
            silent.asReversed().forEach { queue.addFirst(it.link) }; silent.clear()
            onWait(true); val since = now()
            while (true) { delay(waitMs); if (control()) break; if (now() - since > patienceMs) throw Offline() }
            blockedUntil = now(); onWait(false)
        }
        while (queue.isNotEmpty() || active > 0 || silent.isNotEmpty()) {
            val used = leave()
            while (active < together()) {
                val t = now(); val i = queue.indexOfFirst { l -> site(l).let { it !in busy && it !in used && (free[it] ?: Long.MIN_VALUE) <= t } }; if (i < 0) break
                val l = queue.removeAt(i); val s = site(l)
                // A website that isn't there, or asked to be left alone, isn't asked again and again.
                if (host(l) != "?" && (nowhere[host(l)] ?: 0) >= 3) { onDone(l, Tried.Bad(LinkResult.Why.NOT_THERE)); continue }
                if ((tooMany[s] ?: 0) >= mostRests) { onDone(l, Tried.NotNow()); continue }
                busy += s; active++
                leftSince = 0; if (rests) { rests = false; onRest(false) }
                launch { val t = now(); var r: Tried? = null; val ask = launch { r = check(l) }; running[s] = ask; if (s in leave()) ask.cancel(); ask.join(); running.remove(s); answers.send(Answer(l, r ?: Tried.BrokenOff, t, now())) }
            }
            if (active == 0) {
                if (silent.isNotEmpty()) { settle(); continue }
                if (queue.isEmpty()) continue
                // Only websites are left that rest or are in use. Those in use aren't waited for without end.
                if (queue.all { site(it) in used }) { if (leftSince == 0L) leftSince = now(); if (now() - leftSince > leaveMs) { val l = queue.toList(); queue.clear(); for (x in l) onDone(x, Tried.NotNow()) } } else leftSince = 0
                if (!rests) { rests = true; onRest(true) }
                delay(minOf(waitMs, 1_000)); continue
            }
            val a = answers.receive(); active--; busy -= site(a.link)
            val from = site(a.link); pause[from]?.let { free[from] = now() + it }
            when (a.what) {
                is Tried.Silence -> if (a.began <= blockedUntil) queue.addFirst(a.link) else { silent += a; if (silent.size >= SILENCES) settle() }
                Tried.BrokenOff -> queue.addFirst(a.link)
                is Tried.NotNow -> {
                    val n = tooMany.merge(from, 1, Int::plus)!!; val rest = maxOf(a.what.waitMs ?: 0, restMs shl (n - 1).coerceAtMost(6))
                    pause[from] = ((pause[from] ?: (restMs / 20)) * 2).coerceAtMost(restMs / 2)
                    // (Asked to stay away for long: that is a no for today.)
                    if (rest > leaveMs) tooMany[from] = mostRests
                    free[from] = if (tooMany[from]!! >= mostRests) now() else now() + rest; queue.addFirst(a.link)
                }
                else -> {
                    tooMany.remove(from)
                    onDone(a.link, a.what)
                    // The internet worked when this one was asked: those that were silent before it are dead.
                    val l = silent.filter { it.ended <= a.began && site(it.link) != site(a.link) }
                    if (l.isNotEmpty()) { silent.removeAll(l.toSet()); dead(l) }
                }
            }
        }
    }

    private companion object { const val SILENCES = 6 }
}

/** "Check channels": opens every link just far enough to see that the broadcast comes, on your own connection. */
class ChannelTest(
    http: OkHttpClient, private val repo: TvRepository? = null, private val scope: CoroutineScope? = null,
    /** null: no network; else whether Android has found the internet behind it */ private val network: () -> Boolean? = { true },
    /** something that a check would disturb: a recording */ private val recording: () -> Boolean = { false },
    /** the address of the broadcast that is being watched, and whether anything plays: the check goes on beside it, without its service and with fewer links at a time */
    private val watched: () -> String? = { null }, private val plays: () -> Boolean = { false },
    /** a check began: keeps the app going while it runs */ private val onStart: () -> Unit = {},
) {
    private val http = http.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()

    /** Why a check ended before its end. What it had found is kept, and it can go on from there. */
    enum class Stopped { BY_YOU, RECORDING, TOO_LONG, OFFLINE }

    /** A check that runs or has run: what was asked for stays the same while it lasts. */
    data class Run(val total: Int = 0, val done: Int = 0, val fine: Int = 0, val running: Boolean = false, /** waits for the internet */ val waiting: Boolean = false, /** what is left belongs to the service you watch, or one that asked for a rest */ val resting: Boolean = false, val finishedAt: Long = 0, val stopped: Stopped? = null, /** milliseconds it will still take, by how it went so far */ val leftMs: Long? = null)
    private val _run = MutableStateFlow(Run())
    val state: StateFlow<Run> = _run.asStateFlow()
    private var job: Job? = null
    /** Which run the state belongs to: a stopped one has nothing more to say. */
    @Volatile private var number = 0
    private inline fun say(me: Int, crossinline f: (Run) -> Run) = _run.update { if (me == number) f(it) else it }
    /** Since when the app isn't on the screen (0: it is). */
    @Volatile var awaySince = 0L

    @Volatile private var round: LinkRound<Link>? = null
    /** A channel opens: its service is asked nothing more from this moment on. */
    fun makeWay(url: String?) { if (url == null) return; val site = TvGuide.siteOf(url); wanted = site to System.nanoTime(); round?.makeWay(site) }
    /** The service of the channel that is just opening: it counts as in use before the player says so. */
    @Volatile private var wanted: Pair<String, Long>? = null
    private fun inUse(): Set<String> = setOfNotNull(watched()?.let { TvGuide.siteOf(it) }, wanted?.takeIf { System.nanoTime() - it.second < 5_000_000_000L }?.first)

    private class Link(val channel: TvChannel, val source: Int, val key: String) { val s get() = channel.sources[source]; val site by lazy(LazyThreadSafetyMode.NONE) { TvGuide.siteOf(s.url) }; val host by lazy(LazyThreadSafetyMode.NONE) { TvGuide.hostOf(s.url) } }

    private fun links(channels: List<TvChannel>, fits: (LinkState?) -> Boolean): List<Link> {
        val r = repo ?: return emptyList(); val seen = HashSet<String>()
        return channels.flatMap { c -> c.sources.indices.mapNotNull { i -> val k = r.links.key(c.sources[i]); if (c.sources[i].web == null && fits(r.links[c.sources[i]]) && seen.add(k)) Link(c, i, k) else null } }
    }

    /** Which links of a channel to try. */
    enum class Only { ALL, /** no result yet */ UNCHECKED, /** those that didn't answer */ FAILED }

    /** How many links that would be, and about how long it takes (milliseconds). */
    fun size(channels: List<TvChannel>, only: Only, among: Set<String>? = null): Pair<Int, Long> = links(channels) { fits(it, only) }.filter { among == null || it.key in among }.let { l -> l.size to timeFor(l) }
    private fun fits(s: LinkState?, only: Only) = when (only) { Only.ALL -> true; Only.UNCHECKED -> s == null; Only.FAILED -> s?.ok == false }
    private fun timeFor(l: List<Link>): Long = if (l.isEmpty()) 0 else maxOf(l.size / 8, l.groupingBy { it.site }.eachCount().values.max()) * 1_800L

    /** @param among only these links ([linkKey]): those of one list */
    fun start(channels: List<TvChannel>, only: Only = Only.ALL, among: Set<String>? = null) = begin(links(channels) { fits(it, only) }.filter { among == null || it.key in among }, null)
    /** One channel, by the way: a longer check that was stopped can still go on afterwards. */
    fun startOne(c: TvChannel) = begin(links(listOf(c)) { true }, null, aside = true)
    /** Stops, and returns when it has put away what it knew. */
    suspend fun stopped() { stop(); job?.join() }
    /** Goes on with the links a stopped check didn't get to. */
    fun goOn() {
        val r = repo ?: return; val d = r.links.data.value; if (d.waiting.isEmpty()) return
        val by = HashMap<String, Link>(); for (c in r.all.value) for (i in c.sources.indices) if (c.sources[i].web == null) r.links.key(c.sources[i]).let { k -> by.putIfAbsent(k, Link(c, i, k)) }
        begin(d.waiting.mapNotNull { by[it] }, maxOf(d.asked, d.waiting.size))
    }

    fun stop(why: Stopped = Stopped.BY_YOU) { val j = job ?: return; if (!j.isActive) return; _run.update { if (it.running) it.copy(running = false, waiting = false, resting = false, stopped = why) else it }; j.cancel() }

    private fun begin(links: List<Link>, asked: Int?, aside: Boolean = false) {
        val sc = scope ?: return; val r = repo ?: return
        if (links.isEmpty() || job?.isActive == true) return
        val last = job; val me = ++number
        val total = asked ?: links.size; val before = total - links.size
        if (recording()) { _run.value = Run(total, before, stopped = Stopped.RECORDING); return }
        if (network() == null) { _run.value = Run(total, before, stopped = Stopped.OFFLINE); return }
        _run.value = Run(total, before, running = true)
        onStart()
        job = sc.launch {
            last?.join()
            val left = LinkedHashSet<String>(links.size * 2); links.forEach { left += it.key }
            val fresh = HashMap<String, LinkState>(); val whys = HashMap<String, Int>(); var done = 0; var fine = 0; var told = 0L; var saved = System.currentTimeMillis(); val began = System.currentTimeMillis()
            fun tell() { val got = HashMap(fresh); if (aside) r.links.put(got, r.links.data.value.waiting.filter { it !in got }) else r.links.put(got, left.toList(), total); fresh.clear(); told = System.currentTimeMillis(); val spent = told - began; say(me) { it.copy(done = before + done, fine = fine, leftMs = if (done < 24) timeFor(links).takeIf { done == 0 } ?: it.leftMs else spent * left.size / done) } }
            tell(); var end: Stopped? = null
            try {
                LinkRound<Link>({ it.site }, { it.host }, leave = ::inUse, together = { if (plays()) 3 else 8 }, mostRests = if (aside) 1 else 6, control = { alwaysThere() }) { check(it.s) }.also { round = it }.run(links, onWait = { w -> say(me) { it.copy(waiting = w) } }, onRest = { w -> if (w) tell(); say(me) { it.copy(resting = w) } }) { l, t ->
                    val now = System.currentTimeMillis(); done++
                    // (What couldn't be asked now stays on the list of what is left: "Continue" takes it up again.)
                    if (t !is Tried.NotNow) left -= l.key
                    when (t) {
                        is Tried.Fine -> { fine++; fresh[l.key] = LinkState(true, null, t.height, now) }
                        // (Not a broadcast but a page, and its address doesn't say otherwise: from now on it is shown as one.)
                        is Tried.Bad -> if (t.page && couldBePage(l.s.url)) { whys.merge("opened as pages from now on", 1, Int::plus); fine++; r.links.page(l.s, true) } else { whys.merge(t.why.name.lowercase().replace('_', ' '), 1, Int::plus); fresh[l.key] = LinkState(false, t.why, null, now) }
                        else -> whys.merge("left for later", 1, Int::plus)
                    }
                    if (now - told > 3_000) { tell(); if (now - saved > 15_000) { saved = now; r.links.save() } }
                    if (awaySince.let { it > 0 && now - it > LONGEST_AWAY_MS }) { end = Stopped.TOO_LONG; throw CancellationException("long enough") }
                }
                r.forgetOldCheck()
            } catch (e: LinkRound.Offline) { end = Stopped.OFFLINE } catch (e: CancellationException) { if (end == null && _run.value.running) end = Stopped.BY_YOU } catch (e: Exception) { end = Stopped.OFFLINE; Diag.log("error", "channel check: $e") } finally {
                round = null
                withContext(NonCancellable) { tell(); r.links.save() }
            }
            say(me) { it.copy(running = false, waiting = false, resting = false, finishedAt = System.currentTimeMillis(), stopped = it.stopped ?: end, leftMs = null) }
            Diag.log("tv", "channel check: $fine of $done links answered" + whys.entries.sortedByDescending { it.value }.joinToString("") { ", ${it.value} ${it.key}" } + (if (left.isNotEmpty()) "; ${left.size} left (${_run.value.stopped?.name?.lowercase()})" else ""))
        }
    }

    /** For the tests: every link tried once. */
    suspend fun run(links: List<Pair<TvChannel, Int>>, onDone: (LinkResult) -> Unit) =
        LinkRound<Pair<TvChannel, Int>>({ (c, i) -> TvGuide.siteOf(c.sources[i].url) }, { (c, i) -> TvGuide.hostOf(c.sources[i].url) }, control = { true }) { (c, i) -> check(c.sources[i]) }
            .run(links) { (c, i), t -> onDone(LinkResult(c, i, t is Tried.Fine, (t as? Tried.Bad)?.why, (t as? Tried.Fine)?.height)) }

    /** Whether this device reaches the internet at all right now: Android's own test address answers with nothing. */
    private suspend fun alwaysThere(): Boolean = CONTROL.any { u -> try { withCalls { calls -> calls.add(http.newCall(Request.Builder().url(u).build())).execute().use { it.code in 200..399 } } } catch (e: CancellationException) { throw e } catch (_: Exception) { false } }

    private suspend fun check(s: TvSource): Tried = withContext(Dispatchers.IO) {
        try {
            when (val a = fetch(s.url, s)) {
                is Answer.Bad -> Tried.Bad(a.why, a.page)
                is Answer.Data -> Tried.Fine(null)
                is Answer.Playlist -> if (HlsText.isMaster(a.text)) {
                    // One broken version doesn't make a channel silent: the next ones are tried as well.
                    val v = HlsText.versions(a.text, a.url).distinctBy { it.url }.sortedBy { it.bandwidth }
                    var why: LinkResult.Why? = LinkResult.Why.NO_BROADCAST
                    for (x in v.take(3)) { why = piece(fetch(x.url, s), s); // (A refusal is the service's answer: its other versions aren't asked for.)
                        if (why == null || why == LinkResult.Why.REFUSED) break }
                    if (why == null) Tried.Fine(v.mapNotNull { it.height }.maxOrNull()) else Tried.Bad(why)
                } else piece(a, s)?.let { Tried.Bad(it) } ?: Tried.Fine(null)
            }
        } catch (e: CancellationException) { throw e } catch (e: TooMany) { Tried.NotNow(e.waitMs) } catch (e: Exception) { Tried.Silence(e is java.net.UnknownHostException) }
    }

    private class TooMany(val waitMs: Long?) : Exception()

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
        class Bad(val why: LinkResult.Why, /** a real page of the website that was asked: not the sign-in page of a hotel, nor data */ val page: Boolean = false) : Answer
    }

    private suspend fun fetch(url: String, s: TvSource): Answer = withCalls { calls ->
        val req = Request.Builder().url(url).apply { s.userAgent?.let { header("User-Agent", it) }; s.referrer?.let { header("Referer", it) } }.build()
        calls.add(http.newCall(req)).execute().use { r ->
            if (r.code == 429 || r.code == 509) throw TooMany(r.header("Retry-After")?.trim()?.toLongOrNull()?.let { it.coerceIn(0, 86_400) * 1_000 })
            if (!r.isSuccessful) return@use Answer.Bad(if (r.code in REFUSALS) LinkResult.Why.REFUSED else LinkResult.Why.NOT_THERE)
            val src = r.body?.source() ?: return@use Answer.Bad(LinkResult.Why.NO_BROADCAST)
            src.request(4 * 1024)
            val head = String(src.buffer.clone().readByteArray(minOf(src.buffer.size, 4 * 1024L)), Charsets.UTF_8)
            when {
                head.isEmpty() -> Answer.Bad(LinkResult.Why.NO_BROADCAST)
                HlsText.isPlaylist(head) -> { src.request(1024 * 1024); Answer.Playlist(String(src.buffer.clone().readByteArray(minOf(src.buffer.size, 1024 * 1024L)), Charsets.UTF_8), r.request.url.toString()) }
                HlsText.isWebPage(head, r.header("Content-Type")) -> Answer.Bad(LinkResult.Why.WEB_PAGE, page = !HlsText.isData(head) && TvGuide.siteOf(r.request.url.toString()) == TvGuide.siteOf(url))
                else -> Answer.Data
            }
        }
    }

    /** Whether a link that didn't play is a web page. (One request; nothing of it is kept.) */
    suspend fun isPage(s: TvSource): Boolean = couldBePage(s.url) && withContext(Dispatchers.IO) { try { (fetch(s.url, s) as? Answer.Bad)?.page == true } catch (e: CancellationException) { throw e } catch (_: Exception) { false } }

    companion object {
        /** An address that ends like a broadcast or a film never means a page, whatever its server answers (that is an error page then). */
        fun couldBePage(url: String): Boolean = com.israeliradio.app.web.WebRules.tidy(url) != null && url.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").lowercase() !in MEDIA
        private val MEDIA = setOf("m3u8", "m3u", "mpd", "ts", "m2ts", "mp4", "m4s", "m4v", "mkv", "webm", "flv", "avi", "mov", "aac", "mp3", "ism", "isml")
        /** Android gives an app six hours a day in the background, for all such work together. */
        private const val LONGEST_AWAY_MS = 2 * 3600_000L
        private val CONTROL = listOf("https://connectivitycheck.gstatic.com/generate_204", "https://www.google.com/generate_204")
    }
}
