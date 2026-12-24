package com.israeliradio.app.ui

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvProgram
import com.israeliradio.app.tv.TvRepository
import com.israeliradio.app.tv.TvState
import kotlinx.coroutines.delay

private enum class Over { CHANNELS, GUIDE, INFO }

/** Channel number typed on the remote, over whatever is on the screen. */
@Composable
internal fun BoxNumber(digits: String, modifier: Modifier = Modifier) {
    if (digits.isEmpty()) return
    Text(
        digits, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, color = Color.White,
        modifier = modifier.clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = .75f)).padding(horizontal = 26.dp, vertical = 10.dp),
    )
}

/** Digits of the remote gathered into a channel number. */
internal class NumberEntry { var digits by mutableStateOf(""); fun key(code: Int): Boolean {
    val n = when (code) { in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> code - KeyEvent.KEYCODE_0; in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> code - KeyEvent.KEYCODE_NUMPAD_0; else -> return false }
    if (digits.isEmpty() && n == 0) return true
    digits = (digits + n).takeLast(4); return true
} }

/**
 * Watching on a TV: the picture fills the screen. OK shows the bar, up and down change the channel,
 * left opens the list, numbers jump to a channel, Back closes one thing at a time.
 */
@Composable
fun BoxWatch(keys: BoxKeys, onLeave: () -> Unit) {
    val c = LocalContext.current.container; val tv = c.tv; val repo = c.tvChannels
    val st by tv.state.collectAsStateWithLifecycle()
    val info by tv.info.collectAsStateWithLifecycle()
    val channels by repo.channels.collectAsStateWithLifecycle()
    val prefs by repo.prefs.collectAsStateWithLifecycle()
    val nowNext = rememberNowNext(); val now = rememberNow()
    var bar by remember { mutableStateOf(false) }
    var banner by remember { mutableStateOf(true) }
    var touched by remember { mutableIntStateOf(0) }
    var over by remember { mutableStateOf<Over?>(null) }
    var dialog by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    var hold by remember { mutableStateOf<TvChannel?>(null) }; var holdFav by remember { mutableStateOf(false) }
    val number = remember { NumberEntry() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val noChannel = stringResource(R.string.no_channel_fmt)
    val rest = remember { FocusRequester() }
    fun jump() { val n = number.digits.toIntOrNull(); number.digits = ""; if (n != null) TvRepository.byNumber(channels, n)?.let { tv.play(it) } ?: run { note = noChannel.format(n) } }

    val handler by rememberUpdatedState<(KeyEvent) -> Boolean>({ e ->
        if (e.action != KeyEvent.ACTION_DOWN) false
        else {
            touched++
            val quiet = over == null && !bar && !st.gaveUp
            when (val k = e.keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> { tv.zap(1); true }
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> { tv.zap(-1); true }
                KeyEvent.KEYCODE_LAST_CHANNEL -> { tv.lastChannel(); true }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { tv.togglePlay(); bar = true; true }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { tv.resume(); true }
                KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> { tv.pause(); bar = true; true }
                KeyEvent.KEYCODE_MEDIA_NEXT -> { tv.zap(1); true }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { tv.zap(-1); true }
                KeyEvent.KEYCODE_INFO -> { bar = false; over = if (over == Over.INFO) null else Over.INFO; true }
                KeyEvent.KEYCODE_GUIDE -> { bar = false; over = if (over == Over.GUIDE) null else Over.GUIDE; true }
                KeyEvent.KEYCODE_CAPTIONS -> { dialog = "subs"; true }
                KeyEvent.KEYCODE_MENU -> { over = null; bar = true; true }
                KeyEvent.KEYCODE_DPAD_UP -> if (over == null) { tv.zap(1); true } else false
                KeyEvent.KEYCODE_DPAD_DOWN -> if (over == null) { tv.zap(-1); true } else false
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A ->
                    if (e.repeatCount > 0 && over == null) true else if (number.digits.isNotEmpty()) { jump(); true } else if (quiet) { bar = true; true } else false
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (!quiet) false else { if ((k == KeyEvent.KEYCODE_DPAD_LEFT) != rtl) over = Over.CHANNELS else bar = true; true }
                else -> if (over == null) number.key(k) else false
            }
        }
    })
    DisposableEffect(Unit) { val h: (KeyEvent) -> Boolean = { handler(it) }; keys.push(h); onDispose { keys.pop(h) } }
    LaunchedEffect(number.digits) { if (number.digits.isNotEmpty()) { delay(1_800); jump() } }
    LaunchedEffect(note) { if (note != null) { delay(2_000); note = null } }
    LaunchedEffect(st.channel?.id) { banner = true; delay(4_500); banner = false }
    LaunchedEffect(bar, touched, st.wantsToPlay) { if (bar && st.wantsToPlay) { delay(7_000); bar = false } }
    // Nothing on the screen to stand on: the picture itself keeps the remote.
    LaunchedEffect(bar, over, st.gaveUp) { if (!bar && over == null && !st.gaveUp) runCatching { rest.requestFocus() } }
    LaunchedEffect(st.channel == null) { if (st.channel == null) { delay(300); if (tv.state.value.channel == null) onLeave() } }
    BackHandler { when { over != null -> over = null; bar -> bar = false; number.digits.isNotEmpty() -> number.digits = ""; else -> onLeave() } }
    MatchRefreshRate(prefs.matchRefresh, info?.fps)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                TvPicture(Modifier.fillMaxSize())
                Box(Modifier.size(1.dp).focusRequester(rest).focusProperties { canFocus = !bar && over == null && !st.gaveUp }.focusable())
                TvTrouble(tv, st, Modifier.align(Alignment.Center), buttons = over == null && !bar)
                androidx.compose.animation.AnimatedVisibility((bar || banner || !st.wantsToPlay && !st.gaveUp) && over == null, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
                    WatchBar(st, nowNext[st.channel?.id], now, streamTag(info, st.soundOnly), st.channel?.id in prefs.favorites, buttons = bar) { a ->
                        when (a) {
                            "channels" -> { bar = false; over = Over.CHANNELS }
                            "guide" -> { bar = false; over = Over.GUIDE }
                            "info" -> { bar = false; over = Over.INFO }
                            "last" -> tv.lastChannel()
                            "fav" -> st.channel?.let { repo.toggleFavorite(it.id) }
                            "play" -> tv.togglePlay()
                            else -> dialog = a
                        }
                    }
                }
                if (over == Over.CHANNELS) Row(Modifier.fillMaxHeight().width(640.dp).background(Color.Black.copy(alpha = .82f)).padding(start = 48.dp, top = 27.dp, bottom = 27.dp, end = 16.dp)) {
                    BoxChannels(onPlay = { tv.play(it); over = null }, onHold = { x, f -> hold = x; holdFav = f }, onStand = {})
                }
                if (over == Over.GUIDE) Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.weight(.34f))
                    Box(Modifier.weight(.66f).fillMaxWidth().background(Color.Black.copy(alpha = .84f)).padding(start = 32.dp, end = 32.dp, top = 10.dp)) {
                        BoxGuide(tv = true, compact = true, onTv = { tv.play(it); over = null }, onRadio = {}, onHold = { hold = it; holdFav = false })
                    }
                }
            }
            if (over == Over.INFO) BoxInfoPanel(Modifier.width(400.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surface).padding(start = 20.dp, end = 32.dp, top = 27.dp, bottom = 27.dp))
        }
        BoxNumber(number.digits, Modifier.align(Alignment.TopEnd).padding(horizontal = 48.dp, vertical = 27.dp))
        note?.let { Text(it, color = Color.White, style = MaterialTheme.typography.titleLarge, modifier = Modifier.align(Alignment.TopCenter).padding(top = 40.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = .75f)).padding(horizontal = 22.dp, vertical = 12.dp)) }
    }
    val close = { dialog = "" }
    when (dialog) {
        "subs" -> TrackDialog(st, subtitles = true, close)
        "audio" -> TrackDialog(st, subtitles = false, close)
        "size" -> ChoiceDialog(stringResource(R.string.picture_size), sizeOptions(), st.size, close) { tv.setSize(it) }
        "source" -> ChoiceDialog(stringResource(R.string.t_source), sourceOptions(st), st.source, close) { tv.useSource(it) }
        "quality" -> ChoiceDialog(stringResource(R.string.t_quality), heightOptions(st), st.chosenHeight, close) { tv.setHeight(it) }
    }
    hold?.let { BoxChannelMenu(it, holdFav) { hold = null } }
}

