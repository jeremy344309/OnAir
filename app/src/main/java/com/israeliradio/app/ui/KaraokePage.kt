package com.israeliradio.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.Here
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.data.LocalFiles
import com.israeliradio.app.data.Station
import com.israeliradio.app.lyrics.Lyrics
import com.israeliradio.app.playback.Karaoke
import com.israeliradio.app.songinfo.SongInfo
import kotlinx.coroutines.CancellationException

/** The karaoke page is on the screen. Kept outside the player: turning the phone lays the player out anew, and this stays. */
internal var karaokeOpen by androidx.compose.runtime.mutableStateOf(false)

/** Pages on the screen (0 or 1, except while the phone is being turned). */
private var pages = 0
/** The phone was turned: if the page doesn't come back, karaoke doesn't stay on without it. */
private fun onceGone(k: Karaoke) { android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (pages <= 0) { karaokeOpen = false; k.close() } }, 4_000) }
private val NIGHT = Color(0xFF0E0B20)

/** Above the words: what karaoke does is said before it is pressed. */
@Composable
internal fun KaraokeButton(onOpen: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .85f)).clickable(role = Role.Button, onClick = onOpen).heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(painterResource(R.drawable.sym_mic), null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer); Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) { Text(stringResource(R.string.karaoke), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer); Text(stringResource(R.string.karaoke_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer) }
    Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(22.dp).then(if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) Modifier.rotate(180f) else Modifier), tint = MaterialTheme.colorScheme.onSecondaryContainer)
}

/**
 * Sing along: the singer is turned down and the words are large, on the whole screen, which stays on.
 * All of it only while this page is open: closed, or left for another app, the station sounds as usual.
 */
@Composable
internal fun KaraokePage(vm: PlayerViewModel, player: PlayerUi, station: Station, song: SongInfo?, onClose: () -> Unit) = WholeScreen(onClose) {
    val ctx = LocalContext.current; val k = ctx.container.karaoke; val view = LocalView.current; val box = LocalBox.current; val activity = androidx.activity.compose.LocalActivity.current
    androidx.lifecycle.compose.LifecycleStartEffect(Unit) { pages++; k.open(); onStopOrDispose { pages--; if (activity?.isChangingConfigurations != true || !karaokeOpen) k.close() else onceGone(k) } }
    DisposableEffect(player.playing) { view.keepScreenOn = player.playing; onDispose { view.keepScreenOn = false } }
    val art = rememberArtColors(song?.artworkUrl) { song?.artworkUrl }; val he = vm.songHebrew(song); val white = Color.White
    val head: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SongArt(song, station, 52.dp, corner = 12.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(song?.displayTitle(he) ?: station.displayName(isHebrew()), style = MaterialTheme.typography.titleMedium.byContent(), color = white, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song?.displayArtist(he) ?: stringResource(R.string.karaoke), style = MaterialTheme.typography.bodyMedium.byContent(), color = white.copy(alpha = .82f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Round(R.drawable.ic_close, stringResource(R.string.karaoke_close), 48) { onClose() }
        }
    }
    Box(Modifier.fillMaxSize().background(NIGHT).background(Brush.verticalGradient(listOf((art?.main ?: Color(0xFF5A3FA0)).copy(alpha = .42f), Color.Transparent, (art?.second ?: Color(0xFF1C6E8C)).copy(alpha = .22f))))) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().then(if (box) Modifier.padding(horizontal = 32.dp, vertical = 20.dp) else Modifier)) {
            if (maxWidth > maxHeight * 1.15f && maxHeight < 620.dp) Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(.56f).fillMaxHeight()) { Words(vm, player, station, song) }
                Column(Modifier.weight(.44f).fillMaxHeight().verticalScroll(rememberScrollState())) { head(); Controls(vm, k, player, box, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            } else Column(Modifier.fillMaxSize()) { head(); Words(vm, player, station, song); Controls(vm, k, player, box, Modifier.background(Color.Black.copy(alpha = .28f)).padding(horizontal = 16.dp, vertical = 10.dp)) }
        }
    }
}

@Composable
private fun Round(icon: Int, label: String, size: Int, strong: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(modifier.size(size.dp).clip(CircleShape).background(if (strong) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = .14f)).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) { Icon(painterResource(icon), label, Modifier.size((size * .5f).dp), tint = if (strong) MaterialTheme.colorScheme.onPrimary else Color.White) }

