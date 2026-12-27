package com.israeliradio.app.ui

import androidx.compose.animation.AnimatedVisibility
import kotlinx.coroutines.ensureActive
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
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
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container

enum class Tab(val label: Int, val icon: Int) {
    FAVORITES(R.string.tab_home, R.drawable.ic_home),
    BROWSE(R.string.tab_radio, R.drawable.ic_radio),
    TV(R.string.tab_tv, R.drawable.ic_tv),
    /** Not a tab any more (the guides are inside Radio and TV). The name stays: a screen Android saved before the update can still hold it. */
    GUIDE(R.string.tab_guide, R.drawable.ic_guide),
    LIBRARY(R.string.tab_media, R.drawable.ic_media),
}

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
    val nav = rememberTvNav()
    val radioGuide = rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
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
    androidx.activity.compose.BackHandler(enabled = tab != Tab.FAVORITES && !showPlayer) { showSettings = false; tab = Tab.FAVORITES }
    // Back from a channel that was opened on the radio tab's map leads to that map.
    val radioOnMap = remember { mutableStateOf(false) }
    val tabStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    LaunchedEffect(Unit) { vm.openPlayerEvents.collect { showPlayer = true } }
    LaunchedEffect(Unit) { vm.openTvEvents.collect { showPlayer = false; showTvSettings = false; if (ctx.container.user.tvTab.value) { nav.watching.value = true; tab = Tab.TV } } }
    val playTv: (com.israeliradio.app.tv.TvChannel, List<com.israeliradio.app.tv.TvChannel>) -> Unit = { ch, from ->
        tv.zapList = from.map { it.id }
        if (tv.state.value.channel?.id != ch.id || tv.state.value.gaveUp) tv.play(ch) else tv.resume()
        nav.back = null; showTvSettings = false; nav.watching.value = true; tab = Tab.TV
    }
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
                if (tvAway) TvMiniBar(onOpen = { nav.back = null; showTvSettings = false; nav.watching.value = true; tab = Tab.TV })
                AnimatedVisibility(visible = player.station != null && (!tvAway || player.wantsToPlay)) {
                    MiniPlayer(
                        vm, player, now?.takeIf { it.stationId == player.station?.id }?.song, onOpen = { showPlayer = true }, onToggle = vm::togglePlay,
                        modifier = Modifier.onGloballyPositioned { miniRect = it.boundsInRoot() },
                    )
                }
                OnAirNavigationBar(visibleTabs, tab) { t ->
                    // Tapping Home closes Settings.
                    if (t == Tab.FAVORITES || t != tab) { showSettings = false; searching = false }
                    if (t == Tab.TV) { showTvSettings = false; if (tab == t) { if (nav.place.value.isEmpty() && !nav.searching.value) nav.guide.value = false; nav.home() } }
                    if (t == Tab.BROWSE && tab == t) radioGuide.value = false
                    // Tapping My media while in it goes back to its list.
                    if (t == Tab.LIBRARY && tab == t) libraryPage.value = null
                    nav.back = null; tab = t
                }
            }
        },
    ) { padding ->
        // The bars inside each screen already make room for the status bar: don't add it twice.
        val backdrop = com.israeliradio.app.ui.theme.LocalOnAirStyle.current.backdrop
        Box((if (fullTv.on) Modifier.fillMaxSize() else if (onWatchPage) Modifier.fillMaxSize().then(if (backdrop != null) Modifier.background(backdrop) else Modifier) else Modifier.fillMaxSize().then(if (backdrop != null) Modifier.background(backdrop) else Modifier).padding(padding).consumeWindowInsets(padding))) {
            tabStates.SaveableStateProvider(tab.name) { when (tab) {
                Tab.FAVORITES -> if (showSettings) androidx.compose.runtime.key(visit) { SettingsScreen(vm, quality, songLang, levelerOn, songId, viz, peoplePhotos, peopleYears, onTvSettings = { visit++; showTvSettings = true; tab = Tab.TV }.takeIf { tvOn }, onBack = { showSettings = false }) }
                    else if (searching) SearchEverywhere(vm, player, favoriteIds, tvOn, onPlayTv = playTv) { searching = false }
                    else HomeScreen(vm, player, user, favNow, homeHidden, homeOrder, tvOn, onBrowse = { tab = Tab.BROWSE }, onSettings = { visit++; showSettings = true }, onTv = { showTvSettings = false; nav.home(); nav.guide.value = false; tab = Tab.TV }, onPlayTv = playTv, onSearch = { searching = true })
                Tab.LIBRARY -> LibraryScreen(vm, player, libraryPage)
                Tab.BROWSE, Tab.GUIDE -> BrowseScreen(vm, player, favoriteIds, user.myStreams, guide = radioGuide, onMap = radioOnMap, onMapWatch = { nav.back = { radioOnMap.value = true; tab = Tab.BROWSE } })
                Tab.TV -> if (showTvSettings) androidx.compose.runtime.key(visit) { TvSettingsScreen(isBox = false) { showTvSettings = false } }
                    else TvTab(nav, fullTv.on, fullTv.set, onSettings = { visit++; showTvSettings = true }, onMini = { vm.askPip() }.takeIf { vm.canPip }, map = { MediaMapScreen(vm, player, favoriteIds, it) })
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

@Composable
fun PlayButton(player: PlayerUi, size: Int, onToggle: () -> Unit) {
    // Always the same size, so nothing moves while it connects.
    Box(Modifier.size((size + 8).dp), contentAlignment = Alignment.Center) {
        FilledIconButton(
            onClick = onToggle,
            modifier = Modifier.size(size.dp),
            colors = IconButtonDefaults.filledIconButtonColors(),
        ) {
            Icon(
                painterResource(if (player.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play),
                contentDescription = stringResource(if (player.wantsToPlay) R.string.pause else R.string.play),
                modifier = Modifier.size((size * 0.55f).dp),
            )
        }
        if (player.buffering) CircularProgressIndicator(Modifier.size((size + 8).dp), strokeWidth = 3.dp)
    }
}

/** Says how a recording ended: where it is, that nothing was recorded, or why it failed. One message, after the file is closed. */
@Composable
fun RecordingEnds(vm: PlayerViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        vm.recordingEnds.collect { e ->
            val text = when (e) {
                is com.israeliradio.app.playback.RecordingEnd.Saved -> ctx.getString(R.string.recording_saved_fmt, e.fileName)
                is com.israeliradio.app.playback.RecordingEnd.Nothing -> ctx.getString(R.string.recording_nothing)
                is com.israeliradio.app.playback.RecordingEnd.Failed -> ctx.getString(R.string.recording_failed_fmt, ctx.getString(plainReason(e.why)))
            }
            android.widget.Toast.makeText(ctx, text, android.widget.Toast.LENGTH_LONG).show()
        }
    }
}
