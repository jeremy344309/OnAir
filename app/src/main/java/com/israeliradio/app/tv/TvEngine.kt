package com.israeliradio.app.tv

import android.content.Context
import android.content.Intent
import android.media.MediaCodecList
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import com.israeliradio.app.Diag
import com.israeliradio.app.playback.isHebrewUi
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
import okhttp3.OkHttpClient
import java.util.Locale

/**
 * The TV player: a player of its own next to the radio's, so trouble with a TV channel can never
 * reach the radio. Everything here runs on the main thread.
 */
@OptIn(UnstableApi::class)
class TvEngine(private val context: Context, private val repo: TvRepository, http: OkHttpClient) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + kotlinx.coroutines.CoroutineExceptionHandler { _, e -> Diag.log("error", "tv task failed: $e") })
    // (Its own client: the app's shared one notes every website for the diagnostic report.)
    private val http = http

    private val _state = MutableStateFlow(TvState())
    val state: StateFlow<TvState> = _state.asStateFlow()
    private val _info = MutableStateFlow<TvStreamInfo?>(null)
    val info: StateFlow<TvStreamInfo?> = _info.asStateFlow()
    private val _player = MutableStateFlow<Player?>(null)
    /** The player for the picture; null when no channel is open. */
    val player: StateFlow<Player?> = _player.asStateFlow()

    /** The player's place in the car (Android Auto knows one player of an app: the radio's). While a channel is there, it needs no session and no service of its own. */
    interface CarHost { fun inCar(): Boolean; fun take(p: Player); fun leave() }
    @Volatile var carHost: () -> CarHost? = { null }
    private var hosted: CarHost? = null; /** started from the car's own screen: sound only, and no web pages */ private var fromCar = false
    val inCarNow: Boolean get() = hosted != null
    private fun leaveHost() { val h = hosted ?: return; hosted = null; fromCar = false; h.leave() }
    /** A channel chosen in the car. */
    fun playInCar(channel: TvChannel, list: List<String>) { zapList = list; start(channel, null, soundOnly = true, car = true) }

    /** Pauses the radio (set by the app). */
    var pauseRadio: () -> Unit = {}
    /** The channels CH+ and CH− go through, in order (set by the screen; the group being watched). */
    var zapList: List<String> = emptyList()
    /** A channel is about to open (before anything is loaded): small pictures from its website stop first. */
    var opening: (TvChannel, Int) -> Unit = { _, _ -> }
    /** A channel whose links all lead to YouTube (set by the app): it opens there instead. */
    var openVideo: (TvChannel) -> Unit = {}
    /** The website the channel's pieces really come from. */
    var loadedFrom: (String) -> Unit = {}
    /** For the log: which guide a channel's schedule comes from (set by the app). */
    var guideNote: suspend (String) -> String? = { null }

    /** Sound moved against the picture. */
    val sync = SoundSync(context, repo); @Volatile private var lateUs = 0L
    fun applySync() { val us = sync.of(_state.value.channel?.id) * 1_000L; if (us != lateUs) { lateUs = us; freeze.reset() } }
    /** The player goes by the sound. When the sound is to come later, the clock it goes by runs ahead by as much. */
    private inner class LateSink(sink: androidx.media3.exoplayer.audio.AudioSink) : androidx.media3.exoplayer.audio.ForwardingAudioSink(sink) {
        override fun getCurrentPositionUs(sourceEnded: Boolean): Long = super.getCurrentPositionUs(sourceEnded).let { if (it == androidx.media3.exoplayer.audio.AudioSink.CURRENT_POSITION_NOT_SET) it else it + lateUs }
    }

    private var exo: ExoPlayer? = null
    /** Channels that are web pages. */
    val web = WebTurn(scope, { context.assets.open("web/player.js").use { it.readBytes() }.decodeToString() }, { com.israeliradio.app.web.AndroidPane(context, it) }, _state, _info, { keepPicked() }, { webDoubted() }) { webEnded() }
    /** Whether a link leads to a web page after all (set by the app). */
    var isPage: suspend (TvSource) -> Boolean = { false }
    var session: MediaSession? = null
        private set
    private val recovery = Recovery()
    private val freeze = FreezeGuard()
    private var order: List<Int> = listOf(0)
    private var ticker: Job? = null
    private var stepJob: Job? = null
    private var previousId: String? = null
    private var bufferingSince = 0L
    private var pausedAt = 0L
    private var surface = false
    private var awayAt = 0L
    /** Sound only with the screen off: keeps the device awake long enough to get a lost connection back. */
    private val wake = com.israeliradio.app.playback.WakeHold(context, "tv")
    private var undTried = false
    /** Paused because the app was left; goes on by itself when it comes back. */
    private var autoPaused = false

    init {
        // A change of the lists can give the open channel another id: it goes on under that one.
        scope.launch { repo.moved.collect { m -> if (m == null) return@collect
            _state.update { s -> s.channel?.let { c -> s.copy(channel = c.copy(id = m.now(c.id))) } ?: s }; zapList = zapList.map(m::now).distinct(); previousId = previousId?.let(m::now) } }
    }

    // ---------------------------------------------------------------- opening a channel

    /** @param source one of its links; null: the one you picked for it once, else the first */
    fun play(channel: TvChannel, source: Int? = null, soundOnly: Boolean = _state.value.soundOnly && !fromCar) = start(channel, source, soundOnly, false)
    private fun start(chosen: TvChannel, source: Int?, soundOnly: Boolean, car: Boolean) {
        if (!car && chosen.isVideo) { openVideo(chosen); return }
        // (A web page plays only while it is seen.)
        val channel = if (car || asleep) chosen.copy(sources = chosen.sources.filter { it.web == null }) else chosen
        if (channel.sources.isEmpty()) return; fromCar = car
        val mem = repo.memory(channel.id)
        order = fallbackOrder(channel.sources, source ?: mem.link?.let { k -> channel.sources.indexOfFirst { linkKey(it) == k } }?.takeIf { it >= 0 } ?: repo.opens(channel), { repo.height(channel, it) }) { i -> repo.isDead(channel.sources[i]) }
        opening(channel, order.first())
        pauseRadio()
        val before = _state.value.channel
        if (before != null && before.id != channel.id) previousId = before.id
        if (before != null) report.close(before)
        waitForInternet(false)
        recovery.opened(order.size - 1)
        stepJob?.cancel(); autoPaused = false; pausedAt = 0; undTried = false; readAsHls = null; asked = null; picked = null; newLink()
        val page = channel.sources[order.first()].web != null
        _state.value = TvState(channel = channel, source = order.first(), wantsToPlay = true, buffering = true, soundOnly = soundOnly && !page, size = mem.size)
        if (before?.id != channel.id) { program = null; carJob?.cancel() }; applySync()
        stats.reset(); freeze.reset(); bufferingSince = 0
        repo.watched(channel.id); report.open(channel, order.first())
        if (page) openPage() else openStream(channel, mem, _state.value.soundOnly)
    }

    /** The link is a web page: its website's player shows it. The app's own player goes meanwhile, and its place in Android's media controls. */
    private fun openPage() {
        val s = _state.value; val l = s.channel?.sources?.getOrNull(s.source) ?: return
        ticker?.cancel(); wake.release(); waitForInternet(false); stopService(); leaveHost(); session?.release(); session = null; _player.value = null; exo?.release(); exo = null
        web.open(l, muted = false)
    }

    /** The page can't be shown: the next link that hasn't had its turn, or that was it. */
    private fun webEnded() {
        val s = _state.value; val c = s.channel ?: return; val l = c.sources.getOrNull(s.source)
        // (A link that was only taken for a page is asked about again the next time.)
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
        val s = _state.value; val c = s.channel ?: return
        if (next == null) { _state.update { it.copy(step = Step.GIVE_UP, buffering = false, playing = false) }; return }
        web.close(); val page = c.sources[next].web != null
        _state.value = TvState(channel = c, source = next, wantsToPlay = true, buffering = true, soundOnly = s.soundOnly && !page, size = s.size, tried = s.tried + s.source, step = Step.BACKUP); opening(c, next)
        report.link(next); stats.reset(); newLink(); _info.value = null
        if (page) openPage() else { recovery.opened(order.drop(order.indexOf(next) + 1).count { c.sources[it].web == null }); openStream(c, repo.memory(c.id), _state.value.soundOnly) }
    }

    private fun openStream(channel: TvChannel, mem: ChannelMemory, soundOnly: Boolean) {
        web.close()
        val p = exo ?: build().also { exo = it }
        openSession(p)
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverrides().clearVideoSizeConstraints().setMaxVideoBitrate(Int.MAX_VALUE)
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, soundOnly)
            .setPreferredAudioLanguage(mem.audio)
            .setPreferredTextLanguage(mem.subtitles?.ifEmpty { null })
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, mem.subtitles.isNullOrEmpty())
            .build()
        load(p)
        p.playWhenReady = true
        startTicking()
        if (soundOnly || staysOn()) startService()
    }

    /** The channel's name and number go into the log: never its link. */
    private fun label(c: TvChannel?) = TvLog.name(c)

    private fun load(p: ExoPlayer) {
        val c = _state.value.channel ?: return
        val s = c.sources.getOrNull(_state.value.source) ?: return
        val headers = buildMap { s.referrer?.let { put("Referer", it) } }
        val data = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(http).setUserAgent(s.userAgent ?: AGENT).setDefaultRequestProperties(headers))
        val item = MediaItem.Builder().setMediaId(c.id).setUri(s.url).setMediaMetadata(metadata(c, program))
            .apply { if (s.url.substringBefore('?').endsWith(".m3u8", true) || readAsHls == s.url) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()
        // The sound is chosen again out of what the channel offers now.
        soundDone = false
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO).build()
        // A fresh decoder for each link: some devices show the next picture wrongly in one that is used again.
        p.stop()
        val hls = androidx.media3.common.util.Util.inferContentTypeForUriAndMimeType(item.localConfiguration!!.uri, item.localConfiguration!!.mimeType) == C.CONTENT_TYPE_HLS
        val source = if (hls) androidx.media3.exoplayer.hls.HlsMediaSource.Factory(data).setPlaylistParserFactory(SoundGroups).setLoadErrorHandlingPolicy(Politely) else DefaultMediaSourceFactory(data).setLoadErrorHandlingPolicy(Politely)
        p.setMediaSource(source.createMediaSource(item), true)
        p.prepare(); showTitles()
    }

    /** A link that turned out to be a playlist although its address doesn't say so. */
    private var readAsHls: String? = null

    private fun metadata(c: TvChannel, title: String?): MediaMetadata {
        val name = c.displayName(isHebrewUi(context))
        return MediaMetadata.Builder().setTitle(title ?: name).setArtist(if (title != null) name else null).setStation(name)
            .setArtworkUri(c.logo?.takeIf { it.startsWith("http") }?.let { com.israeliradio.app.playback.ArtworkProvider.channelUri(context, it) }).setMediaType(MediaMetadata.MEDIA_TYPE_TV_CHANNEL).build()
    }

    /** The programme on now, for the notification, the lock screen and a car's screen. */
    fun setProgram(title: String?) { program = title; showTitles() }
    private var program: String? = null

    /** A car radio that shows only a few plain letters is connected: how it is to be used, and how many letters fit. Else null. (Set by the app.) */
    var carLetters: () -> Pair<com.israeliradio.app.playback.CarLineMode, Int>? = { null }
    private var carRound: List<com.israeliradio.app.playback.CarStep> = emptyList(); private var carStep = 0; private var carJob: Job? = null
    private fun showTitles() {
        val c = _state.value.channel ?: return; if (web.on || exo == null) return
        val real = metadata(c, program); val car = carLetters()
        if (car == null) { carJob?.cancel(); carJob = null; carRound = emptyList(); putTitles(c, real); return }
        // The same round of lines as for a song: the programme in parts that fit, then the channel.
        val name = com.israeliradio.app.playback.Latin.of(c.displayName(false)); val on = program?.let(com.israeliradio.app.playback.Latin::of)?.ifEmpty { null }
        val round = com.israeliradio.app.playback.CarLine.round(car.first, car.second, on ?: name, if (on != null) name else null, null, null, null)
        if (round.isEmpty() || round == carRound && carJob?.isActive == true) return
        carRound = round; carStep = 0; carJob?.cancel()
        carJob = scope.launch { while (true) {
            val s = round[carStep]; putTitles(c, real.buildUpon().setTitle(s.text).setArtist(name).setDisplayTitle(real.title).setSubtitle(real.artist).build())
            if (round.size < 2) break; delay(s.ms); if (!_state.value.wantsToPlay || carLetters() == null) break
            carStep = (carStep + 1) % round.size
        } }
    }
    private fun putTitles(c: TvChannel, meta: MediaMetadata) {
        val p = exo ?: return; val item = p.currentMediaItem ?: return
        if (item.mediaId == c.id && item.mediaMetadata != meta) p.replaceMediaItem(p.currentMediaItemIndex, item.buildUpon().setMediaMetadata(meta).build())
    }

    // The TV measures the connection for itself: the radio's trickle (a station sends no faster than it plays) looked like a slow
    // connection, and the first channel after it opened with a soft picture. And what was measured the last time, on this kind of
    // connection, is what the next one starts with.
    private val speeds = context.getSharedPreferences("tv_speed", Context.MODE_PRIVATE); private var speedAt = 0L
    private val meter by lazy {
        androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(context)
            .setInitialBitrateSupplier { type -> speeds.getLong("$type", 0).takeIf { it > 0 }?.let(::startSpeed) ?: C.TIME_UNSET }.build()
    }
    private fun keepSpeed(measured: Long) {
        if (com.israeliradio.app.data.Quiet.on || speedAt > 0 && now() - speedAt < 15_000) return
        speedAt = now(); speeds.edit().putLong("${androidx.media3.common.util.NetworkTypeObserver.getInstance(context).networkType}", measured).apply()
    }

    private fun build(): ExoPlayer {
        val load = DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 30_000, 1_500, 4_000).setPrioritizeTimeOverSizeThresholds(false).build()
        val p = ExoPlayer.Builder(context, object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink? = super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)?.let { LateSink(it) }
        }.setEnableDecoderFallback(true))
            .setLoadControl(load).setBandwidthMeter(meter)
            // By itself the player waits for ten seconds in store before a sharper picture, and shows the soft one to its end: up to a minute.
            // So it doesn't wait (a picture is only chosen when it needs less than 7/10 of the connection), and the store is half a minute.
            // Nothing that was loaded is thrown away for something sharper (0 × 0): with this version of the player that could load the
            // same soft piece again and again, ten times a second.
            .setTrackSelector(androidx.media3.exoplayer.trackselection.DefaultTrackSelector(context, androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection.Factory(0, 25_000, 25_000, 0, 0, .7f)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        p.addListener(events); p.addAnalyticsListener(stats)
        _player.value = p
        return p
    }

    /** A car was connected while a channel plays: from now on the car sees it and can pause it. */
    fun carConnected() { val p = exo ?: return; if (_state.value.channel != null && !web.on && hosted == null && session != null) openSession(p) }

    private fun openSession(p: ExoPlayer) {
        val car = carHost()
        if (car != null && (fromCar || car.inCar())) { if (hosted == null) { hosted = car; car.take(Remote(p)); stopService(); session?.release(); session = null }; return }
        leaveHost(); if (session != null) return
        session = runCatching {
            MediaSession.Builder(context, Remote(p)).setId("tv").setSessionActivity(
                android.app.PendingIntent.getActivity(context, 2, Intent(context, com.israeliradio.app.MainActivity::class.java).setAction(ACTION_TV), android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT),
            ).build()
        }.onFailure { Diag.log("tv", "no media session: ${it.javaClass.simpleName}") }.getOrNull()
    }

    /** What remotes, headsets and the notification can do: next and previous are channels. */
    private inner class Remote(p: Player) : ForwardingPlayer(p) {
        override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon()
            .addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .removeAll(Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM).build()
        override fun isCommandAvailable(command: Int) = availableCommands.contains(command)
        override fun seekToNext() { zap(1, fromCar) }
        override fun seekToPrevious() { zap(-1, fromCar) }
        override fun seekToNextMediaItem() { zap(1, fromCar) }
        override fun seekToPreviousMediaItem() { zap(-1, fromCar) }
        // (What is asked of the car's player is a station or a channel by its id, and that has been seen to: nothing is put in here from outside.)
        override fun setMediaItems(l: List<MediaItem>) = Unit
        override fun setMediaItems(l: List<MediaItem>, reset: Boolean) = Unit
        override fun setMediaItems(l: List<MediaItem>, at: Int, position: Long) = Unit
        override fun setMediaItem(i: MediaItem) = Unit
        override fun setMediaItem(i: MediaItem, position: Long) = Unit
        override fun setMediaItem(i: MediaItem, reset: Boolean) = Unit
        override fun addMediaItem(i: MediaItem) = Unit
        override fun addMediaItem(at: Int, i: MediaItem) = Unit
        override fun addMediaItems(l: List<MediaItem>) = Unit
        override fun addMediaItems(at: Int, l: List<MediaItem>) = Unit
        override fun replaceMediaItem(at: Int, i: MediaItem) = Unit
        override fun replaceMediaItems(from: Int, to: Int, l: List<MediaItem>) = Unit
        override fun prepare() = Unit
        override fun play() { resume() }
        override fun setPlayWhenReady(playWhenReady: Boolean) { if (playWhenReady) resume() else this@TvEngine.pause() }
        override fun pause() { this@TvEngine.pause() }
        override fun stop() { this@TvEngine.stop() }
    }

    // ---------------------------------------------------------------- the viewer's buttons

    /** The next (+1) or previous (−1) channel, going round at the ends. */
    fun zap(delta: Int) = zap(delta, false)
    private fun zap(delta: Int, car: Boolean) {
        fun play(c: TvChannel) = start(c, null, if (car) true else _state.value.soundOnly && !fromCar, car)
        val shown = repo.channels.value.let { l -> if (car || asleep) l.filter { c -> c.sources.any { it.web == null } } else l.filter { !it.isVideo } }; val now = _state.value.channel?.id
        // (A list of one leads nowhere, and one without the channel that is on would jump: then all channels.)
        val list = shown.associateBy { it.id }.let { m -> zapList.mapNotNull { m[it] } }.takeIf { l -> l.size > 1 && l.any { it.id == now } } ?: shown
        if (list.isEmpty()) return
        val i = list.indexOfFirst { it.id == now }
        // (Hidden while it was on: on from where it was.)
        if (i < 0) repo.beside(now, delta)?.let { play(it); return }
        play(list[if (i < 0) 0 else (i + delta).mod(list.size)])
    }

    /** Back to the channel watched before this one. */
    fun lastChannel(): Boolean {
        val id = previousId ?: repo.prefs.value.recent.firstOrNull { it != _state.value.channel?.id } ?: return false
        play(repo.find(id) ?: return false)
        return true
    }

    fun pause() {
        if (web.on) { web.player.pause(); _state.update { it.copy(wantsToPlay = false, playing = false) }; return }
        val p = exo ?: return
        // Whatever was about to be tried isn't tried any more.
        dropStep()
        pausedAt = now(); p.playWhenReady = false; waitForInternet(false); wake.release(); report.paused()
    }

    private fun dropStep() { if (stepJob?.isActive == true) { stepJob?.cancel(); if (!_state.value.gaveUp) _state.update { it.copy(step = null) } } }

    fun resume() {
        if (web.on) { pauseRadio(); _state.update { it.copy(wantsToPlay = true) }; web.player.play(); return }
        val p = exo ?: return retry()
        if (_state.value.gaveUp || p.playbackState == Player.STATE_IDLE) { retry(); return }
        pauseRadio()
        // Live TV isn't paused for later: after a moment it goes on with what is on now.
        if (pausedAt > 0 && now() - pausedAt > 8_000) p.seekToDefaultPosition()
        pausedAt = 0; autoPaused = false
        p.playWhenReady = true; showTitles()
        startTicking()
    }

    fun togglePlay() { if (_state.value.wantsToPlay && !_state.value.gaveUp) pause() else resume() }

    /** "Try again": the channel from the beginning, on the same link. */
    fun retry() { val s = _state.value; val p = picked; s.channel?.let { again(it, s.source, s.tried); picked = p } }

    /** A link picked by hand. Once it plays, the channel opens with it from now on. */
    fun useSource(i: Int) {
        val s = _state.value; val c = s.channel ?: return; if (i !in c.sources.indices) return
        again(c, i, s.tried + s.source); picked = i
    }
    private fun again(c: TvChannel, source: Int, tried: Set<Int>) { start(c, source, _state.value.soundOnly, fromCar); _state.update { it.copy(tried = tried + source) } }
    private var picked: Int? = null
    private fun keepPicked() { val s = _state.value; val c = s.channel ?: return; val i = picked ?: return
        picked = null; if (i == s.source) c.sources.getOrNull(i)?.let { l -> repo.remember(c.id) { m -> m.copy(link = if (i == repo.best(c)) null else linkKey(l)) } } }

    fun setSoundOnly(on: Boolean) { asleep = false; soundOnly(on) }
    private fun soundOnly(on: Boolean) {
        val p = exo ?: return
        _state.update { it.copy(soundOnly = on, picture = if (on) false else it.picture) }
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, on).build()
        freeze.reset()
        if (on || staysOn()) startService() else stopService()
    }

    /** At most this height (null = automatic), until another channel is opened. */
    fun setHeight(h: Int?) {
        val p = exo ?: return
        Diag.log("tv", "${label(_state.value.channel)}: picture ${if (h == null) "automatic" else "${h}p"}, by hand")
        _state.update { it.copy(chosenHeight = h) }
        val b = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).setMaxVideoBitrate(Int.MAX_VALUE).clearVideoSizeConstraints()
        if (h != null) for (g in p.currentTracks.groups) if (g.type == C.TRACK_TYPE_VIDEO) {
            val best = (0 until g.length).filter { g.isTrackSupported(it) && g.getTrackFormat(it).height == h }
            if (best.isNotEmpty()) { b.setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, best)); break }
        }
        p.trackSelectionParameters = b.build()
    }

    fun setAudio(t: TvTrack) { soundDone = true; Diag.log("tv", "${label(_state.value.channel)}: sound ${t.language ?: "without a language"}, by hand"); choose(C.TRACK_TYPE_AUDIO, t).also { c -> if (c != null) repo.remember(c.id) { it.copy(audio = t.language, sound = t.key) } } }

    /** [t] null: no subtitles. */
    fun setSubtitles(t: TvTrack?) {
        val p = exo ?: return; val c = _state.value.channel ?: return
        if (t == null) p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).clearOverridesOfType(C.TRACK_TYPE_TEXT).build()
        else choose(C.TRACK_TYPE_TEXT, t)
        repo.remember(c.id) { it.copy(subtitles = t?.let { x -> x.language ?: "und" } ?: "") }
    }

    private fun choose(type: Int, t: TvTrack): TvChannel? {
        val p = exo ?: return null
        val (gi, ti) = t.id.split(':').map { it.toInt() }
        val g = p.currentTracks.groups.getOrNull(gi)?.takeIf { it.type == type } ?: return null
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, ti)).build()
        return _state.value.channel
    }

    fun setSize(s: PictureSize) { _state.update { it.copy(size = s) }; _state.value.channel?.let { c -> repo.remember(c.id) { it.copy(size = s) } } }

    /** The screen shows the picture (or stopped showing it). */
    fun surfaceShown(on: Boolean) { surface = on; freeze.reset() }

    // ---------------------------------------------------------------- leaving and coming back

    /** The picture went away because the screen did: it comes back by itself. */
    private var asleep = false
    private var leaving: Job? = null
    private val isBox by lazy { isTelevision(context) }
    private fun screenOn() = context.getSystemService(android.os.PowerManager::class.java)?.isInteractive != false
    /**
     * The sound may have to go on with the screen off. Android lets it only when the app's service
     * runs already, so on a phone the service starts together with the picture.
     */
    private fun staysOn() = !isBox && repo.prefs.value.screenOffSound && !com.israeliradio.app.data.Quiet.on

    /** The app isn't visible any more (a mini window counts as visible). */
    fun onBackground(isBox: Boolean) {
        val s = _state.value
        if (s.channel == null || (s.soundOnly && !isBox)) return
        if (isBox) { stop(); return }
        // (A web page plays only while it is seen: no sound from the background.)
        if (web.on) { left(); return }
        if (staysOn() && s.wantsToPlay && !s.gaveUp) {
            // Only the screen went off. (Now and then Android says so a moment later.)
            if (!screenOn()) { sleep(); return }
            leaving?.cancel(); leaving = scope.launch { delay(350); if (!screenOn()) sleep() else left() }
            return
        }
        left()
    }

    private fun sleep() {
        val s = _state.value; if (s.channel == null || s.soundOnly || !s.wantsToPlay || s.gaveUp) { if (s.channel != null && !s.soundOnly) left(); return }
        Diag.log("tv", "${label(s.channel)}: the screen went off, the sound goes on")
        asleep = true; soundOnly(true)
    }

    private fun left() {
        val s = _state.value; if (s.channel == null) return
        leaving = null
        // (The car hears it: only the picture goes, and it is back when the app is.)
        if (hosted?.inCar() == true && s.wantsToPlay && !s.gaveUp && !web.on) { asleep = true; soundOnly(true); return }
        autoPaused = s.wantsToPlay && !s.gaveUp
        Diag.log("tv", "${label(s.channel)}: the app was left")
        pausedAt = now(); awayAt = pausedAt
        // Nobody sees it: nothing loads, nothing ticks, nothing is tried again, and a headset's button goes to the radio.
        ticker?.cancel(); stepJob?.cancel(); waitForInternet(false); wake.release()
        if (web.on) { web.close(); _state.update { it.copy(web = null, playing = false, buffering = false, picture = false, wantsToPlay = autoPaused, step = null) } }
        exo?.let { it.playWhenReady = false; it.stop() }
        stopService(); leaveHost()
        session?.release(); session = null
    }

    /** The mini window was closed by its X: that means "enough". */
    fun dismissed() { if (leaving?.isActive == true) { leaving?.cancel(); left() }; autoPaused = false }

    fun onForeground() {
        val back = leaving?.isActive == true; leaving?.cancel(); leaving = null
        if (asleep) { asleep = false; if (_state.value.channel != null) { Diag.log("tv", "${label(_state.value.channel)}: the picture is back"); soundOnly(false) }; return }
        val s = _state.value
        if (s.channel == null || s.soundOnly || back) return
        exo?.let { openSession(it) }
        if (!autoPaused) return
        autoPaused = false
        // Back after a while: the channel waits for you to press play.
        if (now() - awayAt < AWAY_MS) retry()
    }

    /** The radio (or a file of yours) starts playing: TV stops. */
    fun stopForRadio() { if (_state.value.channel != null) { Diag.log("tv", "stopped for the radio"); stop() } }

    fun stop() {
        val c = _state.value.channel ?: return
        previousId = c.id
        report.close(c)
        leaving?.cancel(); asleep = false
        ticker?.cancel(); stepJob?.cancel(); autoPaused = false; wake.release()
        stopService(); leaveHost()
        session?.release(); session = null
        _player.value = null; web.close()
        exo?.release(); exo = null
        _state.value = TvState(); _info.value = null
        waitForInternet(false)
    }

    private fun startService() { if (hosted == null) runCatching { context.startService(Intent(context, TvService::class.java)) }.onFailure { Diag.log("tv", "sound-only service: ${it.javaClass.simpleName}") } }
    private fun stopService() { runCatching { context.stopService(Intent(context, TvService::class.java)) } }

    // ---------------------------------------------------------------- trouble

    /** @param waitMs how long the website asked to be left alone */
    private fun trouble(why: Trouble, detail: String = "", waitMs: Long = 0) {
        val p = exo ?: return; val s = _state.value
        if (s.channel == null || !p.playWhenReady || stepJob?.isActive == true || s.gaveUp) return
        val lower = nextLower(p)
        // (Asked to stay away for longer than anyone waits: the viewer decides when to try again.)
        val step = if (waitMs > LONGEST_WAIT_MS) Step.GIVE_UP else recovery.trouble(why, now(), online(), lower != null)
        report.trouble(why, detail, step)
        _state.update { it.copy(step = step) }
        // (Often it just goes on loading, without a new start: the time counts from here again.)
        freeze.reset(); val ended = step == Step.GIVE_UP || step == Step.REFUSED
        bufferingSince = if (ended || step == Step.WAIT_FOR_INTERNET) 0 else now() + waitMs
        if (ended) wake.release() else if (s.soundOnly) wake.hold(if (step == Step.WAIT_FOR_INTERNET) 120_000 else 45_000 + waitMs)
        stepJob = scope.launch {
            when (step) {
                // (A picture that stands still has no error to clear: prepare alone would do nothing.)
                Step.RETRY -> { delay(800); if (p.playbackState != Player.STATE_IDLE) p.seekToDefaultPosition(); p.prepare() }
                Step.REJOIN -> { p.seekToDefaultPosition(); p.prepare() }
                Step.RELOAD -> { delay(maxOf(1_000, waitMs)); load(p) }
                Step.LOWER -> {
                    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).setMaxVideoSize(Int.MAX_VALUE, lower ?: Int.MAX_VALUE).build()
                    _state.update { it.copy(chosenHeight = null) }
                    p.seekToDefaultPosition(); p.prepare()
                }
                Step.BACKUP -> {
                    val at = order.indexOf(_state.value.source)
                    delay(waitMs)
                    // (With the screen off nobody would see a web page: a broadcast among the links, or none.)
                    val next = order.drop(at + 1).firstOrNull { i -> !asleep || _state.value.channel?.sources?.getOrNull(i)?.web == null }
                    if (next == null && asleep) { p.stop(); _state.update { it.copy(buffering = false, playing = false, step = Step.GIVE_UP) }; return@launch }
                    if (next != null && _state.value.channel?.sources?.getOrNull(next)?.web != null) { turn(next); return@launch }
                    if (next != null) { _state.update { it.copy(source = next, tried = it.tried + it.source) }; _state.value.channel?.let { opening(it, next) }; stats.reset(); newLink(); load(p); report.link(next) }
                }
                Step.GIVE_UP, Step.REFUSED -> { // (A web page may still be left among its links.)
                    val rest = order.drop(order.indexOf(_state.value.source) + 1).firstOrNull { i -> _state.value.channel?.sources?.getOrNull(i)?.web != null }
                    if (step == Step.GIVE_UP && rest != null && !asleep) { turn(rest); return@launch }
                    p.stop(); _state.update { it.copy(buffering = false, playing = false) } }
                Step.WAIT_FOR_INTERNET -> waitForInternet(true)
            }
        }
    }

    /** The next smaller picture the channel offers, below the one playing. */
    private fun nextLower(p: ExoPlayer): Int? {
        val cur = p.videoFormat?.height?.takeIf { it > 0 } ?: return null
        return _state.value.heights.filter { it < cur }.maxOrNull()
    }

    private val cm by lazy { context.getSystemService(ConnectivityManager::class.java) }
    private fun online(): Boolean = runCatching { cm?.getNetworkCapabilities(cm?.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true }.getOrDefault(true)
    private var watcher: ConnectivityManager.NetworkCallback? = null
    /** Going on after the internet came back; whatever is done meanwhile calls it off. */
    private var backJob: Job? = null

    private fun waitForInternet(on: Boolean) {
        val c = cm ?: return
        if (!on) { backJob?.cancel(); backJob = null; dropWatcher(c); return }
        if (watcher != null) return
        watcher = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch {
                    if (watcher == null) return@launch
                    dropWatcher(c)
                    val id = _state.value.channel?.id
                    backJob?.cancel()
                    backJob = scope.launch {
                        delay(1_200)
                        val p = exo ?: return@launch; val s = _state.value
                        // Another channel, a pause or leaving the app in the meantime: nothing to go on with.
                        if (s.channel?.id != id || !p.playWhenReady || s.step != Step.WAIT_FOR_INTERNET) return@launch
                        recovery.online(); _state.update { it.copy(step = recovery.current) }
                        load(p)
                    }
                }
            }
        }.also { cb -> runCatching { c.registerDefaultNetworkCallback(cb) }.onFailure { watcher = null } }
    }

    private fun dropWatcher(c: ConnectivityManager) { watcher?.let { runCatching { c.unregisterNetworkCallback(it) } }; watcher = null }

    private val events = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            _state.update { it.copy(wantsToPlay = playWhenReady) }
            // Another app (or a call) took the sound.
            if (!playWhenReady) { if (pausedAt == 0L) pausedAt = now(); dropStep() }
            if (playWhenReady) startTicking()
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) { _state.update { it.copy(playing = isPlaying) }; if (isPlaying) keepPicked() }
        override fun onPlaybackStateChanged(state: Int) {
            _state.update { it.copy(buffering = state == Player.STATE_BUFFERING) }
            if (state == Player.STATE_BUFFERING) { if (bufferingSince == 0L) bufferingSince = now() } else bufferingSince = 0
            if (state == Player.STATE_ENDED) trouble(Trouble.ENDED)
        }
        override fun onRenderedFirstFrame() { _state.update { it.copy(picture = true) }; report.picture() }
        override fun onPlaybackSuppressionReasonChanged(reason: Int) { if (reason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) Diag.log("sound", "TV held back by another app or a missing speaker ($reason)") }
        override fun onVideoSizeChanged(v: VideoSize) { if (v.width > 0) _state.update { it.copy(videoWidth = v.width, videoHeight = v.height) } }
        override fun onTracksChanged(tracks: Tracks) = readTracks(tracks)
        override fun onPlayerError(e: PlaybackException) {
            val answer = generateSequence(e.cause) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
            val http = answer?.responseCode
            // A link that is a playlist without saying so in its address: read once more as one.
            val link = _state.value.let { s -> s.channel?.sources?.getOrNull(s.source)?.url }
            if (e.errorCode in 3001..3004 && !_state.value.let { it.picture || it.playing } && link != null && readAsHls != link && exo?.currentManifest !is HlsManifest && exo?.currentMediaItem?.localConfiguration?.mimeType == null) {
                readAsHls = link; exo?.let { load(it) }; return
            }
            val why = when {
                e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> Trouble.BEHIND_LIVE
                http in REFUSALS -> Trouble.REFUSED
                http != null && http in 400..499 -> Trouble.NOT_THERE
                e.errorCode in 2000..2999 -> Trouble.SEGMENT
                e.errorCode in 3000..4999 -> Trouble.UNREADABLE
                else -> Trouble.OTHER
            }
            // What came isn't a broadcast: it may be a web page that the list didn't mark. Asked once for a link; then it is known.
            val l = _state.value.let { s -> s.channel?.sources?.getOrNull(s.source) }
            if (why == Trouble.UNREADABLE && l != null && asked != l.url && !_state.value.let { it.picture || it.playing }) {
                asked = l.url; val id = _state.value.channel?.id
                scope.launch { val page = isPage(l); if (_state.value.let { it.channel?.id != id || it.channel?.sources?.getOrNull(it.source)?.url != l.url }) return@launch
                    // (Nobody sees a page from the car: there the channel's next link has its turn.)
                    if (page && (fromCar || asleep)) { repo.links.page(l, true); launch { repo.links.save() } }
                    if (page && !fromCar && !asleep) becomesPage(l) else trouble(why, e.errorCodeName.removePrefix("ERROR_CODE_").lowercase()) }
                return
            }
            // (Only the kind of error: messages can hold the link.)
            trouble(why, listOfNotNull(e.errorCodeName.removePrefix("ERROR_CODE_").lowercase(), http?.let { "HTTP $it" }).joinToString(" "), if (http == 429) Politely.askedToWait(answer) ?: 0 else 0)
        }
    }

    private var asked: String? = null
    /** The link of the open channel is a web page: it is opened as one, now and from now on. */
    private fun becomesPage(l: TvSource) {
        repo.links.page(l, true); scope.launch { repo.links.save() }; Diag.log("tv", "a link leads to a web page: it is opened as one")
        val c = _state.value.channel ?: return; val url = com.israeliradio.app.web.WebRules.tidy(l.url) ?: return
        _state.update { s -> s.copy(channel = c.copy(sources = c.sources.map { if (it.url == l.url && it.web == null) it.copy(url = url, web = com.israeliradio.app.web.WebPage(guessed = true), listed = l.url) else it }), step = null) }
        openPage()
    }

    private fun readTracks(tracks: Tracks) {
        val heights = sortedSetOf<Int>(reverseOrder())
        val audio = ArrayList<TvTrack>(); val text = ArrayList<TvTrack>()
        tracks.groups.forEachIndexed { gi, g ->
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                when (g.type) {
                    C.TRACK_TYPE_VIDEO -> if (f.height > 0) heights += f.height
                    C.TRACK_TYPE_TEXT -> text += TvTrack("$gi:$i", f.language, f.label, g.isTrackSelected(i))
                }
            }
        }
        val versions = soundVersions(tracks, (exo?.currentManifest as? HlsManifest)?.multivariantPlaylist)
        for (v in versions) { val (gi, ti) = v.id.split(':').map { it.toInt() }; audio += TvTrack(v.id, v.language, tracks.groups[gi].getTrackFormat(ti).label ?: v.name, tracks.groups[gi].isTrackSelected(ti), v.surround, v.key) }
        // Copies of one sound that differ only in what no one can see are one choice; stereo and surround are two.
        val sounds = audio.groupBy { it.key }.values.map { l -> l.firstOrNull { it.selected } ?: l.first() }
        _state.update { it.copy(heights = heights.toList(), audio = sounds, subtitles = text) }
        chooseSound(tracks)
        // Subtitles without a language were chosen here before: a preference can't name them, so they are picked by hand.
        if (!undTried && text.isNotEmpty()) _state.value.channel?.let { c ->
            undTried = true
            if (repo.memory(c.id).subtitles == "und" && text.none { it.selected }) text.firstOrNull { it.language == null || it.language == "und" }?.let { choose(C.TRACK_TYPE_TEXT, it) }
        }
    }

    // ---------------------------------------------------------------- the best of several versions of a sound

    /** The sound of this opening was decided on (by you, or here). */
    private var soundDone = false
    private var offers: Pair<List<TvLog.Picture>, List<SoundVersion>> = emptyList<TvLog.Picture>() to emptyList()
    /** Versions whose pieces didn't come, by their mark: only these are avoided, until they come again. */
    private val failedSounds = HashSet<String>()
    private fun newLink() { soundDone = false; failedSounds.clear(); offers = emptyList<TvLog.Picture>() to emptyList() }
    private fun markOf(f: Format) = "${f.language}|${f.label}|${f.customData}"

    private fun soundVersions(tracks: Tracks, playlist: androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist?): List<SoundVersion> = buildList {
        tracks.groups.forEachIndexed { gi, g ->
            if (g.type == C.TRACK_TYPE_AUDIO) for (i in 0 until g.length) if (g.isTrackSupported(i)) {
                val f = g.getTrackFormat(i)
                // Which of the playlist's sounds it is: by its group's mark, else by its place among those of its name.
                val named = playlist?.audios.orEmpty().filter { it.url != null && it.name == f.label }
                val listed = named.firstOrNull { it.groupId == f.customData } ?: named.getOrNull(i).takeIf { named.size == g.length }
                add(SoundVersion(
                    "$gi:$i", f.language, listed?.name ?: f.label, f.roleFlags, f.codecs?.split(',')?.map { it.trim() }?.firstOrNull { MimeTypes.isAudio(MimeTypes.getMediaMimeType(it)) } ?: f.sampleMimeType?.substringAfter('/'),
                    f.averageBitrate.takeIf { it > 0 } ?: f.bitrate.takeIf { it > 0 && listed != null }, f.channelCount.takeIf { it > 0 }, f.sampleRate.takeIf { it > 0 },
                    f.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0, listed?.groupId, markOf(f),
                ))
            }
        }
    }

    private fun pictures(p: androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist?, tracks: Tracks): List<TvLog.Picture> =
        p?.variants?.map { v -> TvLog.Picture(v.format.width.takeIf { it > 0 }, v.format.height.takeIf { it > 0 }, v.format.frameRate.takeIf { it > 0 }, v.format.bitrate.takeIf { it > 0 }, v.format.codecs, v.audioGroupId) }?.distinct()
            ?: tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { g -> (0 until g.length).map { g.getTrackFormat(it) } }.map { f -> TvLog.Picture(f.width.takeIf { it > 0 }, f.height.takeIf { it > 0 }, f.frameRate.takeIf { it > 0 }, f.bitrate.takeIf { it > 0 }, f.codecs, null) }

    /**
     * When the channel offers the same sound several times, takes the best version on purpose. (Also
     * keeps the good sound when the picture is made smaller, where the channel has them apart.)
     */
    private fun chooseSound(tracks: Tracks) {
        val p = exo ?: return
        val playlist = (p.currentManifest as? HlsManifest)?.multivariantPlaylist
        val all = soundVersions(tracks, playlist); val pics = pictures(playlist, tracks)
        if (all.isEmpty() && pics.isEmpty()) return
        if (offers.first != pics || offers.second != all) { offers = pics to all; Diag.log("tv", "${label(_state.value.channel)}: " + TvLog.offers(pics, all)) }
        if (soundDone || all.size < 2) return
        val (gi, ti) = tracks.groups.withIndex().firstNotNullOfOrNull { (gi, g) -> if (g.type != C.TRACK_TYPE_AUDIO) null else (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { gi to it } } ?: return
        val playing = all.firstOrNull { it.id == "$gi:$ti" } ?: return
        val sound = all.filter { it.mark !in failedSounds }.ifEmpty { all }
        // What you picked for this channel once comes before everything else.
        val picked = _state.value.channel?.let { repo.memory(it.id).sound }?.let { SoundChoice.byHand(sound, it) }.orEmpty()
        val same = picked.ifEmpty { SoundChoice.sameSound(all, playing).filter { it in sound }.ifEmpty { listOf(playing) } }
        val bestPicture = pics.maxWithOrNull(compareBy({ it.height ?: 0 }, { it.bitrate ?: 0 }))?.soundGroup
        val (v, why) = SoundChoice.best(same, bestPicture, outputChannels()) ?: return
        soundDone = true
        if (same.size > 1) Diag.log("tv", "${label(_state.value.channel)}: " + TvLog.chosen(pics, all, v, why) + if (v.id == playing.id) " (already playing)" else "")
        if (v.id != playing.id) take(tracks, v)
    }

    private fun take(tracks: Tracks, v: SoundVersion) {
        val p = exo ?: return; val (g, t) = v.id.split(':').map { it.toInt() }
        val group = tracks.groups.getOrNull(g) ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, t)).build()
    }

    private val am by lazy { context.getSystemService(android.media.AudioManager::class.java) }
    /**
     * How many channels of sound the speaker, headphones or TV take. Before Android 13 the player
     * can't tell on a TV and says "ten" whatever is connected: there only what the HDMI device itself
     * says counts, and when it says nothing, that means stereo.
     */
    private fun outputChannels(): Int {
        if (outputKind() !in setOf("HDMI", "HDMI eARC")) return 2
        if (Build.VERSION.SDK_INT < 33) return outputDevice()?.channelCounts?.maxOrNull()?.coerceAtLeast(2) ?: 2
        return runCatching {
            androidx.media3.exoplayer.audio.AudioCapabilities.getCapabilities(context, AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), null).maxChannelCount.coerceAtLeast(2)
        }.getOrDefault(2)
    }

    private fun outputDevice(): android.media.AudioDeviceInfo? = runCatching {
        val a = android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE).build()
        if (Build.VERSION.SDK_INT >= 33) am.getAudioDevicesForAttributes(a).firstOrNull() else am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).let { l -> EXTERNAL.firstNotNullOfOrNull { t -> l.firstOrNull { it.type == t } } ?: l.firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } }
    }.getOrNull()
    /** The kind only: a device's own name stays out of the log. */
    private fun outputKind(): String = when (outputDevice()?.type) {
        null -> "not known"; android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"; android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth"; 26, 27 -> "Bluetooth LE"
        android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET, android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "wired headphones"; android.media.AudioDeviceInfo.TYPE_USB_DEVICE, android.media.AudioDeviceInfo.TYPE_USB_HEADSET -> "USB"
        android.media.AudioDeviceInfo.TYPE_HDMI, android.media.AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI"; 29 -> "HDMI eARC"; else -> "kind ${outputDevice()?.type}"
    }
    private fun outputLine(): String {
        val d = outputDevice()
        val spatial = if (Build.VERSION.SDK_INT >= 32) runCatching { am.spatializer.let { if (!it.isAvailable) "not there" else if (it.isEnabled) "on" else "off" } }.getOrDefault("?") else "not there"
        return "${outputKind()}, takes ${d?.sampleRates?.takeIf { it.isNotEmpty() }?.joinToString("/") ?: "any"} Hz and ${d?.channelCounts?.takeIf { it.isNotEmpty() }?.max() ?: "any number of"} channels, volume ${am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)} of ${am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)}, spatial audio $spatial"
    }

    // ---------------------------------------------------------------- the diagnostic log

    /** Writes down how a channel plays: when it opens, after 10 s, every 5 minutes and when it closes. */
    private inner class Report {
        private var openedAt = 0L; private var pictureAt = 0L; private var steady = 0; private var nextAt = 0L; private var out = ""
        private var watched = 0L; private var lastTick = 0L; private var troubleAt = 0L; private var step: Step? = null
        private var stops = 0; private var stopped = 0L; private var stopAt = 0L; private var heightSum = 0L; private var rateSum = 0L; private var n = 0

        fun open(c: TvChannel, source: Int) {
            openedAt = now(); pictureAt = 0; steady = 0; nextAt = 0; watched = 0; lastTick = 0; troubleAt = 0; step = null; stops = 0; stopped = 0; stopAt = 0; heightSum = 0; rateSum = 0; n = 0
            Diag.log("tv", TvLog.opened(c, source))
            scope.launch { runCatching { guideNote(c.id) }.getOrNull()?.let { if (_state.value.channel?.id == c.id) Diag.log("tv", "${label(c)}: schedule $it") } }
        }
        fun link(i: Int) { val c = _state.value.channel ?: return; Diag.log("tv", "${label(c)}: now on link ${i + 1} of ${c.sources.size} (${TvLog.site(c.sources[i])})") }
        fun picture() { if (pictureAt == 0L) { pictureAt = now(); Diag.log("tv", "${label(_state.value.channel)}: first picture after ${(pictureAt - openedAt) / 100 / 10.0} s") } }
        fun trouble(why: Trouble, detail: String, s: Step) {
            if (troubleAt == 0L) troubleAt = now(); step = s
            Diag.log("tv", "${label(_state.value.channel)}: ${why.name.lowercase()}${if (detail.isEmpty()) "" else " ($detail)"} → ${s.name.lowercase()}")
        }
        fun paused() { steady = 0 }
        fun tick(t: Long, playing: Boolean, buffering: Boolean) {
            if (playing) {
                if (lastTick > 0) watched += (t - lastTick).coerceAtMost(3_000); lastTick = t; steady++
                _state.value.videoHeight.takeIf { it > 0 && !_state.value.soundOnly }?.let { heightSum += it; n++; rateSum += stats.pictureRate() ?: 0 }
                if (troubleAt > 0) { Diag.log("tv", "${label(_state.value.channel)}: plays again after ${(t - troubleAt) / 1000} s (${step?.name?.lowercase()})"); troubleAt = 0 }
                if (stopAt > 0) { stopped += t - stopAt; stopAt = 0 }
                if (steady >= 10 && t >= nextAt) { nextAt = t + EVERY_MS; line() }
            } else { lastTick = 0; steady = 0; if (buffering && pictureAt > 0 && stopAt == 0L) { stopAt = t; stops++ } }
        }
        private fun line() {
            val p = exo ?: return; val c = _state.value.channel ?: return
            Diag.log("sum", "TV ${label(c)} | link ${_state.value.source + 1} of ${c.sources.size} | " + TvLog.line(stats.summary(p)))
            val o = runCatching { outputLine() }.getOrDefault("?"); if (o != out) { out = o; Diag.log("sound", "TV sound goes to: $o") }
        }
        fun close(c: TvChannel) {
            if (openedAt == 0L) return
            // (A web page isn't measured: nothing true could be said here.)
            if (pictureAt == 0L && web.shown) { openedAt = 0; out = ""; return }
            if (watched >= 10_000) line()
            Diag.log("tv", "close: ${label(c)}, watched ${watched / 60_000} min ${watched / 1000 % 60} s, first picture ${if (pictureAt > 0) "after ${(pictureAt - openedAt) / 100 / 10.0} s" else "never"}, $stops pauses to load (${stopped / 1000} s)" + if (n > 0) ", on average ${heightSum / n}p ${TvLog.rate(rateSum / n) ?: ""}" else "")
            openedAt = 0; out = ""
        }
    }
    private val report = Report()

    // ---------------------------------------------------------------- once a second

    private fun startTicking() {
        if (ticker?.isActive == true) return
        ticker = scope.launch { while (isActive) {
            runCatching { tick() }.onFailure { Diag.log("tv", "tick: $it") }
            // Paused for a while: rest. (A live playlist would be loaded again and again.)
            val p = exo ?: break
            if (!p.playWhenReady && pausedAt > 0 && now() - pausedAt > PAUSE_MS) { p.stop(); break }
            delay(1_000)
        } }
    }

    private var steadyPicture = 0; private var steadyHeight = 0
    private fun tick() {
        val p = exo ?: return; val t = now(); val s = _state.value
        if (s.channel == null) return
        val frames = if (surface && !s.soundOnly && s.picture) p.videoDecoderCounters?.let { it.ensureUpdated(); it.renderedOutputBufferCount } else null
        val shouldMove = p.playWhenReady && p.playbackState == Player.STATE_READY && p.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
        if (p.isPlaying) {
            recovery.playing(t); if (recovery.current == null) wake.release()
            if (s.step != recovery.current && !s.gaveUp) _state.update { it.copy(step = recovery.current) }
        }
        if (freeze.frozen(t, shouldMove, p.currentPosition, frames)) trouble(Trouble.FROZEN)
        else if (p.playWhenReady && p.playbackState == Player.STATE_BUFFERING && bufferingSince > 0 && t - bufferingSince > STALL_MS) { bufferingSince = t; trouble(Trouble.STALLED) }
        stats.countFrames(t, frames)
        _info.value = stats.read(p)
        report.tick(t, p.isPlaying, p.playWhenReady && p.playbackState == Player.STATE_BUFFERING)
        // The quality seen, for the channel list: once the picture has held it for a few seconds.
        val h = s.videoHeight
        if (p.isPlaying && !s.soundOnly && h > 0 && s.chosenHeight == null) {
            // (The same size all the time: a picture that has just changed starts counting again.)
            if (h != steadyHeight) { steadyHeight = h; steadyPicture = 0 }
            val key = s.channel.sources.getOrNull(s.source)?.let(::linkKey)
            if (steadyPicture == 7) s.channel.sources.getOrNull(s.source)?.let(repo::linkPlayed)
            if (++steadyPicture == 8 && key != null && repo.memory(s.channel.id).seenBy[key] != h) repo.remember(s.channel.id) { m -> m.copy(seenHeight = h, seenBy = (m.seenBy.filterKeys { k -> k.length > 3 } + (key to h))) }
        } else steadyPicture = 0
    }

    private fun now() = SystemClock.elapsedRealtime()

    private val stats = Stats()

    /** Collects what the player reports about the stream. */
    private inner class Stats : AnalyticsListener {
        private var video: Format? = null; private var audio: Format? = null
        private var decoder: String? = null; private var dropped = 0; private var pauses = 0; private var ready = false
        private var bandwidth: Long? = null
        private val pauseTimes = ArrayDeque<Long>()
        /** Bytes and seconds of the last pieces loaded, for the measured bitrate. */
        private val pieces = ArrayDeque<Pair<Long, Long>>()
        private val shown = ArrayDeque<Pair<Long, Int>>()
        /** The same for the sound's and the picture's own pieces, when they come apart. */
        private val soundPieces = ArrayDeque<Pair<Long, Long>>(); private val picturePieces = ArrayDeque<Pair<Long, Long>>()
        private var soundDecoder: String? = null

        fun reset() { video = null; audio = null; decoder = null; soundDecoder = null; dropped = 0; pauses = 0; ready = false; pauseTimes.clear(); pieces.clear(); soundPieces.clear(); picturePieces.clear(); shown.clear() }
        private fun rateOf(l: Collection<Pair<Long, Long>>): Int? = l.sumOf { it.second }.takeIf { it > 0 }?.let { ms -> (l.sumOf { it.first } * 8 * 1000 / ms).toInt() }
        fun pictureRate(): Int? = rateOf(picturePieces) ?: rateOf(pieces)

        override fun onAudioDecoderInitialized(e: AnalyticsListener.EventTime, name: String, atMs: Long, durationMs: Long) { soundDecoder = name }
        override fun onAudioTrackInitialized(e: AnalyticsListener.EventTime, a: AudioSink.AudioTrackConfig) { Diag.log("sound", "TV sound output opened: encoding ${a.encoding}, ${a.sampleRate} Hz, ${Integer.bitCount(a.channelConfig)} channels, buffer ${a.bufferSize}${if (a.offload) ", offload" else ""}${if (a.tunneling) ", tunneling" else ""}") }
        override fun onAudioUnderrun(e: AnalyticsListener.EventTime, bufferSize: Int, bufferMs: Long, sinceMs: Long) { Diag.log("sound", "TV sound ran dry (buffer ${bufferMs} ms, fed ${sinceMs} ms ago)") }
        override fun onAudioSinkError(e: AnalyticsListener.EventTime, x: Exception) { Diag.log("sound", "TV sound output: ${x.javaClass.simpleName}") }
        override fun onAudioCodecError(e: AnalyticsListener.EventTime, x: Exception) { Diag.log("sound", "TV sound decoder: ${x.javaClass.simpleName}") }

        fun summary(p: ExoPlayer): TvLog.Summary {
            val s = _state.value; val v = if (s.soundOnly) null else video ?: p.videoFormat; val a = audio ?: p.audioFormat
            fun part(f: Format?, sound: Boolean) = f?.codecs?.split(',')?.map { it.trim() }?.firstOrNull { MimeTypes.getMediaMimeType(it).let { m -> if (sound) MimeTypes.isAudio(m) else MimeTypes.isVideo(m) } } ?: f?.sampleMimeType?.substringAfter('/')
            val apart = soundPieces.isNotEmpty()
            return TvLog.Summary(
                s.videoWidth.takeIf { it > 0 && v != null }, s.videoHeight.takeIf { it > 0 && v != null }, part(v, false), decoder.takeIf { v != null }, if (v == null) null else decoder?.let(::isHardware),
                v?.frameRate?.takeIf { it > 0 }, countedFps(), v?.let(::colors), v?.let(::rate), if (apart) rateOf(picturePieces) else null,
                part(a, true), soundDecoder, a?.channelCount?.takeIf { it > 0 }, a?.sampleRate?.takeIf { it > 0 }, a?.let(::rate), if (apart) rateOf(soundPieces) else null, if (apart) null else rateOf(pieces),
                (p.totalBufferedDuration / 1000).toInt(), p.currentLiveOffset.takeIf { it != C.TIME_UNSET && it in 0..3_600_000 }?.let { (it / 1000).toInt() }, bandwidth, dropped, s.soundOnly,
            )
        }

        override fun onVideoInputFormatChanged(e: AnalyticsListener.EventTime, format: Format, r: DecoderReuseEvaluation?) {
            video = format; shown.clear()
            // (Some decoders go on with another size and never say so.)
            if (format.width > 0 && format.height > 0) _state.update { it.copy(videoWidth = format.width, videoHeight = format.height) }
        }
        override fun onAudioInputFormatChanged(e: AnalyticsListener.EventTime, format: Format, r: DecoderReuseEvaluation?) { audio = format }
        override fun onVideoDecoderInitialized(e: AnalyticsListener.EventTime, name: String, atMs: Long, durationMs: Long) { decoder = name }
        override fun onDroppedVideoFrames(e: AnalyticsListener.EventTime, n: Int, elapsedMs: Long) { dropped += n }
        override fun onBandwidthEstimate(e: AnalyticsListener.EventTime, loadMs: Int, bytes: Long, estimate: Long) { if (estimate > 0) { bandwidth = estimate; /* (nothing loaded: only what was assumed at the start) */ if (bytes > 0) keepSpeed(estimate) } }
        override fun onLoadError(e: AnalyticsListener.EventTime, l: LoadEventInfo, m: MediaLoadData, x: java.io.IOException, wasCanceled: Boolean) { if (m.trackType == C.TRACK_TYPE_AUDIO && !wasCanceled) m.trackFormat?.let { failedSounds += markOf(it) } }
        override fun onLoadCompleted(e: AnalyticsListener.EventTime, l: LoadEventInfo, m: MediaLoadData) {
            l.uri.host?.let(loadedFrom)
            if (m.trackType == C.TRACK_TYPE_AUDIO) m.trackFormat?.let { failedSounds -= markOf(it) }
            if (m.dataType != C.DATA_TYPE_MEDIA || m.mediaEndTimeMs == C.TIME_UNSET) return
            val ms = m.mediaEndTimeMs - m.mediaStartTimeMs
            if (ms !in 200..60_000) return
            pieces.addLast(l.bytesLoaded to ms); while (pieces.size > 8) pieces.removeFirst()
            val own = when (m.trackType) { C.TRACK_TYPE_AUDIO -> soundPieces; C.TRACK_TYPE_VIDEO -> picturePieces; else -> if (soundPieces.isNotEmpty()) picturePieces else return }
            own.addLast(l.bytesLoaded to ms); while (own.size > 8) own.removeFirst()
        }
        override fun onPlaybackStateChanged(e: AnalyticsListener.EventTime, state: Int) {
            if (state == Player.STATE_READY) ready = true
            else if (state == Player.STATE_BUFFERING && ready && exo?.playWhenReady == true && stepJob?.isActive != true) { pauses++; pauseTimes.addLast(now()); while (pauseTimes.size > 20) pauseTimes.removeFirst() }
        }

        fun countFrames(t: Long, frames: Int?) {
            if (frames == null || exo?.isPlaying != true) { shown.clear(); return }
            if (shown.lastOrNull()?.let { it.second > frames } == true) shown.clear()
            shown.addLast(t to frames); while (shown.size > 6) shown.removeFirst()
        }
        private fun countedFps(): Float? {
            if (shown.size < 5) return null
            val (t0, f0) = shown.first(); val (t1, f1) = shown.last()
            return usualFps((f1 - f0) * 1000f / (t1 - t0))
        }

        fun read(p: ExoPlayer): TvStreamInfo {
            val s = _state.value; val v = if (s.soundOnly) null else video ?: p.videoFormat; val a = audio ?: p.audioFormat
            val declared = listOfNotNull(v?.let(::rate), a?.let(::rate)).takeIf { (v == null || rate(v) != null) && it.isNotEmpty() }?.sum()?.toLong()
            // (Sound and picture in pieces of their own play side by side: their rates add up.)
            val measured = (rateOf(soundPieces)?.let { a2 -> rateOf(picturePieces)?.let { a2 + it } } ?: rateOf(pieces))?.toLong()
            val bitrate = declared ?: measured
            val buffer = (p.totalBufferedDuration / 1000).toInt()
            val t = now(); val lately = pauseTimes.count { t - it < 120_000 }
            val step = s.step
            // Nothing is loading: no figure is live, and saying "catching up" would be wrong.
            if (s.gaveUp || p.playbackState == Player.STATE_IDLE && step == null) return TvStreamInfo(
                versions = s.heights.size, chosenHeight = s.chosenHeight, source = s.source + 1, sources = s.channel?.sources?.size ?: 1, host = s.channel?.sources?.getOrNull(s.source)?.url?.let(TvGuide::hostOf), pauses = pauses,
                health = TvStreamInfo.Health.STOPPED, reason = if (s.refused) TvStreamInfo.Reason.REFUSED else if (s.gaveUp) TvStreamInfo.Reason.GAVE_UP else TvStreamInfo.Reason.PAUSED,
            )
            val (health, reason) = when {
                step == Step.WAIT_FOR_INTERNET -> TvStreamInfo.Health.WEAK to TvStreamInfo.Reason.NO_INTERNET
                step == Step.BACKUP -> TvStreamInfo.Health.CATCHING_UP to TvStreamInfo.Reason.OTHER_LINK
                step == Step.LOWER -> TvStreamInfo.Health.CATCHING_UP to TvStreamInfo.Reason.SMALLER
                step == Step.REJOIN || step == Step.RELOAD -> TvStreamInfo.Health.CATCHING_UP to TvStreamInfo.Reason.REJOINING
                step != null || p.playbackState == Player.STATE_BUFFERING -> TvStreamInfo.Health.CATCHING_UP to TvStreamInfo.Reason.LOADING
                lately >= 3 -> TvStreamInfo.Health.WEAK to TvStreamInfo.Reason.OFTEN_PAUSED
                bandwidth != null && bitrate != null && bandwidth!! < bitrate * 11 / 10 -> TvStreamInfo.Health.WEAK to TvStreamInfo.Reason.SLOW_CONNECTION
                p.isPlaying && buffer < 3 -> TvStreamInfo.Health.WEAK to TvStreamInfo.Reason.LOW_BUFFER
                else -> TvStreamInfo.Health.STEADY to null
            }
            return TvStreamInfo(
                width = s.videoWidth.takeIf { it > 0 && v != null }, height = s.videoHeight.takeIf { it > 0 && v != null },
                fps = v?.frameRate?.takeIf { it > 1 }?.let(::usualFps) ?: countedFps(),
                videoFormat = v?.let(::videoName), hardware = if (v == null) null else decoder?.let(::isHardware), colors = v?.let(::colors),
                versions = s.heights.size, chosenHeight = s.chosenHeight,
                audioFormat = a?.let(::audioName), audioChannels = a?.channelCount?.takeIf { it > 0 }, sampleRate = a?.sampleRate?.takeIf { it > 0 },
                audioLanguage = s.audio.firstOrNull { it.selected }?.language?.takeIf { it != "und" },
                bitrate = bitrate, connection = bandwidth, bufferSec = buffer,
                behindSec = p.currentLiveOffset.takeIf { it != C.TIME_UNSET && it in 0..3_600_000 }?.let { (it / 1000).toInt() },
                skipped = if (v == null) null else dropped, pauses = pauses,
                source = s.source + 1, sources = s.channel?.sources?.size ?: 1, host = s.channel?.sources?.getOrNull(s.source)?.url?.let(TvGuide::hostOf),
                health = health, reason = reason,
            )
        }
        private fun rate(f: Format): Int? = (f.averageBitrate.takeIf { it > 0 } ?: f.bitrate.takeIf { it > 0 })
    }

    companion object {
        const val ACTION_TV = "com.israeliradio.app.TV"
        private const val STALL_MS = 15_000L
        /** A website may ask to be left alone; for longer than this nobody is kept waiting. */
        private const val LONGEST_WAIT_MS = 120_000L
        private const val EVERY_MS = 5 * 60_000L
        /** Where the sound goes when several are connected: headphones before the TV they hang on. */
        private val EXTERNAL = listOf(android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 26, 27, android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET, android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES, android.media.AudioDeviceInfo.TYPE_USB_DEVICE, android.media.AudioDeviceInfo.TYPE_USB_HEADSET, android.media.AudioDeviceInfo.TYPE_HDMI, android.media.AudioDeviceInfo.TYPE_HDMI_ARC, 29)
        private const val PAUSE_MS = 90_000L
        private const val AWAY_MS = 10 * 60_000L
        private val AGENT = "OnAir/${com.israeliradio.app.BuildConfig.VERSION_NAME} (Android)"
        private val USUAL = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f)

        /** The broadcast rate a counted or declared number stands for (24.98 → 25). */
        fun usualFps(x: Float): Float = USUAL.minBy { kotlin.math.abs(it - x) }.takeIf { kotlin.math.abs(it - x) <= x * 0.012f } ?: (Math.round(x * 10) / 10f)

        fun videoName(f: Format): String? {
            val m = MimeTypes.getMediaMimeType(f.codecs?.split(',')?.firstOrNull { MimeTypes.isVideo(MimeTypes.getMediaMimeType(it.trim())) }?.trim()) ?: f.sampleMimeType
            return when (m) {
                MimeTypes.VIDEO_H264 -> "H.264"; MimeTypes.VIDEO_H265 -> "H.265 (HEVC)"; MimeTypes.VIDEO_AV1 -> "AV1"; MimeTypes.VIDEO_VP9 -> "VP9"; MimeTypes.VIDEO_VP8 -> "VP8"
                MimeTypes.VIDEO_MPEG2 -> "MPEG-2"; MimeTypes.VIDEO_DOLBY_VISION -> "Dolby Vision"; null -> null; else -> m.substringAfter('/').uppercase(Locale.ROOT)
            }
        }
        fun audioName(f: Format): String? = when (f.sampleMimeType) {
            MimeTypes.AUDIO_AAC -> if (f.codecs?.startsWith("mp4a.40.5") == true || f.codecs?.startsWith("mp4a.40.29") == true) "HE-AAC" else "AAC"
            MimeTypes.AUDIO_AC3 -> "AC-3 (Dolby Digital)"; MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "E-AC-3 (Dolby Digital Plus)"
            MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_MPEG_L2 -> "MP3"; MimeTypes.AUDIO_OPUS -> "Opus"; null -> null; else -> f.sampleMimeType!!.substringAfter('/').uppercase(Locale.ROOT)
        }
        private fun colors(f: Format): String? {
            if (f.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION) return "Dolby Vision"
            val c = f.colorInfo ?: return null
            return when (c.colorTransfer) { C.COLOR_TRANSFER_ST2084 -> "HDR10"; C.COLOR_TRANSFER_HLG -> "HLG (HDR)"; Format.NO_VALUE -> null; else -> "SDR" }
        }
        private fun isHardware(name: String): Boolean {
            if (Build.VERSION.SDK_INT >= 29) runCatching { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.firstOrNull { it.name == name } }.getOrNull()?.let { return it.isHardwareAccelerated }
            val n = name.lowercase(Locale.ROOT)
            return !(n.startsWith("omx.google.") || n.startsWith("c2.android.") || n.startsWith("c2.google.") || ".sw." in n)
        }
    }
}

