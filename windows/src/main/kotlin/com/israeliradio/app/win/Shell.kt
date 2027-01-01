package com.israeliradio.app.win

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import kotlinx.coroutines.launch
import com.israeliradio.app.container
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.ui.BrowseScreen
import com.israeliradio.app.ui.FullPlayer
import com.israeliradio.app.ui.HomeScreen
import com.israeliradio.app.ui.LibraryPage
import com.israeliradio.app.ui.LibraryScreen
import com.israeliradio.app.ui.MediaMapScreen
import com.israeliradio.app.ui.PlayerHeader
import com.israeliradio.app.ui.PlayerViewModel
import com.israeliradio.app.ui.RecordingEnds
import com.israeliradio.app.ui.SearchEverywhere
import com.israeliradio.app.ui.SettingsScreen
import com.israeliradio.app.ui.TvPicture
import com.israeliradio.app.ui.TvSettingsScreen
import com.israeliradio.app.ui.TvTab
import com.israeliradio.app.ui.UndoBar
import com.israeliradio.app.ui.overPicture
import com.israeliradio.app.ui.rememberTvNav

/** The places in the bar at the side. */
enum class Place(val label: Int, val icon: Int) { HOME(R.string.tab_home, R.drawable.ic_home), RADIO(R.string.tab_radio, R.drawable.ic_radio), TV(R.string.tab_tv, R.drawable.ic_tv), GUIDE(R.string.tab_guide, R.drawable.ic_guide), MEDIA(R.string.tab_media, R.drawable.ic_media), SEARCH(R.string.search_word, R.drawable.ic_search), SETTINGS(R.string.tab_settings, R.drawable.ic_settings) }

/** What the window itself is asked for from inside. */
class WindowActs(val full: Boolean, val setFull: (Boolean) -> Unit, val mini: () -> Unit, /** the place shown, so that keys and tests can change it */ val place: androidx.compose.runtime.MutableState<Place>, /** goes somewhere, as a click in the bar at the side would */ val go: (Place) -> Unit, internal val asked: kotlinx.coroutines.flow.SharedFlow<Place>)

/** Tells the pages inside how much room they have, as a phone would. */
@Composable
fun InPane(width: Dp, height: Dp? = null, content: @Composable () -> Unit) {
    val c = LocalConfiguration.current; val w = width.value.toInt(); val h = height?.value?.toInt() ?: c.screenHeightDp
    val own = remember(c, w, h) { Configuration(c).apply { screenWidthDp = w; screenHeightDp = h; smallestScreenWidthDp = maxOf(600, minOf(w, h)); orientation = if (w > h) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT } }
    CompositionLocalProvider(LocalConfiguration provides own, content = content)
}

