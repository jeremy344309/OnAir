package com.israeliradio.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.viz.Cover
import com.israeliradio.app.viz.TapSource
import kotlinx.coroutines.delay

/** The order in the list and of the arrows: the one most people want first, then those that follow the song most. */
val VIZ_ORDER = listOf(
    VisualizerStyle.BARS, VisualizerStyle.BAND, VisualizerStyle.CLOSE_UP, VisualizerStyle.PARADE, VisualizerStyle.PLANET, VisualizerStyle.BICYCLE, VisualizerStyle.RUNNER, VisualizerStyle.PLANE, VisualizerStyle.MOTORCYCLE, VisualizerStyle.MOUNTAINS,
    VisualizerStyle.PIANO, VisualizerStyle.NEEDLES, VisualizerStyle.RING, VisualizerStyle.MUSIC_WHEEL, VisualizerStyle.PICTURE, VisualizerStyle.SCOPE, VisualizerStyle.TUNNEL, VisualizerStyle.KALEIDOSCOPE, VisualizerStyle.LIGHT, VisualizerStyle.OFF,
)
/** What the arrows go through: all that work here, without "off". */
internal fun vizSteps(broken: Set<String>): List<VisualizerStyle> = VIZ_ORDER.filter { it != VisualizerStyle.OFF && it.name !in broken }
internal fun vizStep(now: VisualizerStyle, by: Int, broken: Set<String>): VisualizerStyle { val all = vizSteps(broken); return all[(all.indexOf(now).coerceAtLeast(0) + by).mod(all.size)] }

/** The cover (else the station's logo) in the pictures that use it, and beside the ones that don't. */
@Composable
fun rememberNowCover(vm: PlayerViewModel): Cover {
    val player by vm.ui.collectAsStateWithLifecycle(); val np by vm.nowPlaying.collectAsStateWithLifecycle(); val st = player.station; val url = np?.takeIf { it.stationId == st?.id }?.song?.artworkUrl; val ctx = LocalContext.current
    val colors = rememberArtColors(url) { url } ?: rememberStationColors(st)
    return rememberVizCover(url ?: st?.let { "station:" + it.id }, colors) { url ?: st?.let { x -> ctx.container.logos.cachedFile(x) ?: x.logoRes?.let { r -> ctx.resources.getIdentifier(r, "drawable", ctx.packageName).takeIf { it != 0 } } ?: x.logo } }
}

