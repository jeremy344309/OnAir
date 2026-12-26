package com.israeliradio.app.ui

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.data.LocalFiles
import com.israeliradio.app.data.Quality
import com.israeliradio.app.data.Station
import com.israeliradio.app.lyrics.Lyrics
import com.israeliradio.app.playback.NowPlaying
import com.israeliradio.app.playback.RefreshStart
import com.israeliradio.app.songid.SongIdMode
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.SongPerson
import com.israeliradio.app.songinfo.lyricsUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal enum class PlayerTab(val label: Int) { SONG(R.string.ptab_song), LYRICS(R.string.lyrics), INSIGHTS(R.string.ptab_insights), SCHEDULE(R.string.schedule_button) }

/** What the Lyrics tab says before you open it. */
internal enum class LyricsTag(val label: Int, val spoken: Int) {
    LIVE(R.string.lyr_live, R.string.lyr_live_long), TEXT(R.string.lyr_text, R.string.lyr_text_long), NONE(R.string.lyr_none, R.string.lyr_none_long), CHECKING(R.string.lyr_checking, R.string.lyr_checking_long)
}

internal fun lyricsTagOf(words: Lyrics?, canFollow: Boolean): LyricsTag = when {
    words == null || words.empty || words.instrumental -> LyricsTag.NONE
    words.synced && canFollow -> LyricsTag.LIVE
    else -> LyricsTag.TEXT
}

/** The station's name and stream quality at the top of the player, and "More". */
@Composable
fun PlayerHeader(vm: PlayerViewModel, player: PlayerUi, onMore: () -> Unit) {
    val station = player.station ?: return
    val isFile = station.kind == LocalFiles.KIND
    if (station.isOnDemand && !isFile) return
    val ctx = LocalContext.current
    val streamInfo by vm.streamInfo.collectAsStateWithLifecycle()
    var showInfo by remember { mutableStateOf(false) }
    val now by vm.nowPlaying.collectAsStateWithLifecycle()
    if (showInfo) StationInfoSheet(station, streamInfo, now, player.playing) { showInfo = false }
    // The file's sound quality (format, sample rate, bit depth, kbps), like a station's stream quality.
    val fileUri = station.streams.firstOrNull()
    val fileQuality by produceState<String?>(null, fileUri, isFile) {
        value = if (isFile && fileUri != null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.israeliradio.app.data.FileTags.quality(ctx, fileUri) } else null
    }
    // (Large text grows only so far up here, where there is one line of room.)
    CappedText(1.4f) {
        Row(Modifier.fillMaxWidth().padding(start = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            val label = stringResource(R.string.info_title)
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).then(if (isFile) Modifier else Modifier.clickable(onClickLabel = label, role = Role.Button) { showInfo = true }).padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    if (isFile) station.show ?: stringResource(R.string.my_files) else station.displayName(isHebrew()),
                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                // The show on air; without one, how good the stream is. (A tap shows everything about the stream.)
                val show = now?.takeIf { it.stationId == station.id && it.song != null }?.program
                (if (isFile) fileQuality else show ?: qualityLabel(station, streamInfo) ?: label)?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            TextButton(onClick = onMore) { Text(stringResource(R.string.player_options), maxLines = 1) }
        }
    }
}

/** Text that follows the phone's text size only up to [max] (for one-line places). */
@Composable
internal fun CappedText(max: Float, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale.coerceAtMost(max)), content = content)
}

/** Re-checking the song: the station's feed, the details, and Shazam. */
private class SongRefresh(val message: Int?, val tick: Int, val run: () -> Unit)

@Composable
private fun rememberRefresh(vm: PlayerViewModel, song: SongInfo?): SongRefresh {
    var tick by remember { mutableIntStateOf(0) }
    var msg by remember { mutableStateOf<Int?>(null) }
    val nowSong by rememberUpdatedState(song)
    LaunchedEffect(tick) {
        if (tick == 0) return@LaunchedEffect
        val before = nowSong
        // Shazam needs about 12 s of sound; done as soon as anything changed.
        var waited = 0
        while (waited < 25 && nowSong == before) { delay(1_000); waited++ }
        msg = if (nowSong != before) R.string.refresh_updated else R.string.refresh_same
        delay(4_000)
        msg = null
    }
    LaunchedEffect(msg) { if (msg == R.string.refresh_too_soon || msg == R.string.refresh_not_playing) { delay(3_000); msg = null } }
    return SongRefresh(msg, tick) {
        when (vm.refreshSong()) {
            RefreshStart.STARTED -> { msg = R.string.refresh_checking; tick++ }
            RefreshStart.TOO_SOON -> if (msg != R.string.refresh_checking) msg = R.string.refresh_too_soon
            RefreshStart.NOTHING_PLAYING -> msg = R.string.refresh_not_playing
        }
    }
}

