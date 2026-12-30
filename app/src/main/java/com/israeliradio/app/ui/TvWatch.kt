package com.israeliradio.app.ui

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.Here
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.PictureSize
import com.israeliradio.app.tv.TvBrowse
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvPlaces
import com.israeliradio.app.tv.TvProgram
import com.israeliradio.app.tv.TvState
import com.israeliradio.app.tv.TvStreamInfo
import com.israeliradio.app.tv.TvTrack
import kotlinx.coroutines.delay
import kotlin.math.abs

private enum class Panel { INFO, CHANNELS }

/** The channels as a plain list (beside the full-screen picture). */
@Composable
internal fun ChannelList(list: List<TvChannel>, st: TvState, nowNext: Map<String, Pair<TvProgram?, TvProgram?>>, favorites: List<String>, state: LazyListState = rememberLazyListState(), onPlay: (TvChannel) -> Unit) {
    val now = rememberNow()
    if (list.isEmpty()) { MessageBox(stringResource(R.string.group_empty)); return }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 24.dp)) {
        itemsIndexed(list, key = { _, c -> c.id }) { _, c -> TvRow(c, c.id == st.channel?.id, nowNext[c.id]?.first, now, c.id in favorites) { onPlay(c) } }
    }
}

/** A screen reader finds its way by what is on the screen: controls stay there. */
@Composable
internal fun screenReaderOn(): Boolean {
    val am = LocalContext.current.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
    var on by remember { mutableStateOf(am?.isTouchExplorationEnabled == true) }
    DisposableEffect(am) { val l = android.view.accessibility.AccessibilityManager.TouchExplorationStateChangeListener { on = it }; am?.addTouchExplorationStateChangeListener(l); onDispose { am?.removeTouchExplorationStateChangeListener(l) } }
    return on
}

/**
 * Watching a channel, on a page of its own: the picture, what's on and what comes next, and more
 * channels of the same country. "Channels" and Back lead to the list you came from; the picture goes on.
 */
@Composable
fun WatchPage(st: TvState, picture: @Composable (Modifier) -> Unit, onBack: () -> Unit, onFull: () -> Unit, onMini: (() -> Unit)?, onOptions: () -> Unit, onGuide: () -> Unit, onPlay: (TvChannel, List<TvChannel>) -> Unit) {
    val c = LocalContext.current.container; val ch = st.channel ?: return
    val info by c.tv.info.collectAsStateWithLifecycle()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 720.dp || maxWidth > maxHeight * 1.2f
        var details by remember { mutableStateOf(false) }
        val pic: @Composable (Modifier) -> Unit = { m -> PictureBox(st, info, m, picture, onBack, onFull) { details = true } }
        val more: @Composable () -> Unit = { MoreFrom(ch, onPlay) }; val quality: @Composable () -> Unit = { QualityLine(st, info) { details = true } }
        if (details) TvSheet({ details = false }) { Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 32.dp)) { PanelTitle(stringResource(R.string.stream_info)) { details = false }; TvInfoPanel(info, st.soundOnly) } }
        if (wide) Row(Modifier.fillMaxSize().statusBarsPadding()) {
            Column(Modifier.weight(if (Here.COMPUTER) .68f else .54f).verticalScroll(rememberScrollState())) { pic(Modifier.fillMaxWidth().aspectRatio(16f / 9f)); quality(); OnNow(st, onMini, onOptions) }
            Column(Modifier.weight(if (Here.COMPUTER) .32f else .46f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) { ComingUp(ch, onGuide); more() }
        } else Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding())
            pic(Modifier.fillMaxWidth().aspectRatio(16f / 9f)); quality()
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) { OnNow(st, onMini, onOptions); ComingUp(ch, onGuide); more() }
        }
    }
}

/** The picture with its controls: they fade while it plays and come back with a tap. */
@Composable
private fun PictureBox(st: TvState, info: TvStreamInfo?, modifier: Modifier, picture: @Composable (Modifier) -> Unit, onBack: () -> Unit, onFull: () -> Unit, onDetails: () -> Unit) {
    val tv = LocalContext.current.container.tv
    val reader = screenReaderOn()
    var shown by remember { mutableStateOf(true) }; var poke by remember { mutableIntStateOf(0) }
    LaunchedEffect(st.channel?.id) { shown = true }
    LaunchedEffect(shown, poke, st.wantsToPlay, st.picture, st.channel?.id) { if (shown && st.wantsToPlay && (st.picture || st.soundOnly)) { delay(3_500); shown = false } }
    val controls = shown || !st.wantsToPlay || reader || st.gaveUp
    Box(modifier.mouseHere { shown = true; poke++ }) {
        picture(Modifier.fillMaxSize())
        val showLabel = stringResource(R.string.show_buttons)
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onDoubleTap = { onFull() }) { if (Here.COMPUTER) { tv.togglePlay(); shown = true } else shown = !shown; poke++ } }.semantics { onClick(showLabel) { shown = true; poke++; true } })
        TvTrouble(tv, st, Modifier.align(Alignment.Center).padding(8.dp))
        androidx.compose.animation.AnimatedVisibility(controls && !st.gaveUp && !st.buffering, Modifier.align(Alignment.Center), enter = fadeIn(), exit = fadeOut()) { PlayPause(st) { tv.togglePlay(); poke++ } }
        androidx.compose.animation.AnimatedVisibility(controls, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
            CappedText(1.3f) {
                Box(Modifier.fillMaxSize()) {
                    Row(Modifier.align(Alignment.TopStart).padding(10.dp).overPicture(50.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = .62f)).clickable(role = Role.Button, onClick = onBack).heightIn(min = 40.dp).padding(start = 8.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_chevron_down), null, Modifier.size(22.dp), tint = Color.White); Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.channels_word), color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                    // (Subtitles are at the bottom of the picture: then the tag goes to the top.)
                    val subtitles = st.subtitles.any { it.selected }
                    if (!st.gaveUp) Text(
                        streamTag(info, st.soundOnly), color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.align(if (subtitles) Alignment.TopEnd else Alignment.BottomStart).padding(10.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = .62f)).clickable(role = Role.Button, onClickLabel = stringResource(R.string.tv_quality_open), onClick = onDetails).padding(horizontal = 12.dp, vertical = 9.dp),
                    )
                    Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).overPicture(22.dp).size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = .62f)).clickable(role = Role.Button, onClick = onFull), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_fullscreen), stringResource(R.string.full_screen), Modifier.size(24.dp), tint = Color.White) }
                }
            }
        }
    }
}

