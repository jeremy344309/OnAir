package com.israeliradio.app.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.Place
import com.israeliradio.app.tv.TvBrowse
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvProgram
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class BoxMode(val label: Int) { FAVORITES(R.string.tab_favorites), COUNTRY(R.string.by_country), CATEGORY(R.string.by_category), GUIDE(R.string.tab_guide) }

/** Where the remote is in the TV pages: kept above them, so Back from watching leads to the same channel. */
@Stable
class BoxPlace(mode: BoxMode? = null, first: String? = null, second: String? = null, channel: String? = null) {
    /** null: not chosen yet (favorites when there are any, else the last way of listing). */
    var mode by mutableStateOf(mode)
    /** The country (or category) and the category (or country) inside it. A part of a category goes behind it. */
    var first by mutableStateOf(first); var second by mutableStateOf(second)
    var channel by mutableStateOf(channel)
    /** The page itself shows the channel being watched: the menu needn't. */
    var showsPicture by mutableStateOf(false)
    companion object { val Saver = listSaver<BoxPlace, String?>(save = { listOf(it.mode?.name, it.first, it.second, it.channel) }, restore = { l -> BoxPlace(l[0]?.let { n -> BoxMode.entries.firstOrNull { it.name == n } }, l[1], l[2], l[3]) }) }
}
@Composable fun rememberBoxPlace(): BoxPlace = rememberSaveable(saver = BoxPlace.Saver) { BoxPlace() }

/** Between a category and a part of it in a key. (Names in a list can hold any ordinary sign: "24/7".) */
private const val PART = '\u001F'
/** Every country, or every category. */
private const val ALL = "\u0001*"
/** Categories with their parts under them: "sports", then its "Soccer". */
private fun withParts(b: TvBrowse, country: String?, places: List<Place>, sports: com.israeliradio.app.tv.SportShows): List<Place> = places.flatMap { p -> listOf(p) + b.subs(country, p.key, sports).map { Place(p.key + PART + it.key, it.count) } }
private fun listOf3(b: TvBrowse, country: String?, category: String?, sports: com.israeliradio.app.tv.SportShows): List<TvChannel> = b.list(country, category?.substringBefore(PART), category?.substringAfter(PART, "")?.ifEmpty { null }, sports)

/** The TV section: how to list the channels on top, then country, category and channels beside each other (or the guide). */
@Composable
fun BoxTvSection(place: BoxPlace, onWatch: (TvChannel, List<TvChannel>) -> Unit) {
    val c = LocalContext.current.container; val repo = c.tvChannels
    val all by repo.all.collectAsStateWithLifecycle(); val channels by repo.channels.collectAsStateWithLifecycle(); val prefs by repo.prefs.collectAsStateWithLifecycle()
    var hold by remember { mutableStateOf<TvChannel?>(null) }; var filtering by remember { mutableStateOf(false) }
    val lists by repo.lists.collectAsStateWithLifecycle(); val loaded by repo.loaded.collectAsStateWithLifecycle()
    if (all.isEmpty() && (!loaded || lists.isNotEmpty())) { LoadingBox(); return }
    if (all.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(48.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.ic_tv), null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
            val lost by repo.lost.collectAsStateWithLifecycle(); if (lost) Text(stringResource(R.string.lists_lost), style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
            Text(stringResource(R.string.tv_empty), style = MaterialTheme.typography.titleLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(vertical = 20.dp))
            AddListButtons()
            Column(Modifier.padding(top = 16.dp)) { WebChip() }
        }
        return
    }
    val favorites = remember(channels, prefs.favorites) { val m = channels.associateBy { it.id }; prefs.favorites.mapNotNull { m[it] } }
    val mode = place.mode ?: if (favorites.isNotEmpty()) BoxMode.FAVORITES else if (prefs.byCategory) BoxMode.CATEGORY else BoxMode.COUNTRY
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.tab_tv), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 12.dp))
            for (m in BoxMode.entries) BoxChip(stringResource(m.label), m == mode) { place.mode = m; if (m == BoxMode.COUNTRY || m == BoxMode.CATEGORY) { if (m != mode) { place.first = null; place.second = null }; repo.edit { it.copy(byCategory = m == BoxMode.CATEGORY) } } }
            BoxChip(filterText(prefs.filter), prefs.filter.active) { filtering = true }
            WebChip()
        }
        when (mode) {
            BoxMode.GUIDE -> { val b = rememberBrowse(); BoxGuide(tv = true, compact = false, channels = b.shown, onTv = { place.channel = it.id; onWatch(it, b.shown) }, onRadio = {}, onHold = { hold = it }) }
            BoxMode.FAVORITES -> BoxFavorites(place, favorites, { hold = it }) { onWatch(it, favorites) }
            else -> if (rememberBrowse().channels.isEmpty() && channels.isNotEmpty()) LoadingBox() else BoxColumns(place, mode == BoxMode.CATEGORY, onHold = { hold = it }, onPlay = onWatch)
        }
    }
    hold?.let { BoxChannelMenu(it, mode == BoxMode.FAVORITES) { hold = null } }
    if (filtering) FilterSheet(place = true) { filtering = false }
}

