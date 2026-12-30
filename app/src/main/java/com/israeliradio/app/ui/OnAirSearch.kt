package com.israeliradio.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.data.SongHit
import com.israeliradio.app.data.SongsOnAir
import com.israeliradio.app.data.Station
import com.israeliradio.app.data.WordMatch
import com.israeliradio.app.playback.flagEmoji
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvGuide
import com.israeliradio.app.tv.TvProgram
import kotlinx.coroutines.delay

@Composable
private fun Part(text: String) = Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp).semantics { heading() })
@Composable
private fun Small(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))

/** Which stations play a song or an artist at this moment. */
@Composable
fun SongsOnAirPage(vm: PlayerViewModel, player: PlayerUi, favoriteIds: Set<String>, start: String = "") {
    val c = LocalContext.current.container; val ctx = LocalContext.current; val he = isHebrew()
    var q by rememberSaveable(start) { mutableStateOf(start) }; val word = q.trim()
    var found by remember { mutableStateOf<SongsOnAir.Found?>(null) }; var asked by remember { mutableStateOf("") }; var again by remember { mutableIntStateOf(0) }
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(word, again) {
        if (word.length < 3) { found = null; asked = ""; return@LaunchedEffect }
        if (word != asked) found = null
        delay(700)
        // Songs change: looked for again now and then, while the page is in sight. (The service is free; it isn't asked for ever.)
        for (round in 0 until 30) {
            if (life.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) c.songsOnAir.search(word) { vm.ownSongs(word) }.collect { f ->
                asked = word; val had = found
                // (While it is looked for again, what is there stays until all have answered.)
                if (round == 0 || !f.more && !(f.failed && had != null)) found = f
            }
            delay(45_000)
        }
    }
    Column(Modifier.fillMaxSize()) {
        SearchField(q, { q = it }, stringResource(R.string.songs_hint), Modifier.padding(horizontal = 20.dp))
        val f = found; val hits = f?.hits.orEmpty(); val good = hits.filter { it.match >= WordMatch.WORDS }; val like = hits - good.toSet(); val all = remember(hits) { hits.map { it.station } }
        if (word.length >= 3 && (f == null || f.more)) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (word.length < 3) item(key = "how") { SettingsNote(stringResource(R.string.songs_how)) }
            if (f != null && !f.more && hits.isEmpty()) item(key = "none") { MessageBox(stringResource(if (f.failed) R.string.songs_offline else R.string.songs_none), onRetry = { again++ }) }
            if (good.isNotEmpty()) item(key = "h1") { Part(pluralStringResource(R.plurals.songs_now, good.size, good.size)) }
            items(good, key = { it.station.id }) { h -> SongRow(h, h.station.id in favoriteIds, player.station?.id == h.station.id, he, { vm.toggleFavorite(h.station) }) { vm.play(h.station, all) } }
            if (like.isNotEmpty()) item(key = "h2") { Part(stringResource(R.string.songs_like)) }
            items(like, key = { it.station.id }) { h -> SongRow(h, h.station.id in favoriteIds, player.station?.id == h.station.id, he, { vm.toggleFavorite(h.station) }) { vm.play(h.station, all) } }
            if (hits.isNotEmpty()) item(key = "note") { Small(stringResource(R.string.songs_note)) }
            // (The service asks to be named wherever its results are shown.)
            if (f?.tuneping == true) item(key = "by") { TextButton({ openUrl(ctx, "https://tuneping.com") }, Modifier.padding(horizontal = 8.dp)) { Text("Data by Tuneping") } }
        }
    }
}