/** Right under the picture, always in sight: how good picture and sound are at this moment. A tap opens every detail. */
@Composable
private fun QualityLine(st: TvState, info: TvStreamInfo?, onDetails: () -> Unit) {
    val c = MaterialTheme.colorScheme; val title = stringResource(R.string.tv_quality_line)
    CappedText(1.4f) { Row(Modifier.fillMaxWidth().background(c.surfaceContainerHigh).clickable(role = Role.Button, onClickLabel = stringResource(R.string.tv_quality_open), onClick = onDetails).semantics { contentDescription = title }.heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(qualityWords(info, st.soundOnly), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.tv_quality_open), style = MaterialTheme.typography.labelLarge, color = c.primary)
    } }
}

/** What's on, how far it is, and the four buttons. */
@Composable
private fun OnNow(st: TvState, onMini: (() -> Unit)?, onOptions: () -> Unit) {
    val c = LocalContext.current.container; val ch = st.channel ?: return
    val prefs by c.tvChannels.prefs.collectAsStateWithLifecycle()
    val p = rememberNowNext()[ch.id]?.first; val now = rememberNow(); val name = ch.displayName(isHebrew())
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 18.dp)) {
        Text(p?.title ?: name, style = MaterialTheme.typography.titleLarge.byContent(), fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(if (p == null) stringResource(R.string.no_schedule_channel) else if (ch.country != null) own(name) + ", " + placeName(ch.country) else name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        if (p != null) {
            ProgressLine(p.progress(now), Modifier.fillMaxWidth().padding(top = 14.dp), 6.dp)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween) {
                Text(clockTime(p.start), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(minutesLeft(p, now), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                Text(clockTime(p.end), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        CappedText(1.6f) {
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val fav = ch.id in prefs.favorites
                BigButton(if (fav) R.drawable.ic_star else R.drawable.ic_star_border, stringResource(if (fav) R.string.in_favorites_station else R.string.favorite_word), fav) { c.tvChannels.toggleFavorite(ch.id) }
                BigButton(if (st.soundOnly) R.drawable.ic_tv else R.drawable.sym_headphones, stringResource(if (st.soundOnly) R.string.show_picture else R.string.sound_only), st.soundOnly) { c.tv.setSoundOnly(!st.soundOnly) }
                if (onMini != null && !st.soundOnly) BigButton(R.drawable.ic_pip, stringResource(R.string.mini_window), onClick = onMini)
                BigButton(R.drawable.ic_more_horiz, stringResource(R.string.options_word), onClick = onOptions)
            }
        }
    }
}

@Composable
private fun ComingUp(ch: TvChannel, onGuide: () -> Unit) {
    val c = LocalContext.current.container
    val version by c.tvGuide.version.collectAsStateWithLifecycle(); val now = rememberNow(30_000)
    val list by produceState(emptyList<TvProgram>(), ch.id, version) { val t = System.currentTimeMillis(); value = runCatching { c.tvGuide.programs(t, t + 12 * 3600_000L, listOf(ch.id))[ch.id] }.getOrNull().orEmpty() }
    val next = list.filter { it.start > now }.take(4)
    if (next.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.next_on_fmt, own(ch.displayName(isHebrew()))), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = onGuide) { Text(stringResource(R.string.full_guide)) }
        }
        for (p in next) Row(Modifier.padding(horizontal = 20.dp, vertical = 7.dp)) {
            Text(clockTime(p.start), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(min = 64.dp)); Spacer(Modifier.width(12.dp))
            Text(p.title, style = MaterialTheme.typography.bodyMedium.besideTime(), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun MoreFrom(ch: TvChannel, onPlay: (TvChannel, List<TvChannel>) -> Unit) {
    val b = rememberBrowse(false); val nowNext = rememberNowNext(); val now = rememberNow()
    val same = remember(b, ch.id) { b.list(TvBrowse.countryOf(ch), null) }
    val i = same.indexOfFirst { it.id == ch.id }
    val list = remember(same, i) { (same.drop(i + 1) + same.take(i.coerceAtLeast(0))).filter { it.id != ch.id }.take(24) }
    if (list.isEmpty()) return
    Text(if (ch.country != null) stringResource(R.string.more_from_fmt, placeName(ch.country)) else stringResource(R.string.more_channels), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp))
    if (Here.COMPUTER) { for (x in list.take(14)) key(x.id) { TvRow(x, false, nowNext[x.id]?.first, now, false, Modifier.padding(horizontal = 8.dp)) { onPlay(x, same) } }; return }
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(list, key = { it.id }) { x -> TvCard(x, nowNext[x.id]?.first, now, 136.dp) { onPlay(x, same) } } }
}

@Composable
private fun PanelTitle(text: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
    }
}

@Composable
private fun PlayPause(st: TvState, onClick: () -> Unit) {
    Box(Modifier.overPicture(32.dp).size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(painterResource(if (st.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play), stringResource(if (st.wantsToPlay) R.string.pause else R.string.play), Modifier.size(34.dp), tint = Color.White)
    }
}

// ---------------------------------------------------------------- full screen

/** The picture on the whole screen: a tap shows the buttons, a swipe up or down changes the channel. */
@Composable
internal fun FullScreenTv(
    st: TvState, on: Pair<TvProgram?, TvProgram?>?, list: List<TvChannel>, nowNext: Map<String, Pair<TvProgram?, TvProgram?>>, picture: @Composable (Modifier) -> Unit,
    onExit: () -> Unit, onPlay: (TvChannel) -> Unit, onGuide: () -> Unit, onMini: (() -> Unit)?, onMore: () -> Unit,
) {
    val ctx = LocalContext.current; val c = ctx.container; val tv = c.tv
    val info by tv.info.collectAsStateWithLifecycle()
    val prefs by c.tvChannels.prefs.collectAsStateWithLifecycle()
    var bars by remember { mutableStateOf(true) }
    var poke by remember { mutableIntStateOf(0) }
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    var locked by rememberSaveable { mutableStateOf(false) }
    var unlockShown by remember { mutableStateOf(false) }; var unlockAsked by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    var tracks by remember { mutableStateOf(false) }
    HideSystemBars()
    val reader = screenReaderOn()
    LaunchedEffect(bars, poke, st.channel?.id, st.wantsToPlay, reader) { if (bars && st.wantsToPlay && !reader) { delay(4_500); bars = false } }
    LaunchedEffect(st.channel?.id) { bars = true }
    LaunchedEffect(unlockShown, unlockAsked) { if (unlockShown) { delay(3_000); unlockShown = false } }
    LaunchedEffect(note) { if (note != null) { delay(1_200); note = null } }
    BackHandler { when { locked -> unlockShown = true; panel != null -> panel = null; else -> onExit() } }
    val volume = stringResource(R.string.volume_fmt); val fits = stringResource(R.string.size_fit); val fills = stringResource(R.string.size_fill)
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val size by rememberUpdatedState(st.size)
    Row(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.weight(1f).fillMaxHeight().mouseHere { if (!locked) { if (!bars) bars = true; poke++ } else if (!unlockShown) unlockShown = true }) {
            picture(Modifier.fillMaxSize())
            val showLabel = stringResource(R.string.show_buttons)
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(locked) {
                        if (locked) detectTapGestures { unlockShown = true; unlockAsked++ }
                        else if (Here.COMPUTER) detectTapGestures(onDoubleTap = { onExit() }) { if (panel != null) panel = null else { tv.togglePlay(); bars = true; poke++ } }
                        else detectTapGestures(onDoubleTap = {
                            val next = if (size == PictureSize.FIT) PictureSize.FILL else PictureSize.FIT
                            tv.setSize(next); note = if (next == PictureSize.FIT) fits else fills
                        }) { if (panel != null) panel = null else { bars = !bars; poke++ } }
                    }
                    .pointerInput(locked) {
                        if (locked || Here.COMPUTER) return@pointerInput
                        // Up and down changes the channel; left and right the volume.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var x = 0f; var y = 0f; var volumeFrom = -1
                            while (true) {
                                val e = awaitPointerEvent(); val p = e.changes.firstOrNull { it.id == down.id } ?: break
                                if (e.changes.size > 1) break
                                x += p.positionChange().x; y += p.positionChange().y
                                if (volumeFrom >= 0 || abs(x) > 24.dp.toPx() && abs(x) > abs(y) * 1.6f) {
                                    p.consume()
                                    if (volumeFrom < 0) { volumeFrom = audio.getStreamVolume(AudioManager.STREAM_MUSIC); x = 0f }
                                    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                    val v = (volumeFrom + x / this.size.width * 1.2f * max).toInt().coerceIn(0, max)
                                    if (v != audio.getStreamVolume(AudioManager.STREAM_MUSIC)) runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) }
                                    note = volume.format(v * 100 / max.coerceAtLeast(1))
                                }
                                if (p.changedToUp()) {
                                    // (From the very edge it's the phone's own gesture.)
                                    if (volumeFrom < 0 && abs(y) > 70.dp.toPx() && abs(y) > abs(x) * 1.6f && down.position.y > 32.dp.toPx() && down.position.y < this.size.height - 32.dp.toPx()) { p.consume(); tv.zap(if (y < 0) 1 else -1) }
                                    break
                                }
                            }
                        }
                    }
                    .semantics { onClick(showLabel) { if (locked) unlockShown = true else bars = !bars; true } },
            )
            TvTrouble(tv, st, Modifier.align(Alignment.Center))
            note?.let { Text(it, color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.align(Alignment.TopCenter).padding(top = 84.dp).overPicture(50.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = .7f)).padding(horizontal = 18.dp, vertical = 8.dp)) }
            androidx.compose.animation.AnimatedVisibility(bars && !locked && panel == null, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
                Row(Modifier.overPicture().fillMaxWidth().background(Color.Black.copy(alpha = .62f)).displayCutoutPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onExit) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back), tint = Color.White) }
                    Column(Modifier.weight(1f)) { WatchingLines(st, on) }
                    Text(
                        streamTag(info, st.soundOnly, withBitrate = true), color = Color.White, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = stringResource(R.string.stream_info)) { panel = Panel.INFO }.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 13.dp),
                    )
                }
            }
            androidx.compose.animation.AnimatedVisibility(bars && !locked && panel == null && !st.gaveUp && !st.buffering, Modifier.align(Alignment.Center), enter = fadeIn(), exit = fadeOut()) { PlayPause(st) { tv.togglePlay(); poke++ } }
            androidx.compose.animation.AnimatedVisibility(bars && !locked && panel == null, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
                CappedText(1.3f) {
                    BoxWithConstraints(Modifier.overPicture().fillMaxWidth().background(Color.Black.copy(alpha = .72f)).displayCutoutPadding()) {
                        Row(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth).padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.SpaceBetween) {
                            BarButton(R.drawable.sym_queue_music, R.string.channels_word) { panel = Panel.CHANNELS }
                            BarButton(R.drawable.ic_replay, R.string.last_channel) { tv.lastChannel(); poke++ }
                            BarButton(R.drawable.ic_guide, R.string.tab_guide) { onExit(); onGuide() }
                            BarButton(R.drawable.sym_lyrics, R.string.subtitles_word) { tracks = true }
                            BarButton(if (st.soundOnly) R.drawable.ic_tv else R.drawable.sym_headphones, if (st.soundOnly) R.string.show_picture else R.string.sound_only) { tv.setSoundOnly(!st.soundOnly); poke++ }
                            BarButton(R.drawable.ic_fullscreen, if (st.size == PictureSize.FIT) R.string.fill_screen else R.string.fit_screen) { tv.setSize(if (st.size == PictureSize.FIT) PictureSize.FILL else PictureSize.FIT); poke++ }
                            if (onMini != null && !st.soundOnly) BarButton(R.drawable.ic_pip, R.string.mini_window) { onMini() }
                            if (!Here.COMPUTER) BarButton(R.drawable.ic_lock, R.string.lock_touch) { locked = true; bars = false; unlockShown = true }
                            BarButton(R.drawable.ic_more_horiz, R.string.options_word) { onMore() }
                        }
                    }
                }
            }
            if (locked && unlockShown) FilledTonalButton(onClick = { locked = false; unlockShown = false; bars = true }, modifier = Modifier.align(Alignment.BottomCenter).padding(28.dp)) {
                Icon(painterResource(R.drawable.ic_lock), null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.unlock_touch))
            }
        }
        // The panels stand beside the picture, which keeps playing.
        if (panel != null && !locked) Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.width(360.dp).fillMaxHeight()) {
            when (panel) {
                Panel.INFO -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).displayCutoutPadding().padding(12.dp)) { PanelTitle(stringResource(R.string.stream_info)) { panel = null }; TvInfoPanel(info, st.soundOnly) }
                else -> Column(Modifier.fillMaxSize().displayCutoutPadding()) {
                    PanelTitle(stringResource(R.string.channels_word)) { panel = null }
                    val at = list.indexOfFirst { it.id == st.channel?.id }
                    ChannelList(list, st, nowNext, prefs.favorites, state = rememberLazyListState((at - 1).coerceAtLeast(0)), onPlay = onPlay)
                }
            }
        }
    }
    if (tracks) TracksSheet(st, onClose = { tracks = false })
}

