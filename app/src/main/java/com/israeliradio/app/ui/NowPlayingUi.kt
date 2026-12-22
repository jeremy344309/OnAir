package com.israeliradio.app.ui

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.Crossfade
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImagePainter
import com.israeliradio.app.R
import com.israeliradio.app.data.SavedSong
import com.israeliradio.app.data.Station
import com.israeliradio.app.playback.NowPlaying
import com.israeliradio.app.songinfo.HistoryEntry
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.albumLine
import com.israeliradio.app.songinfo.creditsLine
import com.israeliradio.app.songinfo.lyricsUrl
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
private val dateFmt = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")

/** Album art if available, otherwise the station logo. */
@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
fun SongArt(song: SongInfo?, station: Station?, size: Dp, corner: Dp = size * 0.12f, onClick: (() -> Unit)? = null) {
    var failed by remember(song?.artworkUrl) { mutableStateOf(false) }
    val art = ArtKey(song?.artworkUrl?.takeIf { !failed }, station)
    // From one cover to the next without a jump.
    androidx.compose.animation.core.updateTransition(art, label = "cover").Crossfade(
        animationSpec = androidx.compose.animation.core.tween(450), contentKey = { (it.url ?: "") + "|" + it.station?.id },
        modifier = Modifier.size(size).clip(RoundedCornerShape(corner)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) { k ->
        Box(Modifier.size(size)) {
            StationLogo(k.station, size, corner = 0.dp)
            if (k.url != null) AsyncImage(
                model = k.url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onState = { if (it is AsyncImagePainter.State.Error && k.url == song?.artworkUrl) failed = true },
            )
        }
    }
}

private data class ArtKey(val url: String?, val station: Station?)

internal fun openUrl(ctx: android.content.Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
fun FullPlayer(
    vm: PlayerViewModel,
    player: PlayerUi,
    now: NowPlaying?,
    savedKeys: Set<String>,
    isFavorite: Boolean,
    onFavorite: () -> Unit,
    onSchedule: (() -> Unit)?,
) {
    val ctx = LocalContext.current
    val hebrew = isHebrew()
    val station = player.station
    val isFile = station?.kind == com.israeliradio.app.data.LocalFiles.KIND
    if (station?.isOnDemand == true && !isFile) {
        // Podcast episode or recording: its own player (seek bar, skip, speed).
        androidx.compose.foundation.layout.Box(Modifier.verticalScroll(rememberScrollState())) { EpisodePlayer(vm, player, station) }
        return
    }
    val np = now?.takeIf { it.stationId == station?.id }
    val song = np?.song
    val he = vm.songHebrew(song)
    val rec by vm.recordingState.collectAsStateWithLifecycle()
    val recordingThis = station != null && rec?.stationId == station.id && rec?.error == null
    var clock by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(recordingThis) { while (recordingThis) { clock = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
    // The "Recording…" notification (with its Stop button) needs permission on Android 13+.
    val askNotify = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { station?.let { vm.toggleRecording(it) } }
    // Re-read history whenever it changes.
    val version by vm.historyVersion.collectAsStateWithLifecycle()
    val history = remember(version, station?.id) { station?.let { vm.history(it.id) } ?: emptyList() }
    val streamInfo by vm.streamInfo.collectAsStateWithLifecycle()
    val vizStyle by vm.visualizer.collectAsStateWithLifecycle()
    val showPhotos by vm.peoplePhotos.collectAsStateWithLifecycle()
    val showYears by vm.peopleYears.collectAsStateWithLifecycle()
    val vizPrimary = MaterialTheme.colorScheme.primary
    val vizSecondary = MaterialTheme.colorScheme.tertiary
    var showInfo by remember { mutableStateOf(false) }
    // The live instrument view runs only while this screen is open.
    // "Visible" only while the screen is really on (locking the phone with the player open lets the analysis rest).
    androidx.lifecycle.compose.LifecycleStartEffect(Unit) { vm.setPlayerVisible(true); onStopOrDispose { vm.setPlayerVisible(false) } }
    val music by vm.music.collectAsStateWithLifecycle()
    val insightsOn by vm.musicInsights.collectAsStateWithLifecycle()
    var showAlbum by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var showAlike by remember { mutableStateOf(false) }
    if (showLyrics && station != null) LyricsSheet(vm, song, station, player.playing, he) { showLyrics = false }
    if (showAlike && station != null) SoundsLikeSheet(vm, station) { showAlike = false }
    if (showAlbum && song != null) AlbumSheet(vm, song, he, station) { showAlbum = false }
    if (showInfo && station != null) {
        StationInfoSheet(station, streamInfo, now, player.playing) { showInfo = false }
    }

    // The living background: colours from the cover (or the station's logo), moving with the music.
    val livingOn by vm.livingBackground.collectAsStateWithLifecycle()
    val moodOn by vm.moodBackground.collectAsStateWithLifecycle()
    val themeStyle = com.israeliradio.app.ui.theme.LocalOnAirStyle.current
    val coverColors = rememberArtColors(song?.artworkUrl, livingOn) { song?.artworkUrl }
    val stationColors = rememberStationColors(station, livingOn)
    val songKeyNow = song?.key ?: "@${station?.id}"
    val ambience = remember(coverColors, stationColors, music.summary, music.kind, moodOn, insightsOn, songKeyNow) {
        ambienceFor(
            coverColors, stationColors,
            music.summary?.takeIf { insightsOn && music.songKey == songKeyNow },
            talk = insightsOn && music.kind == com.israeliradio.app.analysis.SoundKind.TALK,
            followMood = moodOn && insightsOn,
        )
    }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    if (livingOn && ambience != null) {
        LivingBackground(
            ambience, player.playing, strength = if (themeStyle.dark) 0.6f else 0.38f,
            beat = { vm.visualizerEngine.beat },
            modifier = Modifier.matchParentSize(),
        )
    }
    LazyColumn(
        // On tablets and sideways the player keeps a phone's width in the middle.
        Modifier.fillMaxHeight().widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 32.dp),
    ) {
        item {
            // Full-screen pictures (cover, singers, writers): opened by tapping one.
            var viewerAt by remember { mutableStateOf<String?>(null) }
            val openArt: (() -> Unit)? = song?.artworkUrl?.let { u -> { viewerAt = u } }
            val art: @Composable () -> Unit = { when (vizStyle) {
                VisualizerStyle.MUSIC_WHEEL -> MusicWheel(
                    vm.visualizerEngine, player.playing, vizPrimary, vizSecondary, 300.dp,
                    keyTonic = music.summary?.takeIf { insightsOn && music.songKey == (song?.key ?: "@${station?.id}") }?.key?.takeIf { it.confidence >= 0.35f }?.tonic,
                    modifier = Modifier.clip(androidx.compose.foundation.shape.CircleShape).clickable { vm.nextVisualizer() },
                ) { SongArt(song, station, 196.dp, corner = 98.dp, onClick = openArt) }
                VisualizerStyle.RING -> VisualizerRing(
                    vm.visualizerEngine, player.playing, vizPrimary, vizSecondary, 300.dp,
                    Modifier.clip(androidx.compose.foundation.shape.CircleShape).clickable { vm.nextVisualizer() },
                ) { SongArt(song, station, 200.dp, corner = 100.dp, onClick = openArt) }
                VisualizerStyle.OFF -> SongArt(song, station, 240.dp, corner = 28.dp, onClick = openArt)
                else -> {
                    SongArt(song, station, 240.dp, corner = 28.dp, onClick = openArt)
                    Spacer(Modifier.height(10.dp))
                    VisualizerStrip(
                        vizStyle, vm.visualizerEngine, player.playing, vizPrimary, vizSecondary,
                        Modifier.width(280.dp).height(52.dp).clip(RoundedCornerShape(8.dp)).clickable { vm.nextVisualizer() },
                    )
                }
            } }
            // Your files: swipe the cover for the next or the previous song.
            if (isFile && station != null && (player.nextStation != null || player.previousStation != null)) CoverPages(vm, player, station) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) { art() }
            } else art()
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StationLogo(station, 22.dp, corner = 6.dp)
                Spacer(Modifier.width(8.dp))
                Text(station?.displayName(hebrew) ?: "", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                if (player.playing) { Spacer(Modifier.width(8.dp)); Equalizer(MaterialTheme.colorScheme.primary) }
            }
            // Stream quality; tap for the station info sheet. (A file of yours: its folder.)
            if (isFile) {
                Text(
                    station?.show ?: stringResource(R.string.my_files),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                // The file's sound quality (format, sample rate, bit depth, kbps), like a station's stream quality.
                val fileUri = station?.streams?.firstOrNull()
                val quality by androidx.compose.runtime.produceState<String?>(null, fileUri) {
                    value = fileUri?.let { u -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.israeliradio.app.data.FileTags.quality(ctx, u) } }
                }
                quality?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            } else Row(
                Modifier.padding(top = 4.dp).clip(RoundedCornerShape(50)).clickable { showInfo = true }.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    qualityLabel(station, streamInfo) ?: stringResource(R.string.info_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    painterResource(R.drawable.ic_info),
                    contentDescription = stringResource(R.string.info_title),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            // Tap the song (or show) to re-check it: the station's feed, the details, and Shazam.
            var refreshTick by remember { mutableStateOf(0) }
            var refreshMsg by remember { mutableStateOf<Int?>(null) }
            // The small refresh button next to the title re-checks the song: the station's feed, the details, and Shazam.
            val refresh: () -> Unit = {
                when (vm.refreshSong()) {
                    com.israeliradio.app.playback.RefreshStart.STARTED -> { refreshMsg = R.string.refresh_checking; refreshTick++ }
                    // Still checking: keep showing that.
                    com.israeliradio.app.playback.RefreshStart.TOO_SOON -> if (refreshMsg != R.string.refresh_checking) refreshMsg = R.string.refresh_too_soon
                    com.israeliradio.app.playback.RefreshStart.NOTHING_PLAYING -> refreshMsg = R.string.refresh_not_playing
                }
            }
            val nowSong by rememberUpdatedState(song)
            LaunchedEffect(refreshTick) {
                if (refreshTick == 0) return@LaunchedEffect
                val before = nowSong
                // Shazam needs about 12 s of audio; give it up to 25 s, finishing early if the song changes.
                var waited = 0
                // Done as soon as anything changed: a new song, or new details for the same one.
                while (waited < 25 && nowSong == before) { kotlinx.coroutines.delay(1_000); waited++ }
                refreshMsg = if (nowSong != before) R.string.refresh_updated else R.string.refresh_same
                kotlinx.coroutines.delay(4_000)
                refreshMsg = null
            }
            LaunchedEffect(refreshMsg) {
                if (refreshMsg == R.string.refresh_too_soon || refreshMsg == R.string.refresh_not_playing) {
                    kotlinx.coroutines.delay(3_000); refreshMsg = null
                }
            }
            if (song != null) {
                // People (singer and writers) are looked up once and shown without repeating anyone.
                val people by androidx.compose.runtime.produceState(emptyList<com.israeliradio.app.songinfo.SongPerson>(), song.key, song.complete, he, song.artistHe) {
                    value = vm.people(song, he, lookUp = false)
                    value = vm.people(song, he)
                }
                TitleWithRefresh(refreshMsg == R.string.refresh_checking, refresh) { SongTitle(song, he) }
                RefreshNote(refreshMsg)
                // One labelled row each: Artist, Lyrics & music / Lyrics / Music / Written by, Album.
                val rows = remember(song, people, he) { creditRows(song, people, he) }
                val userState by vm.user.collectAsStateWithLifecycle()
                SongCredits(rows, he, showPhotos, showYears, onOpen = { viewerAt = it }, onAlbum = { showAlbum = true },
                    follow = { FollowButtons(vm, song, userState.artists, he) })
                val images = remember(song, rows, he) { songImages(song, rows, he) }
                viewerAt?.let { at ->
                    ImageViewer(images, images.indexOfFirst { it.url == at }.coerceAtLeast(0), onClose = { viewerAt = null })
                }
                if (song.identifiedBy == "shazam") {
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.identified_by_shazam), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val onAir = np
                onAir?.program?.let { program ->
                    Spacer(Modifier.height(8.dp))
                    // The show and its host under the song: photo and age when known (or the show's picture).
                    val hostText = onAir.host
                    val hosts by androidx.compose.runtime.produceState(emptyList<com.israeliradio.app.songinfo.SongPerson>(), hostText, refreshTick, showPhotos, showYears) {
                        value = if (hostText != null && (showPhotos || showYears)) vm.hosts(hostText) else emptyList()
                    }
                    val found = hosts.filter { it.info != null }
                    if (hostText != null || (showPhotos && onAir.programImage != null)) {
                        var hostViewer by remember { mutableStateOf<String?>(null) }
                        val label = if (hostText != null && !com.israeliradio.app.songinfo.sameShowAndHost(program, hostText))
                            stringResource(R.string.on_air_fmt, own(program)) else stringResource(R.string.on_air_label)
                        ArtistLine(
                            hostText ?: program, found, showPhotos, showYears && hosts.size == 1,
                            fallbackImage = onAir.programImage, onOpen = { hostViewer = it }, compactLabel = label,
                        )
                        hostViewer?.let { at ->
                            val imgs = found.mapNotNull { p -> p.info?.imageUrl?.let { ViewerImage(it, p.name) } }
                                .ifEmpty { listOfNotNull(onAir.programImage?.let { ViewerImage(it, program) }) }
                            ImageViewer(imgs, imgs.indexOfFirst { it.url == at }.coerceAtLeast(0)) { hostViewer = null }
                        }
                    } else {
                        Text(stringResource(R.string.on_air_fmt, own(program)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                // A show named after its host ("Didi Harari"): the name once, with the host's photo next to it.
                val named = np?.host != null && np.program != null && com.israeliradio.app.songinfo.sameShowAndHost(np.program, np.host)
                TitleWithRefresh(refreshMsg == R.string.refresh_checking, refresh) {
                    Text(
                        np?.program ?: player.title ?: "",
                        style = MaterialTheme.typography.headlineSmall.byContent(), fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                }
                // The show's host(s), with photo and age when Wikipedia knows them (or the show's own
                // picture from the station). Outside the tap-to-refresh area, so the photos open full screen.
                val hostText = np?.host
                if (hostText != null || np?.programImage != null) {
                    val hosts by androidx.compose.runtime.produceState(emptyList<com.israeliradio.app.songinfo.SongPerson>(), hostText, refreshTick, showPhotos, showYears) {
                        value = if (hostText != null && (showPhotos || showYears)) vm.hosts(hostText) else emptyList()
                    }
                    var hostViewer by remember { mutableStateOf<String?>(null) }
                    val found = hosts.filter { it.info != null }
                    ArtistLine(
                        if (named) "" else hostText ?: "", found, showPhotos, showYears && hosts.size == 1,
                        fallbackImage = np?.programImage, onOpen = { hostViewer = it },
                    )
                    hostViewer?.let { at ->
                        val imgs = found.mapNotNull { p -> p.info?.imageUrl?.let { ViewerImage(it, p.name) } }
                            .ifEmpty { listOfNotNull(np?.programImage?.let { ViewerImage(it, np.program ?: hostText ?: "") }) }
                        ImageViewer(imgs, imgs.indexOfFirst { it.url == at }.coerceAtLeast(0)) { hostViewer = null }
                    }
                }
                if (np?.songSource == "unrecognized") {
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.song_unrecognized), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RefreshNote(refreshMsg)
                np?.nextProgram?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.next_fmt, own(it)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val status = player.error ?: if (player.buffering) stringResource(R.string.buffering) else null
            if (status != null) {
                Spacer(Modifier.height(4.dp))
                Text(status, style = MaterialTheme.typography.bodySmall, color = if (player.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Without notifications Android can't show the player on the lock screen: offer to turn them on.
            val notifCtx = androidx.compose.ui.platform.LocalContext.current
            val notifOn = remember(player.playing) { androidx.core.app.NotificationManagerCompat.from(notifCtx).areNotificationsEnabled() }
            if (!notifOn && player.station != null) {
                Spacer(Modifier.height(6.dp))
                androidx.compose.material3.AssistChip(
                    onClick = {
                        runCatching {
                            notifCtx.startActivity(
                                Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, notifCtx.packageName)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    label = { Text(stringResource(R.string.notifications_off_hint)) },
                )
            }
            Spacer(Modifier.height(20.dp))
            // Media controls keep their direction in Hebrew too (previous on the left, next on the right).
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (isFile && station != null) FileSeekBar(vm, station)
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(if (isFile) 8.dp else 20.dp)) {
                    if (isFile) ModeButton(R.drawable.sym_shuffle, stringResource(R.string.shuffle), player.shuffle, vm::toggleShuffle)
                    // Previous/next: the station each button would switch to, under the button.
                    SkipButton(R.drawable.ic_skip_previous, stringResource(R.string.previous), player.hasPrevious, player.previousStation, vm::previous)
                    PlayButton(player, size = 76, onToggle = vm::togglePlay)
                    SkipButton(R.drawable.ic_skip_next, stringResource(R.string.next), player.hasNext, player.nextStation, vm::next)
                    if (isFile) ModeButton(
                        if (player.repeat == androidx.media3.common.Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
                        stringResource(when (player.repeat) {
                            androidx.media3.common.Player.REPEAT_MODE_ALL -> R.string.repeat_all
                            androidx.media3.common.Player.REPEAT_MODE_ONE -> R.string.repeat_one
                            else -> R.string.repeat_off
                        }),
                        player.repeat != androidx.media3.common.Player.REPEAT_MODE_OFF, vm::cycleRepeat,
                    )
                }
                }
            }
            // Music insights: right under the play controls, above the actions (radio and your own files only;
            // podcasts and recordings aren't analysed).
            if (insightsOn && music.available != false && station != null && (!station.isOnDemand || station.kind == com.israeliradio.app.data.LocalFiles.KIND)) {
                Spacer(Modifier.height(16.dp))
                MusicInsightsCard(vm, music, song, station, he)
            }
            Spacer(Modifier.height(16.dp))
            // Actions: one row of equal tiles (icon + label) so nothing gets cut off.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                if (song != null) {
                    val saved = song.key in savedKeys
                    ActionTile(
                        if (saved) R.drawable.ic_heart else R.drawable.ic_heart_border,
                        stringResource(if (saved) R.string.act_saved else R.string.act_save), saved,
                    ) { vm.toggleSavedSong(song, station?.displayName(hebrew)) }
                    }
                if (station != null && (song != null || isFile)) ActionTile(R.drawable.ic_lyrics, stringResource(R.string.lyrics), false) { showLyrics = true }
                if (isFile && station != null) ActionTile(R.drawable.sym_library_music, stringResource(R.string.sounds_like_short), false) { showAlike = true }
                if (!isFile) ActionTile(
                    if (isFavorite) R.drawable.ic_star else R.drawable.ic_star_border,
                    stringResource(if (isFavorite) R.string.act_in_favorites else R.string.act_add_favorite), isFavorite,
                    onFavorite,
                )
                if (onSchedule != null) ActionTile(R.drawable.ic_schedule, stringResource(R.string.schedule_button), false, onSchedule)
                if (station != null && !isFile) ActionTile(
                    if (recordingThis) R.drawable.ic_stop else R.drawable.ic_record,
                    if (recordingThis) formatClock(clock - (rec?.startedAt ?: clock)) else stringResource(R.string.record),
                    recordingThis,
                ) {
                    val needAsk = android.os.Build.VERSION.SDK_INT >= 33 && !recordingThis &&
                        androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) !=
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (needAsk) askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS) else vm.toggleRecording(station)
                }
            }
            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            if (isFile) {
                Text(
                    stringResource(R.string.up_next_folder),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                )
                if (player.upNext.isEmpty()) Text(stringResource(R.string.no_up_next), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
            } else Text(
                stringResource(R.string.recently_played),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
            )
            if (!isFile && history.isEmpty()) {
                Text(stringResource(R.string.no_song_history), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
            }
        }
        if (isFile) items(player.upNext, key = { "q" + it.id }) { f ->
            UpNextRow(f) { vm.playQueued(f.id) }
        }
        if (!isFile) items(history, key = { it.song.key + it.at.epochSecond }) { e ->
            HistoryRow(e, station, vm.songHebrew(e.song), e.song.key in savedKeys,
                onSave = { vm.toggleSavedSong(e.song, station?.displayName(hebrew)) },
                onLyrics = { openUrl(ctx, lyricsUrl(e.song)) })
        }
    }
    }
}

@Composable
private fun HistoryRow(e: HistoryEntry, station: Station?, he: Boolean, saved: Boolean, onSave: () -> Unit, onLyrics: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        SongArt(e.song, station, 44.dp, corner = 8.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.song.displayTitle(he), style = androidx.compose.material3.LocalTextStyle.current.byContent(), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                e.song.displayArtist(he) + " · " + e.at.atZone(ZoneId.systemDefault()).format(timeFmt),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onLyrics) { Icon(painterResource(R.drawable.ic_lyrics), stringResource(R.string.lyrics)) }
        IconButton(onClick = onSave) {
            Icon(
                painterResource(if (saved) R.drawable.ic_heart else R.drawable.ic_heart_border),
                stringResource(if (saved) R.string.unsave_song else R.string.save_song),
                tint = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedSongsScreen(vm: PlayerViewModel, saved: List<SavedSong>, artists: List<com.israeliradio.app.data.FollowedArtist>, onBack: () -> Unit) {
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    val ctx = LocalContext.current
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(stringResource(if (tab == 0) R.string.saved_songs else R.string.followed_artists), onBack)
        androidx.compose.material3.PrimaryTabRow(tab, containerColor = androidx.compose.ui.graphics.Color.Transparent) {
            listOf(R.string.listening_songs, R.string.listening_artists).forEachIndexed { i, t -> androidx.compose.material3.Tab(tab == i, { tab = i }, text = { Text(stringResource(t)) }) }
        }
        if (tab == 1) { FollowedArtistsList(vm, artists, saved); return@Column }
        if (saved.isEmpty()) {
            MessageBox(stringResource(R.string.saved_empty)); return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
            items(saved, key = { it.song.key }) { s ->
                val he = vm.songHebrew(s.song)
                Row(
                    Modifier.fillMaxWidth().clickable { openUrl(ctx, lyricsUrl(s.song)) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SongArt(s.song, null, 64.dp, corner = 10.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.song.displayTitle(he), style = androidx.compose.material3.LocalTextStyle.current.byContent(), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(s.song.displayArtist(he), style = MaterialTheme.typography.bodyMedium)
                        albumLine(s.song, he)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        creditsLine(s.song, he)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text(
                            listOfNotNull(s.stationName, Instant.ofEpochMilli(s.savedAt).atZone(ZoneId.systemDefault()).format(dateFmt)).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { vm.removeSavedSong(s.song.key) }) {
                        Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.remove))
                    }
                }
                HorizontalDivider(Modifier.padding(start = 94.dp), thickness = 0.5.dp)
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.ActionTile(icon: Int, label: String, on: Boolean, onClick: () -> Unit) {
    // Equal shares of the row: five tiles fit a narrow phone without the last one being squeezed out.
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(48.dp).clip(androidx.compose.foundation.shape.CircleShape)
                .background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp),
                tint = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** A short line under the song after tapping it: "Checking…", "Updated", … */
@Composable
private fun RefreshNote(msg: Int?) {
    androidx.compose.animation.AnimatedVisibility(msg != null) {
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (msg == R.string.refresh_checking) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(msg?.let { stringResource(it) } ?: "", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** A previous/next button with the small logo and name of the station it switches to. */
@Composable
private fun SkipButton(icon: Int, label: String, enabled: Boolean, target: Station?, onClick: () -> Unit) {
    // Top padding lines the 56 dp button up with the middle of the 76 dp play button.
    Column(Modifier.width(84.dp).padding(top = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(56.dp)) {
            Icon(painterResource(icon), if (enabled && target != null) label + ": " + target.displayName(isHebrew()) else label, Modifier.size(36.dp))
        }
        if (enabled && target != null) {
            Row(
                // The button above already says this name to screen readers.
                Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).clearAndSetSemantics {}.padding(horizontal = 2.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StationLogo(target, 16.dp, corner = 4.dp)
                Spacer(Modifier.width(4.dp))
                Text(
                    target.displayName(isHebrew()), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}


/** Seek bar for a file of yours, with the time played and left. */
@Composable
private fun FileSeekBar(vm: PlayerViewModel, station: com.israeliradio.app.data.Station) {
    var pos by remember(station.id) { androidx.compose.runtime.mutableLongStateOf(0L) }
    var dur by remember(station.id) { androidx.compose.runtime.mutableLongStateOf((station.durationSec ?: 0) * 1000L) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(station.id) {
        // Only while the screen is in front.
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                val (p, d) = vm.position()
                if (!dragging) pos = p
                if (d > 0) dur = d
                kotlinx.coroutines.delay(500)
            }
        }
    }
    androidx.compose.foundation.layout.Column(Modifier.width(320.dp).padding(bottom = 8.dp)) {
        androidx.compose.material3.Slider(
            value = if (dragging) dragValue else if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
            onValueChange = { dragging = true; dragValue = it },
            onValueChangeFinished = { vm.seekTo((dragValue * dur).toLong()); pos = (dragValue * dur).toLong(); dragging = false },
            enabled = dur > 0,
        )
        Row(Modifier.fillMaxWidth()) {
            Text(formatClock(if (dragging) (dragValue * dur).toLong() else pos), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(if (dur > 0) "-" + formatClock((dur - pos).coerceAtLeast(0)) else "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Shuffle / repeat: lit when on. */
@Composable
private fun ModeButton(icon: Int, label: String, on: Boolean, onClick: () -> Unit) {
    val state = stringResource(if (on) R.string.state_on else R.string.state_off)
    androidx.compose.material3.IconButton(
        onClick = onClick,
        modifier = Modifier.padding(top = 14.dp).size(48.dp).semantics { stateDescription = state },
    ) {
        Icon(
            painterResource(icon), contentDescription = label,
            tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(24.dp),
        )
    }
}

/** The file's cover between the previous and next files' covers: swiping it changes the song. Media order runs left to right in Hebrew too. */
@Composable
private fun CoverPages(vm: PlayerViewModel, player: PlayerUi, station: Station, current: @Composable () -> Unit) {
    val pages = listOfNotNull(player.previousStation, station, player.nextStation).distinctBy { it.id }
    val here = pages.indexOfFirst { it.id == station.id }.coerceAtLeast(0)
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        androidx.compose.runtime.key(station.id, pages.map { it.id }) {
            val state = androidx.compose.foundation.pager.rememberPagerState(here) { pages.size }
            LaunchedEffect(state.settledPage) { if (state.settledPage > here) vm.next() else if (state.settledPage < here) vm.previous() }
            androidx.compose.foundation.pager.HorizontalPager(state, Modifier.fillMaxWidth(), beyondViewportPageCount = 1, verticalAlignment = Alignment.Top) { i ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    if (i == here) current() else FileCover(rememberFileFacts(pages[i].streams.firstOrNull()), 240.dp, 28.dp)
                }
            }
        }
    }
}

/** A file in "Up next": tap to play it. */
@Composable
private fun UpNextRow(f: com.israeliradio.app.data.Station, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val facts = rememberFileFacts(f.streams.firstOrNull())
        FileCover(facts, 44.dp, 8.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(facts?.title ?: f.name, style = MaterialTheme.typography.bodyMedium.byContent(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            facts?.artist?.let { Text(it, style = MaterialTheme.typography.bodySmall.byContent(), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}


/** "Follow" next to the artist: Home then says when a favorite station plays them. */
@Composable
private fun FollowButtons(vm: PlayerViewModel, song: SongInfo, followed: List<com.israeliradio.app.data.FollowedArtist>, he: Boolean) {
    // The main artist only: a list of buttons for every guest would crowd the player.
    val a = remember(song) { artistsOf(song).firstOrNull() } ?: return
    val on = followed.any { f -> listOfNotNull(a.name, a.nameHe, a.nameEn).any(f::isSame) }
    val word = if (on) (if (he) "במעקב" else "Following") else (if (he) "מעקב" else "Follow")
    // (The usual 48 dp around a button would push the artist's row apart.)
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalMinimumInteractiveComponentSize provides 32.dp) { androidx.compose.material3.Surface(
        onClick = { vm.toggleArtist(a) }, shape = RoundedCornerShape(50), color = androidx.compose.ui.graphics.Color.Transparent,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.padding(start = 8.dp).clearAndSetSemantics {
            contentDescription = word + ": " + a.name(he); role = androidx.compose.ui.semantics.Role.Button
            this.onClick { vm.toggleArtist(a); true }
        },
    ) {
        Text(word, style = MaterialTheme.typography.labelMedium, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    } }
}

/** The song's (or show's) title with a small refresh button after it; the button spins while checking. */
@Composable
private fun TitleWithRefresh(checking: Boolean, onRefresh: () -> Unit, title: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        // Balances the button so the title stays centred.
        Spacer(Modifier.width(36.dp))
        androidx.compose.foundation.layout.Box(Modifier.weight(1f, fill = false), contentAlignment = Alignment.Center) { title() }
        androidx.compose.material3.IconButton(onClick = onRefresh, modifier = Modifier.size(36.dp)) {
            // Spins only while checking (no animation running otherwise).
            val rotate = if (checking) {
                val spin = androidx.compose.animation.core.rememberInfiniteTransition(label = "spin")
                val angle by spin.animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)), label = "angle")
                Modifier.graphicsLayer { rotationZ = angle }
            } else Modifier
            Icon(
                painterResource(R.drawable.sym_refresh), contentDescription = stringResource(R.string.refresh_song),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp).then(rotate),
            )
        }
    }
}
