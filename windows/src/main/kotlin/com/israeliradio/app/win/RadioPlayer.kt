package com.israeliradio.app.win

import android.content.Context
import android.net.ConnectivityManager
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import com.israeliradio.app.AppContainer
import com.israeliradio.app.Diag
import com.israeliradio.app.analysis.SoundKind
import com.israeliradio.app.data.FileExtras
import com.israeliradio.app.data.LocalFiles
import com.israeliradio.app.data.Positions
import com.israeliradio.app.data.Quality
import com.israeliradio.app.data.Quiet
import com.israeliradio.app.data.RadioBrowserClient
import com.israeliradio.app.data.Station
import com.israeliradio.app.data.TuneInClient
import com.israeliradio.app.playback.EqualizerEngine
import com.israeliradio.app.playback.Karaoke
import com.israeliradio.app.playback.Leveler
import com.israeliradio.app.playback.ListeningMeter
import com.israeliradio.app.playback.MediaIds
import com.israeliradio.app.playback.NowPlaying
import com.israeliradio.app.playback.NowPlayingTracker
import com.israeliradio.app.playback.PlayReport
import com.israeliradio.app.playback.ServerSays
import com.israeliradio.app.playback.StreamInfo
import com.israeliradio.app.playback.StreamRecorder
import com.israeliradio.app.playback.SwappedStations
import com.israeliradio.app.playback.isHebrewUi
import com.israeliradio.app.playback.isHlsUrl
import com.israeliradio.app.playback.isKanStream
import com.israeliradio.app.playback.stationQueue
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * The radio of the computer's app. It answers the same calls as the phone's player, so the screens are the same, and
 * keeps the phone's rules: which link of a station comes next, how long it is tried, when it gives up, what a refusal means.
 * Everything here on the screen's thread, except the one thread that plays ([pump]).
 */