/** Subtitle or sound tracks, as one list. */
@Composable
private fun TrackDialog(st: TvState, subtitles: Boolean, onClose: () -> Unit) {
    val tv = LocalContext.current.container.tv
    val list = if (subtitles) st.subtitles else st.audio
    val options = (if (subtitles) listOf(ChoiceOption("", stringResource(R.string.off_word), if (list.isEmpty()) stringResource(R.string.no_subtitles) else null)) else emptyList()) +
        list.mapIndexed { i, t -> ChoiceOption(t.id, trackName(t, i)) }
    if (options.isEmpty()) { ChoiceDialog(stringResource(R.string.info_sound), listOf(ChoiceOption("", stringResource(R.string.one_sound))), "", onClose) {}; return }
    ChoiceDialog(stringResource(if (subtitles) R.string.subtitles_word else R.string.info_sound), options, list.firstOrNull { it.selected }?.id ?: "", onClose) { id ->
        val t = list.firstOrNull { it.id == id }
        if (subtitles) tv.setSubtitles(t) else if (t != null) tv.setAudio(t)
    }
}

/** What's on, how far it is, and (after OK) the buttons. */
@Composable
private fun WatchBar(st: TvState, on: Pair<TvProgram?, TvProgram?>?, now: Long, tag: String, favorite: Boolean, buttons: Boolean, onAction: (String) -> Unit) {
    val ch = st.channel ?: return
    val p = on?.first; val name = ch.displayName(isHebrew())
    Column(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .78f)).padding(horizontal = 48.dp).padding(top = 16.dp, bottom = 27.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ch.number?.let { Text(it.toString(), color = Color.White, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold); Spacer(Modifier.width(18.dp)) }
            Column(Modifier.weight(1f)) {
                Text(p?.title ?: name, color = Color.White, style = MaterialTheme.typography.titleLarge.byContent(), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val next = on?.second?.let { stringResource(R.string.next_at_fmt, clockTime(it.start), own(it.title)) }
                Text(listOfNotNull(own(name).takeIf { p != null }, next).joinToString(". "), color = Color.White.copy(alpha = .84f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(tag, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        if (p != null) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(clockTime(p.start), color = Color.White, style = MaterialTheme.typography.labelLarge)
            LinearProgressIndicator({ p.progress(now) }, Modifier.weight(1f).padding(horizontal = 12.dp).height(5.dp), color = MaterialTheme.colorScheme.primary, trackColor = Color.White.copy(alpha = .3f), drawStopIndicator = {})
            Text(clockTime(p.end), color = Color.White, style = MaterialTheme.typography.labelLarge)
        }
        if (buttons) Row(Modifier.fillMaxWidth().padding(top = 14.dp).focusGroup(), Arrangement.SpaceBetween) {
            WatchButton(R.drawable.sym_queue_music, R.string.channels_word, Modifier.boxFirst()) { onAction("channels") }
            WatchButton(if (st.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play, if (st.wantsToPlay) R.string.pause else R.string.play) { onAction("play") }
            WatchButton(R.drawable.ic_guide, R.string.tab_guide) { onAction("guide") }
            WatchButton(R.drawable.ic_replay, R.string.last_channel) { onAction("last") }
            WatchButton(if (favorite) R.drawable.ic_star else R.drawable.ic_star_border, if (favorite) R.string.in_favorites_station else R.string.favorite_word) { onAction("fav") }
            WatchButton(R.drawable.sym_lyrics, R.string.subtitles_word) { onAction("subs") }
            WatchButton(R.drawable.sym_volume_up, R.string.info_sound) { onAction("audio") }
            WatchButton(R.drawable.ic_fullscreen, R.string.picture_size) { onAction("size") }
            if (st.heights.size > 1) WatchButton(R.drawable.ic_tune, R.string.t_quality) { onAction("quality") }
            if (ch.sources.size > 1) WatchButton(R.drawable.ic_link, R.string.t_source) { onAction("source") }
            WatchButton(R.drawable.ic_info, R.string.stream_details) { onAction("info") }
        }
    }
}

@Composable
private fun WatchButton(icon: Int, label: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    Column(modifier.width(82.dp).onFocusChanged { focused = it.isFocused }.clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(if (focused) c.primary else Color.White.copy(alpha = .16f)), contentAlignment = Alignment.Center) { Icon(painterResource(icon), null, Modifier.size(24.dp), tint = if (focused) c.onPrimary else Color.White) }
        Text(stringResource(label), color = if (focused) Color.White else Color.White.copy(alpha = .8f), style = MaterialTheme.typography.labelMedium, fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(top = 5.dp))
    }
}

/** Groups on one side, their channels beside them. The remote starts on the channel being watched. */
@Composable
internal fun BoxChannels(modifier: Modifier = Modifier, groupWidth: Int = 160, onPlay: (TvChannel) -> Unit, onHold: (TvChannel, Boolean) -> Unit, onStand: (TvChannel) -> Unit) {
    val c = LocalContext.current.container; val repo = c.tvChannels; val tv = c.tv
    val channels by repo.channels.collectAsStateWithLifecycle()
    val prefs by repo.prefs.collectAsStateWithLifecycle()
    val st by tv.state.collectAsStateWithLifecycle()
    val nowNext = rememberNowNext(); val now = rememberNow()
    val groups = remember(channels, prefs.favorites, prefs.recent) { tvGroups(channels, prefs.favorites, prefs.recent) }
    val current = st.channel?.id ?: prefs.last
    var group by remember { mutableStateOf<String?>(null) }
    val shown = group?.takeIf { it in groups } ?: groups.firstOrNull { g -> g != GROUP_RECENT && channelsOf(g, channels, prefs.favorites, prefs.recent).any { it.id == current } } ?: groups.firstOrNull() ?: GROUP_ALL
    val list = remember(shown, channels, prefs.favorites, if (shown == GROUP_RECENT) prefs.recent else null) { channelsOf(shown, channels, prefs.favorites, prefs.recent) }
    val at = list.indexOfFirst { it.id == current }.coerceAtLeast(0)
    val state = remember(shown) { androidx.compose.foundation.lazy.LazyListState((at - 2).coerceAtLeast(0)) }
    val first = remember { FocusRequester() }; val listFocus = remember { FocusRequester() }
    LaunchedEffect(list, st.channel?.id) { tv.zapList = if (st.channel == null || list.any { it.id == st.channel?.id }) list.map { it.id } else emptyList() }
    LaunchedEffect(channels.isNotEmpty()) { repeat(8) { delay(70); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect } }
    // Hiding a channel takes its row away: the remote goes back to the list, not to nowhere.
    val count = list.size
    var before by remember(shown) { mutableIntStateOf(count) }
    LaunchedEffect(count) { if (count < before) { delay(120); runCatching { listFocus.requestFocus() } }; before = count }
    Row(modifier.fillMaxSize()) {
        LazyColumn(Modifier.width(groupWidth.dp).fillMaxHeight().focusRestorer().focusGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(groups, key = { _, g -> g }) { _, g ->
                BoxCard({ group = g; runCatching { listFocus.requestFocus() } }, Modifier.fillMaxWidth(), selected = g == shown, plain = true, shape = RoundedCornerShape(50), onFocus = { group = g }) {
                    Text(groupLabel(g, prefs.groupNames), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp))
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        if (list.isEmpty()) { MessageBox(stringResource(R.string.group_empty)); return@Row }
        LazyColumn(Modifier.weight(1f).fillMaxHeight().focusRequester(listFocus).focusRestorer(first).focusGroup(), state, verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
            itemsIndexed(list, key = { _, x -> x.id }) { i, x ->
                val p = nowNext[x.id]?.first; val name = x.displayName(isHebrew())
                BoxCard({ onPlay(x) }, Modifier.fillMaxWidth().then(if (i == at) Modifier.focusRequester(first) else Modifier), onHold = { onHold(x, shown == GROUP_FAVORITES) }, selected = x.id == st.channel?.id, onFocus = { onStand(x) }) {
                    val fg = LocalContentColor.current
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        x.number?.let { Text(it.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.widthIn(min = 44.dp)); Spacer(Modifier.width(8.dp)) }
                        Column(Modifier.weight(1f)) {
                            Text(p?.title ?: name, style = MaterialTheme.typography.titleMedium.byContent(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (p != null) own(name) + ", " + minutesLeft(p, now) else stringResource(R.string.no_schedule_channel), style = MaterialTheme.typography.bodyMedium, color = fg.copy(alpha = .78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (x.id in prefs.favorites) Icon(painterResource(R.drawable.ic_star), stringResource(R.string.in_favorites_station), Modifier.padding(start = 6.dp).size(18.dp))
                        prefs.channels[x.id]?.seenHeight?.let { Text(ltr("${it}p"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 10.dp)) }
                    }
                }
            }
        }
    }
}

/** Holding OK on a channel. */
@Composable
internal fun BoxChannelMenu(ch: TvChannel, inFavorites: Boolean = false, onClose: () -> Unit) {
    val repo = LocalContext.current.container.tvChannels
    val prefs by repo.prefs.collectAsStateWithLifecycle()
    var guide by remember { mutableStateOf(false) }
    if (guide) { GuidePicker(ch, onClose); return }
    val fav = ch.id in prefs.favorites
    AlertDialog(
        onDismissRequest = onClose, confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } }, title = { Text(ch.displayName(isHebrew())) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Box(Modifier.boxFirst().clip(RoundedCornerShape(12.dp))) { SettingsRow(stringResource(if (fav) R.string.remove_favorite else R.string.add_favorite), null, if (fav) R.drawable.ic_star else R.drawable.ic_star_border) { repo.toggleFavorite(ch.id); onClose() } }
                SettingsRow(stringResource(R.string.hide_channel), stringResource(R.string.hide_channel_desc), R.drawable.ic_close) { repo.setHidden(ch.id, true); onClose() }
                SettingsRow(stringResource(R.string.choose_schedule), null, R.drawable.ic_guide) { guide = true }
                SettingsRow(stringResource(R.string.move_up_list), null, R.drawable.ic_arrow_up) { repo.move(ch.id, -1, inFavorites) }
                SettingsRow(stringResource(R.string.move_down_list), null, R.drawable.ic_arrow_down) { repo.move(ch.id, 1, inFavorites) }
            }
        },
    )
}

/** The stream's details beside the picture; the line the remote is on is explained below. */
@Composable
private fun BoxInfoPanel(modifier: Modifier) {
    val tv = LocalContext.current.container.tv
    val info by tv.info.collectAsStateWithLifecycle(); val st by tv.state.collectAsStateWithLifecycle()
    var at by remember { mutableStateOf<StreamTerm?>(null) }
    val i = info
    Column(modifier) {
        Text(stringResource(R.string.stream_info), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (i == null) { LoadingBox(); return@Column }
        Text(healthWord(i.health) + ". " + healthReason(i.reason), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        Column(Modifier.weight(1f).padding(top = 6.dp).verticalScroll(rememberScrollState()).focusGroup()) {
            var n = 0
            for ((title, lines) in tvInfoLines(i, st.soundOnly)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 10.dp, top = 6.dp))
                for (l in lines) {
                    val here = at == l.term; val c = MaterialTheme.colorScheme
                    Row(
                        Modifier.fillMaxWidth().boxFirst(n++ == 0).clip(RoundedCornerShape(10.dp)).background(if (here) c.primary else Color.Transparent).onFocusChanged { if (it.isFocused) at = l.term }.focusable().padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(stringResource(l.term.label), style = MaterialTheme.typography.bodyMedium, color = if (here) c.onPrimary else c.onSurfaceVariant, modifier = Modifier.weight(.5f))
                        Text(l.value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = if (here) c.onPrimary else c.onSurface, textAlign = TextAlign.End, modifier = Modifier.weight(.5f))
                    }
                }
            }
        }
        at?.let {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(14.dp).heightIn(min = 90.dp)) {
                Text(stringResource(it.label), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Text(stringResource(it.meaning), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** The TV section of the menu: groups, channels, and beside them the picture and what comes next. */
@Composable
fun BoxTvSection(onWatch: () -> Unit) {
    val c = LocalContext.current.container; val tv = c.tv
    val all by c.tvChannels.all.collectAsStateWithLifecycle()
    val st by tv.state.collectAsStateWithLifecycle(); val info by tv.info.collectAsStateWithLifecycle()
    var stand by remember { mutableStateOf<TvChannel?>(null) }
    var hold by remember { mutableStateOf<TvChannel?>(null) }; var holdFav by remember { mutableStateOf(false) }
    if (all.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(48.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.ic_tv), null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.tv_empty), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 20.dp))
            AddListButtons()
        }
        return
    }
    Row(Modifier.fillMaxSize()) {
        BoxChannels(Modifier.weight(.7f), 144, onPlay = { if (tv.state.value.channel?.id != it.id || tv.state.value.gaveUp) tv.play(it); onWatch() }, onHold = { x, f -> hold = x; holdFav = f }, onStand = { stand = it })
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(.3f).fillMaxHeight()) {
            if (st.channel != null) { TvPicture(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)), forceFit = true); Spacer(Modifier.height(12.dp)) }
            (stand ?: st.channel)?.let { ch ->
                val version by c.tvGuide.version.collectAsStateWithLifecycle(); val now = rememberNow()
                val list by produceState(emptyList<TvProgram>(), ch.id, version) { delay(180); val t = System.currentTimeMillis(); value = runCatching { c.tvGuide.programs(t, t + 14 * 3600_000L, listOf(ch.id))[ch.id] }.getOrNull().orEmpty() }
                val on = list.firstOrNull { it.on(now) }
                Text(on?.title ?: ch.displayName(isHebrew()), style = MaterialTheme.typography.titleLarge.byContent(), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                on?.let { Text(ltr(clockTime(it.start) + " – " + clockTime(it.end)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                on?.text?.let { Text(it, style = MaterialTheme.typography.bodyMedium.byContent(), maxLines = if (st.channel == null) 7 else 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp)) }
                if (ch.id == st.channel?.id) Text(streamTag(info, st.soundOnly, withBitrate = true), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
                Spacer(Modifier.height(10.dp))
                for (p in list.filter { it.start > now }.take(4)) Row(Modifier.padding(vertical = 3.dp)) {
                    Text(clockTime(p.start), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(min = 62.dp)); Spacer(Modifier.width(8.dp))
                    Text(p.title, style = MaterialTheme.typography.bodyMedium.byContent(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.weight(1f))
                Text(stringResource(R.string.box_hint_list), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    hold?.let { BoxChannelMenu(it, holdFav) { hold = null } }
}

/** Switches the TV to a rate the pictures fit into (25 → 50 Hz). Only when chosen; the screen blinks once. */
@Composable
private fun MatchRefreshRate(on: Boolean, fps: Float?) {
    val act = LocalContext.current.activity() ?: return
    LaunchedEffect(on, fps) {
        val w = act.window; val d = androidx.core.view.ViewCompat.getDisplay(w.decorView) ?: return@LaunchedEffect
        // (No rate for a moment while a channel opens: that is no reason to switch back and forth.)
        if (on && fps == null) return@LaunchedEffect
        val want = if (on && fps != null) { delay(2_500); com.israeliradio.app.tv.fittingMode(d.mode.let { com.israeliradio.app.tv.ScreenMode(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) }, d.supportedModes.map { com.israeliradio.app.tv.ScreenMode(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) }, fps) } else null
        val a = w.attributes
        if (a.preferredDisplayModeId != (want ?: 0)) { a.preferredDisplayModeId = want ?: 0; w.attributes = a }
    }
    DisposableEffect(Unit) { onDispose { val a = act.window.attributes; if (a.preferredDisplayModeId != 0) { a.preferredDisplayModeId = 0; act.window.attributes = a } } }
}
