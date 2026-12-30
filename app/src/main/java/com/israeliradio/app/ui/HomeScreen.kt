package com.israeliradio.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import com.israeliradio.app.container
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.data.COLLECTIONS
import com.israeliradio.app.data.HomeSection
import com.israeliradio.app.data.Station
import com.israeliradio.app.data.UserState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** A full list opened from a Home row ("See all", a collection). */
class StationListPage(val key: String, val title: String, val load: suspend () -> List<Station>)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vm: PlayerViewModel,
    player: PlayerUi,
    user: UserState,
    favNow: Map<String, String>,
    hidden: Set<HomeSection>,
    order: List<HomeSection>,
    tvOn: Boolean,
    onBrowse: () -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onTv: () -> Unit,
    onPlayTv: (com.israeliradio.app.tv.TvChannel, List<com.israeliradio.app.tv.TvChannel>) -> Unit,
) {
    var page by remember { mutableStateOf<StationListPage?>(null) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    BackHandler(enabled = page != null) { page = null }
    val favoriteIds = remember(user.favorites) { user.favorites.map { it.id }.toSet() }
    val hebrew = isHebrew()
    val favSongs by vm.favoriteSongs.collectAsStateWithLifecycle()
    page?.let { p ->
        ListPageScreen(vm, player, favoriteIds, p, onBack = { page = null })
        return
    }
    fun show(s: HomeSection) = s !in hidden
    var editFavorites by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Station?>(null) }; deleting?.let { st -> DeleteStation(vm, st) { deleting = null } }
    if (editFavorites) EditFavorites(user.favorites, onMove = { id, d -> vm.moveFavorite(id, d) }, onRemove = { vm.removeFavorite(it) }) { editFavorites = false }

    // "What's on" under each favorite, refreshed every minute while Home is visible.
    // (The TV has the small bar: a paused station isn't in it.)
    val tvAway = androidx.compose.ui.platform.LocalContext.current.container.tv.state.collectAsStateWithLifecycle().value.channel != null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val following = show(HomeSection.ARTISTS_ON) && user.artists.isNotEmpty()
    if (show(HomeSection.NOW_ON_FAVORITES) || following) {
        LaunchedEffect(user.favorites, following) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    runCatching { vm.refreshFavoritesNow(user.favorites) }
                    delay(60_000)
                }
            }
        }
    }
    // Moves on by itself when Home stays open from the afternoon into the evening.
    val hour by androidx.compose.runtime.produceState(java.time.LocalTime.now().hour) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { value = java.time.LocalTime.now().hour; delay(60_000) } }
    }
    // The rows further down (and their pictures) are fetched before you scroll to them.
    LaunchedEffect(user.favorites) { vm.preloadHome(user.favorites, user.recents, hidden) }
    val columns = LocalConfiguration.current.screenWidthDp.let { if (com.israeliradio.app.Here.COMPUTER) (it / 132).coerceIn(3, 10) else (it / 118).coerceIn(3, 6) }
    val recentTitle = stringResource(R.string.recent_stations)

    val style = com.israeliradio.app.ui.theme.LocalOnAirStyle.current
    val now by vm.nowPlaying.collectAsStateWithLifecycle()
    val update by vm.updateState.collectAsStateWithLifecycle()
    val newer = update as? com.israeliradio.app.data.Updates.State.Available
    Column(Modifier.fillMaxSize()) {
        // (A computer has both always in sight, in the bar at the side.)
        OnAirTopBar(stringResource(R.string.app_name)) { if (!com.israeliradio.app.Here.COMPUTER) {
            IconButton(onClick = onSearch) { Icon(painterResource(R.drawable.ic_search), stringResource(R.string.search_word)) }
            FilledTonalButton(onClick = onSettings, modifier = Modifier.padding(end = 12.dp)) {
                // A dot while a newer version waits.
                androidx.compose.material3.BadgedBox(badge = { if (newer != null) androidx.compose.material3.Badge() }) { Icon(painterResource(R.drawable.ic_settings), null, Modifier.size(18.dp)) }
                Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.tab_settings))
            }
        } }
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "cards") { HomeCards(vm, update) }
            for (section in order) {
                if (section != HomeSection.FAVORITES && !show(section)) continue
                when (section) {
                    // An artist you follow is playing on a favorite station (only while the app is open; no notifications).
                    HomeSection.ARTISTS_ON -> if (following) {
                        val on = user.favorites.filter { it.id != player.station?.id }.mapNotNull { st ->
                            val song = favSongs[st.id] ?: return@mapNotNull null
                            user.artists.firstOrNull { it.plays(song.artist) }?.let { Triple(st, it, song.title) }
                        }
                        on.take(2).forEach { (st, a, title) -> item(key = "artist:" + st.id) { ArtistOnNowCard(st, a, title, false) { vm.play(st) } } }
                    }
                    // Jump back in: only when nothing is playing (otherwise the player bar already shows it).
                    HomeSection.JUMP_BACK -> {
                        val last = user.lastStationId?.let { id -> (user.recents + user.favorites).firstOrNull { it.id == id } }
                        if ((player.station == null || tvAway && !player.wantsToPlay) && last != null) item(key = "jump") { JumpBackCard(last) { vm.play(last) } }
                    }
                    HomeSection.ON_TV -> if (tvOn) item(key = "ontv") { OnTvNow(onAll = onTv, onPlay = onPlayTv) }
                    HomeSection.FAVORITES -> {
                        item(key = "favh") { RowHeader(stringResource(R.string.tab_favorites), action = stringResource(R.string.edit_word).takeIf { user.favorites.isNotEmpty() }) { editFavorites = true } }
                        if (user.favorites.isEmpty()) {
                            item(key = "favempty") {
                                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(stringResource(R.string.favorites_empty), textAlign = TextAlign.Center)
                                    Spacer(Modifier.height(12.dp))
                                    Button(onClick = onBrowse) { Text(stringResource(R.string.go_to_radio)) }
                                }
                            }
                        } else if (style.tiles == com.israeliradio.app.ui.theme.TileStyle.LIST) {
                            // Studio and Mediterranean: favorites as a list.
                            user.favorites.forEachIndexed { i, st ->
                                item(key = "favlist:" + st.id) {
                                    FavoriteRow(
                                        st, i + 1, if (show(HomeSection.NOW_ON_FAVORITES)) favNow[st.id] else null,
                                        isCurrent = player.station?.id == st.id, playing = player.station?.id == st.id && player.wantsToPlay,
                                        canMoveEarlier = i > 0, canMoveLater = i < user.favorites.lastIndex,
                                        onPlay = { vm.play(st) }, onMove = { d -> vm.moveFavorite(st.id, d) }, onRemove = { vm.removeFavorite(st.id) },
                                    )
                                }
                            }
                        } else {
                            user.favorites.chunked(columns).forEachIndexed { r, row ->
                                item(key = "favrow$r:" + row.joinToString { it.id }) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        row.forEach { st ->
                                            val index = user.favorites.indexOf(st)
                                            Box(Modifier.weight(1f)) {
                                                FavoriteTile(
                                                    station = st,
                                                    nowLine = if (show(HomeSection.NOW_ON_FAVORITES)) favNow[st.id] else null,
                                                    isCurrent = player.station?.id == st.id,
                                                    playing = player.station?.id == st.id && player.wantsToPlay,
                                                    canMoveEarlier = index > 0,
                                                    canMoveLater = index < user.favorites.lastIndex,
                                                    onPlay = { vm.play(st) },
                                                    onMove = { d -> vm.moveFavorite(st.id, d) },
                                                    onRemove = { vm.removeFavorite(st.id) },
                                                )
                                            }
                                        }
                                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                    }
                    HomeSection.RECENT -> if (user.recents.isNotEmpty()) item(key = "recent") {
                        RowHeader(recentTitle, null, stringResource(R.string.see_all)) {
                            page = StationListPage("recent", recentTitle) { user.recents }
                        }
                        StationCardRow(user.recents.take(15), player, favoriteIds, vm)
                    }
                    HomeSection.MY_STREAMS -> if (user.myStreams.isNotEmpty()) item(key = "mine") {
                        RowHeader(stringResource(R.string.my_streams))
                        StationCardRow(user.myStreams, player, favoriteIds, vm) { st, close ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.remove_my_station)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_delete), null) },
                                onClick = { close(); deleting = st },
                            )
                        }
                    }
                    HomeSection.TIME_OF_DAY -> item(key = "tod$hour") {
                        val pick = remember(hour) { vm.discover.timeOfDay(hour) }
                        if (pick.stations.isNotEmpty()) {
                            RowHeader("${pick.emoji} ${pick.label(hebrew)}", null, stringResource(R.string.see_all)) {
                                page = StationListPage("tod$hour", pick.label(hebrew)) { pick.stations }
                            }
                            StationCardRow(pick.stations, player, favoriteIds, vm)
                        }
                    }
                    HomeSection.TRENDING -> item(key = "trending") {
                        RemoteRow(
                            vm, player, favoriteIds, "trending",
                            stringResource(R.string.trending), null,
                            onSeeAll = { title, list -> page = StationListPage("trending", title) { list } },
                        ) { vm.discover.trending() }
                    }
                    HomeSection.FOR_YOU -> item(key = "foryou:" + favoriteIds.hashCode()) {
                        RemoteRow(
                            vm, player, favoriteIds, "foryou" + favoriteIds.hashCode(),
                            stringResource(R.string.for_you), null,
                            onSeeAll = { title, list -> page = StationListPage("foryou", title) { list } },
                        ) { vm.discover.forYou(user.favorites, user.recents) }
                    }
                    HomeSection.COLLECTIONS -> item(key = "collections") {
                        RowHeader(stringResource(R.string.collections))
                        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(COLLECTIONS, key = { it.id }) { col ->
                                GradientTile(
                                    col.label(hebrew), col.emoji, col.from, col.to,
                                    modifier = Modifier.width(170.dp), height = 104.dp,
                                ) { page = StationListPage("col:" + col.id, col.emoji + " " + col.label(hebrew)) { vm.discover.collection(col) } }
                            }
                        }
                    }
                    HomeSection.NOW_ON_FAVORITES -> Unit
                }
            }
        }
    }
}