/** Looks the lyrics up once per song (while the player is open and the setting is on), so the tab can say what there is. */
@Composable
private fun rememberLyricsTag(vm: PlayerViewModel, song: SongInfo?, station: Station): LyricsTag? {
    val on by vm.lyricsLookup.collectAsStateWithLifecycle()
    val idMode by vm.songIdMode.collectAsStateWithLifecycle()
    val isFile = station.kind == LocalFiles.KIND
    val tag by produceState<LyricsTag?>(null, on, song?.key, song?.complete, song?.durationMs, station.id, idMode) {
        if (!on || (song == null && !isFile)) { value = null; return@produceState }
        value = LyricsTag.CHECKING
        // The song's length decides whether timed words fit: wait for its details (this starts again when they come).
        if (song != null && !song.complete && !isFile) delay(12_000)
        value = try { lyricsTagOf(vm.lyrics(song, station), isFile || idMode != SongIdMode.OFF) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { null } // not reached: nothing is claimed
    }
    return tag
}

@Composable
fun FullPlayer(
    vm: PlayerViewModel,
    player: PlayerUi,
    now: NowPlaying?,
    savedKeys: Set<String>,
    isFavorite: Boolean,
    onFavorite: () -> Unit,
    more: Boolean,
    onMoreDone: () -> Unit,
) {
    val station = player.station ?: return
    val isFile = station.kind == LocalFiles.KIND
    if (station.isOnDemand && !isFile) {
        // A recording: its own player (seek bar, skip, speed).
        Box(Modifier.verticalScroll(rememberScrollState())) { RecordingPlayer(vm, player, station) }
        return
    }
    val np = now?.takeIf { it.stationId == station.id }
    val song = np?.song
    val he = vm.songHebrew(song)
    // "Visible" only while the screen is really on (locking the phone with the player open lets the analysis rest).
    androidx.lifecycle.compose.LifecycleStartEffect(Unit) { vm.setPlayerVisible(true); onStopOrDispose { vm.setPlayerVisible(false) } }
    val music by vm.music.collectAsStateWithLifecycle()
    val insightsOn by vm.musicInsights.collectAsStateWithLifecycle()
    val refresh = rememberRefresh(vm, song)
    val tag = rememberLyricsTag(vm, song, station)
    val tabs = buildList { add(PlayerTab.SONG); add(PlayerTab.LYRICS); add(PlayerTab.INSIGHTS); if (station.schedule != null) add(PlayerTab.SCHEDULE) }
    var chosen by rememberSaveable { mutableStateOf(PlayerTab.SONG) }
    val tab = chosen.takeIf { it in tabs } ?: PlayerTab.SONG
    var viewerAt by remember(song?.key) { mutableStateOf<String?>(null) }
    val photosOn by vm.peoplePhotos.collectAsStateWithLifecycle()
    val chosenLayout by vm.playerLayout.collectAsStateWithLifecycle()
    // Without photos there is nothing to arrange: the large cover.
    val layout = if (photosOn) chosenLayout else PlayerLayout.LARGE
    val speaks = if (song == null) isHebrew() else he
    val found = rememberPlayerPeople(vm, song, np?.host, station.id, speaks, refresh.tick, photosOn, if (song == null && layout.places > 0) 4 else layout.places)
    val rows = remember(song, found.people, he) { song?.let { creditRows(it, found.people, he) }.orEmpty() }
    var artists by remember(song?.key) { mutableStateOf(false) }
    if (artists && song != null) ArtistsSheet(vm, song, found.people, he, onOpen = { artists = false; viewerAt = it }) { artists = false }
    viewerAt?.let { at ->
        val images = song?.let { songImages(it, rows, he) }.orEmpty() + found.hosts.mapNotNull { h -> h.info?.imageUrl?.let { ViewerImage(it, h.name + (ageTag(h.info, speaks)?.let { a -> " $a" } ?: "") + "\n" + roleText(h, speaks)) } }
        ImageViewer(images.distinctBy { it.url }, images.distinctBy { it.url }.indexOfFirst { it.url == at }.coerceAtLeast(0), extra = { i -> i.artist?.let { FollowButton(vm, it, he) } }) { viewerAt = null }
    }

    // The living background: colours from the cover (or the station's logo), moving with the music.
    val livingOn by vm.livingBackground.collectAsStateWithLifecycle()
    val moodOn by vm.moodBackground.collectAsStateWithLifecycle()
    val dark = com.israeliradio.app.ui.theme.LocalOnAirStyle.current.dark
    val coverColors = rememberArtColors(song?.artworkUrl, livingOn) { song?.artworkUrl }
    val stationColors = rememberStationColors(station, livingOn)
    val songKey = song?.key ?: "@${station.id}"
    val ambience = remember(coverColors, stationColors, music.summary, music.kind, moodOn, insightsOn, songKey) {
        ambienceFor(
            coverColors, stationColors, music.summary?.takeIf { insightsOn && music.songKey == songKey },
            talk = insightsOn && music.kind == com.israeliradio.app.analysis.SoundKind.TALK, followMood = moodOn && insightsOn,
        )
    }
    val cover: @Composable (Dp, Boolean) -> Unit = { size, withButtons ->
        val one: @Composable () -> Unit = { PlayerCover(vm, player, station, song, size, withButtons, stay = layout != PlayerLayout.LARGE) { viewerAt = song?.artworkUrl } }
        // Your files: swipe the cover for the next or the previous song.
        if (isFile && (player.nextStation != null || player.previousStation != null)) CoverPages(vm, player, station, size, narrow = !withButtons) { one() } else one()
    }
    val openFace: (Face) -> Unit = { f -> viewerAt = f.person?.info?.imageUrl }
    val chosenViz by vm.visualizer.collectAsStateWithLifecycle(); val viz = VizMarker.working(LocalContext.current, chosenViz)
    if (vizFull) VizFullScreen(vm) { vizFull = false }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vizFull = false } }
    val tabRow: @Composable () -> Unit = { PlayerTabs(tabs, tab, tag) { chosen = it } }
    val songTab: @Composable () -> Unit = { SongTab(vm, player, station, np, song, he, rows, refresh, found, layout) { viewerAt = it } }

    // Over the colours of the cover the quieter words need to be stronger than on a plain page.
    val plain = MaterialTheme.colorScheme
    val strong = if (livingOn && ambience != null) plain.copy(onSurfaceVariant = androidx.compose.ui.graphics.lerp(plain.onSurfaceVariant, plain.onSurface, .65f)) else plain
    val press = androidx.compose.foundation.LocalIndication.current // (MaterialTheme brings its own; on a TV it is the ring around the remote's place.)
    MaterialTheme(colorScheme = strong) { CompositionLocalProvider(androidx.compose.foundation.LocalIndication provides press) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        if (livingOn && ambience != null) LivingBackground(ambience, player.playing, strength = if (dark) 0.5f else 0.34f, beat = { vm.visualizerEngine.beatNow() }, modifier = Modifier.matchParentSize())
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                val text = LocalDensity.current.fontScale
                val wide = maxWidth > 600.dp && maxWidth > maxHeight * 1.15f
                val history = rememberHistory(vm, station)
                if (wide) Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    // Sideways and on tablets: the cover beside the tabs.
                    // (A phone on its side has no height for the moving bars.)
                    val low = this@BoxWithConstraints.maxHeight < 420.dp
                    val size = minOf(this@BoxWithConstraints.maxWidth * .36f, this@BoxWithConstraints.maxHeight - (if (LocalBox.current) 92.dp + 80.dp * text else 10.dp + 68.dp * text + (if (low) 0.dp else 34.dp))).coerceIn(if (LocalBox.current) 120.dp else COVER_LEAST, 340.dp)
                    Column(Modifier.width(maxOf(size + 24.dp, 250.dp)).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                        val box = LocalBox.current
                        PlayerCover(vm, player, station, song, size, !box, stay = layout != PlayerLayout.LARGE, strip = !low) { viewerAt = song?.artworkUrl }; Spacer(Modifier.height(10.dp)); PlayerTitle(player, np, song, he) { artists = true }
                        if (box) { Spacer(Modifier.height(10.dp)); StandingButtons(vm, player, viz) }
                        if (isFile) FileControls(vm, player, station)
                    }
                    Column(Modifier.weight(1f)) {
                        tabRow(); Spacer(Modifier.height(8.dp))
                        if (tab == PlayerTab.SONG) LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                            // (One item: people who come later would otherwise stand above what is in sight.)
                            item(key = "song") {
                                if (found.faces.isNotEmpty()) { if (LocalBox.current) FaceList(found.faces, PlayerRoom(600.dp, 500.dp, 1f, false, false), speaks, openFace, photo = 88.dp)
                                else Box(Modifier.padding(bottom = 10.dp)) { FaceRow(found.faces, 84.dp, minOf(this@BoxWithConstraints.maxWidth * .56f, 560.dp), speaks, openFace) } }
                                songTab()
                            }
                            under(vm, player, station, history, savedKeys, isFile) }
                        else TabPage(vm, tab, player, station, song, he, music, insightsOn)
                    }
                } else if (tab == PlayerTab.SONG) {
                    val room = PlayerRoom(minOf(maxWidth, 640.dp), maxHeight, text, viz == VisualizerStyle.BARS, isFile)
                    val top = androidx.compose.foundation.lazy.rememberLazyListState()
                    LazyColumn(
                        Modifier.widthIn(max = 640.dp).fillMaxSize().softTop { if (top.firstVisibleItemIndex == 0) top.firstVisibleItemScrollOffset else 0 }, top, horizontalAlignment = Alignment.CenterHorizontally, contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
                    ) {
                        item(key = "cover") {
                            val title: @Composable () -> Unit = {
                                Box(Modifier.padding(horizontal = 24.dp)) { PlayerTitle(player, np, song, he) { artists = true } }
                                if (isFile) Box(Modifier.padding(horizontal = 24.dp)) { FileControls(vm, player, station) }
                            }
                            val buttons: @Composable () -> Unit = { StandingButtons(vm, player, viz) }
                            // Someone speaks and nobody sings: they are the picture.
                            if (song == null && found.faces.size in 1..2) Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                HostPictures(found.faces, room, speaks, openFace); Spacer(Modifier.height(14.dp)); buttons(); Spacer(Modifier.height(12.dp)); title(); Spacer(Modifier.height(12.dp))
                            } else CoverAndPeople(if (song == null && layout != PlayerLayout.LARGE) PlayerLayout.ROW else layout, room, found.faces, found.searching && song != null, speaks, found.steady, cover, buttons, title, openFace)
                        }
                        stickyHeader(key = "tabs") { Box(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) { tabRow() } }
                        item(key = "song") { Box(Modifier.padding(horizontal = 20.dp)) { songTab() } }
                        under(vm, player, station, history, savedKeys, isFile, Modifier.padding(horizontal = 20.dp))
                    }
                } else Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
                    SmallHeader(vm, player, station, np, song, he)
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { tabRow() }
                    TabPage(vm, tab, player, station, song, he, music, insightsOn)
                }
            }
            PlayerActions(vm, player, station, song, he, savedKeys, isFavorite, onFavorite)
        }
    } } }
    if (more) MoreSheet(vm, player, station, song, now, onMoreDone, onArtist = { artists = true }) { viewerAt = song?.artworkUrl }
}

