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

/** A sound or subtitle track the channel offers. */
data class TvTrack(val id: String, val language: String?, val label: String?, val selected: Boolean)

/** What the TV screens show about the channel being watched. */
data class TvState(
    val channel: TvChannel? = null,
    /** Which of the channel's links plays. */
    val source: Int = 0,
    val wantsToPlay: Boolean = false,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    /** A picture has been shown since the channel was opened. */
    val picture: Boolean = false,
    val soundOnly: Boolean = false,
    /** What is being tried to get the picture back; null while all is well. */
    val step: Step? = null,
    /** Picture heights to choose from, best first. */
    val heights: List<Int> = emptyList(),
    /** The height chosen by hand; null = automatic. */
    val chosenHeight: Int? = null,
    val audio: List<TvTrack> = emptyList(),
    val subtitles: List<TvTrack> = emptyList(),
    val size: PictureSize = PictureSize.FIT,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
) {
    val gaveUp: Boolean get() = step == Step.GIVE_UP
}

/** Live technical details of the channel; null means the channel doesn't report it. */
data class TvStreamInfo(
    val width: Int? = null, val height: Int? = null,
    val fps: Float? = null,
    val videoFormat: String? = null,
    /** true = a special chip, false = the main processor. */
    val hardware: Boolean? = null,
    /** "SDR", "HDR10", "HLG", "Dolby Vision". */
    val colors: String? = null,
    val versions: Int = 0, val chosenHeight: Int? = null,
    val audioFormat: String? = null, val audioChannels: Int? = null, val sampleRate: Int? = null, val audioLanguage: String? = null,
    val bitrate: Long? = null,
    val connection: Long? = null,
    val bufferSec: Int? = null, val behindSec: Int? = null,
    val skipped: Int? = null, val pauses: Int = 0,
    val source: Int = 1, val sources: Int = 1, val host: String? = null,
    val health: Health = Health.STEADY, val reason: Reason? = null,
) {
    enum class Health { STEADY, CATCHING_UP, WEAK }
    enum class Reason { LOADING, REJOINING, OTHER_LINK, SMALLER, NO_INTERNET, LOW_BUFFER, SLOW_CONNECTION, OFTEN_PAUSED }
}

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

    /** Pauses the radio (set by the app). */
    var pauseRadio: () -> Unit = {}
    /** The channels CH+ and CH− go through, in order (set by the screen; the group being watched). */
    var zapList: List<String> = emptyList()

    private var exo: ExoPlayer? = null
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

    // ---------------------------------------------------------------- opening a channel

    fun play(channel: TvChannel, source: Int = 0, soundOnly: Boolean = _state.value.soundOnly) {
        if (channel.sources.isEmpty()) return
        pauseRadio()
        val before = _state.value.channel
        if (before != null && before.id != channel.id) previousId = before.id
        val mem = repo.memory(channel.id)
        order = fallbackOrder(channel.sources, source)
        recovery.opened(order.size - 1)
        stepJob?.cancel(); autoPaused = false; pausedAt = 0; undTried = false
        _state.value = TvState(channel = channel, source = order.first(), wantsToPlay = true, buffering = true, soundOnly = soundOnly, size = mem.size)
        stats.reset(); freeze.reset(); bufferingSince = 0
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
        repo.watched(channel.id)
        Diag.log("tv", "channel ${label(channel)} opened" + if (source > 0) " (link ${source + 1})" else "")
        startTicking()
        if (soundOnly) startService()
    }

    /** Only the channel's number (or place) goes into the log: never its link. */
    private fun label(c: TvChannel?) = c?.number?.toString() ?: c?.let { "#" + (repo.all.value.indexOfFirst { x -> x.id == it.id } + 1) } ?: "-"

    private fun load(p: ExoPlayer) {
        val c = _state.value.channel ?: return
        val s = c.sources.getOrNull(_state.value.source) ?: return
        val headers = buildMap { s.referrer?.let { put("Referer", it) } }
        val data = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(http).setUserAgent(s.userAgent ?: AGENT).setDefaultRequestProperties(headers))
        val policy = object : DefaultLoadErrorHandlingPolicy(3) {}
        val item = MediaItem.Builder().setMediaId(c.id).setUri(s.url).setMediaMetadata(metadata(c, null))
            .apply { if (s.url.substringBefore('?').endsWith(".m3u8", true)) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()
        // A fresh decoder for each link: some devices show the next picture wrongly in one that is used again.
        p.stop()
        p.setMediaSource(DefaultMediaSourceFactory(data).setLoadErrorHandlingPolicy(policy).createMediaSource(item), true)
        p.prepare()
    }

    private fun metadata(c: TvChannel, title: String?): MediaMetadata {
        val name = c.displayName(isHebrewUi(context))
        return MediaMetadata.Builder().setTitle(title ?: name).setArtist(if (title != null) name else null).setStation(name)
            .setArtworkUri(c.logo?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }).setMediaType(MediaMetadata.MEDIA_TYPE_TV_CHANNEL).build()
    }

    /** The programme on now, for the notification and the lock screen (sound only). */
    fun setProgram(title: String?) {
        val p = exo ?: return; val c = _state.value.channel ?: return
        if (!_state.value.soundOnly) return
        val item = p.currentMediaItem ?: return
        val meta = metadata(c, title)
        if (item.mediaId == c.id && item.mediaMetadata != meta) p.replaceMediaItem(p.currentMediaItemIndex, item.buildUpon().setMediaMetadata(meta).build())
    }

    private fun build(): ExoPlayer {
        val load = DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 60_000, 1_500, 4_000).setPrioritizeTimeOverSizeThresholds(false).build()
        val p = ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true))
            .setLoadControl(load)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        p.addListener(events); p.addAnalyticsListener(stats)
        _player.value = p
        return p
    }

    private fun openSession(p: ExoPlayer) {
        if (session != null) return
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
        override fun seekToNext() { zap(1) }
        override fun seekToPrevious() { zap(-1) }
        override fun seekToNextMediaItem() { zap(1) }
        override fun seekToPreviousMediaItem() { zap(-1) }
        override fun play() { resume() }
        override fun setPlayWhenReady(playWhenReady: Boolean) { if (playWhenReady) resume() else this@TvEngine.pause() }
        override fun pause() { this@TvEngine.pause() }
        override fun stop() { this@TvEngine.stop() }
    }

    // ---------------------------------------------------------------- the viewer's buttons

    /** The next (+1) or previous (−1) channel, going round at the ends. */
    fun zap(delta: Int) {
        val shown = repo.channels.value
        // (A list of one leads nowhere: then all channels.)
        val list = zapList.mapNotNull { id -> shown.firstOrNull { it.id == id } }.takeIf { it.size > 1 } ?: shown
        if (list.isEmpty()) return
        val i = list.indexOfFirst { it.id == _state.value.channel?.id }
        play(list[if (i < 0) 0 else (i + delta).mod(list.size)])
    }

    /** Back to the channel watched before this one. */
    fun lastChannel(): Boolean {
        val id = previousId ?: repo.prefs.value.recent.firstOrNull { it != _state.value.channel?.id } ?: return false
        play(repo.all.value.firstOrNull { it.id == id } ?: return false)
        return true
    }

    fun pause() { val p = exo ?: return; pausedAt = now(); p.playWhenReady = false }

    fun resume() {
        val p = exo ?: return
        if (_state.value.gaveUp || p.playbackState == Player.STATE_IDLE) { retry(); return }
        pauseRadio()
        // Live TV isn't paused for later: after a moment it goes on with what is on now.
        if (pausedAt > 0 && now() - pausedAt > 8_000) p.seekToDefaultPosition()
        pausedAt = 0; autoPaused = false
        p.playWhenReady = true
        startTicking()
    }

    fun togglePlay() { if (_state.value.wantsToPlay && !_state.value.gaveUp) pause() else resume() }

    /** "Try again": the channel from the beginning, on the same link. */
    fun retry() { val s = _state.value; s.channel?.let { play(it, s.source) } }

    fun useSource(i: Int) { _state.value.channel?.let { play(it, i) } }

    fun setSoundOnly(on: Boolean) {
        val p = exo ?: return
        _state.update { it.copy(soundOnly = on, picture = if (on) false else it.picture) }
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, on).build()
        freeze.reset()
        if (on) startService() else stopService()
    }

    /** At most this height (null = automatic), until another channel is opened. */
    fun setHeight(h: Int?) {
        val p = exo ?: return
        _state.update { it.copy(chosenHeight = h) }
        val b = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).setMaxVideoBitrate(Int.MAX_VALUE).clearVideoSizeConstraints()
        if (h != null) for (g in p.currentTracks.groups) if (g.type == C.TRACK_TYPE_VIDEO) {
            val best = (0 until g.length).filter { g.isTrackSupported(it) && g.getTrackFormat(it).height == h }
            if (best.isNotEmpty()) { b.setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, best)); break }
        }
        p.trackSelectionParameters = b.build()
    }

    fun setAudio(t: TvTrack) = choose(C.TRACK_TYPE_AUDIO, t).also { c -> if (c != null) repo.remember(c.id) { it.copy(audio = t.language) } }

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

    /** The app isn't visible any more (a mini window counts as visible). */
    fun onBackground(isBox: Boolean) {
        val s = _state.value
        if (s.channel == null || (s.soundOnly && !isBox)) return
        if (isBox) { stop(); return }
        autoPaused = s.wantsToPlay && !s.gaveUp
        pausedAt = now(); awayAt = pausedAt
        // Nobody sees it: nothing loads, nothing ticks, nothing is tried again, and a headset's button goes to the radio.
        ticker?.cancel(); stepJob?.cancel(); waitForInternet(false); wake.release()
        exo?.let { it.playWhenReady = false; it.stop() }
        session?.release(); session = null
    }

    /** The mini window was closed by its X: that means "enough". */
    fun dismissed() { autoPaused = false }

    fun onForeground() {
        val s = _state.value
        if (s.channel == null || s.soundOnly) return
        exo?.let { openSession(it) }
        if (!autoPaused) return
        autoPaused = false
        // Back after a while: the channel waits for you to press play.
        if (now() - awayAt < AWAY_MS) retry()
    }

    /** The radio (or a podcast) starts playing: TV stops. */
    fun stopForRadio() { if (_state.value.channel != null) { Diag.log("tv", "stopped for the radio"); stop() } }

    fun stop() {
        val c = _state.value.channel ?: return
        previousId = c.id
        ticker?.cancel(); stepJob?.cancel(); autoPaused = false; wake.release()
        stopService()
        session?.release(); session = null
        _player.value = null
        exo?.release(); exo = null
        _state.value = TvState(); _info.value = null
        waitForInternet(false)
        Diag.log("tv", "channel ${label(c)} closed")
    }

    private fun startService() { runCatching { context.startService(Intent(context, TvService::class.java)) }.onFailure { Diag.log("tv", "sound-only service: ${it.javaClass.simpleName}") } }
    private fun stopService() { runCatching { context.stopService(Intent(context, TvService::class.java)) } }

    // ---------------------------------------------------------------- trouble

    private fun trouble(why: Trouble, detail: String = "") {
        val p = exo ?: return; val s = _state.value
        if (s.channel == null || !p.playWhenReady || stepJob?.isActive == true || s.gaveUp) return
        val lower = nextLower(p)
        val step = recovery.trouble(why, now(), online(), lower != null)
        Diag.log("tv", "channel ${label(s.channel)}: ${why.name.lowercase()}${if (detail.isEmpty()) "" else " ($detail)"} → ${step.name.lowercase()}")
        _state.update { it.copy(step = step) }
        freeze.reset(); bufferingSince = 0
        if (s.soundOnly && step != Step.GIVE_UP) wake.hold(if (step == Step.WAIT_FOR_INTERNET) 120_000 else 45_000)
        stepJob = scope.launch {
            when (step) {
                // (A picture that stands still has no error to clear: prepare alone would do nothing.)
                Step.RETRY -> { delay(800); if (p.playbackState != Player.STATE_IDLE) p.seekToDefaultPosition(); p.prepare() }
                Step.REJOIN -> { p.seekToDefaultPosition(); p.prepare() }
                Step.RELOAD -> { delay(1_000); load(p) }
                Step.LOWER -> {
                    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).setMaxVideoSize(Int.MAX_VALUE, lower ?: Int.MAX_VALUE).build()
                    _state.update { it.copy(chosenHeight = null) }
                    p.seekToDefaultPosition(); p.prepare()
                }
                Step.BACKUP -> {
                    val at = order.indexOf(_state.value.source)
                    val next = order.getOrNull(at + 1)
                    if (next != null) { _state.update { it.copy(source = next) }; stats.reset(); load(p) }
                }
                Step.GIVE_UP -> { p.stop(); _state.update { it.copy(buffering = false, playing = false) } }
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

    private fun waitForInternet(on: Boolean) {
        val c = cm ?: return
        if (!on) { watcher?.let { runCatching { c.unregisterNetworkCallback(it) } }; watcher = null; return }
        if (watcher != null) return
        watcher = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch {
                    if (watcher == null) return@launch
                    waitForInternet(false)
                    delay(1_200)
                    val p = exo ?: return@launch
                    recovery.online(); _state.update { it.copy(step = recovery.current) }
                    load(p)
                }
            }
        }.also { cb -> runCatching { c.registerDefaultNetworkCallback(cb) }.onFailure { watcher = null } }
    }

    private val events = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            _state.update { it.copy(wantsToPlay = playWhenReady) }
            // Another app (or a call) took the sound.
            if (!playWhenReady && pausedAt == 0L) pausedAt = now()
            if (playWhenReady) startTicking()
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) { _state.update { it.copy(playing = isPlaying) } }
        override fun onPlaybackStateChanged(state: Int) {
            _state.update { it.copy(buffering = state == Player.STATE_BUFFERING) }
            if (state == Player.STATE_BUFFERING) { if (bufferingSince == 0L) bufferingSince = now() } else bufferingSince = 0
            if (state == Player.STATE_ENDED) trouble(Trouble.ENDED)
        }
        override fun onRenderedFirstFrame() { _state.update { it.copy(picture = true) } }
        override fun onVideoSizeChanged(v: VideoSize) { if (v.width > 0) _state.update { it.copy(videoWidth = v.width, videoHeight = v.height) } }
        override fun onTracksChanged(tracks: Tracks) = readTracks(tracks)
        override fun onPlayerError(e: PlaybackException) {
            val http = generateSequence(e.cause) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
            val why = when {
                e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> Trouble.BEHIND_LIVE
                http != null && http in 400..499 -> Trouble.REFUSED
                e.errorCode in 2000..2999 -> Trouble.SEGMENT
                e.errorCode in 3000..4999 -> Trouble.UNREADABLE
                else -> Trouble.OTHER
            }
            // (Only the kind of error: messages can hold the link.)
            trouble(why, listOfNotNull(e.errorCodeName.removePrefix("ERROR_CODE_").lowercase(), http?.let { "HTTP $it" }).joinToString(" "))
        }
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
                    C.TRACK_TYPE_AUDIO -> audio += TvTrack("$gi:$i", f.language, f.label, g.isTrackSelected(i))
                    C.TRACK_TYPE_TEXT -> text += TvTrack("$gi:$i", f.language, f.label, g.isTrackSelected(i))
                }
            }
        }
        // Versions of one sound in several bitrates are one choice.
        val sounds = audio.groupBy { (it.language ?: "") + "|" + (it.label ?: "") }.values.map { l -> l.firstOrNull { it.selected } ?: l.first() }
        _state.update { it.copy(heights = heights.toList(), audio = sounds, subtitles = text) }
        // Subtitles without a language were chosen here before: a preference can't name them, so they are picked by hand.
        if (!undTried && text.isNotEmpty()) _state.value.channel?.let { c ->
            undTried = true
            if (repo.memory(c.id).subtitles == "und" && text.none { it.selected }) text.firstOrNull { it.language == null || it.language == "und" }?.let { choose(C.TRACK_TYPE_TEXT, it) }
        }
    }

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

    private var steadyPicture = 0
    private fun tick() {
        val p = exo ?: return; val t = now(); val s = _state.value
        if (s.channel == null) return
        val frames = if (surface && !s.soundOnly && s.picture) p.videoDecoderCounters?.let { it.ensureUpdated(); it.renderedOutputBufferCount } else null
        val shouldMove = p.playWhenReady && p.playbackState == Player.STATE_READY && p.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
        if (p.isPlaying) {
            recovery.playing(t); if (recovery.current == null) wake.release()
            if (s.step != recovery.current && s.step != Step.GIVE_UP) _state.update { it.copy(step = recovery.current) }
        }
        if (freeze.frozen(t, shouldMove, p.currentPosition, frames)) trouble(Trouble.FROZEN)
        else if (p.playWhenReady && p.playbackState == Player.STATE_BUFFERING && bufferingSince > 0 && t - bufferingSince > STALL_MS) { bufferingSince = t; trouble(Trouble.STALLED) }
        stats.countFrames(t, frames)
        val i = stats.read(p)
        _info.value = i
        // The quality seen, for the channel list: once the picture has held it for a few seconds.
        val h = s.videoHeight
        if (p.isPlaying && !s.soundOnly && h > 0 && s.chosenHeight == null) {
            if (++steadyPicture == 8 && repo.memory(s.channel.id).seenHeight != h) repo.remember(s.channel.id) { it.copy(seenHeight = h) }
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

        fun reset() { video = null; audio = null; decoder = null; dropped = 0; pauses = 0; ready = false; pauseTimes.clear(); pieces.clear(); shown.clear() }

        override fun onVideoInputFormatChanged(e: AnalyticsListener.EventTime, format: Format, r: DecoderReuseEvaluation?) { video = format; shown.clear() }
        override fun onAudioInputFormatChanged(e: AnalyticsListener.EventTime, format: Format, r: DecoderReuseEvaluation?) { audio = format }
        override fun onVideoDecoderInitialized(e: AnalyticsListener.EventTime, name: String, atMs: Long, durationMs: Long) { decoder = name }
        override fun onDroppedVideoFrames(e: AnalyticsListener.EventTime, n: Int, elapsedMs: Long) { dropped += n }
        override fun onBandwidthEstimate(e: AnalyticsListener.EventTime, loadMs: Int, bytes: Long, estimate: Long) { if (estimate > 0) bandwidth = estimate }
        override fun onLoadCompleted(e: AnalyticsListener.EventTime, l: LoadEventInfo, m: MediaLoadData) {
            if (m.dataType != C.DATA_TYPE_MEDIA || m.mediaEndTimeMs == C.TIME_UNSET) return
            val ms = m.mediaEndTimeMs - m.mediaStartTimeMs
            if (ms in 200..60_000) { pieces.addLast(l.bytesLoaded to ms); while (pieces.size > 8) pieces.removeFirst() }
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
            val measured = pieces.sumOf { it.second }.takeIf { it > 0 }?.let { ms -> pieces.sumOf { it.first } * 8 * 1000 / ms }
            val bitrate = declared ?: measured
            val buffer = (p.totalBufferedDuration / 1000).toInt()
            val t = now(); val lately = pauseTimes.count { t - it < 120_000 }
            val step = s.step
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
