package com.israeliradio.app.tv

import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import com.israeliradio.app.BuildConfig
import com.israeliradio.app.Diag
import com.israeliradio.app.data.Quiet
import com.israeliradio.app.win.Frame
import com.israeliradio.app.win.Mpv
import com.israeliradio.app.win.Relay
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient

/**
 * The TV player of the computer's app: the same calls, the same states and the same rules as the phone's ([Recovery] decides
 * what is tried next; a refusal is the end of it), over another player. Everything on the screen's thread; what the player is
 * asked goes to a thread of its own.
 */
class TvEngine(private val context: Context, private val repo: TvRepository, http: OkHttpClient) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, e -> Diag.log("error", "tv task failed: $e") })
    private val relay by lazy { Relay(http) }
    private val _state = MutableStateFlow(TvState()); val state: StateFlow<TvState> = _state.asStateFlow()
    private val _info = MutableStateFlow<TvStreamInfo?>(null); val info: StateFlow<TvStreamInfo?> = _info.asStateFlow()
    private val _frame = Shown()
    /** The picture of this moment. */
    /** What is shown now. Set, read and closed on the screen's thread alone; only the newest one waits for it. */
    val frame: Shown get() = _frame
    class Shown { private val now = androidx.compose.runtime.mutableStateOf<Frame?>(null, androidx.compose.runtime.neverEqualPolicy()); val value: Frame? get() = now.value
        private val next = java.util.concurrent.atomic.AtomicReference<Pair<Mpv, Frame>?>()
        fun come(p: Mpv, f: Frame, still: () -> Boolean) { val before = next.getAndSet(p to f); if (before != null) { before.second.close(); return }; java.awt.EventQueue.invokeLater { val n = next.getAndSet(null) ?: return@invokeLater; if (still()) show(n.second) else n.second.close() } }
        internal fun show(f: Frame?) { val was = now.value; now.value = f; was?.close() }
    }
    var pauseRadio: () -> Unit = {}; var zapList: List<String> = emptyList(); /** A channel whose links all lead to YouTube (set by the app): it opens there instead. */ var openVideo: (TvChannel) -> Unit = {}; var opening: (TvChannel, Int) -> Unit = { _, _ -> }; var loadedFrom: (String) -> Unit = {}; var guideNote: suspend (String) -> String? = { null }

    private var mpv: Mpv? = null; private var session: Relay.Session? = null
    /** Channels that are web pages. */
    val web = WebTurn(scope, { TvEngine::class.java.getResourceAsStream("/assets/web/player.js")!!.use { it.readBytes() }.decodeToString() }, { com.israeliradio.app.web.WinPane(it) }, _state, _info, { keepPicked() }, { webDoubted() }) { webEnded() }
    /** Whether a link leads to a web page after all (set by the app). */
    var isPage: suspend (TvSource) -> Boolean = { false }; private var askedPage: String? = null
    private val recovery = Recovery(); private val freeze = FreezeGuard()
    private var order: List<Int> = listOf(0); private var ticker: Job? = null; private var stepJob: Job? = null; private var previousId: String? = null
    private var bufferingSince = 0L; private var pausedAt = 0L; private var surface = 0; private var picked: Int? = null; private var openedAt = 0L; private var pictureAt = 0L; private var opens = 0
    private var limit: Int? = null; private var soundDone = false; private var textDone = false; private var pauses = 0; private val pauseTimes = ArrayDeque<Long>(); private var wasReady = false
    /** The screen's own lines, told by the window. */
    var screenHeight = 1080
    private val seers = HashMap<String, Int>()
    /** How tall the picture stands in each window that shows it; it is worked out for the tallest. 0: gone. */
    fun seen(who: String, height: Int) { if (height > 0) seers[who] = height else seers -= who; seers.values.maxOrNull()?.let { mpv?.seenHeight = it.coerceAtLeast(180) } }

    /** 0..1, kept for the next time. */
    var volume: Float = prefs().getFloat("volume", 1f); set(v) { field = v.coerceIn(0f, 1f); muted = false; prefs().edit().putFloat("volume", field).apply(); applyVolume(); _level.value = field to muted }
    var muted: Boolean = false; set(v) { field = v; applyVolume(); _level.value = volume to v }
    private val _level = MutableStateFlow(volume to false); val level: StateFlow<Pair<Float, Boolean>> = _level.asStateFlow()
    private fun prefs() = context.getSharedPreferences("tv_speed", Context.MODE_PRIVATE)
    private fun applyVolume() { if (web.on) { web.player.volume(volume); if (web.player.state.value.muted != muted) web.player.setSound(muted) }; val v = (if (muted) 0f else volume) * 100; mpv?.later { set("volume", v.toString()) } }

    init { scope.launch { repo.moved.collect { m -> if (m == null) return@collect; _state.update { s -> s.channel?.let { c -> s.copy(channel = c.copy(id = m.now(c.id))) } ?: s }; zapList = zapList.map(m::now).distinct(); previousId = previousId?.let(m::now) } } }

    private fun label(c: TvChannel?) = TvLog.name(c)
    private fun now() = SystemClock.elapsedRealtime()

    // ------------------------------------------------------------ opening a channel
    fun play(channel: TvChannel, source: Int? = null, soundOnly: Boolean = _state.value.soundOnly) {
        if (channel.sources.isEmpty()) return; if (channel.isVideo) { openVideo(channel); return }; val mem = repo.memory(channel.id)
        order = fallbackOrder(channel.sources, source ?: mem.link?.let { k -> channel.sources.indexOfFirst { linkKey(it) == k } }?.takeIf { it >= 0 } ?: repo.opens(channel), { repo.height(channel, it) }) { i -> repo.isDead(channel.sources[i]) }
        opening(channel, order.first()); pauseRadio(); val before = _state.value.channel; if (before != null && before.id != channel.id) previousId = before.id; if (before != null) closed(before)
        backJob?.cancel(); recovery.opened(order.size - 1); stepJob?.cancel(); pausedAt = 0; picked = null; limit = null; askedPage = null; freeze.reset(); _frame.show(null); _info.value = null; val page = channel.sources[order.first()].web != null
        _state.value = TvState(channel = channel, source = order.first(), wantsToPlay = true, buffering = true, soundOnly = soundOnly && !page, size = mem.size)
        openedAt = now(); pictureAt = 0; watched = 0; pauses = 0; pauseTimes.clear(); Diag.log("tv", TvLog.opened(channel, order.first())); scope.launch { runCatching { guideNote(channel.id) }.getOrNull()?.let { if (_state.value.channel?.id == channel.id) Diag.log("tv", "${label(channel)}: schedule $it") } }
        repo.watched(channel.id); if (page) openPage() else { web.close(); if (load()) startTicking() }
    }

    /** The link is a web page: its website's player shows it. The app's own player rests meanwhile. */
    private fun openPage() { val s = _state.value; val l = s.channel?.sources?.getOrNull(s.source) ?: return; ticker?.cancel(); stepJob?.cancel(); opens++; val before = session; session = null; val p = mpv; if (p != null) p.later { command("stop"); before?.close() } else before?.close(); _frame.show(null); web.open(l, muted, volume) }
    /** The page can't be shown: the next link that hasn't had its turn, or that was it. */
    private fun webEnded() {
        val s = _state.value; val c = s.channel ?: return; val l = c.sources.getOrNull(s.source)
        if (l != null && repo.links.key(l).let { it in repo.links.data.value.pages }) { repo.links.page(l, false); scope.launch { repo.links.save() } }
        turn(order.drop(order.indexOf(s.source) + 1).firstOrNull { it !in s.tried })
    }
    /** Nothing plays on what was taken for a page: the mark goes, and another link has its turn if there is one. */
    private fun webDoubted(): Boolean {
        val s = _state.value; val l = s.channel?.sources?.getOrNull(s.source) ?: return false; repo.links.page(l, false); scope.launch { repo.links.save() }
        val next = order.drop(order.indexOf(s.source) + 1).firstOrNull { it !in s.tried } ?: return false; turn(next); return true
    }
    /** Another link of the channel has its turn, of whichever kind it is; null: there is none left. */
    private fun turn(next: Int?) {
        val s = _state.value; val c = s.channel ?: return; if (next == null) { _state.update { it.copy(step = Step.GIVE_UP, buffering = false, playing = false) }; return }
        web.close(); val page = c.sources[next].web != null; _info.value = null; limit = null
        _state.value = TvState(channel = c, source = next, wantsToPlay = true, buffering = true, soundOnly = s.soundOnly && !page, size = s.size, tried = s.tried + s.source, step = Step.BACKUP); opening(c, next); Diag.log("tv", "${label(c)}: now on link ${next + 1} of ${c.sources.size} (${TvLog.site(c.sources[next])})")
        if (page) openPage() else { recovery.opened(order.drop(order.indexOf(next) + 1).count { c.sources[it].web == null }); if (load()) startTicking() }
    }
    /** The link of the open channel is a web page: it is opened as one, now and from now on. */
    private fun becomesPage(l: TvSource) {
        repo.links.page(l, true); scope.launch { repo.links.save() }; Diag.log("tv", "a link leads to a web page: it is opened as one"); val c = _state.value.channel ?: return; val url = com.israeliradio.app.web.WebRules.tidy(l.url) ?: return
        _state.update { s -> s.copy(channel = c.copy(sources = c.sources.map { if (it.url == l.url && it.web == null) it.copy(url = url, web = com.israeliradio.app.web.WebPage(guessed = true), listed = l.url) else it }), step = null) }; openPage()
    }

    private fun player(): Mpv? = mpv ?: try { Mpv(mapOf("volume" to (if (muted) 0f else volume * 100).toString(), "user-agent" to AGENT)).also { p -> mpv = p; wire(p) } } catch (e: Throwable) { Diag.log("error", "TV player: ${e.message}"); null }
    private var loadedFor = -1; /** which opening the player was told last */ @Volatile private var asked = -1
    private fun wire(p: Mpv) {
        p.picture = { f -> if (f != null) _frame.come(p, f) { p === mpv && loadedFor == opens && !_state.value.soundOnly } }
        // (Pictures of the channel before may still be on their way: only after the new one has opened are they its own.)
        p.onLoaded = { val n = asked; scope.launch(Dispatchers.Main) { if (p === mpv) { loadedFor = n; readTracks(p) } } }
        p.onRestart = { scope.launch(Dispatchers.Main) { if (p === mpv) { wasReady = true; bufferingSince = 0; _state.update { it.copy(buffering = false, playing = it.wantsToPlay) }; keepPicked(); readTracks(p) } } }
        p.onEnd = { why -> scope.launch(Dispatchers.Main) { if (p === mpv) { if (why == null) trouble(Trouble.ENDED) else failed(why, p.lastError) } } }
    }
    private fun failed(why: String, detail: String?) {
        if (web.on) return // (what the player before the page still had to say)
        val s = session; if (s?.refused != null) return // (told already)
        val l = _state.value.let { x -> x.channel?.sources?.getOrNull(x.source) }
        if (l != null && l.web == null && askedPage != l.url && s?.missing == null && !_state.value.let { it.picture || it.playing }) {
            askedPage = l.url; val id = _state.value.channel?.id
            scope.launch { val page = isPage(l); if (_state.value.let { it.channel?.id != id || it.channel?.sources?.getOrNull(it.source)?.url != l.url }) return@launch; if (page) becomesPage(l) else failed(why, detail) }; return
        }
        val http = s?.missing; val w = when { http != null && http in 400..499 -> Trouble.NOT_THERE; http != null -> Trouble.SEGMENT; "format" in why || "video or audio" in why -> Trouble.UNREADABLE; else -> Trouble.SEGMENT }
        trouble(w, listOfNotNull(why, http?.let { "HTTP $it" }, detail).joinToString(", "), if (http == 429) s.waitMs else 0)
    }

    private fun load(): Boolean {
        val c = _state.value.channel ?: return false; val s = c.sources.getOrNull(_state.value.source) ?: return false; if (web.on || s.web != null) return false; val p = player()
        if (p == null) { _state.update { it.copy(step = Step.GIVE_UP, buffering = false, playing = false) }; return false }
        val before = session; session = null; soundDone = false; textDone = false; wasReady = false; val n = ++opens
        val web = s.url.startsWith("http://", true) || s.url.startsWith("https://", true)
        val link = if (web) relay.open(s, AGENT, screenHeight, _state.value.chosenHeight, limit, prefs().getLong("wire", 0).takeIf { it > 0 }?.let(::startSpeed)).also { x -> session = x
            x.onRefused = { code -> scope.launch(Dispatchers.Main) { if (n == opens) trouble(Trouble.REFUSED, "HTTP $code") } }; x.onHost = { h -> scope.launch(Dispatchers.Main) { if (n == opens) loadedFrom(h) } } }.link else s.url
        val mem = repo.memory(c.id); val sound = _state.value.soundOnly; val late = sync.of(c.id) / 1000.0; bufferingSince = now(); _state.update { it.copy(buffering = true, playing = false, heights = emptyList(), audio = emptyList(), subtitles = emptyList()) }
        p.later {
            set("audio-delay", late.toString()); set("vid", if (sound) "no" else "auto"); set("aid", "auto"); set("alang", mem.audio.orEmpty()); set("slang", mem.subtitles.orEmpty().takeIf { it != "und" }.orEmpty()); set("sid", if (mem.subtitles.isNullOrEmpty()) "no" else "auto")
            set("user-agent", if (web) AGENT else s.userAgent ?: AGENT); set("referrer", s.referrer?.takeIf { !web }.orEmpty()); set("pause", "no"); asked = n; command("loadfile", link, "replace"); before?.close()
        }
        return true
    }

    // ------------------------------------------------------------ the viewer's buttons
    fun zap(delta: Int) {
        val shown = repo.channels.value.filter { !it.isVideo }; val now = _state.value.channel?.id; val list = shown.associateBy { it.id }.let { m -> zapList.mapNotNull { m[it] } }.takeIf { l -> l.size > 1 && l.any { it.id == now } } ?: shown; if (list.isEmpty()) return
        val i = list.indexOfFirst { it.id == now }; if (i < 0) repo.beside(now, delta)?.let { play(it); return }; play(list[if (i < 0) 0 else (i + delta).mod(list.size)])
    }
    fun lastChannel(): Boolean { val id = previousId ?: repo.prefs.value.recent.firstOrNull { it != _state.value.channel?.id } ?: return false; play(repo.find(id) ?: return false); return true }
    fun pause() { if (web.on) { web.player.pause(); _state.update { it.copy(wantsToPlay = false, playing = false) }; return }; val p = mpv ?: return; dropStep(); pausedAt = now(); _state.update { it.copy(wantsToPlay = false, playing = false) }; backJob?.cancel(); p.later { set("pause", "yes") } }
    private fun dropStep() { if (stepJob?.isActive == true) { stepJob?.cancel(); if (!_state.value.gaveUp) _state.update { it.copy(step = null) } } }
    fun resume() {
        if (web.on) { pauseRadio(); _state.update { it.copy(wantsToPlay = true) }; web.player.play(); return }; val p = mpv ?: return retry(); if (_state.value.gaveUp || rested) { retry(); return }; pauseRadio(); val long = pausedAt > 0 && now() - pausedAt > 8_000; pausedAt = 0; _state.update { it.copy(wantsToPlay = true) }
        // Live TV isn't paused for later: after a moment it goes on with what is on now.
        if (long) load() else p.later { set("pause", "no") }; startTicking()
    }
    fun togglePlay() { if (_state.value.wantsToPlay && !_state.value.gaveUp) pause() else resume() }
    fun retry() { val s = _state.value; val p = picked; val h = s.chosenHeight; s.channel?.let { again(it, s.source, s.tried); picked = p; if (h != null) setHeight(h) } }
    fun useSource(i: Int) { val s = _state.value; val c = s.channel ?: return; if (i !in c.sources.indices) return; again(c, i, s.tried + s.source); picked = i }
    private fun again(c: TvChannel, source: Int, tried: Set<Int>) { play(c, source); _state.update { it.copy(tried = tried + source) } }
    private fun keepPicked() { val s = _state.value; val c = s.channel ?: return; val i = picked ?: return; picked = null; if (i == s.source) c.sources.getOrNull(i)?.let { l -> repo.remember(c.id) { m -> m.copy(link = if (i == repo.best(c)) null else linkKey(l)) } } }
    fun setSoundOnly(on: Boolean) { if (web.on) return; val p = mpv ?: return; _state.update { it.copy(soundOnly = on, picture = if (on) false else it.picture) }; freeze.reset(); if (on) _frame.show(null); p.later { set("vid", if (on) "no" else "auto") } }
    fun setHeight(h: Int?) {
        if (mpv == null || _state.value.chosenHeight == h && session?.height == h) return; Diag.log("tv", "${label(_state.value.channel)}: picture ${if (h == null) "automatic" else "${h}p"}, by hand"); limit = null; val s = session
        _state.update { it.copy(chosenHeight = h) }; if (s == null) return; s.height = h; s.limit = null; if (s.versions.size > 1 && s.choose(s.versions, s.now) !== s.now) { val p = _state.value.picture; load(); _state.update { it.copy(picture = p) } }
    }
    fun setAudio(t: TvTrack) { soundDone = true; val c = _state.value.channel ?: return; Diag.log("tv", "${label(c)}: sound ${t.language ?: "without a language"}, by hand"); mpv?.let { p -> p.later { set("aid", t.id.substringAfter(':')) }; later(p) }; repo.remember(c.id) { it.copy(audio = t.language, sound = t.key) } }
    fun setSubtitles(t: TvTrack?) { textDone = true; val c = _state.value.channel ?: return; mpv?.let { p -> p.later { set("sid", t?.id?.substringAfter(':') ?: "no") }; later(p) }; repo.remember(c.id) { it.copy(subtitles = t?.let { x -> x.language ?: "und" } ?: "") } }
    private fun later(p: Mpv) { scope.launch { delay(400); if (p === mpv) readTracks(p) } }
    fun setSize(s: PictureSize) { _state.update { it.copy(size = s) }; _state.value.channel?.let { c -> repo.remember(c.id) { it.copy(size = s) } } }
    fun surfaceShown(on: Boolean) { surface = (surface + if (on) 1 else -1).coerceAtLeast(0); freeze.reset() }
    interface CarHost; fun carConnected() {}; val inCarNow = false; var carHost: () -> CarHost? = { null }; fun setProgram(title: String?) {}; var carLetters: () -> Pair<com.israeliradio.app.playback.CarLineMode, Int>? = { null }
    /** Sound moved against the picture. */
    val sync = SoundSync(context, repo)
    fun applySync() { val s = sync.of(_state.value.channel?.id) / 1000.0; mpv?.later { set("audio-delay", s.toString()) }; freeze.reset() }
    fun stopForRadio() { if (_state.value.channel != null) { Diag.log("tv", "stopped for the radio"); stop() } }
    fun stop() {
        val c = _state.value.channel ?: return; previousId = c.id; closed(c); ticker?.cancel(); stepJob?.cancel(); backJob?.cancel(); opens++; web.close(); session?.close(); session = null; mpv?.close(); mpv = null; _frame.show(null); _state.value = TvState(); _info.value = null
    }
    /** The connection is back: what stopped only for want of it goes on. */
    fun connectionBack() { val s = _state.value; if (s.channel != null && s.wantsToPlay && s.gaveUp && !s.refused) retry() }
    /** The computer slept, or the connection is another one: what is loaded is old. */
    fun wokeUp() { val s = _state.value; if (web.on) { if (s.wantsToPlay) retry(); return }; if (s.channel != null && s.wantsToPlay && !s.gaveUp) scope.launch { delay(2_000); if (_state.value.channel?.id == s.channel.id) load() } }

    // ------------------------------------------------------------ trouble
    private fun online() = ConnectivityManager.online
    private fun nextLower(): Int? { val cur = _state.value.videoHeight.takeIf { it > 0 } ?: session?.now?.height ?: return null; return _state.value.heights.filter { it < cur }.maxOrNull() }
    private fun trouble(why: Trouble, detail: String = "", waitMs: Long = 0) {
        if (web.on) return
        val s = _state.value; if (s.channel == null || !s.wantsToPlay || stepJob?.isActive == true && why != Trouble.REFUSED || s.gaveUp) return; val lower = nextLower()
        val step = if (waitMs > 30_000) Step.GIVE_UP else recovery.trouble(why, now(), online(), lower != null); Diag.log("tv", "${label(s.channel)}: ${why.name.lowercase()}${if (detail.isEmpty()) "" else " ($detail)"} → ${step.name.lowercase()}")
        _state.update { it.copy(step = step, playing = false) }; freeze.reset(); val ended = step == Step.GIVE_UP || step == Step.REFUSED; bufferingSince = if (ended || step == Step.WAIT_FOR_INTERNET) 0 else now() + waitMs; stepJob?.cancel()
        stepJob = scope.launch { when (step) {
            Step.RETRY, Step.REJOIN -> { delay(if (step == Step.RETRY) 800 else 0); load() }
            Step.RELOAD -> { delay(maxOf(1_000, waitMs)); load() }
            Step.LOWER -> { limit = lower; _state.update { it.copy(chosenHeight = null) }; load() }
            Step.BACKUP -> { val next = order.getOrNull(order.indexOf(_state.value.source) + 1); delay(waitMs); if (next != null && _state.value.channel?.sources?.getOrNull(next)?.web != null) { turn(next); return@launch }; if (next != null) { _state.value.channel?.let { opening(it, next) }; _state.update { it.copy(source = next, tried = it.tried + it.source) }; limit = null; _state.value.channel?.let { c -> Diag.log("tv", "${label(c)}: now on link ${next + 1} of ${c.sources.size} (${TvLog.site(c.sources[next])})") }; load() } }
            Step.GIVE_UP, Step.REFUSED -> { val rest = order.drop(order.indexOf(_state.value.source) + 1).firstOrNull { i -> _state.value.channel?.sources?.getOrNull(i)?.web != null }; if (step == Step.GIVE_UP && rest != null) { turn(rest); return@launch }; opens++; session?.close(); mpv?.later { command("stop") }; _state.update { it.copy(buffering = false, playing = false) } }
            Step.WAIT_FOR_INTERNET -> { backJob?.cancel(); backJob = scope.launch { while (!online()) delay(1_000); delay(1_200); if (_state.value.step == Step.WAIT_FOR_INTERNET && _state.value.wantsToPlay) { recovery.online(); _state.update { it.copy(step = recovery.current) }; load() } } }
        } }
    }
    private var backJob: Job? = null

    // ------------------------------------------------------------ what the channel offers
    private class Track(val type: String, val id: Int, val lang: String?, val title: String?, val codec: String?, val selected: Boolean, val default: Boolean, val channels: Int?, val rate: Int?, val fps: Float?, val height: Int?, val width: Int?, val bitrate: Int?, val picture: Boolean)
    private fun readTracks(p: Mpv) { p.later { val t = get("track-list") ?: return@later; val l = runCatching { Json.parseToJsonElement(t).jsonArray.map { it.jsonObject }.map(::track) }.getOrDefault(emptyList()); scope.launch(Dispatchers.Main) { if (p === mpv) tracks(p, l.filter { !it.picture }) } } }
    private fun track(o: JsonObject): Track { 
        fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull
        fun i(k: String) = o[k]?.jsonPrimitive?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }
        fun b(k: String) = o[k]?.jsonPrimitive?.booleanOrNull == true
        return Track(s("type").orEmpty(), i("id") ?: 0, s("lang"), s("title"), s("codec"), b("selected"), b("default"), i("demux-channel-count") ?: i("audio-channels"), i("demux-samplerate"), o["demux-fps"]?.jsonPrimitive?.doubleOrNull?.toFloat(), i("demux-h"), i("demux-w"), i("hls-bitrate") ?: i("demux-bitrate"), b("image") || b("albumart")) }
    private var offered = ""
    private fun tracks(p: Mpv, l: List<Track>) {
        val s = session; val listed = s?.sounds.orEmpty()
        val sounds = l.filter { it.type == "audio" }.mapIndexed { i, t -> val m = listed.filter { it.url != null }.let { x -> x.getOrNull(i).takeIf { x.size == l.count { a -> a.type == "audio" } } ?: x.firstOrNull { it.name == t.title && it.language == t.lang } }
            SoundVersion("a:${t.id}", t.lang, m?.name ?: t.title, 0, t.codec, t.bitrate, m?.channels?.substringBefore('/')?.toIntOrNull() ?: t.channels, t.rate, m?.default ?: t.default, m?.group, "${t.lang}|${t.title}|${m?.group}") }
        val audio = sounds.map { v -> TvTrack(v.id, v.language, v.name, l.any { "a:${it.id}" == v.id && it.selected }, v.surround, v.key) }.groupBy { it.key }.values.map { x -> x.firstOrNull { it.selected } ?: x.first() }
        val text = l.filter { it.type == "sub" }.map { TvTrack("s:${it.id}", it.lang, it.title, it.selected) }; val v = l.firstOrNull { it.type == "video" }
        val heights = s?.versions?.mapNotNull { it.height }?.distinct()?.sortedDescending()?.ifEmpty { null } ?: listOfNotNull(v?.height); _state.update { it.copy(heights = heights, audio = audio, subtitles = text) }
        val pics = s?.versions?.map { TvLog.Picture(it.width, it.height, it.fps, it.bandwidth, it.codecs, it.sound) }?.ifEmpty { null } ?: listOfNotNull(v?.let { TvLog.Picture(it.width, it.height, it.fps, it.bitrate, it.codec, null) })
        TvLog.offers(pics, sounds).let { if (it != offered) { offered = it; Diag.log("tv", "${label(_state.value.channel)}: $it") } }
        if (!soundDone && sounds.size > 1) { val playing = sounds.firstOrNull { x -> l.any { "a:${it.id}" == x.id && it.selected } }; if (playing != null) {
            soundDone = true; val hand = _state.value.channel?.let { repo.memory(it.id).sound }?.let { SoundChoice.byHand(sounds, it) }.orEmpty(); val same = hand.ifEmpty { SoundChoice.sameSound(sounds, playing).ifEmpty { listOf(playing) } }
            SoundChoice.best(same, pics.maxWithOrNull(compareBy({ it.height ?: 0 }, { it.bitrate ?: 0 }))?.soundGroup, 2)?.let { (b, why) -> if (same.size > 1) Diag.log("tv", "${label(_state.value.channel)}: " + TvLog.chosen(pics, sounds, b, why)); if (b.id != playing.id) { p.later { set("aid", b.id.substringAfter(':')) }; later(p) } } } }
        if (!textDone && text.isNotEmpty()) { textDone = true; if (_state.value.channel?.let { repo.memory(it.id).subtitles } == "und" && text.none { it.selected }) text.firstOrNull { it.language == null || it.language == "und" }?.let { x -> p.later { set("sid", x.id.substringAfter(':')) }; later(p) } }
    }

    // ------------------------------------------------------------ once a second
    private var rested = false; private var steady = 0; private var steadyHeight = 0; private var nextLine = 0L; private var played = 0; private var watched = 0L; private var lastSummary: TvLog.Summary? = null; private var troubleAt = 0L
    private fun startTicking() { rested = false; if (ticker?.isActive == true) return; ticker = scope.launch { while (isActive) { runCatching { tick() }.onFailure { Diag.log("tv", "tick: $it") }; if (mpv == null || web.on) break
        if (!_state.value.wantsToPlay && pausedAt > 0 && now() - pausedAt > 60_000) { rested = true; opens++; session?.close(); mpv?.later { command("stop") }; break }; delay(1_000) } } }
    private class Look(val at: Double?, val wait: Boolean, val idle: Boolean, val ahead: Double?, val w: Int, val h: Int, val dw: Int, val dh: Int, val fps: Double?, val seenFps: Double?, val vcodec: String?, val hw: String?, val gamma: String?, val acodec: String?, val ch: Int?, val rate: Int?, val alang: String?, val vbits: Double?, val abits: Double?, val dropped: Int?, val frames: Long)
    private fun tick() {
        val p = mpv ?: return; val s = _state.value; if (s.channel == null) return
        p.later { val dw = number("dwidth")?.toInt() ?: 0; val dh = number("dheight")?.toInt() ?: 0; sized(dw, dh)
            val x = Look(number("time-pos"), yes("paused-for-cache") || yes("seeking"), yes("core-idle"), number("demuxer-cache-duration"), number("width")?.toInt() ?: 0, number("height")?.toInt() ?: 0, dw, dh, number("container-fps"), number("estimated-vf-fps"), get("video-format"), get("hwdec-current"), get("video-params/gamma"), get("audio-codec-name"), number("audio-params/channel-count")?.toInt(), number("audio-params/samplerate")?.toInt(), get("current-tracks/audio/lang"), number("video-bitrate"), number("audio-bitrate"), number("frame-drop-count")?.toInt(), shown)
            scope.launch(Dispatchers.Main) { if (p === mpv) look(x) } }
    }
    private var wireAt = 0L; private var wire = 0L
    private fun look(x: Look) {
        if (web.on) return
        val s = _state.value; val c = s.channel ?: return; val t = now(); session?.ahead = x.ahead ?: 0.0; val going = s.wantsToPlay && wasReady && !x.wait && !x.idle && x.at != null && !s.gaveUp
        if (x.wait && s.playing && s.wantsToPlay && wasReady) { pauses++; pauseTimes.addLast(t); while (pauseTimes.size > 20) pauseTimes.removeFirst() }
        val waiting = s.wantsToPlay && !going && !s.gaveUp; if (waiting) { if (bufferingSince == 0L) bufferingSince = t } else bufferingSince = 0
        val pic = !s.soundOnly && x.dh > 0 && x.frames > 0 && _frame.value != null; if (pic && pictureAt == 0L) { pictureAt = t; Diag.log("tv", "${label(c)}: first picture after ${(t - openedAt) / 100 / 10.0} s") }
        if (going) { recovery.playing(t); if (troubleAt > 0 && recovery.current == null) troubleAt = 0; watched++; played++ } else played = 0
        _state.update { it.copy(playing = going, buffering = waiting, picture = it.picture || pic, videoWidth = if (x.w > 0) x.w else it.videoWidth, videoHeight = if (x.h > 0) x.h else it.videoHeight, step = if (going && !it.gaveUp) recovery.current else it.step) }
        if (session?.measured == true && !Quiet.on) session?.speed?.let { v -> if (t - wireAt > 60_000 && Math.abs(v - wire) > wire / 10) { wireAt = t; wire = v; prefs().edit().putLong("wire", v).apply() } }
        if (freeze.frozen(t, going, ((x.at ?: 0.0) * 1000).toLong(), if (surface > 0 && pic) x.frames.toInt() else null)) trouble(Trouble.FROZEN) else if (waiting && bufferingSince > 0 && t - bufferingSince > STALL_MS && stepJob?.isActive != true) { bufferingSince = t; trouble(Trouble.STALLED) }
        val hdr = when (x.gamma) { "pq" -> "HDR10"; "hlg" -> "HLG"; null -> null; else -> "SDR" }; val hw = x.hw?.let { it != "no" }; val fps = (x.fps?.takeIf { it in 1.0..200.0 } ?: x.seenFps)?.toFloat()?.let(::usualFps); val vs = session?.versions.orEmpty()
        val behindPauses = pauseTimes.count { t - it < 120_000 }; val connection = session?.speed?.takeIf { session?.measured == true }; val need = session?.now?.bandwidth?.toLong(); val ahead = x.ahead?.toInt()
        val (health, reason) = when { s.step == Step.GIVE_UP -> TvStreamInfo.Health.STOPPED to TvStreamInfo.Reason.GAVE_UP; s.refused -> TvStreamInfo.Health.STOPPED to TvStreamInfo.Reason.REFUSED; !s.wantsToPlay -> TvStreamInfo.Health.STOPPED to TvStreamInfo.Reason.PAUSED
            s.step == Step.WAIT_FOR_INTERNET -> TvStreamInfo.Health.CATCHING_UP to TvStreamInfo.Reason.NO_INTERNET; s.step == Step.LOWER -> TvStreamInfo.Health.CATCHING_UP to TvStreamInfo.Reason.SMALLER; s.step == Step.BACKUP -> TvStreamInfo.Health.CATCHING_UP to TvStreamInfo.Reason.OTHER_LINK; s.step != null -> TvStreamInfo.Health.CATCHING_UP to TvStreamInfo.Reason.REJOINING
            waiting -> TvStreamInfo.Health.CATCHING_UP to TvStreamInfo.Reason.LOADING; behindPauses >= 3 -> TvStreamInfo.Health.WEAK to TvStreamInfo.Reason.OFTEN_PAUSED; connection != null && need != null && connection < need -> TvStreamInfo.Health.WEAK to TvStreamInfo.Reason.SLOW_CONNECTION; ahead != null && ahead < 2 && played > 15 -> TvStreamInfo.Health.WEAK to TvStreamInfo.Reason.LOW_BUFFER; else -> TvStreamInfo.Health.STEADY to null }
        val bits = ((x.vbits ?: 0.0) + (x.abits ?: 0.0)).toLong().takeIf { it > 0 } ?: need
        _info.value = TvStreamInfo(x.w.takeIf { it > 0 && !s.soundOnly }, x.h.takeIf { it > 0 && !s.soundOnly }, fps.takeIf { !s.soundOnly }, x.vcodec?.let(::videoName).takeIf { !s.soundOnly }, hw.takeIf { !s.soundOnly }, hdr.takeIf { !s.soundOnly }, vs.count { it.height != null }.coerceAtLeast(1), s.chosenHeight, x.acodec?.let(::audioName), x.ch, x.rate, x.alang, bits, connection, ahead, null, x.dropped, pauses, s.source + 1, c.sources.size, c.sources.getOrNull(s.source)?.url?.let(TvGuide::hostOf), health, reason)
        lastSummary = TvLog.Summary(x.w.takeIf { it > 0 && !s.soundOnly }, x.h.takeIf { it > 0 && !s.soundOnly }, x.vcodec, x.hw, hw, fps, x.seenFps?.toFloat(), hdr, need?.toInt(), x.vbits?.toInt(), x.acodec, "mpv", x.ch, x.rate, null, x.abits?.toInt(), null, ahead, null, connection, x.dropped ?: 0, s.soundOnly)
        if (played >= 10 && t >= nextLine) { nextLine = t + 5 * 60_000L; line(c) }
        val h = x.h; if (going && !s.soundOnly && h > 0 && s.chosenHeight == null) { if (h != steadyHeight) { steadyHeight = h; steady = 0 }; val key = c.sources.getOrNull(s.source)?.let(::linkKey); if (steady == 7) c.sources.getOrNull(s.source)?.let(repo::linkPlayed); if (++steady == 8 && key != null && repo.memory(c.id).seenBy[key] != h) repo.remember(c.id) { m -> m.copy(seenHeight = h, seenBy = (m.seenBy.filterKeys { k -> k.length > 3 } + (key to h))) } } else steady = 0
    }
    private fun line(c: TvChannel) { lastSummary?.let { Diag.log("sum", "TV ${label(c)} | link ${_state.value.source + 1} of ${c.sources.size} | " + TvLog.line(it) + ", ${"%.1f".format(java.util.Locale.ROOT, mpv?.renderMs ?: 0f)} ms a picture") } }
    private fun closed(c: TvChannel) { if (openedAt == 0L) return; if (pictureAt == 0L && web.shown) { openedAt = 0; nextLine = 0; lastSummary = null; offered = ""; return }; if (watched >= 10) line(c); Diag.log("tv", "close: ${label(c)}, watched ${watched / 60} min ${watched % 60} s, first picture ${if (pictureAt > 0) "after ${(pictureAt - openedAt) / 100 / 10.0} s" else "never"}, $pauses pauses to load"); openedAt = 0; nextLine = 0; lastSummary = null; offered = "" }

    companion object {
        const val ACTION_TV = "tv"; private val AGENT = "OnAir/${BuildConfig.VERSION_NAME} (Windows)"; private const val STALL_MS = 14_000L
        private val USUAL = listOf(23.976f, 24f, 25f, 29.97f, 30f, 48f, 50f, 59.94f, 60f)
        fun usualFps(x: Float): Float = USUAL.minBy { kotlin.math.abs(it - x) }.takeIf { kotlin.math.abs(it - x) <= x * 0.012f } ?: (Math.round(x * 10) / 10f)
        fun videoName(c: String) = when { c.startsWith("h264") || c == "avc1" -> "H.264"; c.startsWith("hevc") || c.startsWith("hvc") || c.startsWith("hev") -> "H.265"; c.startsWith("av01") || c == "av1" -> "AV1"; c.startsWith("mpeg2") -> "MPEG-2"; c.startsWith("vp9") || c.startsWith("vp09") -> "VP9"; else -> c.uppercase() }
        fun audioName(c: String) = when (c) { "aac" -> "AAC"; "mp3" -> "MP3"; "mp2" -> "MP2"; "ac3" -> "Dolby Digital"; "eac3" -> "Dolby Digital Plus"; "opus" -> "Opus"; else -> c.uppercase() }
    }
}
/** What a channel may start with, in bits a second: a little under what was [measured] the last time, and never so much that a slower day means waiting. */
internal fun startSpeed(measured: Long): Long = (measured * 3 / 4).coerceIn(600_000, 20_000_000)
