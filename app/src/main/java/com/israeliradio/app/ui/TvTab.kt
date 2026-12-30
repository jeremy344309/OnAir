package com.israeliradio.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.Here
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.TvBrowse
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvFilter
import com.israeliradio.app.tv.TvProgram
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/** Where the TV tab is. Kept by the main screen, so a tap on the tab can lead back to the first page. */
class TvNav(val watching: MutableState<Boolean>, val guide: MutableState<Boolean>, /** "" the first page, "c:IL" a country, "k:news" a category */ val place: MutableState<String>, val searching: MutableState<Boolean>) {
    /** Where Back from watching leads when a channel was opened somewhere else (the map of the radio tab). */
    var back: (() -> Unit)? = null
    /** Back to the first page. */
    fun home() { watching.value = false; searching.value = false; place.value = "" }
}

@Composable
fun rememberTvNav(): TvNav { val a = rememberSaveable { mutableStateOf(false) }; val b = rememberSaveable { mutableStateOf(false) }; val c = rememberSaveable { mutableStateOf("") }; val d = rememberSaveable { mutableStateOf(false) }; return remember(a, b, c, d) { TvNav(a, b, c, d) } }

/**
 * The TV tab: channels by country or category, the guide, and the page of the channel being watched.
 * With the phone on its side the picture fills the screen.
 */
@Composable
fun TvTab(nav: TvNav, full: Boolean, onFull: (Boolean) -> Unit, onSettings: () -> Unit, onMini: (() -> Unit)?, /** the map of the world, without its bar */ map: @Composable (com.israeliradio.app.data.MapFilter) -> Unit = {}) {
    val c = LocalContext.current.container; val tv = c.tv; val repo = c.tvChannels
    val lists by repo.lists.collectAsStateWithLifecycle(); val loaded by repo.loaded.collectAsStateWithLifecycle()
    val all by repo.all.collectAsStateWithLifecycle()
    val channels by repo.channels.collectAsStateWithLifecycle()
    val st by tv.state.collectAsStateWithLifecycle()
    var watching by nav.watching; var guide by nav.guide; var place by nav.place; var searching by nav.searching
    var menu by remember { mutableStateOf<Pair<TvChannel, Boolean>?>(null) }
    var options by rememberSaveable { mutableStateOf(false) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    var onNow by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { val last = repo.lastToStart() ?: return@LaunchedEffect; if (tv.state.value.channel == null && !c.isRadioPlaying() && c.stopWeb == null && !c.tvTest.state.value.running) { tv.play(last); watching = true } }
    if (all.isEmpty()) { Column(Modifier.fillMaxSize()) { OnAirTopBar(stringResource(R.string.tab_tv)); if (loaded && lists.isEmpty()) NoChannelsYet(onSettings) else LoadingBox() }; return }

    // CH+ and a swipe go through the list you came from.
    val play: (TvChannel, List<TvChannel>) -> Unit = { ch, from ->
        tv.zapList = from.map { it.id }
        if (tv.state.value.channel?.id != ch.id || tv.state.value.gaveUp) tv.play(ch) else tv.resume()
        watching = true // (the search stays as it is, for the way back)
    }
    val toGuide = { nav.back = null; watching = false; searching = false; place = ""; guide = true }
    val picture = remember { movableContentOf<Modifier> { m -> TvPicture(m) } }
    val channel = st.channel
    val holder = rememberSaveableStateHolder()
    val ctx = LocalContext.current
    val more: (TvChannel, Boolean) -> Unit = { ch, fav -> menu = ch to fav; HoldHints.done(ctx) }

    if (watching && channel != null) {
        val nowNext = rememberNowNext()
        if (full) {
            val list = remember(channels, tv.zapList) { val m = channels.associateBy { it.id }; tv.zapList.mapNotNull { m[it] }.ifEmpty { channels } }
            FullScreenTv(st, nowNext[channel.id], list, nowNext, picture, onExit = { onFull(false) }, onPlay = { play(it, list) }, onGuide = { onFull(false); toGuide() }, onMini = onMini, onMore = { options = true })
        } else {
            val leave = { watching = false; nav.back?.invoke(); nav.back = null }
            BackHandler { leave() }
            WatchPage(st, picture, onBack = leave, onFull = { onFull(true) }, onMini = onMini, onOptions = { options = true }, onGuide = toGuide, onPlay = play)
        }
        if (options) WatchOptions(st) { options = false }
    } else {
        LaunchedEffect(channel == null) { if (channel == null) { delay(400); if (tv.state.value.channel == null) { watching = false; nav.back = null } } }
        val key = if (searching) "search:$place" else if (place.isNotEmpty()) place else if (guide) "guide" else ""
        BackHandler(enabled = searching || place.isNotEmpty() || guide && !Here.COMPUTER) { if (searching) searching = false else if (place.isNotEmpty()) place = "" else guide = false }
        // Every list keeps its place for when you come back from watching.
        holder.SaveableStateProvider("tv:$key") {
            when {
                searching && onNow && place.isEmpty() -> Column(Modifier.fillMaxSize()) { OnAirTopBar(stringResource(R.string.search_word), { searching = false }); PillSwitch(listOf(stringResource(R.string.search_every), stringResource(R.string.tvnow_title)), 1, Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp)) { onNow = it == 1 }; TvNowPage(play) }
                searching -> TvSearchPage(place, onClose = { searching = false }, onFilter = { filtering = true }, onPlace = { place = it; searching = false }, onMore = more, onNow = { onNow = true }, onPlay = play)
                place == MAP_PLACE -> Column(Modifier.fillMaxSize()) { OnAirTopBar(stringResource(R.string.world_map), { place = "" }); val p by repo.prefs.collectAsStateWithLifecycle(); map(com.israeliradio.app.data.MapFilter(languages = p.filter.languages, picture = p.filter.picture)) }
                place.isNotEmpty() -> TvPlacePage(place, onBack = { place = "" }, onSearch = { searching = true }, onFilter = { filtering = true }, onSettings = onSettings, onMore = more, onPlay = play)
                else -> Column(Modifier.fillMaxSize()) {
                    OnAirTopBar(stringResource(if (Here.COMPUTER && guide) R.string.tab_guide else R.string.tab_tv)) {
                        IconButton(onClick = { onNow = false; searching = true }) { Icon(painterResource(R.drawable.ic_search), stringResource(R.string.search_tv)) }
                        WordButton(stringResource(R.string.tv_settings), R.drawable.ic_settings, onSettings)
                    }
                    if (!Here.COMPUTER) PillSwitch(listOf(stringResource(R.string.channels_word), stringResource(R.string.tab_guide)), if (guide) 1 else 0, Modifier.padding(horizontal = 20.dp)) { guide = it == 1 }
                    if (guide) TvGuidePage(onFilter = { filtering = true }, onMore = { more(it, false) }, onPlay = play) else TvHome(onNow = { onNow = true; searching = true }, onPlace = { place = it }, onFilter = { filtering = true }, onMore = more, onPlay = play)
                }
            }
        }
        if (filtering) FilterSheet(place = !guide || place.isNotEmpty()) { filtering = false }
    }
    menu?.let { (ch, fav) -> ChannelOptions(ch, fav) { menu = null } }
}

