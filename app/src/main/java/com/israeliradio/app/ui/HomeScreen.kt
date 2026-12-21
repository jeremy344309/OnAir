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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.data.COLLECTIONS
import com.israeliradio.app.data.HomeSection
import com.israeliradio.app.data.Station
import com.israeliradio.app.data.UserState
import kotlinx.coroutines.delay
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
    podcastsOn: Boolean,
    onBrowse: () -> Unit,
    onSaved: () -> Unit,
    onOpenPlayer: () -> Unit = {},
    onHeroVisible: (Boolean) -> Unit = {},
) {
    var page by remember { mutableStateOf<StationListPage?>(null) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // The small player bar is hidden only while the large "now playing" card is on screen.
    val heroShown by remember { androidx.compose.runtime.derivedStateOf { page == null && listState.layoutInfo.visibleItemsInfo.any { it.key == "hero" } } }
    LaunchedEffect(heroShown) { onHeroVisible(heroShown) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onHeroVisible(false) } }
    BackHandler(enabled = page != null) { page = null }
    val favoriteIds = remember(user.favorites) { user.favorites.map { it.id }.toSet() }
    val hebrew = isHebrew()
    page?.let { p ->
        ListPageScreen(vm, player, favoriteIds, p, onBack = { page = null })
        return
    }
    fun show(s: HomeSection) = s !in hidden

    // "What's on" under each favorite, refreshed every minute while Home is visible.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (show(HomeSection.NOW_ON_FAVORITES)) {
        LaunchedEffect(user.favorites) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    runCatching { vm.refreshFavoritesNow(user.favorites) }
                    delay(60_000)
                }
            }
        }
    }
    val hour = remember { java.time.LocalTime.now().hour }
    val columns = (LocalConfiguration.current.screenWidthDp / 118).coerceIn(3, 6)
    val pods by vm.podcastState.collectAsStateWithLifecycle()
    val recentTitle = stringResource(R.string.recent_stations)

    val style = com.israeliradio.app.ui.theme.LocalOnAirStyle.current
    val now by vm.nowPlaying.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
            title = {
                Text(
                    stringResource(R.string.app_name).let { if (style.capsHeaders) it.uppercase() else it },
                    style = MaterialTheme.typography.headlineSmall.copy(fontFamily = style.display),
                    fontWeight = if (style.look == com.israeliradio.app.ui.theme.Look.RETRO || style.look == com.israeliradio.app.ui.theme.Look.BLOCKS) FontWeight.Normal else FontWeight.Bold,
                    letterSpacing = if (style.capsHeaders) androidx.compose.ui.unit.TextUnit(2f, androidx.compose.ui.unit.TextUnitType.Sp) else androidx.compose.ui.unit.TextUnit.Unspecified,
                    color = when (style.look) {
                        com.israeliradio.app.ui.theme.Look.RETRO -> androidx.compose.ui.graphics.Color(0xFFC7522A)
                        com.israeliradio.app.ui.theme.Look.NEON -> androidx.compose.ui.graphics.Color(0xFFFF2BD6)
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )
            },
            actions = {
                IconButton(onClick = onSaved) { Icon(painterResource(R.drawable.ic_heart_border), stringResource(R.string.saved_songs)) }
            },
        )
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            // What's playing, large (the small bar is hidden on Home).
            if (player.station != null) item(key = "hero") {
                val np = now?.takeIf { it.stationId == player.station.id }
                NowPlayingHero(vm, player, np?.song, np?.host, np?.programImage, onOpenPlayer)
            }
            for (section in order) {
                if (section != HomeSection.FAVORITES && !show(section)) continue
                when (section) {
                    // Jump back in: only when nothing is playing (otherwise the player bar already shows it).
                    HomeSection.JUMP_BACK -> {
                        val last = user.lastStationId?.let { id -> (user.recents + user.favorites).firstOrNull { it.id == id } }
                        if (player.station == null && last != null) item(key = "jump") { JumpBackCard(last) { vm.play(last) } }
                    }
                    HomeSection.FAVORITES -> {
                        item(key = "favh") { RowHeader(stringResource(R.string.tab_favorites)) }
                        if (user.favorites.isEmpty()) {
                            item(key = "favempty") {
                                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(stringResource(R.string.favorites_empty), textAlign = TextAlign.Center)
                                    Spacer(Modifier.height(12.dp))
                                    Button(onClick = onBrowse) { Text(stringResource(R.string.tab_browse)) }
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
                                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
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
                    HomeSection.PODCASTS -> {
                        val cont = if (podcastsOn) vm.continueListening(pods) else emptyList()
                        if (cont.isNotEmpty()) item(key = "pods") {
                            RowHeader("🎧 " + stringResource(R.string.continue_listening), stringResource(R.string.continue_listening_sub))
                            EpisodeCardRow(vm, cont, pods.progress)
                        }
                    }
                    HomeSection.RECENT -> if (user.recents.isNotEmpty()) item(key = "recent") {
                        RowHeader(recentTitle, stringResource(R.string.recent_stations_sub), stringResource(R.string.see_all)) {
                            page = StationListPage("recent", recentTitle) { user.recents }
                        }
                        StationCardRow(user.recents.take(15), player, favoriteIds, vm)
                    }
                    HomeSection.MY_STREAMS -> if (user.myStreams.isNotEmpty()) item(key = "mine") {
                        RowHeader(stringResource(R.string.my_streams), stringResource(R.string.my_streams_sub))
                        StationCardRow(user.myStreams, player, favoriteIds, vm) { st, close ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.remove)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_delete), null) },
                                onClick = { close(); vm.removeMyStream(st.id) },
                            )
                        }
                    }
                    HomeSection.TIME_OF_DAY -> item(key = "tod$hour") {
                        val (state, _) = rememberLoad("tod", hour) { vm.discover.timeOfDay(hour) }
                        when (state) {
                            Load.Loading -> { RowHeader(" "); PlaceholderRow() }
                            is Load.Ready -> if (state.value.stations.isNotEmpty()) {
                                val pick = state.value
                                RowHeader("${pick.emoji} ${pick.label(hebrew)}", stringResource(R.string.time_of_day_sub), stringResource(R.string.see_all)) {
                                    page = StationListPage("tod", pick.label(hebrew)) { pick.stations }
                                }
                                StationCardRow(pick.stations, player, favoriteIds, vm)
                            }
                            is Load.Error -> Unit
                        }
                    }
                    HomeSection.TRENDING -> item(key = "trending") {
                        RemoteRow(
                            vm, player, favoriteIds, "trending",
                            "🔥 " + stringResource(R.string.trending), stringResource(R.string.trending_sub),
                            onSeeAll = { title, list -> page = StationListPage("trending", title) { list } },
                        ) { vm.discover.trending() }
                    }
                    HomeSection.FOR_YOU -> item(key = "foryou:" + favoriteIds.hashCode()) {
                        RemoteRow(
                            vm, player, favoriteIds, "foryou" + favoriteIds.hashCode(),
                            stringResource(R.string.for_you), stringResource(R.string.for_you_sub),
                            onSeeAll = { title, list -> page = StationListPage("foryou", title) { list } },
                        ) { vm.discover.forYou(user.favorites, user.recents) }
                    }
                    HomeSection.COLLECTIONS -> item(key = "collections") {
                        RowHeader(stringResource(R.string.collections), stringResource(R.string.collections_sub))
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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

            item(key = "hint") {
                Text(
                    stringResource(R.string.home_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp, start = 24.dp, end = 24.dp),
                )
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
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onPlay),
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
        TopAppBar(
            title = { Text(page.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back)) } },
        )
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
                            onClick = { vm.play(st) },
                            onToggleFavorite = { vm.toggleFavorite(st) },
                        )
                        HorizontalDivider(Modifier.padding(start = 80.dp), thickness = 0.5.dp)
                    }
                }
            }
        }
    }
}
