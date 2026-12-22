package com.israeliradio.app

import kotlinx.coroutines.flow.first
import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.svg.SvgDecoder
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class RadioApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Diag.init(this)
        com.israeliradio.app.ui.MapMarker.checkAtStart(this)
        container = AppContainer(this)
        // A backup restore the app was closed in the middle of: put the old data back.
        container.appScope.launch { runCatching { container.backup.recoverIfInterrupted() } }
        // Once: everyone moves to the new default theme (Night colour); later choices stay.
        container.appScope.launch { runCatching { container.user.applyOneTimeLookReset() } }
        // The app language for the player, the car and the widget (Android 8–12): the choice made in
        // an earlier version (kept by AppCompat) or brought back by a restored backup.
        runCatching {
            val chosen = androidx.appcompat.app.AppCompatDelegate.getApplicationLocales().toLanguageTags()
            val saved = com.israeliradio.app.playback.AppLanguage.saved(this)
            if (saved.isEmpty() && chosen.isNotEmpty()) com.israeliradio.app.playback.AppLanguage.save(this, chosen.substringBefore(','))
        }
        container.appScope.launch {
            runCatching {
                val stored = container.user.appLanguageSaved()
                if (stored.isNotEmpty() && androidx.appcompat.app.AppCompatDelegate.getApplicationLocales().isEmpty && com.israeliradio.app.playback.AppLanguage.saved(app0()).isEmpty()) {
                    com.israeliradio.app.playback.AppLanguage.save(app0(), stored)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(stored))
                    }
                }
            }
        }
        // New files in your folders are listened to while the phone charges ("Sounds like this").
        container.appScope.launch {
            kotlinx.coroutines.delay(20_000)
            runCatching { container.localFiles.load() }
            kotlinx.coroutines.flow.combine(container.localFiles.files, container.user.musicInsightsSaved) { _, on -> on }.collect { on -> if (!on) container.fileScanner.stop(); runCatching { container.fileScanner.schedule() } }
        }
        com.israeliradio.app.playback.AppShortcuts.keepUpdated(this, container)
        // Once a day, a little after start: fetch updated station links (used from the next start).
        val app = this
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            kotlinx.coroutines.delay(15_000)
            runCatching { com.israeliradio.app.data.StationCatalog.refreshOnline(app, container.http) }
        }
    }

    private fun app0(): android.content.Context = this

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { container.http }))
                add(SvgDecoder.Factory())
            }
            // Pictures fade in instead of popping up.
            .crossfade(220)
            .build()
}

