package com.israeliradio.app.ui

import androidx.compose.animation.AnimatedVisibility
import kotlinx.coroutines.ensureActive
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: PlayerViewModel) {
    val player by vm.ui.collectAsStateWithLifecycle()
    val user by vm.user.collectAsStateWithLifecycle()
    val quality by vm.quality.collectAsStateWithLifecycle()
    val now by vm.nowPlaying.collectAsStateWithLifecycle()
    val favNow by vm.favoritesNow.collectAsStateWithLifecycle()
    val songLang by vm.songLanguage.collectAsStateWithLifecycle()
    val levelerOn by vm.leveler.collectAsStateWithLifecycle()
    val songId by vm.songIdMode.collectAsStateWithLifecycle()
    val viz by vm.visualizer.collectAsStateWithLifecycle()
    val peoplePhotos by vm.peoplePhotos.collectAsStateWithLifecycle()
    val peopleYears by vm.peopleYears.collectAsStateWithLifecycle()
    val homeHidden by vm.homeHidden.collectAsStateWithLifecycle()
    val homeOrder by vm.homeOrder.collectAsStateWithLifecycle()
    val tvOn by vm.tvTab.collectAsStateWithLifecycle()
    // Home, Radio and My media are always there; TV can be turned off.
    val visibleTabs = remember(tvOn) { Tab.entries.filter { it != Tab.GUIDE && (it != Tab.TV || tvOn) } }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    RecordingEnds(vm)
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showTvSettings by rememberSaveable { mutableStateOf(false) }
    // Settings always open at their first page, not where they were left some time ago.
    var visit by rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    val libraryPage = rememberSaveable { mutableStateOf<LibraryPage?>(null) }
    var tvSettingsAt by rememberSaveable { mutableStateOf("") }
    val nav = rememberTvNav()
    val radioGuide = rememberSaveable { mutableStateOf(false) }
    // The search, the same from every tab: the tab it was opened on (null: it isn't open). Back leads there again.
    var searchFrom by rememberSaveable { mutableStateOf<Tab?>(null) }
    val radioCountry = rememberSaveable { mutableStateOf<String?>(null) }
    val savedKeys = remember(user.savedSongs) { user.savedSongs.map { it.song.key }.toSet() }
    var tab by rememberSaveable { mutableStateOf(Tab.FAVORITES) }
    val tv = ctx.container.tv
    val tvState by tv.state.collectAsStateWithLifecycle()
    val pip by vm.inPip.collectAsStateWithLifecycle()
    val onSettingsPage = tab == Tab.FAVORITES && showSettings
    val onWatchPage = tvOn && tab == Tab.TV && !showTvSettings && nav.watching.value && tvState.channel != null
    val fullTv = rememberFullTv(onWatchPage)
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    // Back on another tab goes Home first (instead of closing the app).
    androidx.activity.compose.BackHandler(enabled = tab != Tab.FAVORITES && !(showPlayer && player.station != null)) { showSettings = false; tab = Tab.FAVORITES }
    // Back from a channel that was opened on the radio tab's map leads to that map.
    val radioOnMap = remember { mutableStateOf(false) }
    val tabStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    LaunchedEffect(Unit) { vm.openPlayerEvents.collect { showPlayer = true } }
    LaunchedEffect(Unit) { vm.openTvEvents.collect { showPlayer = false; showTvSettings = false; searchFrom = null; if (ctx.container.user.tvTab.value) { if (nav.from.value != "map") nav.from.value = ""; nav.watching.value = true; tab = Tab.TV } } }
    val playTv: (com.israeliradio.app.tv.TvChannel, List<com.israeliradio.app.tv.TvChannel>) -> Unit = play@{ ch, from ->
        if (ch.isVideo) { tv.play(ch); return@play } // (opens in YouTube)
        tv.zapList = from.map { it.id }
        if (tv.state.value.channel?.id != ch.id || tv.state.value.gaveUp) tv.play(ch) else tv.resume()
        // (The search stays open under it and is there again afterwards.)
        nav.from.value = if (tab != Tab.TV && searchFrom == null) tab.name else ""; showTvSettings = false; nav.watching.value = true; tab = Tab.TV
    }
    nav.leaveTo = { f -> if (f == "map") { radioOnMap.value = true; tab = Tab.BROWSE } else Tab.entries.firstOrNull { it.name == f }?.let { tab = it } }
    // Turning TV off in Settings also stops it.
    LaunchedEffect(tvOn) { if (!tvOn) tv.stop() }
    // The mini window shows the picture alone.
    if (pip && tvState.channel != null) { TvPicture(Modifier.fillMaxSize(), forceFit = true); return }
    val favoriteIds = remember(user.favorites) { user.favorites.map { it.id }.toSet() }

    LaunchedEffect(visibleTabs) { if (tab !in visibleTabs) { if (tab == Tab.GUIDE && tvOn) { nav.guide.value = true; tab = Tab.TV } else if (tab == Tab.GUIDE) { radioGuide.value = true; tab = Tab.BROWSE } else tab = Tab.FAVORITES } }
    // Where the player grows from.
    var miniRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val playerOpen = showPlayer && player.station != null
    var more by remember { mutableStateOf(false) }
    LaunchedEffect(playerOpen) { if (!playerOpen) more = false }
    Box(Modifier.fillMaxSize()) {
    // While the player covers the app, screen readers stay in the player.
    Scaffold(
        modifier = if (playerOpen) Modifier.clearAndSetSemantics {} else Modifier,
        bottomBar = {
            // The page of the channel being watched has the whole screen.
            if (!onWatchPage) Column {
                val tvAway = tvState.channel != null
                if (tvOn && !(tab == Tab.TV && showTvSettings) && !onSettingsPage) WorkLine { at -> searchFrom = null; tabStates.removeState("search"); visit++; tvSettingsAt = at; showTvSettings = true; nav.watching.value = false; tab = Tab.TV }
                if (tvAway) TvMiniBar(onOpen = { nav.from.value = if (tab != Tab.TV && searchFrom == null) tab.name else ""; showTvSettings = false; nav.watching.value = true; tab = Tab.TV })
                AnimatedVisibility(visible = player.station != null && (!tvAway || player.wantsToPlay)) {
                    MiniPlayer(
                        vm, player, now?.takeIf { it.stationId == player.station?.id }?.song, onOpen = { showPlayer = true }, onToggle = vm::togglePlay,
                        modifier = Modifier.onGloballyPositioned { miniRect = it.boundsInRoot() },
                    )
                }
                OnAirNavigationBar(visibleTabs, tab) { t ->
                    // Tapping Home closes Settings.
                    if (t == Tab.FAVORITES || t != tab) showSettings = false
                    if (searchFrom != null) { searchFrom = null; tabStates.removeState("search") }
                    if (t == Tab.TV) { showTvSettings = false; if (tab == t) { if (nav.place.value.isEmpty() && !nav.searching.value) nav.guide.value = false; nav.home() } }
                    if (t == Tab.BROWSE && tab == t) { radioGuide.value = false; radioCountry.value = "" }
                    // Tapping My media while in it goes back to its list.
                    if (t == Tab.LIBRARY && tab == t) libraryPage.value = null
                    nav.from.value = ""; tab = t
                }
            }
        },
    ) { padding ->
        // The bars inside each screen already make room for the status bar: don't add it twice.
        val backdrop = com.israeliradio.app.ui.theme.LocalOnAirStyle.current.backdrop
        Box((if (fullTv.on) Modifier.fillMaxSize() else if (onWatchPage) Modifier.fillMaxSize().then(if (backdrop != null) Modifier.background(backdrop) else Modifier) else Modifier.fillMaxSize().then(if (backdrop != null) Modifier.background(backdrop) else Modifier).padding(padding).consumeWindowInsets(padding))) {
            val from = searchFrom
            if (from != null && !onWatchPage) tabStates.SaveableStateProvider("search") {
                SearchEverywhere(
                    vm, player, favoriteIds, tvOn, onPlayTv = playTv, from = when (from) { Tab.BROWSE, Tab.GUIDE -> "radio"; Tab.TV -> "tv"; else -> "" },
                    onTvPlace = { searchFrom = null; tabStates.removeState("search"); showTvSettings = false; nav.home(); nav.guide.value = false; nav.place.value = it; tab = Tab.TV }, onCountry = { searchFrom = null; tabStates.removeState("search"); radioCountry.value = it; tab = Tab.BROWSE },
                ) { tab = from; searchFrom = null; tabStates.removeState("search") }
            } else tabStates.SaveableStateProvider(tab.name) { when (tab) {
                Tab.FAVORITES -> if (showSettings) androidx.compose.runtime.key(visit) { SettingsScreen(vm, quality, songLang, levelerOn, songId, viz, peoplePhotos, peopleYears, onBack = { showSettings = false }) }
                    else HomeScreen(vm, player, user, favNow, homeHidden, homeOrder, tvOn, onBrowse = { tab = Tab.BROWSE }, onSettings = { visit++; showSettings = true }, onTv = { showTvSettings = false; nav.home(); nav.guide.value = false; tab = Tab.TV }, onPlayTv = playTv, onSearch = { searchFrom = tab })
                Tab.LIBRARY -> LibraryScreen(vm, player, libraryPage)
                Tab.BROWSE, Tab.GUIDE -> BrowseScreen(vm, player, favoriteIds, user.myStreams, onSearch = { searchFrom = tab }, start = radioCountry, guide = radioGuide, onMap = radioOnMap, onMapWatch = { nav.from.value = "map" })
                Tab.TV -> if (showTvSettings) androidx.compose.runtime.key(visit) { TvSettingsScreen(isBox = false, start = tvSettingsAt) { showTvSettings = false } }
                    else TvTab(nav, fullTv.on, fullTv.set, onSettings = { visit++; tvSettingsAt = ""; showTvSettings = true }, onSearch = { searchFrom = tab }, onMini = { vm.askPip() }.takeIf { vm.canPip }, map = { MediaMapScreen(vm, player, favoriteIds, it) })
            } }
        }
    }

    PlayerSheet(
        open = playerOpen,
        from = { miniRect },
        onClose = { showPlayer = false },
        header = { PlayerHeader(vm, player) { more = true } },
    ) {
        FullPlayer(
            vm = vm,
            player = player,
            now = now,
            savedKeys = savedKeys,
            isFavorite = player.station?.id in favoriteIds,
            onFavorite = { player.station?.let { vm.toggleFavorite(it) } },
            more = more, onMoreDone = { more = false },
        )
    }
    UpdateNotice(vm, may = !playerOpen && !fullTv.on && !pip)
    UndoBar(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (playerOpen || onWatchPage) 12.dp else 84.dp))
    }
}