@Composable
fun Shell(vm: PlayerViewModel, acts: WindowActs) {
    val ctx = LocalContext.current; val c = ctx.container; val tv = c.tv; var place by acts.place
    val player by vm.ui.collectAsStateWithLifecycle(); val user by vm.user.collectAsStateWithLifecycle(); val now by vm.nowPlaying.collectAsStateWithLifecycle(); val tvOn by vm.tvTab.collectAsStateWithLifecycle(); val tvState by tv.state.collectAsStateWithLifecycle()
    val nav = rememberTvNav(); var tvSettings by rememberSaveable { mutableStateOf(false) }; var visit by rememberSaveable { mutableStateOf(0) }; val library = rememberSaveable { mutableStateOf<LibraryPage?>(null) }; val radioGuide = rememberSaveable { mutableStateOf(false) }; val onMap = remember { mutableStateOf(false) }
    var side by rememberSaveable { mutableStateOf(true) }; var more by remember { mutableStateOf(false) }; val favorites = remember(user.favorites) { user.favorites.map { it.id }.toSet() }; val saved = remember(user.savedSongs) { user.savedSongs.map { it.song.key }.toSet() }
    val holder = rememberSaveableStateHolder(); RecordingEnds(vm)
    var large by rememberSaveable { mutableStateOf(false) }; LaunchedEffect(player.station == null) { if (player.station == null) large = false }
    val playTv: (TvChannel, List<TvChannel>) -> Unit = play@{ ch, from -> if (ch.isVideo) { tv.play(ch); return@play }; tv.zapList = from.map { it.id }; if (tv.state.value.channel?.id != ch.id || tv.state.value.gaveUp) tv.play(ch) else tv.resume(); nav.from.value = if (place == Place.TV) "" else place.name; tvSettings = false; nav.guide.value = false; nav.watching.value = true; place = Place.TV }
    var tvSettingsAt by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { vm.openTvEvents.collect { if (nav.from.value != "map") nav.from.value = ""; nav.watching.value = true; place = Place.TV } }
    LaunchedEffect(tvOn) { if (!tvOn) { tv.stop(); if (place == Place.TV) place = Place.HOME } }
    // (The search leads back to where it was opened.)
    var before by rememberSaveable { mutableStateOf(Place.HOME) }; val radioCountry = rememberSaveable { mutableStateOf<String?>(null) }
    val go: (Place) -> Unit = go@{ p ->
        if (p == Place.TV && !tvOn) return@go
        if (p == Place.SEARCH && place != p) before = place
        if (p == Place.SETTINGS) visit++; if (p == Place.MEDIA && place == p) library.value = null
        if (p == Place.RADIO && place == p) { radioGuide.value = false; radioCountry.value = "" }
        if (p == Place.TV) { tvSettings = false; if (place == p) nav.home(); nav.guide.value = false } else if (p == Place.GUIDE) { nav.home(); nav.guide.value = true; nav.watching.value = false; tvSettings = false }
        nav.from.value = ""; large = false; place = p
    }
    // The way you came: Esc, Alt+Left and the mouse's side button lead back along it, as far as Home.
    var trail by rememberSaveable { mutableStateOf(Place.HOME.name) }
    LaunchedEffect(place) { val t = trail.split(','); if (t.last() != place.name) trail = (if (place == Place.HOME) listOf(place.name) else (t - place.name + place.name).takeLast(8)).joinToString(",") }
    /** Back to a page: what was opened after it is forgotten. */
    fun backTo(p: Place) { val t = trail.split(','); val i = t.indexOf(p.name); if (i >= 0) trail = t.take(i + 1).joinToString(","); place = p }
    val goBack = { nav.from.value = ""; trail.split(',').dropLast(1).lastOrNull()?.let { n -> Place.entries.firstOrNull { it.name == n } }?.takeIf { it != Place.TV || tvOn }.let { backTo(it ?: Place.HOME) } }
    androidx.activity.compose.BackHandler(place != Place.HOME) { goBack() }
    nav.leaveTo = { f -> if (f == "map") { onMap.value = true; place = Place.RADIO } else Place.entries.firstOrNull { it.name == f }?.let(::backTo) }
    val goes by androidx.compose.runtime.rememberUpdatedState(go); LaunchedEffect(Unit) { acts.asked.collect { goes(it) } }
    val looked by c.tvChannels.looked.collectAsStateWithLifecycle(); val notSaved = stringResource(R.string.list_not_saved); val added = stringResource(R.string.list_added); val updated = stringResource(R.string.list_updated)
    com.israeliradio.app.ui.PasswordDialog("drop")
    looked?.takeIf { it.first == "drop" }?.second?.let { p -> com.israeliradio.app.ui.PreviewDialog(p, onClose = { c.tvChannels.looked.value = null }) { q, update -> c.tvChannels.looked.value = null; c.appScope.launch { val r = runCatching { c.tvChannels.apply(q, update) }; android.widget.Toast.makeText(ctx, if (!r.isSuccess) notSaved else if (update) updated else added, android.widget.Toast.LENGTH_LONG).show() } } }
    // Web channels are in sight: their browser is ready before the first one is opened. It rests a minute after TV was left.
    val webs by c.tvChannels.channels.collectAsStateWithLifecycle(); val anyWeb = remember(webs) { webs.any { x -> x.sources.any { it.web != null } } }; val near = tvOn && anyWeb && (place == Place.TV || place == Place.GUIDE || tvState.web != null)
    LaunchedEffect(near) { if (near) com.israeliradio.app.web.warmBrowser(true) else { kotlinx.coroutines.delay(60_000); com.israeliradio.app.web.warmBrowser(false) } }
    val watching = tvOn && place == Place.TV && nav.watching.value && tvState.channel != null
    // The guide has a place of its own in the bar at the side.
    LaunchedEffect(place) { if (place == Place.TV) { if (!nav.watching.value) nav.guide.value = false } else if (place == Place.GUIDE) { nav.guide.value = true; nav.place.value = ""; nav.searching.value = false } }
    LaunchedEffect(nav.guide.value) { if (nav.guide.value && place == Place.TV && !nav.watching.value) place = Place.GUIDE else if (!nav.guide.value && place == Place.GUIDE) nav.guide.value = true }
    LaunchedEffect(nav.watching.value) { if (nav.watching.value && place == Place.GUIDE) { nav.from.value = Place.GUIDE.name; nav.guide.value = false; place = Place.TV } }
    val style = com.israeliradio.app.ui.theme.LocalOnAirStyle.current; val scheme = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize().background(scheme.background).then(style.backdrop?.let { Modifier.background(it) } ?: Modifier)) {
        val w = maxWidth; val h = maxHeight; val full = false; val tvPlays = tvState.channel != null && !player.wantsToPlay; val wideNav = w >= 1180.dp; val showsPlayer = player.station != null && !watching && !large && !tvPlays && side && w >= 1020.dp; val panel = if (w >= 1500.dp) 430.dp else 380.dp
        // (A narrow window has no room beside the page: there the large player opens.)
        val narrow by androidx.compose.runtime.rememberUpdatedState(w < 1020.dp); LaunchedEffect(Unit) { vm.openPlayerEvents.collect { if (narrow) large = true else side = true } }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (!full) { SideBar(place, wideNav, tvOn, go); VerticalDivider(color = scheme.outlineVariant.copy(alpha = .35f)) }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    val room = w - (if (full) 0.dp else if (wideNav) 216.dp else 76.dp) - (if (showsPlayer) panel else 0.dp)
                    if (large && player.station != null) InPane(room, h - 88.dp) { androidx.activity.compose.BackHandler { large = false }; NowPanel(vm, player, now, saved, favorites, more, { more = it }, large = true, onLarge = { large = false }) { large = false } }
                    else InPane(room, h - 88.dp) { CompositionLocalProvider(com.israeliradio.app.ui.LocalPictureElsewhere provides acts.full) { holder.SaveableStateProvider(if (place == Place.GUIDE) "guide" else place.name) { when (place) {
                        Place.HOME -> HomePage(vm, player, user, tvOn, go, playTv, onRadio = { place = Place.RADIO })
                        Place.RADIO -> BrowseScreen(vm, player, favorites, user.myStreams, onSearch = { go(Place.SEARCH) }, start = radioCountry, guide = radioGuide, onMap = onMap, onMapWatch = { nav.from.value = "map"; nav.watching.value = true; place = Place.TV })
                        Place.TV, Place.GUIDE -> if (!tvOn) com.israeliradio.app.ui.RadioGuidePage(vm) else if (tvSettings) androidx.compose.runtime.key(visit) { TvSettingsScreen(isBox = false, start = tvSettingsAt) { tvSettings = false } } else TvTab(nav, full, acts.setFull, onSettings = { visit++; tvSettingsAt = ""; tvSettings = true }, onSearch = { go(Place.SEARCH) }, onMini = acts.mini, map = { MediaMapScreen(vm, player, favorites, it) })
                        Place.MEDIA -> LibraryScreen(vm, player, library)
                        Place.SEARCH -> SearchEverywhere(
                            vm, player, favorites, tvOn, playTv, from = when (before) { Place.RADIO -> "radio"; Place.TV, Place.GUIDE -> "tv"; else -> "" },
                            onTvPlace = { go(Place.TV); nav.home(); nav.place.value = it }, onCountry = { go(Place.RADIO); radioCountry.value = it },
                        ) { goBack() }
                        Place.SETTINGS -> androidx.compose.runtime.key(visit) { SettingsPage(vm) { goBack() } }
                    } } } }
                    // A channel that plays while another page is open: its picture stays in sight.
                    if (!watching && tvState.channel != null && place != Place.TV || !watching && tvState.channel != null && !nav.watching.value) SmallPicture(Modifier.align(Alignment.BottomEnd).padding(18.dp), tvState, { nav.from.value = if (place == Place.TV) "" else place.name; tvSettings = false; large = false; nav.watching.value = true; place = Place.TV }, { tv.stop() })
                }
                AnimatedVisibility(showsPlayer, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
                    Row { VerticalDivider(color = scheme.outlineVariant.copy(alpha = .35f)); Box(Modifier.width(panel).fillMaxHeight()) { InPane(panel, h - 88.dp) { NowPanel(vm, player, now, saved, favorites, more, { more = it }, large = false, onLarge = { large = true }) { side = false } } } }
                }
            }
            if (tvOn && !(place == Place.TV && tvSettings) && place != Place.SETTINGS) com.israeliradio.app.ui.WorkLine { at -> large = false; nav.home(); nav.from.value = ""; nav.guide.value = false; visit++; tvSettingsAt = at; tvSettings = true; place = Place.TV }
            if (!full) { HorizontalDivider(color = scheme.outlineVariant.copy(alpha = .35f)); PlayerBar(vm, acts, player, now, tvState, watching, user, sideShown = showsPlayer, onSide = { if (large) large = false else if (w >= 1020.dp && !watching) side = !side else large = true }, onTv = { if (!watching) nav.from.value = if (place == Place.TV) "" else place.name; nav.watching.value = true; tvSettings = false; large = false; place = Place.TV }) }
        }
        com.israeliradio.app.ui.UpdateNotice(vm, may = !acts.full)
        UndoBar(Modifier.align(Alignment.BottomCenter).padding(bottom = if (full) 20.dp else 100.dp)); Notes(Modifier.align(Alignment.BottomCenter).padding(bottom = if (full) 20.dp else 100.dp))
    }
}

