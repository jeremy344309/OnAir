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
)

/** Sections of the Home tab that can be hidden in Settings (Favorites always shows). */
enum class HomeSection { JUMP_BACK, FAVORITES, PODCASTS, NOW_ON_FAVORITES, RECENT, MY_STREAMS, TIME_OF_DAY, TRENDING, FOR_YOU, COLLECTIONS }

/** Home rows in their default order ("What's on now" is a switch for the favorites, not a row). */
val DEFAULT_HOME_ORDER = listOf(
    HomeSection.JUMP_BACK, HomeSection.FAVORITES, HomeSection.PODCASTS, HomeSection.RECENT, HomeSection.MY_STREAMS,
    HomeSection.TIME_OF_DAY, HomeSection.TRENDING, HomeSection.FOR_YOU, HomeSection.COLLECTIONS,
)

/** The saved order, with any rows added in newer versions put back in their default place. */
fun homeOrderFrom(saved: String?): List<HomeSection> {
    val list = saved?.split(',')?.mapNotNull { n -> runCatching { HomeSection.valueOf(n.trim()) }.getOrNull() }
        ?.filter { it in DEFAULT_HOME_ORDER }?.distinct().orEmpty().toMutableList()
    for ((i, s) in DEFAULT_HOME_ORDER.withIndex()) if (s !in list) list.add(i.coerceAtMost(list.size), s)
    return list
}

/** Equalizer settings: a preset name and one gain (dB) per band. */
data class EqSettings(val enabled: Boolean = false, val preset: String = "flat", val gains: List<Float> = List(10) { 0f })