@Composable
private fun SongRow(h: SongHit, favorite: Boolean, current: Boolean, he: Boolean, onStar: () -> Unit, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).heightIn(min = 68.dp).padding(start = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        StationLogo(h.station, 48.dp); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(h.title, style = MaterialTheme.typography.bodyLarge.byContent(), fontWeight = FontWeight.SemiBold, color = if (current) cs.primary else cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (h.artist.isNotEmpty()) Text(h.artist, style = MaterialTheme.typography.bodyMedium.byContent(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val ago = h.since?.let { ((System.currentTimeMillis() - it) / 60_000).toInt() }?.takeIf { it in 0..30 }
            Text(listOfNotNull(h.station.countryCode?.takeIf { it.length == 2 }?.let { flagEmoji(it) + " " }.orEmpty() + own(h.station.displayName(he)), ago?.let { if (it == 0) stringResource(R.string.songs_just) else stringResource(R.string.min_ago_fmt, it) }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onStar) { Icon(painterResource(if (favorite) R.drawable.ic_star else R.drawable.ic_star_border), stringResource(if (favorite) R.string.remove_favorite else R.string.add_favorite), tint = if (favorite) cs.primary else cs.onSurfaceVariant) }
    }
}

/** The way there, under the search for stations by name. */
@Composable
fun FindRow(title: Int, text: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Row(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(painterResource(R.drawable.ic_search), null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) { Text(stringResource(title), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium); Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    Icon(painterResource(R.drawable.ic_chevron_right), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** What is on TV at this moment that has to do with a word: titles and descriptions, also in other languages. */
@Composable
fun TvNowPage(onPlay: (TvChannel, List<TvChannel>) -> Unit) {
    val c = LocalContext.current.container; val channels by c.tvChannels.channels.collectAsStateWithLifecycle(); val version by c.tvGuide.version.collectAsStateWithLifecycle(); val covered by c.tvGuide.covered.collectAsStateWithLifecycle()
    var q by rememberSaveable { mutableStateOf("") }; val word = q.trim(); val now = rememberNow(); val minute = now / 60_000; val byId = remember(channels) { channels.associateBy { it.id } }
    var names by remember { mutableStateOf("" to emptyList<String>()) }; var found by remember { mutableStateOf<TvGuide.NowFound?>(null) }; var looked by remember { mutableStateOf("") }; var detail by remember { mutableStateOf<TvProgram?>(null) }
    LaunchedEffect(word) { if (word.length >= 3) { delay(600); names = word to runCatching { c.titleNames.of(word) }.getOrDefault(emptyList()) } }
    LaunchedEffect(word, names, version, minute, channels) {
        if (word.length < 2) { found = null; looked = ""; return@LaunchedEffect }
        if (looked != word) delay(300)
        val r = try { c.tvGuide.onNow(word, if (names.first == word) names.second else emptyList()) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        found = r; looked = word
    }
    Column(Modifier.fillMaxSize()) {
        SearchField(q, { q = it }, stringResource(R.string.tvnow_hint), Modifier.padding(horizontal = 20.dp))
        val f = found; val list = remember(f, byId) { f?.live.orEmpty().mapNotNull { byId[it.channel] }.distinctBy { it.id } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (covered.isEmpty()) item(key = "noguide") { SettingsNote(stringResource(R.string.tvnow_no_guide)) }
            else if (word.length < 2) item(key = "how") { SettingsNote(stringResource(R.string.tvnow_how)) }
            if (f != null && looked == word && f.live.isEmpty() && f.soon.isEmpty() && covered.isNotEmpty()) item(key = "none") { MessageBox(stringResource(R.string.tvnow_none)) }
            if (f != null && f.live.isNotEmpty()) { item(key = "h1") { Part(stringResource(R.string.sport_on_now)) }; items(f.live, key = { "n:${it.channel}:${it.start}" }) { p -> byId[p.channel]?.let { ch -> ShowRow(p, ch, now, word) { onPlay(ch, list) } } } }
            if (f != null && f.soon.isNotEmpty()) { item(key = "h2") { Part(stringResource(R.string.tvnow_soon)) }; items(f.soon, key = { "s:${it.channel}:${it.start}" }) { p -> byId[p.channel]?.let { ch -> ShowRow(p, ch, now, word) { detail = p } } } }
            if (names.first == word && names.second.isNotEmpty() && f != null) item(key = "names") { Small(stringResource(R.string.tvnow_names_fmt, names.second.take(8).joinToString(", ") { own(it) })) }
        }
    }
    // Something later on: its details first, never the channel by surprise.
    detail?.let { p -> byId[p.channel]?.let { ch -> ProgramSheet(GuideItem(p.channel, p.start, p.end, p.title, p.text), ch.displayName(isHebrew()), java.time.ZoneId.systemDefault(), now, onPlay = { detail = null; onPlay(ch, channels) }) { detail = null } } }
}

@Composable
private fun ShowRow(p: TvProgram, ch: TvChannel, now: Long, word: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme; val live = p.on(now)
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        ChannelLogo(ch, 44.dp); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(p.title, style = MaterialTheme.typography.bodyLarge.byContent(), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(own(ch.displayName(isHebrew())) + " · " + if (live) p.minutesLeft(now).let { pluralStringResource(R.plurals.tvnow_left, it, it) } else clockTime(p.start), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            // Found by its description: the words around it say why it is here.
            if (WordMatch.score(word, p.title) == 0) p.text?.let { t -> around(t, word) }?.let { Text(it, style = MaterialTheme.typography.bodySmall.byContent(), color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            if (live) LinearProgressIndicator({ p.progress(now) }, Modifier.fillMaxWidth().padding(top = 6.dp), drawStopIndicator = {})
        }
    }
}

/** The piece of a description around the first word that was looked for. */
fun around(text: String, q: String): String? {
    val t = text.replace(Regex("\\s+"), " ").trim(); val at = WordMatch.words(q).mapNotNull { w -> t.indexOf(w, ignoreCase = true).takeIf { it >= 0 } }.minOrNull() ?: return null
    val from = if (at < 50) 0 else t.indexOf(' ', at - 45).let { if (it in 0 until at) it + 1 else at }; val to = if (t.length <= at + 90) t.length else t.lastIndexOf(' ', at + 90).coerceAtLeast(at + 1)
    return (if (from > 0) "…" else "") + t.substring(from, to) + if (to < t.length) "…" else ""
}
