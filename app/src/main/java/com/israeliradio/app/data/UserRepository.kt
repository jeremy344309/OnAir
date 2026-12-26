package com.israeliradio.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.israeliradio.app.songinfo.SongInfo

private val Context.userStore by preferencesDataStore(name = "user")

enum class Quality { AUTO, HIGH, DATA_SAVER }

/** Language for song details: by each song's own language (default), the app's language, or always Hebrew / English. */
enum class SongLanguage { BY_SONG, AUTO, HEBREW, ENGLISH }

@Serializable
data class SavedSong(val song: SongInfo, val stationName: String? = null, val savedAt: Long = System.currentTimeMillis())

@Serializable
data class UserState(
    val favorites: List<Station> = emptyList(),
    val recents: List<Station> = emptyList(),
    val lastStationId: String? = null,
    val savedSongs: List<SavedSong> = emptyList(),
    /** Stations added by link or imported from a playlist file. */
    val myStreams: List<Station> = emptyList(),
    /** Artists you follow: Home says when a favorite station plays one. */
    val artists: List<FollowedArtist> = emptyList(),
)

@Serializable
data class FollowedArtist(val name: String, val nameHe: String? = null, val nameEn: String? = null) {
    fun name(hebrew: Boolean) = (if (hebrew) nameHe else nameEn) ?: name
    private val names get() = listOfNotNull(name, nameHe, nameEn).distinct()
    fun isSame(other: String) = names.any { com.israeliradio.app.songinfo.normalizeName(it) == com.israeliradio.app.songinfo.normalizeName(other) }
    /** Is this artist on a song credited to [credit] ("A feat. B"), in either alphabet? */
    fun plays(credit: String) = names.any { com.israeliradio.app.songinfo.artistsMatch(it, credit) || com.israeliradio.app.songinfo.crossScriptArtistMatch(it, credit) }
}

/** Sections of the Home tab that can be hidden in Settings (Favorites always shows). */
enum class HomeSection { ARTISTS_ON, JUMP_BACK, ON_TV, FAVORITES, NOW_ON_FAVORITES, RECENT, MY_STREAMS, TIME_OF_DAY, TRENDING, FOR_YOU, COLLECTIONS }

/** Home rows in their default order ("What's on now" is a switch for the favorites, not a row). */
val DEFAULT_HOME_ORDER = listOf(
    HomeSection.ARTISTS_ON, HomeSection.JUMP_BACK, HomeSection.FAVORITES, HomeSection.ON_TV, HomeSection.RECENT, HomeSection.TIME_OF_DAY,
    HomeSection.MY_STREAMS, HomeSection.TRENDING, HomeSection.FOR_YOU, HomeSection.COLLECTIONS,
)
/** The rows a new installation doesn't show until they are switched on. */
val DEFAULT_HOME_HIDDEN = setOf(HomeSection.TRENDING, HomeSection.FOR_YOU, HomeSection.COLLECTIONS)
/** The order up to 2.2, when every row was shown: kept for everyone who had it. */
internal val HOME_ORDER_UNTIL_2_2 = listOf(
    HomeSection.ARTISTS_ON, HomeSection.JUMP_BACK, HomeSection.ON_TV, HomeSection.FAVORITES, HomeSection.RECENT, HomeSection.MY_STREAMS,
    HomeSection.TIME_OF_DAY, HomeSection.TRENDING, HomeSection.FOR_YOU, HomeSection.COLLECTIONS,
)

/** The saved order, with any rows added in newer versions put back in their default place. */
fun homeOrderFrom(saved: String?, base: List<HomeSection> = DEFAULT_HOME_ORDER): List<HomeSection> {
    val list = saved?.split(',')?.mapNotNull { n -> runCatching { HomeSection.valueOf(n.trim()) }.getOrNull() }
        ?.filter { it in DEFAULT_HOME_ORDER }?.distinct().orEmpty().toMutableList()
    for ((i, s) in base.withIndex()) if (s !in list) list.add(i.coerceAtMost(list.size), s)
    return list
}

/** Equalizer settings: a preset name and one gain (dB) per band. */
@Serializable
data class EqSettings(val enabled: Boolean = false, val preset: String = "flat", val gains: List<Float> = List(10) { 0f })