/** What happens now in a sentence, how much of the singer is left, and pause. */
@Composable
private fun Controls(vm: PlayerViewModel, k: Karaoke, player: PlayerUi, box: Boolean, modifier: Modifier) = CappedText(1.5f) {
    val phase by k.phase.collectAsStateWithLifecycle(); val singer by k.singer.collectAsStateWithLifecycle(); val talking by k.talking.collectAsStateWithLifecycle(); val white = Color.White
    val fits by produceState(true) { while (true) { value = k.core.fits; kotlinx.coroutines.delay(1_500) } }; val works = phase != Karaoke.Phase.SLOW && phase != Karaoke.Phase.BROKEN && fits
    val insights by vm.musicInsights.collectAsStateWithLifecycle(); val music by vm.music.collectAsStateWithLifecycle(); val deaf = !insights || music.available == false
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 40.dp)) {
            if (phase == Karaoke.Phase.LOADING || phase == Karaoke.Phase.WAITING && player.playing) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = white); Spacer(Modifier.width(10.dp)) }
            Text(stringResource(when {
                !works -> if (phase == Karaoke.Phase.SLOW) R.string.karaoke_slow else R.string.karaoke_broken
                !player.wantsToPlay -> R.string.karaoke_paused
                phase == Karaoke.Phase.LOADING || phase == Karaoke.Phase.WAITING -> R.string.karaoke_ready
                talking && singer != Karaoke.Singer.FULL -> R.string.karaoke_talk
                singer == Karaoke.Singer.OUT -> R.string.karaoke_out_now; singer == Karaoke.Singer.SOFT -> R.string.karaoke_soft_now; else -> R.string.karaoke_full_now
            }) + (if (works && deaf && singer != Karaoke.Singer.FULL && phase == Karaoke.Phase.ON) " " + stringResource(R.string.karaoke_deaf) else ""), style = MaterialTheme.typography.bodyMedium, color = white, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (works) Row(Modifier.weight(1f).height(IntrinsicSize.Min).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((s, name, more) in listOf(Triple(Karaoke.Singer.OUT, R.string.karaoke_out, R.string.recommended), Triple(Karaoke.Singer.SOFT, R.string.karaoke_soft, R.string.karaoke_soft_for), Triple(Karaoke.Singer.FULL, R.string.karaoke_full, R.string.karaoke_full_for))) { val on = singer == s; val c = MaterialTheme.colorScheme
                    Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp)).background(if (on) c.primary else white.copy(alpha = .10f)).selectable(on, role = Role.RadioButton) { k.choose(s) }.padding(horizontal = 6.dp, vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(stringResource(name), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = if (on) c.onPrimary else white, textAlign = TextAlign.Center, maxLines = 3)
                        // (One long word stays one word: smaller rather than broken.)
                        val small = MaterialTheme.typography.labelSmall; val one = more == R.string.recommended; Text(stringResource(more), style = small, color = (if (on) c.onPrimary else white).copy(alpha = .9f), textAlign = TextAlign.Center, maxLines = if (one) 1 else 2, softWrap = !one, autoSize = if (one) androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = small.fontSize, stepSize = .5.sp) else null)
                    } }
            } else Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(12.dp)); val first = remember { FocusRequester() }; if (box) LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
            Round(if (player.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play, stringResource(if (player.wantsToPlay) R.string.pause else R.string.play), 60, strong = true, modifier = Modifier.focusRequester(first)) { vm.togglePlay() }
        }
    }
}