/** Country, category, channels (or category, country, channels). Left and right go from one to the next. */
@Composable
internal fun BoxColumns(place: BoxPlace, byCategory: Boolean, modifier: Modifier = Modifier, compact: Boolean = false, onHold: (TvChannel) -> Unit, onPlay: (TvChannel, List<TvChannel>) -> Unit) {
    val c = LocalContext.current.container
    val prefs by c.tvChannels.prefs.collectAsStateWithLifecycle(); val st by c.tv.state.collectAsStateWithLifecycle()
    val b = rememberBrowse(); val own = prefs.groupNames; val live = rememberSports(true)
    // (Numbers and rows that change every other minute would move under the remote: they are renewed now and then.)
    var sports by remember { mutableStateOf(live) }; if (live.at - sports.at > 10 * 60_000L) sports = live
    val watched = st.channel?.id ?: place.channel ?: prefs.last
    // Everything first, then each country (or category) by itself.
    val firsts = remember(b, byCategory, sports) { (if (byCategory) withParts(b, null, b.categories, sports) else b.countries).let { l -> if (l.size > 1) listOf(Place(ALL, b.shown.size)) + l else l } }
    // Opens where the channel being watched (or stood on last) is.
    val start = remember(b, byCategory) { b.shown.firstOrNull { it.id == watched }?.let { if (byCategory) TvBrowse.categoryOf(it) else TvBrowse.countryOf(it) } }
    val first = place.first?.takeIf { x -> firsts.any { it.key == x } } ?: start ?: firsts.firstOrNull()?.key
    val inside = remember(b, first, byCategory, sports) {
        if (first == ALL) return@remember if (byCategory) b.countries else withParts(b, null, b.categories, sports)
        val p = firsts.firstOrNull { it.key == first?.substringBefore(PART) } ?: return@remember emptyList<Place>()
        if (byCategory) { val l = listOf3(b, null, first, sports); if (PART in first!!) l.groupBy { TvBrowse.countryOf(it) }.map { (k, v) -> Place(k, v.size) } else p.inside } else withParts(b, first, p.inside, sports)
    }
    val second = place.second?.takeIf { x -> inside.any { it.key == x } }
    val list = remember(b, first, second, byCategory, sports) { val x = first?.takeIf { it != ALL }; if (byCategory) listOf3(b, second, x, sports) else listOf3(b, x, second, sports) }
    val sport = (if (byCategory) first else second)?.substringAfter(PART, "")?.takeIf { it in com.israeliradio.app.tv.Sports.KINDS }
    if (firsts.isEmpty()) { Column { MessageBox(stringResource(R.string.filter_nothing)); if (b.unknownPicture > 0) UnknownPicture(b.unknownPicture) }; return }
    val channelFocus = remember { FocusRequester() }; val listFocus = remember { FocusRequester() }; val placeFocus = remember { FocusRequester() }; val insideFocus = remember { FocusRequester() }
    var ready by remember { mutableStateOf(false) }
    val state = remember(first, second, byCategory) { LazyListState((list.indexOfFirst { it.id == watched } - 1).coerceAtLeast(0)) }
    val firstState = remember(byCategory) { LazyListState((firsts.indexOfFirst { it.key == first } - 3).coerceAtLeast(0)) }
    // The first time: on the channel you were on, else on the first country.
    LaunchedEffect(Unit) { val there = list.any { it.id == watched }; repeat(10) { delay(70); if (runCatching { (if (there) channelFocus else placeFocus).requestFocus() }.getOrDefault(false)) { ready = true; return@LaunchedEffect } }; ready = true }
    // Hiding a channel takes its row away: the remote goes back to the list, not to nowhere.
    val count = list.size; var before by remember(first, second) { mutableIntStateOf(count) }
    val scope = rememberCoroutineScope(); var inChannels by remember { mutableStateOf(false) }
    LaunchedEffect(count) { if (ready && inChannels && count < before) { delay(120); runCatching { listFocus.requestFocus() } }; before = count }
    Row(modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.width(if (compact) 146.dp else 192.dp)) {
            ColumnTitle(if (byCategory) R.string.category_word else R.string.country_word)
            LazyColumn(Modifier.fillMaxHeight().focusRestorer(placeFocus).focusGroup(), firstState, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(firsts, key = { it.key }) { p -> BoxPlaceRow(p, byCategory, own, p.key == first, all = if (byCategory) R.string.all_categories else R.string.all_countries, modifier = Modifier.then(if (p.key == first) Modifier.focusRequester(placeFocus) else Modifier), onFocus = { if (ready && place.first != p.key) { place.first = p.key; place.second = null } }) { runCatching { listFocus.requestFocus() } } }
            }
        }
        if (inside.size > 1 || !compact) Column(Modifier.width(if (compact) 152.dp else 164.dp)) {
            ColumnTitle(if (byCategory) R.string.country_word else R.string.category_word)
            LazyColumn(Modifier.fillMaxHeight().focusRestorer(insideFocus).focusGroup(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                item(key = ALL) { BoxPlaceRow(Place(ALL, list.size.takeIf { second == null } ?: inside.filter { PART !in it.key }.sumOf { it.count }), !byCategory, own, second == null, if (second == null) Modifier.focusRequester(insideFocus) else Modifier, onFocus = { if (ready) place.second = null }) { runCatching { listFocus.requestFocus() } } }
                items(inside, key = { it.key }) { p -> BoxPlaceRow(p, !byCategory, own, p.key == second, if (p.key == second) Modifier.focusRequester(insideFocus) else Modifier, onFocus = { if (ready) place.second = p.key }) { runCatching { listFocus.requestFocus() } } }
            }
        }
        Column(Modifier.weight(1f).onFocusChanged { if (it.hasFocus) inChannels = true else scope.launch { delay(400); inChannels = false } }) {
            Row(Modifier.fillMaxWidth()) { ColumnTitle(R.string.channels_word); if (!compact) { Spacer(Modifier.weight(1f)); Text(stringResource(R.string.box_hint_list), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(end = 8.dp)) } }
            BoxChannelColumn(list, state, watched, channelFocus, Modifier.focusRequester(listFocus), pictures = !compact, soon = { ch, now -> sport?.let { sports.first(ch.id, it, now) }?.takeIf { it.start > now } }, onStand = { place.channel = it.id }, onHold = onHold) { ch -> place.channel = ch.id; if (place.first == null) place.first = first; onPlay(ch, list) }
        }
    }
}

