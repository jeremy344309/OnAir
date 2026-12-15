package com.israeliradio.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
    PODCASTS(R.string.tab_podcasts, R.drawable.ic_podcast),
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
    val visibleTabs = Tab.entries.filter { (it != Tab.PODCASTS || podcastsOn) && (it != Tab.SCHEDULE || scheduleOn) }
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
    val savedKeys = remember(user.savedSongs) { user.savedSongs.map { it.song.key }.toSet() }
    var tab by rememberSaveable { mutableStateOf(Tab.FAVORITES) }
    var scheduleStation by rememberSaveable { mutableStateOf<String?>(null) }
    var showPlayer by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.openPlayerEvents.collect { showPlayer = true } }
    val favoriteIds = remember(user.favorites) { user.favorites.map { it.id }.toSet() }

    LaunchedEffect(visibleTabs) { if (tab !in visibleTabs) tab = Tab.FAVORITES }
    Scaffold(
        bottomBar = {
            Column {
                // A newer version (checked once a day): one tap downloads and installs it.
                val upd by vm.updateState.collectAsStateWithLifecycle()
                var updDismissed by remember { mutableStateOf(false) }
                val avail = upd as? com.israeliradio.app.data.Updates.State.Available
                val updScope = androidx.compose.runtime.rememberCoroutineScope()
                AnimatedVisibility(visible = avail != null && !updDismissed) {
                    androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.update_banner_fmt, avail?.release?.versionName ?: ""),
                                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                            )
                            androidx.compose.material3.TextButton(onClick = {
                                avail?.let { a -> updScope.launch { vm.installUpdate(a.release) } }
                            }) { Text(stringResource(R.string.update_install)) }
                            androidx.compose.material3.TextButton(onClick = { updDismissed = true }) { Text("✕") }
                        }
                    }
                }
                // Once, after the first time in the car: where the song's details are there.
                val uiPrefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
                var carHint by remember { mutableStateOf(uiPrefs.getBoolean("car_seen", false) && !uiPrefs.getBoolean("car_hint_done", false)) }
                AnimatedVisibility(visible = carHint && !(avail != null && !updDismissed)) {
                    androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.tertiaryContainer) {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.car_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
                            androidx.compose.material3.TextButton(onClick = {
                                carHint = false
                                uiPrefs.edit().putBoolean("car_hint_done", true).apply()
                            }) { Text(stringResource(R.string.got_it)) }
                        }
                    }
                }
                AnimatedVisibility(visible = player.station != null) {
                    MiniPlayer(player, now?.takeIf { it.stationId == player.station?.id }?.song, onOpen = { showPlayer = true }, onToggle = vm::togglePlay)
                }
                NavigationBar {
                    visibleTabs.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { tab = t; if (t != Tab.FAVORITES) showSaved = false },
                            icon = { Icon(painterResource(t.icon), null) },
                            label = { Text(stringResource(t.label), maxLines = 1) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                Tab.FAVORITES -> if (showSaved) SavedSongsScreen(vm, user.savedSongs, onBack = { showSaved = false })
                    else HomeScreen(vm, player, user, favNow, homeHidden, homeOrder, podcastsOn, onBrowse = { tab = Tab.BROWSE }, onSaved = { showSaved = true })
                Tab.PODCASTS -> PodcastsScreen(vm, player)
                Tab.BROWSE -> BrowseScreen(vm, player, favoriteIds, user.myStreams)
                Tab.SCHEDULE -> ScheduleScreen(vm, player, user.favorites, scheduleStation) { scheduleStation = it }
                Tab.SETTINGS -> SettingsScreen(vm, quality, songLang, levelerOn, songId, viz, peoplePhotos, peopleYears)
            }
        }
    }

    if (showPlayer && player.station != null) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { showPlayer = false }, sheetState = sheet) {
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

@Composable
private fun MiniPlayer(player: PlayerUi, song: com.israeliradio.app.songinfo.SongInfo?, onOpen: () -> Unit, onToggle: () -> Unit) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SongArt(song, player.station, 48.dp, corner = 9.dp)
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
    Box(contentAlignment = Alignment.Center) {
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
