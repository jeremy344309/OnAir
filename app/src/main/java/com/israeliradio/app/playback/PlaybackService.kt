package com.israeliradio.app.playback

import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle
import androidx.annotation.OptIn
import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.israeliradio.app.data.of
import com.israeliradio.app.data.SongLanguage
import com.israeliradio.app.songinfo.albumLine
import com.israeliradio.app.songinfo.yearsLine
import com.israeliradio.app.data.GENRES
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.israeliradio.app.MainActivity
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.data.Quality
import com.israeliradio.app.data.Station
import com.israeliradio.app.data.UserState
import com.israeliradio.app.widget.WidgetBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    private lateinit var player: ExoPlayer
    private lateinit var session: MediaLibrarySession
    private lateinit var resolver: StreamResolver
    /** The radio as the car and the phone's controls see it. */
    private lateinit var radioPlayer: Player
    private val carTv by lazy { CarTv(this, c) }
    /** A TV channel has the player's place (for the ears only, in the car): its own player answers the car then. */
    private var tvPlayer: Player? = null
    private val tvTitles = object : Player.Listener { override fun onMediaMetadataChanged(m: androidx.media3.common.MediaMetadata) = notifyInfo(force = true); override fun onMediaItemTransition(i: MediaItem?, reason: Int) = updateCustomLayout()
        override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) { if (!on && !player.playWhenReady) scheduleIdleStop() } }
    private val tvPlace = object : com.israeliradio.app.tv.TvEngine.CarHost {
        override fun inCar() = this@PlaybackService.inCar
        override fun take(p: Player) { tvPlayer = p; idleJob?.cancel(); p.addListener(tvTitles); session.player = p; updateCustomLayout(); notifyInfo(force = true); com.israeliradio.app.Diag.event(this@PlaybackService, "TV plays in the car") }
        override fun leave() { val p = tvPlayer ?: return; tvPlayer = null; p.removeListener(tvTitles); session.player = radioPlayer; updateCustomLayout(); notifyInfo(force = true); if (!player.playWhenReady) scheduleIdleStop() }
    }
    private fun tvPlays() = tvPlayer?.playWhenReady == true && !c.tv.state.value.gaveUp
    /** The radio is wanted again: TV gives the place back at once. */
    private fun radioAgain() { if (tvPlayer != null) c.tv.stopForRadio() }
    private lateinit var tracker: NowPlayingTracker
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate +
            kotlinx.coroutines.CoroutineExceptionHandler { _, e -> com.israeliradio.app.Diag.log("error", "player task failed: $e") },
    )
    private val c by lazy { applicationContext.container }

    /** Per-station stream fallback state. */
    private class StreamState(var candidates: List<String>, var index: Int = 0, var round: Int = 0, var failingSince: Long = 0L, var low: Boolean = false, var lowSince: Long = 0L)
    private val streams = ConcurrentHashMap<String, StreamState>()
    private var retryJob: Job? = null
    private val rebuffers = ArrayDeque<Long>()
    @Volatile private var wasReady = false
    private var pausedAt = 0L
    private var lastRecordedId: String? = null
    private var lastItemId: String? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val searchResults = ConcurrentHashMap<String, List<Station>>()
    private val eqEngine = EqualizerEngine()
    /** Android Auto (or a car's own media app) is connected to the player. */
    private val carControllers = java.util.concurrent.atomic.AtomicInteger(0)
    private val inCar get() = carControllers.get() > 0
    /** Song key → album art with people photos, for the car. */
    private val composites = ConcurrentHashMap<String, Pair<android.net.Uri, java.io.File>>()
    private val composing = ConcurrentHashMap.newKeySet<String>()
    private var lastInfoKey: String? = null
    private var lastCarKbps: Int? = null
    private var progressTick = 0
    /** How each station plays, for the diagnostic log. */
    private val playReport = PlayReport()
    private var fileNoted: String? = null
    /** The file or recording playing (id, position, length), so its spot is kept when you switch away. */
    private val meter = ListeningMeter { h -> c.appScope.launch { runCatching { c.listening.add(h) } } }
    private var lastOnDemand: Triple<String, Long, Long>? = null
    private var lastLoggedSong: String? = null
    private var lastOutputLine: String? = null
    /** Keeps the phone awake while waiting to reconnect (the player drops its own lock on an error). */
    private val retryHold by lazy { WakeHold(this, "reconnect") }
    /** Playback was held back by a phone call or similar (transient audio focus loss), since when. */
    private var suppressedAt = 0L
    /** Buffering right after jumping back to live isn't a dropout. */
    private var ignoreRebufferUntil = 0L

    /** Remembers where you are in a file or recording. */
    private fun saveProgress() {
        val st = currentStation() ?: return
        if (!st.isOnDemand) return
        val pos = player.currentPosition
        val dur = player.duration.takeIf { it > 0 } ?: ((st.durationSec ?: 0) * 1000L)
        if (pos < 1_000) return
        c.appScope.launch { c.positions.save(st.id, pos, dur) }
    }

    override fun onCreate() {
        super.onCreate()
        resolver = c.resolver
        alive = true
        player = buildPlayer()
        radioPlayer = SessionPlayer(player)
        session = MediaLibrarySession.Builder(this, radioPlayer, LibraryCallback())
            .setSessionActivity(
                PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .build()
        // The playing notification (also what Android shows on the lock screen): its own channel,
        // marked to be shown on the lock screen, and every notification posted as public.
        PlaybackNotifications.ensureChannel(this)
        setMediaNotificationProvider(
            PlaybackNotifications.PublicProvider(
                DefaultMediaNotificationProvider.Builder(this)
                    .setChannelId(PlaybackNotifications.CHANNEL_ID)
                    .setChannelName(R.string.notification_channel_playing)
                    .build().apply { setSmallIcon(R.drawable.ic_stat_radio) },
            ),
        )
        c.inCar = { inCar }; c.carHost = tvPlace
        // The star in the car follows your TV favorites too, and so does the list.
        scope.launch { c.tvChannels.prefs.map { it.favorites }.distinctUntilChanged().collect { f -> updateCustomLayout(); session.notifyChildrenChanged(CarTv.ROOT, f.size, null) } }
        scope.launch { kotlinx.coroutines.flow.combine(c.tvChannels.channels, c.user.tvTab) { l, on -> on && l.isNotEmpty() }.distinctUntilChanged().collect { session.notifyChildrenChanged(MediaIds.ROOT, 4, null) } }
        tracker = NowPlayingTracker(
            scope, c.schedules, c.songs, c.history,
            identifier = identifier,
            idMode = { c.user.songIdMode.value },
            playing = { isPlayingNow },
        ) { np -> applyNowPlaying(np) }
        tracker.swapped = SwappedStations(getSharedPreferences("stations", Context.MODE_PRIVATE))
        c.refreshNowPlaying = { tracker.manualRefresh() }
        c.pausePlayer = { player.pause() }; c.radioWantsToPlay = { player.playWhenReady }
        c.queue = { (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId } }
        c.testCarDisplay = { testCarDisplay() }
        // The car radio's text starts and stops with the connection and the settings, and goes on after a pause.
        scope.launch {
            kotlinx.coroutines.flow.combine(c.outputs.output, c.user.latinDevices, c.user.carLine, c.user.carLetters) { a, b, d, e -> listOf(a, b, d, e) }
                .distinctUntilChanged().collect { if (currentStation()?.let(::followSongs) == false) onDemandCarText() else tracker.current?.let { applyNowPlaying(it) } }
        }
        player.addListener(PlayerEvents())
        player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onAudioInputFormatChanged(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                format: androidx.media3.common.Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
            ) { monitor.audioFormat = format }
        })
        scope.launch { c.user.quality.collect { applyQuality(it) } }
        scope.launch { c.user.state.collect { updateCustomLayout() } }
        scope.launch { c.user.leveler.collect { applyFileGain() } }
        // Karaoke needs some sound in hand: it begins when there is enough, so nothing stops.
        scope.launch { c.karaoke.phase.collectLatest { p ->
            if (p == Karaoke.Phase.WAITING || p == Karaoke.Phase.OFF) ignoreRebufferUntil = maxOf(ignoreRebufferUntil, System.currentTimeMillis() + 20_000L)
            if (p == Karaoke.Phase.WAITING) { var n = 0; while (n++ < 60 && !(player.isPlaying && player.totalBufferedDuration >= 3_500)) kotlinx.coroutines.delay(250); c.karaoke.go() }
        } }
        // The equalizer of the output in use (phone speaker, headphones, each Bluetooth device, the car).
        scope.launch {
            kotlinx.coroutines.flow.combine(c.outputs.output, c.user.eq, c.user.eqOutputs) { out, base, own -> out.kind to (own[out.key] ?: base) }
                .distinctUntilChanged().collectLatest { (kind, eq) ->
                    eqEngine.set(eq.enabled, eq.gains)
                    // Said once per change that lasts: a car or headphones connecting jump back and forth.
                    kotlinx.coroutines.delay(3_000)
                    val line = "sound goes to $kind, equalizer ${if (eq.enabled) eq.preset else "off"}"
                    if (line != lastOutputLine) { lastOutputLine = line; com.israeliradio.app.Diag.log("play", line) }
                }
        }
        scope.launch {
            kotlinx.coroutines.flow.combine(c.user.carQuality, c.user.carPhotos, c.user.carWriters) { a, b, d -> Triple(a, b, d) }.collect { tracker.current?.let { applyNowPlaying(it) } }
        }
        scope.launch { c.user.carInfoTab.collect { if (::session.isInitialized) session.notifyChildrenChanged(MediaIds.ROOT, 4, null) } }
        scope.launch {
            c.user.state.map { s -> Triple(s.favorites.map { it.id }, s.recents.map { it.id }, s.myStreams.map { it.id }) }
                .distinctUntilChanged()
                .collect { (f, r, m) ->
                    if (!::session.isInitialized) return@collect
                    // (Only a change of the favorites: every station played changes "recently played", and would put the one you came from out of the queue.)
                    if (queuedFavorites != null && queuedFavorites != f) requeue(c.user.state.value.favorites)
                    queuedFavorites = f
                    session.notifyChildrenChanged(MediaIds.FAVORITES, f.size, null)
                    session.notifyChildrenChanged(MediaIds.RECENT, r.size, null)
                    session.notifyChildrenChanged(MediaIds.MY_STREAMS, m.size, null)
                    session.notifyChildrenChanged(MediaIds.BROWSE, 5, null)
                }
        }
        scope.launch { c.user.songIdMode.collect { tracker.refresh() } }
        scope.launch { c.user.songLanguage.collect { tracker.current?.let { applyNowPlaying(it) } } }
        // On-device music analysis (Settings → Music insights). Never allowed to affect playback.
        runCatching {
            scope.launch { c.user.musicInsightsSaved.collect { c.music.setEnabled(it) } }
            scope.launch {
                c.nowPlaying.collect { np -> c.music.setSong(np?.stationId ?: currentStation()?.id, np?.song?.key, fileLink(currentStation())) }
            }
            // A station's song feed can lag: after 20 s of nothing but talk its old song is hidden,
            // and shown again if music comes back soon (when Shazam can't tell).
            scope.launch {
                c.music.state.map { it.kind }.distinctUntilChanged().collectLatest { k ->
                    if (k == com.israeliradio.app.analysis.SoundKind.TALK) {
                        val since = java.time.Instant.now()
                        kotlinx.coroutines.delay(20_000)
                        if (player.isPlaying) tracker.hideDuringTalk(since)
                        kotlinx.coroutines.delay(20_000)
                        identifier.setTalk(true)
                    } else if (k == com.israeliradio.app.analysis.SoundKind.MUSIC) {
                        kotlinx.coroutines.delay(3_000)
                        identifier.setTalk(false)
                        kotlinx.coroutines.delay(12_000)
                        if (player.isPlaying) tracker.musicAgain()
                    } else if (k == com.israeliradio.app.analysis.SoundKind.UNKNOWN) identifier.setTalk(false)
                }
            }
            // The car's Song info tab shows the sound line once it is ready.
            scope.launch {
                c.music.state.map { it.songKey to (it.summary?.ready == true) }.distinctUntilChanged().collect { if (inCar) notifyInfo(force = true) }
            }
        }.onFailure { com.israeliradio.app.Diag.log("music", "not started: $it") }
    }

    private var awake = false

    /**
     * Android now and then starts this service only to know which player there is (for a headset's
     * button, also at night). Nothing is loaded, measured or asked for until the app's own screen,
     * a car or playback needs it.
     */
    private fun wake(who: String) {
        if (awake) return
        awake = true
        com.israeliradio.app.Diag.log("play", "player in use: $who")
        c.wake()
        runCatching { c.music.start() }.onFailure { com.israeliradio.app.Diag.log("music", "not started: $it") }
        registerNetworkCallback()
        // Station info sheet: refresh the live stream details every 2 seconds.
        scope.launch {
            var lastTick = android.os.SystemClock.elapsedRealtime()
            while (true) {
                runCatching {
                    val t = android.os.SystemClock.elapsedRealtime()
                    meter.tick(c.nowPlaying.value, player.isPlaying, c.music.state.value, (t - lastTick) / 1000f)
                    lastTick = t
                    val cur = currentStation()
                    val curUri = player.currentMediaItem?.localConfiguration?.uri?.toString()
                    c.playingUri.value = if (cur != null && curUri != null && !cur.isOnDemand) cur.id to curUri else null
                    if (cur?.isOnDemand == true) {
                        lastOnDemand = Triple(cur.id, player.currentPosition, player.duration.takeIf { it > 0 } ?: ((cur.durationSec ?: 0) * 1000L))
                        if (player.isPlaying && ++progressTick % 15 == 0) saveProgress()
                    }
                    retryHold.expire()
                    // Live stream details: only worth rebuilding while playing, someone is looking, or the car shows them.
                    val wanted = player.isPlaying || c.streamInfo.subscriptionCount.value > 0 || inCar
                    val info = if (wanted) cur?.takeIf { !it.isOnDemand }?.let { buildStreamInfo(it) } else c.streamInfo.value?.takeIf { it.stationId == cur?.id }
                    c.streamInfo.value = info
                    playReport.tick(android.os.SystemClock.elapsedRealtime(), info, cur?.name.orEmpty(), player.isPlaying)
                    if (cur?.kind == com.israeliradio.app.data.LocalFiles.KIND && player.isPlaying && fileNoted != cur.id) monitor.audioFormat?.let { f -> fileNoted = cur.id; com.israeliradio.app.Diag.log("play", "a file of yours: ${StreamMonitor.formatName(f, null)} ${f.sampleRate} Hz ${f.channelCount}ch ${(f.averageBitrate.takeIf { it > 0 } ?: f.bitrate).takeIf { it > 0 }?.let { "${it / 1000} kbps" } ?: ""}") }
                    // The car's subtitle shows the bitrate: refresh it once the stream reports it.
                    if (inCar && info?.kbps != lastCarKbps) { lastCarKbps = info?.kbps; tracker.current?.let { applyNowPlaying(it) }; notifyInfo(force = true) }
                }
                kotlinx.coroutines.delay(2_000)
            }
        }
        // Prepare official logos for favorites so they're ready in the car.
        c.appScope.launch { c.user.current().favorites.forEach { runCatching { c.logos.ensure(it) } } }
        c.appScope.launch { runCatching { c.warmer.warm(c.user.current().favorites) } }
    }

    // The app's own language for texts the car, notification and widget show (Android 8–12).
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.wrap(newBase))

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession {
        // (Which app asks, once each: the log then says who wakes the player at night.)
        if (askedBy.add(controllerInfo.packageName) && controllerInfo.packageName != packageName) com.israeliradio.app.Diag.log("play", "asked about by ${controllerInfo.packageName}")
        return session
    }
    private val askedBy = java.util.Collections.synchronizedSet(HashSet<String>())

    /**
     * After the chosen time paused (and not in the car), the player closes: the notification goes
     * away and Android can let the app rest instead of keeping a paused player around.
     */
    private fun scheduleIdleStop() {
        idleJob?.cancel()
        val minutes = c.user.idleStopMinutes.value
        val ms = c.idleStopTestMs ?: (minutes * 60_000L)
        if (ms <= 0) return
        idleJob = scope.launch {
            delay(ms)
            if (player.playWhenReady || inCar || tvPlays()) return@launch
            if (tvPlayer != null) c.tv.stop()
            com.israeliradio.app.Diag.event(this@PlaybackService, "closed after $minutes min paused")
            stopSelf()
        }
    }

    override fun onDestroy() {
        c.radioOn = false; if (tvPlayer != null) runCatching { c.tv.stop() }; c.carHost = null; c.inCar = { false }
        runCatching { meter.finish() }
        runCatching { playReport.leave() }
        alive = false
        com.israeliradio.app.Diag.event(this, "player closed")
        idleJob?.cancel()
        retryHold.release()
        networkCallback?.let { runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        c.refreshNowPlaying = null
        c.radioWantsToPlay = null; c.pausePlayer = null; c.queue = null
        c.testCarDisplay = null
        runCatching { c.music.setPlaying(false); c.music.stop() }
        tracker.stop()
        scope.cancel()
        c.nowPlaying.value = null; c.fileExtras.value = null
        c.outputs.setCar(false)
        WidgetBridge.publish(this, null, null, null, false)
        session.release()
        player.release()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ player

    private val leveler = Leveler()
    private val audioTap get() = c.audioTap
    private val karaoke get() = c.karaoke
    private val identifier by lazy {
        com.israeliradio.app.songid.SongIdentifier(audioTap, com.israeliradio.app.songid.ShazamClient(c.http, c.userAgent))
            .also { c.songIdentifier = it }
    }
    @Volatile private var isPlayingNow = false
    /** The link playing (read by the player's loading thread). */
    @Volatile private var currentUri: String? = null
    private val monitor = StreamMonitor()
    /** Per-station counters for the info sheet (reset when the station changes). */
    private var sessionDropouts = 0
    private var sessionReconnects = 0
    private var playingSince: Long? = null

    // ------------------------------------------------------------ volume: fades and files' own loudness

    /** 0..1, moves during a station change. */
    private var fadeLevel = 1f
    /** 0..1, turns down files whose tags say they are louder than usual (ReplayGain). */
    private var fileGain = 1f
    private var fadeJob: Job? = null

    private fun setVolume() { player.volume = (fadeLevel * fileGain).coerceIn(0f, 1f) }

    /**
     * A station change happens at once (a delay would show the old station for a moment, and could
     * lose a second tap); the new station then comes in softly instead of bursting in.
     */
    private fun withFade(switch: () -> Unit) {
        if (!player.isPlaying || currentStation()?.isOnDemand != false) { switch(); return }
        fadeJob?.cancel(); fadeLevel = 0f; setVolume()
        switch()
        // Nothing to switch to (the last favorite): the same station simply goes on.
        scope.launch { delay(60); if (player.isPlaying) fadeIn() }
    }

    /** The new station can be heard: bring the sound up. */
    private fun fadeIn() {
        if (fadeLevel >= 1f || fadeJob?.isActive == true) return
        fadeJob = scope.launch {
            val from = fadeLevel; val steps = 24
            for (i in 1..steps) { delay(16); fadeLevel = from + (1f - from) * i / steps; setVolume() }
        }
    }

    /**
     * Files with loudness tags are played at the level the tags give, the same for the whole album
     * when it plays in order; the automatic leveling, which works on whatever it hears, is off for
     * them. Loud files are turned down; quiet ones are never pushed up (that could distort).
     */
    private fun applyFileGain() {
        val st = currentStation()
        val x = c.fileExtras.value?.takeIf { it.fileId == st?.id }
        val db = if (player.shuffleModeEnabled) x?.trackGain ?: x?.albumGain else x?.albumGain ?: x?.trackGain
        val on = c.user.leveler.value
        fileGain = if (db != null && on) Math.pow(10.0, db.coerceAtMost(0f) / 20.0).toFloat() else 1f
        leveler.enabled = on && db == null
        setVolume()
    }

    private fun buildPlayer(): ExoPlayer {
        val okFactory = OkHttpDataSource.Factory(
            c.http.newBuilder().readTimeout(25, TimeUnit.SECONDS).build(),
        ).setUserAgent(c.userAgent).setTransferListener(monitor)
        val dataSourceFactory = DefaultDataSource.Factory(this, okFactory)
        val errorPolicy = object : DefaultLoadErrorHandlingPolicy(6) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val e = loadErrorInfo.exception
                // A dead link won't come back by retrying it: fail fast so we switch to a backup stream.
                if (e is HttpDataSource.InvalidResponseCodeException && e.responseCode in setOf(400, 401, 403, 404, 410)) return C.TIME_UNSET
                // Before a stream has started, don't spend ~20 s retrying a link that won't connect:
                // retry once, then move on to the station's next link.
                if (!wasReady && loadErrorInfo.errorCount >= 2) return C.TIME_UNSET
                return (loadErrorInfo.errorCount * 1000L).coerceAtMost(5000L)
            }
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory).setLoadErrorHandlingPolicy(errorPolicy)
        // Generous buffer: start fast (2.5 s) but keep up to 90 s in reserve to ride out weak signal.
        val loadControl = RadioLoadControl { isKanStream(currentUri) }
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                KaraokeSink(DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf<AudioProcessor>(KaraokeProcessor(karaoke.core), com.israeliradio.app.songid.AudioTapProcessor(audioTap, karaoke.core), EqualizerAudioProcessor(eqEngine), LevelerAudioProcessor(leveler, karaoke.core)))
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build(), karaoke)
        }
        return ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            // Files can declare a wrong length: playing past it is not "stuck".
            .setStuckPlayingNotEndingTimeoutMs(Int.MAX_VALUE)
            .setSeekBackIncrementMs(15_000)
            .setSeekForwardIncrementMs(30_000)
            .build().also { p ->
                // Video files from your folders play their sound only (no picture is decoded).
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
            }
    }

    private fun candidatesFor(st: Station, q: Quality, forceLow: Boolean = false): List<String> =
        if ((q == Quality.DATA_SAVER || forceLow) && st.lowStreams.isNotEmpty()) (st.lowStreams + st.streams).distinct()
        else (st.streams + st.lowStreams).distinct()

    private fun streamState(st: Station, quality: Quality? = null): StreamState {
        val q = quality ?: c.user.quality.value
        // A station moved to its low-bitrate link after stutters gets its normal links back after 30 minutes
        // (at a natural moment: the next time it is started or reconnected).
        streams[st.id]?.let { if (it.low && System.currentTimeMillis() - it.lowSince > 30 * 60_000L && player.currentMediaItem?.mediaId != st.id) streams.remove(st.id) }
        // (Its links were changed meanwhile: what was known about the old ones says nothing.)
        streams[st.id]?.let { if (it.candidates.toSet() != candidatesFor(st, q).toSet() && player.currentMediaItem?.mediaId != st.id) streams.remove(st.id) }
        return streams.getOrPut(st.id) {
            val list = candidatesFor(st, q)
            // Start with the link that worked last time (unless the user chose Data saver).
            StreamState(if (q == Quality.DATA_SAVER) list else c.streamMemory.order(st.id, list))
        }
    }

    /** [st] for the queue without any network request: its current best link as is. */
    private fun queued(st: Station): MediaItem {
        c.registry.remember(st)
        if (st.isOnDemand || st.streams.isEmpty()) return stationItem(this, st, st.streams.firstOrNull() ?: "")
        val s = streamState(st)
        return stationItem(this, st, s.candidates[s.index.coerceIn(0, s.candidates.lastIndex)])
    }

    /** A ready-to-play media item for [st], using its current best stream. */
    private suspend fun playable(st: Station): MediaItem {
        c.registry.remember(st)
        if (st.isOnDemand) return stationItem(this, st, st.streams.firstOrNull() ?: "")
        // The saved quality, even if the app was just started by the car or a Bluetooth button.
        val s = streamState(st, runCatching { c.user.currentQuality() }.getOrNull())
        val uri = resolver.resolve(s.candidates[s.index.coerceIn(0, s.candidates.lastIndex)])
        return stationItem(this, st, uri)
    }

    private suspend fun switchStream(st: Station, index: Int, failover: Boolean = true) {
        if (failover) sessionReconnects++
        val s = streamState(st)
        s.index = index.coerceIn(0, s.candidates.lastIndex)
        if (player.currentMediaItem?.mediaId != st.id) return
        resolvingId = st.id
        // Only the newest request may change the stream (A → B → A quickly: A's first answer is dropped).
        val seq = ++resolveSeq
        val uri = try { resolver.resolve(s.candidates[s.index]) } finally { if (resolvingId == st.id && seq == resolveSeq) resolvingId = null }
        if (seq != resolveSeq) return
        // The queue may have changed while resolving: find the station's slot again.
        val i = player.currentMediaItemIndex
        val current = player.currentMediaItem ?: return
        if (current.mediaId != st.id) return
        com.israeliradio.app.Diag.log("stream", "${st.id}: switching to link #${s.index + 1}/${s.candidates.size} ${com.israeliradio.app.Diag.safeUrl(uri.toString())}")
        val np = tracker.current
        val item = stationItem(this, st, uri).buildUpon().setMediaMetadata(current.mediaMetadata).build()
        currentUri = uri
        // A new link gets the quick "give up after 2 tries" rule until it has played.
        wasReady = false
        player.replaceMediaItem(i, item)
        player.prepare()
        np?.let { applyNowPlaying(it) }
    }

    private fun buildStreamInfo(st: Station): StreamInfo {
        val h = monitor.headers
        val fmt = monitor.audioFormat
        val s = streams[st.id]
        val link = s?.candidates?.getOrNull(s.index)
        val uri = player.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
        val hls = monitor.hls || uri.substringBefore('?').endsWith(".m3u8")
        val fromFormat = (fmt?.averageBitrate?.takeIf { it > 0 } ?: fmt?.bitrate?.takeIf { it > 0 })?.div(1000)
        val fromUrl = Regex("[?&]bitrate=(\\d{4,7})").find(uri)?.groupValues?.get(1)?.toIntOrNull()?.div(1000)
        val directory = st.bitrate.takeIf { it > 0 && (link == null || link in st.streams) }
        return StreamInfo(
            stationId = st.id,
            format = StreamMonitor.formatName(fmt, h["content-type"]) ?: st.codec?.uppercase(),
            kbps = StreamMonitor.announcedKbps(h) ?: fromFormat ?: fromUrl ?: directory,
            measuredKbps = monitor.measuredKbps(),
            sampleRateHz = fmt?.sampleRate?.takeIf { it > 0 } ?: StreamMonitor.announcedInt(h, "samplerate"),
            // Trust the decoder over the server's label (Galgalatz's server claims mono, but sends stereo).
            channels = fmt?.channelCount?.takeIf { it > 0 } ?: StreamMonitor.announcedInt(h, "channels"),
            stereoSideDb = audioTap.stereoSideDb,
            streamType = if (uri.isBlank() && monitor.host == null) null else if (hls) "HLS" else "Continuous",
            server = StreamMonitor.serverName(h),
            host = monitor.host,
            linkNumber = (s?.index ?: 0) + 1,
            linkCount = s?.candidates?.size ?: st.streams.size,
            savingData = link != null && link in st.lowStreams && link !in st.streams,
            bufferSeconds = (player.totalBufferedDuration / 1000).toInt().takeIf { playingSince != null },
            playingSinceMs = playingSince,
            dropouts = sessionDropouts,
            reconnects = sessionReconnects,
            bytes = monitor.bytes,
            streamName = h["icy-name"]?.trim()?.takeIf { it.isNotEmpty() && it != "-" },
            streamGenre = h["icy-genre"]?.trim()?.takeIf { it.isNotEmpty() && it != "-" },
            streamDescription = h["icy-description"]?.trim()?.takeIf { it.isNotEmpty() && it != "-" },
        )
    }

    private fun currentStation(): Station? = player.currentMediaItem?.mediaId?.let { c.registry[it] }

    /** A station whose link is being looked up right now (errors from the old link are expected meanwhile). */
    private var resolvingId: String? = null
    private var resolveSeq = 0
    /** Closes the player after a long pause (Settings: "Close the player after a pause"). */
    private var idleJob: kotlinx.coroutines.Job? = null
    /** Recent "the server ended the stream" events, to stop reconnecting to a link that keeps ending. */
    private val endedAt = ArrayDeque<Long>()
    private var endedFor: String? = null

    /**
     * A live stream "ended" (the server closed it). Reconnect to the same link; if that keeps
     * happening (3 times in a minute), treat it as a failure so the next link is tried, with backoff.
     */
    private fun onLiveEnded(st: Station) {
        val now = System.currentTimeMillis()
        // Counted per station: endings on other stations don't count toward this one.
        if (endedFor != st.id) { endedAt.clear(); endedFor = st.id }
        endedAt.addLast(now)
        while (endedAt.isNotEmpty() && now - endedAt.first() > 60_000L) endedAt.removeFirst()
        if (endedAt.size >= 3) {
            endedAt.clear()
            wasReady = false
            com.israeliradio.app.Diag.log("stream", "${st.id} keeps ending; trying another link")
            onPlaybackFailed(PlaybackException("stream keeps ending", null, PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
            return
        }
        com.israeliradio.app.Diag.log("stream", "${st.id} ended by the server; reconnecting")
        player.seekToDefaultPosition()
        player.prepare()
    }

    private fun onPlaybackFailed(error: PlaybackException) {
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            player.seekToDefaultPosition()
            player.prepare()
            return
        }
        val st = currentStation() ?: return
        if (resolvingId == st.id) return // the right link is on its way
        com.israeliradio.app.Diag.log("error", "${st.id}: ${error.errorCodeName}${if (OwnFiles.isPrivate(st.id)) "" else " ${error.message ?: ""} ${error.cause?.message ?: ""}"} uri=${com.israeliradio.app.Diag.safeUrl(player.currentMediaItem?.localConfiguration?.uri?.toString())}")
        if (!player.playWhenReady || st.isOnDemand) return
        val s = streamState(st)
        val now = System.currentTimeMillis()
        if (s.failingSince == 0L) s.failingSince = now
        if (now - s.failingSince > 10 * 60_000L) {
            // Give up after 10 minutes of failures: pause (the error stays, so pressing play tries again),
            // which also lets the player close after the chosen pause time instead of trying forever.
            s.failingSince = 0L; s.round = 0
            com.israeliradio.app.Diag.log("stream", "${st.id}: giving up after 10 minutes of failures")
            c.playbackGaveUp.value = st.id
            retryHold.release()
            player.pause()
            return
        }
        // Stay awake until the next attempt has had a chance (the player lets go of its own lock on errors).
        retryHold.hold(90_000)
        retryJob?.cancel()
        retryJob = scope.launch {
            var next = s.index + 1
            if (next >= s.candidates.size) {
                next = 0
                s.round++
                // A station from the online directory may have moved: look its links up again once.
                if (s.round == 1 && st.id.startsWith(com.israeliradio.app.data.RadioBrowserClient.PREFIX)) refreshDirectoryStation(st)
                delay(listOf(2_000L, 5_000L, 10_000L, 20_000L, 30_000L)[(s.round - 1).coerceIn(0, 4)])
            }
            s.candidates.getOrNull(s.index)?.let { resolver.forget(it) }
            if (player.playWhenReady && player.currentMediaItem?.mediaId == st.id) switchStream(st, next)
        }
    }

    /** Fetches a directory station's current links; if they changed, saves them and uses them. */
    private suspend fun refreshDirectoryStation(st: Station) {
        val fresh = runCatching { c.radioBrowser.byUuid(st.id.removePrefix(com.israeliradio.app.data.RadioBrowserClient.PREFIX)) }.getOrNull() ?: return
        if (fresh.streams.isEmpty() || fresh.streams == st.streams) return
        com.israeliradio.app.Diag.log("stream", "${st.id}: the directory has new links; using them")
        val updated = st.copy(streams = fresh.streams, lowStreams = fresh.lowStreams)
        c.registry.remember(updated)
        runCatching { c.user.replaceStation(updated) }
        streams[st.id] = StreamState(candidatesFor(updated, c.user.quality.value))
    }

    private fun retryNow() {
        val st = currentStation() ?: return
        if (player.playerError == null || !player.playWhenReady) return
        retryJob?.cancel()
        retryJob = scope.launch { switchStream(st, streamState(st).index) }
    }

    private fun registerNetworkCallback() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch { delay(1500); retryNow() }
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb); networkCallback = cb }
    }

    private fun applyQuality(q: Quality) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setMaxAudioBitrate(if (q == Quality.DATA_SAVER) 96_000 else Int.MAX_VALUE)
            .build()
        // Rebuild stream lists; restart the current station if its first choice changed.
        val st = currentStation()
        streams.clear()
        // The other favorites in the queue take the new choice's links too: Next plays what was asked for.
        for (i in 0 until player.mediaItemCount) if (i != player.currentMediaItemIndex) {
            val it = player.getMediaItemAt(i); val x = c.registry[it.mediaId] ?: continue
            if (x.isOnDemand || x.streams.isEmpty()) continue
            val now = queued(x)
            if (now.localConfiguration?.uri != it.localConfiguration?.uri) player.replaceMediaItem(i, now)
        }
        // Paused: the change is made when it plays again.
        qualityWaits = st?.id?.takeIf { !player.playWhenReady && !st.isOnDemand }
        if (st != null && player.playWhenReady) retune(st)
    }
    private var qualityWaits: String? = null

    /** Moves the station to its first choice of links, if that is another stream than the one it has. */
    private fun retune(st: Station) {
        run {
            val s = streamState(st)
            val currentUri = player.currentMediaItem?.localConfiguration?.uri?.toString()
            val first = s.candidates.firstOrNull()
            // Compare final links (a playlist or TuneIn link resolves to the link that's playing):
            // restart only if the stream really changes, since every reconnect costs a gap (and
            // on some stations an ad).
            if (currentUri != null && first != null && first != currentUri) scope.launch {
                val resolved = runCatching { resolver.resolve(first) }.getOrNull()
                if (resolved != null && resolved != currentUri && currentStation()?.id == st.id) switchStream(st, 0, failover = false)
            }
        }
    }

    /** In Auto mode, repeated stutters switch the station to its lower-bitrate stream. */
    private fun onRebuffer() {
        if (System.currentTimeMillis() < ignoreRebufferUntil) return
        sessionDropouts++
        com.israeliradio.app.Diag.log("stream", "${currentStation()?.id}: buffering (dropout #$sessionDropouts)")
        val now = System.currentTimeMillis()
        rebuffers.addLast(now)
        while (rebuffers.isNotEmpty() && now - rebuffers.first() > 4 * 60_000L) rebuffers.removeFirst()
        if (rebuffers.size < 3 || c.user.quality.value != Quality.AUTO) return
        val st = currentStation() ?: return
        val s = streamState(st)
        if (s.low || st.lowStreams.isEmpty()) return
        s.low = true
        s.lowSince = now
        s.candidates = candidatesFor(st, Quality.AUTO, forceLow = true)
        rebuffers.clear()
        scope.launch { switchStream(st, 0) }
    }

    private fun songHebrew(song: com.israeliradio.app.songinfo.SongInfo? = null): Boolean =
        com.israeliradio.app.songinfo.songInHebrew(c.user.songLanguage.value, song, isHebrewUi(this))

    /** The link of a file of yours (null for anything else). */
    private fun fileLink(st: Station?): String? = st?.takeIf { it.kind == com.israeliradio.app.data.LocalFiles.KIND }?.streams?.firstOrNull()

    /** Radio stations and your own files have songs to follow; recordings don't. */
    private fun followSongs(st: Station) = !st.isOnDemand || st.kind == com.israeliradio.app.data.LocalFiles.KIND

    private fun trackSongs(st: Station) {
        if (st.kind == com.israeliradio.app.data.LocalFiles.KIND) {
            val uri = st.streams.firstOrNull() ?: return
            tracker.startFile(st) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.israeliradio.app.data.FileTags.read(this@PlaybackService, uri) } }
        } else tracker.start(st)
    }

    private fun applyNowPlaying(np: NowPlaying) {
        val item = player.currentMediaItem ?: return
        if (item.mediaId != np.stationId) return
        val st = c.registry[np.stationId] ?: return
        c.nowPlaying.value = np
        val logKey = if (np.song != null) "${np.stationId}|${np.song.key}|${np.song.complete}|${np.song.year}" else "${np.stationId}||${np.program}"
        if (logKey != lastLoggedSong) {
            lastLoggedSong = logKey
            val s = np.song
            com.israeliradio.app.Diag.log(
                "song",
                if (st.kind == com.israeliradio.app.data.LocalFiles.KIND) "a file of yours: ${if (s == null) "no song" else "[${s.identifiedBy ?: "file"}] year=${s.year ?: "-"} he=${s.titleHe != null} people=${s.lyricists.size + s.composers.size + s.writers.size}"}"
                else if (s == null) "${np.stationId}: no song (program: ${np.program ?: "-"})"
                else "${np.stationId}: [${s.identifiedBy ?: "station"}] ${s.artist} – ${s.title}" +
                    " | he=${s.artistHe ?: "-"} – ${s.titleHe ?: "-"} | en=${s.artistEn ?: "-"} – ${s.titleEn ?: "-"}" +
                    " | album=${s.album ?: "-"} ${s.year ?: ""} | lyrics=${s.lyricists} music=${s.composers} writers=${s.writers}" +
                    (if (s.complete) " | done" else ""),
            )
        }
        val he = songHebrew(np.song)
        val name = st.displayName(isHebrewUi(this))
        val song = np.song
        val title = song?.displayTitle(he) ?: np.program ?: name
        val artist = when {
            song != null -> song.displayArtist(he)
            np.program != null -> name
            else -> null
        }
        var art = song?.artworkUrl?.let { ArtworkProvider.tagUri(this, it) ?: ArtworkProvider.remoteUri(this, it) } ?: ArtworkProvider.artworkUri(this, st)
        var subtitle = if (song != null) listOfNotNull(song.displayArtist(he), name).joinToString(" · ") else artist
        var shownArtist = artist
        var shownTitle = title
        if (inCar) {
            // The car's playing screen shows only the title and one line under it, so the song's
            // year goes into the title ("Sugar (2014)") — in the car only.
            shownTitle = carTitle(title, song?.year)
            // One subtitle line: artist · station (· stream quality). Each part keeps its own
            // reading direction, so Hebrew and English parts don't get reordered.
            val q = if (c.user.carQuality.value) carQuality(st) else null
            val parts = if (song != null) listOfNotNull(song.displayArtist(he), name, q) else listOfNotNull(artist, q)
            if (parts.isNotEmpty()) { subtitle = bidiLine(parts); shownArtist = subtitle }
            if (song != null && (c.user.carPhotos.value || (c.user.carWriters.value && CarArt.strip(song, he).isNotEmpty()))) {
                val key = compositeKey(song, st)
                val comp = composites[key]?.takeIf { it.second.exists() }
                if (comp != null) art = comp.first else { composites.remove(key); composeCarArt(st, song, art, key) }
            }
        }
        // A car radio without Hebrew letters: it reads the title, artist and album; the phone's own
        // controls read the display title and subtitle, which stay as they are.
        val radio = carRadioText(np, st)
        val meta = item.mediaMetadata.buildUpon()
            .setTitle(radio?.title ?: shownTitle).setDisplayTitle(shownTitle)
            .setArtist(radio?.artist ?: shownArtist)
            .setSubtitle(subtitle)
            .setAlbumTitle(radio?.album ?: song?.let { albumLine(it, he) } ?: np.program)
            .setArtworkUri(art)
            .build()
        if (meta != item.mediaMetadata) {
            // Same stream, new metadata: Media3 updates this in place without re-buffering.
            player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(meta).build())
        }
        if (song?.complete == true) c.appScope.launch { c.user.refreshSavedSong(song) }
        publishWidget()
        notifyInfo()
    }

    // ------------------------------------------------------------ a car radio without Hebrew letters

    private class CarRadioText(val title: String, val artist: String, val album: String)
    private var carRound: List<CarStep> = emptyList()
    private var carStep = 0
    private var carJob: kotlinx.coroutines.Job? = null
    /** The numbered lines of the test, while they are being sent. */
    private var carTest = false

    /** The sound goes to a Bluetooth device marked as a radio that can't show Hebrew (and not through Android Auto). */
    private fun carRadioOn(): Boolean {
        val o = c.outputs.output.value
        return !inCar && o.kind == AudioOutput.Kind.BLUETOOTH && o.name != null && o.name in c.user.latinDevices.value
    }

    /** What that radio shows now, starting a new round when the song or the settings changed; null when there is no such radio. */
    private fun carRadioText(np: NowPlaying, st: Station): CarRadioText? {
        if (carTest) return carRound.getOrNull(carStep)?.let { CarRadioText(it.text, "", "") }
        if (!carRadioOn()) { stopCarRound(); return null }
        val s = np.song
        val station = Latin.of(st.name)
        val artist = s?.let(CarLine::latinArtist) ?: station
        val album = s?.album?.removeSuffix(" - Single")?.removeSuffix(" - EP")?.let(Latin::of).orEmpty()
        val round = CarLine.round(
            c.user.carLine.value, c.user.carLetters.value, s?.let(CarLine::latinTitle), artist.takeIf { s != null }, album, s?.year, station,
            np.program?.let(Latin::of), np.host?.let(Latin::of),
        )
        if (round != carRound) { carRound = round; carStep = 0; runCarRound() } else if (carJob?.isActive != true) runCarRound()
        return CarRadioText(round.getOrNull(carStep)?.text ?: station, artist, album)
    }

    private fun stopCarRound() { carJob?.cancel(); carJob = null; carRound = emptyList(); carStep = 0 }

    /** The item the lines belong to: they never go onto another one. */
    private var carItem: String? = null
    /** A recording's own title and artist, while plain letters stand in for them. */
    private class OwnNames(val id: String, val title: CharSequence?, val artist: CharSequence?, val display: CharSequence?, val subtitle: CharSequence?)
    private var ownNames: OwnNames? = null

    /** Recordings on a car radio without Hebrew: the same lines as a song's, made from their name and show. */
    private fun onDemandCarText() {
        val st = currentStation() ?: return
        if (followSongs(st) || carTest) return
        if (!carRadioOn()) { stopCarRound(); putNamesBack(); return }
        val own = keepNames() ?: return
        val show = Latin.of(st.show ?: own.artist?.toString() ?: "")
        val round = CarLine.round(c.user.carLine.value, c.user.carLetters.value, Latin.of(own.title?.toString() ?: st.name), show, null, null, null)
        if (round.isEmpty()) return
        if (round != carRound || carItem != own.id) { carRound = round; carStep = 0 }
        sendCarLine(carRound[carStep.coerceIn(carRound.indices)].text, artist = show)
        if (carJob?.isActive != true || round != carRound) runCarRound()
    }

    private fun keepNames(): OwnNames? {
        val item = player.currentMediaItem ?: return null
        carItem = item.mediaId
        return ownNames?.takeIf { it.id == item.mediaId } ?: item.mediaMetadata.let { OwnNames(item.mediaId, it.title, it.artist, it.displayTitle, it.subtitle) }.also { ownNames = it }
    }

    private fun putNamesBack() {
        val own = ownNames ?: return; ownNames = null
        val item = player.currentMediaItem?.takeIf { it.mediaId == own.id } ?: return
        player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setTitle(own.title).setArtist(own.artist).setDisplayTitle(own.display).setSubtitle(own.subtitle).build()).build())
    }

    /** Goes through the lines while playing. Only the title changes: nothing else in the app hears of it. */
    private fun runCarRound() {
        carJob?.cancel()
        carItem = player.currentMediaItem?.mediaId
        if (carRound.size < 2) return
        carJob = scope.launch {
            while (true) {
                kotlinx.coroutines.delay(carRound.getOrNull(carStep)?.ms ?: CarLine.STEP_MS)
                if (!player.playWhenReady || (!carTest && !carRadioOn())) break
                if (carTest && carStep == carRound.lastIndex) break
                carStep = (carStep + 1) % carRound.size
                sendCarLine(carRound[carStep].text)
            }
            if (carTest) { carTest = false; carRound = emptyList(); carJob = null; if (currentStation()?.let(::followSongs) == false) onDemandCarText() else tracker.current?.let { applyNowPlaying(it) } }
        }
    }

    private fun sendCarLine(text: String, artist: String? = null) {
        val item = player.currentMediaItem?.takeIf { it.mediaId == carItem } ?: return
        val m = item.mediaMetadata
        if (m.title?.toString() == text && (artist == null || m.artist?.toString() == artist)) return
        val b = m.buildUpon().setTitle(text)
        if (artist != null) b.setArtist(artist)
        // (The phone's own screens show the display title: that one keeps the real name.)
        ownNames?.takeIf { it.id == item.mediaId }?.let { b.setDisplayTitle(it.display ?: it.title).setSubtitle(it.subtitle ?: it.artist) }
        player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(b.build()).build())
    }

    /** "Test the car display": sends numbered lines for half a minute. False when nothing is playing. */
    private fun testCarDisplay(): Boolean {
        if (!player.isPlaying) return false
        carTest = true; carRound = CarLine.testRound(); carStep = 0
        if (currentStation()?.let(::followSongs) == false) keepNames() else carItem = player.currentMediaItem?.mediaId
        sendCarLine(carRound[0].text)
        runCarRound()
        return true
    }

    /**
     * The one way titles are written in the car (playing screen and Song info tab): "Sugar (2014)";
     * for a Hebrew title the year goes at the end of the Hebrew text. Direction marks sent by the
     * station are removed first, and a year the title already ends with isn't added twice.
     */
    private fun carTitle(title: String, year: Int?): String {
        val t = stripBidi(title).trim()
        val y = year?.takeIf { it in 1900..2100 && !t.endsWith("($it)") }
        if (y == null) return if (com.israeliradio.app.songinfo.hasHebrew(t)) t else "\u2068$t\u2069"
        return carTitleWithYear(t, y)
    }

    private fun carTitleWithYear(t: String, year: Int): String {
        // Hebrew: the title stays a right-to-left line and the year follows it on the left
        // (the closing mark keeps the brackets on the Hebrew side). Other titles: isolated.
        return if (com.israeliradio.app.songinfo.hasHebrew(t)) "$t ($year)\u200F" else "\u2068$t\u2069 ($year)"
    }

    /** Parts joined with " · ", each kept in its own reading direction (Hebrew/English mixed lines). */
    private fun bidiLine(parts: List<String>): String = bidiJoin(parts)

    /** "MP3 128 kbps" for the car's subtitle. */
    private fun carQuality(st: Station): String? {
        val info = c.streamInfo.value?.takeIf { it.stationId == st.id }
        val kbps = info?.kbps ?: st.bitrate.takeIf { it > 0 } ?: return null
        return "$kbps kbps"
    }

    /**
     * The car picture depends on the song, its cover (which may arrive after the first picture
     * was made) and the layout: a later cover makes a new picture instead of reusing the old one.
     */
    private fun compositeKey(song: com.israeliradio.app.songinfo.SongInfo, st: Station): String {
        // The faces depend on who is credited (writers can arrive after the cover) and the badge on the station.
        val people = (listOf(song.artist) + (song.lyricists + song.composers + song.writers).map { it.he ?: it.en ?: "" }).joinToString(",")
        return song.key + "|" + (song.artworkUrl ?: "-") + "|" + st.id + "|" + people.hashCode() + "|" + (song.year ?: "") + "|" + c.user.carWriters.value + c.user.carPhotos.value + songHebrew(song) + "|" + CarArt.LAYOUT_VERSION
    }

    /**
     * Builds the car's picture in the background, then shows it: the album cover with round photos
     * of the singer and songwriters. With no cover, the singer's photo becomes the picture, with
     * the station's logo in a corner (better than the station logo with a tiny face).
     */
    private fun composeCarArt(st: Station, song: com.israeliradio.app.songinfo.SongInfo, base: android.net.Uri?, key: String) {
        if (!composing.add(key)) return
        c.appScope.launch {
            try {
                val people = runCatching { com.israeliradio.app.songinfo.PeopleLookup.onePictureEach(c.people.forSong(song, songHebrew(song))) }.getOrElse { emptyList() }
                    .filter { it.info?.imageUrl != null && c.user.carPhotos.value }
                val lines = if (c.user.carWriters.value) CarArt.strip(song, songHebrew(song)) else emptyList()
                val singer = if (song.artworkUrl == null) people.firstOrNull { it.performer } else null
                val faces = people.filter { it !== singer }
                    .mapNotNull { p -> p.info?.imageUrl?.let { ArtworkProvider.remoteUri(this@PlaybackService, it) } }
                val made = if (singer != null) CarArt.compose(
                    this@PlaybackService, key,
                    base = ArtworkProvider.remoteUri(this@PlaybackService, singer.info!!.imageUrl!!),
                    photos = faces,
                    badge = ArtworkProvider.artworkUri(this@PlaybackService, st),
                    baseIsPhoto = true, lines = lines,
                ) else CarArt.compose(this@PlaybackService, key, base, faces, baseIsPhoto = false, lines = lines)
                made ?: return@launch
                composites[key] = made
                if (composites.size > 40) composites.keys.take(10).forEach { composites.remove(it) }
                scope.launch {
                    val np = tracker.current
                    if (np?.song?.key == song.key && np.stationId == st.id) applyNowPlaying(np)
                    notifyInfo(force = true)
                }
            } finally {
                composing.remove(key)
            }
        }
    }

    /** Tells the car to reload the "Song info" tab when the song or show changes. */
    private fun notifyInfo(force: Boolean = false) {
        if (!::session.isInitialized || !inCar) return
        val np = c.nowPlaying.value
        val s = np?.song
        val key = "${player.currentMediaItem?.mediaId}|${s?.key}|${np?.program}|${s?.album}|${s?.year}|" +
            "${(s?.lyricists.orEmpty() + s?.composers.orEmpty() + s?.writers.orEmpty()).hashCode()}|${s?.artworkUrl}"
        if (!force && key == lastInfoKey) return
        lastInfoKey = key
        session.notifyChildrenChanged(MediaIds.NOW_INFO, 8, null)
    }

    /** Rows for the car's "Song info" tab: the song, each person with photo and years, the stream. */
    private suspend fun nowInfoItems(): List<MediaItem> {
        val ui = isHebrewUi(this)
        if (tvPlayer != null) c.tv.state.value.channel?.let { ch ->
            // What the channel shows now, and what comes next.
            val now = System.currentTimeMillis(); val l = runCatching { c.tvGuide.programs(now, now + 6 * 3600_000L, listOf(ch.id), texts = false)[ch.id] }.getOrNull().orEmpty(); val art = carTv.logo(ch); val clock = android.text.format.DateFormat.getTimeFormat(this)
            return listOfNotNull(infoItem("program", l.firstOrNull { it.start <= now }?.title ?: ch.displayName(ui), ch.displayName(ui), art)) + l.filter { it.start > now }.take(4).mapIndexed { i, p -> infoItem("next$i", p.title, clock.format(java.util.Date(p.start)), art) }
        }
        val st = currentStation() ?: return listOf(infoItem("none", getString(R.string.car_info_nothing), null, null))
        if (st.isOnDemand && (st.kind != com.israeliradio.app.data.LocalFiles.KIND || c.nowPlaying.value?.takeIf { it.stationId == st.id }?.song == null)) return listOf(infoItem("episode", st.name, st.show, ArtworkProvider.artworkUri(this, st)))
        val np = c.nowPlaying.value?.takeIf { it.stationId == st.id }
        val he = songHebrew(np?.song)
        val out = mutableListOf<MediaItem>()
        val song = np?.song
        if (song != null) {
            val people = com.israeliradio.app.songinfo.PeopleLookup.onePictureEach(kotlinx.coroutines.withTimeoutOrNull(8_000) { c.people.forSong(song, he) }
                ?: c.people.forSong(song, he, lookUp = false))
            val rows = com.israeliradio.app.ui.creditRows(song, people, he)
            val years = c.user.peopleYears.value
            // (So that a band's last year is there too, when it comes quickly.)
            if (years) kotlinx.coroutines.withTimeoutOrNull(3_000) { for (p in rows.flatMap { it.people }.distinctBy { it.name }) p.info?.takeIf { it.isGroup }?.let { c.people.wholeLife(it, p.mbid) } }
            val art = song.artworkUrl?.let { ArtworkProvider.tagUri(this, it) ?: ArtworkProvider.remoteUri(this, it) } ?: ArtworkProvider.artworkUri(this, st)
            // The song with its first year, then the album row, as list lines.
            val title = carTitle(song.displayTitle(he), song.year)
            out += infoItem("song", title, song.displayArtist(he), art)
            rows.filter { it.text != null && it.people.isEmpty() && it !== rows.first() }.forEachIndexed { i, r ->
                out += infoItem("row$i", r.text!!, r.label, art)
            }
            // What it sounds like (on-device estimate), when ready for this song.
            if (c.user.musicInsights.value) c.music.state.value.takeIf { it.songKey == song.key }?.summary
                ?.let { com.israeliradio.app.analysis.MusicText.carLine(it, he, song.genre) }
                ?.let { out += infoItem("sound", it, if (he) "צליל" else "Sound", art) }
            // Each person once, as a large tile with their photo: "Name (27)" over "Artist · Lyrics".
            val creditsTitle = if (he) "קרדיטים" else "Credits"
            val seen = LinkedHashMap<String, MutableList<String>>()
            val byName = HashMap<String, com.israeliradio.app.songinfo.SongPerson>()
            rows.forEach { r -> r.people.forEach { p -> seen.getOrPut(p.name) { mutableListOf() }.add(r.label); byName.putIfAbsent(p.name, p) } }
            seen.entries.forEachIndexed { i, (name, labels) ->
                val p = byName[name]!!
                val age = if (years) com.israeliradio.app.ui.ageTag(p.info, he) else null
                out += infoItem(
                    "p$i", listOfNotNull(name, age).joinToString(" "), labels.joinToString(" · "),
                    p.info?.imageUrl?.let { ArtworkProvider.remoteUri(this, it) },
                    grid = p.info?.imageUrl != null && c.user.carPhotos.value, group = creditsTitle,
                )
            }
            if (song.lyricists.isEmpty() && song.composers.isEmpty() && song.writers.isEmpty()) {
                out += infoItem("nowriters", getString(R.string.car_info_no_writers), null, null)
            }
        } else {
            val program = np?.program
            out += infoItem(
                "program",
                program ?: getString(R.string.car_info_no_song),
                np?.host?.takeIf { program == null || com.israeliradio.app.songinfo.normalizeName(it) != com.israeliradio.app.songinfo.normalizeName(program) } ?: st.displayName(ui),
                np?.programImage?.let { ArtworkProvider.remoteUri(this, it) } ?: ArtworkProvider.artworkUri(this, st),
            )
        }
        val si = c.streamInfo.value?.takeIf { it.stationId == st.id }
        val quality = listOfNotNull(
            si?.format,
            (si?.kbps ?: st.bitrate.takeIf { it > 0 })?.let { "$it kbps" },
            si?.channels?.let { ch ->
                when {
                    ch >= 2 && (si.stereoSideDb ?: 0.0) < -40.0 -> getString(R.string.info_mono_in_stereo)
                    ch >= 2 -> getString(R.string.info_stereo)
                    else -> getString(R.string.info_mono)
                }
            },
        ).joinToString(" · ")
        out += infoItem("stream", st.displayName(ui), quality.ifBlank { null }, ArtworkProvider.artworkUri(this, st))
        np?.nextProgram?.let { out += infoItem("next", getString(R.string.next_fmt, it), null, null) }
        return out
    }

    /**
     * The player as seen by controllers (phone UI, Android Auto, Bluetooth): asking to play the
     * station that's already playing keeps it going instead of restarting the stream.
     */
    private inner class SessionPlayer(private val p: Player) : ForwardingPlayer(p) {
        private fun same(items: List<MediaItem>, start: Int): Boolean {
            val want = items.getOrNull(start.coerceAtLeast(0))?.mediaId ?: return false
            // Another list of files that starts with the one playing is still another list.
            if (items.size > 1 && items.size != player.mediaItemCount && want.startsWith(com.israeliradio.app.data.LocalFiles.PREFIX)) return false
            return want == player.currentMediaItem?.mediaId && player.playbackState != Player.STATE_IDLE && player.playerError == null
        }
        override fun setMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
            if (!same(mediaItems, startIndex)) { withFade { p.setMediaItems(mediaItems, startIndex, startPositionMs) }; return }
            // The same station, chosen from another list: it plays on, and Previous and Next go through that list.
            val cur = currentStation()?.takeIf { !it.isOnDemand } ?: return; val list = mediaItems.mapNotNull { c.registry[it.mediaId] }
            if (list.size == mediaItems.size) around(cur, list, startIndex.coerceIn(0, list.lastIndex))
        }
        override fun setMediaItems(mediaItems: List<MediaItem>, resetPosition: Boolean) {
            if (!same(mediaItems, 0)) withFade { p.setMediaItems(mediaItems, resetPosition) }
        }
        override fun setMediaItems(mediaItems: List<MediaItem>) {
            if (!same(mediaItems, 0)) withFade { p.setMediaItems(mediaItems) }
        }
        override fun setMediaItem(mediaItem: MediaItem) {
            if (!same(listOf(mediaItem), 0)) withFade { p.setMediaItem(mediaItem) }
        }
        override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) {
            if (!same(listOf(mediaItem), 0)) withFade { p.setMediaItem(mediaItem, startPositionMs) }
        }
        override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) {
            if (!same(listOf(mediaItem), 0)) withFade { p.setMediaItem(mediaItem, resetPosition) }
        }
        // Next and previous station, from the app, the car, the notification or a headset.
        // (A car's or a headset's "previous" would otherwise jump back inside the broadcast instead of to the other station.)
        override fun seekToNext() = if (live()) seekToNextMediaItem() else withFade { p.seekToNext() }
        override fun seekToPrevious() = if (live()) seekToPreviousMediaItem() else withFade { p.seekToPrevious() }
        private fun live() = currentStation()?.isOnDemand == false
        override fun seekToNextMediaItem() = withFade { p.seekToNextMediaItem() }
        override fun seekToPreviousMediaItem() = withFade { p.seekToPreviousMediaItem() }
    }

    private fun publishWidget() {
        val st = currentStation()
        // The plain song title (the player's own title has the year added while in the car).
        val np = tracker.current?.takeIf { it.stationId == st?.id }
        val title = np?.song?.let { it.displayTitle(songHebrew(it)) } ?: np?.program ?: (player.mediaMetadata.displayTitle ?: player.mediaMetadata.title)?.toString()
        WidgetBridge.publish(this, st?.id, st?.displayName(isHebrewUi(this)), title?.takeIf { it != st?.displayName(isHebrewUi(this)) }, player.playWhenReady)
    }

    /** Stations: after the last one comes the first again. (One alone, or a recording, is never started over.) */
    private fun goRound(st: Station) {
        val mode = if (!st.isOnDemand && player.mediaItemCount > 1) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
        if (player.repeatMode != mode) player.repeatMode = mode
    }

    /** Whether Previous and Next go through your favorites now: then a change of the favorites changes them too. */
    private var favoritesQueued = false

    private var queuedFavorites: List<String>? = null

    /** Your favorites changed: the stations around the one playing are put in again, and it plays on untouched. */
    private fun requeue(favorites: List<Station>) {
        val cur = currentStation() ?: return
        if (!favoritesQueued || cur.isOnDemand) return
        val at = favorites.indexOfFirst { it.id == cur.id }
        around(cur, if (at >= 0) favorites else listOf(cur) + favorites, at.coerceAtLeast(0))
    }

    /** Puts other stations around the one playing, [cur], which is number [i] of [list]. */
    private fun around(cur: Station, list: List<Station>, i: Int) {
        if (list.map { it.id } == (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }) { goRound(cur); return }
        val now = player.currentMediaItemIndex
        if (player.mediaItemCount > now + 1) player.removeMediaItems(now + 1, player.mediaItemCount)
        if (now > 0) player.removeMediaItems(0, now)
        player.addMediaItems(1, list.drop(i + 1).map(::queued))
        if (i > 0) player.addMediaItems(0, list.take(i).map(::queued))
        goRound(cur)
    }

    private inner class PlayerEvents : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // Metadata updates replace the item in place; only react to a real station change.
            guardQueue()
            // (A broadcast that "ended" and would start over by itself: connected again as after every ending.)
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT && mediaItem?.mediaId == lastItemId) currentStation()?.takeIf { !it.isOnDemand }?.let { onLiveEnded(it); return }
            if (mediaItem?.mediaId == lastItemId) return
            val prevId = lastItemId
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && prevId != null && c.registry[prevId]?.isOnDemand != true) {
                val back = (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == prevId }
                if (back != null) {
                    // Don't move on to the next favorite: go back and reconnect (or try another link).
                    player.seekTo(back, C.TIME_UNSET)
                    c.registry[prevId]?.let { onLiveEnded(it) } ?: player.prepare()
                    return
                }
            }
            // Save where you were in the file you just left.
            lastOnDemand?.takeIf { it.first != mediaItem?.mediaId }?.let { (id, pos, dur) ->
                if (pos > 1_000) c.appScope.launch { c.positions.save(id, pos, dur) }
                lastOnDemand = null
            }
            lastItemId = mediaItem?.mediaId
            // The car radio's lines belong to what played before.
            carTest = false; stopCarRound(); ownNames = null
            currentUri = mediaItem?.localConfiguration?.uri?.toString()
            com.israeliradio.app.Diag.log("play", mediaItem?.mediaId?.let { id ->
                // Your own files' names stay out of diagnostic reports.
                if (com.israeliradio.app.data.Positions.isOwn(id)) "a file of yours (#${id.hashCode().toUInt().toString(16)})"
                else "$id ${com.israeliradio.app.Diag.safeUrl(mediaItem.localConfiguration?.uri?.toString())}"
            } ?: "nothing")
            rebuffers.clear(); wasReady = false
            monitor.reset(); sessionDropouts = 0; sessionReconnects = 0; playingSince = null
            // One file after another: the level carries on, so albums play through without a jump.
            if (!(prevId?.startsWith("local:") == true && lastItemId?.startsWith("local:") == true)) leveler.reset()
            applyFileGain()
            c.nowPlaying.value = null
            val st = currentStation()
            // The analyzer follows every item change itself (one file to the next in My files gives no
            // song name, so nowPlaying alone wouldn't tell it), and only analyses radio and your files.
            runCatching {
                c.music.setSong(mediaItem?.mediaId, null, fileLink(st))
                c.music.setPlaying(player.isPlaying && (st?.kind == null || st.kind == "local"))
            }
            // A favorite queued without its final link (a .pls/.m3u or TuneIn link): resolve it now.
            val newUri = mediaItem?.localConfiguration?.uri?.toString()
            if (st != null && !st.isOnDemand && newUri != null &&
                (resolver.needsResolving(newUri) || com.israeliradio.app.data.TuneInClient.isTuneIn(newUri))
            ) scope.launch { switchStream(st, streamState(st).index, failover = false) }
            // Shuffle and repeat are for your files; stations go in order, and round at the ends.
            if (st != null && st.kind != com.israeliradio.app.data.LocalFiles.KIND) {
                if (player.shuffleModeEnabled) player.shuffleModeEnabled = false
                goRound(st)
            } else if (prevId != null && !prevId.startsWith("local:") && player.repeatMode != Player.REPEAT_MODE_OFF) player.repeatMode = Player.REPEAT_MODE_OFF
            // Recordings play at your chosen speed; radio and music always at normal speed.
            player.setPlaybackSpeed(if (st?.kind == "recording") c.positions.speed.value else 1f)
            if (st != null && player.playWhenReady && followSongs(st)) trackSongs(st) else tracker.stop()
            lastCarKbps = null
            notifyInfo()
            updateCustomLayout()
            publishWidget()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            isPlayingNow = isPlaying
            if (isPlaying) { fadeIn(); onDemandCarText() }
            // Live radio and your own files are analysed; recordings are not.
            runCatching { c.music.setPlaying(isPlaying && (currentStation()?.kind == null || currentStation()?.kind == "local")) }
            val st = currentStation() ?: return
            if (st.isOnDemand) { if (!isPlaying) saveProgress(); return }
            if (isPlaying && lastRecordedId != st.id && !com.israeliradio.app.data.Quiet.on) {
                lastRecordedId = st.id
                scope.launch { c.user.addRecent(st) }
                c.appScope.launch { c.radioBrowser.reportClick(st.id) }
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            c.radioOn = playWhenReady
            val st = currentStation()
            if (playWhenReady) {
                wake("playback")
                if (pausedAt > 0) monitor.resumed()
                c.stopTvForRadio()
                if (carRound.size > 1 && carJob?.isActive != true) runCarRound()
                c.playbackGaveUp.value = null
                // Coming back from a long pause: jump to the live broadcast instead of old buffered audio.
                if (st?.isOnDemand != true && pausedAt > 0 && System.currentTimeMillis() - pausedAt > 30_000L) player.seekToDefaultPosition()
                pausedAt = 0
                if (st != null && followSongs(st)) trackSongs(st)
                if (qualityWaits != null) { if (st != null && st.id == qualityWaits) retune(st); qualityWaits = null }
                if (player.playerError != null) retryNow()
                idleJob?.cancel()
                com.israeliradio.app.Diag.event(this@PlaybackService, "playing ${st?.id ?: ""}")
            } else {
                pausedAt = System.currentTimeMillis()
                tracker.stop()
                retryJob?.cancel()
                retryHold.release()
                com.israeliradio.app.Diag.event(this@PlaybackService, "paused")
                scheduleIdleStop()
            }
            publishWidget()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> {
                    wasReady = true
                    retryHold.release()
                    c.playbackGaveUp.value = null
                    if (playingSince == null) playingSince = System.currentTimeMillis()
                    currentStation()?.let { st ->
                        val s = streamState(st).apply { failingSince = 0L; round = 0 }
                        s.candidates.getOrNull(s.index)?.takeIf { it in st.streams }?.let { c.streamMemory.remember(st.id, it) }
                        // Get the other favorites ready for a quick switch.
                        c.appScope.launch { runCatching { c.warmer.warm(c.user.current().favorites) } }
                    }
                }
                Player.STATE_BUFFERING -> if (wasReady && player.playWhenReady && currentStation()?.isOnDemand != true) onRebuffer()
                Player.STATE_ENDED -> currentStation()?.let { st ->
                    if (st.isOnDemand) {
                        val d = player.duration.takeIf { it > 0 } ?: 0L
                        c.appScope.launch { c.positions.save(st.id, d, d) }
                        lastOnDemand = null
                    } else if (player.playWhenReady) {
                        onLiveEnded(st)
                    }
                }
                else -> Unit
            }
        }

        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
            val st = currentStation()?.takeIf { it.kind == com.israeliradio.app.data.LocalFiles.KIND }
            c.fileExtras.value = st?.let { runCatching { com.israeliradio.app.data.FileExtras.of(it.id, tracks) }.getOrNull() }
            applyFileGain()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = applyFileGain()

        override fun onPlayerError(error: PlaybackException) = onPlaybackFailed(error)

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            // A phone call (or similar) held playback back without pausing it. Afterwards, live radio
            // jumps back to the live broadcast instead of playing minutes-old buffered audio.
            val now = System.currentTimeMillis()
            if (playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                if (suppressedAt == 0L) suppressedAt = now
                return
            }
            val since = suppressedAt
            suppressedAt = 0L
            val st = currentStation() ?: return
            if (since > 0 && now - since > 30_000L && !st.isOnDemand && player.playWhenReady) {
                com.israeliradio.app.Diag.log("play", "${st.id}: back after ${(now - since) / 1000} s held; jumping to live")
                ignoreRebufferUntil = now + 20_000L
                player.seekToDefaultPosition()
                player.prepare()
            }
        }

        override fun onMetadata(metadata: Metadata) {
            for (i in 0 until metadata.length()) {
                val e = metadata.get(i)
                if (e is IcyInfo) tracker.onStreamTitle(e.title)
            }
        }
    }

    // ------------------------------------------------------------- favorites button

    private fun favoriteButton(): CommandButton {
        val tv = tvPlayer?.let { c.tv.state.value.channel?.id }; val id = player.currentMediaItem?.mediaId
        val fav = if (tv != null) tv in c.tvChannels.prefs.value.favorites else id != null && c.user.isFavorite(id)
        @Suppress("DEPRECATION")
        return CommandButton.Builder()
            .setDisplayName(getString(if (fav) R.string.remove_favorite else R.string.add_favorite))
            .setIconResId(if (fav) R.drawable.ic_star else R.drawable.ic_star_border)
            .setSessionCommand(SessionCommand(CMD_TOGGLE_FAVORITE, Bundle.EMPTY))
            .build()
    }

    private fun updateCustomLayout() {
        if (!::session.isInitialized) return
        val st = currentStation()
        @Suppress("DEPRECATION")
        if (st?.isOnDemand == true && tvPlayer == null) {
            // Files and recordings: back 15 s / forward 30 s (also in the car).
            session.setCustomLayout(
                ImmutableList.of(
                    CommandButton.Builder().setDisplayName(getString(R.string.back_15)).setIconResId(R.drawable.ic_replay)
                        .setPlayerCommand(Player.COMMAND_SEEK_BACK).build(),
                    CommandButton.Builder().setDisplayName(getString(R.string.forward_30)).setIconResId(R.drawable.ic_forward)
                        .setPlayerCommand(Player.COMMAND_SEEK_FORWARD).build(),
                ),
            )
        } else {
            session.setCustomLayout(ImmutableList.of(favoriteButton()))
        }
    }

    // ------------------------------------------------------------- library (Android Auto)

    private suspend fun userState(): UserState = c.user.current()

    private suspend fun children(parentId: String): List<MediaItem> {
        val he = isHebrewUi(this)
        fun stations(list: List<Station>) = list.take(150).map { stationItem(this, it) }
        return when {
            parentId == MediaIds.ROOT -> listOfNotNull(
                browsableItem(MediaIds.FAVORITES, getString(R.string.tab_favorites), grid = true),
                if (c.user.carInfoTab.value) browsableItem(MediaIds.NOW_INFO, getString(R.string.car_info_tab)) else null,
                // (A car shows four tabs at most: with TV, the stations played lately are the first thing under Browse.)
                if (carTv.channels().isNotEmpty()) browsableItem(CarTv.ROOT, getString(R.string.tab_tv)) else browsableItem(MediaIds.RECENT, getString(R.string.tab_recent)),
                browsableItem(MediaIds.BROWSE, getString(R.string.tab_browse)),
            )
            CarTv.isPlace(parentId) -> carTv.children(parentId)
            parentId == MediaIds.NOW_INFO -> nowInfoItems()
            parentId == MediaIds.MY_STREAMS -> stations(userState().myStreams)
            parentId == MediaIds.FAVORITES -> stations(userState().favorites)
            parentId == MediaIds.RECENT -> stations(userState().recents)
            parentId == MediaIds.ISRAEL -> stations(c.directory.israel())
            parentId == MediaIds.BROWSE -> listOfNotNull(
                if (carTv.channels().isNotEmpty()) browsableItem(MediaIds.RECENT, getString(R.string.tab_recent)) else null,
                browsableItem(MediaIds.ISRAEL, "${flagEmoji("IL")} " + getString(R.string.israel)),
                browsableItem(MediaIds.USA, "${flagEmoji("US")} " + getString(R.string.usa)),
                if (userState().myStreams.isNotEmpty()) browsableItem(MediaIds.MY_STREAMS, getString(R.string.my_streams)) else null,
                if (c.localFiles.load().let { c.localFiles.files.value.isNotEmpty() }) browsableItem(MediaIds.MY_FILES, getString(R.string.my_files)) else null,
                browsableItem(MediaIds.CATEGORIES, getString(R.string.genres)),
                browsableItem(MediaIds.COUNTRIES, getString(R.string.countries)),
            )
            parentId == MediaIds.USA -> stations(c.directory.country("US"))
            parentId == MediaIds.MY_FILES -> {
                c.localFiles.load()
                val all = c.localFiles.files.value
                val folders = c.localFiles.byFolder(all)
                if (folders.size <= 1) all.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }).take(300).map { stationItem(this, it.toStation().also { s -> c.registry.remember(s) }) }
                else folders.take(200).map { (key, name, _) -> browsableItem(MediaIds.FILE_FOLDER_PREFIX + key, name) }
            }
            parentId.startsWith(MediaIds.FILE_FOLDER_PREFIX) -> {
                c.localFiles.load()
                val f = parentId.removePrefix(MediaIds.FILE_FOLDER_PREFIX)
                c.localFiles.files.value.filter { it.folderKey == f }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }).take(300)
                    .map { stationItem(this, it.toStation().also { s -> c.registry.remember(s) }) }
            }
            parentId == MediaIds.CATEGORIES -> GENRES.map { browsableItem(MediaIds.TAG_PREFIX + it.id, "${it.emoji} ${it.label(he)}") }
            parentId == MediaIds.COUNTRIES -> c.directory.countries().take(80).map {
                browsableItem(MediaIds.COUNTRY_PREFIX + it.code, "${flagEmoji(it.code)} ${countryName(it.code, it.name)}")
            }
            parentId.startsWith(MediaIds.COUNTRY_PREFIX) -> stations(c.directory.country(parentId.removePrefix(MediaIds.COUNTRY_PREFIX)))
            parentId.startsWith(MediaIds.TAG_PREFIX) -> {
                val id = parentId.removePrefix(MediaIds.TAG_PREFIX)
                val g = GENRES.firstOrNull { it.id == id }
                stations(if (g != null) c.discover.genre(g) else c.directory.category(id))
            }
            else -> emptyList()
        }
    }

    private fun countryName(code: String, fallback: String): String {
        val loc = resources.configuration.locales[0]
        return java.util.Locale("", code).getDisplayCountry(loc).takeIf { it.isNotBlank() && it != code } ?: fallback
    }

    private suspend fun resolveStation(id: String): Station? =
        c.registry[id]
            ?: (if (id.startsWith("rec:")) ownRecording(id) else null)
            ?: (if (id.startsWith(com.israeliradio.app.data.LocalFiles.PREFIX)) { c.localFiles.load(); c.localFiles.byId(id)?.toStation()?.also { c.registry.remember(it) } } else null)
            ?: userState().let { s -> (s.favorites + s.recents + s.myStreams).firstOrNull { it.id == id } }
            ?: c.directory.resolve(id)

    /** A recording made by this app (only those: other links can't be played as "recordings"). */
    private suspend fun ownRecording(id: String): Station? =
        runCatching { c.recorder.list() }.getOrNull()
            ?.firstOrNull { "rec:" + it.uri.toString() == id }
            ?.let { StreamRecorder.toStation(it) }
            ?.also { c.registry.remember(it) }

    /** @param from the list it was chosen in: Previous and Next go through it */
    private suspend fun playlistFor(st: Station, from: List<Station>? = null): MediaSession.MediaItemsWithStartPosition {
        if (st.kind == com.israeliradio.app.data.LocalFiles.KIND) {
            // A file of yours: its whole folder is queued (next/previous), starting where you left off.
            c.localFiles.load(); c.positions.awaitLoaded()
            val lf = c.localFiles.byId(st.id)
            val list = lf?.let { c.localFiles.sameFolder(it) }?.takeIf { it.isNotEmpty() } ?: listOfNotNull(lf)
            val items = (list.ifEmpty { null }?.map { it.toStation() } ?: listOf(st)).onEach { c.registry.remember(it) }
            val idx = items.indexOfFirst { it.id == st.id }.coerceAtLeast(0)
            val start = c.positions.startOf(st.id)
            return MediaSession.MediaItemsWithStartPosition(items.map { stationItem(this, it, it.streams.firstOrNull() ?: "") }, idx, start)
        }
        if (st.isOnDemand) {
            // Pick up where you left off (unless you finished it).
            c.positions.awaitLoaded()
            val start = c.positions.startOf(st.id)
            c.registry.remember(st)
            return MediaSession.MediaItemsWithStartPosition(listOf(stationItem(this, st, st.streams.first())), 0, start)
        }
        val favs = userState().favorites
        val list = stationQueue(st, favs, from.orEmpty())
        favoritesQueued = list === favs || list.drop(1) == favs
        // Only the chosen station is made ready now (no waiting on the others' websites): the
        // rest are queued with their best known link, and any playlist/TuneIn link among them
        // is resolved when you switch to it.
        list.forEach { c.registry.remember(it) }
        val idx = list.indexOfFirst { it.id == st.id }.coerceAtLeast(0)
        val items = list.mapIndexed { i, f -> if (i == idx) playable(st) else queued(f) }
        if (!com.israeliradio.app.data.Quiet.on) getSharedPreferences("stations", Context.MODE_PRIVATE).edit().putString("queue", if (favoritesQueued) null else runCatching { queueJson.encodeToString(QUEUE, list) }.getOrNull()).apply()
        return MediaSession.MediaItemsWithStartPosition(items, idx, C.TIME_UNSET)
    }

    private val queueJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; coerceInputValues = true }
    /** The list that Previous and Next last went through, kept whole: after a restart nobody knows a directory's stations by their ids. */
    private fun savedQueue(): List<Station>? = getSharedPreferences("stations", Context.MODE_PRIVATE).getString("queue", null)?.let { t -> runCatching { queueJson.decodeFromString(QUEUE, t) }.getOrNull() }
        // (A station that is known already may have got new links since then: those count.)
        ?.map { c.registry[it.id] ?: it }

    /** The stations of a list by their ids, as far as they are known without asking anyone. */
    private suspend fun known(ids: List<String>): List<Station> { val u = userState(); val own = (u.favorites + u.recents + u.myStreams).associateBy { it.id }; return ids.mapNotNull { c.registry[it] ?: own[it] } }

    /** The last lists each app (a car) was given: a station chosen there goes on through the list it was in. */
    private val served = HashMap<String, LinkedHashMap<String, List<String>>>()
    private fun remember(who: MediaSession.ControllerInfo, /** which list this is */ place: String, items: List<MediaItem>) {
        val ids = items.filter { it.mediaMetadata.isPlayable == true && !it.mediaId.startsWith(MediaIds.INFO_PREFIX) }.map { it.mediaId }; if (ids.size < 2) return
        val l = served.getOrPut(who.packageName) { LinkedHashMap() }; l.remove(place); l[place] = ids; while (l.size > 12) l.remove(l.keys.first())
    }
    private fun servedWith(who: MediaSession.ControllerInfo, id: String): List<String>? = served[who.packageName]?.entries?.filter { id in it.value }?.let { l -> (l.lastOrNull { it.key != MediaIds.RECENT } ?: l.lastOrNull())?.value }

    /** A TV channel was asked for, from a list or by voice: it opens in its own player, which takes this one's place. Null: something else was. */
    private suspend fun tvFor(item: MediaItem, who: MediaSession.ControllerInfo): MediaItem? {
        // (A line about the programme that is on: it plays on.)
        if (item.mediaId.startsWith(MediaIds.INFO_PREFIX)) return tvPlayer?.currentMediaItem
        val asked = item.requestMetadata.searchQuery?.takeIf { it.isNotBlank() && item.mediaId.isBlank() }
        val ch = when { item.mediaId.startsWith(CarTv.ITEM) -> carTv.find(item.mediaId.removePrefix(CarTv.ITEM)) ?: throw IllegalArgumentException("Unknown channel")
            // (A station of yours by that name is meant before a channel.)
            asked != null && userState().favorites.any { f -> listOfNotNull(f.name, f.nameHe).any { com.israeliradio.app.songinfo.normalizeName(it) == com.israeliradio.app.songinfo.normalizeName(asked) } } -> null
            asked != null -> carTv.named(asked, loose = false) ?: if (c.directory.findForVoice(asked, userState().favorites) == null) carTv.named(asked, loose = true) else null
            else -> null } ?: return null
        val list = servedWith(who, CarTv.ITEM + ch.id)?.filter { it.startsWith(CarTv.ITEM) }?.map { it.removePrefix(CarTv.ITEM) } ?: carTv.channels().filter { it.country == ch.country && it.category == ch.category }.map { it.id }
        c.tv.playInCar(ch, list)
        return c.tv.player.value?.currentMediaItem ?: carTv.item(ch, null)
    }

    private suspend fun stationForRequest(item: MediaItem): Station? {
        if (item.mediaId.startsWith(MediaIds.INFO_PREFIX)) {
            // A row in "Song info": keep playing what's on.
            currentStation()?.let { return it }
            val user = userState()
            return user.lastStationId?.let { resolveStation(it) } ?: user.favorites.firstOrNull()
        }
        if (item.mediaId.isNotBlank()) return resolveStation(item.mediaId)
        val query = item.requestMetadata.searchQuery
        val user = userState()
        if (!query.isNullOrBlank()) c.directory.findForVoice(query, user.favorites)?.let { return it }
        return user.lastStationId?.let { resolveStation(it) } ?: user.favorites.firstOrNull()
    }

    /**
     * Who may see your own files: their names, folders and links are nobody else's business. The app
     * itself, the car, the notification and what Android trusts with all players (its own controls,
     * the lock screen, Bluetooth buttons, the Assistant, an app you gave access to notifications).
     */
    private fun mayKnowFiles(session: MediaSession, x: MediaSession.ControllerInfo): Boolean = OwnFiles.mayKnow(
        x.packageName, packageName, x.isTrusted, session.isMediaNotificationController(x) || session.isAutoCompanionController(x) || session.isAutomotiveController(x),
    )
    private val sessionCommands by lazy {
        MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(SessionCommand(CMD_TOGGLE_FAVORITE, Bundle.EMPTY)).build()
    }
    private val allButQueue by lazy { MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon().remove(Player.COMMAND_GET_TIMELINE).build() }
    private var queueHidden = false

    /**
     * Android hands the queue of the notification's controller on to any app that connects the old
     * way. While your own files play it is kept back: it would list the whole folder by name. Not
     * with the car connected: its list of what comes next is that same queue. (What plays right now
     * is on the lock screen, and any app may read it, as with every player.)
     */
    private fun guardQueue() = hideQueue(player.currentMediaItem?.mediaId?.let(OwnFiles::isPrivate) == true)
    private fun hideQueue(own: Boolean) {
        if (!::session.isInitialized) return
        val hide = own && !inCar
        if (hide == queueHidden) return
        val n = session.mediaNotificationControllerInfo ?: return
        queueHidden = hide
        session.setAvailableCommands(n, sessionCommands, if (hide) allButQueue else MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
    }
    /** The queue is hidden before your files go into it: it would be handed out the moment they are in. */
    private fun <T : List<MediaItem>> hiddenFirst(items: T): T { if (items.any { OwnFiles.isPrivate(it.mediaId) }) hideQueue(true); return items }

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
            if (isCar(controller) && carControllers.decrementAndGet() <= 0) {
                carControllers.set(0)
                com.israeliradio.app.Diag.event(this@PlaybackService, "car disconnected"); guardQueue()
                c.outputs.setCar(false)
                runCatching { c.music.setCarInfo(false) }
                // (A channel that refused isn't asked again because the car comes back.)
                if (tvPlayer != null && c.tv.state.value.gaveUp) c.tv.stop()
                if (!player.playWhenReady) scheduleIdleStop()
                scope.launch { tracker.current?.let { applyNowPlaying(it) } }
            }
        }

        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            if (isCar(controller)) runCatching {
                getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putBoolean("car_seen", true).apply()
            }
            if (isCar(controller) && carControllers.incrementAndGet() == 1) {
                com.israeliradio.app.Diag.event(this@PlaybackService, "car connected"); guardQueue()
                c.outputs.setCar(true); scope.launch { delay(300); c.tvToCar() }
                runCatching { c.music.setCarInfo(c.user.carInfoTab.value) }
                scope.launch { tracker.current?.let { applyNowPlaying(it) } }
            }
            val notification = session.isMediaNotificationController(controller)
            if (isCar(controller)) wake("a car") else if (controller.packageName == packageName && !notification) wake("the app")
            val ownNow = player.currentMediaItem?.mediaId?.let(com.israeliradio.app.data.Positions::isOwn) == true
            if (notification) queueHidden = ownNow
            @Suppress("DEPRECATION")
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .setAvailablePlayerCommands(if (!mayKnowFiles(session, controller) || notification && ownNow) allButQueue else MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
                .setCustomLayout(ImmutableList.of(favoriteButton()))
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == CMD_TOGGLE_FAVORITE) {
                return scope.future {
                    if (tvPlayer != null) c.tv.state.value.channel?.let { c.tvChannels.toggleFavorite(it.id) } else currentStation()?.let { c.user.toggleFavorite(it) }
                    updateCustomLayout()
                    SessionResult(SessionResult.RESULT_SUCCESS)
                }
            }
            return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val extras = Bundle().apply {
                putBoolean("android.media.browse.SEARCH_SUPPORTED", true)
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
            }
            val root = browsableItem(MediaIds.ROOT, getString(R.string.app_name))
            return Futures.immediateFuture(LibraryResult.ofItem(root, LibraryParams.Builder().setExtras(extras).build()))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            if (mediaId.startsWith(CarTv.ITEM)) return@future carTv.find(mediaId.removePrefix(CarTv.ITEM))?.let { LibraryResult.ofItem(carTv.item(it, null), null) } ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
            val st = if (OwnFiles.isPrivate(mediaId) && !mayKnowFiles(session, browser)) null else resolveStation(mediaId)
            if (st != null) LibraryResult.ofItem(stationItem(this@PlaybackService, st), null)
            else LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            try {
                val known = mayKnowFiles(session, browser)
                val all = if (known) children(parentId)
                    else if (OwnFiles.isPrivate(parentId) || parentId == MediaIds.NOW_INFO && currentStation()?.isOnDemand == true) emptyList()
                    else children(parentId).filterNot { OwnFiles.isPrivate(it.mediaId) }
                val paged = if (pageSize in 1 until Int.MAX_VALUE) all.drop(page * pageSize).take(pageSize) else all
                remember(browser, parentId, all)
                LibraryResult.ofItemList(paged, params)
            } catch (e: Exception) {
                LibraryResult.ofError(SessionError.ERROR_IO)
            }
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = scope.future {
            val results = runCatching { c.directory.search(query) }.getOrElse { emptyList() }
            searchResults[query] = results
            // Keep only a few recent searches.
            if (searchResults.size > 5) searchResults.keys.filter { it != query }.take(searchResults.size - 5).forEach { searchResults.remove(it) }
            session.notifySearchResultChanged(browser, query, results.size + runCatching { carTv.search(query) }.getOrDefault(emptyList()).size, params)
            LibraryResult.ofVoid()
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val results = searchResults[query] ?: runCatching { c.directory.search(query) }.getOrElse { emptyList() }
            val tv = runCatching { carTv.items(carTv.search(query)) }.getOrDefault(emptyList()); val radio = results.map { stationItem(this@PlaybackService, it) }; val all = tv + radio
            remember(browser, "search:tv:$query", tv); remember(browser, "search:$query", radio)
            LibraryResult.ofItemList(if (pageSize in 1 until Int.MAX_VALUE) all.drop(page * pageSize).take(pageSize) else all, params)
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = scope.future {
            mediaItems.singleOrNull()?.let { tvFor(it, controller) }?.let { return@future mutableListOf(it) }
            hiddenFirst(mediaItems.filter { mayKnowFiles(mediaSession, controller) || !OwnFiles.isPrivate(it.mediaId) }.mapNotNull { stationForRequest(it)?.let { st -> playable(st) } }.toMutableList()).also { if (it.isNotEmpty()) radioAgain() }
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            if (mediaItems.any { OwnFiles.isPrivate(it.mediaId) } && !mayKnowFiles(mediaSession, controller)) throw IllegalArgumentException("Unknown station")
            mediaItems.singleOrNull()?.let { tvFor(it, controller) }?.let { return@future MediaSession.MediaItemsWithStartPosition(listOf(it), 0, C.TIME_UNSET) }
            val exact = mediaItems.firstOrNull()?.requestMetadata?.extras?.getBoolean(MediaIds.EXACT) == true
            if (mediaItems.size == 1 && !exact) {
                val st = stationForRequest(mediaItems[0]) ?: throw IllegalArgumentException("Unknown station")
                val ids = mediaItems[0].requestMetadata.extras?.getStringArray(MediaIds.FROM)?.toList() ?: servedWith(controller, st.id)
                // (From a widget, a tile or after a test nobody says which list: the last one, when this station was in it.)
                val from = ids?.let { known(it) } ?: savedQueue()?.takeIf { l -> controller.packageName == packageName && st.id == userState().lastStationId && l.any { it.id == st.id } }
                playlistFor(st, from).also { hiddenFirst(it.mediaItems); radioAgain() }
            } else {
                // (A file that is gone drops out: the start is found again by its id, not by its place.)
                val wanted = mediaItems.getOrNull(startIndex)?.mediaId
                val items = mediaItems.mapNotNull { stationForRequest(it)?.let { st -> playable(st) } }
                val at = items.indexOfFirst { it.mediaId == wanted }.takeIf { it >= 0 } ?: startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
                if (items.isNotEmpty()) radioAgain()
                MediaSession.MediaItemsWithStartPosition(hiddenFirst(items), at, if (items.getOrNull(at)?.mediaId == wanted) startPositionMs else C.TIME_UNSET)
            }
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val user = userState()
            val st = user.lastStationId?.let { resolveStation(it) } ?: user.favorites.firstOrNull()
                ?: throw IllegalStateException("Nothing to resume")
            // Only asking what would play (e.g. the system's media controls after a restart):
            // no network, just the station.
            if (!isForPlayback) MediaSession.MediaItemsWithStartPosition(listOf(queued(st)), 0, C.TIME_UNSET)
            else { wake("a play button"); playlistFor(st, savedQueue()?.takeIf { l -> l.any { it.id == st.id } }).also { hiddenFirst(it.mediaItems) } }
        }
    }

    private fun isCar(controller: MediaSession.ControllerInfo): Boolean = controller.packageName in OwnFiles.CAR

    companion object {
        private val QUEUE = kotlinx.serialization.builtins.ListSerializer(Station.serializer())
        /** True while the player service exists (for tests and the diagnostic report). */
        @Volatile var alive = false
        const val CMD_TOGGLE_FAVORITE = "com.israeliradio.app.TOGGLE_FAVORITE"
    }
}
