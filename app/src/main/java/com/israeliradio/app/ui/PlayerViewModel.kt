package com.israeliradio.app.ui

import android.app.Application
import android.content.ComponentName
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.data.Quality
import com.israeliradio.app.data.Station
import com.israeliradio.app.data.UserState
import com.israeliradio.app.playback.PlaybackService
import com.israeliradio.app.playback.kanSongChannel
import com.israeliradio.app.data.SongLanguage
import com.israeliradio.app.playback.NowPlaying
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.parseStreamTitle
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PlayerUi(
    val station: Station? = null,
    val title: String? = null,
    val subtitle: String? = null,
    val playing: Boolean = false,
    val wantsToPlay: Boolean = false,
    val buffering: Boolean = false,
    val error: String? = null,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    /** The stations the previous/next buttons would switch to (shown under the buttons). */
    val previousStation: Station? = null,
    val nextStation: Station? = null,
    /** Your files: shuffle and repeat (Player.REPEAT_MODE_*), and what plays next in the folder. */
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val upNext: List<Station> = emptyList(),
)

class PlayerViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.container
    private val _ui = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = _ui.asStateFlow()
    val user: StateFlow<UserState> = c.user.state
    val quality: StateFlow<Quality> = c.user.quality
    val nowPlaying: StateFlow<NowPlaying?> = c.nowPlaying
    val songLanguage: StateFlow<SongLanguage> = c.user.songLanguage
    val leveler: StateFlow<Boolean> = c.user.leveler
    val songIdMode: StateFlow<com.israeliradio.app.songid.SongIdMode> = c.user.songIdMode
    val streamInfo: StateFlow<com.israeliradio.app.playback.StreamInfo?> = c.streamInfo
    val visualizer: StateFlow<VisualizerStyle> = c.user.visualizer
    val peoplePhotos: StateFlow<Boolean> = c.user.peoplePhotos
    val playerLayout: StateFlow<PlayerLayout> = c.user.playerLayout
    fun setPlayerLayout(l: PlayerLayout) = viewModelScope.launch { c.user.setPlayerLayout(l) }
    val peopleYears: StateFlow<Boolean> = c.user.peopleYears
    val visualizerEngine by lazy { VisualizerEngine(c.audioTap) }
    val audioTap get() = c.audioTap
    fun setVisualizer(s: VisualizerStyle) = viewModelScope.launch { c.user.setVisualizer(s) }
    fun setPeoplePhotos(on: Boolean) = viewModelScope.launch { c.user.setPeoplePhotos(on) }
    fun setPeopleYears(on: Boolean) = viewModelScope.launch { c.user.setPeopleYears(on) }
    suspend fun people(song: com.israeliradio.app.songinfo.SongInfo, he: Boolean, lookUp: Boolean = true) = c.people.forSong(song, he, lookUp)
    /** The same, with everyone found so far each time one more is. */
    suspend fun peopleOneByOne(song: com.israeliradio.app.songinfo.SongInfo, he: Boolean, onFound: suspend (List<com.israeliradio.app.songinfo.SongPerson>) -> Unit) = c.people.forSong(song, he, true, onFound)
    suspend fun personDates(p: com.israeliradio.app.songinfo.SongPerson) = c.people.dates(p)

    /** Hosts of the show on air (photo and years when Wikipedia knows them). */
    suspend fun hosts(names: String) = c.people.forHosts(names)

    // ---------------------------------------------------------------- app updates

    val updateState = c.updates.state
    suspend fun checkForUpdate() = c.updates.check()
    suspend fun writeBackup(uri: android.net.Uri, withTvLinks: Boolean) = c.backup.write(uri, withTvLinks)
    suspend fun readBackup(uri: android.net.Uri) = c.backup.read(uri)
    suspend fun restoreBackup(contents: com.israeliradio.app.data.Backup.Contents) = c.backup.restore(contents)
    suspend fun installUpdate(r: com.israeliradio.app.data.Updates.Release) = c.updates.downloadAndInstall(r)
    fun openInstaller(s: com.israeliradio.app.data.Updates.State.Ready) = c.updates.install(s.file, s.release)

    init {
        // Quietly, whenever the app is opened ([UpdateNotice] says it).
        viewModelScope.launch { runCatching { c.updates.checkIfDue() } }
    }

    /** Tap on the song: re-check what's playing and look its details up again. */
    fun refreshSong(): com.israeliradio.app.playback.RefreshStart {
        val r = c.refreshNowPlaying?.invoke() ?: com.israeliradio.app.playback.RefreshStart.NOTHING_PLAYING
        if (r == com.israeliradio.app.playback.RefreshStart.STARTED) {
            val np = c.nowPlaying.value
            val s = np?.song
            val names = buildList {
                if (s != null) {
                    addAll(listOfNotNull(s.artist, s.artistHe, s.artistEn))
                    (s.lyricists + s.composers + s.writers).forEach { p -> addAll(listOfNotNull(p.name(true), p.name(false))) }
                }
                np?.host?.let { add(it) }
            }
            viewModelScope.launch { c.people.forgetMisses(names) }
        }
        return r
    }
    val historyVersion: StateFlow<Int> = c.history.version
    private val _favNow = MutableStateFlow<Map<String, String>>(emptyMap())
    val favoritesNow: StateFlow<Map<String, String>> = _favNow.asStateFlow()
    private val _favSongs = MutableStateFlow<Map<String, com.israeliradio.app.songinfo.RawSong>>(emptyMap())
    /** The songs on now at the favorite stations that publish them (station id → song), for "artists you follow". */
    val favoriteSongs: StateFlow<Map<String, com.israeliradio.app.songinfo.RawSong>> = _favSongs.asStateFlow()

    fun history(stationId: String) = c.history.list(stationId)

    /** Whether song details should use Hebrew (labels and names), per the setting. */
    fun songHebrew(song: com.israeliradio.app.songinfo.SongInfo? = null): Boolean =
        com.israeliradio.app.songinfo.songInHebrew(c.user.songLanguage.value, song, isHebrew())

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var pending: (MediaController) -> Unit = {}

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            refresh()
            // Paused from the notification while the app is in the background: let go too.
            if (inBackground && !player.playWhenReady) android.os.Handler(android.os.Looper.getMainLooper()).post { releaseIfIdle() }
        }
    }

    init {
        connect()
    }

    private var connecting = false

    private fun connect() {
        if (connecting) return
        connecting = true
        val ctx = getApplication<Application>()
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val f = MediaController.Builder(ctx, token)
            // The player can close (e.g. after a long pause): forget it, and connect again when needed.
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    if (this@PlayerViewModel.controller === controller) this@PlayerViewModel.controller = null
                    _ui.value = _ui.value.copy(playing = false, wantsToPlay = false, buffering = false)
                }
            })
            .buildAsync()
        controllerFuture = f
        f.addListener({
            connecting = false
            runCatching { f.get() }.getOrNull()?.let { mc ->
                controller = mc
                mc.addListener(listener)
                refresh()
                pending(mc); pending = {}
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    @Volatile private var inBackground = false

    /** The app went to the background: let go of the player unless it's playing. */
    fun onBackground() {
        inBackground = true
        releaseIfIdle()
    }

    fun onForeground() {
        inBackground = false
        if (controller?.isConnected != true) connect() else refresh()
    }

    /** The app speaks another language now: so do the names in the bar. */
    fun wordsChanged() = refresh()

    private fun releaseIfIdle() {
        val mc = controller ?: return
        if (!inBackground || mc.playWhenReady) return
        controller = null
        mc.removeListener(listener)
        mc.release()
    }

    private fun withController(block: (MediaController) -> Unit) {
        val mc = controller
        if (mc != null && mc.isConnected) block(mc) else { pending = block; connect() }
    }

    private fun refresh() {
        val p = controller ?: return
        // (A TV channel has the player's place in the car: the radio rests meanwhile.)
        if (p.currentMediaItem != null && c.registry[p.currentMediaItem!!.mediaId] == null && c.tvHasThePlayer()) { _ui.value = _ui.value.copy(playing = false, wantsToPlay = false, buffering = false, error = null); return }
        val id = p.currentMediaItem?.mediaId
        val st = id?.let { c.registry[it] }
        val meta = p.mediaMetadata
        val name = st?.displayName(isHebrew())
        // The song as the app knows it (the player's own title has extras added while in the car).
        val np = c.nowPlaying.value?.takeIf { it.stationId == id }
        val song = np?.song
        val he = songHebrew(song)
        // (The display title: the plain title can be spelled in Latin letters for a car radio.)
        val metaTitle = (meta.displayTitle ?: meta.title)?.toString()?.takeIf { it.isNotBlank() }
        val title = song?.displayTitle(he) ?: np?.program ?: metaTitle?.takeIf { st?.isOnDemand == true } ?: name ?: metaTitle
        val artist = (song?.displayArtist(he) ?: if (st?.isOnDemand == true) (meta.subtitle ?: meta.artist)?.toString() else null)?.takeIf { it.isNotBlank() && it != title }
        _ui.value = PlayerUi(
            station = st,
            title = title,
            subtitle = artist ?: if (title != name) name else null,
            playing = p.isPlaying,
            wantsToPlay = p.playWhenReady,
            buffering = p.playWhenReady && p.playbackState == Player.STATE_BUFFERING,
            error = p.playerError?.let { describe(it, st, c.playbackGaveUp.value == id) },
            hasNext = p.hasNextMediaItem(),
            hasPrevious = p.hasPreviousMediaItem(),
            previousStation = runCatching { p.previousMediaItemIndex.takeIf { it != androidx.media3.common.C.INDEX_UNSET }?.let { c.registry[p.getMediaItemAt(it).mediaId] } }.getOrNull(),
            nextStation = runCatching { p.nextMediaItemIndex.takeIf { it != androidx.media3.common.C.INDEX_UNSET }?.let { c.registry[p.getMediaItemAt(it).mediaId] } }.getOrNull(),
            shuffle = p.shuffleModeEnabled,
            repeat = p.repeatMode,
            upNext = if (st?.kind == com.israeliradio.app.data.LocalFiles.KIND) upNext(p) else emptyList(),
        )
    }

    // The app's own language, also on Android 8–12 where the application's resources don't follow it.
    private fun isHebrew(): Boolean = com.israeliradio.app.playback.isHebrewUi(getApplication())

    private fun describe(e: PlaybackException, st: com.israeliradio.app.data.Station?, gaveUp: Boolean): String {
        val ctx = com.israeliradio.app.playback.AppLanguage.wrap(getApplication())
        return when {
            gaveUp -> ctx.getString(R.string.error_gave_up)
            e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> ctx.getString(R.string.error_network)
            st?.isOnDemand == true -> ctx.getString(R.string.error_episode)
            else -> ctx.getString(R.string.error_stream)
        }
    }

    val discover get() = c.discover

    /** Home's rows further down: their stations now, and the pictures at the front of each row. */
    suspend fun preloadHome(favorites: List<Station>, recents: List<Station>, hidden: Set<com.israeliradio.app.data.HomeSection>) {
        kotlinx.coroutines.delay(300)
        val rows = c.discover.preload(java.time.LocalTime.now().hour, favorites, recents)
        val show = listOf(com.israeliradio.app.data.HomeSection.TIME_OF_DAY, com.israeliradio.app.data.HomeSection.TRENDING, com.israeliradio.app.data.HomeSection.FOR_YOU)
        preloadLogos(rows.filterIndexed { i, _ -> show.getOrNull(i) !in hidden }.flatMap { it.take(8) })
    }

    /** Puts station pictures in the picture cache, so their cards appear complete. */
    private fun preloadLogos(stations: List<Station>) {
        val ctx = getApplication<Application>()
        stations.mapNotNull { it.logo }.distinct().take(40).forEach { url -> pictureAhead(ctx, url, 256) }
    }

    /** Tries the stations at the front of a country's rows; returns the page without the ones that don't answer (null = all fine). */
    suspend fun checkCountry(code: String, page: com.israeliradio.app.data.CountryPage): com.israeliradio.app.data.CountryPage? {
        val front = (page.top + page.sections.flatMap { it.stations.take(4) }).distinctBy { it.id }.filter { !it.builtIn }.take(28)
        val failed = c.warmer.failing(front)
        return if (failed.isEmpty()) null else c.discover.withoutFailing(code, page, failed)
    }
    val homeHidden: StateFlow<Set<com.israeliradio.app.data.HomeSection>> = c.user.homeHidden
    fun setHomeSection(s: com.israeliradio.app.data.HomeSection, visible: Boolean) = viewModelScope.launch { c.user.setHomeSection(s, visible) }
    val carInfoTab: StateFlow<Boolean> = c.user.carInfoTab
    val carQuality: StateFlow<Boolean> = c.user.carQuality
    val carPhotos: StateFlow<Boolean> = c.user.carPhotos
    fun setCarInfoTab(on: Boolean) = viewModelScope.launch { c.user.setCarInfoTab(on) }
    fun setCarQuality(on: Boolean) = viewModelScope.launch { c.user.setCarQuality(on) }
    fun setCarPhotos(on: Boolean) = viewModelScope.launch { c.user.setCarPhotos(on) }
    /** The equalizer an output without its own settings uses, and each output's own. */
    val eq: StateFlow<com.israeliradio.app.data.EqSettings> = c.user.eq
    val eqOutputs: StateFlow<Map<String, com.israeliradio.app.data.EqSettings>> = c.user.eqOutputs
    val audioOutput: StateFlow<com.israeliradio.app.playback.AudioOutput> get() = c.outputs.output
    fun setEq(output: String, s: com.israeliradio.app.data.EqSettings) = viewModelScope.launch { c.user.setEq(output, s) }
    fun forgetEq(output: String, name: String) = viewModelScope.launch { val was = c.user.eqOutputs.value[output]; c.user.forgetEq(output); if (was != null) note(R.string.eq_forgotten_fmt, name) { c.user.setEq(output, was) } }
    /** A ready-made sound in the place of sliders set by hand: they can be had back. */
    fun setEqPreset(output: String, was: com.israeliradio.app.data.EqSettings, s: com.israeliradio.app.data.EqSettings) = viewModelScope.launch { c.user.setEq(output, s); if (was.preset == "custom" && s.preset != "custom") note(R.string.eq_replaced) { c.user.setEq(output, was) } }

    /** Adds a stream link to "My streams" (and favorites) and plays it. */
    fun addStream(name: String, url: String) = viewModelScope.launch {
        val st = com.israeliradio.app.data.PlaylistImport.station(name, url)
        c.user.addMyStreams(listOf(st))
        if (!c.user.isFavorite(st.id)) c.user.toggleFavorite(st)
        play(st)
    }

    /** What came of adding a station file, as the text to show. */
    sealed interface Imported { class Done(val found: Int, val added: Int) : Imported; class Problem(val text: Int) : Imported }

    /** Reads an .m3u / .pls file and adds its stations to "My streams"; a file that is too big is refused, never cut. */
    suspend fun importPlaylist(uri: android.net.Uri): Imported {
        val ctx = getApplication<Application>()
        val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { ctx.contentResolver.openInputStream(uri)?.use { s -> com.israeliradio.app.data.PlaylistImport.readAll(s) } }
        }.getOrElse { return Imported.Problem(if (it is com.israeliradio.app.data.PlaylistImport.TooBig) R.string.import_too_big else R.string.import_unreadable) } ?: return Imported.Problem(R.string.import_unreadable)
        val text = bytes.toString(Charsets.UTF_8)
        if (com.israeliradio.app.data.PlaylistImport.looksLikeTv(text)) return Imported.Problem(R.string.import_is_tv)
        val entries = com.israeliradio.app.data.PlaylistImport.parse(text)
        if (entries.isEmpty()) return Imported.Problem(R.string.import_none)
        return Imported.Done(entries.size, c.user.addMyStreams(entries.map { com.israeliradio.app.data.PlaylistImport.station(it.name, it.url) }))
    }

    fun removeMyStream(id: String) = viewModelScope.launch { c.user.removeMyStream(id) }

    // ---------------------------------------------------------- tabs and Home order
    val homeOrder: StateFlow<List<com.israeliradio.app.data.HomeSection>> = c.user.homeOrder
    fun moveHomeSection(s: com.israeliradio.app.data.HomeSection, delta: Int) = viewModelScope.launch { c.user.moveHomeSection(s, delta) }
    fun resetHome() = viewModelScope.launch { val o = homeOrder.value; val h = homeHidden.value; c.user.resetHome(); note(R.string.home_reset_done) { c.user.putHome(o, h) } }
    fun shortenHome() = viewModelScope.launch { val o = homeOrder.value; val h = homeHidden.value; c.user.shortenHome(); note(R.string.home_short_done) { c.user.putHome(o, h) } }
    val homeWhole: StateFlow<Boolean> = c.user.homeWhole
    val tvTab: StateFlow<Boolean> = c.user.tvTab
    val tvLists get() = c.tvChannels.lists
    val lyricsLookup: StateFlow<Boolean> = c.user.lyricsLookup
    val carWriters: StateFlow<Boolean> = c.user.carWriters
    /** One of the plain on/off settings, by its stored name. */
    fun setSwitch(key: String, on: Boolean) = viewModelScope.launch { c.user.setSwitch(key, on) }
    val latinDevices: StateFlow<Set<String>> = c.user.latinDevices
    fun setLatinDevice(name: String, on: Boolean) = viewModelScope.launch { c.user.setLatinDevice(name, on) }
    val carLine: StateFlow<com.israeliradio.app.playback.CarLineMode> = c.user.carLine
    fun setCarLine(m: com.israeliradio.app.playback.CarLineMode) = viewModelScope.launch { c.user.setCarLine(m) }
    val carLetters: StateFlow<Int> = c.user.carLetters
    fun setCarLetters(n: Int) = viewModelScope.launch { c.user.setCarLetters(n) }
    /** False when no station is playing. */
    fun testCarDisplay(): Boolean = c.testCarDisplay?.invoke() == true

    // ---------------------------------------------------------- your files and recordings
    val speed: StateFlow<Float> = c.positions.speed
    private val speeds = listOf(0.8f, 1f, 1.2f, 1.5f, 1.75f, 2f)
    fun nextSpeed() = viewModelScope.launch {
        val cur = c.positions.speed.value
        val next = speeds.firstOrNull { it > cur + 0.01f } ?: speeds.first()
        c.positions.setSpeed(next)
        withController { mc -> if (mc.currentMediaItem?.mediaId?.startsWith(com.israeliradio.app.data.Positions.RECORDING) == true) mc.setPlaybackSpeed(next) }
    }
    fun seekBy(ms: Long) = withController { mc -> mc.seekTo((mc.currentPosition + ms).coerceIn(0, mc.duration.takeIf { it > 0 } ?: Long.MAX_VALUE)) }
    fun seekTo(ms: Long) = withController { mc -> mc.seekTo(ms.coerceAtLeast(0)) }
    fun toggleShuffle() = withController { mc -> mc.shuffleModeEnabled = !mc.shuffleModeEnabled }
    /** Off → repeat the folder → repeat this one → off. */
    fun cycleRepeat() = withController { mc ->
        mc.repeatMode = when (mc.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }
    }
    /** The stations Previous and Next go through, in order. */
    fun stationQueue(): List<Station> = c.queue?.invoke().orEmpty().mapNotNull { c.registry[it] }
    /** Plays the queued file or station with this id. */
    fun playQueued(id: String) = withController { mc ->
        if (c.tvHasThePlayer()) { c.registry[id]?.let { play(it, stationQueue()) }; return@withController }
        val i = (0 until mc.mediaItemCount).firstOrNull { mc.getMediaItemAt(it).mediaId == id } ?: return@withController
        if (c.registry[id]?.isOnDemand == false) mc.seekToDefaultPosition(i) else mc.seekTo(i, 0L)
        mc.play()
    }

    /** The next files in play order (shuffle included), at most 30. */
    private fun upNext(p: Player): List<Station> = runCatching {
        val tl = p.currentTimeline
        if (tl.isEmpty) return@runCatching emptyList()
        val out = mutableListOf<Station>()
        var i = p.currentMediaItemIndex
        val seen = HashSet<Int>().apply { add(i) }
        while (out.size < 30) {
            i = tl.getNextWindowIndex(i, if (p.repeatMode == Player.REPEAT_MODE_ALL) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF, p.shuffleModeEnabled)
            if (i == androidx.media3.common.C.INDEX_UNSET || !seen.add(i)) break
            c.registry[p.getMediaItemAt(i).mediaId]?.let { out += it }
        }
        out
    }.getOrDefault(emptyList())
    // ------------------------------------------------------------------ my files by sound

    val fileScan: StateFlow<com.israeliradio.app.data.FileScanner.Progress> get() = c.fileScanner.progress
    val soundCount: StateFlow<Int> get() = c.soundPrints.count
    suspend fun refreshFileScan() { runCatching { c.fileScanner.refreshCounts() } }
    fun startFileScan() { c.fileScanner.startedByHand(); c.appScope.launch { c.fileScanner.run() } }
    fun stopFileScan() { c.fileScanner.stop() }

    suspend fun filesWithSound(): List<Pair<com.israeliradio.app.data.LocalFile, com.israeliradio.app.data.SoundPrint>> {
        c.localFiles.load()
        val byId = c.localFiles.files.value.associateBy { it.id }
        return c.soundPrints.all().filter { it.vector.isNotEmpty() }.mapNotNull { p -> byId[p.id]?.let { it to p } }
    }

    /** Files that sound most like the file [id]; it is listened to first when that hasn't happened yet. */
    suspend fun similarFiles(id: String): List<Pair<com.israeliradio.app.data.LocalFile, com.israeliradio.app.data.SoundPrint>> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            c.localFiles.load()
            val seed = c.soundPrints.get(id)?.takeIf { it.vector.isNotEmpty() } ?: c.localFiles.byId(id)?.let { f ->
                runCatching { c.music.sample(f.uri) }.getOrNull()?.let { (s, v) -> c.fileScanner.fromPlayer(f.uri, s, v) }
                c.music.releaseIfIdle()
                c.soundPrints.get(id)?.takeIf { it.vector.isNotEmpty() }
            } ?: return@withContext emptyList()
            val all = filesWithSound()
            val byId = all.associateBy { it.second.id }
            com.israeliradio.app.data.SoundPrints.similar(seed, all.map { it.second }).mapNotNull { byId[it.first.id] }
        }

    /** Plays these files in this order, starting with [first]. */
    fun playFiles(files: List<com.israeliradio.app.data.LocalFile>, first: com.israeliradio.app.data.LocalFile? = null) {
        if (files.isEmpty()) return
        // (A long list is queued around the tapped file, never from its beginning.)
        val at = first?.let { f -> files.indexOfFirst { it.id == f.id } } ?: 0
        val list = if (at < 0) listOf(first!!) else com.israeliradio.app.data.LocalFiles.window(files.size, at).let { files.slice(it) }
        list.forEach { c.registry.remember(it.toStation()) }
        if (c.user.openPlayer.value || c.isTvBox) openPlayerAsks.trySend(Unit)
        val start = first?.let { f -> list.indexOfFirst { it.id == f.id } }?.coerceAtLeast(0) ?: 0
        withController { mc ->
            // (Marked as the exact selection: one file alone would otherwise bring its whole folder.)
            val exact = MediaItem.RequestMetadata.Builder().setExtras(android.os.Bundle().apply { putBoolean(com.israeliradio.app.playback.MediaIds.EXACT, true) }).build()
            mc.setMediaItems(list.map { MediaItem.Builder().setMediaId(it.id).setRequestMetadata(exact).build() }, start, androidx.media3.common.C.TIME_UNSET)
            mc.prepare(); mc.play()
        }
    }

    // ------------------------------------------------------------------ lyrics

    /** The words of [song]: from your own file (or a .lrc next to it) first, then the open lyrics library. */
    suspend fun lyrics(song: SongInfo?, station: Station): com.israeliradio.app.lyrics.Lyrics? {
        testWords?.let { return it }
        val isFile = station.kind == com.israeliradio.app.data.LocalFiles.KIND
        if (isFile) {
            val own = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val beside = station.streams.firstOrNull()?.let { com.israeliradio.app.data.FileExtras.lrcBeside(getApplication(), it) }
                com.israeliradio.app.lyrics.Lyrics.fromText(beside, "file")
                    ?: com.israeliradio.app.lyrics.Lyrics.fromText(c.fileExtras.value?.takeIf { it.fileId == station.id }?.lyrics, "file")
            }
            if (own?.synced == true) return own
            val s = song ?: return own
            val online = runCatching { c.lyrics.find(s, position().second.takeIf { it > 0 }?.let { it / 1000.0 }, ownFile = true) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            return if (online?.synced == true) online else own ?: online
        }
        return song?.let { c.lyrics.find(it, it.durationMs?.takeIf { d -> d > 30_000 }?.let { d -> d / 1000.0 }) }
    }

    /** Seconds into the song that can be heard now; null when not known (a station, until Shazam has heard it). */
    fun songPosition(song: SongInfo?, station: Station): Double? {
        testSongAt?.let { return it() }
        if (station.kind == com.israeliradio.app.data.LocalFiles.KIND) return controller?.takeIf { it.currentMediaItem?.mediaId == station.id }?.let { it.currentPosition / 1000.0 }
        val s = song ?: return null
        // Asked for every frame while the words move: the names are compared once per match and song.
        return c.songIdentifier?.positionSec { m ->
            val k = matched
            if (k != null && k.first === m && k.second == s) return@positionSec k.third
            val (he, en) = com.israeliradio.app.songinfo.splitBilingualTitle(m.title)
            val same = listOfNotNull(he, en, m.title).any { t -> listOfNotNull(s.title, s.titleHe, s.titleEn).any { com.israeliradio.app.songinfo.titlesMatch(it, t) } } &&
                listOfNotNull(s.artist, s.artistHe, s.artistEn).any { com.israeliradio.app.songinfo.artistsMatch(it, m.artist) || com.israeliradio.app.songinfo.crossScriptArtistMatch(it, m.artist) }
            matched = Triple(m, s, same)
            same
        }
    }
    private var matched: Triple<com.israeliradio.app.songid.ShazamMatch, SongInfo, Boolean>? = null

    /** Asks Shazam where in the song the sound is (only while the lyrics are open). False when song identification is off or resting. */
    fun askSongPosition(): Boolean {
        val id = c.songIdentifier ?: return false
        if (c.user.songIdMode.value == com.israeliradio.app.songid.SongIdMode.OFF || !id.available) return false
        id.requestNow()
        return true
    }

    /** Position and length of what's playing (ms). */
    fun position(): Pair<Long, Long> = controller?.let { it.currentPosition to it.duration.coerceAtLeast(0) } ?: (0L to 0L)

    // ---------------------------------------------------------- recorder
    val recordingState = c.recorder.state
    val recordingsVersion = c.recorder.version
    suspend fun recordings() = c.recorder.list()
    suspend fun deleteRecording(r: com.israeliradio.app.playback.Recording) = c.recorder.delete(r)
    fun stopRecording() = c.recorder.stop()
    /** How each recording ended (said once, after its file is closed). */
    val recordingEnds = c.recorder.ended
    fun isRecording(stationId: String?) = c.recorder.isRecording(stationId)
    /** Starts recording [station] (the link it's playing now, or its first link). */
    fun toggleRecording(station: Station) = viewModelScope.launch {
        if (c.recorder.isRecording(station.id)) { c.recorder.stop(); return@launch }
        val url = c.playingUri.value?.takeIf { it.first == station.id }?.second
            ?: runCatching { c.resolver.resolve(station.streams.first()) }.getOrDefault(station.streams.firstOrNull().orEmpty())
        c.recorder.start(station, url, station.displayName(isHebrew()))
    }

    // ---------------------------------------------------------- diagnostics
    val diagOn = kotlinx.coroutines.flow.MutableStateFlow(com.israeliradio.app.Diag.enabled)
    fun setDiag(on: Boolean) { com.israeliradio.app.Diag.setEnabled(getApplication(), on); diagOn.value = on }

    /** A snapshot of settings and what's playing, for the diagnostic report. */
    private suspend fun details(): String = buildString {
        val u = c.user
        appendLine("Playing: ${controller?.currentMediaItem?.mediaId?.let { if (com.israeliradio.app.data.Positions.isOwn(it)) "a file of yours" else it } ?: "-"} (playing=${controller?.isPlaying})")
        appendLine("Now playing: ${c.nowPlaying.value?.let { if (com.israeliradio.app.data.Positions.isOwn(it.stationId)) "a file of yours" else it.toString() }}")
        appendLine("Stream: ${c.streamInfo.value}")
        appendLine("Favorites: ${u.current().favorites.joinToString { it.id }}")
        appendLine("My streams: ${u.current().myStreams.size} · Recents: ${u.current().recents.size}")
        appendLine("Quality=${u.quality.value} leveler=${u.leveler.value} eq=${u.eqOutputs.value[c.outputs.output.value.key] ?: u.eq.value} (output: ${c.outputs.output.value.kind}, own settings for ${u.eqOutputs.value.size})")
        appendLine("Song language=${u.songLanguage.value} song ID=${u.songIdMode.value} photos=${u.peoplePhotos.value} pictures=${u.playerLayout.value} years=${u.peopleYears.value}")
        appendLine("Home order=${u.homeOrder.value} hidden=${u.homeHidden.value}")
        appendLine("Tabs: tv=${u.tvTab.value} · open player=${u.openPlayer.value}")
        appendLine("Car: info tab=${u.carInfoTab.value} quality=${u.carQuality.value} photos=${u.carPhotos.value} writers=${u.carWriters.value} · Latin text for ${u.latinDevices.value.size} devices, ${u.carLine.value}, ${u.carLetters.value} letters")
        appendLine("TV: lists=${c.tvChannels.lists.value.size} channels=${c.tvChannels.channels.value.size} with a schedule now=${runCatching { c.tvGuide.nowNext(System.currentTimeMillis()).count { it.value.first != null } }.getOrDefault(-1)} thumbnails made=${c.tvThumbs.totals().first} (${c.tvThumbs.totals().second / 1024} KB) lyrics lookup=${u.lyricsLookup.value}")
        appendLine("Recorder: ${if (c.recorder.state.value != null) "recording" else "idle"}")
    }

    suspend fun buildReport(): java.io.File = com.israeliradio.app.Diag.buildReport(getApplication(), runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { details() } }.getOrElse { "(error: $it)" })
    suspend fun saveReportToDownloads(f: java.io.File) = com.israeliradio.app.Diag.saveToDownloads(getApplication(), f)

    /** Fires when the full player should open (a station was started from the app). */
    private val openPlayerAsks = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    /** (Kept until the screen is there: a shortcut can start a station before that.) */
    val openPlayerEvents = openPlayerAsks.receiveAsFlow()
    val openPlayer: StateFlow<Boolean> = c.user.openPlayer
    private val openTvAsks = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    /** The TV notification (sound only) was tapped. */
    val openTvEvents = openTvAsks.receiveAsFlow()
    fun openTv() { openTvAsks.trySend(Unit) }
    /** The app is a mini window (picture-in-picture) now. */
    val inPip = MutableStateFlow(false)
    /** A TV box: the remote's keys for the screen that is open. */
    val boxKeys = BoxKeys()
    /** Set by the activity: opens the mini window. */
    var pip: (() -> Unit)? = null
    val canPip: Boolean by lazy { getApplication<Application>().packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE) }
    fun askPip() { pip?.invoke() }
    val theme: StateFlow<String> = c.user.theme
    val localFiles get() = c.localFiles
    /** Work that must finish even if the screen that started it closes (saved in the app's scope). */
    fun inApp(block: suspend () -> Unit) { c.appScope.launch { runCatching { block() }.onFailure { com.israeliradio.app.Diag.log("app", "background task failed: $it") } } }
    fun setTheme(t: String) = viewModelScope.launch { c.user.setTheme(t) }
    val look: StateFlow<String> = c.user.look
    fun setLook(l: String) = viewModelScope.launch { c.user.setLook(l) }
    val livingBackground: StateFlow<Boolean> = c.user.livingBackground
    fun setLivingBackground(on: Boolean) = viewModelScope.launch { c.user.setLivingBackground(on) }
    val moodBackground: StateFlow<Boolean> = c.user.moodBackground
    fun setMoodBackground(on: Boolean) = viewModelScope.launch { c.user.setMoodBackground(on) }
    val musicInsights: StateFlow<Boolean> = c.user.musicInsights
    fun setMusicInsights(on: Boolean) = viewModelScope.launch { c.user.setMusicInsights(on) }
    /** The music analysis' live state (style, instruments, mood…). */
    val music = c.music.state
    /** What the song is like, for the moving pictures; worked out only while one is shown. */
    val songTraits: StateFlow<com.israeliradio.app.viz.SongTraits> by lazy { songTraits(c, this).stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(4_000), com.israeliradio.app.viz.SongTraits()) }
    private var watching = 0
    /** The player or the list of moving pictures is on the screen: the instruments are followed closely. (Both can be there at once.) */
    fun setPlayerVisible(on: Boolean) = runCatching { watching = (watching + if (on) 1 else -1).coerceAtLeast(0); c.music.setUiVisible(watching > 0) }
    fun retryMusic() = runCatching { c.music.resetSafety() }
    fun setAppLanguage(tag: String) = viewModelScope.launch { c.user.setAppLanguage(tag) }
    suspend fun albumTracks(song: com.israeliradio.app.songinfo.SongInfo) = runCatching { c.songs.albumTracks(song) }.getOrNull()
    suspend fun musicFacts(song: com.israeliradio.app.songinfo.SongInfo) = runCatching { c.songs.musicFacts(song) }.getOrNull()
    /** What a music style is (Wikipedia), in the page's language when possible. */
    suspend fun styleDefinition(name: String, parent: String?, he: Boolean) = c.definitions.style(name, parent, he)
    fun setOpenPlayer(on: Boolean) = viewModelScope.launch { c.user.setOpenPlayer(on) }

    /** @param from the list it is in: Previous and Next then go through that list */
    fun play(station: Station, from: List<Station>? = null) {
        if (c.user.openPlayer.value || c.isTvBox) openPlayerAsks.trySend(Unit)
        val near = from?.let { com.israeliradio.app.playback.queueWindow(it, station) }.orEmpty()
        near.forEach { c.registry.remember(it) }; c.registry.remember(station)
        withController { mc ->
            // Already playing this station: just show it, don't restart the stream.
            if (mc.currentMediaItem?.mediaId == station.id && mc.playWhenReady && near.size < 2) return@withController
            val list = MediaItem.RequestMetadata.Builder().setExtras(android.os.Bundle().apply { if (near.size > 1) putStringArray(com.israeliradio.app.playback.MediaIds.FROM, near.map { it.id }.toTypedArray()) }).build()
            mc.setMediaItem(MediaItem.Builder().setMediaId(station.id).setRequestMetadata(list).build())
            mc.prepare()
            mc.play()
        }
    }

    /** Plays a station known only by its id (from a launcher shortcut). */
    /** Opens the player's page, whatever the setting says. */
    fun showPlayer() { openPlayerAsks.trySend(Unit) }
    /** What the radio's player had loaded before a test of the device. */
    class Before(val ids: List<String>, val at: Int, /** in a file or a recording */ val position: Long, val shuffle: Boolean, val repeat: Int, val playing: Boolean)
    fun beforeCheck(): Before? = controller?.takeIf { it.isConnected }?.let { mc -> Before((0 until mc.mediaItemCount).map { mc.getMediaItemAt(it).mediaId }, mc.currentMediaItemIndex, mc.currentPosition, mc.shuffleModeEnabled, mc.repeatMode, mc.playWhenReady) }
    /** … and after it: the same things in the same order, playing or not. */
    fun afterCheck(b: Before) = withController { mc ->
        if (b.ids.isEmpty()) { mc.stop(); mc.clearMediaItems(); return@withController }
        val id = b.ids[b.at.coerceIn(0, b.ids.lastIndex)]
        // A station brings its neighbours by itself, as when you press it.
        if (!com.israeliradio.app.data.Positions.isOwn(id)) { mc.setMediaItem(MediaItem.Builder().setMediaId(id).build()); mc.prepare(); if (b.playing) mc.play() else mc.pause(); return@withController }
        val exact = MediaItem.RequestMetadata.Builder().setExtras(android.os.Bundle().apply { putBoolean(com.israeliradio.app.playback.MediaIds.EXACT, true) }).build()
        mc.setMediaItems(b.ids.map { MediaItem.Builder().setMediaId(it).setRequestMetadata(exact).build() }, b.at.coerceIn(0, b.ids.lastIndex), b.position.coerceAtLeast(0))
        mc.shuffleModeEnabled = b.shuffle; mc.repeatMode = b.repeat; mc.prepare(); if (b.playing) mc.play() else mc.pause()
    }
    fun playById(id: String) = viewModelScope.launch {
        val u = c.user.current()
        ((u.favorites + u.recents + u.myStreams).firstOrNull { it.id == id } ?: c.registry[id])?.let { play(it) }
    }

    fun toggleArtist(a: com.israeliradio.app.data.FollowedArtist) = viewModelScope.launch {
        val n = c.user.current().artists.size; c.user.toggleArtist(a)
        if (c.user.current().artists.size < n) note(R.string.artist_gone_fmt, a.name(isHebrew())) { c.user.toggleArtist(a) }
    }

    val listeningVersion: StateFlow<Int> get() = c.listening.version
    suspend fun listening(p: com.israeliradio.app.data.ListeningPeriod) = c.listening.summary(p)
    suspend fun lastHeard(a: List<com.israeliradio.app.data.FollowedArtist>) = c.listening.lastHeard(a)
    fun clearListening() = viewModelScope.launch { c.listening.clear() }

    fun togglePlay() = withController { mc ->
        if (c.tvHasThePlayer()) { c.stopTvForRadio(); (_ui.value.station?.id ?: c.user.state.value.lastStationId)?.let { mc.setMediaItem(MediaItem.Builder().setMediaId(it).build()); mc.prepare(); mc.play() }; return@withController }
        if (mc.playWhenReady) mc.pause()
        else {
            if (mc.mediaItemCount == 0) {
                val s = c.user.state.value
                val id = s.lastStationId ?: s.favorites.firstOrNull()?.id ?: return@withController
                mc.setMediaItem(MediaItem.Builder().setMediaId(id).build())
            }
            mc.prepare(); mc.play()
        }
    }

    fun next() = withController { if (!c.tvHasThePlayer()) it.seekToNextMediaItem() }
    fun previous() = withController { if (!c.tvHasThePlayer()) it.seekToPreviousMediaItem() }

    /** What was just done, in the app's language, with the way back. */
    private fun note(text: Int, vararg args: Any, undo: (suspend () -> Unit)?) = UndoNotes.say(com.israeliradio.app.playback.AppLanguage.wrap(getApplication()).getString(text, *args), undo?.let { u -> { viewModelScope.launch { u() } } })
    fun toggleFavorite(station: Station) = viewModelScope.launch {
        val at = c.user.current().favorites.indexOfFirst { it.id == station.id }; c.user.toggleFavorite(station)
        if (at >= 0) note(R.string.favorite_gone_fmt, station.displayName(isHebrew())) { c.user.putFavorite(station, at) }
    }
    fun moveFavorite(id: String, delta: Int) = viewModelScope.launch { c.user.moveFavorite(id, delta) }
    fun removeFavorite(id: String) = viewModelScope.launch { c.user.current().favorites.firstOrNull { it.id == id }?.let { toggleFavorite(it) } }
    fun resetFavorites() = viewModelScope.launch { c.user.resetFavorites() }
    fun setQuality(q: Quality) = viewModelScope.launch { c.user.setQuality(q) }
    fun setSongLanguage(l: SongLanguage) = viewModelScope.launch { c.user.setSongLanguage(l) }
    fun setLeveler(on: Boolean) = viewModelScope.launch { c.user.setLeveler(on) }
    fun setSongIdMode(m: com.israeliradio.app.songid.SongIdMode) = viewModelScope.launch { c.user.setSongIdMode(m) }
    val idleStopMinutes: StateFlow<Int> = c.user.idleStopMinutes
    fun setIdleStopMinutes(m: Int) = viewModelScope.launch { c.user.setIdleStopMinutes(m) }
    fun toggleSavedSong(song: SongInfo, stationName: String?) = viewModelScope.launch {
        val before = c.user.current().savedSongs; val at = before.indexOfFirst { it.song.key == song.key }
        c.user.toggleSavedSong(song, stationName)
        if (at >= 0) note(R.string.saved_song_gone) { c.user.putSavedSong(before[at], at) } else if (before.size >= 500) note(R.string.saved_songs_full, undo = null)
    }
    fun removeSavedSong(key: String) = viewModelScope.launch { c.user.current().savedSongs.firstOrNull { it.song.key == key }?.let { toggleSavedSong(it.song, it.stationName) } }

    /** Refreshes the "what's on now" line shown under each favorite. */
    suspend fun refreshFavoritesNow(favorites: List<Station>) = coroutineScope {
        val he = songHebrew()
        val now = java.time.Instant.now()
        val songs = java.util.concurrent.ConcurrentHashMap<String, com.israeliradio.app.songinfo.RawSong>()
        val lines = favorites.map { st ->
            async { st.id to runCatching { lineFor(st, now, he) { s -> songs[st.id] = s }?.substringBefore(" | ")?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull() }
        }.awaitAll()
        _favSongs.value = songs.toMap()
        _favNow.value = lines.mapNotNull { (id, line) -> line?.let { id to it } }.toMap()
    }

    /** Songs the app knows of by itself, from stations with their own song pages and from your favorites. */
    suspend fun ownSongs(q: String): List<com.israeliradio.app.data.SongHit> = kotlinx.coroutines.withTimeoutOrNull(9_000) { coroutineScope {
        val now = java.time.Instant.now(); val u = user.value
        val mine = (u.favorites + u.myStreams + c.catalog.stations.filter { it.kanSongChannel() != null || it.radiusFeed() != null }).distinctBy { it.id }.take(60)
        mine.map { st -> async { var song: com.israeliradio.app.songinfo.RawSong? = null; runCatching { lineFor(st, now, false) { song = it } }; song?.let { s ->
            val m = maxOf(com.israeliradio.app.data.WordMatch.score(q, "${s.artist} ${s.title}"), com.israeliradio.app.data.WordMatch.score(q, s.title), com.israeliradio.app.data.WordMatch.score(q, s.artist))
            if (m > 0) com.israeliradio.app.data.SongHit(st, s.artist, s.title, null, m, com.israeliradio.app.data.SongHit.Source.OWN) else null } } }.awaitAll().filterNotNull()
    } }.orEmpty()

    private suspend fun lineFor(st: Station, now: java.time.Instant, he: Boolean, onSong: (com.israeliradio.app.songinfo.RawSong) -> Unit): String? {
        c.nowPlaying.value?.takeIf { it.stationId == st.id }?.let { np ->
            np.song?.let { s -> onSong(com.israeliradio.app.songinfo.RawSong(listOfNotNull(s.artist, s.artistHe, s.artistEn).distinct().joinToString(", "), s.title)); val sh = songHebrew(s); return "${s.displayArtist(sh)} – ${s.displayTitle(sh)}" }
            np.program?.let { return it }
        }
        c.schedules.live(st)?.let { live ->
            live.currentSong(now)?.desc?.let { parseStreamTitle(it) }?.let { onSong(it); return "${it.artist} – ${it.title}" }
            live.current(now)?.title?.let { return it }
        }
        st.kanSongChannel()?.let { ch ->
            c.songs.kanTrack(ch)?.let { onSong(com.israeliradio.app.songinfo.RawSong(it.artists.joinToString(", "), it.title)); return "${it.artists.joinToString(", ")} – ${it.title}" }
        }
        st.radiusFeed()?.let { f -> c.songs.radiusTrack(f)?.takeIf { it.artist.isNotEmpty() }?.let { onSong(it); return "${it.artist} – ${it.title}" } }
        return c.schedules.currentProgram(st, now)?.title
    }

    override fun onCleared() {
        controller?.removeListener(listener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onCleared()
    }
}
