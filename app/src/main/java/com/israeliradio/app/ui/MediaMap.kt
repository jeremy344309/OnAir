package com.israeliradio.app.ui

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.data.GENRES
import com.israeliradio.app.data.MapFilter
import com.israeliradio.app.data.MapFilter.Show
import com.israeliradio.app.data.MapKind
import com.israeliradio.app.data.MapPicks
import com.israeliradio.app.data.MapSort
import com.israeliradio.app.data.Station
import com.israeliradio.app.tv.TvBrowse
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvPlaces
import com.israeliradio.app.tv.TvQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val FilterSaver = Saver<MapFilter, String>({ kotlinx.serialization.json.Json.encodeToString(MapFilter.serializer(), it) }, { runCatching { kotlinx.serialization.json.Json.decodeFromString(MapFilter.serializer(), it) }.getOrNull() })

/** What the filter leaves, worked out away from the screen's own thread. */
private class MapShown(val radio: MapPicks<List<Station>>, val tv: MapPicks<Map<String, List<TvChannel>>>) {
    val channels = tv.fit.values.sumOf { it.size }
}

/**
 * One map of the world for radio and TV. A station stands where it broadcasts from: a circle with a number is several close together.
 * A channel list only says the country, so each country has one flag with the number of its channels; a tap lists them.
 */
@Composable
fun MediaMapScreen(vm: PlayerViewModel, player: PlayerUi, favoriteIds: Set<String>) {
    val hebrew = isHebrew(); val ctx = LocalContext.current; val c = ctx.container
    // If the app died while the map was open last time, ask before loading it again.
    var askFirst by remember { mutableStateOf(MapMarker.crashedLastTime(ctx)) }
    if (askFirst) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { MessageBox(stringResource(R.string.map_crashed_before), onRetry = { askFirst = false }) }; return }

    val tvOn by c.user.tvTab.collectAsStateWithLifecycle(); val channels by c.tvChannels.channels.collectAsStateWithLifecycle(); val picture by c.tvChannels.picture.collectAsStateWithLifecycle()
    val withTv = tvOn && channels.isNotEmpty()
    var chosen by rememberSaveable(stateSaver = FilterSaver) { mutableStateOf(MapFilter()) }
    val f = if (withTv) chosen else chosen.showing(Show.RADIO)
    val (state, retry) = rememberLoad("geo") { vm.discover.geoStations() }
    val stations = (state as? Load.Ready)?.value.orEmpty()
    val tv = if (withTv) channels else emptyList()
    val shown by produceState<MapShown?>(null, stations, tv, picture, f) { value = withContext(Dispatchers.Default) { MapShown(MapSort.radio(stations, f), MapSort.tv(tv, picture, f)) } }

    val points by produceState<Map<String, Pair<Double, Double>>?>(null) { value = withContext(Dispatchers.IO) { runCatching { MapSort.points(ctx.assets.open("geo/labels.json").bufferedReader().use { it.readText() }) }.getOrDefault(emptyMap()) } }
    val locale = LocalConfiguration.current.locales[0]; val intl = stringResource(R.string.place_international); val other = stringResource(R.string.place_other)
    val flags = remember(shown, points, locale) { val p = points.orEmpty(); shown?.tv?.fit.orEmpty().mapNotNull { (k, l) -> p[k]?.let { (lon, lat) -> MapFlag(k, placeName(k, locale, intl, other), lon, lat, l.size) } } }
    // Made for the whole world, or a list that names no country: they stand nowhere, so they have a button.
    val nowhere = remember(shown, points) { if (points == null) emptyList() else shown?.tv?.fit.orEmpty().filterKeys { it !in points!! }.values.flatten() }

    val radio = shown?.radio?.fit.orEmpty(); val byId = remember(radio) { radio.associateBy { it.id } }
    var selected by remember { mutableStateOf<Station?>(null) }
    var stack by remember { mutableStateOf<List<Station>>(emptyList()) }
    var country by rememberSaveable { mutableStateOf<String?>(null) }
    var filtering by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        if (withTv) PillSwitch(listOf(stringResource(R.string.map_both), stringResource(R.string.map_radio), stringResource(R.string.map_tv)), f.show.ordinal, Modifier.padding(horizontal = 16.dp)) { i -> chosen = chosen.showing(Show.entries[i]); selected = null }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill(mapFilterText(f), f.choices > 0, icon = R.drawable.ic_filter) { filtering = true }
            // What the signs mean, in a line.
            if (withTv) Text(stringResource(when (f.show) { Show.BOTH -> R.string.map_signs_both; Show.RADIO -> R.string.map_signs_radio; Show.TV -> R.string.map_signs_tv }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            StationMap(radio, flags, hebrew, onPick = { id -> selected = byId[id] }, onFlag = { country = it; selected = null }, onEmpty = { selected = null }, onList = { ids -> stack = ids.mapNotNull { byId[it] }; selected = null })
            if (f.radio) when (state) {
                Load.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is Load.Error -> Box(Modifier.align(if (f.tv) Alignment.TopCenter else Alignment.Center)) { MessageBox(stringResource(R.string.load_error), onRetry = retry) }
                is Load.Ready -> Unit
            }
            if (selected == null) Column(Modifier.align(Alignment.BottomStart).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (nowhere.isNotEmpty()) Pill(stringResource(R.string.map_no_place_fmt, nowhere.size), false, icon = R.drawable.ic_public, min = 44.dp) { country = NOWHERE }
                shown?.let { s -> if (!f.radio || state is Load.Ready) Surface(shape = RoundedCornerShape(50), tonalElevation = 2.dp) { Text(countText(f, s), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) } }
            }
            selected?.let { st -> StationCard(st, vm, player, favoriteIds, Modifier.align(Alignment.BottomCenter)) }
        }
    }
    if (stack.isNotEmpty()) StationStackSheet(stack, favoriteIds, player.station?.id, onDismiss = { stack = emptyList() }, onPlay = { vm.play(it, stack) }, onToggleFavorite = { vm.toggleFavorite(it) })
    country?.let { k ->
        val l = if (k == NOWHERE) nowhere else shown?.tv?.fit?.get(k)
        if (l != null) CountryChannels(k, l, onClose = { country = null }) { ch -> country = null; c.tv.zapList = l.map { it.id }; if (c.tv.state.value.channel?.id != ch.id || c.tv.state.value.gaveUp) c.tv.play(ch) else c.tv.resume(); vm.openTv() }
    }
    if (filtering) MapFilterSheet(f, stations, tv, shown, onChange = { chosen = it }) { filtering = false }
}