@Composable
private fun HomePage(vm: PlayerViewModel, player: com.israeliradio.app.ui.PlayerUi, user: com.israeliradio.app.data.UserState, tvOn: Boolean, go: (Place) -> Unit, playTv: (TvChannel, List<TvChannel>) -> Unit, onRadio: () -> Unit) {
    val now by vm.favoritesNow.collectAsStateWithLifecycle(); val hidden by vm.homeHidden.collectAsStateWithLifecycle(); val order by vm.homeOrder.collectAsStateWithLifecycle()
    HomeScreen(vm, player, user, now, hidden, order, tvOn, onBrowse = onRadio, onSearch = { go(Place.SEARCH) }, onSettings = { go(Place.SETTINGS) }, onTv = { go(Place.TV) }, onPlayTv = playTv)
}
@Composable
private fun SettingsPage(vm: PlayerViewModel, onBack: () -> Unit) {
    val quality by vm.quality.collectAsStateWithLifecycle(); val lang by vm.songLanguage.collectAsStateWithLifecycle(); val level by vm.leveler.collectAsStateWithLifecycle(); val id by vm.songIdMode.collectAsStateWithLifecycle(); val viz by vm.visualizer.collectAsStateWithLifecycle(); val photos by vm.peoplePhotos.collectAsStateWithLifecycle(); val years by vm.peopleYears.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) { Box(Modifier.width(860.dp)) { SettingsScreen(vm, quality, lang, level, id, viz, photos, years, onBack = onBack) } }
}