/** Favorites, recently played and settings, stored on the phone. */
class UserRepository(
    private val context: Context,
    private val catalog: StationCatalog,
    private val registry: StationRegistry,
    scope: CoroutineScope,
) {
    private val scope0 = scope
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val stateKey = stringPreferencesKey("state_json")
    private val qualityKey = stringPreferencesKey("quality")
    private val songLangKey = stringPreferencesKey("song_lang")
    private val levelerKey = booleanPreferencesKey("leveler")
    private val songIdKey = stringPreferencesKey("song_id")
    private val visualizerKey = stringPreferencesKey("visualizer")
    private val playerLayoutKey = stringPreferencesKey("player_layout")
    private val peoplePhotosKey = booleanPreferencesKey("people_photos")
    private val musicInsightsKey = booleanPreferencesKey("music_insights")
    private val themeKey = androidx.datastore.preferences.core.stringPreferencesKey("theme")
    private val lookKey = androidx.datastore.preferences.core.stringPreferencesKey("look")
    private val lookResetKey = androidx.datastore.preferences.core.booleanPreferencesKey("look_reset_night")
    private val livingBgKey = booleanPreferencesKey("living_bg")
    private val moodBgKey = booleanPreferencesKey("mood_bg")
    private val appLangKey = androidx.datastore.preferences.core.stringPreferencesKey("app_lang")
    private val peopleYearsKey = booleanPreferencesKey("people_years")
    private val openPlayerKey = booleanPreferencesKey("open_player")
    private val homeHiddenKey = stringSetPreferencesKey("home_hidden")
    private val homeOrderKey = stringPreferencesKey("home_order")
    private val carInfoKey = booleanPreferencesKey("car_info_tab")
    private val carQualityKey = booleanPreferencesKey("car_quality")
    private val carPhotosKey = booleanPreferencesKey("car_photos")
    private val eqOnKey = booleanPreferencesKey("eq_on")
    private val eqPresetKey = stringPreferencesKey("eq_preset")
    private val eqGainsKey = stringPreferencesKey("eq_gains")
    private val eqOutputsKey = stringPreferencesKey("eq_outputs")

    /** The settings file; a read error gives empty settings for this run instead of crashing. */
    private val prefs: Flow<androidx.datastore.preferences.core.Preferences> get() = context.userStore.data
        .catch { e ->
            if (e is java.io.IOException) {
                com.israeliradio.app.Diag.log("error", "settings unreadable: $e")
                emit(androidx.datastore.preferences.core.emptyPreferences())
            } else throw e
        }

    private fun decode(raw: String?): UserState {
        if (raw == null) return defaultState()
        return runCatching { json.decodeFromString(UserState.serializer(), raw) }
            .getOrElse { defaultState() }
            .let { refreshBuiltIns(it) }
    }

    private fun defaultState() = UserState(favorites = catalog.defaultFavorites())

    /** Keeps stored copies of built-in stations in sync with the latest catalog (new URLs etc.). */
    private fun refreshBuiltIns(s: UserState): UserState {
        fun fix(list: List<Station>) = list.map { st -> if (st.builtIn) catalog.byId(st.id) ?: st else st }
        return s.copy(favorites = fix(s.favorites), recents = fix(s.recents))
    }

    val stateFlow: Flow<UserState> = prefs
        .map { decode(it[stateKey]) }
        .distinctUntilChanged()

    val state: StateFlow<UserState> = stateFlow.stateIn(scope, SharingStarted.Eagerly, defaultState())

    val qualityFlow: Flow<Quality> = prefs
        .map { p -> p[qualityKey]?.let { runCatching { Quality.valueOf(it) }.getOrNull() } ?: Quality.AUTO }
        .distinctUntilChanged()

    val quality: StateFlow<Quality> = qualityFlow.stateIn(scope, SharingStarted.Eagerly, Quality.AUTO)

    val songLanguage: StateFlow<SongLanguage> = prefs
        .map { p -> p[songLangKey]?.let { runCatching { SongLanguage.valueOf(it) }.getOrNull() } ?: SongLanguage.BY_SONG }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, SongLanguage.BY_SONG)

    val leveler: StateFlow<Boolean> = prefs
        .map { p -> p[levelerKey] ?: true }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, true)

    suspend fun setSongLanguage(l: SongLanguage) { save { it[songLangKey] = l.name } }
    suspend fun setLeveler(on: Boolean) { save { it[levelerKey] = on } }

    /** Identify songs with Shazam: Off / when the station doesn't say (default) / always double-check. */
    val songIdMode: StateFlow<com.israeliradio.app.songid.SongIdMode> = prefs
        .map { p -> p[songIdKey]?.let { runCatching { com.israeliradio.app.songid.SongIdMode.valueOf(it) }.getOrNull() } ?: com.israeliradio.app.songid.SongIdMode.AUTO }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, com.israeliradio.app.songid.SongIdMode.AUTO)
    suspend fun setSongIdMode(m: com.israeliradio.app.songid.SongIdMode) { save { it[songIdKey] = m.name } }

    private val idleStopKey = stringPreferencesKey("idle_stop")
    /** Minutes of pause after which the player closes (0 = never). Default 30. */
    val idleStopMinutes: StateFlow<Int> = prefs
        .map { p -> p[idleStopKey]?.toIntOrNull()?.takeIf { it in IDLE_CHOICES } ?: 30 }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, 30)
    suspend fun setIdleStopMinutes(m: Int) { save { it[idleStopKey] = m.toString() } }

    /** Live visualizer style in the full player (default: spectrum bars). */
    val visualizer: StateFlow<com.israeliradio.app.ui.VisualizerStyle> = prefs
        .map { p -> p[visualizerKey]?.let { runCatching { com.israeliradio.app.ui.VisualizerStyle.valueOf(it) }.getOrNull() } ?: com.israeliradio.app.ui.VisualizerStyle.BARS }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, com.israeliradio.app.ui.VisualizerStyle.BARS)
    suspend fun setVisualizer(s: com.israeliradio.app.ui.VisualizerStyle) { save { it[visualizerKey] = s.name } }

    /** How the player shows people's pictures. */
    val playerLayout: StateFlow<com.israeliradio.app.ui.PlayerLayout> = prefs
        .map { p -> p[playerLayoutKey]?.let { runCatching { com.israeliradio.app.ui.PlayerLayout.valueOf(it) }.getOrNull() } ?: com.israeliradio.app.ui.PlayerLayout.ROW }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, com.israeliradio.app.ui.PlayerLayout.ROW)
    suspend fun setPlayerLayout(l: com.israeliradio.app.ui.PlayerLayout) { save { it[playerLayoutKey] = l.name } }

    /** Photos of the artist and songwriters in the full player. */
    val peoplePhotos: StateFlow<Boolean> = prefs.map { it[peoplePhotosKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    /** Birth/death years and ages (bands: years active). */
    val peopleYears: StateFlow<Boolean> = prefs.map { it[peopleYearsKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    suspend fun setPeoplePhotos(on: Boolean) { save { it[peoplePhotosKey] = on } }
    suspend fun setPeopleYears(on: Boolean) { save { it[peopleYearsKey] = on } }

    /** On-device music analysis: style, instruments, mood, key and tempo (Settings → Now playing). */
    val musicInsights: StateFlow<Boolean> = prefs.map { it[musicInsightsKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    /** The saved value only (no default before the settings are read). */
    val musicInsightsSaved: kotlinx.coroutines.flow.Flow<Boolean> = prefs.map { it[musicInsightsKey] ?: true }.distinctUntilChanged()
    suspend fun setMusicInsights(on: Boolean) { save { it[musicInsightsKey] = on } }

    /** Light / dark / follow the phone. */
    val theme: StateFlow<String> = prefs.map { it[themeKey] ?: "SYSTEM" }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, "SYSTEM")
    suspend fun setTheme(t: String) { save { it[themeKey] = t } }

    /** The app's look (Settings → Appearance → Theme); Night colour unless you chose another. */
    // Until the one-time switch to Night colour has run, Night is shown (no flash of the old theme).
    val look: StateFlow<String> = prefs.map { if (it[lookResetKey] != true) "NIGHT" else it[lookKey] ?: "NIGHT" }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, "NIGHT")
    suspend fun setLook(l: String) { save { it[lookKey] = l } }

    /**
     * Once (in version 2.0.8): everyone moves to Night colour, the new default. After that a theme
     * you choose stays, through every later update. Restoring a backup keeps this phone's flag, so it never repeats.
     */
    suspend fun applyOneTimeLookReset() {
        save { p -> if (p[lookResetKey] != true) { p[lookKey] = "NIGHT"; p[lookResetKey] = true } }
    }

    /** The player's moving background from the cover's colours. */
    val livingBackground: StateFlow<Boolean> = prefs.map { it[livingBgKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    suspend fun setLivingBackground(on: Boolean) { save { it[livingBgKey] = on } }

    /** The background follows the music's mood and beat (needs Music insights). */
    val moodBackground: StateFlow<Boolean> = prefs.map { it[moodBgKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    suspend fun setMoodBackground(on: Boolean) { save { it[moodBgKey] = on } }

    /**
     * The in-app language ("" = the phone's), also kept here because on Android 8–12 the player,
     * the car and the widget can't see the language chosen inside the app.
     */
    /** The app language stored in the settings (also restored from a backup), "" = the phone's. */
    val appLanguage: kotlinx.coroutines.flow.Flow<String> = prefs.map { it[appLangKey].orEmpty() }.distinctUntilChanged()
    suspend fun appLanguageSaved(): String = prefs.first()[appLangKey].orEmpty()
    suspend fun setAppLanguage(tag: String) {
        save { it[appLangKey] = tag }
        com.israeliradio.app.playback.AppLanguage.save(context, tag)
    }

    /** Open the full player when a station is started from the app. */
    val openPlayer: StateFlow<Boolean> = prefs.map { it[openPlayerKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    suspend fun setOpenPlayer(on: Boolean) { save { it[openPlayerKey] = on } }

    // Until 2.2 nothing was written down for someone who never changed Home. The shorter Home is for new
    // installations: everyone else's rows are written down once, as they were, before it counts.
    private val homeKeptKey = booleanPreferencesKey("home_kept")
    private val updated = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).let { it.firstInstallTime != it.lastUpdateTime } }.getOrDefault(false)

    /** Home sections the user turned off. */
    val homeHidden: StateFlow<Set<HomeSection>> = prefs
        .map { p -> hiddenHere(p).mapNotNull { runCatching { HomeSection.valueOf(it) }.getOrNull() }.toSet() }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, emptySet())
    suspend fun setHomeSection(s: HomeSection, visible: Boolean) {
        save { p ->
            val cur = hiddenHere(p)
            p[homeHiddenKey] = if (visible) cur - s.name else cur + s.name
        }
    }

    val homeOrder: StateFlow<List<HomeSection>> = prefs.map { homeOrderFrom(orderHere(it)) }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, DEFAULT_HOME_ORDER)
    /** Moves a Home row up (-1) or down (+1). */
    suspend fun moveHomeSection(s: HomeSection, delta: Int) {
        save { p ->
            val list = homeOrderFrom(orderHere(p)).toMutableList()
            val i = list.indexOf(s); val j = (i + delta).coerceIn(0, list.lastIndex)
            if (i >= 0 && i != j) { list.removeAt(i); list.add(j, s) }
            p[homeOrderKey] = list.joinToString(",") { it.name }
        }
    }
    /** Every row is shown (known only once the settings have been read). */
    val homeWhole: StateFlow<Boolean> = prefs.map { hiddenHere(it).isEmpty() }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, false)
    /** The shorter Home, in the order you gave it. */
    suspend fun shortenHome() { save { p -> p[homeHiddenKey] = hiddenHere(p) + DEFAULT_HOME_HIDDEN.map { it.name } } }
    /** Back to the first Home: favorites, TV, recently played and something for the time of day. */
    suspend fun resetHome() { save { it.remove(homeOrderKey); it.remove(homeHiddenKey); it[homeKeptKey] = true } }

    private fun asBefore(p: androidx.datastore.preferences.core.Preferences) = p[homeKeptKey] != true && (updated || p[stateKey] != null)
    private fun orderHere(p: androidx.datastore.preferences.core.Preferences): String? = if (asBefore(p)) homeOrderFrom(p[homeOrderKey], HOME_ORDER_UNTIL_2_2).joinToString(",") { it.name } else p[homeOrderKey]
    private fun hiddenHere(p: androidx.datastore.preferences.core.Preferences): Set<String> = p[homeHiddenKey] ?: if (asBefore(p)) emptySet() else DEFAULT_HOME_HIDDEN.map { it.name }.toSet()
    private fun writeHomeDown(p: androidx.datastore.preferences.core.MutablePreferences) {
        if (p[homeKeptKey] == true) return
        if (asBefore(p)) {
            val order = orderHere(p); val hidden = hiddenHere(p); order?.let { p[homeOrderKey] = it }; p[homeHiddenKey] = hidden
            keepRing(p)
        }
        p[homeKeptKey] = true
    }
    /** The ring and the wheel are drawn around a large cover: whoever had chosen one before 2.3 keeps it. */
    private fun keepRing(p: androidx.datastore.preferences.core.MutablePreferences) {
        if (p[playerLayoutKey] == null && p[visualizerKey] in listOf("RING", "MUSIC_WHEEL")) p[playerLayoutKey] = com.israeliradio.app.ui.PlayerLayout.LARGE.name
    }
    init { scope.launch { if (prefs.first()[homeKeptKey] != true) save(::writeHomeDown) } }

    /** Android Auto: "Song info" tab, quality in the subtitle, people photos inside the album art. */
    val carInfoTab: StateFlow<Boolean> = prefs.map { it[carInfoKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    val carQuality: StateFlow<Boolean> = prefs.map { it[carQualityKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    val carPhotos: StateFlow<Boolean> = prefs.map { it[carPhotosKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    suspend fun setCarInfoTab(on: Boolean) { save { it[carInfoKey] = on } }
    suspend fun setCarQuality(on: Boolean) { save { it[carQualityKey] = on } }
    suspend fun setCarPhotos(on: Boolean) { save { it[carPhotosKey] = on } }

    // ---- new in 2.1

    private fun switch(key: String, default: Boolean) = booleanPreferencesKey(key).let { k ->
        prefs.map { it[k] ?: default }.distinctUntilChanged().stateIn(scope0, SharingStarted.Eagerly, default)
    }
    suspend fun setSwitch(key: String, on: Boolean) { save { it[booleanPreferencesKey(key)] = on } }

    /** The TV tab. (Guides are inside Radio and TV: their old switch isn't read any more.) */
    val tvTab: StateFlow<Boolean> = switch("tab_tv", true)
    /** Look for every song's lyrics while the player is open, so the Lyrics tab can say what there is. */
    val lyricsLookup: StateFlow<Boolean> = switch("lyrics_lookup", true)
    /** Android Auto: year and songwriters written on the picture. */
    val carWriters: StateFlow<Boolean> = switch("car_writers", true)

    private val carDevicesKey = stringSetPreferencesKey("latin_devices")
    /** Bluetooth car radios that can't show Hebrew (their names stay on the phone). */
    val latinDevices: StateFlow<Set<String>> = prefs.map { it[carDevicesKey].orEmpty() }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, emptySet())
    suspend fun setLatinDevice(name: String, on: Boolean) { save { p -> p[carDevicesKey] = if (on) p[carDevicesKey].orEmpty() + name else p[carDevicesKey].orEmpty() - name } }

    private val carLineKey = stringPreferencesKey("car_line")
    val carLine: StateFlow<com.israeliradio.app.playback.CarLineMode> = prefs
        .map { p -> p[carLineKey]?.let { runCatching { com.israeliradio.app.playback.CarLineMode.valueOf(it) }.getOrNull() } ?: com.israeliradio.app.playback.CarLineMode.ROTATE }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, com.israeliradio.app.playback.CarLineMode.ROTATE)
    suspend fun setCarLine(m: com.israeliradio.app.playback.CarLineMode) { save { it[carLineKey] = m.name } }

    private val carWidthKey = stringPreferencesKey("car_letters")
    /** How many letters fit on that radio's line. */
    val carLetters: StateFlow<Int> = prefs.map { it[carWidthKey]?.toIntOrNull()?.coerceIn(8, 40) ?: 16 }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, 16)
    suspend fun setCarLetters(n: Int) { save { it[carWidthKey] = n.coerceIn(8, 40).toString() } }

    val eq: StateFlow<EqSettings> = prefs.map { p ->
        val gains = p[eqGainsKey]?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 10 } ?: List(10) { 0f }
        EqSettings(p[eqOnKey] ?: false, p[eqPresetKey] ?: "flat", gains)
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, EqSettings())

    /** Each output's own equalizer (see [com.israeliradio.app.playback.AudioOutput.key]); an output not in here uses [eq]. */
    val eqOutputs: StateFlow<Map<String, EqSettings>> = prefs.map { readEqOutputs(it[eqOutputsKey]) }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** Saves the equalizer of one output (the others keep theirs, or the one from before 2.0.9). */
    suspend fun setEq(output: String, s: EqSettings) {
        save {
            val all = readEqOutputs(it[eqOutputsKey]) + (output to s.copy(gains = s.gains.map { g -> Math.round(g * 10) / 10f }))
            it[eqOutputsKey] = json.encodeToString(EQ_MAP, all.entries.toList().takeLast(20).associate { e -> e.key to e.value })
        }
    }
    suspend fun forgetEq(output: String) { save { it[eqOutputsKey] = json.encodeToString(EQ_MAP, readEqOutputs(it[eqOutputsKey]) - output) } }

    /** Adds stations to "My streams" (skipping links already there). Returns how many were new. */
    suspend fun addMyStreams(list: List<Station>): Int {
        var added = 0
        update { s ->
            val key = { u: String -> PlaylistImport.canonical(u.trim()) }
            val urls = s.myStreams.flatMap { it.streams }.map(key).toSet()
            val fresh = list.filter { st -> st.streams.none { key(it) in urls } }.distinctBy { key(it.streams.first()) }
            added = fresh.size
            s.copy(myStreams = s.myStreams + fresh)
        }
        registry.rememberAll(list)
        return added
    }

    suspend fun removeMyStream(id: String) = update { s -> s.copy(myStreams = s.myStreams.filterNot { it.id == id }) }

    fun isSaved(song: SongInfo): Boolean = state.value.savedSongs.any { it.song.key == song.key }

    suspend fun toggleSavedSong(song: SongInfo, stationName: String?) = update { s ->
        if (s.savedSongs.any { it.song.key == song.key }) s.copy(savedSongs = s.savedSongs.filterNot { it.song.key == song.key })
        else s.copy(savedSongs = listOf(SavedSong(song.keepable(), stationName)) + s.savedSongs.take(499))
    }

    /** A cover taken from one of your files lives only on this phone: saved songs (and backups) leave it out. */
    private fun SongInfo.keepable(): SongInfo = if (artworkUrl?.startsWith("file:") == true) copy(artworkUrl = null) else this

    /** Keeps a saved song's details up to date when a fuller lookup arrives. */
    suspend fun refreshSavedSong(song: SongInfo) {
        if (!isSaved(song)) return
        update { s -> s.copy(savedSongs = s.savedSongs.map { if (it.song.key == song.key) it.copy(song = song.keepable()) else it }) }
    }

    suspend fun toggleArtist(a: FollowedArtist) = update { s ->
        val known = s.artists.firstOrNull { f -> listOfNotNull(a.name, a.nameHe, a.nameEn).any(f::isSame) }
        if (known != null) s.copy(artists = s.artists - known) else s.copy(artists = (s.artists + a).takeLast(300))
    }

    suspend fun removeSavedSong(key: String) = update { s -> s.copy(savedSongs = s.savedSongs.filterNot { it.song.key == key }) }

    suspend fun current(): UserState = stateFlow.first().also { s ->
        registry.rememberAll(s.favorites); registry.rememberAll(s.recents); registry.rememberAll(s.myStreams)
    }

    suspend fun currentQuality(): Quality = qualityFlow.first()

    /** The one way a setting is saved. When it can't be (the storage is full), that is said instead of crashing. */
    private suspend fun save(block: suspend (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        if (Quiet.on) return
        try { context.userStore.edit(block) } catch (e: java.io.IOException) { SaveTrouble.say(context, "settings", e) }
    }

    private suspend fun update(block: (UserState) -> UserState) {
        save { p ->
            val raw = p[stateKey]
            // Saved data that can't be read is left alone rather than replaced with defaults.
            if (raw != null && runCatching { json.decodeFromString(UserState.serializer(), raw) }.isFailure) {
                com.israeliradio.app.Diag.log("error", "favorites data unreadable; not overwriting it")
                return@save
            }
            val next = block(decode(raw))
            p[stateKey] = json.encodeToString(UserState.serializer(), next)
        }
    }

    suspend fun setQuality(q: Quality) {
        save { it[qualityKey] = q.name }
    }

    suspend fun toggleFavorite(station: Station) = update { s ->
        if (s.favorites.any { it.id == station.id }) s.copy(favorites = s.favorites.filterNot { it.id == station.id })
        else s.copy(favorites = s.favorites + station)
    }

    /** Updates a saved station (new links) wherever it is kept: favorites, recents, own streams. */
    suspend fun replaceStation(st: Station) = update { s ->
        fun List<Station>.swap() = map { if (it.id == st.id) st else it }
        s.copy(favorites = s.favorites.swap(), recents = s.recents.swap(), myStreams = s.myStreams.swap())
    }

    suspend fun removeFavorite(id: String) = update { s -> s.copy(favorites = s.favorites.filterNot { it.id == id }) }

    /** A favorite that was taken away, back in its place. */
    suspend fun putFavorite(st: Station, at: Int) = update { s -> if (s.favorites.any { it.id == st.id }) s else s.copy(favorites = s.favorites.toMutableList().apply { add(at.coerceIn(0, size), st) }) }
    suspend fun putSavedSong(x: SavedSong, at: Int) = update { s -> if (s.savedSongs.any { it.song.key == x.song.key }) s else s.copy(savedSongs = s.savedSongs.toMutableList().apply { add(at.coerceIn(0, size), x) }) }
    /** Home as it was. */
    suspend fun putHome(order: List<HomeSection>, hidden: Set<HomeSection>) = save { p -> p[homeOrderKey] = order.joinToString(",") { it.name }; p[homeHiddenKey] = hidden.map { it.name }.toSet(); p[homeKeptKey] = true }

    /** Moves a favorite by [delta] positions (negative = earlier). */
    suspend fun moveFavorite(id: String, delta: Int) = update { s ->
        val list = s.favorites.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return@update s
        val j = (i + delta).coerceIn(0, list.lastIndex)
        if (i == j) return@update s
        val item = list.removeAt(i)
        list.add(j, item)
        s.copy(favorites = list)
    }

    suspend fun resetFavorites() = update { s -> s.copy(favorites = catalog.defaultFavorites()) }

    suspend fun addRecent(station: Station) = update { s ->
        val list = listOf(station) + s.recents.filterNot { it.id == station.id }
        s.copy(recents = list.take(25), lastStationId = station.id)
    }

    fun isFavorite(id: String): Boolean = state.value.favorites.any { it.id == id }

    // ------------------------------------------------------------------ backup

    /** Everything saved in the app's settings store, as JSON (name, type, value) for a backup file. */
    suspend fun exportSettings(): kotlinx.serialization.json.JsonArray {
        val prefs = context.userStore.data.first()
        return kotlinx.serialization.json.buildJsonArray {
            prefs.asMap().forEach { (k, v) ->
                val type = when (v) {
                    is String -> "s"; is Int -> "i"; is Long -> "l"; is Boolean -> "b"; is Float -> "f"; is Double -> "d"
                    is Set<*> -> "ss"; else -> return@forEach
                }
                add(kotlinx.serialization.json.buildJsonObject {
                    put("k", kotlinx.serialization.json.JsonPrimitive(k.name))
                    put("t", kotlinx.serialization.json.JsonPrimitive(type))
                    put("v", if (v is Set<*>) kotlinx.serialization.json.JsonArray(v.map { kotlinx.serialization.json.JsonPrimitive(it.toString()) })
                        else when (v) {
                            is String -> kotlinx.serialization.json.JsonPrimitive(v)
                            is Boolean -> kotlinx.serialization.json.JsonPrimitive(v)
                            else -> kotlinx.serialization.json.JsonPrimitive(v as Number)
                        })
                })
            }
        }
    }

    /** Replaces all saved settings with those from a backup (checked by [checkSettings]). */
    suspend fun importSettings(items: kotlinx.serialization.json.JsonArray, lenient: Boolean = false) {
        // Check everything first, so a damaged backup changes nothing. ([lenient]: putting the
        // app's own earlier data back, where anything unreadable is skipped rather than refused.)
        val plan = checkSettings(items, lenient)
        context.userStore.edit { p ->
            // The one-time theme switch has happened on this phone: a restored backup (even an older one) never repeats it.
            val resetDone = p[lookResetKey] == true
            p.clear()
            if (resetDone) p[lookResetKey] = true
            // A backup from before 2.3 that says nothing about Home means the rows of then.
            if (plan.none { it.key == homeKeptKey.name }) { p[homeOrderKey] = HOME_ORDER_UNTIL_2_2.joinToString(",") { it.name }; p[homeHiddenKey] = emptySet() }
            p[homeKeptKey] = true
            for (e in plan) when (e.type) {
                "s" -> p[stringPreferencesKey(e.key)] = e.value as String
                "i" -> p[androidx.datastore.preferences.core.intPreferencesKey(e.key)] = e.value as Int
                "l" -> p[androidx.datastore.preferences.core.longPreferencesKey(e.key)] = e.value as Long
                "b" -> p[booleanPreferencesKey(e.key)] = e.value as Boolean
                "f" -> p[androidx.datastore.preferences.core.floatPreferencesKey(e.key)] = e.value as Float
                "d" -> p[androidx.datastore.preferences.core.doublePreferencesKey(e.key)] = e.value as Double
                "ss" -> { @Suppress("UNCHECKED_CAST") val v = e.value as Set<String>; p[stringSetPreferencesKey(e.key)] = v }
            }
            if (plan.none { it.key == homeKeptKey.name }) { p[homeOrderKey] = homeOrderFrom(p[homeOrderKey], HOME_ORDER_UNTIL_2_2).joinToString(",") { it.name }; keepRing(p) }
        }
    }

    /** One checked setting from a backup, with its value already in the right type. */
    class SettingEntry(val key: String, val type: String, val value: Any)

    companion object {
        val IDLE_CHOICES = listOf(0, 15, 30, 60)

        /** The app's own settings and their types: a backup must agree, or nothing is restored. */
        private val KNOWN = mapOf(
            "state_json" to "s", "quality" to "s", "song_lang" to "s", "song_id" to "s", "visualizer" to "s", "player_layout" to "s", "home_kept" to "b",
            "home_order" to "s", "eq_preset" to "s", "eq_gains" to "s", "home_hidden" to "ss",
            "leveler" to "b", "people_photos" to "b", "people_years" to "b", "open_player" to "b",
            "tab_podcasts" to "b", "tab_schedule" to "b", "car_info_tab" to "b", "car_quality" to "b",
            "car_photos" to "b", "eq_on" to "b", "eq_outputs" to "s", "idle_stop" to "s",
            "music_insights" to "b", "theme" to "s", "app_lang" to "s",
            "look" to "s", "living_bg" to "b", "mood_bg" to "b",
            "tab_guide" to "b", "tab_tv" to "b", "lyrics_lookup" to "b", "car_writers" to "b",
            "latin_devices" to "ss", "car_line" to "s", "car_letters" to "s",
        )
        private val ENUMS: Map<String, Set<String>> = mapOf(
            "quality" to Quality.entries.map { it.name }.toSet(),
            "song_lang" to SongLanguage.entries.map { it.name }.toSet(),
            "song_id" to com.israeliradio.app.songid.SongIdMode.entries.map { it.name }.toSet(),
            "theme" to setOf("SYSTEM", "LIGHT", "DARK"),
            "look" to setOf("WALLPAPER", "NIGHT", "DAY", "STUDIO", "RETRO", "NEON", "SEA", "BLOCKS"),
            "app_lang" to setOf("", "en", "iw"),
        )
        private val strictJson = Json { ignoreUnknownKeys = true }
        private val EQ_MAP = kotlinx.serialization.builtins.MapSerializer(kotlinx.serialization.serializer<String>(), EqSettings.serializer())
        private fun readEqOutputs(raw: String?): Map<String, EqSettings> =
            raw?.let { runCatching { strictJson.decodeFromString(EQ_MAP, it) }.getOrNull() }.orEmpty().filterValues { it.gains.size == 10 }

        /**
         * Checks every setting of a backup: known keys must have the app's type, values must read
         * as that type (and as a valid choice for list settings), the favorites/stations data must
         * read completely. Throws [java.io.IOException] describing the first problem.
         */
        fun checkSettings(items: kotlinx.serialization.json.JsonArray, lenient: Boolean = false): List<SettingEntry> {
            fun bad(why: String): Nothing = throw java.io.IOException("damaged backup ($why)")
            val seen = HashSet<String>()
            return items.mapNotNull { e ->
                val o = e as? kotlinx.serialization.json.JsonObject ?: bad("item")
                val k = (o["k"] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content ?: bad("name")
                // A setting this version doesn't know (from a newer or older version): checked
                // the same way, but a problem with it only drops it.
                if (lenient || k !in KNOWN) return@mapNotNull runCatching { checkOne(o, k, seen) }.getOrNull()
                checkOne(o, k, seen)
            }
        }

        private fun checkOne(o: kotlinx.serialization.json.JsonObject, k: String, seen: HashSet<String>): SettingEntry {
            fun bad(why: String): Nothing = throw java.io.IOException("damaged backup ($why)")
            run {
                val t = (o["t"] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content ?: bad("type of $k")
                val v = o["v"] ?: bad("value of $k")
                if (!seen.add(k)) bad("$k twice")
                KNOWN[k]?.let { if (it != t) bad("$k has the wrong type") }
                val prim = v as? kotlinx.serialization.json.JsonPrimitive
                val value: Any = when (t) {
                    "s" -> prim?.takeIf { it.isString }?.content ?: bad(k)
                    "i" -> prim?.content?.toIntOrNull() ?: bad(k)
                    "l" -> prim?.content?.toLongOrNull() ?: bad(k)
                    "b" -> prim?.content?.toBooleanStrictOrNull() ?: bad(k)
                    "f" -> prim?.content?.toFloatOrNull() ?: bad(k)
                    "d" -> prim?.content?.toDoubleOrNull() ?: bad(k)
                    "ss" -> (v as? kotlinx.serialization.json.JsonArray)?.map { (it as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: bad(k) }?.toSet() ?: bad(k)
                    else -> bad("unknown type of $k")
                }
                ENUMS[k]?.let { allowed -> if (value !in allowed) bad("$k = $value") }
                if (k == "state_json") {
                    val st = runCatching { strictJson.decodeFromString(UserState.serializer(), value as String) }.getOrNull() ?: bad("favorites and stations")
                    (st.favorites + st.recents + st.myStreams).forEach { s ->
                        if (s.id.isBlank() || s.name.isBlank()) bad("a station without a name")
                        if (s.streams.any { u -> !(u.startsWith("http://", true) || u.startsWith("https://", true) || u.startsWith(TuneInClient.SCHEME)) }) bad("a station link")
                    }
                }
                if (k == "eq_gains" && (value as String).split(',').any { it.isNotBlank() && it.trim().toFloatOrNull() == null }) bad("equalizer")
                if (k == "eq_outputs" && runCatching { strictJson.decodeFromString(EQ_MAP, value as String) }.isFailure) bad("equalizer")
                return SettingEntry(k, t, value)
            }
        }

        /** The favorites/stations data in a backup (already checked), for the summary shown before restoring. */
        fun backupState(items: List<SettingEntry>): UserState? =
            (items.firstOrNull { it.key == "state_json" }?.value as? String)?.let { runCatching { strictJson.decodeFromString(UserState.serializer(), it) }.getOrNull() }
    }
}