private const val NOWHERE = "?"

@Composable
private fun countText(f: MapFilter, s: MapShown): String = listOfNotNull(
    if (f.radio) pluralStringResource(R.plurals.map_radio_n, s.radio.fit.size, s.radio.fit.size) else null,
    if (f.tv) pluralStringResource(R.plurals.map_tv_n, s.channels, s.channels) else null,
).joinToString(" • ")

/** The filter button's words: always what is being filtered. */
@Composable
private fun mapFilterText(f: MapFilter): String {
    val parts = listOfNotNull(MapKind.byId(f.kind)?.let { kindName(it) }) + f.languages.map { languageName(it) } +
        listOfNotNull(if (f.radio && f.sound > 0) stringResource(R.string.kbps_from_fmt, f.sound) else null, if (f.tv && f.picture > 0) stringResource(pictureName(f.picture)) else null)
    return if (parts.isEmpty()) stringResource(R.string.map_filter) else if (parts.size == 1) parts[0] else parts[0] + " +" + (parts.size - 1)
}

private fun pictureName(h: Int) = when (h) { TvQuality.UHD -> R.string.picture_4k; TvQuality.FULL_HD -> R.string.picture_fhd; TvQuality.HD -> R.string.picture_hd; else -> R.string.picture_any }

@Composable
private fun kindName(k: MapKind): String = k.tv?.let { categoryName(it) } ?: GENRES.firstOrNull { it.id == k.genres.first() }?.label(isHebrew()).orEmpty()

