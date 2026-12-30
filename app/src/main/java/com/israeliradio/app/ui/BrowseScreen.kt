package com.israeliradio.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.data.Station
import com.israeliradio.app.data.GENRES
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import com.israeliradio.app.playback.flagEmoji
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

sealed interface BrowseRoute {
    data object Home : BrowseRoute
    data object Israel : BrowseRoute
    data object Countries : BrowseRoute
    data class Country(val code: String) : BrowseRoute
    data object AllTags : BrowseRoute
    data class Category(val tag: String, val label: String) : BrowseRoute
    data class GenreRoute(val id: String) : BrowseRoute
    data object Languages : BrowseRoute
    data class LanguageRoute(val name: String, val label: String) : BrowseRoute
    data object MyStreams : BrowseRoute
    data object Map : BrowseRoute
    /** Which stations play a song now. */
    data class OnAir(val q: String) : BrowseRoute
    data class CountryRow(val code: String, val kind: com.israeliradio.app.data.CountryPage.Kind?) : BrowseRoute
}

@Composable
fun <T> rememberLoad(vararg keys: Any?, loader: suspend () -> T): Pair<Load<T>, () -> Unit> {
    var attempt by remember(*keys) { mutableIntStateOf(0) }
    val state by produceState<Load<T>>(Load.Loading, *keys, attempt) {
        value = Load.Loading
        value = try {
            Load.Ready(loader())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Error(e.message)
        }
    }
    return state to { attempt++ }
}

/** Countries whose name (in the app's language or English) starts with, or is, what was typed. */
fun countriesNamed(q: String, locale: Locale): List<String> = Locale.getISOCountries().filter { cc ->
    listOf(Locale("", cc).getDisplayCountry(locale), Locale("", cc).getDisplayCountry(Locale.ENGLISH)).any { n -> n.startsWith(q, true) && (q.length >= 3 || n.length <= 5) }
}.sortedBy { Locale("", it).getDisplayCountry(locale).length }.take(3)

fun countryName(code: String, locale: Locale): String =
    Locale("", code).getDisplayCountry(locale).takeIf { it.isNotBlank() && it != code } ?: code