/** Always says what is being filtered. */
@Composable
fun FilterButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val prefs by LocalContext.current.container.tvChannels.prefs.collectAsStateWithLifecycle()
    Pill(filterText(prefs.filter), prefs.filter.active, modifier, R.drawable.ic_filter, onClick = onClick)
}

@Composable
fun filterText(f: TvFilter): String {
    val parts = f.languages.map { languageName(it) } + listOfNotNull(if (f.picture > 0) pictureShort(f.picture) else null, if (f.scheduled) stringResource(R.string.filter_scheduled_short) else null, if (f.answering) stringResource(R.string.filter_answering_short) else null)
    return if (parts.isEmpty()) stringResource(R.string.any_language) else if (parts.size <= 2) parts.joinToString(", ") else parts.take(2).joinToString(", ") + " +" + (parts.size - 2)
}

/** "4K", "Full HD+" */
@Composable
private fun pictureShort(h: Int): String = when (h) { com.israeliradio.app.tv.TvQuality.UHD -> "4K"; com.israeliradio.app.tv.TvQuality.FULL_HD -> "Full HD+"; else -> "HD+" }

/** The map's place in [TvNav.place]. */
private const val MAP_PLACE = "map"

/** With this many countries a name is quicker typed than looked for. */
private const val MANY_COUNTRIES = 12