/** The player beside the page: the cover, who sings, the words, what kind of music it is. */
@Composable
private fun NowPanel(vm: PlayerViewModel, player: com.israeliradio.app.ui.PlayerUi, now: com.israeliradio.app.playback.NowPlaying?, saved: Set<String>, favorites: Set<String>, more: Boolean, onMore: (Boolean) -> Unit, large: Boolean, onLarge: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { PlayerHeader(vm, player) { onMore(true) } }; if (!large) Tool(R.drawable.ic_fullscreen, stringResource(R.string.large_player), onClick = onLarge); Tool(R.drawable.ic_close, stringResource(R.string.close), onClick = onClose) }
        Box(Modifier.weight(1f)) { FullPlayer(vm, player, now, saved, player.station?.id in favorites, { player.station?.let { vm.toggleFavorite(it) } }, more) { onMore(false) } }
    }
}

@Composable
private fun SideBar(place: Place, wide: Boolean, tvOn: Boolean, go: (Place) -> Unit) {
    val width by animateDpAsState(if (wide) 216.dp else 76.dp); val c = MaterialTheme.colorScheme
    Column(Modifier.width(width).fillMaxHeight().background(c.surfaceContainerLowest.copy(alpha = .55f)).padding(horizontal = 10.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.padding(start = if (wide) 8.dp else 10.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) { androidx.compose.foundation.Image(painterResource(R.drawable.app_mark), null, Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))); if (wide) { Spacer(Modifier.width(10.dp)); Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) } }
        for (p in listOf(Place.HOME, Place.RADIO, Place.TV, Place.GUIDE, Place.MEDIA, Place.SEARCH)) if (p != Place.TV || tvOn) SideItem(p, p == place, wide) { go(p) }
        Spacer(Modifier.weight(1f)); SideItem(Place.SETTINGS, place == Place.SETTINGS, wide) { go(Place.SETTINGS) }
    }
}
@Composable
private fun SideItem(p: Place, on: Boolean, wide: Boolean, go: () -> Unit) {
    val c = MaterialTheme.colorScheme; val name = stringResource(p.label); val back by animateColorAsState(if (on) c.secondaryContainer else Color.Transparent); val ink = if (on) c.onSecondaryContainer else c.onSurfaceVariant
    val row: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(14.dp)).background(back).clickable(role = Role.Tab, onClick = go).semantics { selected = on }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (wide) Arrangement.Start else Arrangement.Center) {
            Icon(painterResource(p.icon), if (wide) null else name, Modifier.size(22.dp), tint = if (on) c.primary else ink); if (wide) { Spacer(Modifier.width(14.dp)); Text(name, color = ink, style = MaterialTheme.typography.titleSmall, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
    if (wide) row() else Tip(name, row)
}

/** The name of a button, a moment after the mouse came to rest on it. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Tip(text: String, content: @Composable () -> Unit) = TooltipArea(tooltip = { Surface(Modifier.overPicture(8.dp), color = MaterialTheme.colorScheme.inverseSurface, shape = RoundedCornerShape(8.dp), shadowElevation = 4.dp) { Text(text, Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.labelMedium) } }, delayMillis = 450, content = content)

/** The channel's picture in the corner while you are elsewhere in the app. */
@Composable
private fun SmallPicture(modifier: Modifier, st: com.israeliradio.app.tv.TvState, onOpen: () -> Unit, onClose: () -> Unit) {
    val tv = LocalContext.current.container.tv
    Surface(modifier.width(320.dp).height(180.dp), shape = RoundedCornerShape(16.dp), shadowElevation = 14.dp, color = Color.Black) {
        Box { TvPicture(Modifier.fillMaxSize(), forceFit = true); Box(Modifier.fillMaxSize().clickable(onClickLabel = stringResource(R.string.open_tv), onClick = onOpen)); com.israeliradio.app.ui.TvTrouble(tv, st, Modifier.align(Alignment.Center), buttons = false)
            Row(Modifier.align(Alignment.TopEnd).padding(6.dp).overPicture(20.dp)) { Tool(R.drawable.ic_close, stringResource(R.string.close), tint = Color.White, back = Color.Black.copy(alpha = .55f), onClick = onClose) } }
    }
}

/** A short word about what was done (the phone's "toast"). */
@Composable
private fun Notes(modifier: Modifier) {
    var text by remember { mutableStateOf<String?>(null) }; var last by remember { mutableStateOf("") }; var n by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { android.widget.Toast.shower = java.util.function.Consumer { text = it; last = it; n++ } }; LaunchedEffect(n) { if (text != null) { kotlinx.coroutines.delay(4_000); text = null } }
    AnimatedVisibility(text != null, modifier, enter = fadeIn(), exit = fadeOut()) { Surface(Modifier.overPicture(14.dp), color = MaterialTheme.colorScheme.inverseSurface, shape = RoundedCornerShape(14.dp), shadowElevation = 8.dp) { Text(last, Modifier.padding(horizontal = 18.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.bodyMedium) } }
}