@Composable
private fun ColumnTitle(text: Int) = Text(stringResource(text), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(start = 12.dp, bottom = 5.dp))

@Composable
private fun BoxPlaceRow(p: Place, category: Boolean, own: Map<String, String>, selected: Boolean, modifier: Modifier = Modifier, all: Int = R.string.all, onFocus: () -> Unit, onClick: () -> Unit) {
    val part = p.key.substringAfter(PART, "")
    BoxCard(onClick, modifier.fillMaxWidth(), selected = selected, plain = true, shape = RoundedCornerShape(12.dp), onFocus = onFocus) {
        Row(Modifier.padding(start = if (part.isEmpty()) 12.dp else 24.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!category && p.key != ALL && part.isEmpty()) Flag(p.key, Modifier.padding(end = 9.dp), 18.dp)
            Text(if (p.key == ALL) stringResource(all) else if (part.isNotEmpty()) subName(part) else if (category) categoryName(p.key, own) else placeName(p.key), style = MaterialTheme.typography.titleSmall, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(p.count.toString(), style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/** The channels: one on each line, with its picture. The line with [target] is where the remote comes in. */
@Composable
internal fun BoxChannelColumn(list: List<TvChannel>, state: LazyListState, target: String?, targetFocus: FocusRequester, modifier: Modifier = Modifier, pictures: Boolean = true, soon: (TvChannel, Long) -> TvProgram? = { _, _ -> null }, onStand: (TvChannel) -> Unit, onHold: (TvChannel) -> Unit, onPlay: (TvChannel) -> Unit) {
    val c = LocalContext.current.container
    val prefs by c.tvChannels.prefs.collectAsStateWithLifecycle(); val st by c.tv.state.collectAsStateWithLifecycle()
    val nowNext = rememberNowNext(); val now = rememberNow()
    if (list.isEmpty()) { MessageBox(stringResource(R.string.filter_nothing)); return }
    val at = target?.takeIf { x -> list.any { it.id == x } } ?: list[0].id
    LazyColumn(modifier.fillMaxHeight().focusRestorer(targetFocus).focusGroup(), state, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(list, key = { it.id }) { ch ->
            BoxCard({ onPlay(ch) }, Modifier.fillMaxWidth().then(if (ch.id == at) Modifier.focusRequester(targetFocus) else Modifier), onHold = { onHold(ch) }, selected = ch.id == st.channel?.id, plain = true, onFocus = { onStand(ch) }) { focused ->
                BoxChannelLine(ch, nowNext[ch.id]?.first, now, ch.id in prefs.favorites, focused, pictures, soon(ch, now))
            }
        }
    }
}

@Composable
private fun BoxChannelLine(ch: TvChannel, p: TvProgram?, now: Long, favorite: Boolean, focused: Boolean, picture: Boolean, soon: TvProgram? = null) {
    val fg = LocalContentColor.current; val name = ch.displayName(isHebrew())
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        ChannelLogo(ch, 46.dp); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ch.number?.let { Text(it.toString(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = fg.copy(alpha = .75f), maxLines = 1, modifier = Modifier.padding(end = 8.dp)) }
                Text(name, style = MaterialTheme.typography.labelLarge.byContent(), fontWeight = FontWeight.Bold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                QualityTag(ch.id, Modifier.padding(start = 7.dp), fg.copy(alpha = .85f))
                if (favorite) Icon(painterResource(R.drawable.ic_star), stringResource(R.string.in_favorites_station), Modifier.padding(start = 6.dp).size(14.dp))
            }
            Text(soon?.let { soonText(it) } ?: p?.title ?: stringResource(R.string.no_schedule_short), style = MaterialTheme.typography.titleSmall.byContent(), fontWeight = if (p != null || soon != null) FontWeight.Medium else FontWeight.Normal, maxLines = if (soon != null) 2 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
            if (p != null && soon == null) Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                ProgressLine(p.progress(now), Modifier.weight(1f), color = if (focused) fg else MaterialTheme.colorScheme.primary, track = fg.copy(alpha = .25f)); Spacer(Modifier.width(10.dp))
                Text(minutesLeft(p, now), style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = .85f), maxLines = 1)
            }
        }
        if (picture) { Spacer(Modifier.width(12.dp)); ChannelPicture(ch, Modifier.size(100.dp, 56.dp), quiet = true) }
    }
}

/** Your favorites, and beside them what the one the remote is on shows now and next. */
@Composable
private fun BoxFavorites(place: BoxPlace, list: List<TvChannel>, onHold: (TvChannel) -> Unit, onPlay: (TvChannel) -> Unit) {
    val c = LocalContext.current.container
    val st by c.tv.state.collectAsStateWithLifecycle()
    if (list.isEmpty()) { MessageBox(stringResource(R.string.box_no_favorites)); return }
    val target = st.channel?.id ?: place.channel; val focus = remember { FocusRequester() }
    val state = remember { LazyListState((list.indexOfFirst { it.id == target } - 1).coerceAtLeast(0)) }
    var stand by remember { mutableStateOf<TvChannel?>(null) }
    androidx.compose.runtime.DisposableEffect(Unit) { place.showsPicture = true; onDispose { place.showsPicture = false } }
    LaunchedEffect(Unit) { repeat(10) { delay(70); if (runCatching { focus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
    // A favorite taken away takes its row along: the remote goes back to the list.
    val listFocus = remember { FocusRequester() }; val count = list.size; var before by remember { mutableIntStateOf(count) }
    LaunchedEffect(count) { if (count < before) { delay(120); runCatching { listFocus.requestFocus() } }; before = count }
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(.62f)) { BoxChannelColumn(list, state, target, focus, Modifier.focusRequester(listFocus), onStand = { stand = it; place.channel = it.id }, onHold = onHold, onPlay = onPlay) }
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(.38f).fillMaxHeight()) {
            if (st.channel != null) { TvPicture(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)), forceFit = true); Spacer(Modifier.height(12.dp)) }
            (stand ?: st.channel)?.let { BoxDetails(it, short = st.channel != null) }
        }
    }
}

@Composable
private fun BoxDetails(ch: TvChannel, short: Boolean) {
    val c = LocalContext.current.container
    val version by c.tvGuide.version.collectAsStateWithLifecycle(); val now = rememberNow()
    val list by produceState(emptyList<TvProgram>(), ch.id, version) { delay(180); val t = System.currentTimeMillis(); value = runCatching { c.tvGuide.programs(t, t + 14 * 3600_000L, listOf(ch.id))[ch.id] }.getOrNull().orEmpty() }
    val on = list.firstOrNull { it.on(now) }
    Text(on?.title ?: ch.displayName(isHebrew()), style = MaterialTheme.typography.titleLarge.byContent(), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    on?.let { Text(ltr(clockTime(it.start) + " – " + clockTime(it.end)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    on?.text?.let { Text(it, style = MaterialTheme.typography.bodyMedium.byContent(), maxLines = if (short) 3 else 7, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp)) }
    Spacer(Modifier.height(10.dp))
    for (p in list.filter { it.start > now }.take(4)) Row(Modifier.padding(vertical = 3.dp)) {
        Text(clockTime(p.start), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(min = 62.dp)); Spacer(Modifier.width(8.dp))
        Text(p.title, style = MaterialTheme.typography.bodyMedium.besideTime(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.box_hint_list), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