/** The first page: your favorites, then every country or category. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvHome(onNow: () -> Unit, onPlace: (String) -> Unit, onFilter: () -> Unit, onMore: (TvChannel, Boolean) -> Unit, onPlay: (TvChannel, List<TvChannel>) -> Unit) {
    val c = LocalContext.current.container; val repo = c.tvChannels
    val prefs by repo.prefs.collectAsStateWithLifecycle(); val st by c.tv.state.collectAsStateWithLifecycle()
    val channels by repo.channels.collectAsStateWithLifecycle()
    val b = rememberBrowse(); val nowNext = rememberNowNext(); val now = rememberNow()
    val own = prefs.groupNames
    val byId = remember(channels) { channels.associateBy { it.id } }
    val favorites = remember(byId, prefs.favorites) { prefs.favorites.mapNotNull { byId[it] } }
    val recent = remember(byId, prefs.recent) { prefs.recent.mapNotNull { byId[it] }.take(12) }
    val byCategory = prefs.byCategory || b.oneCountry
    var find by rememberSaveable { mutableStateOf("") }
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]; val intl = stringResource(R.string.place_international); val other = stringResource(R.string.place_other)
    val countries = remember(b, find, locale) { if (find.isBlank()) b.countries else b.countries.filter { p -> placeName(p.key, locale, intl, other).contains(find.trim(), true) || p.key.length == 2 && countryName(p.key, java.util.Locale.ENGLISH).contains(find.trim(), true) } }
    val many = rememberBrowse(false).countries.size > 2; val cards = cardColumns(); val wide = cardColumns(330)
    LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "keep") { KeepLists() }
        item(key = "now") { FindRow(R.string.tvnow_title, stringResource(R.string.tvnow_desc), onClick = onNow) }
        item(key = "web") { WebEntry() }
        for ((title, row) in listOf(R.string.tab_favorites to favorites, R.string.tv_watched_lately to recent)) if (row.isNotEmpty()) item(key = "row:$title") {
            Column {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 10.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(row, key = { it.id }) { ch -> TvCard(ch, nowNext[ch.id]?.first, now, 152.dp, onMore = { onMore(ch, title == R.string.tab_favorites) }) { onPlay(ch, row) } }
                }
            }
        }
        item(key = "all") {
            // (With large text the button goes to a line of its own.)
            FlowRow(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.all_channels), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (many) Pill(stringResource(R.string.map_word), false, icon = R.drawable.ic_public) { onPlace(MAP_PLACE) }; FilterButton(onClick = onFilter) }
            }
        }
        if (b.shown.isEmpty()) { item(key = "none") { if (b.channels.isEmpty() && channels.isNotEmpty()) LoadingBox() else NothingLeft(b.unknownPicture) }; return@LazyColumn }
        if (b.unknownPicture > 0) item(key = "unknown") { UnknownPicture(b.unknownPicture) }
        // (One country, or none said: straight to the categories.)
        if (!b.oneCountry) item(key = "tabs") { TextTabs(listOf(stringResource(R.string.by_country), stringResource(R.string.by_category)), if (prefs.byCategory) 1 else 0) { i -> repo.edit { it.copy(byCategory = i == 1) } } }
        if (byCategory && b.oneCountry && b.oneCategory) item(key = "hold") { HoldHint() }
        when {
            byCategory && b.oneCountry && b.oneCategory -> channelRows(b.shown, st.channel?.id, nowNext, now, prefs.favorites, onMore, cards) { onPlay(it, b.shown) }
            byCategory -> if (wide > 1) wall(b.categories, wide, { "k:" + it.key }, 0) { p -> PlaceRow(p, country = false, own) { onPlace("k:" + p.key) } } else items(b.categories, key = { "k:" + it.key }) { p -> PlaceRow(p, country = false, own) { onPlace("k:" + p.key) } }
            else -> { if (b.countries.size > MANY_COUNTRIES) item(key = "find") { SearchField(find, { find = it }, stringResource(R.string.find_country), Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) }
                if (countries.isEmpty()) item(key = "nocountry") { MessageBox(stringResource(R.string.nothing_found)) }
                if (wide > 1) wall(countries, wide, { "c:" + it.key }, 0) { p -> PlaceRow(p, country = true, own) { onPlace("c:" + p.key) } } else items(countries, key = { "c:" + it.key }) { p -> PlaceRow(p, country = true, own) { onPlace("c:" + p.key) } } }
        }
    }
}

/** How many cards fit side by side: one row each on a phone, a wall of pictures on a computer. */
@Composable
private fun cardColumns(least: Int = 206): Int = if (Here.COMPUTER) ((androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp - 40) / least).coerceAtLeast(1) else 1
/** [list] in rows of [columns]. */
private fun <T> androidx.compose.foundation.lazy.LazyListScope.wall(list: List<T>, columns: Int, key: (T) -> String, gap: Int = 14, one: @Composable (T) -> Unit) = items(list.chunked(columns), key = { key(it.first()) }, contentType = { "wall$columns" }) { row ->
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = (gap / 2).dp), horizontalArrangement = Arrangement.spacedBy(gap.dp)) { for (x in row) Box(Modifier.weight(1f)) { one(x) }; repeat(columns - row.size) { Spacer(Modifier.weight(1f)) } }
}