/** Display name for a directory language ("hebrew" → "Hebrew" / "עברית"). */
fun languageLabel(name: String, iso: String?, locale: Locale): String {
    val byIso = iso?.takeIf { it.length in 2..3 }?.let { Locale(it).getDisplayLanguage(locale) }?.takeIf { it.isNotBlank() && !it.equals(iso, true) }
    return (byIso ?: name).replaceFirstChar { it.titlecase(locale) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(vm: PlayerViewModel, player: PlayerUi, favoriteIds: Set<String>, myStreams: List<Station>, noMap: Boolean = false, /** it opens with the map this once */ onMap: androidx.compose.runtime.MutableState<Boolean>? = null, onMapWatch: () -> Unit = {}, guide: androidx.compose.runtime.MutableState<Boolean> = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }) {
    val ctx = LocalContext.current
    val c = ctx.container
    val locale = LocalConfiguration.current.locales[0]
    val hebrew = isHebrew()
    var route by remember { mutableStateOf<BrowseRoute>(if (onMap?.value == true) BrowseRoute.Map else BrowseRoute.Home) }
    val stack = remember { mutableListOf<BrowseRoute>() }
    androidx.compose.runtime.LaunchedEffect(Unit) { onMap?.value = false }
    var query by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var allGenres by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val msg = when (val r = vm.importPlaylist(uri)) { is PlayerViewModel.Imported.Done -> ctx.getString(R.string.import_done_fmt, r.added, r.found); is PlayerViewModel.Imported.Problem -> ctx.getString(r.text) }
            android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    fun go(r: BrowseRoute) { stack.add(route); route = r }
    fun back() { route = stack.removeLastOrNull() ?: BrowseRoute.Home }

    BackHandler(enabled = query.isNotEmpty() || route != BrowseRoute.Home) {
        if (query.isNotEmpty()) query = "" else back()
    }

    val title = when (val r = route) {
        BrowseRoute.Home -> stringResource(R.string.tab_radio)
        BrowseRoute.Israel -> "${flagEmoji("IL")} " + stringResource(R.string.israel)
        BrowseRoute.Countries -> stringResource(R.string.countries)
        is BrowseRoute.Country -> "${flagEmoji(r.code)} ${countryName(r.code, locale)}"
        BrowseRoute.AllTags -> stringResource(R.string.all_categories)
        is BrowseRoute.Category -> r.label
        is BrowseRoute.GenreRoute -> GENRES.firstOrNull { it.id == r.id }?.let { "${it.emoji} ${it.label(hebrew)}" } ?: ""
        BrowseRoute.Languages -> stringResource(R.string.languages)
        is BrowseRoute.LanguageRoute -> r.label
        BrowseRoute.MyStreams -> stringResource(R.string.my_streams)
        BrowseRoute.Map -> stringResource(if (mapHasTv()) R.string.world_map else R.string.radio_map)
        is BrowseRoute.OnAir -> stringResource(R.string.songs_title)
        is BrowseRoute.CountryRow -> "${flagEmoji(r.code)} " + kindLabel(r.kind)
    }

    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(title, onBack = if (route != BrowseRoute.Home && query.isEmpty()) { { back() } } else null) {
        }
        // The stations, or what they have on.
        if (route == BrowseRoute.Home && query.isEmpty()) PillSwitch(listOf(stringResource(R.string.stations_word), stringResource(R.string.tab_guide)), if (guide.value) 1 else 0, Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp)) { guide.value = it == 1 }
        if (route == BrowseRoute.Home && guide.value) {
            BackHandler { guide.value = false }
            if (LocalBox.current) BoxGuide(tv = false, compact = false, channels = emptyList(), onTv = {}, onRadio = { vm.play(it) }, onHold = {}) else RadioGuidePage(vm)
            return@Column
        }
        if (route == BrowseRoute.Map) {
            MediaMapScreen(vm, player, favoriteIds, onWatch = onMapWatch)
            return@Column
        }
        (route as? BrowseRoute.OnAir)?.let { SongsOnAirPage(vm, player, favoriteIds, it.q); return@Column }
        SearchField(query, { query = it }, stringResource(if (route == BrowseRoute.Countries) R.string.search_country else R.string.search_hint), Modifier.padding(horizontal = 20.dp)) { focus.clearFocus() }
        if (route == BrowseRoute.Home) { val w = query.trim(); FindRow(R.string.songs_title, if (w.length >= 3) stringResource(R.string.songs_find_fmt, own(w)) else stringResource(R.string.songs_desc)) { focus.clearFocus(); query = ""; go(BrowseRoute.OnAir(if (w.length >= 3) w else "")) } }
        Spacer(Modifier.height(8.dp))

        val rowFor: @Composable (Station) -> Unit = { st ->
            val near = LocalStationList.current
            StationRow(
                station = st,
                isFavorite = st.id in favoriteIds,
                isCurrent = player.station?.id == st.id,
                onClick = { focus.clearFocus(); vm.play(st, near) },
                onToggleFavorite = { vm.toggleFavorite(st) },
            )
        }

        // On the list of countries the box looks for a country.
        if (query.trim().length >= 2 && route != BrowseRoute.Countries) {
            val q = query.trim()
            // "Uganda" most likely means the country, not a station with that word in its name.
            val countries = remember(q, locale) { countriesNamed(q, locale) }
            countries.forEach { code ->
                NavRow(countryName(code, locale), emoji = flagEmoji(code), subtitle = stringResource(R.string.search_country_page)) {
                    query = ""; focus.clearFocus(); go(if (code == "IL") BrowseRoute.Israel else BrowseRoute.Country(code))
                }
            }
            val user by vm.user.collectAsStateWithLifecycle()
            var again by remember(q) { mutableIntStateOf(0) }
            val found by produceState<com.israeliradio.app.data.StationDirectory.Found?>(null, q, again) { if (again == 0) delay(150); c.directory.searching(q, user.favorites + user.myStreams).collect { value = it } }
            val f = found ?: return@Column
            if (f.stations.isEmpty()) { if (f.more) LoadingBox() else MessageBox(stringResource(if (f.offline) R.string.search_offline else R.string.no_results), onRetry = if (f.offline) ({ again++ }) else null); return@Column }
            LazyColumn(Modifier.fillMaxSize()) {
                items(f.stations, key = { it.id }) { st -> androidx.compose.runtime.CompositionLocalProvider(LocalStationList provides f.stations) { rowFor(st) }; HorizontalDivider(Modifier.padding(start = 80.dp), thickness = 0.5.dp) }
                item(key = "end") { if (f.more) Text(stringResource(R.string.search_more), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp)) else if (f.offline) MessageBox(stringResource(R.string.search_offline), onRetry = { again++ }) }
            }
            return@Column
        }

        when (val r = route) {
            BrowseRoute.Home -> {
                val (counts, _) = rememberLoad("genreCounts") { vm.discover.genreCounts() }
                val (langs, _) = rememberLoad("languages") { vm.discover.languages() }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
                    if (!noMap) item(key = "map") {
                        GradientTile(
                            stringResource(if (mapHasTv()) R.string.world_map else R.string.radio_map), "🗺️", 0xFF26A69A, 0xFF1565C0,
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
                            subtitle = stringResource(if (mapHasTv()) R.string.world_map_sub else R.string.radio_map_sub), height = 84.dp,
                        ) { go(BrowseRoute.Map) }
                    }
                    // Countries: a row of round flags.
                    item(key = "countries") {
                        RowHeader(stringResource(R.string.countries), action = stringResource(R.string.view_all)) { go(BrowseRoute.Countries) }
                        LazyRow(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp),
                        ) {
                            items(FLAG_ROW, key = { it }) { code ->
                                FlagBubble(code, countryName(code, locale)) { go(if (code == "IL") BrowseRoute.Israel else BrowseRoute.Country(code)) }
                            }
                            item(key = "all") { FlagBubble(null, stringResource(R.string.all)) { go(BrowseRoute.Countries) } }
                        }
                    }
                    // Genres: colorful tiles, 2 per row.
                    item(key = "genresh") {
                        RowHeader(
                            stringResource(R.string.genres),
                            action = stringResource(if (allGenres) R.string.show_less else R.string.view_all),
                        ) { allGenres = !allGenres }
                    }
                    val shown = if (allGenres) GENRES else GENRES.take(8)
                    val countMap = (counts as? Load.Ready)?.value.orEmpty()
                    shown.chunked(2).forEachIndexed { i, pair ->
                        item(key = "g$i:" + pair.joinToString { it.id }) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                            ) {
                                pair.forEach { g ->
                                    val n = countMap[g.id]?.takeIf { it > 0 }
                                    GradientTile(
                                        g.label(hebrew), g.emoji, g.from, g.to,
                                        modifier = Modifier.weight(1f),
                                        subtitle = n?.let { ctx.resources.getQuantityString(R.plurals.stations_fmt, it, it) },
                                    ) { go(BrowseRoute.GenreRoute(g.id)) }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    if (allGenres) item(key = "alltags") {
                        NavRow(stringResource(R.string.all_categories), iconRes = R.drawable.ic_label) { go(BrowseRoute.AllTags) }
                    }
                    // Languages: chips.
                    item(key = "langs") {
                        RowHeader(stringResource(R.string.languages), action = stringResource(R.string.view_all)) { go(BrowseRoute.Languages) }
                        val list = (langs as? Load.Ready)?.value.orEmpty().take(14)
                        LazyRow(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                        ) {
                            items(list, key = { it.name }) { l ->
                                val label = languageLabel(l.name, l.iso, locale)
                                androidx.compose.material3.AssistChip(
                                    onClick = { go(BrowseRoute.LanguageRoute(l.name, label)) },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                    // Your own streams.
                    item(key = "mine") {
                        RowHeader(stringResource(R.string.your_streams))
                        NavRow(stringResource(R.string.add_by_url), iconRes = R.drawable.ic_link) { showAdd = true }
                        NavRow(stringResource(R.string.import_playlist), iconRes = R.drawable.ic_playlist_add, subtitle = stringResource(R.string.import_playlist_desc)) {
                            importer.tryLaunch(ctx, arrayOf("*/*"))
                        }
                        if (myStreams.isNotEmpty()) {
                            NavRow(stringResource(R.string.my_streams), iconRes = R.drawable.ic_radio, subtitle = ctx.resources.getQuantityString(R.plurals.stations_fmt, myStreams.size, myStreams.size)) {
                                go(BrowseRoute.MyStreams)
                            }
                        }
                    }
                }
            }
            BrowseRoute.Israel -> CountryPageScreen(vm, player, favoriteIds, "IL", rowFor) { go(BrowseRoute.CountryRow("IL", it)) }
            is BrowseRoute.Country -> CountryPageScreen(vm, player, favoriteIds, r.code, rowFor) { go(BrowseRoute.CountryRow(r.code, it)) }
            is BrowseRoute.CountryRow -> {
                val (state, retry) = rememberLoad("row", r.code, r.kind) {
                    val p = vm.discover.countryPage(r.code)
                    if (r.kind == null) p.all.take(50) else p.sections.firstOrNull { it.kind == r.kind }?.stations.orEmpty()
                }
                StationListState(state, retry, rowFor)
            }
            is BrowseRoute.GenreRoute -> {
                val g = GENRES.first { it.id == r.id }
                var scopeCc by remember(r.id) { mutableStateOf<String?>(null) }
                if (g.id != "israeli") {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                        listOf(null to stringResource(R.string.all), "IL" to stringResource(R.string.israel), "US" to stringResource(R.string.usa))
                            .forEach { (code, label) ->
                                FilterChip(selected = scopeCc == code, onClick = { scopeCc = code }, label = { Text(label) })
                                Spacer(Modifier.width(8.dp))
                            }
                    }
                }
                val (state, retry) = rememberLoad("g", r.id, scopeCc) {
                    val list = vm.discover.genre(g)
                    val cc = scopeCc
                    if (cc == null) list else list.filter { it.countryCode == cc || (cc == "IL" && it.builtIn) }
                        .ifEmpty { c.directory.category(g.tags.firstOrNull() ?: g.id, cc) }
                }
                StationListState(state, retry, rowFor)
            }
            BrowseRoute.Languages -> {
                val (state, retry) = rememberLoad("languages") { vm.discover.languages() }
                when (state) {
                    Load.Loading -> LoadingBox()
                    is Load.Error -> MessageBox(stringResource(R.string.load_error), onRetry = retry)
                    is Load.Ready -> LazyColumn(Modifier.fillMaxSize()) {
                        items(state.value, key = { it.name }) { l ->
                            val label = languageLabel(l.name, l.iso, locale)
                            NavRow(label, iconRes = R.drawable.ic_public, subtitle = l.stationCount.takeIf { it > 0 }?.let { ctx.resources.getQuantityString(R.plurals.stations_fmt, it, it) }) {
                                go(BrowseRoute.LanguageRoute(l.name, label))
                            }
                        }
                    }
                }
            }
            is BrowseRoute.LanguageRoute -> {
                val (state, retry) = rememberLoad("lang", r.name) { vm.discover.language(r.name) }
                StationListState(state, retry, rowFor)
            }
            BrowseRoute.MyStreams -> {
                if (myStreams.isEmpty()) MessageBox(stringResource(R.string.my_streams_empty)) else LazyColumn(Modifier.fillMaxSize()) {
                    items(myStreams, key = { it.id }) { st ->
                        androidx.compose.material3.ListItem(
                            modifier = Modifier.clickable { vm.play(st, myStreams) }, colors = clearList(),
                            leadingContent = { StationLogo(st, 48.dp) },
                            headlineContent = { Text(st.displayName(hebrew), maxLines = 1) },
                            supportingContent = { Text(st.streams.firstOrNull().orEmpty().substringAfter("://").substringBefore('/'), maxLines = 1) },
                            trailingContent = {
                                Row {
                                    IconButton(onClick = { vm.toggleFavorite(st) }) {
                                        Icon(painterResource(if (st.id in favoriteIds) R.drawable.ic_star else R.drawable.ic_star_border), stringResource(if (st.id in favoriteIds) R.string.remove_favorite else R.string.add_favorite))
                                    }
                                    var ask by remember { mutableStateOf(false) }; if (ask) DeleteStation(vm, st) { ask = false }
                                    IconButton(onClick = { ask = true }) { Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.remove_my_station)) }
                                }
                            },
                        )
                        HorizontalDivider(Modifier.padding(start = 80.dp), thickness = 0.5.dp)
                    }
                }
            }
            BrowseRoute.Countries -> {
                val filter = query.trim()
                val (state, retry) = rememberLoad("countries") { c.directory.countries() }
                when (state) {
                    Load.Loading -> LoadingBox()
                    is Load.Error -> MessageBox(stringResource(R.string.load_error), onRetry = retry)
                    is Load.Ready -> {
                        val list = state.value
                            .map { it to countryName(it.code, locale) }
                            .filter { (cn, name) -> filter.isBlank() || name.contains(filter, true) || cn.name.contains(filter, true) }
                        Column {
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(list, key = { it.first.code }) { (cn, name) ->
                                    NavRow(name, emoji = flagEmoji(cn.code), subtitle = ctx.resources.getQuantityString(R.plurals.stations_fmt, cn.stationCount, cn.stationCount)) {
                                        query = ""; focus.clearFocus()
                                        go(if (cn.code == "IL") BrowseRoute.Israel else BrowseRoute.Country(cn.code))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            BrowseRoute.AllTags -> {
                val (state, retry) = rememberLoad("tags") { c.directory.tags() }
                when (state) {
                    Load.Loading -> LoadingBox()
                    is Load.Error -> MessageBox(stringResource(R.string.load_error), onRetry = retry)
                    is Load.Ready -> LazyColumn(Modifier.fillMaxSize()) {
                        items(state.value, key = { it.name }) { t ->
                            NavRow(t.name, iconRes = R.drawable.ic_label, subtitle = ctx.resources.getQuantityString(R.plurals.stations_fmt, t.stationCount, t.stationCount)) {
                                go(BrowseRoute.Category(t.name, t.name))
                            }
                        }
                    }
                }
            }
            is BrowseRoute.Category -> {
                val (state, retry) = rememberLoad("t", r.tag) { c.directory.category(r.tag, null) }
                StationListState(state, retry, rowFor)
            }
            BrowseRoute.Map, is BrowseRoute.OnAir -> Unit
        }
    }

    if (showAdd) AddStationDialog(onDismiss = { showAdd = false }) { name, url ->
        showAdd = false
        vm.addStream(name, url)
    }
}

/** Countries shown as round flags at the top of Browse. */
private val FLAG_ROW = listOf("IL", "US", "GB", "CA", "FR", "DE", "IT", "ES", "RU", "UA", "GR", "BR", "MX", "AU", "IN")

@Composable
private fun FlagBubble(code: String?, label: String, onClick: () -> Unit) {
    Column(
        Modifier.width(72.dp).clickable(onClick = onClick),
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier.size(64.dp).clip(androidx.compose.foundation.shape.CircleShape)
                .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = androidx.compose.ui.Alignment.Center,
        ) {
            if (code != null) Text(flagEmoji(code), fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { 32.dp.toSp() })
            else Icon(painterResource(R.drawable.ic_public), null, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = androidx.compose.material3.MaterialTheme.typography.labelMedium, maxLines = 2, minLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** Deleting a station of your own: its link goes with it, so it is asked first. */
@Composable
internal fun DeleteStation(vm: PlayerViewModel, st: Station, onClose: () -> Unit) = AskFirst(stringResource(R.string.my_station_ask_fmt, own(st.displayName(isHebrew()))), stringResource(R.string.delete_forever), onClose) { vm.removeMyStream(st.id) }

/** The list a station row stands in: Previous and Next in the player then go through it. */
val LocalStationList = androidx.compose.runtime.compositionLocalOf<List<Station>> { emptyList() }

@Composable
private fun StationListState(state: Load<List<Station>>, retry: () -> Unit, row: @Composable (Station) -> Unit) {
    when (state) {
        Load.Loading -> LoadingBox()
        is Load.Error -> MessageBox(stringResource(R.string.load_error), onRetry = retry)
        is Load.Ready -> if (state.value.isEmpty()) MessageBox(stringResource(R.string.no_results)) else {
            androidx.compose.runtime.CompositionLocalProvider(LocalStationList provides state.value) { LazyColumn(Modifier.fillMaxSize()) {
                items(state.value, key = { it.id }) { st ->
                    row(st)
                    HorizontalDivider(Modifier.padding(start = 80.dp), thickness = 0.5.dp)
                }
            } }
        }
    }
}

@Composable
private fun AddStationDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_by_url)) },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.station_name)) }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    url, { url = it; error = false },
                    label = { Text(stringResource(R.string.stream_url)) },
                    singleLine = true,
                    isError = error,
                    supportingText = { if (error) Text(stringResource(R.string.invalid_url)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val u = url.trim()
                if (u.startsWith("http://") || u.startsWith("https://")) onAdd(name.trim(), u) else error = true
            }) { Text(stringResource(R.string.add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