@Composable
private fun MiniPlayer(vm: PlayerViewModel, player: PlayerUi, song: com.israeliradio.app.songinfo.SongInfo?, onOpen: () -> Unit, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    // A floating card above the tabs, with the look's own frame.
    val style = com.israeliradio.app.ui.theme.LocalOnAirStyle.current
    val shape = if (style.corner == 0.dp) MaterialTheme.shapes.large else androidx.compose.foundation.shape.RoundedCornerShape(style.corner.coerceAtMost(20.dp))
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = shape,
        modifier = modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp + style.hardShadow, top = 6.dp, bottom = 6.dp + style.hardShadow)
            .themedFrame(style, shape, if (style.glow) style.borderColor else null)
            .clip(shape).clickable(onClickLabel = stringResource(R.string.open_player), onClick = onOpen),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            // The cover, and who sings in its corner.
            val photosOn by vm.peoplePhotos.collectAsStateWithLifecycle()
            val singer by androidx.compose.runtime.produceState<String?>(null, song?.key, song?.complete, photosOn) {
                // (Nobody of the song before, also while this one is being looked up.)
                value = null; if (song == null || !photosOn || !song.complete) return@produceState
                val found = runCatching { vm.people(song, vm.songHebrew(song)) }.getOrNull(); ensureActive(); value = found?.firstOrNull { it.performer }?.info?.imageUrl
            }
            Box(Modifier.size(if (singer != null) 56.dp else 48.dp, 48.dp)) {
                SongArt(song, player.station, 48.dp, corner = if (style.corner == 0.dp) 0.dp else 9.dp)
                readablePhoto(singer)?.let { url -> coil3.compose.AsyncImage(url, null, Modifier.align(Alignment.BottomEnd).size(28.dp).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(2.dp).clip(androidx.compose.foundation.shape.CircleShape), contentScale = androidx.compose.ui.layout.ContentScale.Crop, onError = { photoFailed(url, it.result.throwable) }) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(player.title ?: "", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = player.error ?: if (player.buffering) stringResource(R.string.buffering) else player.subtitle
                if (!sub.isNullOrBlank()) {
                    Text(
                        sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (player.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            PlayButton(player, size = 48, onToggle = onToggle)
        }
    }
}