private fun androidx.compose.foundation.lazy.LazyListScope.channelRows(list: List<TvChannel>, current: String?, nowNext: Map<String, Pair<TvProgram?, TvProgram?>>, now: Long, favorites: List<String>, onMore: (TvChannel, Boolean) -> Unit, columns: Int = 1, soon: (TvChannel) -> TvProgram? = { null }, onPlay: (TvChannel) -> Unit) =
    if (columns > 1) wall(list, columns, { it.id }) { ch -> TvCard(ch, nowNext[ch.id]?.first, now, Dp.Unspecified, onMore = { onMore(ch, false) }) { onPlay(ch) } } else items(list, key = { it.id }, contentType = { "channel" }) { ch -> TvRow(ch, ch.id == current, nowNext[ch.id]?.first, now, ch.id in favorites, Modifier.padding(horizontal = 8.dp), soon = soon(ch), onMore = { onMore(ch, false) }) { onPlay(ch) } }

@Composable
fun TextTabs(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp).horizontalScroll(rememberScrollState())) {
            options.forEachIndexed { i, t ->
                val on = i == selected
                Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max).clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)).clickable(role = Role.Tab) { onSelect(i) }.semantics { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = on }.padding(horizontal = 8.dp)) {
                    Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) { Text(t, style = MaterialTheme.typography.titleSmall, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = if (on) cs.primary else cs.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(horizontal = 4.dp)) }
                    Box(Modifier.fillMaxWidth().height(3.dp).background(if (on) cs.primary else Color.Transparent))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(cs.outlineVariant.copy(alpha = .6f)))
    }
}

/** The picture filter leaves out channels of which nobody knows how sharp they are: said, so nobody looks for them in vain. */
@Composable
internal fun UnknownPicture(n: Int) = Text(pluralStringResource(R.plurals.picture_unknown_n, n, n), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))

