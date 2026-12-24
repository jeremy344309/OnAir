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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.PictureSize
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvProgram
import com.israeliradio.app.tv.TvState
import com.israeliradio.app.tv.TvTrack
import kotlinx.coroutines.delay
import kotlin.math.abs

/** The special "groups" next to the list's own. */
internal const val GROUP_FAVORITES = "*fav"
internal const val GROUP_RECENT = "*recent"
internal const val GROUP_ALL = "*all"

/** The channel lists to choose from: favorites and recent when there are any, then the list's own groups. */
internal fun tvGroups(channels: List<TvChannel>, favorites: List<String>, recent: List<String>): List<String> = buildList {
    if (channels.any { it.id in favorites }) add(GROUP_FAVORITES)
    addAll(channels.map { it.group }.filter { it.isNotBlank() }.distinct())
    if (channels.count { it.id in recent } > 1) add(GROUP_RECENT)
    if (size != 1 || channels.any { it.group.isBlank() }) add(GROUP_ALL)
}

internal fun channelsOf(group: String, channels: List<TvChannel>, favorites: List<String>, recent: List<String>): List<TvChannel> = when (group) {
    GROUP_FAVORITES -> favorites.mapNotNull { id -> channels.firstOrNull { it.id == id } }
    GROUP_RECENT -> recent.mapNotNull { id -> channels.firstOrNull { it.id == id } }
    GROUP_ALL -> channels
    else -> channels.filter { it.group == group }
}

@Composable
internal fun groupLabel(g: String, names: Map<String, String>): String = when (g) {
    GROUP_FAVORITES -> stringResource(R.string.tab_favorites); GROUP_RECENT -> stringResource(R.string.tab_recent); GROUP_ALL -> stringResource(R.string.all_channels); else -> names[g] ?: g
}

private enum class Panel { INFO, CHANNELS }

/**
 * The TV tab: the picture on top, then what's on, the groups and the channels. With the phone on
 * its side the picture fills the screen.
 */