/** A newer version (with its button), and things said once: cards of the page, never in front of it. */
@Composable
private fun HomeCards(vm: PlayerViewModel, update: com.israeliradio.app.data.Updates.State) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val s = update; var hiddenFor by remember { mutableStateOf(prefs.getString("upd_dismissed", null)) }
    when (s) {
        is com.israeliradio.app.data.Updates.State.Available -> if (hiddenFor != s.release.versionName) HomeCard(
            stringResource(R.string.update_banner_fmt, s.release.versionName) + "\n" + stringResource(R.string.update_what_happens), stringResource(R.string.update_install), { scope.launch { vm.installUpdate(s.release) } },
        ) { hiddenFor = s.release.versionName; prefs.edit().putString("upd_dismissed", s.release.versionName).apply() }
        is com.israeliradio.app.data.Updates.State.Downloading -> HomeCard(stringResource(R.string.update_downloading_fmt, (s.fraction * 100).toInt()), null, {}, null)
        is com.israeliradio.app.data.Updates.State.Ready -> HomeCard(stringResource(R.string.update_ready_fmt, s.release.versionName), stringResource(R.string.update_install_ready), { vm.openInstaller(s) }, null)
        else -> Unit
    }
    // Once, after the first time in the car: where the song's details are there.
    var car by remember { mutableStateOf(prefs.getBoolean("car_seen", false) && !prefs.getBoolean("car_hint_done", false)) }
    if (car) HomeCard(stringResource(R.string.car_hint), stringResource(R.string.got_it), { car = false; prefs.edit().putBoolean("car_hint_done", true).apply() }, null)
    // Once, to whoever had the app before: where things are now.
    var moved by remember { if (!prefs.contains("moved_211")) prefs.edit().putBoolean("moved_211", prefs.all.isNotEmpty() || vm.user.value.recents.isNotEmpty()).apply(); mutableStateOf(prefs.getBoolean("moved_211", false)) }
    if (moved) HomeCard(stringResource(R.string.moved_hint), stringResource(R.string.got_it), { moved = false; prefs.edit().putBoolean("moved_211", false).apply() }, null)
    // Without notifications Android can't show the player on the lock screen.
    val playing by vm.ui.collectAsStateWithLifecycle()
    var bell by remember { mutableStateOf(!prefs.getBoolean("bell_hint_done", false)) }
    var back by remember { mutableStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { back++; onPauseOrDispose { } }
    val off = remember(playing.playing, back) { playing.station != null && !androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled() }
    if (bell && off) HomeCard(stringResource(R.string.notifications_off_hint), stringResource(R.string.open_android_settings), {
        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }) { bell = false; prefs.edit().putBoolean("bell_hint_done", true).apply() }
    // Said once to someone who has all the rows of before: Home can be shorter.
    val everything by vm.homeWhole.collectAsStateWithLifecycle()
    var shorter by remember { mutableStateOf(!prefs.getBoolean("short_home_done", false)) }
    fun shorterDone() { shorter = false; prefs.edit().putBoolean("short_home_done", true).apply() }
    if (shorter && everything) HomeCard(stringResource(R.string.short_home_hint), stringResource(R.string.short_home), { vm.shortenHome(); shorterDone() }, ::shorterDone)
}

