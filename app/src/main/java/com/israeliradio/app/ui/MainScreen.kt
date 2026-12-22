package com.israeliradio.app.ui

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material3.OutlinedButton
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

enum class Tab(val label: Int, val icon: Int) {
    FAVORITES(R.string.tab_home, R.drawable.ic_home),
    BROWSE(R.string.tab_browse, R.drawable.ic_explore),
    LIBRARY(R.string.tab_library, R.drawable.sym_library_music),
    SCHEDULE(R.string.tab_schedule, R.drawable.ic_schedule),
    SETTINGS(R.string.tab_settings, R.drawable.ic_settings),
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
    val podcastsOn by vm.podcastsTab.collectAsStateWithLifecycle()
    val scheduleOn by vm.scheduleTab.collectAsStateWithLifecycle()
    // Library (your files and recordings) is always there; podcasts inside it can be turned off.
    val visibleTabs = Tab.entries.filter { it != Tab.SCHEDULE || scheduleOn }
    // Recorder: say where a finished recording went, or why it stopped.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val rec by vm.recordingState.collectAsStateWithLifecycle()
    var lastRec by remember { mutableStateOf<com.israeliradio.app.playback.RecordingState?>(null) }
    LaunchedEffect(rec) {
        val prev = lastRec
        val cur = rec
        if (cur?.error != null) {
            android.widget.Toast.makeText(ctx, ctx.getString(R.string.recording_failed_fmt, cur.error), android.widget.Toast.LENGTH_LONG).show()
            vm.clearRecordingError()
        } else if (prev != null && prev.error == null && cur == null) {
            android.widget.Toast.makeText(ctx, ctx.getString(R.string.recording_saved_fmt, prev.fileName), android.widget.Toast.LENGTH_LONG).show()
        }
        lastRec = cur
    }
    var showSaved by rememberSaveable { mutableStateOf(false) }
    var showListening by rememberSaveable { mutableStateOf(false) }
    var heroOnScreen by remember { mutableStateOf(false) }
    val savedKeys = remember(user.savedSongs) { user.savedSongs.map { it.song.key }.toSet() }
    var tab by rememberSaveable { mutableStateOf(Tab.FAVORITES) }
    var scheduleStation by rememberSaveable { mutableStateOf<String?>(null) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    // Back on another tab goes Home first (instead of closing the app).
    androidx.activity.compose.BackHandler(enabled = tab != Tab.FAVORITES && !showPlayer) { tab = Tab.FAVORITES }
    val tabStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    LaunchedEffect(Unit) { vm.openPlayerEvents.collect { showPlayer = true } }
    val favoriteIds = remember(user.favorites) { user.favorites.map { it.id }.toSet() }

    LaunchedEffect(visibleTabs) { if (tab !in visibleTabs) tab = Tab.FAVORITES }
    // Where the player grows from: the small bar, or the large card on Home.
    var miniRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var heroRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val playerOpen = showPlayer && player.station != null
    Box(Modifier.fillMaxSize()) {
    // While the player covers the app, screen readers stay in the player.
    Scaffold(
        modifier = if (playerOpen) Modifier.clearAndSetSemantics {} else Modifier,
        bottomBar = {
            Column {
                // A newer version (checked once a day): one tap downloads and installs it.
                val upd by vm.updateState.collectAsStateWithLifecycle()
                val uiPrefs = remember { ctx.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE) }
                val avail = upd as? com.israeliradio.app.data.Updates.State.Available
                // Dismissing the banner hides it for that version (not again on every start).
                var updDismissed by remember(avail?.release?.versionName) { mutableStateOf(avail != null && uiPrefs.getString("upd_dismissed", null) == avail.release.versionName) }
                val updScope = androidx.compose.runtime.rememberCoroutineScope()
                AnimatedVisibility(visible = avail != null && !updDismissed) {
                    Banner(
                        stringResource(R.string.update_banner_fmt, avail?.release?.versionName ?: ""), MaterialTheme.colorScheme.secondaryContainer,
                        stringResource(R.string.update_install), { avail?.let { a -> updScope.launch { vm.installUpdate(a.release) } } },
                        onClose = {
                            updDismissed = true
                            avail?.let { uiPrefs.edit().putString("upd_dismissed", it.release.versionName).apply() }
                        },
                    )
                }
                // Once, after the first time in the car: where the song's details are there.
                var carHint by remember { mutableStateOf(uiPrefs.getBoolean("car_seen", false) && !uiPrefs.getBoolean("car_hint_done", false)) }
                AnimatedVisibility(visible = carHint && !(avail != null && !updDismissed)) {
                    Banner(stringResource(R.string.car_hint), MaterialTheme.colorScheme.tertiaryContainer, stringResource(R.string.got_it), {
                        carHint = false
                        uiPrefs.edit().putBoolean("car_hint_done", true).apply()
                    })
                }
                // On Home the large card shows what's playing; the small bar is for the other tabs.
                AnimatedVisibility(visible = player.station != null && !(tab == Tab.FAVORITES && !showSaved && !showListening && heroOnScreen)) {
                    MiniPlayer(
                        player, now?.takeIf { it.stationId == player.station?.id }?.song, onOpen = { showPlayer = true }, onToggle = vm::togglePlay,
                        modifier = Modifier.onGloballyPositioned { miniRect = it.boundsInRoot() },
                    )
                }
                OnAirNavigationBar(visibleTabs, tab) { t -> tab = t; if (t != Tab.FAVORITES) { showSaved = false; showListening = false } }
            }
        },
    ) { padding ->
        // The bars inside each screen already make room for the status bar: don't add it twice.
        val backdrop = com.israeliradio.app.ui.theme.LocalOnAirStyle.current.backdrop
        Box(Modifier.fillMaxSize().then(if (backdrop != null) Modifier.background(backdrop) else Modifier).padding(padding).consumeWindowInsets(padding)) {
            tabStates.SaveableStateProvider(tab.name) { when (tab) {
                Tab.FAVORITES -> if (showSaved) SavedSongsScreen(vm, user.savedSongs, user.artists, onBack = { showSaved = false })
                    else if (showListening) ListeningScreen(vm, onBack = { showListening = false })
                    else HomeScreen(vm, player, user, favNow, homeHidden, homeOrder, podcastsOn, onBrowse = { tab = Tab.BROWSE }, onSaved = { showSaved = true }, onListening = { showListening = true }, onOpenPlayer = { showPlayer = true }, onHeroVisible = { heroOnScreen = it }, onHeroBounds = { heroRect = it })
                Tab.LIBRARY -> LibraryScreen(vm, player, podcastsOn)
                Tab.BROWSE -> BrowseScreen(vm, player, favoriteIds, user.myStreams)
                Tab.SCHEDULE -> ScheduleScreen(vm, player, user.favorites, scheduleStation) { scheduleStation = it }
                Tab.SETTINGS -> SettingsScreen(vm, quality, songLang, levelerOn, songId, viz, peoplePhotos, peopleYears)
            } }
        }
    }

    PlayerSheet(
        open = playerOpen,
        from = { if (tab == Tab.FAVORITES && !showSaved && !showListening && heroOnScreen) heroRect else miniRect },
        onClose = { showPlayer = false },
    ) {
        FullPlayer(
            vm = vm,
            player = player,
            now = now,
            savedKeys = savedKeys,
            isFavorite = player.station?.id in favoriteIds,
            onFavorite = { player.station?.let { vm.toggleFavorite(it) } },
            onSchedule = player.station?.takeIf { it.schedule != null && scheduleOn }?.let { st ->
                { scheduleStation = st.id; tab = Tab.SCHEDULE; showPlayer = false }
            },
        )
    }
    }
}

/** A message above the tabs. With large text its buttons go under the words instead of squeezing them. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Banner(text: String, color: androidx.compose.ui.graphics.Color, action: String, onAction: () -> Unit, onClose: (() -> Unit)? = null) {
    val big = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f
    Surface(color = color) {
        val buttons: @Composable () -> Unit = {
            androidx.compose.material3.TextButton(onClick = onAction) { Text(action, maxLines = 1) }
            if (onClose != null) androidx.compose.material3.IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close)) }
        }
        if (big) Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) { buttons() }
        } else Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
            buttons()
        }
    }
}

@Composable
private fun MiniPlayer(player: PlayerUi, song: com.israeliradio.app.songinfo.SongInfo?, onOpen: () -> Unit, onToggle: () -> Unit, modifier: Modifier = Modifier) {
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
            SongArt(song, player.station, 48.dp, corner = if (style.corner == 0.dp) 0.dp else 9.dp)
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