class RadioPlayer(val context: Context, private val c: AppContainer, private val speaker: Speaker = LineSpeaker()) : MediaController() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, e -> Diag.log("error", "player: $e") })
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<Player.Listener>()
    override fun addListener(l: Player.Listener) { listeners += l }; override fun removeListener(l: Player.Listener) { listeners -= l }
    private fun tell() { val e = Player.Events(); listeners.forEach { it.onEvents(this, e) } }

    // ------------------------------------------------------------ the queue
    private var items: List<MediaItem> = emptyList(); private var index = 0; private var order: List<Int> = emptyList()
    override val mediaItemCount: Int get() = items.size
    override fun getMediaItemAt(i: Int): MediaItem = items[i]
    override val currentMediaItem: MediaItem? get() = items.getOrNull(index)
    override val currentMediaItemIndex: Int get() = index
    override val currentTimeline: Timeline get() = Timeline(items.size, order)
    override val nextMediaItemIndex: Int get() = if (items.isEmpty()) C.INDEX_UNSET else currentTimeline.getNextWindowIndex(index, if (repeatMode == REPEAT_MODE_ALL) REPEAT_MODE_ALL else REPEAT_MODE_OFF, shuffleModeEnabled)
    override val previousMediaItemIndex: Int get() { if (items.isEmpty()) return C.INDEX_UNSET; val o = if (shuffleModeEnabled) order else items.indices.toList(); val at = o.indexOf(index); return if (at > 0) o[at - 1] else if (repeatMode == REPEAT_MODE_ALL && items.size > 1) o.last() else C.INDEX_UNSET }
    override var shuffleModeEnabled: Boolean = false
        set(v) { if (field == v) return; field = v; forgetNext(); order = if (v) listOf(index) + (items.indices - index).shuffled() else items.indices.toList(); applyFileGain(); tell() }
    override var repeatMode: Int = REPEAT_MODE_OFF; set(v) { if (field != v) { field = v; forgetNext(); tell() } }
    private var meta = MediaMetadata()
    override val mediaMetadata: MediaMetadata get() = meta
    private fun currentStation(): Station? = currentMediaItem?.mediaId?.let { c.registry[it] }

    // ------------------------------------------------------------ the sound
    private val leveler = Leveler(); private val eqEngine = EqualizerEngine(); private val chain = SoundChain(c.audioTap, c.karaoke, eqEngine, leveler, speaker)
    private val feedNow = java.util.concurrent.atomic.AtomicReference<Feed?>(); private var feed: Feed? get() = feedNow.get(); set(v) { feedNow.set(v) }
    @Volatile private var after: Pair<Int, Feed>? = null
    private var wants = false; private var state = STATE_IDLE; private var error: PlaybackException? = null
    @Volatile private var going = false; @Volatile private var sounding = false; @Volatile private var place = 0L; @Volatile private var speed = 1f
    override val playbackState: Int get() = state; override val playerError: PlaybackException? get() = error; override val isPlaying: Boolean get() = wants && state == STATE_READY
    override val currentPosition: Long get() = if (feed == null) startAt else (place - (speaker.behind * speed).toLong()).coerceAtLeast(0)
    override val duration: Long get() = feed?.durationMs?.takeIf { it > 0 && currentStation()?.isOnDemand == true } ?: C.TIME_UNSET
    private var startAt = 0L
    /** Set by hand, kept for the next time. */
    var volume: Float = context.getSharedPreferences("window", Context.MODE_PRIVATE).getFloat("volume", 1f); set(v) { field = v.coerceIn(0f, 1f); muted = false; setVolume(); context.getSharedPreferences("window", Context.MODE_PRIVATE).edit().putFloat("volume", field).apply(); tell() }
    var muted: Boolean = false; set(v) { field = v; setVolume(); tell() }
    private var fileGain = 1f; @Volatile private var fade = 1f
    /** (Heard as it should be: half way feels half as loud.) */
    private fun setVolume() { chain.volume = if (muted) 0f else volume * volume * fileGain * fade }

    private val pump = Thread({
        var mine: Feed? = null; var rate = 0; var ch = 0; var tempo: Tempo? = null; var tempoAt = 1f; var held = false
        while (true) try {
            val f = feed
            if (f !== mine) { mine = f; if (joined) joined = false else { speaker.drop(); rate = 0 }; tempo = null; sounding = false }
            if (f == null || !going) { if (!held) { speaker.hold(); held = true }; sounding = false; Thread.sleep(15); continue }
            if (held) { held = false; speaker.go() }
            if (dropNow) { dropNow = false; speaker.drop(); rate = 0; tempo = null }
            if (!f.enough()) {
                // The next song follows without a breath between them: it stands ready, and the screen is told afterwards.
                val nx = after; if (f.ended && f.empty && f.error == null && nx != null && nx.second.error == null && nx.second.enough() && feedNow.compareAndSet(f, nx.second)) { mine = nx.second; sounding = true; scope.launch(Dispatchers.Main) { followed(f, nx) }; continue }
                if (f.ended && f.empty) { if (sounding || rate != 0) { chain.end(); speaker.finish(); rate = 0; sounding = false }; if (f === feed) ended(f); Thread.sleep(20); continue }
                if (sounding) { sounding = false; f.dry(); dry(f) }; Thread.sleep(10); continue
            }
            if (!sounding) { sounding = true; if (f === feed) ready(f) }
            f.take { x, r, k, at ->
                if (f !== feed || !going) return@take
                if (r != rate || k != ch) { if (rate != 0) { chain.end(); speaker.finish() }; chain.begin(r, k, soft = rate == 0); rate = r; ch = k; tempo = null }
                if (speed != 1f) { if (tempo == null || tempoAt != speed) { tempo = Tempo(r, k, speed); tempoAt = speed }; val y = tempo!!.put(x, x.size); place = at; if (y.isNotEmpty()) chain.put(y) }
                else { var i = 0; val step = r / 50 * k; while (i < x.size && f === feed && going) { val n = minOf(step, x.size - i); place = at + i * 1000L / (r * k); chain.put(if (i == 0 && n == x.size) x else x.copyOfRange(i, i + n)); i += n } }
            }
        } catch (e: InterruptedException) { return@Thread } catch (e: Throwable) { Diag.log("error", "sound: $e"); Thread.sleep(200) }
    }, "sound").apply { isDaemon = true; priority = Thread.MAX_PRIORITY }
    @Volatile private var dropNow = false; @Volatile private var joined = false
    private fun main(f: Feed, what: () -> Unit) { scope.launch(Dispatchers.Main) { if (f === feed) what() } }
    private fun ready(f: Feed) = main(f) { if (state != STATE_READY) { state = STATE_READY; error = null; onReady(); tell() } }
    private fun dry(f: Feed) = main(f) { if (state == STATE_READY && wants) { state = STATE_BUFFERING; if (currentStation()?.isOnDemand != true) onRebuffer(); tell() } }
    private var toldEnd: Feed? = null
    private fun ended(f: Feed) { if (toldEnd === f) return; toldEnd = f; main(f) { val e = f.error; if (e != null) onFailed(e) else onEnded() } }

    // ------------------------------------------------------------ links
    private class StreamState(var candidates: List<String>, var index: Int = 0, var round: Int = 0, var failingSince: Long = 0L, var low: Boolean = false, var lowSince: Long = 0L)
    private val streams = HashMap<String, StreamState>(); private val resolver = c.resolver
    private var retryJob: Job? = null; private val rebuffers = ArrayDeque<Long>(); private var ignoreRebufferUntil = 0L
    private var pausedAt = 0L; private var lastItemId: String? = null; private var lastRecordedId: String? = null; private var wasReady = false
    private var sessionDropouts = 0; private var sessionReconnects = 0; private var playingSince: Long? = null; private var currentUri: String? = null
    private var opening: Job? = null; private var openSeq = 0; private var qualityWaits: String? = null
    private fun candidatesFor(st: Station, q: Quality, forceLow: Boolean = false): List<String> = if ((q == Quality.DATA_SAVER || forceLow) && st.lowStreams.isNotEmpty()) (st.lowStreams + st.streams).distinct() else (st.streams + st.lowStreams).distinct()
    private fun streamState(st: Station): StreamState {
        val q = c.user.quality.value; val other = currentMediaItem?.mediaId != st.id
        streams[st.id]?.let { if (other && (it.low && System.currentTimeMillis() - it.lowSince > 30 * 60_000L || it.candidates.toSet() != candidatesFor(st, q).toSet())) streams.remove(st.id) }
        return streams.getOrPut(st.id) { val l = candidatesFor(st, q); StreamState(if (q == Quality.DATA_SAVER) l else c.streamMemory.order(st.id, l)) }
    }
    private fun optionsFor(link: String): Map<String, String> = if (!link.startsWith("http")) mapOf("protocol_whitelist" to "file,crypto,data") else mapOf(
        "user_agent" to c.userAgent, "rw_timeout" to "12000000", "timeout" to "12000000", "protocol_whitelist" to "http,https,tcp,tls,crypto,data,hls", "live_start_index" to (if (isKanStream(link)) "-6" else "-3"), "probesize" to "200000", "analyzeduration" to "1500000", "reconnect" to "0", "http_persistent" to "1")

    /** Opens what is chosen now, from [at]. */
    private fun open(at: Long = 0L, soft: Boolean = true) {
        val st = currentStation() ?: return; val id = st.id; opening?.cancel(); retryJob?.cancel(); val seq = ++openSeq; startAt = at; place = at
        val s = if (st.isOnDemand) null else streamState(st)
        state = STATE_BUFFERING; error = null; feed?.close(); feed = null; after?.second?.close(); after = null; joined = false; fade = 1f; setVolume(); tell()
        opening = scope.launch {
            val link = if (s == null) st.streams.firstOrNull().orEmpty() else resolver.resolve(s.candidates.getOrNull(s.index.coerceIn(0, (s.candidates.size - 1).coerceAtLeast(0))) ?: return@launch)
            if (seq != openSeq || currentMediaItem?.mediaId != id) return@launch
            currentUri = link; Diag.log("play", if (Positions.isOwn(id)) "a file of yours (#${id.hashCode().toUInt().toString(16)})" else "$id ${Diag.safeUrl(link)}")
            start(make(st, link), at)
        }
    }
    private fun make(st: Station, link: String): Feed {
        lateinit var f: Feed; val slow = isKanStream(link)
        f = Feed(AvInput.linkOf(link), !st.isOnDemand, optionsFor(link), if (st.isOnDemand) 250 else if (slow) 7_000 else 1_500, if (st.isOnDemand) 400 else 5_000, if (st.isOnDemand) 30_000 else 90_000) { scope.launch(Dispatchers.Main) { onFeed(f) } }
        return f
    }
    private fun start(f: Feed, at: Long) { feed = f; toldEnd = null; if (currentStation()?.isOnDemand != true) f.title = { t -> scope.launch { if (f === feed) tracker.onStreamTitle(t) } }; f.start(at); going = wants; tell() }
    private fun onFeed(f: Feed) {
        if (f !== feed) return
        // (What is in hand is still played; the trouble comes after it.)
        f.error?.let { if (f.empty || !going) onFailed(it); return }
        if (f.facts != null && c.fileExtras.value?.fileId != currentStation()?.id) currentStation()?.takeIf { it.kind == LocalFiles.KIND }?.let { c.fileExtras.value = extras(it.id, f.tags); applyFileGain() }
        tell()
    }
    private fun extras(id: String, t: Map<String, String>) = FileExtras(id, FileExtras.gain(t["replaygain_track_gain"]), FileExtras.gain(t["replaygain_album_gain"]), t["lyrics"] ?: t.entries.firstOrNull { it.key.startsWith("lyrics") || it.key.startsWith("uslt") }?.value ?: t["syncedlyrics"] ?: t["unsyncedlyrics"])

    // ------------------------------------------------------------ what the screens ask for
    override fun prepare() { if (items.isNotEmpty() && (feed == null && opening?.isActive != true || error != null)) open(startAt) }
    override fun stop() { wants = false; going = false; opening?.cancel(); feed?.close(); feed = null; state = STATE_IDLE; error = null; onWants(false); tell() }
    override fun clearMediaItems() { items = emptyList(); index = 0; order = emptyList(); feed?.close(); feed = null; state = STATE_IDLE; changedItem(); tell() }
    override var playWhenReady: Boolean get() = wants
        set(v) {
            if (wants == v) return; wants = v
            if (v) { onWants(true); going = true } else { onWants(false); fadeOut() }
            tell()
        }
    private var fading: Job? = null
    /** Sound ends softly, within a tenth of a second. */
    private fun fadeOut() { fading?.cancel(); fading = scope.launch { fade = 0f; setVolume(); delay(190); if (!wants) going = false; fade = 1f; setVolume() } }
    override fun setMediaItems(items: List<MediaItem>, start: Int, at: Long) {
        val seq = ++askSeq
        scope.launch {
            val first = items.getOrNull(start.coerceIn(0, (items.size - 1).coerceAtLeast(0))) ?: return@launch
            val exact = first.requestMetadata.extras?.getBoolean(MediaIds.EXACT) == true
            if (items.size > 1 || exact) { items.forEach { i -> resolveStation(i.mediaId) }; if (seq != askSeq) return@launch; c.positions.awaitLoaded(); queue(items, start.coerceIn(0, items.lastIndex), if (at == C.TIME_UNSET) c.positions.startOf(first.mediaId) else at); return@launch }
            val st = resolveStation(first.mediaId) ?: return@launch; val from = first.requestMetadata.extras?.getStringArray(MediaIds.FROM)?.toList().orEmpty()
            val (list, i, pos) = playlistFor(st, from.mapNotNull { c.registry[it] }); if (seq != askSeq) return@launch; queue(list.map { MediaItem.Builder().setMediaId(it.id).build() }, i, if (at == C.TIME_UNSET) pos else at)
        }
    }
    private var askSeq = 0
    private fun queue(l: List<MediaItem>, i: Int, at: Long) { items = l; index = i; order = if (shuffleModeEnabled) listOf(i) + (l.indices - i).shuffled() else l.indices.toList(); wake("played"); changedItem(); open(at); if (wants) going = true }
    override fun seekTo(ms: Long) { val f = feed ?: return; if (currentStation()?.isOnDemand != true) return; val to = ms.coerceIn(0, duration.takeIf { it > 0 } ?: Long.MAX_VALUE); if (f.error != null) { open(to); return }; toldEnd = null; forgetNext(); state = STATE_BUFFERING; f.seek(to); place = to; dropNow = true; sounding = false; tell() }
    override fun seekTo(i: Int, ms: Long) { if (i !in items.indices) return; if (i == index && ms != C.TIME_UNSET && feed != null) { seekTo(ms); return }; index = i; changedItem(); scope.launch { open(if (ms == C.TIME_UNSET) 0 else ms) } }
    override fun seekToNextMediaItem() { val n = nextMediaItemIndex; if (n != C.INDEX_UNSET && n != index) seekTo(n, 0) }
    override fun seekToPreviousMediaItem() { val st = currentStation(); if (st?.isOnDemand == true && currentPosition > 4_000) { seekTo(0); return }; val p = previousMediaItemIndex; if (p != C.INDEX_UNSET && p != index) seekTo(p, 0) }
    override fun setPlaybackSpeed(s: Float) { speed = s.coerceIn(.5f, 3f) }

    private suspend fun resolveStation(id: String): Station? = c.registry[id]
        ?: (if (id.startsWith("rec:")) runCatching { c.recorder.list() }.getOrNull()?.firstOrNull { "rec:" + it.uri.toString() == id }?.let { StreamRecorder.toStation(it) }?.also { c.registry.remember(it) } else null)
        ?: (if (id.startsWith(LocalFiles.PREFIX)) { c.localFiles.load(); c.localFiles.byId(id)?.toStation()?.also { c.registry.remember(it) } } else null)
        ?: c.user.current().let { s -> (s.favorites + s.recents + s.myStreams).firstOrNull { it.id == id } }?.also { c.registry.remember(it) } ?: c.directory.resolve(id)
    private suspend fun playlistFor(st: Station, from: List<Station>): Triple<List<Station>, Int, Long> {
        c.registry.remember(st)
        if (st.kind == LocalFiles.KIND) { c.localFiles.load(); c.positions.awaitLoaded(); val lf = c.localFiles.byId(st.id); val l = lf?.let { c.localFiles.sameFolder(it) }?.takeIf { it.isNotEmpty() }?.let { all -> LocalFiles.window(all.size, all.indexOfFirst { it.id == lf.id }.coerceAtLeast(0)).let { all.slice(it) } }?.map { it.toStation() } ?: listOf(st); l.forEach { c.registry.remember(it) }; return Triple(l, l.indexOfFirst { it.id == st.id }.coerceAtLeast(0), c.positions.startOf(st.id)) }
        if (st.isOnDemand) { c.positions.awaitLoaded(); return Triple(listOf(st), 0, c.positions.startOf(st.id)) }
        val favs = c.user.current().favorites; val l = stationQueue(st, favs, from); favoritesQueued = l === favs || l.drop(1) == favs; l.forEach { c.registry.remember(it) }
        if (!Quiet.on) context.getSharedPreferences("stations", Context.MODE_PRIVATE).edit().putString("queue", if (favoritesQueued) null else runCatching { json.encodeToString(QUEUE, l) }.getOrNull()).apply()
        return Triple(l, l.indexOfFirst { it.id == st.id }.coerceAtLeast(0), 0L)
    }
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private var favoritesQueued = false; private var queuedFavorites: List<String>? = null
    private fun requeue(f: List<Station>) { val cur = currentStation() ?: return; if (!favoritesQueued || cur.isOnDemand) return; val at = f.indexOfFirst { it.id == cur.id }; val l = if (at >= 0) f else listOf(cur) + f; l.forEach { c.registry.remember(it) }; items = l.map { MediaItem.Builder().setMediaId(it.id).build() }; index = at.coerceAtLeast(0); order = items.indices.toList(); goRound(cur); tell() }
    private fun goRound(st: Station) { repeatMode = if (!st.isOnDemand && items.size > 1) REPEAT_MODE_ALL else REPEAT_MODE_OFF }

    // ------------------------------------------------------------ what happens meanwhile
    private val identifier = com.israeliradio.app.songid.SongIdentifier(c.audioTap, com.israeliradio.app.songid.ShazamClient(c.http, c.userAgent)).also { c.songIdentifier = it }
    private val tracker = NowPlayingTracker(scope, c.schedules, c.songs, c.history, identifier = identifier, idMode = { c.user.songIdMode.value }, playing = { isPlaying }) { np -> applyNowPlaying(np) }
    private val meter = ListeningMeter { h -> c.appScope.launch { runCatching { c.listening.add(h) } } }; private val playReport = PlayReport()
    private var lastOnDemand: Triple<String, Long, Long>? = null; private var lastLoggedSong: String? = null; private var fileNoted: String? = null; private var idleJob: Job? = null

    private fun fileLink(st: Station?): String? = st?.takeIf { it.kind == LocalFiles.KIND }?.streams?.firstOrNull()
    private fun followSongs(st: Station) = !st.isOnDemand || st.kind == LocalFiles.KIND
    private fun trackSongs(st: Station) { if (st.kind == LocalFiles.KIND) { val uri = st.streams.firstOrNull() ?: return; tracker.startFile(st) { withContext(Dispatchers.IO) { com.israeliradio.app.data.FileTags.read(context, uri) } } } else tracker.start(st) }

    private fun changedItem() {
        val id = currentMediaItem?.mediaId; if (id == lastItemId) return; val prev = lastItemId
        lastOnDemand?.takeIf { it.first != id }?.let { (i, p, d) -> if (p > 1_000) c.appScope.launch { c.positions.save(i, p, d) }; lastOnDemand = null }
        lastItemId = id; rebuffers.clear(); wasReady = false; sessionDropouts = 0; sessionReconnects = 0; playingSince = null; currentUri = null
        if (!(prev?.startsWith(LocalFiles.PREFIX) == true && id?.startsWith(LocalFiles.PREFIX) == true)) leveler.reset()
        c.fileExtras.value = null; applyFileGain(); c.nowPlaying.value = null
        val st = currentStation(); meta = MediaMetadata(title = st?.displayName(isHebrewUi(context)), artist = st?.show)
        runCatching { c.music.setSong(id, null, fileLink(st)); c.music.setPlaying(false) }
        if (st != null && st.kind != LocalFiles.KIND) { shuffleModeEnabled = false; goRound(st) } else if (prev != null && !prev.startsWith(LocalFiles.PREFIX)) repeatMode = REPEAT_MODE_OFF
        speed = if (st?.kind == "recording") c.positions.speed.value else 1f
        if (st != null && wants && followSongs(st)) trackSongs(st) else tracker.stop()
    }
    private fun onWants(on: Boolean) {
        val st = currentStation()
        if (on) {
            wake("playback"); c.stopTvForRadio(); c.playbackGaveUp.value = null; idleJob?.cancel()
            val long = pausedAt > 0 && System.currentTimeMillis() - pausedAt > 30_000L; pausedAt = 0
            if (st != null && followSongs(st)) trackSongs(st)
            if (items.isNotEmpty() && (error != null || feed == null && opening?.isActive != true || long && st?.isOnDemand != true)) open(if (st?.isOnDemand == true) currentPosition else 0)
            else if (st != null && qualityWaits != null && st.id == qualityWaits) retune(st)
            qualityWaits = null; Diag.event(context, "playing ${st?.id?.let { if (Positions.isOwn(it)) "a file of yours" else it } ?: ""}")
            runCatching { c.music.setPlaying(isPlaying && (st?.kind == null || st.kind == LocalFiles.KIND)) }
        } else {
            pausedAt = System.currentTimeMillis(); tracker.stop(); retryJob?.cancel(); Diag.event(context, "paused"); saveProgress(); runCatching { c.music.setPlaying(false) }
            // A station nobody hears isn't kept loading for ever.
            idleJob?.cancel(); idleJob = scope.launch { delay(60_000); if (!wants && currentStation()?.isOnDemand != true) { feed?.close(); feed = null; state = STATE_IDLE; tell() } }
        }
    }
    private fun saveProgress() { lastOnDemand?.let { (i, p, d) -> if (p > 1_000) c.appScope.launch { c.positions.save(i, p, d) } } }
    private fun onReady() {
        wasReady = true; c.playbackGaveUp.value = null; if (playingSince == null) playingSince = System.currentTimeMillis(); val st = currentStation() ?: return
        runCatching { c.music.setPlaying(st.kind == null || st.kind == LocalFiles.KIND) }
        if (st.isOnDemand) return
        val s = streamState(st).apply { failingSince = 0L; round = 0 }; s.candidates.getOrNull(s.index)?.takeIf { it in st.streams }?.let { c.streamMemory.remember(st.id, it) }
        if (lastRecordedId != st.id && !Quiet.on) { lastRecordedId = st.id; scope.launch { c.user.addRecent(st) }; c.appScope.launch { c.radioBrowser.reportClick(st.id) } }
        c.appScope.launch { runCatching { c.warmer.warm(c.user.current().favorites) } }
    }
    private fun onEnded() {
        val st = currentStation() ?: return
        if (!st.isOnDemand) { if (wants) liveEnded(st); return }
        val d = duration.takeIf { it > 0 } ?: 0L; c.appScope.launch { c.positions.save(st.id, d, d) }; lastOnDemand = null
        if (repeatMode == REPEAT_MODE_ONE) { open(0); return }
        val n = nextMediaItemIndex; if (n == C.INDEX_UNSET) { state = STATE_ENDED; wants = false; going = false; tracker.stop(); startAt = 0; feed?.close(); feed = null; tell(); return }
        val ready = after?.takeIf { it.first == n }?.second
        if (ready != null && ready.error == null) { index = n; changedItem(); startAt = 0; place = 0; feed?.close(); joined = true; feed = ready; toldEnd = null; after = null; state = STATE_BUFFERING; currentUri = currentStation()?.streams?.firstOrNull(); onFeed(ready); tell() } else seekTo(n, 0)
    }
    private fun followed(old: Feed, nx: Pair<Int, Feed>) {
        if (feed !== nx.second || index == nx.first) { old.close(); return }; currentStation()?.let { st -> val d = old.durationMs; c.appScope.launch { c.positions.save(st.id, d, d) } }; lastOnDemand = null
        index = nx.first; changedItem(); startAt = 0; old.close(); toldEnd = null; after = null; currentUri = currentStation()?.streams?.firstOrNull(); onFeed(nx.second); runCatching { c.music.setPlaying(isPlaying) }; tell()
    }
    /** (Unless it plays already, and the screen just hasn't heard of it.) */
    private fun forgetNext() { val n = after ?: return; if (n.second === feed) return; n.second.close(); after = null }
    /** The file after this one is opened shortly before its turn: albums play through without a gap. */
    private fun lookAhead() {
        val f = feed ?: return; if (!wants || state != STATE_READY || currentStation()?.kind != LocalFiles.KIND || repeatMode == REPEAT_MODE_ONE) return
        val left = duration - currentPosition; val n = nextMediaItemIndex; if (n == C.INDEX_UNSET || !f.ended || left > 12_000) return
        if (after?.first == n) return; after?.second?.close(); val st = c.registry[items[n].mediaId] ?: return; val link = st.streams.firstOrNull() ?: return; after = n to make(st, link).start()
    }
    private val endedAt = ArrayDeque<Long>(); private var endedFor: String? = null
    private fun liveEnded(st: Station) {
        val now = System.currentTimeMillis(); if (endedFor != st.id) { endedAt.clear(); endedFor = st.id }; endedAt.addLast(now); while (endedAt.isNotEmpty() && now - endedAt.first() > 60_000L) endedAt.removeFirst()
        if (endedAt.size >= 3) { endedAt.clear(); wasReady = false; Diag.log("stream", "${st.id} keeps ending; trying another link"); onFailed(java.io.IOException("stream keeps ending")); return }
        Diag.log("stream", "${st.id} ended by the server; reconnecting"); open()
    }
    private var sameLink = 0
    private fun onFailed(e: Exception) {
        val st = currentStation() ?: return; val a = e as? AvException
        val code = when { a?.http != null -> PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS; a?.noConnection == true -> PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED; else -> PlaybackException.ERROR_CODE_IO_UNSPECIFIED }
        Diag.log("error", "${if (Positions.isOwn(st.id)) "a file of yours" else st.id}: ${if (Positions.isOwn(st.id)) "can't be opened ($code)" else e.message ?: ""} ${Diag.safeUrl(currentUri)}")
        if (st.isOnDemand) startAt = currentPosition; feed?.close(); feed = null; error = PlaybackException(e.message, code); state = STATE_IDLE; runCatching { c.music.setPlaying(false) }; tell()
        if (st.isOnDemand) { if (st.kind == LocalFiles.KIND && wants) { c.appScope.launch { c.localFiles.markLost(setOf(st.id)) }; val n = nextMediaItemIndex; if (n != C.INDEX_UNSET && n > index) { scope.launch { delay(1_200); if (error != null && currentStation()?.id == st.id) seekTo(n, 0) } } }; return }
        if (!wants) return
        val s = streamState(st); val now = System.currentTimeMillis(); if (s.failingSince == 0L) s.failingSince = now
        if (now - s.failingSince > 10 * 60_000L) { s.failingSince = 0L; s.round = 0; Diag.log("stream", "${st.id}: giving up after 10 minutes of failures"); c.playbackGaveUp.value = st.id; playWhenReady = false; return }
        val seq = ++openSeq
        retryJob = scope.launch {
            // A link that has played gets one more chance at once; a dead or refused one doesn't.
            if (wasReady && a?.http == null && sameLink++ < 1) { delay(700); if (seq == openSeq && wants) { wasReady = false; sessionReconnects++; open() }; return@launch }
            sameLink = 0; var next = s.index + 1
            if (next >= s.candidates.size) { next = 0; s.round++; if (s.round == 1 && st.id.startsWith(RadioBrowserClient.PREFIX)) refreshDirectoryStation(st); delay(listOf(2_000L, 5_000L, 10_000L, 20_000L, 30_000L)[(s.round - 1).coerceIn(0, 4)]) }
            s.candidates.getOrNull(s.index)?.let { resolver.forget(it) }; if (seq == openSeq && wants && currentMediaItem?.mediaId == st.id) switchStream(st, next)
        }
    }
    private fun switchStream(st: Station, i: Int, failover: Boolean = true) { if (failover) sessionReconnects++; val s = streamState(st); s.index = i.coerceIn(0, (s.candidates.size - 1).coerceAtLeast(0)); if (currentMediaItem?.mediaId != st.id) return; wasReady = false; Diag.log("stream", "${st.id}: link #${s.index + 1}/${s.candidates.size}"); open() }
    private suspend fun refreshDirectoryStation(st: Station) {
        val fresh = runCatching { c.radioBrowser.byUuid(st.id.removePrefix(RadioBrowserClient.PREFIX)) }.getOrNull() ?: return; if (fresh.streams.isEmpty() || fresh.streams == st.streams) return
        Diag.log("stream", "${st.id}: the directory has new links; using them"); val u = st.copy(streams = fresh.streams, lowStreams = fresh.lowStreams); c.registry.remember(u); runCatching { c.user.replaceStation(u) }; streams[st.id] = StreamState(candidatesFor(u, c.user.quality.value))
    }
    /** The connection is back, or the computer woke up. */
    fun retryNow() { val st = currentStation() ?: return; if (!wants || st.isOnDemand) return; if (error != null) { retryJob?.cancel(); switchStream(st, streamState(st).index) } }
    fun wokeUp() { if (wants && currentStation()?.isOnDemand == false) { Diag.log("play", "the computer was asleep: connecting again"); scope.launch { delay(2_000); open() } } }
    private fun applyQuality() { val st = currentStation(); streams.clear(); qualityWaits = st?.id?.takeIf { !wants && !st.isOnDemand }; if (st != null && wants) retune(st) }
    private fun retune(st: Station) { if (st.isOnDemand) return; val s = streamState(st); val now = currentUri ?: return; val first = s.candidates.firstOrNull() ?: return; if (first != now) scope.launch { val r = runCatching { resolver.resolve(first) }.getOrNull(); if (r != null && r != now && currentStation()?.id == st.id) switchStream(st, 0, failover = false) } }
    private fun onRebuffer() {
        if (System.currentTimeMillis() < ignoreRebufferUntil) return; sessionDropouts++; Diag.log("stream", "${currentStation()?.id}: buffering (dropout #$sessionDropouts)"); val now = System.currentTimeMillis(); rebuffers.addLast(now); while (rebuffers.isNotEmpty() && now - rebuffers.first() > 4 * 60_000L) rebuffers.removeFirst()
        if (rebuffers.size < 3 || c.user.quality.value != Quality.AUTO) return; val st = currentStation() ?: return; val s = streamState(st); if (s.low || st.lowStreams.isEmpty()) return
        s.low = true; s.lowSince = now; s.candidates = candidatesFor(st, Quality.AUTO, forceLow = true); rebuffers.clear(); switchStream(st, 0)
    }
    private fun applyFileGain() {
        val x = c.fileExtras.value?.takeIf { it.fileId == currentStation()?.id }; val db = if (shuffleModeEnabled) x?.trackGain ?: x?.albumGain else x?.albumGain ?: x?.trackGain; val on = c.user.leveler.value
        fileGain = if (db != null && on) Math.pow(10.0, db.coerceAtMost(0f) / 20.0).toFloat() else 1f; leveler.enabled = on && db == null; setVolume()
    }
    private fun applyNowPlaying(np: NowPlaying) {
        if (currentMediaItem?.mediaId != np.stationId) return; val st = c.registry[np.stationId] ?: return; c.nowPlaying.value = np; val s = np.song
        val key = if (s != null) "${np.stationId}|${s.key}|${s.complete}|${s.year}" else "${np.stationId}||${np.program}"
        if (key != lastLoggedSong) { lastLoggedSong = key; Diag.log("song", if (st.kind == LocalFiles.KIND) "a file of yours: ${if (s == null) "no song" else "[${s.identifiedBy ?: "file"}]"}" else if (s == null) "${np.stationId}: no song (program: ${np.program ?: "-"})" else "${np.stationId}: [${s.identifiedBy ?: "station"}] ${s.artist} – ${s.title} | album=${s.album ?: "-"} ${s.year ?: ""}${if (s.complete) " | done" else ""}") }
        val he = com.israeliradio.app.songinfo.songInHebrew(c.user.songLanguage.value, s, isHebrewUi(context)); val name = st.displayName(isHebrewUi(context))
        meta = MediaMetadata(title = s?.displayTitle(he) ?: np.program ?: name, artist = s?.displayArtist(he) ?: name.takeIf { np.program != null }); tell()
    }
    private fun info(st: Station): StreamInfo {
        val f = feed; val h = f?.headers.orEmpty(); val x = f?.facts; val s = streams[st.id]; val link = s?.candidates?.getOrNull(s.index); val uri = currentUri.orEmpty(); val dir = st.bitrate.takeIf { it > 0 && (link == null || link in st.streams) }
        val format = when (x?.codec) { null -> null; "aac" -> if (x.profile?.contains("HE") == true) x.profile.replace("HE-AACv2", "HE-AAC v2") else "AAC"; "mp3" -> "MP3"; "opus" -> "Opus"; "vorbis" -> "Ogg Vorbis"; "flac" -> "FLAC"; else -> x.codec.uppercase() }
        return StreamInfo(st.id, format ?: st.codec?.uppercase(), ServerSays.announcedKbps(h) ?: x?.bitrate?.takeIf { it > 0 }?.div(1000)?.toInt() ?: Regex("[?&]bitrate=(\\d{4,7})").find(uri)?.groupValues?.get(1)?.toIntOrNull()?.div(1000) ?: dir,
            f?.measuredKbps(), x?.rate?.takeIf { it > 0 }, x?.channels?.takeIf { it > 0 }, c.audioTap.stereoSideDb, if (uri.isBlank()) null else if (isHlsUrl(uri) || uri.contains(".m3u8")) "HLS" else "Continuous", ServerSays.serverName(h), runCatching { java.net.URI(uri).host }.getOrNull(),
            (s?.index ?: 0) + 1, s?.candidates?.size ?: st.streams.size, link != null && link in st.lowStreams && link !in st.streams, f?.aheadMs?.div(1000)?.takeIf { playingSince != null }, playingSince, sessionDropouts, sessionReconnects, f?.bytes ?: 0,
            h["icy-name"]?.takeIf { it.isNotEmpty() && it != "-" }, h["icy-genre"]?.takeIf { it.isNotEmpty() && it != "-" }, h["icy-description"]?.takeIf { it.isNotEmpty() && it != "-" })
    }

    private var awake = false
    private fun wake(who: String) {
        if (awake) return; awake = true; Diag.log("play", "player in use: $who"); c.wake(); runCatching { c.music.start() }.onFailure { Diag.log("music", "not started: $it") }
        scope.launch { var last = android.os.SystemClock.elapsedRealtime(); var n = 0; while (true) { delay(500); runCatching {
            val st = currentStation(); if (st?.isOnDemand == true && feed != null) { lastOnDemand = Triple(st.id, currentPosition, duration.takeIf { it > 0 } ?: 0L); lookAhead() }
            if (++n % 4 != 0) return@runCatching; val t = android.os.SystemClock.elapsedRealtime(); meter.tick(c.nowPlaying.value, isPlaying, c.music.state.value, (t - last) / 1000f); last = t
            c.playingUri.value = if (st != null && !st.isOnDemand) currentUri?.let { st.id to it } else null; if (st?.isOnDemand == true && isPlaying && n % 120 == 0) saveProgress()
            val i = if (isPlaying || c.streamInfo.subscriptionCount.value > 0) st?.takeIf { !it.isOnDemand }?.let { info(it) } else c.streamInfo.value?.takeIf { it.stationId == st?.id }; c.streamInfo.value = i; playReport.tick(t, i, st?.name.orEmpty(), isPlaying)
        } } }
        c.appScope.launch { runCatching { c.warmer.warm(c.user.current().favorites) } }
    }

    init {
        setVolume(); pump.start(); tracker.swapped = SwappedStations(context.getSharedPreferences("stations", Context.MODE_PRIVATE))
        c.refreshNowPlaying = { tracker.manualRefresh() }; c.pausePlayer = { pause() }; c.radioWantsToPlay = { wants }; c.queue = { items.map { it.mediaId } }
        scope.launch { c.user.quality.collect { applyQuality() } }; scope.launch { c.user.leveler.collect { applyFileGain() } }
        scope.launch { c.karaoke.phase.collectLatest { p -> if (p == Karaoke.Phase.WAITING || p == Karaoke.Phase.OFF) ignoreRebufferUntil = maxOf(ignoreRebufferUntil, System.currentTimeMillis() + 20_000L); if (p == Karaoke.Phase.WAITING) { var n = 0; while (n++ < 60 && !(isPlaying && (feed?.aheadMs ?: 0) >= 3_500)) delay(250); c.karaoke.go() } } }
        scope.launch { combine(c.outputs.output, c.user.eq, c.user.eqOutputs) { o, base, own -> own[o.key] ?: base }.distinctUntilChanged().collect { eqEngine.set(it.enabled, it.gains) } }
        scope.launch { c.user.state.map { s -> s.favorites.map { it.id } }.distinctUntilChanged().collect { f -> if (queuedFavorites != null && queuedFavorites != f) requeue(c.user.state.value.favorites); queuedFavorites = f } }
        scope.launch { c.user.songIdMode.collect { tracker.refresh() } }; scope.launch { c.user.songLanguage.collect { tracker.current?.let { applyNowPlaying(it) } } }
        runCatching {
            scope.launch { c.user.musicInsightsSaved.collect { c.music.setEnabled(it) } }; scope.launch { c.nowPlaying.collect { np -> c.music.setSong(np?.stationId ?: currentStation()?.id, np?.song?.key, fileLink(currentStation())) } }
            scope.launch { c.music.state.map { it.kind }.distinctUntilChanged().collectLatest { k -> when (k) {
                SoundKind.TALK -> { val since = java.time.Instant.now(); delay(20_000); if (isPlaying) tracker.hideDuringTalk(since); delay(20_000); identifier.setTalk(true) }
                SoundKind.MUSIC -> { delay(3_000); identifier.setTalk(false); delay(12_000); if (isPlaying) tracker.musicAgain() }
                SoundKind.UNKNOWN -> identifier.setTalk(false); else -> Unit } } }
        }.onFailure { Diag.log("music", "not started: $it") }
    }
    /** The app closes. */
    fun end() { saveProgress(); runCatching { meter.finish(); playReport.leave() }; going = false; feed?.close(); speaker.close() }
    private companion object { val QUEUE = ListSerializer(Station.serializer()) }
}