/** The station that was tapped. */
@Composable
private fun StationCard(st: Station, vm: PlayerViewModel, player: PlayerUi, favoriteIds: Set<String>, modifier: Modifier) {
    Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 3.dp, shadowElevation = 6.dp, modifier = modifier.fillMaxWidth().padding(12.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            StationLogo(st, 56.dp, corner = 12.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(st.displayName(isHebrew()), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stationSubtitle(st), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val fav = st.id in favoriteIds; val on = player.station?.id == st.id && player.wantsToPlay
            IconButton(onClick = { vm.toggleFavorite(st) }) { Icon(painterResource(if (fav) R.drawable.ic_star else R.drawable.ic_star_border), stringResource(if (fav) R.string.remove_favorite else R.string.add_favorite)) }
            FilledIconButton(onClick = { vm.play(st) }) { Icon(painterResource(if (on) R.drawable.ic_pause else R.drawable.ic_play), stringResource(if (on) R.string.pause else R.string.play)) }
        }
    }
}

/** The channels of the country whose flag was tapped, as the filter leaves them. */
@Composable
private fun CountryChannels(country: String, list: List<TvChannel>, onClose: () -> Unit, onPlay: (TvChannel) -> Unit) {
    val c = LocalContext.current.container; val nowNext = rememberNowNext(); val now = rememberNow()
    val prefs by c.tvChannels.prefs.collectAsStateWithLifecycle(); val st by c.tv.state.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf<TvChannel?>(null) }
    TvSheet(onClose) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Flag(if (country == NOWHERE) TvPlaces.INTERNATIONAL else country, Modifier.padding(end = 12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (country == NOWHERE) stringResource(R.string.map_no_place) else placeName(country), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(pluralStringResource(R.plurals.map_tv_n, list.size, list.size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(list, key = { it.id }, contentType = { "channel" }) { ch -> TvRow(ch, ch.id == st.channel?.id, nowNext[ch.id]?.first, now, ch.id in prefs.favorites, Modifier.padding(horizontal = 8.dp), onMore = { menu = ch }) { onPlay(ch) } }
        }
    }
    menu?.let { ch -> ChannelOptions(ch, false) { menu = null } }
}

/** Kind, language and quality; every heading says whether it is about radio, TV or both. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MapFilterSheet(f: MapFilter, stations: List<Station>, channels: List<TvChannel>, shown: MapShown?, onChange: (MapFilter) -> Unit, onClose: () -> Unit) {
    val first = if (isHebrew()) "he" else null
    val languages by produceState(emptyList<String>(), stations, channels, f.show, first) { value = withContext(Dispatchers.Default) { MapSort.languages(if (f.radio) stations else emptyList(), if (f.tv) channels else emptyList(), first) } }
    var all by rememberSaveable { mutableStateOf(false) }
    // (Only categories that something on this map belongs to.)
    val kinds by produceState(emptySet<String>(), stations, channels) { value = withContext(Dispatchers.Default) {
        val tags = stations.flatMapTo(HashSet()) { s -> s.tags.map { it.trim().lowercase() } }; val tv = channels.mapTo(HashSet()) { TvBrowse.categoryOf(it) }
        MapKind.of(Show.BOTH).filter { k -> k.tags.any { it in tags } || k.tv != null && k.tv in tv }.mapTo(HashSet()) { it.id }
    } }
    val both = f.radio && f.tv
    TvSheet(onClose) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.map_filter), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                @Composable fun kindRow(title: Int, l: List<MapKind>, any: Boolean) {
                    val there = l.filter { it.id in kinds || it.id == f.kind }; if (there.isEmpty() && !any) return
                    MapHeading(title)
                    Pills {
                        if (any) Pill(stringResource(R.string.all_categories), f.kind == null, min = 44.dp) { onChange(f.copy(kind = null)) }
                        for (k in there) Pill(kindName(k), f.kind == k.id, min = 44.dp) { onChange(f.copy(kind = if (f.kind == k.id) null else k.id)) }
                    }
                }
                kindRow(if (both) R.string.map_kind_shared else R.string.category_word, MapKind.SHARED.filter { f.tv || it.radio }, true)
                if (f.radio) kindRow(if (both) R.string.map_kind_radio else R.string.map_kind_music, MapKind.RADIO, false)
                if (f.tv) kindRow(if (both) R.string.map_kind_tv else R.string.map_kind_more, MapKind.TV, false)
                if (languages.isNotEmpty()) {
                    MapHeading(R.string.language_word)
                    Pills {
                        Pill(stringResource(R.string.any_word), f.languages.isEmpty(), min = 44.dp) { onChange(f.copy(languages = emptySet())) }
                        val few = if (all || languages.size <= 14) languages else languages.take(10) + languages.drop(10).filter { it in f.languages }
                        for (l in few) Pill(languageName(l), l in f.languages, min = 44.dp) { onChange(f.copy(languages = if (l in f.languages) f.languages - l else f.languages + l)) }
                        if (few.size < languages.size) Pill(stringResource(R.string.more_languages_fmt, languages.size - few.size), false, min = 44.dp) { all = true }
                    }
                }
                if (f.radio) {
                    MapHeading(R.string.map_sound)
                    Pills { for (k in listOf(0, 128, 192, 320)) Pill(if (k == 0) stringResource(R.string.picture_any) else if (k == 320) "320 kbps" else stringResource(R.string.kbps_from_fmt, k), f.sound == k, min = 44.dp) { onChange(f.copy(sound = k)) } }
                    val n = shown?.radio?.unknown ?: 0
                    MapNote(if (f.sound > 0 && n > 0) pluralStringResource(R.plurals.map_sound_unknown_n, n, n) else stringResource(R.string.map_sound_desc))
                }
                if (f.tv) {
                    MapHeading(R.string.map_picture)
                    Pills { for (h in listOf(0, TvQuality.HD, TvQuality.FULL_HD, TvQuality.UHD)) Pill(stringResource(pictureName(h)), f.picture == h, min = 44.dp) { onChange(f.copy(picture = h)) } }
                    val n = shown?.tv?.unknown ?: 0
                    MapNote(if (f.picture > 0 && n > 0) pluralStringResource(R.plurals.picture_unknown_n, n, n) else stringResource(R.string.picture_filter_desc))
                }
            }
            shown?.let { s -> Text(countText(f, s), style = MaterialTheme.typography.titleSmall, modifier = Modifier.fillMaxWidth().padding(top = 14.dp), textAlign = TextAlign.Center) }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = { onChange(MapFilter(show = f.show)) }, enabled = f.choices > 0, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text(stringResource(R.string.map_show_all), textAlign = TextAlign.Center) }
                Button(onClick = onClose, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text(stringResource(R.string.map_show), textAlign = TextAlign.Center) }
            }
        }
    }
}

@Composable
private fun MapHeading(text: Int) = Text(stringResource(text), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 18.dp, bottom = 10.dp))
@Composable
private fun MapNote(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Pills(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** Whether the map has TV channels on it too. */
@Composable
fun mapHasTv(): Boolean { val c = LocalContext.current.container; val on by c.user.tvTab.collectAsStateWithLifecycle(); val l by c.tvChannels.channels.collectAsStateWithLifecycle(); return on && l.isNotEmpty() }
