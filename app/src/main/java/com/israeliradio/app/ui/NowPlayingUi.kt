package com.israeliradio.app.ui

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.Crossfade
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImagePainter
import com.israeliradio.app.R
import com.israeliradio.app.data.SavedSong
import com.israeliradio.app.data.Station
import com.israeliradio.app.playback.NowPlaying
import com.israeliradio.app.songinfo.HistoryEntry
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.albumLine
import com.israeliradio.app.songinfo.creditsLine
import com.israeliradio.app.songinfo.lyricsUrl
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
private val dateFmt = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")

/** Album art if available, otherwise the station logo. */
@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
fun SongArt(song: SongInfo?, station: Station?, size: Dp, corner: Dp = size * 0.12f, onClick: (() -> Unit)? = null) {
    var failed by remember(song?.artworkUrl) { mutableStateOf(false) }
    val art = ArtKey(song?.artworkUrl?.takeIf { !failed }, station)
    // From one cover to the next without a jump.
    androidx.compose.animation.core.updateTransition(art, label = "cover").Crossfade(
        animationSpec = androidx.compose.animation.core.tween(450), contentKey = { (it.url ?: "") + "|" + it.station?.id },
        modifier = Modifier.size(size).clip(RoundedCornerShape(corner)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) { k ->
        Box(Modifier.size(size)) {
            StationLogo(k.station, size, corner = 0.dp)
            if (k.url != null) AsyncImage(
                model = k.url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onState = { if (it is AsyncImagePainter.State.Error && k.url == song?.artworkUrl) failed = true },
            )
        }
    }
}

private data class ArtKey(val url: String?, val station: Station?)

/** Opens a page outside the app; where nothing can (some TV boxes), that is said instead of nothing happening. */
internal fun openUrl(ctx: android.content.Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { android.widget.Toast.makeText(ctx, ctx.getString(com.israeliradio.app.R.string.cant_open_link), android.widget.Toast.LENGTH_LONG).show() }
}

@Composable
internal fun HistoryRow(e: HistoryEntry, station: Station?, he: Boolean, saved: Boolean, onSave: () -> Unit, onLyrics: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        SongArt(e.song, station, 44.dp, corner = 8.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.song.displayTitle(he), style = androidx.compose.material3.LocalTextStyle.current.byContent(), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                e.song.displayArtist(he) + " · " + e.at.atZone(ZoneId.systemDefault()).format(timeFmt),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(onClick = onLyrics, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) { Text(stringResource(R.string.lyrics), maxLines = 1) }
        IconButton(onClick = onSave) {
            Icon(
                painterResource(if (saved) R.drawable.ic_heart else R.drawable.ic_heart_border),
                stringResource(if (saved) R.string.unsave_song else R.string.save_song),
                tint = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedSongsScreen(vm: PlayerViewModel, saved: List<SavedSong>, onBack: () -> Unit, title: String = stringResource(R.string.saved_songs), /** below the bar */ under: @Composable () -> Unit = {}) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(title, onBack); under()
        if (saved.isEmpty()) {
            MessageBox(stringResource(R.string.saved_empty)); return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
            items(saved, key = { it.song.key }) { s ->
                val he = vm.songHebrew(s.song)
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = !s.song.guessed) { openUrl(ctx, lyricsUrl(s.song)) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SongArt(s.song, null, 64.dp, corner = 10.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.song.displayTitle(he), style = androidx.compose.material3.LocalTextStyle.current.byContent(), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(s.song.displayArtist(he), style = MaterialTheme.typography.bodyMedium)
                        albumLine(s.song, he)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        creditsLine(s.song, he)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text(
                            listOfNotNull(s.stationName, Instant.ofEpochMilli(s.savedAt).atZone(ZoneId.systemDefault()).format(dateFmt)).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val removeLabel = stringResource(R.string.remove) + ": " + s.song.displayTitle(he)
                    TextButton(onClick = { vm.removeSavedSong(s.song.key) }, modifier = Modifier.semantics { contentDescription = removeLabel }) { Text(stringResource(R.string.remove)) }
                }
                HorizontalDivider(Modifier.padding(start = 94.dp), thickness = 0.5.dp)
            }
        }
    }
}

/** A short line under the song after tapping it: "Checking…", "Updated", … */
@Composable
internal fun RefreshNote(msg: Int?) {
    androidx.compose.animation.AnimatedVisibility(msg != null) {
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (msg == R.string.refresh_checking) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(msg?.let { stringResource(it) } ?: "", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Seek bar for a file of yours, with the time played and left. */
@Composable
internal fun FileSeekBar(vm: PlayerViewModel, station: com.israeliradio.app.data.Station) {
    var pos by remember(station.id) { androidx.compose.runtime.mutableLongStateOf(0L) }
    var dur by remember(station.id) { androidx.compose.runtime.mutableLongStateOf((station.durationSec ?: 0) * 1000L) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(station.id) {
        // Only while the screen is in front.
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                val (p, d) = vm.position()
                if (!dragging) pos = p
                if (d > 0) dur = d
                kotlinx.coroutines.delay(500)
            }
        }
    }
    androidx.compose.foundation.layout.Column(Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
        androidx.compose.material3.Slider(
            value = if (dragging) dragValue else if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
            onValueChange = { dragging = true; dragValue = it },
            onValueChangeFinished = { vm.seekTo((dragValue * dur).toLong()); pos = (dragValue * dur).toLong(); dragging = false },
            enabled = dur > 0,
        )
        Row(Modifier.fillMaxWidth()) {
            Text(formatClock(if (dragging) (dragValue * dur).toLong() else pos), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(if (dur > 0) "-" + formatClock((dur - pos).coerceAtLeast(0)) else "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Shuffle / repeat: lit when on. */
@Composable
internal fun ModeButton(icon: Int, label: String, on: Boolean, onClick: () -> Unit) {
    val state = stringResource(if (on) R.string.state_on else R.string.state_off)
    androidx.compose.material3.IconButton(
        onClick = onClick,
        modifier = Modifier.size(48.dp).semantics { stateDescription = state },
    ) {
        Icon(
            painterResource(icon), contentDescription = label,
            tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(24.dp),
        )
    }
}

/** The file's cover between the previous and next files' covers: swiping it changes the song. Media order runs left to right in Hebrew too. */
@Composable
internal fun CoverPages(vm: PlayerViewModel, player: PlayerUi, station: Station, size: Dp, /** people stand beside the cover: only the cover itself moves */ narrow: Boolean = false, current: @Composable () -> Unit) {
    val pages = listOfNotNull(player.previousStation, station, player.nextStation).distinctBy { it.id }
    val here = pages.indexOfFirst { it.id == station.id }.coerceAtLeast(0)
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        androidx.compose.runtime.key(station.id, pages.map { it.id }) {
            val state = androidx.compose.foundation.pager.rememberPagerState(here) { pages.size }
            LaunchedEffect(state.settledPage) { if (state.settledPage > here) vm.next() else if (state.settledPage < here) vm.previous() }
            androidx.compose.foundation.pager.HorizontalPager(state, if (narrow) Modifier.width(size) else Modifier.fillMaxWidth(), beyondViewportPageCount = 1, verticalAlignment = Alignment.Top) { i ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    if (i == here) current() else FileCover(rememberFileFacts(pages[i].streams.firstOrNull()), size, 28.dp)
                }
            }
        }
    }
}

/** A file in "Up next": tap to play it. */
@Composable
internal fun UpNextRow(f: com.israeliradio.app.data.Station, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val facts = rememberFileFacts(f.streams.firstOrNull())
        FileCover(facts, 44.dp, 8.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(facts?.title ?: f.name, style = MaterialTheme.typography.bodyMedium.byContent(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            facts?.artist?.let { Text(it, style = MaterialTheme.typography.bodySmall.byContent(), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}