@Composable
fun TvTab(full: Boolean, onFull: (Boolean) -> Unit, onSettings: () -> Unit, onGuide: (() -> Unit)?, onMini: (() -> Unit)?) {
    val c = LocalContext.current.container
    val tv = c.tv; val repo = c.tvChannels
    val channels by repo.channels.collectAsStateWithLifecycle()
    val all by repo.all.collectAsStateWithLifecycle()
    val prefs by repo.prefs.collectAsStateWithLifecycle()
    val st by tv.state.collectAsStateWithLifecycle()
    val info by tv.info.collectAsStateWithLifecycle()
    val nowNext = rememberNowNext()
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var showInfo by rememberSaveable { mutableStateOf(false) }
    var options by remember { mutableStateOf<TvChannel?>(null) }
    var more by remember { mutableStateOf(false) }

    if (all.isEmpty()) { NoChannelsYet(onSettings); return }
    val groups = remember(channels, prefs.favorites, prefs.recent) { tvGroups(channels, prefs.favorites, prefs.recent) }
    // (Stays put: marking a favorite mustn't switch the list you are looking at.)
    LaunchedEffect(groups.isNotEmpty()) { if (group == null) group = groups.firstOrNull { g -> st.channel != null && g != GROUP_RECENT && channelsOf(g, channels, prefs.favorites, prefs.recent).any { it.id == st.channel?.id } } ?: groups.firstOrNull() }
    val shownGroup = group?.takeIf { it in groups } ?: groups.firstOrNull() ?: GROUP_ALL
    val list = remember(shownGroup, channels, prefs.favorites, if (shownGroup == GROUP_RECENT) prefs.recent else null) { channelsOf(shownGroup, channels, prefs.favorites, prefs.recent) }
    // CH+ and the swipe go through the list you are looking at.
    LaunchedEffect(list, st.channel?.id) { tv.zapList = if (list.any { it.id == st.channel?.id } || st.channel == null) list.map { it.id } else emptyList() }
    LaunchedEffect(Unit) { repo.awaitLoaded(); val p = repo.prefs.value; if (p.startOnLast && tv.state.value.channel == null && !c.isRadioPlaying()) repo.all.value.firstOrNull { it.id == p.last }?.let { tv.play(it) } }
    val picture = remember { movableContentOf<Modifier> { m -> TvPicture(m) } }
    val play: (TvChannel) -> Unit = { ch -> if (tv.state.value.channel?.id != ch.id || tv.state.value.gaveUp) tv.play(ch) else tv.resume() }
    val channel = st.channel

    if (full && channel != null) {
        FullScreenTv(st, nowNext[channel.id], list, nowNext, picture, onExit = { onFull(false) }, onPlay = play, onGuide = onGuide, onMini = onMini, onMore = { more = true })
    } else BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 720.dp || maxWidth > maxHeight * 1.2f
        val head: @Composable () -> Unit = {
            if (channel != null) WatchingHeader(st, nowNext[channel.id], channel.id in prefs.favorites, onFull = { onFull(true) }, onMini = onMini, onMore = { more = true })
        }
        val picBox: @Composable (Modifier) -> Unit = { m -> PictureBox(st, info, m, picture, showInfo, onInfo = { showInfo = !showInfo }, onFull = { onFull(true) }) }
        val body: @Composable () -> Unit = {
            if (showInfo && channel != null) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 24.dp)) {
                PanelTitle(stringResource(R.string.stream_info)) { showInfo = false }
                TvInfoPanel(info, st.soundOnly)
            } else Column(Modifier.fillMaxSize()) {
                if (channel != null && !wide) head()
                if (searching) TvSearch(channels, nowNext, onClose = { searching = false }, onPlay = play)
                else {
                    GroupChips(groups, shownGroup, prefs.groupNames, onSearch = { searching = true }) { group = it }
                    ChannelList(list, st, nowNext, prefs.favorites, prefs.channels.mapValues { it.value.seenHeight }, onPlay = play) { options = it }
                }
            }
        }
        when {
            channel == null -> Column(Modifier.fillMaxSize()) {
                OnAirTopBar(stringResource(R.string.tab_tv)) { TextButton(onClick = onSettings) { Text(stringResource(R.string.tv_settings)) } }
                body()
            }
            wide -> Row(Modifier.fillMaxSize().statusBarsPadding()) {
                Column(Modifier.weight(.52f).verticalScroll(rememberScrollState())) { picBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f)); head() }
                Box(Modifier.weight(.48f)) { body() }
            }
            else -> Column(Modifier.fillMaxSize().background(Color.Transparent)) {
                Spacer(Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding())
                picBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                body()
            }
        }
        BackHandler(enabled = searching || showInfo) { if (showInfo) showInfo = false else searching = false }
    }
    options?.let { ChannelOptions(it, shownGroup == GROUP_FAVORITES) { options = null } }
    if (more && channel != null) MoreTvSheet(st, onSettings = { more = false; onFull(false); onSettings() }, onInfo = { more = false; onFull(false); showInfo = true }) { more = false }
}

@Composable
private fun PanelTitle(text: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
    }
}