/** The filter leaves nothing: said so, with the way out. */
@Composable
private fun NothingLeft(/** channels of which nobody knows how sharp they are */ unknown: Int = 0) {
    val repo = LocalContext.current.container.tvChannels; val prefs by repo.prefs.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().padding(32.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        Text(stringResource(if (prefs.filter.active) R.string.filter_nothing else R.string.group_empty), style = MaterialTheme.typography.bodyLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (unknown > 0) UnknownPicture(unknown)
        if (prefs.filter.active) Button(colors = mainButton(), onClick = { repo.edit { it.copy(filter = TvFilter()) } }) { Text(stringResource(R.string.clear_filter)) }
    }
}

/** Asked once: whether your lists come back when the app is installed again. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeepLists() {
    val repo = LocalContext.current.container.tvChannels; val prefs by repo.prefs.collectAsStateWithLifecycle(); val lists by repo.lists.collectAsStateWithLifecycle()
    if (prefs.keepLists != null || lists.isEmpty() || Here.COMPUTER) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp), Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.keep_lists_ask), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.keep_lists_short), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(colors = mainButton(), onClick = { repo.edit { it.copy(keepLists = true) } }) { Text(stringResource(R.string.keep_lists_yes)) }
            TextButton(onClick = { repo.edit { it.copy(keepLists = false) } }) { Text(stringResource(R.string.keep_lists_no)) }
        }
    }
}

/** One country (its categories as choices) or one category (its countries as choices). */
@Composable
private fun TvPlacePage(place: String, onBack: () -> Unit, onSearch: () -> Unit, onFilter: () -> Unit, onSettings: () -> Unit, onMore: (TvChannel, Boolean) -> Unit, onPlay: (TvChannel, List<TvChannel>) -> Unit) {
    val c = LocalContext.current.container
    val prefs by c.tvChannels.prefs.collectAsStateWithLifecycle(); val st by c.tv.state.collectAsStateWithLifecycle()
    val b = rememberBrowse(); val nowNext = rememberNowNext(); val now = rememberNow(); val own = prefs.groupNames
    val isCountry = place.startsWith("c:"); val key = place.substring(2)
    var chosen by rememberSaveable(place) { mutableStateOf<String?>(null) }
    var sub by rememberSaveable(place) { mutableStateOf<String?>(null) }
    val here = remember(b, place) { (if (isCountry) b.countries else b.categories).firstOrNull { it.key == key } }
    val choices = here?.inside.orEmpty(); val pick = chosen?.takeIf { x -> choices.any { it.key == x } }
    val country = if (isCountry) key else pick; val category = if (isCountry) pick else key
    val sporty = category == TvBrowse.SPORTS; val sports = rememberSports(sporty)
    val subs = remember(b, country, category, sports) { b.subs(country, category, sports) }; val part = sub?.takeIf { x -> subs.any { it.key == x } }
    val list = remember(b, country, category, part, sports) { b.list(country, category, part, sports) }
    val sport = part?.takeIf { sporty && it in com.israeliradio.app.tv.Sports.KINDS }
    val state = rememberLazyListState(); val cards = cardColumns()
    // Another choice starts at its top; coming back from watching doesn't.
    var shownFor by rememberSaveable(place) { mutableStateOf("$pick|$part") }
    LaunchedEffect(pick, part) { val k = "$pick|$part"; if (shownFor != k) { shownFor = k; state.scrollToItem(0) } }
    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(if (isCountry) placeName(key) else categoryName(key, own), onBack) {
            IconButton(onClick = onSearch) { Icon(painterResource(R.drawable.ic_search), stringResource(R.string.search_tv)) }
            WordButton(stringResource(R.string.tv_settings), R.drawable.ic_settings, onSettings)
        }
        // What to show: the language first, then the categories (or countries), each with how many there are.
        ChipRow(if (choices.size > 1) listOf(null to stringResource(R.string.all) + " " + (here?.count ?: 0)) + choices.map { it.key to (if (isCountry) categoryName(it.key, own) else placeChip(it.key)) + " " + it.count } else emptyList(), pick, first = { FilterButton(onClick = onFilter) }) { chosen = it; sub = null }
        if (subs.isNotEmpty()) ChipRow(listOf(null to (if (sporty) stringResource(R.string.all_sports) else stringResource(R.string.all_of_fmt, categoryName(category.orEmpty(), own)))) + subs.map { it.key to subName(it.key) + " " + it.count }, part) { sub = it }
        if (list.isEmpty()) { NothingLeft(b.unknownPicture); return@Column }
        if (b.unknownPicture > 0) UnknownPicture(b.unknownPicture)
        if (sport == null) HoldHint()
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
            // One sport: what is on now, what comes, and the channels of which only the name says it.
            if (sport != null) {
                item(key = "how") { Text(stringResource(R.string.sport_how), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) }
                val shows = list.associate { it.id to sports.first(it.id, sport, now) }
                val groups = list.groupBy { val p = shows[it.id]; if (p == null) R.string.sport_by_name else if (p.start <= now) R.string.sport_on_now else R.string.sport_next_day }
                for (t in listOf(R.string.sport_on_now, R.string.sport_next_day, R.string.sport_by_name)) { val l = groups[t] ?: continue
                    item(key = "h:$t", contentType = "head") { Text(stringResource(t), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 4.dp).semantics { heading() }) }
                    channelRows(l, st.channel?.id, nowNext, now, prefs.favorites, onMore, soon = { ch -> shows[ch.id]?.takeIf { it.start > now } }) { onPlay(it, list) }
                }
                return@LazyColumn
            }
            // A category lists its channels country by country.
            if (!isCountry && country == null && choices.size > 1) {
                val groups = list.groupBy { TvBrowse.countryOf(it) }
                for (p in choices) { val l = groups[p.key] ?: continue
                    item(key = "h:" + p.key, contentType = "head") { Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) { Flag(p.key, Modifier.padding(end = 8.dp), 18.dp); Text(placeName(p.key), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f)); Text(l.size.toString(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
                    channelRows(l, st.channel?.id, nowNext, now, prefs.favorites, onMore, cards) { onPlay(it, list) }
                }
            } else channelRows(list, st.channel?.id, nowNext, now, prefs.favorites, onMore, cards) { onPlay(it, list) }
        }
    }
}

@Composable
private fun ChipRow(options: List<Pair<String?, String>>, selected: String?, first: (@Composable () -> Unit)? = null, onSelect: (String?) -> Unit) {
    val state = rememberLazyListState((options.indexOfFirst { it.first == selected } - 1).coerceAtLeast(0))
    LazyRow(Modifier.fillMaxWidth().padding(vertical = 4.dp), state, contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (first != null) item(key = "\u0001first") { first() }; items(options, key = { it.first ?: "\u0001*" }) { (k, t) -> Pill(t, k == selected) { onSelect(k) } } }
}

/** Rows have no "…": this says how to get to a channel's menu, until it is closed or was done once. */
@Composable
private fun HoldHint() {
    val on by HoldHints.on(LocalContext.current).collectAsStateWithLifecycle(); val ctx = LocalContext.current
    if (!on) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.hold_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
        IconButton(onClick = { HoldHints.done(ctx) }) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close)) }
    }
}