/** Favorites, recently played and settings, stored on the phone. */
class UserRepository(
    private val context: Context,
    private val catalog: StationCatalog,
    private val registry: StationRegistry,
    scope: CoroutineScope,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val stateKey = stringPreferencesKey("state_json")
    private val qualityKey = stringPreferencesKey("quality")
    private val songLangKey = stringPreferencesKey("song_lang")
    private val levelerKey = booleanPreferencesKey("leveler")
    private val songIdKey = stringPreferencesKey("song_id")
    private val visualizerKey = stringPreferencesKey("visualizer")
    private val peoplePhotosKey = booleanPreferencesKey("people_photos")
    private val peopleYearsKey = booleanPreferencesKey("people_years")
    private val openPlayerKey = booleanPreferencesKey("open_player")
    private val homeHiddenKey = stringSetPreferencesKey("home_hidden")
    private val homeOrderKey = stringPreferencesKey("home_order")
    private val podcastsTabKey = booleanPreferencesKey("tab_podcasts")
    private val scheduleTabKey = booleanPreferencesKey("tab_schedule")
    private val carInfoKey = booleanPreferencesKey("car_info_tab")
    private val carQualityKey = booleanPreferencesKey("car_quality")
    private val carPhotosKey = booleanPreferencesKey("car_photos")
    private val eqOnKey = booleanPreferencesKey("eq_on")
    private val eqPresetKey = stringPreferencesKey("eq_preset")
    private val eqGainsKey = stringPreferencesKey("eq_gains")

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

    suspend fun setSongLanguage(l: SongLanguage) { context.userStore.edit { it[songLangKey] = l.name } }
    suspend fun setLeveler(on: Boolean) { context.userStore.edit { it[levelerKey] = on } }

    /** Identify songs with Shazam: Off / when the station doesn't say (default) / always double-check. */
    val songIdMode: StateFlow<com.israeliradio.app.songid.SongIdMode> = prefs
        .map { p -> p[songIdKey]?.let { runCatching { com.israeliradio.app.songid.SongIdMode.valueOf(it) }.getOrNull() } ?: com.israeliradio.app.songid.SongIdMode.AUTO }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, com.israeliradio.app.songid.SongIdMode.AUTO)
    suspend fun setSongIdMode(m: com.israeliradio.app.songid.SongIdMode) { context.userStore.edit { it[songIdKey] = m.name } }

    /** Live visualizer style in the full player (default: spectrum bars). */
    val visualizer: StateFlow<com.israeliradio.app.ui.VisualizerStyle> = prefs
        .map { p -> p[visualizerKey]?.let { runCatching { com.israeliradio.app.ui.VisualizerStyle.valueOf(it) }.getOrNull() } ?: com.israeliradio.app.ui.VisualizerStyle.BARS }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, com.israeliradio.app.ui.VisualizerStyle.BARS)
    suspend fun setVisualizer(s: com.israeliradio.app.ui.VisualizerStyle) { context.userStore.edit { it[visualizerKey] = s.name } }

    /** Photos of the artist and songwriters in the full player. */
    val peoplePhotos: StateFlow<Boolean> = prefs.map { it[peoplePhotosKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    /** Birth/death years and ages (bands: years active). */
    val peopleYears: StateFlow<Boolean> = prefs.map { it[peopleYearsKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    suspend fun setPeoplePhotos(on: Boolean) { context.userStore.edit { it[peoplePhotosKey] = on } }
    suspend fun setPeopleYears(on: Boolean) { context.userStore.edit { it[peopleYearsKey] = on } }

    /** Open the full player when a station is started from the app. */
    val openPlayer: StateFlow<Boolean> = prefs.map { it[openPlayerKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    suspend fun setOpenPlayer(on: Boolean) { context.userStore.edit { it[openPlayerKey] = on } }

    /** Home sections the user turned off. */
    val homeHidden: StateFlow<Set<HomeSection>> = prefs
        .map { p -> p[homeHiddenKey].orEmpty().mapNotNull { runCatching { HomeSection.valueOf(it) }.getOrNull() }.toSet() }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, emptySet())
    suspend fun setHomeSection(s: HomeSection, visible: Boolean) {
        context.userStore.edit { p ->
            val cur = p[homeHiddenKey].orEmpty()
            p[homeHiddenKey] = if (visible) cur - s.name else cur + s.name
        }
    }

    val homeOrder: StateFlow<List<HomeSection>> = prefs.map { homeOrderFrom(it[homeOrderKey]) }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, DEFAULT_HOME_ORDER)
    /** Moves a Home row up (-1) or down (+1). */
    suspend fun moveHomeSection(s: HomeSection, delta: Int) {
        context.userStore.edit { p ->
            val list = homeOrderFrom(p[homeOrderKey]).toMutableList()
            val i = list.indexOf(s); val j = (i + delta).coerceIn(0, list.lastIndex)
            if (i >= 0 && i != j) { list.removeAt(i); list.add(j, s) }
            p[homeOrderKey] = list.joinToString(",") { it.name }
        }
    }
    suspend fun resetHome() { context.userStore.edit { it.remove(homeOrderKey); it.remove(homeHiddenKey) } }

    /** Which tabs show at the bottom. */
    val podcastsTab: StateFlow<Boolean> = prefs.map { it[podcastsTabKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    val scheduleTab: StateFlow<Boolean> = prefs.map { it[scheduleTabKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    suspend fun setPodcastsTab(on: Boolean) { context.userStore.edit { it[podcastsTabKey] = on } }
    suspend fun setScheduleTab(on: Boolean) { context.userStore.edit { it[scheduleTabKey] = on } }

    /** Android Auto: "Song info" tab, quality in the subtitle, people photos inside the album art. */
    val carInfoTab: StateFlow<Boolean> = prefs.map { it[carInfoKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    val carQuality: StateFlow<Boolean> = prefs.map { it[carQualityKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    val carPhotos: StateFlow<Boolean> = prefs.map { it[carPhotosKey] ?: true }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
    suspend fun setCarInfoTab(on: Boolean) { context.userStore.edit { it[carInfoKey] = on } }
    suspend fun setCarQuality(on: Boolean) { context.userStore.edit { it[carQualityKey] = on } }
    suspend fun setCarPhotos(on: Boolean) { context.userStore.edit { it[carPhotosKey] = on } }

    val eq: StateFlow<EqSettings> = prefs.map { p ->
        val gains = p[eqGainsKey]?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 10 } ?: List(10) { 0f }
        EqSettings(p[eqOnKey] ?: false, p[eqPresetKey] ?: "flat", gains)
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, EqSettings())
    suspend fun setEq(s: EqSettings) {
        context.userStore.edit {
            it[eqOnKey] = s.enabled; it[eqPresetKey] = s.preset
            it[eqGainsKey] = s.gains.joinToString(",") { g -> "%.1f".format(java.util.Locale.US, g) }
        }
    }

    /** Adds stations to "My streams" (skipping links already there). Returns how many were new. */
    suspend fun addMyStreams(list: List<Station>): Int {
        var added = 0
        update { s ->
            val urls = s.myStreams.flatMap { it.streams }.map { it.lowercase() }.toSet()
            val fresh = list.filter { st -> st.streams.none { it.lowercase() in urls } }.distinctBy { it.streams.first().lowercase() }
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
        else s.copy(savedSongs = listOf(SavedSong(song, stationName)) + s.savedSongs.take(499))
    }

    /** Keeps a saved song's details up to date when a fuller lookup arrives. */
    suspend fun refreshSavedSong(song: SongInfo) {
        if (!isSaved(song)) return
        update { s -> s.copy(savedSongs = s.savedSongs.map { if (it.song.key == song.key) it.copy(song = song) else it }) }
    }

    suspend fun removeSavedSong(key: String) = update { s -> s.copy(savedSongs = s.savedSongs.filterNot { it.song.key == key }) }

    suspend fun current(): UserState = stateFlow.first().also { s ->
        registry.rememberAll(s.favorites); registry.rememberAll(s.recents); registry.rememberAll(s.myStreams)
    }

    suspend fun currentQuality(): Quality = qualityFlow.first()

    private suspend fun update(block: (UserState) -> UserState) {
        context.userStore.edit { p ->
            val raw = p[stateKey]
            // Saved data that can't be read is left alone rather than replaced with defaults.
            if (raw != null && runCatching { json.decodeFromString(UserState.serializer(), raw) }.isFailure) {
                com.israeliradio.app.Diag.log("error", "favorites data unreadable; not overwriting it")
                return@edit
            }
            val next = block(decode(raw))
            p[stateKey] = json.encodeToString(UserState.serializer(), next)
        }
    }

    suspend fun setQuality(q: Quality) {
        context.userStore.edit { it[qualityKey] = q.name }
    }

    suspend fun toggleFavorite(station: Station) = update { s ->
        if (s.favorites.any { it.id == station.id }) s.copy(favorites = s.favorites.filterNot { it.id == station.id })
        else s.copy(favorites = s.favorites + station)
    }

    suspend fun removeFavorite(id: String) = update { s -> s.copy(favorites = s.favorites.filterNot { it.id == id }) }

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

    /** Replaces all saved settings with those from a backup (made by [exportSettings]). */
    suspend fun importSettings(items: kotlinx.serialization.json.JsonArray) {
        // Read everything first, so a damaged backup changes nothing.
        val parsed = items.map { e ->
            val o = e as kotlinx.serialization.json.JsonObject
            val k = (o["k"] as kotlinx.serialization.json.JsonPrimitive).content
            val t = (o["t"] as kotlinx.serialization.json.JsonPrimitive).content
            val v = o["v"]!!
            Triple(k, t, v)
        }
        context.userStore.edit { p ->
            p.clear()
            for ((k, t, v) in parsed) {
                val prim = v as? kotlinx.serialization.json.JsonPrimitive
                when (t) {
                    "s" -> p[stringPreferencesKey(k)] = prim!!.content
                    "i" -> p[androidx.datastore.preferences.core.intPreferencesKey(k)] = prim!!.content.toInt()
                    "l" -> p[androidx.datastore.preferences.core.longPreferencesKey(k)] = prim!!.content.toLong()
                    "b" -> p[booleanPreferencesKey(k)] = prim!!.content.toBooleanStrict()
                    "f" -> p[androidx.datastore.preferences.core.floatPreferencesKey(k)] = prim!!.content.toFloat()
                    "d" -> p[androidx.datastore.preferences.core.doublePreferencesKey(k)] = prim!!.content.toDouble()
                    "ss" -> p[stringSetPreferencesKey(k)] = (v as kotlinx.serialization.json.JsonArray).map { (it as kotlinx.serialization.json.JsonPrimitive).content }.toSet()
                }
            }
        }
    }
}