/** The picture in the page, with the tag that opens the stream's details. */
@Composable
private fun PictureBox(st: TvState, info: com.israeliradio.app.tv.TvStreamInfo?, modifier: Modifier, picture: @Composable (Modifier) -> Unit, infoOpen: Boolean, onInfo: () -> Unit, onFull: () -> Unit) {
    val tv = LocalContext.current.container.tv
    var buttons by remember(st.channel?.id) { mutableStateOf(false) }
    LaunchedEffect(buttons, st.wantsToPlay) { if (buttons && st.wantsToPlay) { delay(3_500); buttons = false } }
    Box(modifier) {
        picture(Modifier.fillMaxSize())
        val showLabel = stringResource(R.string.show_buttons)
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onDoubleTap = { onFull() }) { buttons = !buttons } }.semantics { onClick(showLabel) { buttons = !buttons; true } })
        TvTrouble(tv, st, Modifier.align(Alignment.Center).padding(8.dp))
        androidx.compose.animation.AnimatedVisibility((buttons || !st.wantsToPlay) && !st.gaveUp && !st.buffering, Modifier.align(Alignment.Center), enter = fadeIn(), exit = fadeOut()) { PlayPause(st) { tv.togglePlay() } }
        CappedText(1.3f) {
            Row(
                Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(12.dp)).background(if (infoOpen) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = .62f))
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.stream_info), onClick = onInfo).heightIn(min = 36.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val fg = if (infoOpen) MaterialTheme.colorScheme.onPrimary else Color.White
                Icon(painterResource(R.drawable.ic_info), null, Modifier.size(16.dp), tint = fg); Spacer(Modifier.width(6.dp))
                Text(streamTag(info, st.soundOnly), color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun PlayPause(st: TvState, onClick: () -> Unit) {
    Box(Modifier.size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(painterResource(if (st.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play), stringResource(if (st.wantsToPlay) R.string.pause else R.string.play), Modifier.size(34.dp), tint = Color.White)
    }
}

/** What's on, and the buttons with their names. */
@Composable
private fun WatchingHeader(st: TvState, on: Pair<TvProgram?, TvProgram?>?, favorite: Boolean, onFull: () -> Unit, onMini: (() -> Unit)?, onMore: () -> Unit) {
    val c = LocalContext.current.container
    val ch = st.channel ?: return
    val name = ch.displayName(isHebrew()); val p = on?.first
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp)) { Column(Modifier.weight(1f)) {
            Text(p?.title ?: name, style = MaterialTheme.typography.titleLarge.byContent(), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val line = if (p != null) stringResource(R.string.until_fmt, own(name), clockTime(p.end)) else on?.second?.let { stringResource(R.string.next_fmt, own(it.title)) }
            line?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }; TextButton(onClick = onMore) { Text(stringResource(R.string.more)) } }
        CappedText(1.5f) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Named(R.drawable.ic_fullscreen, stringResource(R.string.full_screen), onFull)
                if (onMini != null && !st.soundOnly) Named(R.drawable.ic_pip, stringResource(R.string.mini_window), onMini)
                Named(if (favorite) R.drawable.ic_star else R.drawable.ic_star_border, stringResource(if (favorite) R.string.in_favorites_station else R.string.favorite_word)) { c.tvChannels.toggleFavorite(ch.id) }
                Named(R.drawable.sym_volume_up, stringResource(if (st.soundOnly) R.string.show_picture else R.string.sound_only)) { c.tv.setSoundOnly(!st.soundOnly) }
            }
        }
    }
}

@Composable
private fun Named(icon: Int, label: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        Icon(painterResource(icon), null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(label, maxLines = 1)
    }
}

@Composable
private fun GroupChips(groups: List<String>, shown: String, names: Map<String, String>, onSearch: () -> Unit, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onSearch) { Icon(painterResource(R.drawable.ic_search), stringResource(R.string.search_tv)) }
        for (g in groups) FilterChip(selected = g == shown, onClick = { onPick(g) }, label = { Text(groupLabel(g, names), maxLines = 1) })
    }
}

@Composable
private fun ChannelList(
    list: List<TvChannel>, st: TvState, nowNext: Map<String, Pair<TvProgram?, TvProgram?>>, favorites: List<String>, seen: Map<String, Int?>, dark: Boolean = false,
    state: LazyListState = rememberLazyListState(), onPlay: (TvChannel) -> Unit, onOptions: (TvChannel) -> Unit,
) {
    val now = rememberNow()
    if (list.isEmpty()) { MessageBox(stringResource(R.string.group_empty)); return }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(list, key = { _, c -> c.id }) { _, c -> TvChannelRow(c, c.id == st.channel?.id, nowNext[c.id]?.first, now, seen[c.id], c.id in favorites, dark, { onPlay(c) }) { onOptions(c) } }
    }
}

