package com.israeliradio.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.israeliradio.app.R
import com.israeliradio.app.data.Episode
import com.israeliradio.app.data.EpisodeProgress
import com.israeliradio.app.data.Podcast
import com.israeliradio.app.data.Station
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Square artwork with a soft placeholder. */
@Composable
fun Artwork(url: String?, size: Dp, corner: Dp = 14.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_podcast), null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(size / 3))
        if (url != null) AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** "1 h 5 min" / "42 min", in the app's language. */
@androidx.compose.runtime.Composable
fun formatDuration(sec: Int?): String? {
    val s = sec ?: return null
    val h = s / 3600; val m = (s % 3600) / 60
    return if (h > 0) androidx.compose.ui.res.stringResource(R.string.info_hours_fmt, h, m)
    else androidx.compose.ui.res.stringResource(R.string.info_min_fmt, m.coerceAtLeast(1))
}

fun speedLabel(f: Float): String = if (f == f.toInt().toFloat()) f.toInt().toString() else f.toString()

fun formatClock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

private val dateFmt: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastsScreen(vm: PlayerViewModel, player: PlayerUi, topBar: Boolean = true, onShowOpen: (Boolean) -> Unit = {}) {
    val pods by vm.podcastState.collectAsStateWithLifecycle()
    // Kept across tab switches and rotation (the open show is saved as text).
    var showJson by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val show: Podcast? = remember(showJson) { showJson?.let { runCatching { kotlinx.serialization.json.Json.decodeFromString(Podcast.serializer(), it) }.getOrNull() } }
    val open: (Podcast?) -> Unit = { v -> showJson = v?.let { kotlinx.serialization.json.Json.encodeToString(Podcast.serializer(), it) } }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    LaunchedEffect(show != null) { onShowOpen(show != null) }
    BackHandler(enabled = show != null || query.isNotEmpty()) { if (show != null) open(null) else query = "" }

    show?.let { p ->
        ShowPage(vm, player, p, pods.subscriptions.any { it.id == p.id }, pods.progress, onBack = { open(null) })
        return
    }
    Column(Modifier.fillMaxSize()) {
        if (topBar) OnAirTopBar(stringResource(R.string.tab_podcasts))
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            placeholder = { Text(stringResource(R.string.podcasts_search_hint)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_search)) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { focus.clearFocus() }),
            shape = RoundedCornerShape(28.dp),
        )
        if (query.trim().length >= 2) {
            val q = query.trim()
            val (state, retry) = rememberLoad("podsearch", q) { delay(450); vm.searchPodcasts(q) }
            when (state) {
                Load.Loading -> LoadingBox()
                is Load.Error -> MessageBox(stringResource(R.string.load_error), onRetry = retry)
                is Load.Ready -> if (state.value.isEmpty()) MessageBox(stringResource(R.string.no_results)) else LazyColumn(Modifier.fillMaxSize()) {
                    items(state.value, key = { it.id }) { p -> PodcastRow(p) { focus.clearFocus(); open(p) } }
                }
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            val cont = vm.continueListening(pods)
            if (cont.isNotEmpty()) item(key = "cont") {
                RowHeader(stringResource(R.string.continue_listening))
                EpisodeCardRow(vm, cont, pods.progress)
            }
            if (pods.subscriptions.isNotEmpty()) item(key = "subs") {
                RowHeader(stringResource(R.string.your_podcasts))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(pods.subscriptions, key = { it.id }) { p -> PodcastCard(p) { open(p) } }
                }
            }
            for ((cc, label) in listOf("il" to R.string.top_israel, "us" to R.string.top_us)) {
                item(key = "top$cc") {
                    val (state, _) = rememberLoad("top", cc) { vm.topPodcasts(cc) }
                    RowHeader(stringResource(label))
                    when (state) {
                        Load.Loading -> PlaceholderRow(120.dp)
                        is Load.Error -> MessageBox(stringResource(R.string.load_error))
                        is Load.Ready -> LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(state.value.take(30), key = { it.id }) { p -> PodcastCard(p) { open(p) } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PodcastCard(p: Podcast, onClick: () -> Unit) {
    Column(Modifier.width(120.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)) {
        Artwork(p.artwork, 120.dp)
        Spacer(Modifier.height(6.dp))
        Text(p.title, style = MaterialTheme.typography.labelLarge.byContent(), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        p.author?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun PodcastRow(p: Podcast, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(p.artwork, 56.dp, 10.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.title, style = androidx.compose.material3.LocalTextStyle.current.byContent(), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(p.author, p.genre).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** A row of episodes you started (artwork, title, progress). */
@Composable
fun EpisodeCardRow(vm: PlayerViewModel, episodes: List<Episode>, progress: Map<String, EpisodeProgress>) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(episodes, key = { it.podcastId + it.id }) { e ->
            Column(Modifier.width(140.dp).clip(RoundedCornerShape(14.dp)).clickable { vm.playEpisode(e) }) {
                Box {
                    Artwork(e.artwork, 140.dp)
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(8.dp).size(34.dp).clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) { Icon(painterResource(R.drawable.ic_play), null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp)) }
                }
                progress[Episode.mediaId(e.podcastId, e.id)]?.let { pr ->
                    LinearProgressIndicator(progress = { pr.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                }
                Spacer(Modifier.height(4.dp))
                Text(e.title, style = MaterialTheme.typography.labelLarge.byContent(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(e.podcastTitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShowPage(
    vm: PlayerViewModel,
    player: PlayerUi,
    p: Podcast,
    subscribed: Boolean,
    progress: Map<String, EpisodeProgress>,
    onBack: () -> Unit,
) {
    var reload by remember { mutableStateOf(0) }
    val (state, retry) = rememberLoad("feed", p.id, reload) { vm.podcastFeed(p, force = reload > 0) }
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(p.title, onBack) { IconButton(onClick = { reload++ }) { Icon(painterResource(R.drawable.sym_refresh), stringResource(R.string.refresh)) } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "head") {
                val show = (state as? Load.Ready)?.value?.podcast ?: p
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(show.artwork ?: p.artwork, 112.dp, 18.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(show.title, style = MaterialTheme.typography.titleLarge.byContent(), fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        show.author?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                        Spacer(Modifier.height(8.dp))
                        if (subscribed) FilledTonalButton(onClick = { vm.toggleSubscription(p) }) { Text(stringResource(R.string.subscribed)) }
                        else Button(onClick = { vm.toggleSubscription(show.copy(artwork = p.artwork ?: show.artwork, feedUrl = p.feedUrl, genre = p.genre)) }) { Text(stringResource(R.string.subscribe)) }
                    }
                }
                show.description?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (expanded) 30 else 3, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp).clickable { expanded = !expanded },
                    )
                }
                Text(
                    stringResource(R.string.episodes), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                )
            }
            when (state) {
                Load.Loading -> item { LoadingBox() }
                is Load.Error -> item { MessageBox(stringResource(R.string.load_error), onRetry = retry) }
                is Load.Ready -> items(state.value.episodes, key = { it.id }) { e ->
                    EpisodeRow(e, progress[Episode.mediaId(e.podcastId, e.id)], player.station?.id == Episode.mediaId(e.podcastId, e.id)) { vm.playEpisode(e) }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp)
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(e: Episode, pr: EpisodeProgress?, current: Boolean, onPlay: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onPlay)
            .background(if (current) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(e.title, style = androidx.compose.material3.LocalTextStyle.current.byContent(), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val date = e.published?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(dateFmt) }
            val status = when {
                pr?.finished == true -> stringResource(R.string.played)
                pr != null && pr.durationMs > 0 -> stringResource(R.string.min_left_fmt, ((pr.durationMs - pr.positionMs) / 60_000).coerceAtLeast(1))
                else -> formatDuration(e.durationSec)
            }
            Text(listOfNotNull(date, status).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (pr != null && !pr.finished && pr.fraction > 0f) {
                LinearProgressIndicator(progress = { pr.fraction }, modifier = Modifier.fillMaxWidth(0.6f).padding(top = 4.dp))
            }
        }
        Spacer(Modifier.width(8.dp))
        IconButton(onClick = onPlay) { Icon(painterResource(R.drawable.ic_play), stringResource(R.string.play)) }
    }
}

/** Full player for a podcast episode or a recording: seek bar, back 15 / forward 30, speed. */
@Composable
fun EpisodePlayer(vm: PlayerViewModel, player: PlayerUi, station: Station) {
    // Playback controls and the progress bar read left to right in every language.
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        EpisodePlayerLtr(vm, player, station)
    }
}

@Composable
private fun EpisodePlayerLtr(vm: PlayerViewModel, player: PlayerUi, station: Station) {
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf((station.durationSec ?: 0) * 1000L) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(station.id) {
        while (true) {
            val (p, d) = vm.position()
            if (!dragging) pos = p
            if (d > 0) dur = d
            delay(500)
        }
    }
    val pods by vm.podcastState.collectAsStateWithLifecycle()
    val episode by produceState<Episode?>(null, station.id) { value = vm.episodeFor(station.id) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Artwork(station.logo, 240.dp, 24.dp)
        Spacer(Modifier.height(16.dp))
        Text(station.name, style = MaterialTheme.typography.titleLarge.byContent(), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        station.show?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center) }
        Spacer(Modifier.height(12.dp))
        Slider(
            value = if (dragging) dragValue else if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
            onValueChange = { dragging = true; dragValue = it },
            onValueChangeFinished = { vm.seekTo((dragValue * dur).toLong()); pos = (dragValue * dur).toLong(); dragging = false },
            enabled = dur > 0,
        )
        Row(Modifier.fillMaxWidth()) {
            Text(formatClock(if (dragging) (dragValue * dur).toLong() else pos), style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.weight(1f))
            Text(if (dur > 0) "-" + formatClock(dur - pos) else "", style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            IconButton(onClick = { vm.seekBy(-15_000) }, modifier = Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.ic_replay), stringResource(R.string.back_15), Modifier.size(34.dp))
            }
            PlayButton(player, size = 76, onToggle = vm::togglePlay)
            IconButton(onClick = { vm.seekBy(30_000) }, modifier = Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.ic_forward), stringResource(R.string.forward_30), Modifier.size(34.dp))
            }
        }
        if (station.kind == "episode") {
            Spacer(Modifier.height(8.dp))
            AssistChip(
                onClick = { vm.nextSpeed() },
                label = { Text(stringResource(R.string.speed_fmt, speedLabel(pods.speed))) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_speed), null, Modifier.size(18.dp)) },
            )
        }
        episode?.description?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
        }
    }
}
