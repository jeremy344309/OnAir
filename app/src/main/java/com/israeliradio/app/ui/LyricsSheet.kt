package com.israeliradio.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.israeliradio.app.R
import com.israeliradio.app.data.LocalFiles
import com.israeliradio.app.data.Station
import com.israeliradio.app.lyrics.Lyrics
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.lyricsUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** What is known about the place in the song, for the line above the words. */
private enum class Follow { YES, LISTENING, NO }

/**
 * The song's words, moving with the music when that can be done right: the times belong to a
 * recording of the same length, and the place in the song is known (your own files: from the
 * player; stations: Shazam hears it, asked only while this page is open). Otherwise the words
 * stand still, or there's a link to a lyrics website.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSheet(vm: PlayerViewModel, song: SongInfo?, station: Station, playing: Boolean, hebrew: Boolean, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        PageLanguage(hebrew) { Column(Modifier.fillMaxWidth().fillMaxHeight(.94f)) { LyricsPage(vm, song, station, playing, hebrew) } }
    }
}

@Composable
private fun LyricsPage(vm: PlayerViewModel, song: SongInfo?, station: Station, playing: Boolean, hebrew: Boolean) {
    val ctx = LocalContext.current
    val isFile = station.kind == LocalFiles.KIND
    val key = (song?.key ?: "") + "|" + station.id
    var attempt by remember(key) { mutableIntStateOf(0) }
    // Looked up again once the song's length arrives (it decides whether the times fit).
    val result by produceState<Result<Lyrics?>?>(null, key, listOf(song?.durationMs, song?.titleHe, song?.titleEn), attempt) {
        value = try { Result.success(vm.lyrics(song, station)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        SongArt(song, station, 48.dp, corner = 10.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(song?.displayTitle(hebrew) ?: station.name, style = MaterialTheme.typography.titleMedium.byContent(), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            song?.let { Text(it.displayArtist(hebrew), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (song != null) TextButton(onClick = { openUrl(ctx, lyricsUrl(song)) }) { Text(stringResource(R.string.lyrics_web)) }
    }
    val r = result
    val words = r?.getOrNull()
    when {
        r == null -> LoadingBox()
        words == null || words.empty -> Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(if (r.isFailure) R.string.lyrics_offline else R.string.lyrics_none), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (r.isFailure) FilledTonalButton(onClick = { attempt++ }) { Text(stringResource(R.string.retry)) }
            if (song != null) FilledTonalButton(onClick = { openUrl(ctx, lyricsUrl(song)) }) { Text(stringResource(R.string.lyrics_search_web)) }
        }
        words.instrumental -> MessageBox(stringResource(R.string.lyrics_instrumental))
        words.synced -> MovingWords(vm, song, station, words, playing, isFile, key)
        else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp)) {
            Text(words.plain.orEmpty(), style = MaterialTheme.typography.titleMedium.copy(lineHeight = MaterialTheme.typography.titleMedium.lineHeight * 1.35f).byContent(), modifier = Modifier.fillMaxWidth())
            Source(words)
        }
    }
}

@Composable
private fun Source(words: Lyrics) = Text(
    stringResource(if (words.from == "file") R.string.lyrics_from_file else R.string.lyrics_from_lrclib),
    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 24.dp, bottom = 32.dp),
)

@Composable
private fun MovingWords(vm: PlayerViewModel, song: SongInfo?, station: Station, words: Lyrics, playing: Boolean, isFile: Boolean, key: String) {
    var line by remember(key) { mutableIntStateOf(-1) }
    var follow by remember(key) { mutableStateOf(if (isFile) Follow.YES else Follow.LISTENING) }
    // Your own correction, when the words are a little early or late.
    var nudge by remember(key) { mutableDoubleStateOf(0.0) }
    val isPlaying by rememberUpdatedState(playing)
    // The place in the song, frame by frame. The count of samples played arrives in small jumps:
    // the shown time runs evenly and is pulled gently towards it.
    LaunchedEffect(key, words) {
        var shown = Double.NaN
        var last = 0L
        while (true) {
            withFrameNanos { t ->
                val dt = if (last == 0L) 0.0 else (t - last) / 1e9
                last = t
                val at = vm.songPosition(song, station)
                if (at == null) { shown = Double.NaN; return@withFrameNanos }
                shown = if (shown.isNaN() || abs(at - shown) > 1.0) at else { val s = shown + (if (isPlaying) dt else 0.0); s + (at - s) * .06 }
            }
            val ok = !shown.isNaN() && (words.duration <= 0 || shown < words.duration + 3)
            follow = if (ok) Follow.YES else if (follow == Follow.YES) Follow.LISTENING else follow
            // A line lights up just before it is sung, so there is time to read it.
            line = if (ok) words.lineAt(shown + nudge + .2) else -1
            if (!isPlaying) delay(120)
        }
    }
    // Stations: ask Shazam for the place (up to three times in a row, and again when it was lost: a
    // reconnect, another link), and once more after a minute to stay exact.
    var round by remember(key) { mutableIntStateOf(0) }
    if (!isFile) LaunchedEffect(key, words, playing, round) {
        if (!playing) return@LaunchedEffect
        var tries = 0; var asks = 0; var steady = 0
        while (true) {
            val at = vm.songPosition(song, station)
            if (at != null) {
                // Over, although the station still shows it.
                if (words.duration > 0 && at > words.duration + 3) { follow = Follow.NO; return@LaunchedEffect }
                tries = 0
                if (steady++ == 12) vm.askSongPosition()
                delay(5_000); continue
            }
            steady = 0
            if (tries++ >= 3 || asks++ >= 8 || !vm.askSongPosition()) { follow = Follow.NO; return@LaunchedEffect }
            follow = Follow.LISTENING
            var waited = 0
            while (waited < 26 && vm.songPosition(song, station) == null) { delay(1_000); waited++ }
        }
    }

    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    // Scrolling by hand stops the words from moving away; they pick up again after a few seconds.
    var hold by remember(key) { mutableStateOf(false) }
    LaunchedEffect(dragged) { if (dragged) hold = true else if (hold) { delay(5_000); hold = false } }
    LaunchedEffect(line, hold) {
        if (line < 0 || hold) return@LaunchedEffect
        val h = list.layoutInfo.viewportSize.height
        list.animateScrollToItem(line, -(h * .32f).toInt())
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (follow == Follow.LISTENING && playing) { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
        Text(
            stringResource(when (follow) { Follow.YES -> R.string.lyrics_following; Follow.LISTENING -> R.string.lyrics_finding; Follow.NO -> R.string.lyrics_not_following }),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
        )
        if (follow == Follow.YES) {
            IconButton(onClick = { nudge -= .5 }) { Icon(painterResource(R.drawable.ic_replay), stringResource(R.string.lyrics_later)) }
            IconButton(onClick = { nudge += .5 }) { Icon(painterResource(R.drawable.ic_forward), stringResource(R.string.lyrics_earlier)) }
        }
        if (follow == Follow.NO) TextButton(onClick = { round++ }) { Text(stringResource(R.string.retry)) }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 260.dp)) {
            itemsIndexed(words.lines, key = { i, _ -> i }) { i, l ->
                WordLine(l.text.ifEmpty { "♪" }, i == line, sung = line >= 0 && i < line, still = line < 0, onClick = if (isFile) ({ vm.seekTo((l.at * 1000).toLong()); hold = false }) else null)
            }
            item { Source(words) }
        }
        if (hold && line >= 0) FilledTonalButton(onClick = { hold = false }, modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp)) { Text(stringResource(R.string.lyrics_back_to_now)) }
    }
}

@Composable
private fun WordLine(text: String, now: Boolean, sung: Boolean, still: Boolean, onClick: (() -> Unit)?) {
    val on = MaterialTheme.colorScheme.onSurface
    val color by animateColorAsState(
        when { now -> MaterialTheme.colorScheme.primary; still -> on.copy(alpha = .85f); sung -> on.copy(alpha = .42f); else -> on.copy(alpha = .62f) }, tween(260), label = "line",
    )
    val size by animateFloatAsState(if (now) 1f else .94f, tween(260), label = "size")
    val rtl = com.israeliradio.app.songinfo.hasHebrew(text)
    val nowText = stringResource(R.string.now)
    Text(
        text, color = color,
        style = MaterialTheme.typography.headlineSmall.byContent(), fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClickLabel = stringResource(R.string.lyrics_play_from_here), onClick = onClick) else Modifier)
            .then(if (now) Modifier.semantics { stateDescription = nowText } else Modifier)
            .padding(vertical = 9.dp)
            // Grows from the side the line starts at.
            .graphicsLayer { scaleX = size; scaleY = size; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (rtl) 1f else 0f, .5f) },
    )
}