internal object HoldHints {
    private var state: kotlinx.coroutines.flow.MutableStateFlow<Boolean>? = null
    private fun store(ctx: android.content.Context) = ctx.applicationContext.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
    fun on(ctx: android.content.Context) = state ?: kotlinx.coroutines.flow.MutableStateFlow(!store(ctx).getBoolean("hold_hint_done", false)).also { state = it }
    fun done(ctx: android.content.Context) { if (on(ctx).value) { on(ctx).value = false; store(ctx).edit().putBoolean("hold_hint_done", true).apply() } }
}

/** Search over channels and programmes; inside a country or a category only there. */
@Composable
private fun TvSearchPage(place: String, onClose: () -> Unit, onFilter: () -> Unit, onPlace: (String) -> Unit, onMore: (TvChannel, Boolean) -> Unit, onNow: () -> Unit, onPlay: (TvChannel, List<TvChannel>) -> Unit) {
    val c = LocalContext.current.container
    val prefs by c.tvChannels.prefs.collectAsStateWithLifecycle(); val st by c.tv.state.collectAsStateWithLifecycle()
    var q by rememberSaveable { mutableStateOf("") }
    val b = rememberBrowse(); val nowNext = rememberNowNext(); val now = rememberNow()
    val channels = remember(b, place) { when { place.startsWith("c:") -> b.list(place.substring(2), null); place.startsWith("k:") -> b.list(null, place.substring(2)); else -> b.shown } }
    val byId = remember(channels) { channels.associateBy { it.id } }
    val found by produceState(emptyList<TvChannel>(), q, channels) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { TvBrowse.search(channels, q) } }
    // A country or a category of that name: one press opens it.
    val own = prefs.groupNames; val t = q.trim(); val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val places = if (place.isNotEmpty() || t.length < 2) emptyList() else b.countries.filter { p -> p.key.length == 2 && (countryName(p.key, locale).contains(t, true) || countryName(p.key, java.util.Locale.ENGLISH).contains(t, true)) }.take(4).map { it to true } + b.categories.map { it to categoryName(it.key, own) }.filter { it.first.key.isNotEmpty() && it.second.contains(t, true) }.take(3).map { it.first to false }
    var looked by remember { mutableStateOf("") }
    val programs by produceState(emptyList<TvProgram>(), q, byId) { val r = if (q.trim().length < 2) emptyList() else { delay(250); runCatching { c.tvGuide.search(q.trim(), 120) }.getOrDefault(emptyList()).filter { it.channel in byId }.take(60) }; ensureActive(); value = r; looked = q }
    var detail by remember { mutableStateOf<TvProgram?>(null) }
    val where = if (place.startsWith("c:")) placeName(place.substring(2)) else if (place.startsWith("k:")) categoryName(place.substring(2), prefs.groupNames) else null
    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(if (where != null) stringResource(R.string.search_in_fmt, where) else stringResource(R.string.search_word), onClose) { if (prefs.filter.active) FilterButton(Modifier.padding(end = 12.dp), onFilter) }
        if (place.isEmpty()) PillSwitch(listOf(stringResource(R.string.search_every), stringResource(R.string.tvnow_title)), 0, Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp)) { if (it == 1) onNow() }
        SearchField(q, { q = it }, stringResource(R.string.search_tv), Modifier.padding(horizontal = 20.dp))
        if (q.trim().length >= 2 && looked == q && found.isEmpty() && programs.isEmpty() && places.isEmpty()) { if (prefs.filter.active) NothingLeft() else MessageBox(stringResource(R.string.nothing_found)) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
            items(places, key = { (p, country) -> (if (country) "c:" else "k:") + p.key }) { (p, country) -> PlaceRow(p, country, own) { onPlace((if (country) "c:" else "k:") + p.key) } }
            if (found.isNotEmpty()) item(key = "hold") { HoldHint() }
            channelRows(found, st.channel?.id, nowNext, now, prefs.favorites, onMore) { onPlay(it, found) }
            itemsIndexed(programs, key = { _, p -> "p:${p.channel}:${p.start}" }) { _, p -> byId[p.channel]?.let { ch -> ProgramRow(p, ch, now) { if (p.on(now)) onPlay(ch, channels) else detail = p } } }
        }
    }
    // Something later on: its details first, never the channel by surprise.
    detail?.let { p -> byId[p.channel]?.let { ch -> ProgramSheet(GuideItem(p.channel, p.start, p.end, p.title, p.text), ch.displayName(isHebrew()), java.time.ZoneId.systemDefault(), now, onPlay = { detail = null; onPlay(ch, channels) }) { detail = null } } }
}