/**
 * What the player does with an answer it didn't want. "You may not have this" is taken as said: the
 * piece isn't asked for again, nor are other qualities of it. "Too many requests" is waited out as
 * long as the website asks (when that is short). Everything else gets the player's usual three tries.
 */
@OptIn(UnstableApi::class)
internal object Politely : DefaultLoadErrorHandlingPolicy(3) {
    private fun answer(e: java.io.IOException) = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()

    override fun getFallbackSelectionFor(options: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.FallbackOptions, info: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo) =
        if (answer(info.exception)?.responseCode in REFUSALS) null else super.getFallbackSelectionFor(options, info)

    override fun getRetryDelayMsFor(info: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val a = answer(info.exception)
        if (a?.responseCode in REFUSALS) return C.TIME_UNSET
        if (a?.responseCode == 429) askedToWait(a)?.let { return if (it <= 10_000) maxOf(it, super.getRetryDelayMsFor(info)) else C.TIME_UNSET }
        return super.getRetryDelayMsFor(info)
    }

    /** What the website wrote under "Retry-After", in milliseconds. */
    fun askedToWait(e: HttpDataSource.InvalidResponseCodeException?): Long? =
        e?.headerFields?.entries?.firstOrNull { it.key.equals("Retry-After", true) }?.value?.firstOrNull()?.let { com.israeliradio.app.songinfo.PoliteGate.parseRetryAfter(it) }
}

/** What a channel may start with, in bits a second: a little under what was [measured] the last time, and never so much that a slower day means waiting. */
internal fun startSpeed(measured: Long): Long = (measured * 3 / 4).coerceIn(600_000, 20_000_000)