/** Every moving picture, alive, to look at before choosing. What plays now moves them; when nothing plays, a few made-up bars do, without a sound. */
@Composable
fun VizChooser(vm: PlayerViewModel, modifier: Modifier = Modifier, title: Boolean = true) {
    val ctx = LocalContext.current; val box = LocalBox.current; val chosen by vm.visualizer.collectAsStateWithLifecycle(); val player by vm.ui.collectAsStateWithLifecycle(); val playing = player.playing
    val sample = if (playing) null else rememberSample(); val still = rememberStill(); val cover = rememberNowCover(vm); val np by vm.nowPlaying.collectAsStateWithLifecycle(); val song = np?.takeIf { it.stationId == player.station?.id }?.song
    val engine = remember(sample, playing) { if (playing) vm.visualizerEngine else sample?.let { VisualizerEngine(vm.audioTap, com.israeliradio.app.viz.SampleSound.both.let { (l, r) -> com.israeliradio.app.viz.LoopSource(l, r, com.israeliradio.app.viz.SampleSound.RATE) }) } }
    DisposableEffect(Unit) { vizListOpen++; onDispose { vizListOpen-- } }; androidx.lifecycle.compose.LifecycleStartEffect(Unit) { vm.setPlayerVisible(true); onStopOrDispose { vm.setPlayerVisible(false) } }
    val broken = VizMarker.broken(ctx); var here by remember { mutableStateOf<VisualizerStyle?>(null) }; var ask by remember { mutableStateOf<VisualizerStyle?>(null) }
    ask?.let { s -> AskFirst(stringResource(R.string.viz_try_ask), stringResource(R.string.viz_try), { ask = null }) { VizMarker.setBroken(ctx, s, false); vm.setVisualizer(s) } }
    FollowsSong(vm, sample = !playing) { LazyVerticalGrid(GridCells.Adaptive(if (box) 210.dp else 156.dp), modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                if (title) Text(stringResource(R.string.viz_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
                Text(stringResource(R.string.viz_intro) + " " + stringResource(if (playing) R.string.viz_live else R.string.viz_sample), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (still) Text(stringResource(R.string.viz_still), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 6.dp))
            }
        }
        items(VIZ_ORDER, key = { it.name }) { s ->
            val on = s == chosen; val bad = s.name in broken; val c = MaterialTheme.colorScheme; val shape = RoundedCornerShape(20.dp)
            Column(
                Modifier.clip(shape).background(if (on) c.secondaryContainer else c.surfaceContainerHigh).border(if (on) 3.dp else 1.dp, if (on) c.primary else c.outlineVariant, shape).boxFirst(on).onFocusChanged { if (it.isFocused) here = s else if (here == s) here = null }
                    .selectable(on, role = Role.RadioButton) { if (bad) ask = s else vm.setVisualizer(s) }.padding(8.dp),
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(1.3f).clip(RoundedCornerShape(14.dp)).background(Color(0xFF14122B)), contentAlignment = Alignment.Center) {
                    // (On a TV box only the one the remote is on moves.)
                    val lives = if (box) here == s else true
                    if (bad) Icon(painterResource(R.drawable.ic_info), null, Modifier.size(36.dp), tint = Color.White.copy(alpha = .7f))
                    else if (engine == null) CircularProgressIndicator(Modifier.size(24.dp), color = Color.White.copy(alpha = .6f), strokeWidth = 2.dp)
                    else androidx.compose.runtime.key(playing) { VizAny(s, engine, { if (playing) TapSource(vm.audioTap) { vm.ui.value.playing } else com.israeliradio.app.viz.SampleSound.both.let { (l, r) -> com.israeliradio.app.viz.LoopSource(l, r, com.israeliradio.app.viz.SampleSound.RATE) } }, lives, still, cover, Modifier.fillMaxSize(), pixels = 80_000, rate = 24, onFail = { VizMarker.setBroken(ctx, s) }) { z -> SongArt(song, player.station, z, corner = if (s == VisualizerStyle.OFF) 0.dp else z / 2) } }
                }
                Text(stringResource(s.label), style = MaterialTheme.typography.bodyLarge, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) c.onSecondaryContainer else c.onSurface, modifier = Modifier.padding(top = 8.dp))
                if (s == VisualizerStyle.BARS) BestMark(Modifier.padding(top = 3.dp))
                Text(stringResource(if (bad) R.string.viz_broken else s.whenTo), style = MaterialTheme.typography.bodySmall, color = if (on) c.onSecondaryContainer else c.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, bottom = 2.dp))
            }
        }
    } }
}

/** The whole screen is on. Kept outside the player: turning the phone lays the player out anew, and this stays. */
internal var vizFull by androidx.compose.runtime.mutableStateOf(false)

/**
 * The moving picture on the whole screen. Swipe (or left and right on a remote) for the next one, a
 * tap shows the buttons, Back closes it. The screen stays on meanwhile.
 */