@Composable
internal fun WatchingLines(st: TvState, on: Pair<TvProgram?, TvProgram?>?) {
    val name = st.channel?.displayName(isHebrew()) ?: return
    val p = on?.first; val next = on?.second
    Text(p?.title ?: name, color = Color.White, style = MaterialTheme.typography.titleMedium.byContent(), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    val line = listOfNotNull(p?.let { stringResource(R.string.until_fmt, own(name), clockTime(it.end)) }, next?.let { stringResource(R.string.next_fmt, own(it.title)) }).joinToString(". ")
    if (line.isNotEmpty()) Text(line, color = Color.White.copy(alpha = .82f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun BarButton(icon: Int, label: Int, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).widthIn(min = 72.dp).padding(horizontal = 6.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = .16f)), contentAlignment = Alignment.Center) { Icon(painterResource(icon), null, Modifier.size(22.dp), tint = Color.White) }
        Text(stringResource(label), color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
    }
}

/** No status bar and no navigation bar while the picture fills the screen. */
@Composable
internal fun HideSystemBars() {
    val act = LocalContext.current.activity()
    DisposableEffect(act) {
        val w = act?.window
        val ctl = w?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }
        ctl?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctl?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose { ctl?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    }
}

internal fun Context.activity(): Activity? = generateSequence(this) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()

/**
 * Whether TV fills the screen: by the button, or by turning the phone while a channel plays.
 * Leaving it with the phone still on its side stays left until the phone is turned upright.
 */
class FullTv(val on: Boolean, val set: (Boolean) -> Unit)

@Composable
fun rememberFullTv(watching: Boolean): FullTv {
    val conf = LocalConfiguration.current
    val act = LocalContext.current.activity()
    val side = conf.orientation == Configuration.ORIENTATION_LANDSCAPE
    val phone = conf.smallestScreenWidthDp < 600
    var asked by rememberSaveable { mutableStateOf(false) }
    var left by rememberSaveable { mutableStateOf(false) }
    val on = watching && (asked || phone && side && !left)
    LaunchedEffect(side) { if (!side) left = false }
    LaunchedEffect(watching) { if (!watching) asked = false }
    // The button turns the picture too; turning back upright leaves the full screen.
    LaunchedEffect(asked, phone) { act?.requestedOrientation = if (asked && phone) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    return FullTv(on) { v -> asked = v; if (!v) left = true else left = false }
}

// ---------------------------------------------------------------- sheets

/** Everything about the channel being watched that isn't a button of its own, each with how it is now. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WatchOptions(st: TvState, onClose: () -> Unit) {
    val c = LocalContext.current.container; val tv = c.tv; val ch = st.channel ?: return
    val info by tv.info.collectAsStateWithLifecycle(); val prefs by c.tvChannels.prefs.collectAsStateWithLifecycle()
    val scheduled = rememberNowNext()[ch.id] != null
    var page by remember { mutableStateOf("") }; val back = { page = "" }
    when (page) {
        "sound" -> { TracksSheet(st, subtitles = false, onClose = back); return }
        "subtitles" -> { TracksSheet(st, subtitles = true, onClose = back); return }
        "size" -> { ChoiceDialog(stringResource(R.string.picture_size), sizeOptions(), st.size, back, stringResource(R.string.size_note)) { tv.setSize(it) }; return }
        "quality" -> { ChoiceDialog(stringResource(R.string.t_quality), heightOptions(st), st.chosenHeight, back, stringResource(R.string.height_note)) { tv.setHeight(it) }; return }
        "source" -> { ChoiceDialog(stringResource(R.string.link_choice), sourceOptions(st), st.source, back, stringResource(R.string.source_note)) { tv.useSource(it) }; return }
        "schedule" -> { GuidePicker(ch, back); return }
        "place" -> { PlaceSheet(ch, back); return }
        "details" -> { TvSheet(back) { Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 32.dp)) { PanelTitle(stringResource(R.string.stream_info)) { page = "" }; TvInfoPanel(info, st.soundOnly) } }; return }
    }
    TvSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(stringResource(R.string.options_for_fmt, own(ch.displayName(isHebrew()))), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
            val auto = info?.height?.let { stringResource(R.string.quality_auto_now_fmt, ltr("${it}p")) } ?: stringResource(R.string.quality_auto)
            OptionRow(stringResource(R.string.t_quality), if (st.soundOnly) stringResource(R.string.sound_only) else st.chosenHeight?.let { ltr("${it}p") } ?: auto) { page = "quality" }
            OptionRow(stringResource(R.string.info_sound), (st.audio.firstOrNull { it.selected } ?: st.audio.firstOrNull())?.let { t -> listOfNotNull(trackName(t, st.audio.indexOf(t)), info?.audioChannels?.let { channelsName(it) }).distinct().joinToString(", ") } ?: stringResource(R.string.one_sound_short)) { page = "sound" }
            OptionRow(stringResource(R.string.subtitles_word), st.subtitles.withIndex().firstOrNull { it.value.selected }?.let { trackName(it.value, it.index) } ?: stringResource(if (st.subtitles.isEmpty()) R.string.none_word else R.string.off_word)) { page = "subtitles" }
            val spare = ch.sources.size - 1
            OptionRow(stringResource(R.string.link_choice), if (spare > 0) (if (st.source == 0) stringResource(R.string.source_main) else stringResource(R.string.source_backup_fmt, st.source)) + ", " + androidx.compose.ui.res.pluralStringResource(R.plurals.backups_n, spare, spare) else stringResource(R.string.one_link)) { page = "source" }
            OptionRow(stringResource(R.string.picture_size), sizeOptions().first { it.value == st.size }.label) { page = "size" }
            OptionRow(stringResource(R.string.schedule_word), stringResource(if (prefs.channels[ch.id]?.guideId == "") R.string.schedule_no else if (prefs.channels[ch.id]?.guideId != null) R.string.picked_by_you else if (scheduled) R.string.schedule_found else R.string.none_word)) { page = "schedule" }
            OptionRow(stringResource(R.string.country_and_category), placeName(ch.country.orEmpty()) + ", " + categoryName(ch.category.orEmpty(), prefs.groupNames)) { page = "place" }
            OptionRow(stringResource(R.string.stream_details), info?.let { healthWord(it.health) } ?: "") { page = "details" }
            OptionRow(stringResource(R.string.last_channel), stringResource(R.string.last_channel_desc)) { tv.lastChannel(); onClose() }
            if (prefs.sorting == com.israeliradio.app.tv.TvSort.OWN) {
                OptionRow(stringResource(R.string.move_up_list), placeInList(ch)) { c.tvChannels.move(ch.id, -1, false) }
                OptionRow(stringResource(R.string.move_down_list), placeInList(ch)) { c.tvChannels.move(ch.id, 1, false) }
            }
            val hidden = stringResource(R.string.channel_hidden_fmt, own(ch.displayName(isHebrew())))
            OptionRow(stringResource(R.string.hide_channel), stringResource(R.string.hide_channel_desc)) { c.tvChannels.setHidden(ch.id, true); UndoNotes.say(hidden) { c.tvChannels.setHidden(ch.id, false) }; onClose() }
            OptionRow(stringResource(R.string.close_channel), stringResource(R.string.close_channel_desc)) { tv.stop(); onClose() }
            FilledTonalButton(onClick = onClose, modifier = Modifier.fillMaxWidth().padding(top = 18.dp).heightIn(min = 52.dp)) { Text(stringResource(R.string.close)) }
        }
    }
}

@Composable
internal fun OptionRow(title: String, value: String, onClick: () -> Unit) {
    if (LocalBox.current) { SettingsValue(title, value, onClick); return }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f)); Spacer(Modifier.width(12.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1.1f)); Spacer(Modifier.width(8.dp))
            Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = .4f)))
    }
}

/** A channel's own menu (long press or "More"): favorite, where it belongs, its schedule, its place in the list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChannelOptions(c: TvChannel, inFavorites: Boolean, onClose: () -> Unit) {
    val repo = LocalContext.current.container.tvChannels
    val prefs by repo.prefs.collectAsStateWithLifecycle()
    var page by remember { mutableStateOf("") }
    val moved = stringResource(R.string.moved_fmt, own(c.displayName(isHebrew())))
    when (page) { "guide" -> { GuidePicker(c, onClose); return }; "place" -> { PlaceSheet(repo.find(c.id) ?: c, onClose); return }; "check" -> { LinksSheet(repo.find(c.id) ?: c, onClose); return }
        "to" -> { TextDialog(stringResource(R.string.move_to_place), "", stringResource(R.string.move_to_place_note), KeyboardType.Number, stringResource(R.string.ok_word), onClose, stringResource(R.string.move_to_place_note)) { t -> t.toIntOrNull()?.let { val sort = prefs.sort; val was = prefs.order; repo.moveTo(c.id, it - 1); UndoNotes.say(moved) { repo.putOrder(sort, was) } } }; return } }
    val fav = c.id in prefs.favorites
    TvSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Text(c.displayName(isHebrew()), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            SettingsRow(stringResource(if (fav) R.string.remove_favorite else R.string.add_favorite), null, if (fav) R.drawable.ic_star else R.drawable.ic_star_border) { repo.toggleFavorite(c.id); onClose() }
            SettingsRow(stringResource(R.string.country_and_category), placeName(c.country.orEmpty()) + ", " + categoryName(c.category.orEmpty(), prefs.groupNames), R.drawable.ic_public) { page = "place" }
            SettingsRow(stringResource(R.string.choose_schedule), stringResource(R.string.choose_schedule_desc), R.drawable.ic_guide) { page = "guide" }
            val dead = c.sources.isNotEmpty() && c.sources.all { repo.links[it]?.ok == false }
            SettingsRow(stringResource(R.string.check_this), if (dead) stringResource(R.string.source_dead) else stringResource(R.string.check_this_desc), R.drawable.sym_check) { page = "check" }
            val own = prefs.sorting == com.israeliradio.app.tv.TvSort.OWN; val among = if (inFavorites) stringResource(R.string.tab_favorites) else placeName(c.country.orEmpty()) + ", " + categoryName(c.category.orEmpty(), prefs.groupNames)
            // (The order of the channels is moved by hand only when it is your own; favorites always are.)
            if (inFavorites || own) {
                SettingsRow(stringResource(R.string.move_up_list), stringResource(R.string.move_one_fmt, among) + " (" + placeInList(c, inFavorites) + ")", R.drawable.ic_arrow_up) { repo.move(c.id, -1, inFavorites) }
                SettingsRow(stringResource(R.string.move_down_list), stringResource(R.string.move_one_fmt, among), R.drawable.ic_arrow_down) { repo.move(c.id, 1, inFavorites) }
            }
            if (!inFavorites) SettingsRow(stringResource(R.string.move_to_place), stringResource(if (own) R.string.move_to_place_note else R.string.move_own_note), R.drawable.ic_swap_vert) { page = "to" }
            val hidden = stringResource(R.string.channel_hidden_fmt, own(c.displayName(isHebrew())))
            SettingsRow(stringResource(R.string.hide_channel), stringResource(R.string.hide_channel_desc), R.drawable.ic_close) { repo.setHidden(c.id, true); UndoNotes.say(hidden) { repo.setHidden(c.id, false) }; onClose() }
        }
    }
}

/** Tries a channel's links now, and shows for each of them what came of it and when. */
@Composable
private fun LinksSheet(c: TvChannel, onClose: () -> Unit) {
    val con = LocalContext.current.container; val repo = con.tvChannels; val book by repo.links.data.collectAsStateWithLifecycle(); val run by con.tvTest.state.collectAsStateWithLifecycle()
    var other by remember { mutableStateOf(false) }
    LaunchedEffect(c.id) { if (run.running) other = true else { con.tv.stop(); con.tvTest.startOne(c) } }
    TvSheet(onClose) { Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
        Text(c.displayName(isHebrew()), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (other) Text(stringResource(R.string.check_other), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
        if (run.running && !other) { Text(stringResource(R.string.testing_fmt, run.done, run.total), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)); androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp)) }
        c.sources.forEachIndexed { i, s -> val l = book.links[repo.links.key(s)]
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text((if (i == 0) stringResource(R.string.source_main) else stringResource(R.string.source_backup_fmt, i)), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(when { l == null -> stringResource(R.string.link_unknown); l.ok -> l.height?.let { stringResource(R.string.link_ok_fmt, ltr("${it}p")) } ?: stringResource(R.string.link_ok); else -> whyText(l.why) } + (l?.let { ". " + stringResource(R.string.checked_when_fmt, whenText(it.at)) } ?: ""), style = MaterialTheme.typography.bodyMedium, color = if (l?.ok == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        FilledTonalButton(onClick = onClose, modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 52.dp).boxFirst()) { Text(stringResource(R.string.done_word)) }
    } }
}

/** Corrects where a channel belongs: its country, category and language. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaceSheet(c: TvChannel, onClose: () -> Unit) {
    val repo = LocalContext.current.container.tvChannels
    val prefs by repo.prefs.collectAsStateWithLifecycle(); val all by repo.all.collectAsStateWithLifecycle()
    val now = all.firstOrNull { it.id == c.id } ?: c; val own = prefs.channels[c.id]
    var ask by remember { mutableStateOf("") }
    val locale = LocalConfiguration.current.locales[0]; val auto = stringResource(R.string.as_in_list)
    fun set(country: String? = own?.country, category: String? = own?.category, language: String? = own?.language) = repo.place(c.id, country, category, language)
    TvSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text(now.displayName(isHebrew()), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.place_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
            Box(Modifier.boxFirst()) { OptionRow(stringResource(R.string.country_word), placeName(now.country.orEmpty())) { ask = "country" } }
            OptionRow(stringResource(R.string.category_word), categoryName(now.category.orEmpty(), prefs.groupNames)) { ask = "category" }
            OptionRow(stringResource(R.string.language_word), now.languages.firstOrNull()?.let { languageName(it) } ?: stringResource(R.string.none_word)) { ask = "language" }
            if (own?.country != null || own?.category != null || own?.language != null) { val done = stringResource(R.string.place_reset_done); TextButton(onClick = { val was = own; set(null, null, null); UndoNotes.say(done) { set(was?.country, was?.category, was?.language) } }) { Text(stringResource(R.string.place_back_btn)) } }
            FilledTonalButton(onClick = onClose, modifier = Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 52.dp)) { Text(stringResource(R.string.done_word)) }
        }
    }
    val intl = stringResource(R.string.place_international); val other = stringResource(R.string.place_other)
    when (ask) {
        "country" -> {
            val by by repo.order.collectAsStateWithLifecycle(); val here = remember(all, by) { TvBrowse(all, order = by).countries.map { it.key }.filter { it.isNotEmpty() } }
            val rest = remember(here, locale) { java.util.Locale.getISOCountries().filter { it !in here }.sortedBy { placeName(it, locale, intl, other) } }
            ChoiceDialog(stringResource(R.string.country_word), listOf(ChoiceOption<String?>(null, auto, best = stringResource(R.string.place_best))) + (here + listOf(TvPlaces.INTERNATIONAL).filter { it !in here } + "" + rest).map { ChoiceOption<String?>(it, flagOf(it).let { f -> if (f.isEmpty()) "" else "$f " } + placeName(it, locale, intl, other)) }, own?.country, { ask = "" }) { set(country = it) }
        }
        "category" -> {
            val here = remember(all) { TvBrowse(all).categories.map { it.key } }
            ChoiceDialog(stringResource(R.string.category_word), listOf(ChoiceOption<String?>(null, auto, best = stringResource(R.string.place_best))) + (TvPlaces.CATEGORIES + here.filter { it !in TvPlaces.CATEGORIES && it.isNotEmpty() } + "").map { ChoiceOption<String?>(it, categoryName(it, prefs.groupNames)) }, own?.category, { ask = "" }) { set(category = it) }
        }
        "language" -> {
            val here = remember(all) { TvBrowse.languages(all) }
            val more = listOf("he", "en", "ar", "ru", "fr", "es", "de", "it", "pt", "tr", "uk", "ro", "pl", "fa", "hi", "zh", "ja", "ko", "am", "el", "nl")
            ChoiceDialog(stringResource(R.string.language_word), listOf(ChoiceOption<String?>(null, auto, best = stringResource(R.string.place_best))) + (here + more.filter { it !in here }).map { ChoiceOption<String?>(it, languageName(it)) }, own?.language, { ask = "" }) { set(language = it) }
        }
    }
}

/** Sound and subtitle tracks. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TracksSheet(st: TvState, subtitles: Boolean? = null, onClose: () -> Unit) {
    val tv = LocalContext.current.container.tv
    TvSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            if (subtitles != false) SettingsGroup(stringResource(R.string.subtitles_word)) {
                if (st.subtitles.isEmpty()) SettingsNote(stringResource(R.string.no_subtitles))
                else {
                    PickRow(stringResource(R.string.off_word), st.subtitles.none { it.selected }) { tv.setSubtitles(null); onClose() }
                    st.subtitles.forEachIndexed { i, t -> PickRow(trackName(t, i), t.selected) { tv.setSubtitles(t); onClose() } }
                }
            }
            if (subtitles != true) SettingsGroup(stringResource(R.string.info_sound)) {
                if (st.audio.size < 2) SettingsNote(stringResource(R.string.one_sound)) else st.audio.forEachIndexed { i, t -> PickRow(trackName(t, i), t.selected) { tv.setAudio(t); onClose() } }
            }
        }
    }
}

@Composable
internal fun trackName(t: TvTrack, i: Int): String =
    listOf(
        listOfNotNull(t.language?.takeIf { it != "und" }?.let { languageName(it) }, t.label?.let(::own)).distinctBy { it.lowercase().filter { c -> c.isLetterOrDigit() } }.joinToString(" · ").ifEmpty { stringResource(R.string.track_fmt, i + 1) },
        when (t.surround) { true -> stringResource(R.string.sound_surround); false -> stringResource(R.string.info_stereo); null -> "" },
    ).filter { it.isNotEmpty() }.joinToString(", ")

@Composable
internal fun PickRow(title: String, on: Boolean, desc: String? = null, /** why it is recommended */ best: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().semantics { selected(on) }.clickable(role = Role.RadioButton, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.RadioButton(selected = on, onClick = null); Spacer(Modifier.width(12.dp))
        ChoiceWords(title, desc, best)
    }
}

private fun androidx.compose.ui.semantics.SemanticsPropertyReceiver.selected(on: Boolean) { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = on }

@Composable
internal fun sizeOptions() = listOf(
    ChoiceOption(PictureSize.FIT, stringResource(R.string.size_fit), stringResource(R.string.size_fit_desc), stringResource(R.string.size_best)),
    ChoiceOption(PictureSize.FILL, stringResource(R.string.size_fill), stringResource(R.string.size_fill_desc)),
    ChoiceOption(PictureSize.STRETCH, stringResource(R.string.size_stretch), stringResource(R.string.size_stretch_desc)),
)

@Composable
internal fun heightOptions(st: TvState): List<ChoiceOption<Int?>> = listOf(ChoiceOption<Int?>(null, stringResource(R.string.quality_auto), stringResource(R.string.tv_quality_auto_desc), stringResource(R.string.height_best))) + st.heights.map { ChoiceOption<Int?>(it, ltr("${it}p"), if (it == st.heights.max() && st.heights.size > 1) stringResource(R.string.height_top) else if (it == st.heights.min() && st.heights.size > 1) stringResource(R.string.height_low) else null) }

/** A channel's links, each with what is known about it; the sharpest one that isn't known to be dead is recommended. */
@Composable
internal fun sourceOptions(st: TvState): List<ChoiceOption<Int>> {
    val repo = LocalContext.current.container.tvChannels; val ch = st.channel ?: return emptyList(); val seen = seen(ch.id)
    fun height(s: com.israeliradio.app.tv.TvSource) = com.israeliradio.app.tv.TvQuality.of(s, "", repo.links[s]?.height, seen[repo.links.key(s)])
    val fine = ch.sources.indices.filter { !ch.sources[it].special && !repo.isDead(ch.sources[it]) }
    val top = fine.maxOfOrNull { height(ch.sources[it]) ?: 0 } ?: 0
    val best = fine.firstOrNull { (height(ch.sources[it]) ?: 0) == top } ?: 0
    return ch.sources.mapIndexed { i, s ->
        val h = height(s)?.takeIf { it > 0 }?.let { ltr("${it}p") }
        ChoiceOption(
            i, (if (i == 0) stringResource(R.string.source_main) else stringResource(R.string.source_backup_fmt, i)) + when (s.name) { null -> ""; com.israeliradio.app.tv.M3uReader.SUBTITLED -> " · " + stringResource(R.string.with_subtitles); else -> " · " + s.name },
            if (repo.isDead(s)) stringResource(R.string.source_dead) else if (repo.links[s]?.height != null && h != null) stringResource(R.string.source_offers_fmt, h) else h?.let { stringResource(R.string.last_seen_fmt, it) },
            if (i != best || ch.sources.size < 2) null else if (best == 0) stringResource(R.string.source_best_main) else stringResource(R.string.source_best_seen),
        )
    }
}
/** The height of the picture each of a channel's links showed last time. */
@Composable private fun seen(id: String): Map<String, Int> = LocalContext.current.container.tvChannels.prefs.collectAsStateWithLifecycle().value.channels[id]?.seenBy.orEmpty()

/** Which of the guides' channels is this one, picked by hand. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GuidePicker(c: TvChannel, onClose: () -> Unit) {
    val con = LocalContext.current.container
    val prefs by con.tvChannels.prefs.collectAsStateWithLifecycle()
    val chosen = prefs.channels[c.id]?.guideId
    var q by remember { mutableStateOf("") }
    val found by produceState(emptyList<Pair<String, String>>(), q) { delay(200); value = runCatching { con.tvGuide.guideChannels(q.trim()) }.getOrDefault(emptyList()) }
    val pick: (String?) -> Unit = { con.tvGuide.pick(c.id, it); onClose() }
    TvSheet(onClose) {
        LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(.85f), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Text(stringResource(R.string.schedule_for_fmt, c.displayName(isHebrew())), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
                SearchField(q, { q = it }, stringResource(R.string.search_guide_channel), Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(8.dp))
                Box(Modifier.boxFirst()) { PickRow(stringResource(R.string.schedule_auto), chosen == null, stringResource(R.string.schedule_auto_desc), stringResource(R.string.schedule_best)) { pick(null) } }
                PickRow(stringResource(R.string.schedule_no), chosen == "", stringResource(R.string.schedule_no_desc)) { pick("") }
                SettingsNote(stringResource(R.string.schedule_pick_note))
            }
            itemsIndexed(found, key = { i, x -> "$i" + x.first }) { _, (id, name) -> PickRow(name, chosen == id, id.takeIf { it != name }) { pick(id) } }
        }
    }
}

/** TV above the tabs while you are elsewhere in the app: a small live picture, what's on, pause and close. */
@Composable
fun TvMiniBar(onOpen: () -> Unit) {
    val tv = LocalContext.current.container.tv
    val st by tv.state.collectAsStateWithLifecycle()
    val ch = st.channel ?: return
    val p = rememberNowNext()[ch.id]?.first
    val openLabel = stringResource(R.string.open_tv)
    val now = rememberNow()
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp)).clickable(onClickLabel = openLabel, onClick = onOpen)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TvPicture(Modifier.size(100.dp, 56.dp), forceFit = true)
            Spacer(Modifier.width(10.dp)); ChannelLogo(ch, 32.dp)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(p?.title ?: ch.displayName(isHebrew()), style = MaterialTheme.typography.bodyLarge.byContent(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (st.step != null) stepText(st.step) else if (p != null) ch.displayName(isHebrew()) else stringResource(R.string.tab_tv), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = tv::togglePlay) { Icon(painterResource(if (st.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play), stringResource(if (st.wantsToPlay) R.string.pause else R.string.play)) }
            IconButton(onClick = tv::stop) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close_channel)) }
        }
    }
}

/** The first visit: what to do, in one sentence. */
@Composable
internal fun NoChannelsYet(onSettings: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.ic_tv), null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp))
            val lost by LocalContext.current.container.tvChannels.lost.collectAsStateWithLifecycle()
            if (lost) Text(stringResource(R.string.lists_lost), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 14.dp))
            Text(stringResource(R.string.tv_empty), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            AddListButtons()
            
            TextButton(onClick = onSettings, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.tv_settings)) }
        }
    }
}

/** "3 of 12": where a channel is among those of its country and category (or your favorites). */
@Composable
internal fun placeInList(ch: TvChannel, favorites: Boolean = false): String {
    val repo = LocalContext.current.container.tvChannels
    val channels by repo.channels.collectAsStateWithLifecycle(); val prefs by repo.prefs.collectAsStateWithLifecycle()
    val ids = remember(channels, prefs.favorites, ch.id, favorites) { if (favorites) prefs.favorites.filter { f -> channels.any { it.id == f } } else channels.filter { it.country == ch.country && it.category == ch.category }.map { it.id } }
    val i = ids.indexOf(ch.id); return if (i < 0) "" else stringResource(R.string.source_of_fmt, i + 1, ids.size)
}