@Composable
private fun HomeCard(text: String, action: String?, onAction: () -> Unit, onClose: (() -> Unit)?) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(end = 8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (onClose != null) TextButton(onClick = onClose) { Text(stringResource(R.string.not_now)) }
                if (action != null) TextButton(onClick = onAction) { Text(action, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

/** A row that loads from the directory; hidden if nothing comes back. */
@Composable
private fun RemoteRow(
    vm: PlayerViewModel,
    player: PlayerUi,
    favoriteIds: Set<String>,
    key: String,
    title: String,
    subtitle: String?,
    onSeeAll: (String, List<Station>) -> Unit,
    load: suspend () -> List<Station>,
) {
    val (state, _) = rememberLoad(key) { load() }
    when (state) {
        Load.Loading -> { RowHeader(title, subtitle); PlaceholderRow() }
        is Load.Ready -> if (state.value.isNotEmpty()) {
            RowHeader(title, subtitle, stringResource(R.string.see_all)) { onSeeAll(title, state.value) }
            StationCardRow(state.value, player, favoriteIds, vm)
        }
        is Load.Error -> Unit
    }
}

@Composable
private fun JumpBackCard(station: Station, onPlay: () -> Unit) {
    val hebrew = isHebrew()
    Surface(
        tonalElevation = 2.dp,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onPlay),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            StationLogo(station, 72.dp, corner = 14.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.jump_back_in), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(station.displayName(hebrew), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val line = cardLine(station)
                if (line.isNotBlank()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            FilledIconButton(onClick = onPlay) { Icon(painterResource(R.drawable.ic_play), stringResource(R.string.play)) }
        }
    }
}

/** A full station list with a back arrow (from "See all" or a collection). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListPageScreen(vm: PlayerViewModel, player: PlayerUi, favoriteIds: Set<String>, page: StationListPage, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(page.title, onBack)
        val (state, retry) = rememberLoad(page.key) { page.load() }
        when (state) {
            Load.Loading -> LoadingBox()
            is Load.Error -> MessageBox(stringResource(R.string.load_error), onRetry = retry)
            is Load.Ready -> if (state.value.isEmpty()) MessageBox(stringResource(R.string.no_results)) else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(state.value, key = { it.id }) { st ->
                        StationRow(
                            station = st,
                            isFavorite = st.id in favoriteIds,
                            isCurrent = player.station?.id == st.id,
                            onClick = { vm.play(st, state.value) },
                            onToggleFavorite = { vm.toggleFavorite(st) },
                        )
                        HorizontalDivider(Modifier.padding(start = 80.dp), thickness = 0.5.dp)
                    }
                }
            }
        }
    }
}

/** "Edit" next to Favorites: their order, and taking one out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditFavorites(favorites: List<Station>, onMove: (String, Int) -> Unit, onRemove: (String) -> Unit, onClose: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onClose, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.edit_favorites), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text(stringResource(R.string.done_word)) }
                }
            }
            items(favorites, key = { it.id }) { st ->
                val i = favorites.indexOf(st); val name = st.displayName(isHebrew())
                Row(Modifier.fillMaxWidth().animateItem().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    StationLogo(st, 40.dp); Spacer(Modifier.width(12.dp))
                    Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onMove(st.id, -1) }, enabled = i > 0) { Icon(painterResource(R.drawable.ic_arrow_up), stringResource(R.string.move_earlier) + ": " + name) }
                    IconButton(onClick = { onMove(st.id, 1) }, enabled = i < favorites.lastIndex) { Icon(painterResource(R.drawable.ic_arrow_down), stringResource(R.string.move_later) + ": " + name) }
                    TextButton(onClick = { onRemove(st.id) }) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        // (Outside the list: always in sight, however far down the station was.)
        UndoBar(Modifier.padding(bottom = 12.dp))
    }
}