/** The words: large, the line of now at the top third, and dots that count down to the next one after a pause. */
@Composable
private fun ColumnScope.Words(vm: PlayerViewModel, player: PlayerUi, station: Station, song: SongInfo?) {
    val isFile = station.kind == LocalFiles.KIND; val key = (song?.key ?: "") + "|" + station.id
    val found by produceState<Result<Lyrics?>?>(null, key, listOf(song?.durationMs, song?.titleHe, song?.titleEn)) { value = null; value = if (song == null && !isFile) Result.success(null) else try { Result.success(vm.lyrics(song, station)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) } }
    val words = found?.getOrNull(); val white = Color.White
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        when {
            found == null -> CircularProgressIndicator(color = white)
            words == null || words.empty || words.instrumental -> Text(stringResource(if (song == null && !isFile) R.string.karaoke_no_song else if (words?.instrumental == true) R.string.lyrics_instrumental else R.string.karaoke_no_words), style = MaterialTheme.typography.titleMedium, color = white.copy(alpha = .9f), textAlign = TextAlign.Center, modifier = Modifier.padding(28.dp))
            !words.synced -> { val at = rememberScrollState(); Column(Modifier.fillMaxSize().boxScroll(at).verticalScroll(at).padding(horizontal = 22.dp, vertical = 12.dp)) { Text(stringResource(R.string.karaoke_still), style = MaterialTheme.typography.bodySmall, color = white.copy(alpha = .75f)); Text(words.plain.orEmpty(), style = MaterialTheme.typography.headlineSmall.copy(lineHeight = MaterialTheme.typography.headlineSmall.lineHeight * 1.3f).byContent(), color = white, modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 40.dp)) } }
            else -> Moving(vm, player, station, song, words, isFile, key)
        }
    }
}

@Composable
private fun Moving(vm: PlayerViewModel, player: PlayerUi, station: Station, song: SongInfo?, words: Lyrics, isFile: Boolean, key: String) {
    val ctx = LocalContext.current; val white = Color.White; val place = rememberWordsPlace(vm, song, station, words, player.playing, isFile, key, lead = .6); val line = place.line; val list = rememberLazyListState(); val still = rememberStill()
    LaunchedEffect(line) { if (line >= 0) { val up = -(list.layoutInfo.viewportSize.height * .26f).toInt(); if (still) list.scrollToItem(line, up) else list.animateScrollToItem(line, up) } }
    // Three, two, one: only after a pause that is long enough to lose the place.
    val count by remember(words, place) { derivedStateOf { val at = place.at; val next = words.lines.getOrNull(place.line + 1); if (at == null || next == null) 0 else { val since = words.lines.getOrNull(place.line)?.let { if (it.text.isBlank()) next.at - it.at else next.at - it.at - 5 } ?: next.at; val left = next.at - at; if (since >= 4 && left in 0.0..3.0) kotlin.math.ceil(left).toInt().coerceIn(1, 3) else 0 } } }
    Column(Modifier.fillMaxSize()) {
        CappedText(1.4f) { Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (place.known) { Small(R.string.lyrics_early) { place.shift(ctx, -.5) }; Small(R.string.lyrics_late) { place.shift(ctx, .5) } }
            else { if (place.looking && player.playing) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = white); Text(stringResource(if (place.looking) R.string.lyrics_finding else R.string.lyrics_not_following), style = MaterialTheme.typography.labelMedium, color = white.copy(alpha = .85f), modifier = Modifier.weight(1f)); if (!place.looking) Small(R.string.retry) { place.again() } }
        } }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().boxScroll(list), state = list, contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 320.dp)) {
            itemsIndexed(words.lines, key = { i, _ -> i }) { i, l -> val now = i == line; val nowText = stringResource(R.string.now)
                if (i == line + 1 && count > 0) Row(Modifier.padding(top = 6.dp, bottom = 2.dp).semantics { contentDescription = "" }, horizontalArrangement = Arrangement.spacedBy(10.dp)) { repeat(count) { Box(Modifier.size(16.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)) } }
                val c by animateColorAsState(if (now) MaterialTheme.colorScheme.primary else white.copy(alpha = if (line < 0 || i == line + 1) .95f else if (i < line) .38f else .66f), tween(200), label = "line")
                val style = MaterialTheme.typography.headlineMedium
                Text(l.text.ifBlank { "♪" }, style = (if (Here.COMPUTER) style.copy(fontSize = style.fontSize * (if (now) 1.7f else 1.35f), lineHeight = style.lineHeight * 1.7f, textAlign = TextAlign.Center) else style.copy(fontSize = style.fontSize * (if (now) 1.12f else .92f), lineHeight = style.lineHeight * 1.12f)).byContent(), fontWeight = FontWeight.Bold, color = c, modifier = Modifier.fillMaxWidth().then(if (now) Modifier.semantics { stateDescription = nowText } else Modifier).padding(vertical = 8.dp))
            }
        }
    }
}

@Composable
private fun Small(label: Int, onClick: () -> Unit) = Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = .14f)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) { Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = Color.White) }