/** Simple manual dependency container shared by the UI, the player service and the widget. */
class AppContainer(context: Context) {
    /** Background work for the whole app; an unexpected error is logged instead of crashing the app. */
    val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            kotlinx.coroutines.CoroutineExceptionHandler { _, e -> Diag.log("error", "background task failed: $e") },
    )
    private val ScheduleBrowserUa = com.israeliradio.app.schedule.ScheduleRepository.BROWSER_UA
    val userAgent = "OnAir/${BuildConfig.VERSION_NAME} (Android)"
    /** Set by the playback service; exposed for diagnostics. */
    @Volatile var songIdentifier: com.israeliradio.app.songid.SongIdentifier? = null
    /** Live stream details of the current station (from the playback service). */
    val streamInfo = kotlinx.coroutines.flow.MutableStateFlow<com.israeliradio.app.playback.StreamInfo?>(null)

    /** The audio being played, shared by song recognition and the visualizer. */
    val audioTap = com.israeliradio.app.songid.AudioTap()

    /** Tests only: close the player this long after a pause instead of the setting's minutes. */
    @Volatile var idleStopTestMs: Long? = null

    val http: OkHttpClient = OkHttpClient.Builder()
        // Wikipedia/Wikimedia ask apps to identify themselves; other sites keep the default.
        .addInterceptor { chain ->
            val req = chain.request()
            val host = req.url.host
            if (req.header("User-Agent") == null && (host.endsWith("wikipedia.org") || host.endsWith("wikimedia.org") || host.endsWith("wikidata.org"))) {
                chain.proceed(req.newBuilder().header("User-Agent", "OnAir/${BuildConfig.VERSION_NAME} (${BuildConfig.PROJECT_URL})").build())
            } else chain.proceed(req)
        }
        // Remembers how each website answered (shown in the diagnostic report).
        .addInterceptor { chain ->
            val host = chain.request().url.host
            try {
                chain.proceed(chain.request()).also { r ->
                    Diag.source(host, r.isSuccessful || r.code == 304, if (r.isSuccessful) "" else "HTTP ${r.code}")
                }
            } catch (e: java.io.IOException) {
                Diag.source(host, false, e.javaClass.simpleName + (e.message?.let { ": $it" } ?: ""))
                throw e
            }
        }
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val catalog: StationCatalog = StationCatalog.load(context)
    val registry = StationRegistry(catalog.stations)
    val radioBrowser = RadioBrowserClient(http, userAgent)
    val tuneIn = com.israeliradio.app.data.TuneInClient(http, ScheduleBrowserUa)
    val directory = StationDirectory(catalog, radioBrowser, registry, tuneIn)
    val resolver = com.israeliradio.app.playback.StreamResolver(http, tuneIn)
    val streamMemory = com.israeliradio.app.playback.StreamMemory(context)
    val warmer = com.israeliradio.app.playback.StreamWarmer(http, resolver, streamMemory)
    val user = UserRepository(context.applicationContext, catalog, registry, appScope)
    val schedules = ScheduleRepository(http)
    val logos = StationLogos(context.applicationContext)
    val songs = SongEnricher(context.applicationContext, http, "OnAir/${BuildConfig.VERSION_NAME} (${BuildConfig.PROJECT_URL})")
    val history = SongHistory(file = java.io.File(context.filesDir, "song_history.json"))
    val definitions = com.israeliradio.app.songinfo.MusicDefinitions(http)
    val people = com.israeliradio.app.songinfo.PeopleLookup(context.applicationContext, http).also { p ->
        songs.hebrewName = { name -> p.hebrewName(name) }
        songs.hebrewNames = { name -> p.hebrewNames(name) }
        songs.performerInfo = { name -> p.lookup(name, performer = true) }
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
    val backup by lazy { com.israeliradio.app.data.Backup(context.applicationContext, user, podcasts) }
    val podcasts = com.israeliradio.app.data.PodcastRepository(context.applicationContext, http, userAgent)
    val recorder = com.israeliradio.app.playback.StreamRecorder(context.applicationContext, http, userAgent, appScope)
    /** The stream link playing right now: station id → link (used by the recorder). */
    val playingUri = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, String>?>(null)

    /** Your own music files (folders you chose). */
    val localFiles = com.israeliradio.app.data.LocalFiles(context.applicationContext)

    /** Loudness and lyrics tags of the file playing (published by the player service). */
    val fileExtras = MutableStateFlow<com.israeliradio.app.data.FileExtras?>(null)
    val lyrics = com.israeliradio.app.lyrics.LyricsRepository(http, java.io.File(context.filesDir, "lyrics"), "OnAir/${BuildConfig.VERSION_NAME} (${BuildConfig.PROJECT_URL})")
    val listening = com.israeliradio.app.data.ListeningLog(java.io.File(context.filesDir, "listening.jsonl"))
    /** What your files sound like ("Sounds like this"). */
    val soundPrints = com.israeliradio.app.data.SoundPrints(java.io.File(context.filesDir, "sound_prints.bin"))
    val fileScanner: com.israeliradio.app.data.FileScanner by lazy { com.israeliradio.app.data.FileScanner(context.applicationContext, localFiles, soundPrints, { user.musicInsightsSaved.first() }) { music } }

    /** Which speaker, headphones or car the sound goes to. */
    val outputs by lazy { com.israeliradio.app.playback.OutputWatcher(context.applicationContext) }

    /** Station id the player gave up on after 10 minutes of failures (null otherwise). */
    val playbackGaveUp = MutableStateFlow<String?>(null)

    /** On-device music analysis (style, instruments, mood, key, tempo) of the audio being played. */
    val music: com.israeliradio.app.analysis.MusicAnalyzer by lazy { com.israeliradio.app.analysis.MusicAnalyzer(context.applicationContext, audioTap, appScope).also { m -> m.onPrint = { f, s, v -> fileScanner.fromPlayer(f, s, v) } } }

    /** What's on air for the playing station (published by the player service). */
    val nowPlaying = MutableStateFlow<NowPlaying?>(null)

    /** Set by the player service while it runs: re-check the current song now (tap on the song). */
    @Volatile var refreshNowPlaying: (() -> com.israeliradio.app.playback.RefreshStart)? = null
}

val Context.container: AppContainer get() = (applicationContext as RadioApp).container