/** A channel: its number, what's on and for how long, and the picture quality seen last time. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvChannelRow(c: TvChannel, current: Boolean, p: TvProgram?, now: Long, seen: Int?, favorite: Boolean, dark: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val name = c.displayName(isHebrew())
    val bg = when { current -> cs.primaryContainer; dark -> Color.White.copy(alpha = .10f); else -> cs.surfaceContainerHigh }
    val fg = when { current -> cs.onPrimaryContainer; dark -> Color.White; else -> cs.onSurface }
    val soft = fg.copy(alpha = .78f)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(bg).combinedClickable(onLongClickLabel = stringResource(R.string.more_options), onLongClick = onLong, onClick = onClick)
            .heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        c.number?.let { Text(it.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = fg, modifier = Modifier.widthIn(min = 40.dp)); Spacer(Modifier.width(10.dp)) }
        Column(Modifier.weight(1f)) {
            Text(p?.title ?: name, style = MaterialTheme.typography.titleMedium.byContent(), fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (p != null) own(name) + ", " + minutesLeft(p, now) else stringResource(R.string.no_schedule_channel),
                style = MaterialTheme.typography.bodyMedium, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (favorite) Icon(painterResource(R.drawable.ic_star), stringResource(R.string.in_favorites_station), Modifier.padding(start = 6.dp).size(16.dp), tint = soft)
        seen?.let { Text(ltr("${it}p"), style = MaterialTheme.typography.labelLarge, color = soft, modifier = Modifier.padding(start = 8.dp)) }
    }
}

/** Search over channels and programmes. */
@Composable
private fun TvSearch(channels: List<TvChannel>, nowNext: Map<String, Pair<TvProgram?, TvProgram?>>, onClose: () -> Unit, onPlay: (TvChannel) -> Unit) {
    val c = LocalContext.current.container
    var q by rememberSaveable { mutableStateOf("") }
    val st by c.tv.state.collectAsStateWithLifecycle()
    val found = remember(q, channels) { searchChannels(channels, q) }
    val programs by produceState(emptyList<TvProgram>(), q, channels) { value = if (q.trim().length < 2) emptyList() else { delay(250); runCatching { c.tvGuide.search(q.trim()) }.getOrDefault(emptyList()) } }
    val now = rememberNow()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchField(q, { q = it }, stringResource(R.string.search_tv), Modifier.weight(1f))
            TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        }
        if (q.trim().length >= 2 && found.isEmpty() && programs.isEmpty()) MessageBox(stringResource(R.string.no_results))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(found, key = { _, x -> x.id }) { _, x -> TvChannelRow(x, x.id == st.channel?.id, nowNext[x.id]?.first, now, null, false, false, { onPlay(x) }) {} }
            val byId = channels.associateBy { it.id }
            itemsIndexed(programs, key = { i, p -> "p$i:${p.channel}:${p.start}" }) { _, p ->
                val ch = byId[p.channel] ?: return@itemsIndexed
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { onPlay(ch) }.padding(14.dp)) {
                    Text(p.title, style = MaterialTheme.typography.titleMedium.byContent(), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val day = java.time.Instant.ofEpochMilli(p.start).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                    Text(own(ch.displayName(isHebrew())) + ", " + (if (p.on(now)) stringResource(R.string.now) else dayName(day) + " " + clockTime(p.start)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Channels whose number or name (in either language) fits what was typed. */
internal fun searchChannels(channels: List<TvChannel>, q: String): List<TvChannel> {
    val t = q.trim(); if (t.isEmpty()) return emptyList()
    t.toIntOrNull()?.let { n -> channels.filter { it.number?.toString()?.startsWith(n.toString()) == true }.takeIf { it.isNotEmpty() }?.let { return it } }
    return channels.filter { it.name.contains(t, true) }.sortedBy { c -> c.names.minOf { n -> n.indexOf(t, ignoreCase = true).let { if (it < 0) 99 else it } } }
}

// ---------------------------------------------------------------- full screen

@Composable
private fun FullScreenTv(
    st: TvState, on: Pair<TvProgram?, TvProgram?>?, list: List<TvChannel>, nowNext: Map<String, Pair<TvProgram?, TvProgram?>>, picture: @Composable (Modifier) -> Unit,
    onExit: () -> Unit, onPlay: (TvChannel) -> Unit, onGuide: (() -> Unit)?, onMini: (() -> Unit)?, onMore: () -> Unit,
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
    LaunchedEffect(bars, poke, st.channel?.id, st.wantsToPlay) { if (bars && st.wantsToPlay) { delay(4_500); bars = false } }
    LaunchedEffect(st.channel?.id) { bars = true }
    LaunchedEffect(unlockShown, unlockAsked) { if (unlockShown) { delay(3_000); unlockShown = false } }
    LaunchedEffect(note) { if (note != null) { delay(1_200); note = null } }
    BackHandler { when { locked -> unlockShown = true; panel != null -> panel = null; else -> onExit() } }
    val volume = stringResource(R.string.volume_fmt); val fits = stringResource(R.string.size_fit); val fills = stringResource(R.string.size_fill)
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val size by rememberUpdatedState(st.size)
    Row(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            picture(Modifier.fillMaxSize())
            val showLabel = stringResource(R.string.show_buttons)
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(locked) {
                        if (locked) detectTapGestures { unlockShown = true; unlockAsked++ }
                        else detectTapGestures(onDoubleTap = {
                            val next = if (size == PictureSize.FIT) PictureSize.FILL else PictureSize.FIT
                            tv.setSize(next); note = if (next == PictureSize.FIT) fits else fills
                        }) { if (panel != null) panel = null else { bars = !bars; poke++ } }
                    }
                    .pointerInput(locked) {
                        if (locked) return@pointerInput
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
            note?.let { Text(it, color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.align(Alignment.TopCenter).padding(top = 84.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = .7f)).padding(horizontal = 18.dp, vertical = 8.dp)) }
            androidx.compose.animation.AnimatedVisibility(bars && !locked && panel == null, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
                Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .62f)).displayCutoutPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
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
                    BoxWithConstraints(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .72f)).displayCutoutPadding()) {
                        Row(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth).padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.SpaceBetween) {
                            BarButton(R.drawable.sym_queue_music, R.string.channels_word) { panel = Panel.CHANNELS }
                            BarButton(R.drawable.ic_replay, R.string.last_channel) { tv.lastChannel(); poke++ }
                            if (onGuide != null) BarButton(R.drawable.ic_guide, R.string.tab_guide) { onExit(); onGuide() }
                            BarButton(R.drawable.sym_lyrics, R.string.subtitles_word) { tracks = true }
                            BarButton(R.drawable.sym_volume_up, if (st.soundOnly) R.string.show_picture else R.string.sound_only) { tv.setSoundOnly(!st.soundOnly); poke++ }
                            BarButton(R.drawable.ic_fullscreen, if (st.size == PictureSize.FIT) R.string.fill_screen else R.string.fit_screen) { tv.setSize(if (st.size == PictureSize.FIT) PictureSize.FILL else PictureSize.FIT); poke++ }
                            if (onMini != null && !st.soundOnly) BarButton(R.drawable.ic_pip, R.string.mini_window) { onMini() }
                            BarButton(R.drawable.ic_lock, R.string.lock_touch) { locked = true; bars = false; unlockShown = true }
                            BarButton(R.drawable.ic_more_vert, R.string.more) { onMore() }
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
                    ChannelList(list, st, nowNext, prefs.favorites, prefs.channels.mapValues { it.value.seenHeight }, state = rememberLazyListState((at - 1).coerceAtLeast(0)), onPlay = onPlay) {}
                }
            }
        }
    }
    if (tracks) TracksSheet(st) { tracks = false }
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

