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
import com.israeliradio.app.data.Station
import com.israeliradio.app.tv.TvBrowse
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvProgram
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/** Home's search: radio stations, TV channels and programmes at once. */
@Composable
fun SearchEverywhere(vm: PlayerViewModel, player: PlayerUi, favoriteIds: Set<String>, tvOn: Boolean, onPlayTv: (TvChannel, List<TvChannel>) -> Unit, onBack: () -> Unit) {
    val c = LocalContext.current.container; BackHandler(onBack = onBack)
    var q by rememberSaveable { mutableStateOf("") }; val word = q.trim()
    val channels by c.tvChannels.channels.collectAsStateWithLifecycle(); val prefs by c.tvChannels.prefs.collectAsStateWithLifecycle(); val st by c.tv.state.collectAsStateWithLifecycle()
    val byId = remember(channels) { channels.associateBy { it.id } }; val nowNext = rememberNowNext(); val now = rememberNow()
    val found = remember(word, channels, tvOn) { if (tvOn && word.length >= 2) TvBrowse.search(channels, word) else emptyList() }
    val programs by produceState(emptyList<TvProgram>(), word, byId, tvOn) { val r = if (!tvOn || word.length < 2) emptyList() else { delay(250); runCatching { c.tvGuide.search(word, 60) }.getOrDefault(emptyList()).filter { it.channel in byId }.take(20) }; ensureActive(); value = r }
    val stations by produceState<List<Station>?>(emptyList(), word) { if (word.length < 2) { value = emptyList(); return@produceState }; value = null; delay(300); val r = runCatching { c.directory.search(word) }.getOrDefault(emptyList()); ensureActive(); value = r }
    var detail by remember { mutableStateOf<TvProgram?>(null) }
    @Composable fun Head(t: Int) = Text(stringResource(t), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp))
    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(stringResource(R.string.search_word), onBack)
        SearchField(q, { q = it }, stringResource(R.string.box_search_hint), Modifier.padding(horizontal = 20.dp).readyToWrite())
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            val radio = stations
            if (found.isNotEmpty()) { item(key = "h2") { Head(R.string.tv_channels_word) }; items(found.take(30), key = { "c:" + it.id }) { ch -> TvRow(ch, ch.id == st.channel?.id, nowNext[ch.id]?.first, now, ch.id in prefs.favorites, Modifier.padding(horizontal = 8.dp)) { onPlayTv(ch, found) } } }
            if (radio != null && radio.isNotEmpty()) { item(key = "h1") { Head(R.string.tab_radio) }; items(radio.take(30), key = { "s:" + it.id }) { s -> StationRow(s, s.id in favoriteIds, player.station?.id == s.id, { vm.play(s, radio) }) { vm.toggleFavorite(s) } } }
            if (programs.isNotEmpty()) { item(key = "h3") { Head(R.string.tv_programmes_word) }; items(programs, key = { "p:${it.channel}:${it.start}" }) { p -> byId[p.channel]?.let { ch -> ProgramRow(p, ch, now) { if (p.on(now)) onPlayTv(ch, channels) else detail = p } } } }
            if (radio == null) item(key = "wait") { LoadingBox() }
            else if (word.length >= 2 && radio.isEmpty() && found.isEmpty() && programs.isEmpty()) item(key = "none") { MessageBox(stringResource(R.string.nothing_found)) }
        }
    }
    // Something later on: its details first, never the channel by surprise.
    detail?.let { p -> byId[p.channel]?.let { ch -> ProgramSheet(GuideItem(p.channel, p.start, p.end, p.title, p.text), ch.displayName(isHebrew()), java.time.ZoneId.systemDefault(), now, onPlay = { detail = null; onPlayTv(ch, channels) }) { detail = null } } }
}