@Composable
fun VizFullScreen(vm: PlayerViewModel, onClose: () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    val ctx = LocalContext.current; val box = LocalBox.current; val view = LocalView.current; val chosen by vm.visualizer.collectAsStateWithLifecycle(); val style = VizMarker.working(ctx, chosen); val player by vm.ui.collectAsStateWithLifecycle(); val np by vm.nowPlaying.collectAsStateWithLifecycle(); val still = rememberStill(); val cover = rememberNowCover(vm); val he = isHebrew()
    val song = np?.takeIf { it.stationId == player.station?.id }?.song
    DisposableEffect(Unit) {
        val w = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        w?.let { androidx.core.view.WindowCompat.getInsetsController(it, view).apply { hide(androidx.core.view.WindowInsetsCompat.Type.systemBars()); systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE } }
        onDispose { view.keepScreenOn = false }
    }
    // (Only while something moves.)
    LaunchedEffect(player.playing, still) { view.keepScreenOn = player.playing && !still }
        fun step(by: Int) { vm.setVisualizer(vizStep(style, by, VizMarker.broken(ctx))) }
    var shown by remember { mutableStateOf(true) }; var poke by remember { mutableIntStateOf(0) }; val reader = remember { ctx.getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
    LaunchedEffect(poke, style) { shown = true; delay(4_000); if (!reader) shown = false }
    var drag by remember { mutableFloatStateOf(0f) }; val focus = remember { androidx.compose.ui.focus.FocusRequester() }; LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val label = stringResource(R.string.viz_full_label, stringResource(style.label))
    Box(
        Modifier.fillMaxSize().background(Color(0xFF0C0A1C)).semantics { contentDescription = label }
            .then(if (box) Modifier.focusRequester(focus).focusable().onPreviewKeyEvent { e -> when (e.key) { Key.DirectionLeft, Key.DirectionRight -> { if (e.type == KeyEventType.KeyDown) step(if (e.key == Key.DirectionRight) 1 else -1); true }; Key.DirectionCenter, Key.Enter -> { if (e.type == KeyEventType.KeyUp) vm.togglePlay().also { poke++ }; true }; else -> false } } else Modifier)
            .pointerInput(Unit) { detectTapGestures { if (shown) shown = false else poke++ } }
            .pointerInput(style) { detectHorizontalDragGestures(onDragStart = { drag = 0f }, onDragEnd = { if (kotlin.math.abs(drag) > size.width / 6f) step(if (drag < 0) 1 else -1) }) { _, d -> drag += d } },
        contentAlignment = Alignment.Center,
    ) {
        FollowsSong(vm) { AnimatedContent(style, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "viz") { s ->
            VizAny(s, vm.visualizerEngine, { TapSource(vm.audioTap) { vm.ui.value.playing } }, player.playing, still, cover, Modifier.fillMaxSize().then(if (s.isLarge && s != VisualizerStyle.RING && s != VisualizerStyle.MUSIC_WHEEL) Modifier else Modifier.padding(24.dp)), pixels = if (box) 500_000 else 900_000, rate = if (box) 30 else 60, guarded = true, onFail = { VizMarker.setBroken(ctx, s); vm.setVisualizer(VisualizerStyle.BARS) }) { z -> SongArt(song, player.station, z, corner = z / 2) }
        } }
        // Everything stands at the edges, and only for a few seconds after a tap: the picture itself stays free.
        AnimatedVisibility(shown, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .6f), Color.Transparent))).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(stringResource(style.label), color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text(stringResource(if (box) R.string.viz_full_hint_box else R.string.viz_full_hint), color = Color.White.copy(alpha = .85f), style = MaterialTheme.typography.bodySmall) }
                    if (!box) VizButton(R.drawable.ic_close, stringResource(R.string.close), onClick = onClose)
                }
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                    val broken = VizMarker.broken(ctx); if (!box) for (o in listOf(-1, 1)) { val to = vizStep(style, o, broken); val label2 = stringResource(if (o < 0) R.string.viz_before_fmt else R.string.viz_after_fmt, stringResource(to.label))
                        Column(Modifier.align(if (o < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(6.dp).width(60.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = .5f)).clickable(role = Role.Button, onClickLabel = label2) { step(o); poke++ }.semantics { contentDescription = label2 }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(28.dp).then(if (o < 0) Modifier.rotate(180f) else Modifier), tint = Color.White); androidx.compose.foundation.Image(painterResource(to.still), null, Modifier.size(52.dp, 42.dp).clip(RoundedCornerShape(10.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Crop) } }
                    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = .62f)).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        SongArt(song, player.station, 48.dp, corner = 10.dp); Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(song?.displayTitle(he) ?: player.station?.displayName(he).orEmpty(), color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (song != null) Text(song.displayArtist(he), color = Color.White.copy(alpha = .9f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val t by vm.songTraits.collectAsStateWithLifecycle(); if (style.knowsSong && !t.soundOnly) Text(listOfNotNull(styleWords(t), songWords(t).ifEmpty { null }).joinToString(" · "), color = Color.White.copy(alpha = .75f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!box) { Spacer(Modifier.width(8.dp)); VizButton(if (player.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play, stringResource(if (player.wantsToPlay) R.string.pause else R.string.play), 52) { vm.togglePlay(); poke++ } }
                    }
                }
            }
        }
    }
}

@Composable
private fun VizButton(icon: Int, label: String, size: Int = 48, turned: Boolean = false, onClick: () -> Unit) = Box(Modifier.size(size.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f)).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) { Icon(painterResource(icon), label, Modifier.size((size * .5f).dp).then(if (turned) Modifier.rotate(180f) else Modifier), tint = Color.White) }