/** Sound and subtitle tracks. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TracksSheet(st: TvState, onClose: () -> Unit) {
    val tv = LocalContext.current.container.tv
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            SettingsGroup(stringResource(R.string.subtitles_word)) {
                if (st.subtitles.isEmpty()) SettingsNote(stringResource(R.string.no_subtitles))
                else {
                    PickRow(stringResource(R.string.off_word), st.subtitles.none { it.selected }) { tv.setSubtitles(null); onClose() }
                    st.subtitles.forEachIndexed { i, t -> PickRow(trackName(t, i), t.selected) { tv.setSubtitles(t); onClose() } }
                }
            }
            SettingsGroup(stringResource(R.string.info_sound)) {
                if (st.audio.size < 2) SettingsNote(stringResource(R.string.one_sound)) else st.audio.forEachIndexed { i, t -> PickRow(trackName(t, i), t.selected) { tv.setAudio(t); onClose() } }
            }
        }
    }
}

@Composable
internal fun trackName(t: TvTrack, i: Int): String = listOfNotNull(t.language?.takeIf { it != "und" }?.let { languageName(it) }, t.label).distinctBy { it.lowercase() }.joinToString(" · ").ifEmpty { stringResource(R.string.track_fmt, i + 1) }

@Composable
internal fun PickRow(title: String, on: Boolean, desc: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().semantics { selected(on) }.clickable(role = Role.RadioButton, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.RadioButton(selected = on, onClick = null); Spacer(Modifier.width(12.dp))
        Column { Text(title, style = MaterialTheme.typography.bodyLarge); desc?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
    }
}

private fun androidx.compose.ui.semantics.SemanticsPropertyReceiver.selected(on: Boolean) { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = on }

/** Everything about the channel being watched that isn't a button of its own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreTvSheet(st: TvState, onSettings: () -> Unit, onInfo: () -> Unit, onClose: () -> Unit) {
    val tv = LocalContext.current.container.tv
    var page by remember { mutableStateOf("") }
    when (page) {
        "tracks" -> { TracksSheet(st, onClose); return }
        "size" -> { ChoiceDialog(stringResource(R.string.picture_size), sizeOptions(), st.size, onClose) { tv.setSize(it) }; return }
        "quality" -> { ChoiceDialog(stringResource(R.string.t_quality), heightOptions(st), st.chosenHeight, onClose) { tv.setHeight(it) }; return }
        "source" -> { ChoiceDialog(stringResource(R.string.t_source), sourceOptions(st), st.source, onClose) { tv.useSource(it) }; return }
    }
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            SettingsRow(stringResource(R.string.stream_info), stringResource(R.string.stream_info_desc), R.drawable.ic_info) { onInfo() }
            SettingsRow(stringResource(R.string.subtitles_and_sound), null, R.drawable.sym_lyrics) { page = "tracks" }
            SettingsRow(stringResource(R.string.picture_size), sizeOptions().first { it.value == st.size }.label, R.drawable.ic_fullscreen) { page = "size" }
            if (st.heights.size > 1) SettingsRow(stringResource(R.string.t_quality), heightOptions(st).firstOrNull { it.value == st.chosenHeight }?.label, R.drawable.ic_tune) { page = "quality" }
            if ((st.channel?.sources?.size ?: 0) > 1) SettingsRow(stringResource(R.string.t_source), sourceOptions(st).getOrNull(st.source)?.label, R.drawable.ic_link) { page = "source" }
            SettingsRow(stringResource(R.string.last_channel), null, R.drawable.ic_replay) { tv.lastChannel(); onClose() }
            SettingsRow(stringResource(R.string.close_channel), null, R.drawable.ic_close) { tv.stop(); onClose() }
            SettingsRow(stringResource(R.string.tv_settings), null, R.drawable.ic_settings, chevron = true) { onSettings() }
        }
    }
}

@Composable
internal fun sizeOptions() = listOf(
    ChoiceOption(PictureSize.FIT, stringResource(R.string.size_fit), stringResource(R.string.size_fit_desc)),
    ChoiceOption(PictureSize.FILL, stringResource(R.string.size_fill), stringResource(R.string.size_fill_desc)),
    ChoiceOption(PictureSize.STRETCH, stringResource(R.string.size_stretch), stringResource(R.string.size_stretch_desc)),
)

@Composable
internal fun heightOptions(st: TvState): List<ChoiceOption<Int?>> = listOf(ChoiceOption<Int?>(null, stringResource(R.string.quality_auto), stringResource(R.string.tv_quality_auto_desc))) + st.heights.map { ChoiceOption<Int?>(it, ltr("${it}p")) }

@Composable
internal fun sourceOptions(st: TvState): List<ChoiceOption<Int>> = st.channel?.sources.orEmpty().mapIndexed { i, s ->
    ChoiceOption(i, (if (i == 0) stringResource(R.string.source_main) else stringResource(R.string.source_backup_fmt, i)) + when (s.name) { null -> ""; com.israeliradio.app.tv.M3uReader.SUBTITLED -> " · " + stringResource(R.string.with_subtitles); else -> " · " + s.name })
}

/** A channel's own menu (long press): favorite, hide, its place, its schedule. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChannelOptions(c: TvChannel, inFavorites: Boolean, onClose: () -> Unit) {
    val repo = LocalContext.current.container.tvChannels
    val prefs by repo.prefs.collectAsStateWithLifecycle()
    var guide by remember { mutableStateOf(false) }
    if (guide) { GuidePicker(c, onClose); return }
    val fav = c.id in prefs.favorites
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Text(c.displayName(isHebrew()), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            SettingsRow(stringResource(if (fav) R.string.remove_favorite else R.string.add_favorite), null, if (fav) R.drawable.ic_star else R.drawable.ic_star_border) { repo.toggleFavorite(c.id); onClose() }
            SettingsRow(stringResource(R.string.move_up_list), null, R.drawable.ic_arrow_up) { repo.move(c.id, -1, inFavorites) }
            SettingsRow(stringResource(R.string.move_down_list), null, R.drawable.ic_arrow_down) { repo.move(c.id, 1, inFavorites) }
            SettingsRow(stringResource(R.string.choose_schedule), stringResource(R.string.choose_schedule_desc), R.drawable.ic_guide) { guide = true }
            SettingsRow(stringResource(R.string.hide_channel), stringResource(R.string.hide_channel_desc), R.drawable.ic_close) { repo.setHidden(c.id, true); onClose() }
        }
    }
}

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
    ModalBottomSheet(onDismissRequest = onClose) {
        LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(.85f), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Text(stringResource(R.string.schedule_for_fmt, c.displayName(isHebrew())), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
                SearchField(q, { q = it }, stringResource(R.string.search_guide_channel), Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(8.dp))
                PickRow(stringResource(R.string.schedule_auto), chosen == null, stringResource(R.string.schedule_auto_desc)) { pick(null) }
                PickRow(stringResource(R.string.schedule_no), chosen == "") { pick("") }
            }
            itemsIndexed(found, key = { i, x -> "$i" + x.first }) { _, (id, name) -> PickRow(name, chosen == id, id.takeIf { it != name }) { pick(id) } }
        }
    }
}

/** The first visit: what to do, in one sentence. */
@Composable
private fun NoChannelsYet(onSettings: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(stringResource(R.string.tab_tv))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.ic_tv), null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.tv_empty), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            AddListButtons()
            TextButton(onClick = onSettings, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.tv_settings)) }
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
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp)).clickable(onClickLabel = openLabel, onClick = onOpen)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TvPicture(Modifier.size(100.dp, 56.dp), forceFit = true)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(p?.title ?: ch.displayName(isHebrew()), style = MaterialTheme.typography.bodyLarge.byContent(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (st.step != null) stepText(st.step) else if (p != null) ch.displayName(isHebrew()) else stringResource(R.string.tab_tv), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = tv::togglePlay) { Icon(painterResource(if (st.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play), stringResource(if (st.wantsToPlay) R.string.pause else R.string.play)) }
            IconButton(onClick = tv::stop) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close_channel)) }
        }
    }
}