@Composable
private fun rememberHistory(vm: PlayerViewModel, station: Station): List<com.israeliradio.app.songinfo.HistoryEntry> {
    val version by vm.historyVersion.collectAsStateWithLifecycle()
    return remember(version, station.id) { vm.history(station.id) }
}

/** Below the song's details: what played before (stations) or what comes next (your files). */
private fun androidx.compose.foundation.lazy.LazyListScope.under(
    vm: PlayerViewModel, player: PlayerUi, station: Station, history: List<com.israeliradio.app.songinfo.HistoryEntry>, savedKeys: Set<String>, isFile: Boolean, modifier: Modifier = Modifier,
) {
    item(key = "underh") {
        Column(modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp)) {
            Text(stringResource(if (isFile) R.string.up_next_folder else R.string.recently_played), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            val empty = if (isFile) R.string.no_up_next.takeIf { player.upNext.isEmpty() } else R.string.no_song_history.takeIf { history.isEmpty() }
            empty?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    if (isFile) items(player.upNext, key = { "q" + it.id }) { f -> Box(modifier) { UpNextRow(f) { vm.playQueued(f.id) } } }
    else items(history, key = { it.song.key + it.at.epochSecond }) { e ->
        val ctx = LocalContext.current
        val name = station.displayName(isHebrew())
        Box(modifier) {
            HistoryRow(e, station, vm.songHebrew(e.song), e.song.key in savedKeys, onSave = { vm.toggleSavedSong(e.song, name) }, onLyrics = { openUrl(ctx, lyricsUrl(e.song)) })
        }
    }
}

// ---------------------------------------------------------------- cover and controls

/**
 * The cover (inside the chosen visualizer) with previous, pause and next over it. While playing the
 * buttons fade after a few seconds and come back on a tap; paused, or with a screen reader, they stay.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayerCover(vm: PlayerViewModel, player: PlayerUi, station: Station, song: SongInfo?, size: Dp, /** the play buttons on the cover; else they stand under it */ withButtons: Boolean, /** they stay in sight */ stay: Boolean = false, strip: Boolean = true, onPicture: () -> Unit) {
    val chosen by vm.visualizer.collectAsStateWithLifecycle(); val viz = VizMarker.working(LocalContext.current, chosen); val still = rememberStill(); val goes = player.playing && !still
    val c1 = MaterialTheme.colorScheme.primary; val c2 = MaterialTheme.colorScheme.tertiary
    val music by vm.music.collectAsStateWithLifecycle()
    val insightsOn by vm.musicInsights.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val reader = remember { (ctx.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager) }
    val box = LocalBox.current
    var shown by remember { mutableStateOf(true) }
    var poke by remember { mutableIntStateOf(0) }
    LaunchedEffect(player.playing, poke, station.id, stay) {
        shown = true
        if (!player.playing || stay) return@LaunchedEffect
        delay(3_500)
        if (reader?.isTouchExplorationEnabled != true && !box) shown = false
    }
    val round = viz == VisualizerStyle.RING || viz == VisualizerStyle.MUSIC_WHEEL
    val showLabel = stringResource(R.string.show_buttons); val pictureLabel = stringResource(R.string.see_cover)
    val full = vizFull
    // A moving picture stands where the cover is, with the buttons under it, never over it.
    if (viz.isScene) {
        val cover = rememberNowCover(vm); val name = stringResource(viz.label); val fullLabel = stringResource(R.string.viz_full); val high = if (withButtons) size - 66.dp else size
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(if (withButtons) minOf(high * 1.5f, LocalConfiguration.current.screenWidthDp.dp - 40.dp).coerceAtLeast(size) else size, high).clip(RoundedCornerShape(24.dp)).semantics { contentDescription = name }
                    .combinedClickable(role = Role.Button, onClickLabel = fullLabel, onLongClickLabel = pictureLabel.takeIf { song?.artworkUrl != null }, onLongClick = { if (song?.artworkUrl != null) onPicture() }) { vizFull = true },
            ) {
                VizAny(viz, vm.visualizerEngine, { com.israeliradio.app.viz.TapSource(vm.audioTap) { vm.ui.value.playing } }, player.playing && !full && vizListOpen == 0, still, cover, Modifier.fillMaxSize(), pixels = if (box) 300_000 else 400_000, rate = if (box) 30 else 60, guarded = !full && vizListOpen == 0, onFail = { VizMarker.setBroken(ctx, viz); vm.setVisualizer(VisualizerStyle.BARS); android.widget.Toast.makeText(ctx, ctx.getString(R.string.viz_failed), android.widget.Toast.LENGTH_LONG).show() }) { z -> SongArt(song, station, z, corner = 0.dp) }
                Icon(painterResource(R.drawable.ic_fullscreen), null, Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).background(Color.Black.copy(alpha = .4f), CircleShape).padding(5.dp), tint = Color.White.copy(alpha = .9f))
            }
            if (withButtons) { Spacer(Modifier.height(4.dp)); Box(Modifier.width(maxOf(size, 230.dp)), contentAlignment = Alignment.Center) { CoverButtons(vm, player, maxOf(size, 230.dp), { vm.togglePlay() }, onCover = false, low = true) } }
        }
        return
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(size).clip(if (round) CircleShape else RoundedCornerShape(28.dp))
                .then(if (box) Modifier else Modifier.combinedClickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = if (withButtons && !stay) showLabel else pictureLabel, onLongClickLabel = pictureLabel.takeIf { song?.artworkUrl != null },
                    onLongClick = { if (song?.artworkUrl != null) onPicture() },
                ) { if (!withButtons || stay) { if (song?.artworkUrl != null) onPicture() } else if (shown && player.playing) shown = false else poke++ }),
            contentAlignment = Alignment.Center,
        ) {
            when (viz) {
                VisualizerStyle.MUSIC_WHEEL -> MusicWheel(
                    vm.visualizerEngine, goes, c1, c2, size,
                    keyTonic = music.summary?.takeIf { insightsOn && music.songKey == (song?.key ?: "@${station.id}") }?.key?.takeIf { it.confidence >= 0.35f }?.tonic,
                ) { SongArt(song, station, size * .66f, corner = size * .33f) }
                VisualizerStyle.RING -> VisualizerRing(vm.visualizerEngine, goes, c1, c2, size) { SongArt(song, station, size * .67f, corner = size * .335f) }
                else -> SongArt(song, station, size, corner = 0.dp)
            }
            androidx.compose.animation.AnimatedVisibility(shown && withButtons, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
                Box(Modifier.size(size).background(Brush.verticalGradient(.35f to Color.Transparent, 1f to Color.Black.copy(alpha = .62f))), contentAlignment = if (round) Alignment.Center else Alignment.BottomCenter) {
                    CoverButtons(vm, player, size, { vm.togglePlay(); poke++ })
                }
            }
            if (player.buffering && !shown && withButtons) CircularProgressIndicator(Modifier.size(56.dp), color = Color.White)
        }
        if (viz == VisualizerStyle.BARS && withButtons && strip) VisualizerStrip(
            viz, vm.visualizerEngine, goes, c1, c2,
            Modifier.padding(top = 8.dp).width(size).height(26.dp).clip(RoundedCornerShape(8.dp)),
        )
    }
}