@Composable
internal fun ProgramRow(p: TvProgram, ch: TvChannel, now: Long, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        ChannelLogo(ch, 40.dp); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(p.title, style = MaterialTheme.typography.bodyLarge.byContent(), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val day = java.time.Instant.ofEpochMilli(p.start).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            Text(own(ch.displayName(isHebrew())) + ", " + (if (p.on(now)) stringResource(R.string.on_now) else dayName(day) + " " + clockTime(p.start)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Which channels to show: languages, a schedule, an answer in the last check. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilterSheet(place: Boolean = true, onClose: () -> Unit) {
    TvSheet(onClose) { FilterBody(place, onClose) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterBody(place: Boolean, onClose: () -> Unit) {
    val c = LocalContext.current.container; val repo = c.tvChannels
    val prefs by repo.prefs.collectAsStateWithLifecycle(); val channels by repo.channels.collectAsStateWithLifecycle(); val covered by c.tvGuide.covered.collectAsStateWithLifecycle()
    val f = prefs.filter; val first = if (isHebrew()) "he" else null
    fun set(x: TvFilter) = repo.edit { it.copy(filter = x) }
    val every = rememberBrowse(false); val sports = rememberSports(!place && prefs.guideCategory == TvBrowse.SPORTS)
    val languages = remember(channels, first) { TvBrowse.languages(channels, first) }; var allLanguages by rememberSaveable { mutableStateOf(false) }
    val picture by repo.picture.collectAsStateWithLifecycle()
    // (Counted away from the screen's own work: a list can hold thousands. Until it is done, the last number stays.)
    val count by produceState<Pair<Int, Int>?>(null, channels, f, covered, prefs.silent, prefs.guideCountry, prefs.guideCategory, prefs.guideSport, sports, place, picture) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { val b = TvBrowse(channels, f, covered, prefs.silent, picture); (if (place) b.shown.size else b.list(prefs.guideCountry, prefs.guideCategory, prefs.guideSport, sports).size) to b.unknownPicture }
    }
    val n = count?.first ?: channels.size
    val kinds = remember(every, sports, prefs.guideCountry, prefs.guideCategory) { if (prefs.guideCategory != TvBrowse.SPORTS) emptyList() else every.subs(prefs.guideCountry, TvBrowse.SPORTS, sports) }
    var asking by rememberSaveable { mutableStateOf(false) }
    // The button with the number stays in sight; the choices scroll above it.
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) { Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
        Text(stringResource(R.string.filter_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        // The guide has no pages for countries and categories: they are chosen here.
        if (!place) {
            Heading(R.string.country_word)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(stringResource(R.string.all_countries), prefs.guideCountry == null, min = 44.dp) { repo.edit { it.copy(guideCountry = null) } }
                val near = every.countries.take(if (every.countries.size > MANY_COUNTRIES) 6 else MANY_COUNTRIES)
                for (p in near + every.countries.filter { it.key == prefs.guideCountry && it !in near }) Pill(placeChip(p.key), prefs.guideCountry == p.key, min = 44.dp) { repo.edit { it.copy(guideCountry = p.key) } }
                if (every.countries.size > near.size) Pill(stringResource(R.string.more_countries), false, icon = R.drawable.ic_search, min = 44.dp) { asking = true }
            }
            Heading(R.string.category_word)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(stringResource(R.string.all_categories), prefs.guideCategory == null, min = 44.dp) { repo.edit { it.copy(guideCategory = null, guideSport = null) } }
                for (p in every.categories) Pill(categoryName(p.key, prefs.groupNames), prefs.guideCategory == p.key, min = 44.dp) { repo.edit { it.copy(guideCategory = p.key, guideSport = null) } }
            }
            if (kinds.isNotEmpty()) {
                Heading(R.string.sport_word)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(stringResource(R.string.all_sports), prefs.guideSport == null, min = 44.dp) { repo.edit { it.copy(guideSport = null) } }
                    for (p in kinds) Pill(subName(p.key) + " " + p.count, prefs.guideSport == p.key, min = 44.dp) { repo.edit { it.copy(guideSport = p.key) } }
                }
            }
        }
        // (Only where the two times differ.)
        if (!place && timesDiffer()) {
            Heading(R.string.clock_word)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(stringResource(R.string.your_time), !prefs.israelTime, min = 44.dp) { repo.edit { it.copy(israelTime = false) } }
                Pill(stringResource(R.string.israel_time), prefs.israelTime, min = 44.dp) { repo.edit { it.copy(israelTime = true) } }
            }
        }
        Heading(R.string.language_word)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(stringResource(R.string.any_word), f.languages.isEmpty(), if (place) Modifier.boxFirst() else Modifier, min = 44.dp) { set(f.copy(languages = emptySet())) }
            val few = if (allLanguages || languages.size <= 14) languages else languages.take(10) + languages.drop(10).filter { it in f.languages }
            for (l in few) Pill(languageName(l), l in f.languages, min = 44.dp) { set(f.copy(languages = if (l in f.languages) f.languages - l else f.languages + l)) }
            if (few.size < languages.size) Pill(stringResource(R.string.more_languages_fmt, languages.size - few.size), false, min = 44.dp) { allLanguages = true }
        }
        Heading(R.string.t_quality)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(stringResource(R.string.picture_any), f.picture == 0, min = 44.dp) { set(f.copy(picture = 0)) }
            for ((h, name) in listOf(com.israeliradio.app.tv.TvQuality.HD to R.string.picture_hd, com.israeliradio.app.tv.TvQuality.FULL_HD to R.string.picture_fhd, com.israeliradio.app.tv.TvQuality.UHD to R.string.picture_4k)) Pill(stringResource(name), f.picture == h, min = 44.dp) { set(f.copy(picture = h)) }
        }
        Text(if (f.picture > 0 && (count?.second ?: 0) > 0) pluralStringResource(R.plurals.picture_unknown_n, count!!.second, count!!.second) else stringResource(R.string.picture_filter_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        Box(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 4.dp).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f)))
        SwitchLine(stringResource(R.string.filter_scheduled), stringResource(R.string.filter_scheduled_desc), f.scheduled) { set(f.copy(scheduled = it)) }
        SwitchLine(stringResource(R.string.filter_answering), if (prefs.checkedAt > 0) stringResource(R.string.filter_answering_fmt, clockTime(prefs.checkedAt)) else stringResource(R.string.filter_not_checked), f.answering, prefs.checkedAt > 0) { set(f.copy(answering = it)) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(onClick = { repo.edit { it.copy(filter = TvFilter(), guideCountry = if (place) it.guideCountry else null, guideCategory = if (place) it.guideCategory else null, guideSport = if (place) it.guideSport else null) } }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text(stringResource(R.string.show_all_channels), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            Button(colors = mainButton(), onClick = onClose, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text(pluralStringResource(R.plurals.show_channels_n, n, n), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
    }
    if (asking) ChoiceDialog(stringResource(R.string.country_word), listOf(ChoiceOption<String?>(null, stringResource(R.string.all_countries))) + every.countries.map { ChoiceOption<String?>(it.key, placeChip(it.key) + " " + it.count) }, prefs.guideCountry, { asking = false }) { k -> repo.edit { it.copy(guideCountry = k) } }
}

@Composable
private fun Heading(text: Int) = Text(stringResource(text), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 18.dp, bottom = 10.dp))

@Composable
private fun SwitchLine(title: String, desc: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = onChange).heightIn(min = 60.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium); Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp)) }
        Spacer(Modifier.width(16.dp)); androidx.compose.material3.Switch(checked = on, onCheckedChange = null, enabled = enabled)
    }
}
/** Home's "On TV now": your favorite channels (or the ones watched lately) with what's on. */
@Composable
fun OnTvNow(onAll: () -> Unit, onPlay: (TvChannel, List<TvChannel>) -> Unit) {
    val repo = LocalContext.current.container.tvChannels
    val channels by repo.channels.collectAsStateWithLifecycle(); val prefs by repo.prefs.collectAsStateWithLifecycle()
    val nowNext = rememberNowNext(); val now = rememberNow()
    if (channels.isEmpty()) return
    val list = remember(channels, prefs.favorites, prefs.recent) { homeChannels(channels, prefs.favorites, prefs.recent) }
    RowHeader(stringResource(R.string.on_tv_now), action = stringResource(R.string.all_channels), onAction = onAll)
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(list, key = { it.id }) { ch -> TvCard(ch, nowNext[ch.id]?.first, now, 168.dp, calm = true) { onPlay(ch, list) } } }
}

/** Favorites, else what was watched lately, else the first ones. */
internal fun homeChannels(channels: List<TvChannel>, favorites: List<String>, recent: List<String>): List<TvChannel> {
    val byId = channels.associateBy { it.id }
    return favorites.mapNotNull { byId[it] }.ifEmpty { (recent.mapNotNull { byId[it] } + channels).distinctBy { it.id }.take(12) }
}