/** Home's "On TV now": your favorite channels (or the first ones) with what's on. */
@Composable
fun OnTvNow(onAll: () -> Unit, onPlay: (TvChannel) -> Unit) {
    val repo = LocalContext.current.container.tvChannels
    val channels by repo.channels.collectAsStateWithLifecycle()
    val prefs by repo.prefs.collectAsStateWithLifecycle()
    val nowNext = rememberNowNext(); val now = rememberNow()
    if (channels.isEmpty()) return
    val list = remember(channels, prefs.favorites) { channelsOf(GROUP_FAVORITES, channels, prefs.favorites, emptyList()).ifEmpty { channels.take(12) } }
    RowHeader(stringResource(R.string.on_tv_now), action = stringResource(R.string.all_channels), onAction = onAll)
    androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(list, key = { _, c -> c.id }) { _, c ->
            val p = nowNext[c.id]?.first
            Column(Modifier.width(208.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { onPlay(c) }.padding(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(c.displayName(isHebrew()), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    p?.let { Text(minutesLeft(it, now), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                }
                Text(p?.title ?: stringResource(R.string.no_schedule_channel), style = MaterialTheme.typography.titleSmall.byContent(), minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 8.dp))
                LinearProgressIndicator(progress = { p?.progress(now) ?: 0f }, modifier = Modifier.fillMaxWidth().height(4.dp), drawStopIndicator = {})
            }
        }
    }
}
