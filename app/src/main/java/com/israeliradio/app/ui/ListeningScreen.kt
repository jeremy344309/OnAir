package com.israeliradio.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.analysis.MusicText
import com.israeliradio.app.data.FollowedArtist
import com.israeliradio.app.data.Heard
import com.israeliradio.app.data.ListeningPeriod
import com.israeliradio.app.data.ListeningSummary
import com.israeliradio.app.data.SavedSong
import com.israeliradio.app.data.Station
import com.israeliradio.app.songinfo.PeopleLookup
import com.israeliradio.app.songinfo.SongInfo
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private fun Heard.toSong() = SongInfo(artist = artist, title = title, artistHe = artistHe, artistEn = artistEn, titleHe = titleHe, titleEn = titleEn, artworkUrl = art)

/** What you listened to: top songs, artists, styles and moods of a week, a month or everything. */
@Composable
fun ListeningScreen(vm: PlayerViewModel, onBack: () -> Unit, title: String = stringResource(R.string.my_listening), /** below the bar */ under: @Composable () -> Unit = {}) {
    BackHandler(onBack = onBack)
    var period by rememberSaveable { mutableStateOf(ListeningPeriod.THIS_WEEK) }
    var confirm by remember { mutableStateOf(false) }
    val version by vm.listeningVersion.collectAsStateWithLifecycle()
    val sum by produceState<ListeningSummary?>(null, period, version) { value = vm.listening(period) }
    val he = isHebrew()
    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(title, onBack) {
            if ((sum?.since ?: 0L) > 0) androidx.compose.material3.IconButton(onClick = { confirm = true }) { androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_delete), stringResource(R.string.clear_history)) }
        }
        under()
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ListeningPeriod.entries.forEach { p ->
                FilterChip(period == p, { period = p }, { Text(stringResource(when (p) {
                    ListeningPeriod.THIS_WEEK -> R.string.period_this_week; ListeningPeriod.LAST_WEEK -> R.string.period_last_week
                    ListeningPeriod.THIS_MONTH -> R.string.period_this_month; ListeningPeriod.LAST_MONTH -> R.string.period_last_month; ListeningPeriod.ALL -> R.string.all
                })) })
            }
        }
        val s = sum
        if (s == null) { LoadingBox(); return@Column }
        if (s.songs.isEmpty()) { MessageBox(stringResource(if (s.since == null) R.string.listening_empty else R.string.listening_empty_period)); return@Column }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Number(formatDuration(s.seconds) ?: "0", stringResource(R.string.listening_time), Modifier.weight(1f))
                    Number(s.plays.toString(), stringResource(R.string.listening_songs), Modifier.weight(1f))
                    Number(s.artists.size.let { if (it >= 30) "30+" else "$it" }, stringResource(R.string.listening_artists), Modifier.weight(1f))
                }
            }
            item { RowHeader(stringResource(R.string.top_songs)) }
            itemsIndexed(s.songs.take(20), key = { _, c -> "s" + c.item.key }) { i, c ->
                val song = c.item.toSong(); val h = vm.songHebrew(song)
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(30.dp))
                    SongArt(song, null, 44.dp, corner = 8.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.displayTitle(h), style = MaterialTheme.typography.bodyLarge.byContent(), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.displayArtist(h), style = MaterialTheme.typography.bodySmall.byContent(), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(pluralStringResource(R.plurals.times_fmt, c.times, c.times), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item { RowHeader(stringResource(R.string.top_artists)) }
            val most = s.artists.firstOrNull()?.times ?: 1
            itemsIndexed(s.artists.take(12), key = { i, c -> "a$i" + c.item.key }) { _, c ->
                Column(Modifier.padding(horizontal = 20.dp)) { Bar(c.item.artist(vm.songHebrew(c.item.toSong())), pluralStringResource(R.plurals.times_fmt, c.times, c.times), c.times.toFloat() / most) }
            }
            if (s.styles.isNotEmpty()) item {
                RowHeader(stringResource(R.string.top_styles))
                Column(Modifier.padding(horizontal = 20.dp)) { s.styles.take(6).forEach { Bar(MusicText.genreName(it.item, he), share(it.times, s.styles.sumOf { x -> x.times }), it.times.toFloat() / s.styles.first().times) } }
            }
            if (s.moods.isNotEmpty()) item {
                RowHeader(stringResource(R.string.top_moods))
                Column(Modifier.padding(horizontal = 20.dp)) { s.moods.take(6).forEach { Bar(MusicText.moodWord(it.item, he), share(it.times, s.moods.sumOf { x -> x.times }), it.times.toFloat() / s.moods.first().times) } }
            }
            s.since?.let { since ->
                item {
                    Text(stringResource(R.string.listening_since_fmt, Instant.ofEpochMilli(since).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false }, text = { Text(stringResource(R.string.listening_clear_confirm)) },
        confirmButton = { TextButton(onClick = { confirm = false; vm.clearListening() }) { Text(stringResource(R.string.delete_forever), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun share(n: Int, of: Int) = if (of > 0) "${n * 100 / of}%" else ""

@Composable
private fun Number(value: String, label: String, modifier: Modifier) {
    val style = com.israeliradio.app.ui.theme.LocalOnAirStyle.current
    Surface(modifier.themedFrame(style, MaterialTheme.shapes.large), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleLarge.copy(fontFamily = style.display), maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The artists you follow, and artists of your saved songs to follow with one tap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FollowedArtistsList(vm: PlayerViewModel, followed: List<FollowedArtist>, saved: List<SavedSong>) {
    val he = isHebrew()
    val heard by produceState(emptyMap<FollowedArtist, Long>(), followed) { value = vm.lastHeard(followed) }
    val suggestions = remember(saved, followed) {
        saved.flatMap { s -> artistsOf(s.song) }.groupBy { com.israeliradio.app.songinfo.normalizeName(it.name) }.values.sortedByDescending { it.size }.map { it.first() }
            .filter { a -> followed.none { f -> listOfNotNull(a.name, a.nameHe, a.nameEn).any(f::isSame) } }.take(24)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Text(stringResource(R.string.follow_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
        followed.reversed().forEach { a ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.sym_person), null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.name(he), style = MaterialTheme.typography.bodyLarge.byContent())
                    heard[a]?.let { Text(stringResource(R.string.last_heard_fmt, dayName(java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate())), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                TextButton(onClick = { vm.toggleArtist(a) }) { Text(stringResource(R.string.unfollow)) }
            }
        }
        if (suggestions.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.follow_from_saved), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                suggestions.forEach { a -> InputChip(false, { vm.toggleArtist(a) }, { Text(a.name(he)) }, leadingIcon = { Icon(painterResource(R.drawable.ic_add), null) }) }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

/** Everyone credited as performer on a song, each with both spellings when they are known. */
fun artistsOf(song: SongInfo): List<FollowedArtist> {
    val main = PeopleLookup.splitArtists(song.artist)
    val he = PeopleLookup.splitArtists(song.artistHe).takeIf { it.size == main.size }
    val en = PeopleLookup.splitArtists(song.artistEn).takeIf { it.size == main.size }
    return main.mapIndexed { i, n -> FollowedArtist(n, he?.get(i), en?.get(i)) }
}

/** Home: a followed artist is on one of your favorite stations right now. */
@Composable
fun ArtistOnNowCard(station: Station, artist: FollowedArtist, title: String, playing: Boolean, onPlay: () -> Unit) {
    val he = isHebrew()
    val style = com.israeliradio.app.ui.theme.LocalOnAirStyle.current
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).themedFrame(style, MaterialTheme.shapes.large, if (style.glow) style.borderColor else null)
            .clickable(onClickLabel = stringResource(R.string.play), onClick = onPlay),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            StationLogo(station, 48.dp, corner = 10.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.artist_on_now_fmt, own(artist.name(he)), own(station.displayName(he))), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(title, style = MaterialTheme.typography.bodyMedium.byContent(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (playing) Equalizer(MaterialTheme.colorScheme.primary) else Icon(painterResource(R.drawable.ic_play), null)
        }
    }
}
