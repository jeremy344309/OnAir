package com.israeliradio.app

import android.content.Context
import com.israeliradio.app.data.RadioBrowserClient
import com.israeliradio.app.data.StationCatalog
import com.israeliradio.app.data.StationDirectory
import com.israeliradio.app.data.StationRegistry
import com.israeliradio.app.data.UserRepository
import com.israeliradio.app.logos.StationLogos
import com.israeliradio.app.playback.NowPlaying
import com.israeliradio.app.schedule.ScheduleRepository
import com.israeliradio.app.songinfo.SongEnricher
import com.israeliradio.app.songinfo.SongHistory
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** On a request for the logo of a TV channel: the report keeps quiet about your channels' websites. */
object Unsaid

/** Simple manual dependency container shared by the UI, the player service and the widget. */
class AppContainer(context: Context) {
    /** Background work for the whole app; an unexpected error is logged instead of crashing the app. */
    val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            kotlinx.coroutines.CoroutineExceptionHandler { _, e -> Diag.log("error", "background task failed: $e") },
    )
    private val app = context.applicationContext
    /** Does something that saves; says so when it can't be saved. */
    suspend fun orSay(work: suspend () -> Unit) { try { work() } catch (e: java.io.IOException) { com.israeliradio.app.data.SaveTrouble.say(app, "TV settings", e) } }
    private val ScheduleBrowserUa = com.israeliradio.app.schedule.ScheduleRepository.BROWSER_UA
    /** For stream servers and stations' sites. */
    val userAgent = "OnAir/${BuildConfig.VERSION_NAME} (${if (Here.COMPUTER) "Windows" else "Android"})"
    /** For databases that ask apps to say who they are and how to reach them (MusicBrainz's form). */
    val contactAgent = "OnAir/${BuildConfig.VERSION_NAME} ( ${BuildConfig.PROJECT_URL} )"
    /** Set by the playback service; exposed for diagnostics. */
    @Volatile var songIdentifier: com.israeliradio.app.songid.SongIdentifier? = null
    /** Live stream details of the current station (from the playback service). */
    val streamInfo = kotlinx.coroutines.flow.MutableStateFlow<com.israeliradio.app.playback.StreamInfo?>(null)

    /** The audio being played, shared by song recognition and the visualizer. */
    val audioTap = com.israeliradio.app.songid.AudioTap()

    /** Tests only: close the player this long after a pause instead of the setting's minutes. */
    @Volatile var idleStopTestMs: Long? = null

    val http: OkHttpClient = OkHttpClient.Builder()
        // Wikipedia/Wikimedia and MusicBrainz ask apps to identify themselves; other sites keep the default.
        .addInterceptor { chain ->
            val req = chain.request()
            val host = req.url.host
            if (req.header("User-Agent") == null && (host.endsWith("wikipedia.org") || host.endsWith("wikimedia.org") || host.endsWith("wikidata.org") || host.endsWith("musicbrainz.org"))) {
                chain.proceed(req.newBuilder().header("User-Agent", contactAgent).build())
            } else chain.proceed(req)
        }
        // Remembers how each website answered (shown in the diagnostic report).
        .addInterceptor { chain ->
            val host = chain.request().url.host
            try {
                chain.proceed(chain.request()).also { r ->
                    if (chain.request().tag(Unsaid::class.java) == null) Diag.source(host, r.isSuccessful || r.code == 304, if (r.isSuccessful) "" else "HTTP ${r.code}")
                }
            } catch (e: java.io.IOException) {
                if (chain.request().tag(Unsaid::class.java) == null) Diag.source(host, false, e.javaClass.simpleName + (e.message?.let { ": $it" } ?: ""))
                throw e
            }
        }
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val catalog: StationCatalog = StationCatalog.load(context)
    val registry = StationRegistry(catalog.stations)
    val radioBrowser = RadioBrowserClient(http, contactAgent)
    val songsOnAir = com.israeliradio.app.data.SongsOnAir(http, contactAgent, radioBrowser)
    val titleNames = com.israeliradio.app.data.TitleNames(http, contactAgent)
    val tuneIn = com.israeliradio.app.data.TuneInClient(http, ScheduleBrowserUa)
    val directory = StationDirectory(catalog, radioBrowser, registry, tuneIn)
    val resolver = com.israeliradio.app.playback.StreamResolver(http, tuneIn)
    val streamMemory = com.israeliradio.app.playback.StreamMemory(context)
    val warmer = com.israeliradio.app.playback.StreamWarmer(http, resolver, streamMemory)
    val user = UserRepository(context.applicationContext, catalog, registry, appScope)
    val schedules = ScheduleRepository(http)
    val logos = StationLogos(context.applicationContext)
    val songs = SongEnricher(context.applicationContext, http, contactAgent)
    val history = SongHistory(file = java.io.File(context.filesDir, "song_history.json"))
    val definitions = com.israeliradio.app.songinfo.MusicDefinitions(http)
    val people = com.israeliradio.app.songinfo.PeopleLookup(context.applicationContext, http).also { p ->
        songs.hebrewName = { name -> p.hebrewName(name) }
        songs.hebrewNames = { name -> p.hebrewNames(name) }
        songs.performerInfo = { name, hint -> p.lookup(name, performer = true, hint = hint) }
    }
    private val countryShapes by lazy {
        runCatching {
            com.israeliradio.app.data.CountryShapes.parse(context.assets.open("geo/countries.json").bufferedReader().use { it.readText() })
        }.onFailure { Diag.log("map", "country outlines unreadable: $it") }.getOrNull()
    }
    private val picks = com.israeliradio.app.data.Picks.parse(
        runCatching { context.assets.open("picks.json").bufferedReader().use { it.readText() } }.getOrDefault("{}"), catalog,
    )
    val discover = com.israeliradio.app.data.Discover(
        catalog, radioBrowser, directory, registry, { countryShapes }, picks,
        com.israeliradio.app.data.ListStore(java.io.File(context.filesDir, "lists")), appScope, tuneIn,
    )
    val updates = com.israeliradio.app.data.Updates(context.applicationContext, http)
    val backup by lazy { com.israeliradio.app.data.Backup(context.applicationContext, user, tvChannels) }
    /** Where you stopped in your files and recordings. */
    val positions = com.israeliradio.app.data.Positions(context.filesDir, appScope)
    val recorder = com.israeliradio.app.playback.StreamRecorder(context.applicationContext, http, userAgent, appScope)
    /** The stream link playing right now: station id → link (used by the recorder). */
    val playingUri = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, String>?>(null)

    /** Your own music files (folders you chose). */
    val localFiles = com.israeliradio.app.data.LocalFiles(context.applicationContext)

    /** Loudness and lyrics tags of the file playing (published by the player service). */
    val fileExtras = MutableStateFlow<com.israeliradio.app.data.FileExtras?>(null)
    val lyrics = com.israeliradio.app.lyrics.LyricsRepository(http, java.io.File(context.filesDir, "lyrics"), contactAgent)
    val listening = com.israeliradio.app.data.ListeningLog(java.io.File(context.filesDir, "listening.jsonl"))
    /** What your files sound like ("Sounds like this"). */
    val soundPrints = com.israeliradio.app.data.SoundPrints(java.io.File(context.filesDir, "sound_prints.bin"))
    val fileScanner: com.israeliradio.app.data.FileScanner by lazy { com.israeliradio.app.data.FileScanner(context.applicationContext, localFiles, soundPrints, { user.musicInsightsSaved.first() }) { music } }

    // ---- live TV

    /** For TV links only. It has no part in the diagnostic report's list of websites: the links are private. */
    private val tvHttp: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).retryOnConnectionFailure(true).build()
    }
    /** The app runs on a TV (box): its own screens for the remote control. */
    val isTvBox: Boolean by lazy { com.israeliradio.app.tv.isTelevision(context) }
    val tvChannels = com.israeliradio.app.tv.TvRepository(context.applicationContext, tvHttp, appScope)
    val tvGuide by lazy { com.israeliradio.app.tv.TvGuide(context.applicationContext, tvChannels, tvHttp, appScope) }
    private val tvEngine: Lazy<com.israeliradio.app.tv.TvEngine> = lazy { com.israeliradio.app.tv.TvEngine(context.applicationContext, tvChannels, tvHttp).also { e ->
        e.pauseRadio = { pausePlayer?.invoke() }; e.isPage = { tvTest.isPage(it) }
        e.openVideo = { ch -> ch.sources.firstNotNullOfOrNull { com.israeliradio.app.web.YouTubeLink.of(it.url) }?.let { pausePlayer?.invoke(); if (e.state.value.channel != null) e.pause(); com.israeliradio.app.ui.openUrl(context.applicationContext, it.address) } }
        e.opening = { ch, source -> tvTest.makeWay(ch.sources.getOrNull(source)?.url); tvThumbs.channelOpened(ch, source) }
        e.loadedFrom = { host -> tvThumbs.playsFrom(host) }
        e.guideNote = { id -> tvGuide.sourceOf(id)?.let { (host, rank) -> "from $host, " + when (rank) { 0 -> "picked by hand"; 1 -> "by its id"; else -> "by its name" } } ?: "none" }
        appScope.launch(kotlinx.coroutines.Dispatchers.Main) { e.state.map { it.channel?.id to it.source }.distinctUntilChanged().collectLatest { (id, source) -> if (id != null) { tvThumbs.channelOpened(e.state.value.channel, source) } else tvThumbs.channelClosed() } }
        // The notification, the lock screen and a car's screen say what's on.
        e.carHost = { carHost }
        e.carLetters = { outputs.output.value.let { o -> if (!inCar() && o.kind == com.israeliradio.app.playback.AudioOutput.Kind.BLUETOOTH && o.name != null && o.name in user.latinDevices.value) user.carLine.value to user.carLetters.value else null } }
        appScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            e.state.map { it.channel?.id.takeIf { _ -> it.web == null } }.distinctUntilChanged().collectLatest { id ->
                while (id != null) {
                    val now = System.currentTimeMillis()
                    e.setProgram(runCatching { tvGuide.programs(now, now + 1, listOf(id))[id]?.firstOrNull()?.title }.getOrNull())
                    kotlinx.coroutines.delay(30_000)
                }
            }
        }
    } }
    val tvTest: com.israeliradio.app.tv.ChannelTest by lazy { com.israeliradio.app.tv.ChannelTest(tvHttp, tvChannels, appScope, recording = { recorder.state.value != null }, onStart = { com.israeliradio.app.tv.ChannelCheckService.start(app) },
        watched = { if (!tvEngine.isInitialized()) null else tv.state.value.let { s -> s.channel?.sources?.getOrNull(s.source)?.url.takeIf { s.wantsToPlay } } }, plays = { (if (Here.COMPUTER) isRadioPlaying() else radioOn) || tvEngine.isInitialized() && tv.state.value.wantsToPlay }, network = {
        runCatching { context.getSystemService(android.net.ConnectivityManager::class.java).let { cm -> cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) } }.getOrDefault(true)
    }) }
    /** Newer copies of lists from a link, once a day; not while a check goes through the lists, or while you look at one. */
    suspend fun lookForNewerLists() = tvChannels.updateIfDue({ tvTest.state.value.running || tvChannels.looked.value != null || tvChannels.asking.value != null || deviceCheck.running })
    /** Small pictures of what is on. */
    val tvThumbs by lazy { com.israeliradio.app.tv.TvThumbs(context.applicationContext, tvHttp, tvChannels, appScope, isTvBox) { tvTest.state.value.running || com.israeliradio.app.data.Quiet.on } }
    /** "Test this device". */
    val deviceCheck by lazy { com.israeliradio.app.check.DeviceCheck(context.applicationContext, this) }
    val tv: com.israeliradio.app.tv.TvEngine by tvEngine
    /** The radio's player offers its place in the car to TV while it runs. */
    @Volatile var carHost: com.israeliradio.app.tv.TvEngine.CarHost? = null
    /** Android Auto is connected (set by the radio's player). */
    @Volatile var inCar: () -> Boolean = { false }
    /** The radio wants to play or plays, to be read from any thread. */
    @Volatile var radioOn = false
    /** Set by the radio's player while it runs. */
    @Volatile var pausePlayer: (() -> Unit)? = null
    @Volatile var radioWantsToPlay: (() -> Boolean)? = null
    fun isRadioPlaying(): Boolean = radioWantsToPlay?.invoke() == true
    /** The ids the radio's player goes through with Previous and Next. */
    @Volatile var queue: (() -> List<String>)? = null
    private val woken = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile var onWake: (() -> Unit)? = null
    /** Someone uses the app (its screen, a car, a play button): its own work starts, once. */
    fun wake() { if (woken.compareAndSet(false, true)) onWake?.invoke() }
    /** Sends numbered lines to the car radio; false when nothing is playing. */
    @Volatile var testCarDisplay: (() -> Boolean)? = null
    /** The radio starts: a TV channel that is on stops. */
    /** A TV channel plays in the radio player's place (in the car). */
    fun tvHasThePlayer() = !Here.COMPUTER && tvEngine.isInitialized() && tv.inCarNow
    fun tvToCar() { if (tvEngine.isInitialized()) tv.carConnected() }
    fun stopTvForRadio() { if (tvEngine.isInitialized()) tv.stopForRadio() }

    /** Which speaker, headphones or car the sound goes to. */
    val outputs by lazy { com.israeliradio.app.playback.OutputWatcher(context.applicationContext) }

    /** Station id the player gave up on after 10 minutes of failures (null otherwise). */
    val playbackGaveUp = MutableStateFlow<String?>(null)

    /** On-device music analysis (style, instruments, mood, key, tempo) of the audio being played. */
    val music: com.israeliradio.app.analysis.MusicAnalyzer by lazy { com.israeliradio.app.analysis.MusicAnalyzer(context.applicationContext, audioTap, appScope).also { m -> m.onPrint = { f, s, v -> fileScanner.fromPlayer(f, s, v) } } }

    /** What's on air for the playing station (published by the player service). */
    val nowPlaying = MutableStateFlow<NowPlaying?>(null)
    /** Sing along: the singer turned down. (Somebody who talks must be heard: then the voice comes back by itself.) */
    val karaoke by lazy { com.israeliradio.app.playback.Karaoke(context.applicationContext, appScope, kotlinx.coroutines.flow.combine(music.state, nowPlaying) { m, np -> m.kind == com.israeliradio.app.analysis.SoundKind.TALK || m.kind == com.israeliradio.app.analysis.SoundKind.TALK_OVER_MUSIC && np?.song == null }) }

    /** Set by the player service while it runs: re-check the current song now (tap on the song). */
    @Volatile var refreshNowPlaying: (() -> com.israeliradio.app.playback.RefreshStart)? = null
}
