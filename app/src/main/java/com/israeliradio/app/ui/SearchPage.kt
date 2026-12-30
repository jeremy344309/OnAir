package com.israeliradio.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.TvBrowse
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvProgram
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/**
 * The one search of the app, the same from Home, Radio and TV: everything by name (stations, channels, programmes,
 * countries), which station plays a song now, or what is on TV now. The word stays when you go from one to another.
 * @param from the tab it was opened on ("radio", "tv"): what belongs to it comes first
 */
@Composable
fun SearchEverywhere(
    vm: PlayerViewModel, player: PlayerUi, favoriteIds: Set<String>, tvOn: Boolean, onPlayTv: (TvChannel, List<TvChannel>) -> Unit, from: String = "",
    onTvPlace: (String) -> Unit, onCountry: (String) -> Unit, onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var q by rememberSaveable { mutableStateOf("") }; var picked by rememberSaveable { mutableStateOf(0) }; val kind = if (picked == 2 && !tvOn) 0 else picked
    val field: @Composable (Int) -> Unit = { hint -> SearchField(q, { q = it }, stringResource(hint), Modifier.padding(horizontal = 20.dp).readyToWrite()) }
    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(stringResource(R.string.search_word), onBack)
        PillSwitch(listOfNotNull(stringResource(R.string.search_every), stringResource(R.string.search_song), if (tvOn) stringResource(R.string.tvnow_title) else null), kind, Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp)) { picked = it }
        when (kind) {
            1 -> SongsOnAirPage(vm, player, favoriteIds, q, field)
            2 -> TvNowPage(q, field, onPlayTv)
            else -> { field(R.string.box_search_hint); ByName(vm, player, favoriteIds, tvOn, q.trim(), from, onPlayTv, onTvPlace, onCountry) }
        }
    }
}

/** Everything with that name. */
@Composable
private fun ByName(vm: PlayerViewModel, player: PlayerUi, favoriteIds: Set<String>, tvOn: Boolean, word: String, from: String, onPlayTv: (TvChannel, List<TvChannel>) -> Unit, onTvPlace: (String) -> Unit, onCountry: (String) -> Unit) {
    val c = LocalContext.current.container; val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val channels by c.tvChannels.channels.collectAsStateWithLifecycle(); val prefs by c.tvChannels.prefs.collectAsStateWithLifecycle(); val st by c.tv.state.collectAsStateWithLifecycle()
    val byId = remember(channels) { channels.associateBy { it.id } }; val nowNext = rememberNowNext(); val now = rememberNow()
    val found = remember(word, channels, tvOn) { if (tvOn && word.length >= 2) TvBrowse.search(channels, word) else emptyList() }
    val programs by produceState(emptyList<TvProgram>(), word, byId, tvOn) { val r = if (!tvOn || word.length < 2) emptyList() else { delay(250); runCatching { c.tvGuide.search(word, 60) }.getOrDefault(emptyList()).filter { it.channel in byId }.take(20) }; ensureActive(); value = r }
    // (Stations come in as each of the directories answers.)
    var again by remember(word) { mutableStateOf(0) }
    val radio by produceState<com.israeliradio.app.data.StationDirectory.Found?>(null, word, again) { value = null; if (word.length < 2) return@produceState; delay(300); val u = vm.user.value; c.directory.searching(word, u.favorites + u.myStreams).collect { value = it } }
    val browse = rememberBrowse(false); val own = prefs.groupNames
    val countries = remember(word, locale) { if (word.length < 2) emptyList() else countriesNamed(word, locale) }
    val places = if (!tvOn || word.length < 2) emptyList() else browse.categories.filter { it.key.isNotEmpty() }.map { it.key to categoryName(it.key, own) }.filter { it.second.contains(word, true) }.take(3)
    var detail by remember { mutableStateOf<TvProgram?>(null) }; var menu by remember { mutableStateOf<TvChannel?>(null) }
    @Composable fun Head(t: Int) = Text(stringResource(t), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        val stations = radio?.stations.orEmpty()
        val tvRows = { if (found.isNotEmpty()) { item(key = "h2") { Head(R.string.tv_channels_word) }; items(found.take(30), key = { "c:" + it.id }) { ch -> TvRow(ch, ch.id == st.channel?.id, nowNext[ch.id]?.first, now, ch.id in prefs.favorites, Modifier.padding(horizontal = 8.dp), onMore = { menu = ch }) { onPlayTv(ch, found) } } } }
        fun radioRows(from: Int, to: Int) { val l = stations.take(40).drop(from).take(to - from); if (l.isNotEmpty()) { item(key = "h1$from") { Head(R.string.tab_radio) }; items(l, key = { "s:" + it.id }) { s -> StationRow(s, s.id in favoriteIds, player.station?.id == s.id, { vm.play(s, stations) }) { vm.toggleFavorite(s) } } } }
        for (cc in countries) item(key = "place:$cc") {
            NavRow(countryName(cc, locale), emoji = com.israeliradio.app.playback.flagEmoji(cc), subtitle = stringResource(R.string.search_country_page)) { onCountry(cc) }
            if (tvOn && browse.countries.any { it.key == cc }) NavRow(countryName(cc, locale), emoji = com.israeliradio.app.playback.flagEmoji(cc), subtitle = stringResource(R.string.tv_channels_word)) { onTvPlace("c:$cc") }
        }
        for ((k, name) in places) item(key = "place:k:$k") { NavRow(name, iconRes = R.drawable.ic_tv, subtitle = stringResource(R.string.tv_channels_word)) { onTvPlace("k:$k") } }
        // (From Radio the stations come first, but not so many that your own channel is never seen.)
        if (from != "radio") { tvRows(); radioRows(0, 40) } else { val first = if (found.isEmpty()) 40 else 5; radioRows(0, first); tvRows(); radioRows(first, 40) }
        if (programs.isNotEmpty()) { item(key = "h3") { Head(R.string.tv_programmes_word) }; items(programs, key = { "p:${it.channel}:${it.start}" }) { p -> byId[p.channel]?.let { ch -> ProgramRow(p, ch, now) { if (p.on(now)) onPlayTv(ch, channels) else detail = p } } } }
        val f = radio
        if (word.length >= 2) item(key = "end") {
            if (f == null || f.more) LoadingBox() else if (f.offline) MessageBox(stringResource(R.string.search_offline), onRetry = { again++ })
            else if (stations.isEmpty() && found.isEmpty() && programs.isEmpty() && countries.isEmpty() && places.isEmpty()) MessageBox(stringResource(R.string.nothing_found))
        }
    }
    menu?.let { ChannelMenu(it) { menu = null } }
    // Something later on: its details first, never the channel by surprise.
    detail?.let { p -> byId[p.channel]?.let { ch -> ProgramSheet(GuideItem(p.channel, p.start, p.end, p.title, p.text), ch.displayName(isHebrew()), java.time.ZoneId.systemDefault(), now, onPlay = { detail = null; onPlayTv(ch, channels) }) { detail = null } } }
}
