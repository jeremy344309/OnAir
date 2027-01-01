package com.israeliradio.app.ui

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.ensureActive
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvProgram
import com.israeliradio.app.tv.TvRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class BoxSection(val label: Int, val icon: Int) {
    HOME(R.string.tab_home, R.drawable.ic_home), RADIO(R.string.tab_radio, R.drawable.ic_radio), TV(R.string.tab_tv, R.drawable.ic_tv),
    /** Inside TV now; the name stays for screens Android saved before the update. */
    GUIDE(R.string.tab_guide, R.drawable.ic_guide),
    LIBRARY(R.string.tab_media, R.drawable.ic_media), SEARCH(R.string.search_word, R.drawable.ic_search), SETTINGS(R.string.tab_settings, R.drawable.ic_settings),
}

/** The app on a TV box: a menu at the side, and everything by the remote control. */
@Composable
fun BoxMain(vm: PlayerViewModel) {
    val c = LocalContext.current.container; val tv = c.tv; val ctx = LocalContext.current
    val player by vm.ui.collectAsStateWithLifecycle()
    val st by tv.state.collectAsStateWithLifecycle()
    val channels by c.tvChannels.channels.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf(BoxSection.HOME) }
    var watching by rememberSaveable { mutableStateOf(false) }
    var radio by rememberSaveable { mutableStateOf(false) }
    var hold by remember { mutableStateOf<TvChannel?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val place = rememberBoxPlace()
    LaunchedEffect(Unit) { if (section == BoxSection.GUIDE) { place.mode = BoxMode.GUIDE; section = BoxSection.TV } }
    val keys = vm.boxKeys
    HideSystemBars(); RecordingEnds(vm)
    LaunchedEffect(Unit) { vm.openPlayerEvents.collect { watching = false; radio = true } }
    LaunchedEffect(Unit) { vm.openTvEvents.collect { radio = false; watching = tv.state.value.channel != null } }
    // (The channel that starts by itself doesn't keep back word of a newer version.)
    var byItself by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val last = c.tvChannels.lastToStart() ?: return@LaunchedEffect
        // (Unless something else was started, or another page opened, in the meantime.)
        if (tv.state.value.channel == null && !c.isRadioPlaying() && !c.tvTest.state.value.running && section == BoxSection.HOME) { tv.play(last); watching = true; byItself = true; delay(20_000); byItself = false }
    }
    val watch: (TvChannel) -> Unit = watch@{ ch -> if (ch.isVideo) { tv.play(ch); return@watch }; if (tv.state.value.channel?.id != ch.id || tv.state.value.gaveUp) tv.play(ch) else tv.resume(); radio = false; watching = true }

    // Keys that mean the same everywhere: channel numbers, channel up and down for the radio, play and pause.
    val number = remember { NumberEntry() }
    var lastKey by remember { mutableIntStateOf(0) }; var toMenu by remember { mutableStateOf(false) }
    val handler by rememberUpdatedState<(KeyEvent) -> Boolean>({ e ->
        if (e.action == KeyEvent.ACTION_DOWN) lastKey = e.keyCode
        if (e.action != KeyEvent.ACTION_DOWN) false
        else when (e.keyCode) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> if (st.channel != null) { tv.zap(1); true } else if (player.station != null) { vm.next(); true } else false
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (st.channel != null) { tv.zap(-1); true } else if (player.station != null) { vm.previous(); true } else false
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { if (st.channel != null) tv.togglePlay() else vm.togglePlay(); true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (st.channel != null) tv.resume() else if (!player.wantsToPlay) vm.togglePlay(); true }
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> { if (st.channel != null) tv.pause() else if (player.wantsToPlay) vm.togglePlay(); true }
            KeyEvent.KEYCODE_GUIDE -> { radio = false; place.mode = BoxMode.GUIDE; section = BoxSection.TV; true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (number.digits.isNotEmpty()) { val n = number.digits.toInt(); number.digits = ""; TvRepository.byNumber(channels, n)?.let(watch); true } else false
            else -> if (channels.isNotEmpty()) number.key(e.keyCode) else false
        }
    })
    DisposableEffect(Unit) { val h: (KeyEvent) -> Boolean = { handler(it) }; keys.push(h); onDispose { keys.pop(h) } }
    LaunchedEffect(number.digits) { if (number.digits.isNotEmpty()) { delay(1_800); val n = number.digits.toIntOrNull(); number.digits = ""; if (n != null) TvRepository.byNumber(channels, n)?.let(watch) } }

    // The search keeps its word while a channel it found is watched; from Radio's own field Back leads to Radio again.
    var kind by rememberSaveable { mutableIntStateOf(0) }; var q by rememberSaveable { mutableStateOf("") }; var fromRadio by rememberSaveable { mutableStateOf(false) }
    val menu = remember { FocusRequester() }; val selected = remember { FocusRequester() }; val content = remember { FocusRequester() }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    var onMenu by remember { mutableStateOf(false) }; var inContent by remember { mutableStateOf(false) }
    var enter by remember { mutableIntStateOf(0) }
    // First of all handlers: everything inside a page closes before this one is asked.
    BackHandler { if (fromRadio && section == BoxSection.SEARCH && !onMenu) { fromRadio = false; section = BoxSection.RADIO; enter++ } else if (!onMenu) { toMenu = true; runCatching { menu.requestFocus() } } else if (section != BoxSection.HOME) section = BoxSection.HOME else leaving = true }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // (Drawn above every page; a remote can't reach a button in time, so it only says what was done.)
        Box(Modifier.fillMaxSize().zIndex(5f), contentAlignment = Alignment.BottomCenter) { UndoBar(button = false) }
        UpdateNotice(vm, may = !(watching && st.channel != null && !byItself) && !radio)
        if (watching && st.channel != null) { BoxWatch(keys) { watching = false }; return@Box }
        if (radio && player.station != null) { BoxRadioPlayer(vm, player) { radio = false }; return@Box }
        LaunchedEffect(enter) {
            // (These two put the remote where it belongs themselves; this is only for when they have nothing to show.)
            if (section == BoxSection.TV) delay(1_000)
            if (enter > 0 || section == BoxSection.HOME) for (i in 0 until 25) { if (inContent) break; runCatching { content.requestFocus() }; delay(90) } }
        Row(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp)) {
            Column(Modifier.width(98.dp).fillMaxHeight().padding(end = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(clockTime(rememberNow(5_000)), maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                // Coming to the menu always lands on the page you are on.
                Column(Modifier.focusRequester(menu).focusProperties { onEnter = { selected.requestFocus() } }.onFocusChanged {
                    // A page that was just replaced takes the remote's place with it, and Android then picks the
                    // first thing on the screen: back to the page, unless you came to the menu yourself.
                    if (it.hasFocus && !onMenu) { if (toMenu || lastKey in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT || lastKey == 0) toMenu = false else enter++ }
                    onMenu = it.hasFocus
                }.focusGroup().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (s in BoxSection.entries.filter { it != BoxSection.GUIDE }) androidx.compose.runtime.key(s) { BoxCard({ if (s != section) inContent = false; fromRadio = false; section = s; enter++ }, Modifier.fillMaxWidth().then(if (s == section) Modifier.focusRequester(selected) else Modifier), selected = s == section, plain = true, shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(painterResource(s.icon), null, Modifier.size(24.dp))
                            Text(stringResource(s.label), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                        }
                    } }
                }
                // What plays stays in sight wherever you are.
                if (st.channel != null && !place.showsPicture && section != BoxSection.HOME) BoxCard({ watching = true }, Modifier.fillMaxWidth()) { TvPicture(Modifier.padding(4.dp).fillMaxWidth().aspectRatio(16f / 9f), forceFit = true) }
                else if (st.channel == null && player.station != null) BoxCard({ radio = true }, Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        StationLogo(player.station, 40.dp)
                        Text(player.title.orEmpty(), style = MaterialTheme.typography.labelSmall.byContent(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            // At the end of a page, down stays there: only left leads to the menu. (Answered here in every case, or
            // Android would look for the next thing on the whole screen by itself. A box of its own: the one
            // inside remembers its place when it is left, and there is room for only one such rule in a box.)
            Box(Modifier.weight(1f).fillMaxHeight()
                .onKeyEvent { e ->
                    val dir = when (e.nativeKeyEvent.keyCode) { KeyEvent.KEYCODE_DPAD_DOWN -> androidx.compose.ui.focus.FocusDirection.Down; KeyEvent.KEYCODE_DPAD_UP -> androidx.compose.ui.focus.FocusDirection.Up; else -> null }
                    if (dir == null || e.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) false else { focus.moveFocus(dir); true }
                }
                .focusProperties { onExit = { if (requestedFocusDirection == androidx.compose.ui.focus.FocusDirection.Down || requestedFocusDirection == androidx.compose.ui.focus.FocusDirection.Up) cancelFocusChange() } }.focusGroup()) {
            Box(Modifier.fillMaxSize().onFocusChanged { inContent = it.hasFocus }.focusRequester(content).focusRestorer().focusGroup()) {
                androidx.compose.runtime.key(section) {
                    when (section) {
                        BoxSection.HOME -> BoxHome(vm, player, onWatch = watch, onRadio = { vm.play(it) }, onTv = { section = BoxSection.TV; enter++ }, onRadioPlayer = { radio = true })
                        BoxSection.RADIO -> { val u by vm.user.collectAsStateWithLifecycle(); BrowseScreen(vm, player, u.favorites.map { it.id }.toSet(), u.myStreams, noMap = true, onSearch = { fromRadio = true; section = BoxSection.SEARCH; enter++ }) }
                        BoxSection.TV, BoxSection.GUIDE -> BoxTvSection(place) { ch, from -> tv.zapList = from.map { it.id }; watch(ch) }
                        BoxSection.LIBRARY -> LibraryScreen(vm, player)
                        BoxSection.SEARCH -> { val field: @Composable (Int) -> Unit = { hint -> SearchField(q, { q = it }, stringResource(hint)) }; val u by vm.user.collectAsStateWithLifecycle()
                            Column(Modifier.fillMaxSize()) {
                                Row(Modifier.padding(bottom = 10.dp).focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(R.string.search_every, R.string.search_song, R.string.tvnow_title).forEachIndexed { i, t -> BoxChip(stringResource(t), kind == i) { kind = i } } }
                                when (kind) { 1 -> SongsOnAirPage(vm, player, u.favorites.map { it.id }.toSet(), q, field); 2 -> TvNowPage(q, field) { ch, from -> tv.zapList = from.map { it.id }; watch(ch) }; else -> BoxSearch(vm, q.trim(), field, watch) }
                            } }
                        BoxSection.SETTINGS -> BoxSettings(vm) { if (!onMenu) { toMenu = true; runCatching { menu.requestFocus() } } else section = BoxSection.HOME }
                    }
                }
            } }
        }
        BoxNumber(number.digits, Modifier.align(Alignment.TopEnd).padding(horizontal = 48.dp, vertical = 27.dp))
    }
    hold?.let { ChannelMenu(it) { hold = null } }
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false }, title = { Text(stringResource(R.string.leave_title)) }, text = { Text(stringResource(R.string.leave_text)) },
        confirmButton = { TextButton(onClick = { leaving = false; ctx.activity()?.let { it.moveTaskToBack(true) } }) { Text(stringResource(R.string.leave_word)) } },
        dismissButton = { TextButton(onClick = { leaving = false }, modifier = Modifier.boxFirst()) { Text(stringResource(R.string.stay_word)) } },
    )
}

@Composable
private fun BoxSettings(vm: PlayerViewModel, onBack: () -> Unit) {
    val quality by vm.quality.collectAsStateWithLifecycle(); val lang by vm.songLanguage.collectAsStateWithLifecycle(); val lev by vm.leveler.collectAsStateWithLifecycle()
    val id by vm.songIdMode.collectAsStateWithLifecycle(); val viz by vm.visualizer.collectAsStateWithLifecycle(); val ph by vm.peoplePhotos.collectAsStateWithLifecycle(); val yr by vm.peopleYears.collectAsStateWithLifecycle()
    SettingsScreen(vm, quality, lang, lev, id, viz, ph, yr, isBox = true, onBack = onBack)
}

@Composable
private fun BoxHome(vm: PlayerViewModel, player: PlayerUi, onWatch: (TvChannel) -> Unit, onRadio: (com.israeliradio.app.data.Station) -> Unit, onTv: () -> Unit, onRadioPlayer: () -> Unit) {
    val c = LocalContext.current.container; val repo = c.tvChannels
    val channels by repo.channels.collectAsStateWithLifecycle(); val prefs by repo.prefs.collectAsStateWithLifecycle()
    val st by c.tv.state.collectAsStateWithLifecycle(); val user by vm.user.collectAsStateWithLifecycle(); val favNow by vm.favoritesNow.collectAsStateWithLifecycle()
    val lists by repo.lists.collectAsStateWithLifecycle(); val loaded by repo.loaded.collectAsStateWithLifecycle()
    val nowNext = rememberNowNext(); val now = rememberNow(); val hebrew = isHebrew()
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(user.favorites) { life.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { while (true) { runCatching { vm.refreshFavoritesNow(user.favorites) }; delay(60_000) } } }
    var hold by remember { mutableStateOf<TvChannel?>(null) }
    val last = st.channel ?: channels.firstOrNull { it.id == prefs.last }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
        if (player.station != null && st.channel == null) item(key = "radio") {
            BoxCard(onRadioPlayer, Modifier.fillMaxWidth()) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    val np = vm.nowPlaying.collectAsStateWithLifecycle().value?.takeIf { it.stationId == player.station.id }
                    SongArt(np?.song, player.station, 92.dp, corner = 14.dp); Spacer(Modifier.width(18.dp))
                    Column {
                        Text(player.station.displayName(hebrew), style = MaterialTheme.typography.bodyMedium)
                        Text(player.title.orEmpty(), style = MaterialTheme.typography.headlineSmall.byContent(), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(player.error ?: player.subtitle.orEmpty(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else if (last != null) item(key = "last") {
            val p = nowNext[last.id]?.first; val next = nowNext[last.id]?.second
            BoxCard({ onWatch(last) }, Modifier.fillMaxWidth(), onHold = { hold = last }) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(164.dp, 92.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black), contentAlignment = Alignment.Center) { if (st.channel != null) TvPicture(Modifier.fillMaxSize(), forceFit = true) else Icon(painterResource(R.drawable.ic_tv), null, Modifier.size(40.dp), tint = Color.White) }
                    Spacer(Modifier.width(18.dp)); ChannelLogo(last, 56.dp); Spacer(Modifier.width(16.dp))
                    Column {
                        Text(stringResource(R.string.continue_watching_fmt, own(last.displayName(hebrew))), style = MaterialTheme.typography.bodyMedium)
                        Text(p?.title ?: last.displayName(hebrew), style = MaterialTheme.typography.headlineSmall.byContent(), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val line = p?.let { minutesLeft(it, now) }; val then = next?.let { stringResource(R.string.next_at_fmt, clockTime(it.start), own(it.title)) }
                        Text(listOfNotNull(line, then).joinToString(". "), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        item(key = "update") { BoxUpdate(vm) }
        if (channels.isEmpty() && (!loaded || lists.isNotEmpty())) Unit else if (channels.isEmpty()) item(key = "notv") { BoxCard(onTv, Modifier.fillMaxWidth()) { Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) { Icon(painterResource(R.drawable.ic_tv), null, Modifier.size(32.dp)); Spacer(Modifier.width(16.dp)); Text(stringResource(R.string.box_add_tv), style = MaterialTheme.typography.titleMedium) } } }
        else item(key = "ontv") {
            Text(stringResource(R.string.on_tv_now), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
            val list = remember(channels, prefs.favorites, prefs.recent) { homeChannels(channels, prefs.favorites, prefs.recent) }
            LazyRow(Modifier.focusRestorer().focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(list, key = { it.id }) { ch ->
                    val p = nowNext[ch.id]?.first
                    BoxCard({ c.tv.zapList = list.map { it.id }; onWatch(ch) }, Modifier.width(196.dp), onHold = { hold = ch }) { focused ->
                        Column(Modifier.padding(8.dp)) {
                            ChannelPicture(ch, Modifier.fillMaxWidth().aspectRatio(16f / 9f), badge = 36.dp, calm = true)
                            Text(p?.title ?: ch.displayName(hebrew), style = MaterialTheme.typography.titleSmall.byContent(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                            Text(if (p != null) own(ch.displayName(hebrew)) + ", " + minutesLeft(p, now) else stringResource(R.string.no_schedule_short), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (p != null) ProgressLine(p.progress(now), Modifier.fillMaxWidth().padding(top = 5.dp), color = if (focused) androidx.compose.material3.LocalContentColor.current else MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
        if (user.favorites.isNotEmpty()) item(key = "fav") {
            Text(stringResource(R.string.radio_favorites), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
            LazyRow(Modifier.focusRestorer().focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(user.favorites, key = { it.id }) { s -> BoxStation(s, favNow[s.id]) { onRadio(s) } } }
        }
        if (user.recents.isNotEmpty()) item(key = "rec") {
            Text(stringResource(R.string.recent_stations), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
            LazyRow(Modifier.focusRestorer().focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(user.recents.take(15), key = { it.id }) { s -> BoxStation(s, null) { onRadio(s) } } }
        }
    }
    hold?.let { ChannelMenu(it) { hold = null } }
}

@Composable
private fun BoxStation(s: com.israeliradio.app.data.Station, line: String?, onClick: () -> Unit) {
    BoxCard(onClick, Modifier.width(132.dp)) {
        Column(Modifier.padding(8.dp)) {
            StationLogo(s, 116.dp, corner = 12.dp)
            Text(s.displayName(isHebrew()), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Text(line.orEmpty(), style = MaterialTheme.typography.labelMedium.byContent(), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A newer version: one press downloads and installs it. */
@Composable
private fun BoxUpdate(vm: PlayerViewModel) {
    val u by vm.updateState.collectAsStateWithLifecycle(); val scope = rememberCoroutineScope()
    val s = u
    val text = when (s) {
        is com.israeliradio.app.data.Updates.State.Available -> stringResource(R.string.update_banner_fmt, s.release.versionName) + " " + stringResource(R.string.update_install)
        is com.israeliradio.app.data.Updates.State.Downloading -> stringResource(R.string.update_downloading_fmt, (s.fraction * 100).toInt())
        is com.israeliradio.app.data.Updates.State.Ready -> stringResource(R.string.update_ready_fmt, s.release.versionName)
        else -> return
    }
    BoxCard({ if (s is com.israeliradio.app.data.Updates.State.Available) scope.launch { vm.installUpdate(s.release) } else if (s is com.israeliradio.app.data.Updates.State.Ready) vm.openInstaller(s) }, Modifier.fillMaxWidth()) {
        Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
    }
}

/** Channels, programmes and radio stations by name. */
@Composable
private fun BoxSearch(vm: PlayerViewModel, q: String, field: @Composable (Int) -> Unit, onWatch: (TvChannel) -> Unit) {
    val c = LocalContext.current.container
    val channels by c.tvChannels.channels.collectAsStateWithLifecycle()
    val nowNext = rememberNowNext(); val now = rememberNow(); val hebrew = isHebrew()
    val found = remember(q, channels) { com.israeliradio.app.tv.TvBrowse.search(channels, q) }
    val programs by produceState(emptyList<TvProgram>(), q) { val r = if (q.length < 2) emptyList() else runCatching { c.tvGuide.search(q) }.getOrDefault(emptyList()); ensureActive(); value = r }
    val stations by produceState<List<com.israeliradio.app.data.Station>?>(emptyList(), q) { value = null; val r = if (q.length < 2) emptyList() else runCatching { c.directory.search(q) }.getOrDefault(emptyList()); ensureActive(); value = r }
    // Something later on: its details first, never the channel by surprise.
    var later by remember { mutableStateOf<Pair<TvProgram, TvChannel>?>(null) }
    later?.let { (p, ch) -> AlertDialog(
        onDismissRequest = { later = null }, title = { Text(p.title) },
        text = { Column { Text(ch.displayName(hebrew) + ", " + dayName(java.time.Instant.ofEpochMilli(p.start).atZone(java.time.ZoneId.systemDefault()).toLocalDate()) + ", " + ltr(clockTime(p.start) + " – " + clockTime(p.end))); p.text?.let { Text(it, Modifier.padding(top = 8.dp), maxLines = 8, overflow = TextOverflow.Ellipsis) } } },
        confirmButton = { TextButton(onClick = { later = null; onWatch(ch) }) { Text(stringResource(R.string.play_channel_now_fmt, ch.displayName(hebrew))) } },
        dismissButton = { TextButton(onClick = { later = null }, modifier = Modifier.boxFirst()) { Text(stringResource(R.string.close)) } },
    ) }
    Column(Modifier.fillMaxSize()) {
        field(R.string.box_search_hint)
        LazyColumn(Modifier.fillMaxSize().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            if (found.isNotEmpty() || programs.isNotEmpty()) item { Text(stringResource(R.string.tab_tv), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
            items(found, key = { it.id }) { ch -> BoxLine(listOfNotNull(ch.number?.toString(), ch.displayName(hebrew)).joinToString("  "), nowNext[ch.id]?.first?.title) { onWatch(ch) } }
            val byId = channels.associateBy { it.id }
            items(programs) { p -> byId[p.channel]?.let { ch -> val live = p.on(now); BoxLine(p.title, own(ch.displayName(hebrew)) + ", " + if (p.on(now)) stringResource(R.string.now) else dayName(java.time.Instant.ofEpochMilli(p.start).atZone(java.time.ZoneId.systemDefault()).toLocalDate()) + " " + clockTime(p.start)) { if (live) onWatch(ch) else later = p to ch } } }
            val list = stations
            if (list == null) item { LoadingBox() }
            else if (list.isNotEmpty()) { item { Text(stringResource(R.string.tab_radio), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }; items(list.take(40)) { s -> BoxLine(s.displayName(hebrew), stationSubtitle(s)) { vm.play(s, list) } } }
            else if (q.length >= 2 && found.isEmpty() && programs.isEmpty()) item { MessageBox(stringResource(R.string.nothing_found)) }
        }
    }
}

@Composable
private fun BoxLine(title: String, sub: String?, onClick: () -> Unit) = BoxCard(onClick, Modifier.fillMaxWidth()) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 9.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium.byContent(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!sub.isNullOrBlank()) Text(sub, style = MaterialTheme.typography.bodyMedium.byContent(), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The radio player, full screen: the cover and its buttons beside the four tabs. */
@Composable
private fun BoxRadioPlayer(vm: PlayerViewModel, player: PlayerUi, onLeave: () -> Unit) {
    val now by vm.nowPlaying.collectAsStateWithLifecycle(); val user by vm.user.collectAsStateWithLifecycle()
    val saved = remember(user.savedSongs) { user.savedSongs.map { it.song.key }.toSet() }
    var more by remember { mutableStateOf(false) }
    BackHandler(onBack = onLeave)
    Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp)) {
        PlayerHeader(vm, player) { more = true }
        Box(Modifier.weight(1f)) {
            FullPlayer(vm, player, now, saved, user.favorites.any { it.id == player.station?.id }, { player.station?.let { vm.toggleFavorite(it) } }, more) { more = false }
        }
    }
}