/** The play buttons under the cover, always in sight; the sound moves quietly behind them. */
@Composable
private fun StandingButtons(vm: PlayerViewModel, player: PlayerUi, viz: VisualizerStyle) {
    val c = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.widthIn(max = 236.dp).fillMaxWidth().heightIn(min = 72.dp), contentAlignment = Alignment.Center) {
        if (viz == VisualizerStyle.BARS)
            VisualizerStrip(viz, vm.visualizerEngine, player.playing && !rememberStill(), c.primary.copy(alpha = .3f), c.tertiary.copy(alpha = .3f), Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)))
        CoverButtons(vm, player, maxWidth, vm::togglePlay, onCover = false)
    }
}

/** Previous, pause and next, with the name of the station (or song) that each of the outer ones goes to. Held: all of them. */
@Composable
private fun CoverButtons(vm: PlayerViewModel, player: PlayerUi, size: Dp, onToggle: () -> Unit, onCover: Boolean = true, /** as little height as possible */ low: Boolean = false) {
    val big = if (low) 48.dp else (size * .25f).coerceIn(56.dp, 76.dp); val small = if (low) 48.dp else (size * .18f).coerceIn(48.dp, 54.dp)
    val he = isHebrew(); val isFile = player.station?.kind == LocalFiles.KIND; var all by remember { mutableStateOf(false) }
    val before = player.previousStation?.displayName(he); val after = player.nextStation?.displayName(he)
    val more: (() -> Unit)? = if (isFile || LocalBox.current) null else ({ all = true })
    if (all) QueueSheet(vm, player) { all = false }
    // Media controls keep their direction in Hebrew too (previous on the left, next on the right).
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.width(size).padding(bottom = if (onCover) 8.dp else 0.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(horizontalArrangement = Arrangement.spacedBy(size * .07f), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(R.drawable.ic_skip_previous, stringResource(if (isFile) R.string.previous_song else R.string.previous) + before?.let { ": $it" }.orEmpty(), small, player.hasPrevious, onCover, more, vm::previous)
                // (On a TV yellow is only where the remote is.)
                var here by remember { mutableStateOf(false) }; val quiet = LocalBox.current && !here
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(big).clip(CircleShape).background(if (quiet) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primary).boxFirst().onFocusChanged { here = it.isFocused }.clickable(role = Role.Button, onClick = onToggle), contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(if (player.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play), stringResource(if (player.wantsToPlay) R.string.pause else R.string.play),
                            Modifier.size(big * .52f), tint = if (quiet) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                    if (player.buffering) CircularProgressIndicator(Modifier.size(big + 8.dp), strokeWidth = 3.dp, color = Color.White)
                }
                RoundButton(R.drawable.ic_skip_next, stringResource(if (isFile) R.string.next_song else R.string.next) + after?.let { ": $it" }.orEmpty(), small, player.hasNext, onCover, more, vm::next)
            }
            // (Said by the buttons themselves to a screen reader.)
            if (before != null || after != null) CappedText(1.25f) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(top = 4.dp).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (n in listOf(before, after)) Text(
                        n.orEmpty(), color = if (onCover) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** The stations that Previous and Next go through; a press plays one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(vm: PlayerViewModel, player: PlayerUi, onClose: () -> Unit) {
    val list = remember { vm.stationQueue() }; val he = isHebrew()
    ModalBottomSheet(onDismissRequest = onClose, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth(), state = androidx.compose.foundation.lazy.rememberLazyListState((list.indexOfFirst { it.id == player.station?.id } - 2).coerceAtLeast(0)), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp)) { Text(stringResource(R.string.queue_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text(stringResource(R.string.queue_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) } }
            items(list, key = { it.id }) { st -> val on = st.id == player.station?.id
                Row(Modifier.fillMaxWidth().clickable { vm.playQueued(st.id); onClose() }.background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StationLogo(st, 40.dp); Spacer(Modifier.width(14.dp)); Text(st.displayName(he), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (on) Text(stringResource(R.string.on_now), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RoundButton(icon: Int, label: String, size: Dp, enabled: Boolean, onCover: Boolean, onHold: (() -> Unit)?, onClick: () -> Unit) {
    val on = MaterialTheme.colorScheme
    Box(
        Modifier.size(size).clip(CircleShape).background(if (onCover) Color.Black.copy(alpha = .55f) else on.surfaceContainerHighest.copy(alpha = .9f)).combinedClickable(enabled = enabled, role = Role.Button, onLongClickLabel = if (onHold != null) stringResource(R.string.queue_title) else null, onLongClick = onHold, onClick = onClick), contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), label, Modifier.size(size * .56f), tint = (if (onCover) Color.White else on.onSurface).copy(alpha = if (enabled) 1f else .35f)) }
}

/** The song with its year and artist; or the show and its host. */
@Composable
private fun PlayerTitle(player: PlayerUi, np: NowPlaying?, song: SongInfo?, he: Boolean, onArtist: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (song != null) {
            SongTitle(song, he)
            Text(
                song.displayArtist(he), style = MaterialTheme.typography.titleMedium.byContent(), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = if (LocalBox.current) Modifier else Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = stringResource(R.string.about_artist), onClick = onArtist).padding(horizontal = 10.dp, vertical = 2.dp),
            )
        } else {
            Text(np?.program ?: player.title ?: "", style = MaterialTheme.typography.headlineSmall.byContent(), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            np?.host?.takeIf { np.program == null || !com.israeliradio.app.songinfo.sameShowAndHost(np.program, it) }?.let {
                Text(it, style = MaterialTheme.typography.titleMedium.byContent(), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        PlayerStatus(player)
    }
}

@Composable
private fun PlayerStatus(player: PlayerUi) {
    val status = player.error ?: if (player.buffering) stringResource(R.string.buffering) else return
    Text(status, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = if (player.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The small cover, title and play button above the other tabs. */
@Composable
private fun SmallHeader(vm: PlayerViewModel, player: PlayerUi, station: Station, np: NowPlaying?, song: SongInfo?, he: Boolean) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        SongArt(song, station, 64.dp, corner = 14.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            val title = song?.let { it.displayTitle(he) + (it.year?.let { y -> " ($y)" } ?: "") } ?: np?.program ?: player.title ?: ""
            Text(title, style = MaterialTheme.typography.titleMedium.byContent(), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            (song?.displayArtist(he) ?: np?.host)?.let { Text(it, style = MaterialTheme.typography.bodyMedium.byContent(), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            PlayerStatus(player)
        }
        PlayButton(player, size = 52, onToggle = vm::togglePlay)
    }
}

/** Your files: seek bar, shuffle and repeat. */
@Composable
private fun FileControls(vm: PlayerViewModel, player: PlayerUi, station: Station) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ModeButton(R.drawable.sym_shuffle, stringResource(R.string.shuffle), player.shuffle, vm::toggleShuffle)
            Box(Modifier.weight(1f)) { FileSeekBar(vm, station) }
            val repeat = androidx.media3.common.Player.REPEAT_MODE_ONE == player.repeat
            ModeButton(
                if (repeat) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
                stringResource(when (player.repeat) { androidx.media3.common.Player.REPEAT_MODE_ALL -> R.string.repeat_all; androidx.media3.common.Player.REPEAT_MODE_ONE -> R.string.repeat_one; else -> R.string.repeat_off }),
                player.repeat != androidx.media3.common.Player.REPEAT_MODE_OFF, vm::cycleRepeat,
            )
        }
    }
}

/** A picture that slides under the header fades out there instead of being cut off flat. [scrolled]: how far, in pixels. */
private fun Modifier.softTop(scrolled: () -> Int): Modifier = graphicsLayer { compositingStrategy = if (scrolled() > 0) androidx.compose.ui.graphics.CompositingStrategy.Offscreen else androidx.compose.ui.graphics.CompositingStrategy.Auto }.drawWithContent {
    drawContent()
    val y = scrolled(); if (y > 0) drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, endY = minOf(y.toFloat(), 28.dp.toPx())), size = size.copy(height = minOf(y.toFloat(), 28.dp.toPx())), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
}

// ---------------------------------------------------------------- tabs

@Composable
private fun PlayerTabs(tabs: List<PlayerTab>, selected: PlayerTab, tag: LyricsTag?, onSelect: (PlayerTab) -> Unit) {
    val on = MaterialTheme.colorScheme
    CappedText(1.3f) {
        Surface(shape = RoundedCornerShape(50), color = on.surfaceContainerHigh.copy(alpha = .94f), modifier = Modifier.fillMaxWidth()) {
            BoxWithConstraints {
                // Too wide for the screen: less room around the words, then a small sign for the lyrics instead of a word;
                // only with very large text the row can be moved, and the chosen tab comes into sight.
                val sight = chosenInSight(selected); val tight = tabRoom(tabs, tag != null, maxWidth)
                EvenTabs(Modifier.horizontalScroll(sight.scroll).widthIn(min = maxWidth).padding(4.dp)) {
                    for (t in tabs) {
                        val sel = t == selected
                        val shownTag = tag.takeIf { t == PlayerTab.LYRICS }
                        val spoken = shownTag?.let { stringResource(it.spoken) }
                        Row(
                            Modifier.then(if (sel) sight.here else Modifier).heightIn(min = 44.dp).clip(RoundedCornerShape(50)).background(if (!sel) Color.Transparent else if (LocalBox.current) on.secondaryContainer else on.primary)
                                .clickable(role = Role.Tab) { onSelect(t) }.semantics { this.selected = sel; if (spoken != null) stateDescription = spoken }.padding(horizontal = if (tight > 0) 8.dp else 14.dp),
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(t.label), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = if (!sel) on.onSurface else if (LocalBox.current) on.onSecondaryContainer else on.onPrimary, maxLines = 1)
                            if (shownTag != null) { Spacer(Modifier.width(6.dp)); if (tight > 1) LyricsDot(shownTag, if (!sel) on.onSurface else if (LocalBox.current) on.onSecondaryContainer else on.onPrimary) else LyricsTagChip(shownTag, sel && !LocalBox.current) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * How the tabs fit: 0 as they are, 1 with less room around the words, 2 with a sign instead of the
 * lyrics word. Reckoned with the longest of those words, so nothing jumps when the lyrics are found.
 */
@Composable
private fun tabRoom(tabs: List<PlayerTab>, tag: Boolean, width: Dp): Int {
    val m = androidx.compose.ui.text.rememberTextMeasurer(); val d = LocalDensity.current
    val style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold); val small = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
    val words = tabs.map { stringResource(it.label) }; val tags = if (tag) LyricsTag.entries.map { stringResource(it.label) } else emptyList()
    return remember(words, tags, width, d, style, small) { with(d) {
        val w = words.sumOf { m.measure(it, style, maxLines = 1).size.width + 1 }; val t = tags.maxOfOrNull { m.measure(it, small, maxLines = 1).size.width }?.let { it + 18.dp.roundToPx() } ?: 0
        val room = width.roundToPx() - 8.dp.roundToPx()
        if (w + t + 28.dp.roundToPx() * words.size <= room) 0 else if (w + t + 16.dp.roundToPx() * words.size <= room) 1 else 2
    } }
}

/** The lyrics tag as a sign: filled = moving with the song, lines = plain text, a ring = none, nothing while looking. */
@Composable
private fun LyricsDot(tag: LyricsTag, color: Color) {
    if (tag == LyricsTag.CHECKING) { Spacer(Modifier.width(9.dp)); return }
    androidx.compose.foundation.Canvas(Modifier.size(9.dp)) {
        when (tag) {
            LyricsTag.LIVE -> drawCircle(color)
            LyricsTag.TEXT -> for (i in 0..2) drawLine(color, androidx.compose.ui.geometry.Offset(0f, size.height * (.2f + i * .3f)), androidx.compose.ui.geometry.Offset(size.width * (if (i == 2) .6f else 1f), size.height * (.2f + i * .3f)), 1.5.dp.toPx())
            else -> drawCircle(color, size.minDimension / 2 - .8.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
        }
    }
}

/** Tabs side by side over the whole width: equally wide when their words allow it, and otherwise the room that is left is shared equally. */
@Composable
private fun EvenTabs(modifier: Modifier, content: @Composable () -> Unit) = androidx.compose.ui.layout.Layout(content, modifier) { m, cons ->
    val need = m.map { it.maxIntrinsicWidth(androidx.compose.ui.unit.Constraints.Infinity) }; val room = cons.minWidth
    val even = if (m.isEmpty()) 0 else room / m.size
    val wide = if (need.all { it <= even }) need.map { even } else { val more = ((room - need.sum()) / m.size.coerceAtLeast(1)).coerceAtLeast(0); need.map { it + more } }
    val p = m.mapIndexed { i, x -> x.measure(androidx.compose.ui.unit.Constraints(minWidth = wide[i], maxWidth = wide[i])) }
    val h = p.maxOfOrNull { it.height } ?: 0
    layout(maxOf(wide.sum(), room), h) { var x = 0; for (t in p) { t.placeRelative(x, (h - t.height) / 2); x += t.width } }
}

@Composable
private fun LyricsTagChip(tag: LyricsTag, onSelected: Boolean) {
    val c = MaterialTheme.colorScheme
    val (bg, fg) = when {
        onSelected -> c.onPrimary to c.primary
        tag == LyricsTag.LIVE -> Color(0xFF0B6B4B) to Color.White
        tag == LyricsTag.TEXT -> Color(0xFF2F4F86) to Color.White
        else -> c.onSurface.copy(alpha = .16f) to c.onSurface
    }
    Text(
        stringResource(tag.label), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = fg, maxLines = 1,
        // (The tab itself says it in words.)
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 6.dp, vertical = 2.dp).then(Modifier.semantics { contentDescription = "" }),
    )
}

@Composable
private fun TabPage(vm: PlayerViewModel, tab: PlayerTab, player: PlayerUi, station: Station, song: SongInfo?, he: Boolean, music: com.israeliradio.app.analysis.MusicState, insightsOn: Boolean) {
    val isFile = station.kind == LocalFiles.KIND
    when (tab) {
        PlayerTab.LYRICS -> if (song == null && !isFile) MessageBox(stringResource(R.string.lyrics_no_song)) else PageLanguage(he) { Column(Modifier.fillMaxSize()) { LyricsPage(vm, song, station, player.playing) } }
        PlayerTab.SCHEDULE -> StationSchedule(station)
        PlayerTab.INSIGHTS -> { val scroll = rememberScrollState(); Column(Modifier.fillMaxSize().boxScroll(scroll).verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when {
                !insightsOn -> { Text(stringResource(R.string.insights_off), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center); Spacer(Modifier.height(12.dp)); FilledTonalButton(onClick = { vm.setMusicInsights(true) }) { Text(stringResource(R.string.insights_turn_on)) } }
                music.available == false -> Text(stringResource(R.string.music_off_error), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                else -> MusicInsightsCard(vm, music, song, station, he)
            }
            if (isFile) {
                var alike by remember { mutableStateOf(false) }
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(onClick = { alike = true }) { Text(stringResource(R.string.sounds_like_files)) }
                if (alike) SoundsLikeSheet(vm, station) { alike = false }
            }
        } }
        PlayerTab.SONG -> Unit
    }
}

/** Under the tabs: who else made it, the album, the show on air, and what to do about a wrong song. */
@Composable
private fun SongTab(vm: PlayerViewModel, player: PlayerUi, station: Station, np: NowPlaying?, song: SongInfo?, he: Boolean, rows: List<CreditRow>, refresh: SongRefresh, found: PlayerPeople, layout: PlayerLayout, onOpen: (String) -> Unit) {
    val showPhotos by vm.peoplePhotos.collectAsStateWithLifecycle()
    val showYears by vm.peopleYears.collectAsStateWithLifecycle()
    var showAlbum by remember(song?.key) { mutableStateOf(false) }
    if (showAlbum && song != null) AlbumSheet(vm, song, he, station) { showAlbum = false }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (song != null) {
            // The artist is under the title already; as before, the row stays when it adds a photo or an age.
            val lines = if (layout == PlayerLayout.LARGE) rows.filterIndexed { i, r -> i > 0 || r.people.any { (showPhotos && it.info?.imageUrl != null) || (showYears && it.info?.born != null) } }
                else linesBeside(rows, found.shown, he)
            SongCredits(lines, he, showPhotos, showYears, onOpen = onOpen, onAlbum = { showAlbum = true })
            if (song.identifiedBy == "shazam") Text(stringResource(R.string.identified_by_shazam), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // Whoever is on air and has a picture isn't named again.
        val unseen = hostsWithout(found.hosts, found.shown)
        if (found.shown.none { it.host }) OnAirLine(vm, np, song != null, refresh.tick, showPhotos, showYears)
        else if (song != null && unseen.isNotEmpty()) OnAirLine(vm, np, true, refresh.tick, showPhotos, showYears, unseen)
        if (song == null && np?.songSource == "unrecognized") Text(stringResource(R.string.song_unrecognized), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (song == null) np?.nextProgram?.let { Text(stringResource(R.string.next_fmt, own(it)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) }
        RefreshNote(refresh.message)
        TextButton(onClick = refresh.run, enabled = refresh.message != R.string.refresh_checking, modifier = Modifier.align(if (song != null) Alignment.Start else Alignment.CenterHorizontally), contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp)) {
            Text(stringResource(if (song != null) R.string.wrong_song else R.string.which_song))
        }
    }
}

/** "Follow artist": Home then says when a favorite station plays them. */
@Composable
private fun FollowButton(vm: PlayerViewModel, a: com.israeliradio.app.data.FollowedArtist, he: Boolean) {
    val user by vm.user.collectAsStateWithLifecycle()
    val on = user.artists.any { f -> listOfNotNull(a.name, a.nameHe, a.nameEn).any(f::isSame) }
    val label = stringResource(if (on) R.string.following_artist else R.string.follow_artist)
    val spoken = label + ": " + a.name(he)
    val m = Modifier.semantics { contentDescription = spoken; role = Role.Button }
    if (on) OutlinedButton(onClick = { vm.toggleArtist(a) }, modifier = m) { Text(label) }
    else FilledTonalButton(onClick = { vm.toggleArtist(a) }, modifier = m) { Text(label) }
}

/** Who sings: photo, age and "Follow artist", also for those without a photo. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtistsSheet(vm: PlayerViewModel, song: SongInfo, people: List<SongPerson>, he: Boolean, onOpen: (String) -> Unit, onClose: () -> Unit) {
    val photos by vm.peoplePhotos.collectAsStateWithLifecycle(); val years by vm.peopleYears.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onClose, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val all = remember(song) { artistsOf(song) }
            Text(stringResource(if (all.size == 1) R.string.the_artist else R.string.the_artists), style = MaterialTheme.typography.titleLarge)
            for (a in all) Row(verticalAlignment = Alignment.CenterVertically) {
                val p = people.firstOrNull { p -> p.performer && listOfNotNull(a.name, a.nameHe, a.nameEn).any { com.israeliradio.app.songinfo.normalizeName(it) == com.israeliradio.app.songinfo.normalizeName(p.name) } }
                readablePhoto(p?.info?.imageUrl)?.takeIf { photos }?.let { url ->
                    coil3.compose.AsyncImage(url, stringResource(R.string.see_photo_fmt, a.name(he)), Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer).clickable { onOpen(url) }, contentScale = androidx.compose.ui.layout.ContentScale.Crop, onError = { photoFailed(url, it.result.throwable) })
                    Spacer(Modifier.width(14.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(a.name(he), style = MaterialTheme.typography.titleMedium.byContent())
                    if (years) p?.info?.let { com.israeliradio.app.songinfo.yearsLine(it, isHebrew()) }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                Spacer(Modifier.width(10.dp)); Box(Modifier.boxFirst(a === all.first())) { FollowButton(vm, a, he) }
            }
            Text(stringResource(R.string.follow_explained), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The show and its host: photo and age when known (or the show's own picture). */
@Composable
private fun OnAirLine(vm: PlayerViewModel, np: NowPlaying?, withSong: Boolean, tick: Int, showPhotos: Boolean, showYears: Boolean, /** only these of its hosts */ only: List<SongPerson>? = null) {
    val host = only?.joinToString(", ") { it.name } ?: np?.host; val program = np?.program
    if (np == null || (host == null && program == null)) return
    val hosts by produceState(emptyList<SongPerson>(), host, tick, showPhotos, showYears) { value = if (host != null && (showPhotos || showYears)) only ?: vm.hosts(host) else emptyList() }
    val found = hosts.filter { it.info != null }
    var viewer by remember { mutableStateOf<String?>(null) }
    if (host == null && np.programImage == null) {
        if (withSong && program != null) Text(stringResource(R.string.on_air_fmt, own(program)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        return
    }
    Spacer(Modifier.height(6.dp))
    val named = host != null && program != null && com.israeliradio.app.songinfo.sameShowAndHost(program, host)
    if (withSong) ArtistLine(
        host ?: program ?: "", found, showPhotos, showYears && hosts.size == 1, fallbackImage = np.programImage, onOpen = { viewer = it },
        compactLabel = if (host != null && program != null && !named) stringResource(R.string.on_air_fmt, own(program)) else stringResource(R.string.on_air_label),
    ) else ArtistLine(if (named) "" else host ?: "", found, showPhotos, showYears && hosts.size == 1, fallbackImage = np.programImage, onOpen = { viewer = it })
    viewer?.let { at ->
        val imgs = found.mapNotNull { p -> p.info?.imageUrl?.let { ViewerImage(it, p.name) } }.ifEmpty { listOfNotNull(np.programImage?.let { ViewerImage(it, program ?: host ?: "") }) }
        ImageViewer(imgs, imgs.indexOfFirst { it.url == at }.coerceAtLeast(0)) { viewer = null }
    }
}

// ---------------------------------------------------------------- bottom row and "More"

@Composable
private fun PlayerActions(vm: PlayerViewModel, player: PlayerUi, station: Station, song: SongInfo?, he: Boolean, savedKeys: Set<String>, isFavorite: Boolean, onFavorite: () -> Unit) {
    val ctx = LocalContext.current
    val isFile = station.kind == LocalFiles.KIND
    val name = station.displayName(isHebrew())
    val rec by vm.recordingState.collectAsStateWithLifecycle()
    val recording = rec?.stationId == station.id
    var clock by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(recording) { while (recording) { clock = System.currentTimeMillis(); delay(1000) } }
    // The "Recording…" notification (with its Stop button) needs permission on Android 13+.
    val askNotify = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { vm.toggleRecording(station) }
    CappedText(1.3f) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .92f)) {
            Row(Modifier.fillMaxWidth().widthIn(max = 640.dp).padding(horizontal = 6.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                val saved = song != null && song.key in savedKeys
                Action(if (saved) R.drawable.ic_heart else R.drawable.ic_heart_border, stringResource(if (saved) R.string.song_saved else R.string.save_song_short), saved, song != null) { song?.let { vm.toggleSavedSong(it, name) } }
                if (!isFile) {
                    Action(if (isFavorite) R.drawable.ic_star else R.drawable.ic_star_border, stringResource(if (isFavorite) R.string.in_favorites_station else R.string.favorite_station), isFavorite, onClick = onFavorite)
                    Action(
                        if (recording) R.drawable.ic_stop else R.drawable.ic_record,
                        if (recording) stringResource(R.string.stop_recording_fmt, formatClock(clock - (rec?.startedAt ?: clock))) else stringResource(R.string.record), recording,
                    ) {
                        val ask = android.os.Build.VERSION.SDK_INT >= 33 && !recording &&
                            androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                        if (ask) askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS) else vm.toggleRecording(station)
                    }
                }
                val onStation = stringResource(R.string.share_on_fmt, name)
                if (!LocalBox.current) Action(R.drawable.ic_share, stringResource(if (song != null) R.string.share_song else R.string.share_station), false, song != null || !isFile) {
                    val text = if (song != null) "${song.displayTitle(he)} – ${song.displayArtist(he)}" + (if (isFile) "" else "\n$onStation") else listOfNotNull(name, station.homepage?.takeIf { it.startsWith("http") }).joinToString("\n")
                    runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Action(icon: Int, label: String, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = color.copy(alpha = if (enabled) 1f else .38f))
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = color.copy(alpha = if (enabled) 1f else .38f), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreSheet(vm: PlayerViewModel, player: PlayerUi, station: Station, song: SongInfo?, now: NowPlaying?, onClose: () -> Unit, onArtist: () -> Unit, onPicture: () -> Unit) {
    var page by remember { mutableStateOf("") }
    val quality by vm.quality.collectAsStateWithLifecycle()
    val streamInfo by vm.streamInfo.collectAsStateWithLifecycle()
    val viz by vm.visualizer.collectAsStateWithLifecycle()
    val isFile = station.kind == LocalFiles.KIND
    when (page) {
        "eq" -> { ModalBottomSheet(onDismissRequest = onClose, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) { EqualizerPanel(vm) }; return }
        "pictures" -> { ModalBottomSheet(onDismissRequest = onClose, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) { Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) { PicturesInPlayer(vm) } }; return }
        "queue" -> { QueueSheet(vm, player, onClose); return }
        "info" -> { StationInfoSheet(station, streamInfo, now, player.playing, onClose); return }
        "quality" -> { ChoiceDialog(stringResource(R.string.quality_title), qualityOptions(), quality, onClose, stringResource(R.string.quality_note)) { vm.setQuality(it) }; return }
        "viz" -> { ModalBottomSheet(onDismissRequest = onClose, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) { VizChooser(vm) }; return }
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SettingsRow(stringResource(R.string.pictures_title), stringResource(R.string.pictures_desc), R.drawable.sym_photo_library) { page = "pictures" }
            if (!isFile && !LocalBox.current) SettingsRow(stringResource(R.string.queue_title), stringResource(R.string.queue_desc), R.drawable.ic_skip_next) { page = "queue" }
            if (song != null) SettingsRow(stringResource(R.string.follow_artist), song.displayArtist(vm.songHebrew(song)), R.drawable.sym_person) { onClose(); onArtist() }
            SettingsRow(stringResource(R.string.eq_title), stringResource(R.string.eq_more_desc), R.drawable.ic_tune) { page = "eq" }
            if (!isFile) {
                SettingsRow(stringResource(R.string.quality_title), qualityOptions().first { it.value == quality }.label, R.drawable.ic_wifi) { page = "quality" }
                SettingsRow(stringResource(R.string.info_title), stringResource(R.string.info_more_desc), R.drawable.ic_info) { page = "info" }
            }
            SettingsRow(stringResource(R.string.viz_title), stringResource(viz.label), R.drawable.ic_graphic_eq) { page = "viz" }
            if (song?.artworkUrl != null) SettingsRow(stringResource(R.string.see_cover), null, R.drawable.sym_photo_library) { onClose(); onPicture() }
        }
    }
}

@Composable
fun qualityOptions(): List<ChoiceOption<Quality>> = listOf(
    ChoiceOption(Quality.AUTO, stringResource(R.string.quality_auto), stringResource(R.string.quality_auto_desc), stringResource(R.string.quality_auto_best)),
    ChoiceOption(Quality.HIGH, stringResource(R.string.quality_high), stringResource(R.string.quality_high_desc)),
    ChoiceOption(Quality.DATA_SAVER, stringResource(R.string.quality_saver), stringResource(R.string.quality_saver_desc)),
)
