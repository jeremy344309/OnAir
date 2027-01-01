package com.israeliradio.app.win

import androidx.compose.foundation.focusable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.RadioApp
import com.israeliradio.app.container
import com.israeliradio.app.data.LocalFiles
import com.israeliradio.app.data.UserState
import com.israeliradio.app.playback.NowPlaying
import com.israeliradio.app.tv.TvState
import com.israeliradio.app.ui.PlayerUi
import com.israeliradio.app.ui.PlayerViewModel
import com.israeliradio.app.ui.SongArt
import com.israeliradio.app.ui.byContent
import com.israeliradio.app.ui.isHebrew
import com.israeliradio.app.ui.rememberNowNext
import kotlinx.coroutines.delay

/** A small round button with its name under the mouse. */
@Composable
fun Tool(icon: Int, name: String, modifier: Modifier = Modifier, on: Boolean = false, /** it says whether it is on */ switch: Boolean = false, size: Dp = 38.dp, tint: Color? = null, back: Color = Color.Transparent, enabled: Boolean = true, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Tip(name) { Box(modifier.size(size).clip(CircleShape).background(if (on) c.secondaryContainer else back).then(if (switch) Modifier.toggleable(on, enabled = enabled, role = Role.Switch) { onClick() } else Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)), contentAlignment = Alignment.Center) { Icon(painterResource(icon), name, Modifier.size(size * .56f), tint = (tint ?: if (on) c.primary else c.onSurface).copy(alpha = if (enabled) 1f else .35f)) } }
}
@Composable
private fun BigPlay(plays: Boolean, waits: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme; val name = stringResource(if (plays) R.string.pause else R.string.play)
    Tip(name) { Box(contentAlignment = Alignment.Center) { Box(Modifier.size(46.dp).clip(CircleShape).background(c.primary).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) { Icon(painterResource(if (plays) R.drawable.ic_pause else R.drawable.ic_play), name, Modifier.size(26.dp), tint = c.onPrimary) }; if (waits) CircularProgressIndicator(Modifier.size(54.dp), strokeWidth = 2.5.dp, color = c.primary) } }
}

/** Always at the foot of the window: what plays, what can be done with it, how loud it is. */
@Composable
fun PlayerBar(vm: PlayerViewModel, acts: WindowActs, player: PlayerUi, now: NowPlaying?, tvState: TvState, watching: Boolean, user: UserState, sideShown: Boolean, onSide: () -> Unit, onTv: () -> Unit) {
    val c = MaterialTheme.colorScheme; val isTv = tvState.channel != null && (watching || !player.wantsToPlay)
    BoxWithConstraints(Modifier.fillMaxWidth().height(86.dp).background(c.surfaceContainer.copy(alpha = .94f)).padding(horizontal = 16.dp)) {
        val w = maxWidth; val third = if (w > 900.dp) w * .3f else w * .34f
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(third)) { if (isTv) TvNow(tvState, onTv) else if (player.station != null) RadioNow(vm, player, now, user, onSide) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { if (isTv) TvKeys(tvState) else RadioKeys(vm, player) } }
            Row(Modifier.width(third), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) { if (isTv) TvTools(acts, tvState, watching, w > 1100.dp) else RadioTools(vm, acts, player, sideShown, onSide, w > 1100.dp) }
        }
    }
}

@Composable
private fun RadioNow(vm: PlayerViewModel, player: PlayerUi, now: NowPlaying?, user: UserState, onOpen: () -> Unit) {
    val st = player.station ?: return; val song = now?.takeIf { it.stationId == st.id }?.song; val c = MaterialTheme.colorScheme; val fav = user.favorites.any { it.id == st.id }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val opens = stringResource(R.string.open_player); Box(Modifier.semantics { contentDescription = opens }.clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = opens, onClick = onOpen)) { SongArt(song, st, 58.dp, corner = 10.dp) }
        Column(Modifier.weight(1f, false).padding(horizontal = 12.dp)) {
            Text(player.title.orEmpty(), style = MaterialTheme.typography.titleSmall.byContent(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = player.error ?: if (player.buffering) stringResource(R.string.buffering) else listOfNotNull(player.subtitle, st.displayName(isHebrew()).takeIf { it != player.subtitle && it != player.title }).joinToString(" · ")
            if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall.byContent(), color = if (player.error != null) c.error else c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!st.isOnDemand) Tool(if (fav) R.drawable.ic_star else R.drawable.ic_star_border, stringResource(if (fav) R.string.remove_favorite else R.string.add_favorite), tint = if (fav) c.primary else null) { vm.toggleFavorite(st) }
    }
}
@Composable
private fun RadioKeys(vm: PlayerViewModel, player: PlayerUi) {
    val file = player.station?.isOnDemand == true; val he = isHebrew(); val local = player.station?.kind == LocalFiles.KIND
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (local) Tool(R.drawable.sym_shuffle, stringResource(R.string.shuffle), on = player.shuffle, switch = true) { vm.toggleShuffle() } else if (file) Tool(R.drawable.ic_replay, stringResource(R.string.back_15)) { vm.seekBy(-15_000) }
            Tool(R.drawable.ic_skip_previous, stringResource(R.string.previous) + (player.previousStation?.let { ": ${it.displayName(he)}" } ?: ""), size = 42.dp, enabled = player.hasPrevious) { vm.previous() }
            BigPlay(player.wantsToPlay, player.buffering) { vm.togglePlay() }
            Tool(R.drawable.ic_skip_next, stringResource(R.string.next) + (player.nextStation?.let { ": ${it.displayName(he)}" } ?: ""), size = 42.dp, enabled = player.hasNext) { vm.next() }
            if (local) Tool(if (player.repeat == androidx.media3.common.Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat, stringResource(R.string.repeat), on = player.repeat != androidx.media3.common.Player.REPEAT_MODE_OFF, switch = true) { vm.cycleRepeat() } else if (file) Tool(R.drawable.ic_forward, stringResource(R.string.forward_30)) { vm.seekBy(30_000) }
        }
        if (file) SeekLine(vm)
    }
}
private fun clock(ms: Long): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SeekLine(vm: PlayerViewModel) {
    val at by produceState(0L to 0L) { while (true) { value = vm.position(); delay(250) } }; var drag by remember { mutableStateOf<Float?>(null) }; if (at.second <= 0) return
    Row(Modifier.width(460.dp).height(22.dp), verticalAlignment = Alignment.CenterVertically) {
        val ink = MaterialTheme.colorScheme.onSurfaceVariant; Text(clock(drag?.let { (it * at.second).toLong() } ?: at.first), style = MaterialTheme.typography.labelSmall, color = ink, modifier = Modifier.width(44.dp))
        ThinSlider(drag ?: (at.first.toFloat() / at.second).coerceIn(0f, 1f), { drag = it }, { drag?.let { vm.seekTo((it * at.second).toLong()) }; drag = null }, name = stringResource(R.string.place_in_song), step = 5_000f / at.second.coerceAtLeast(5_000), modifier = Modifier.weight(1f)); Text(clock(at.second), style = MaterialTheme.typography.labelSmall, color = ink, modifier = Modifier.padding(start = 8.dp).width(44.dp))
    }
}
/** A thin line with a knob that grows under the mouse: press or drag anywhere on it. In Hebrew it runs from the right. */
@Composable
fun ThinSlider(v: Float, set: (Float) -> Unit, done: () -> Unit = {}, modifier: Modifier = Modifier, name: String = "", /** how far one press of an arrow key goes */ step: Float = .05f) {
    val c = MaterialTheme.colorScheme; val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl; val src = remember { MutableInteractionSource() }; val over by src.collectIsHoveredAsState(); var held by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(false) }; val knob by animateFloatAsState(if (held || chosen) 8f else if (over) 7f else 5f); val now by rememberUpdatedState(set); val end by rememberUpdatedState(done)
    val value by rememberUpdatedState(v)
    Canvas(modifier.height(24.dp).hoverable(src).onFocusChanged { chosen = it.isFocused }.onKeyEvent { e -> val by = if (e.key == Key.DirectionRight || e.key == Key.DirectionUp) step else if (e.key == Key.DirectionLeft || e.key == Key.DirectionDown) -step else return@onKeyEvent false; if (e.isCtrlPressed) false else { if (e.type == KeyEventType.KeyDown) { now((value + if (rtl && (e.key == Key.DirectionRight || e.key == Key.DirectionLeft)) -by else by).coerceIn(0f, 1f)); end() }; true } }.focusable().semantics { if (name.isNotEmpty()) contentDescription = name; progressBarRangeInfo = ProgressBarRangeInfo(v.coerceIn(0f, 1f), 0f..1f); setProgress { now(it.coerceIn(0f, 1f)); end(); true } }.pointerInput(rtl) {
        fun at(x: Float): Float { val m = 8.dp.toPx(); val f = ((x - m) / (size.width - 2 * m).coerceAtLeast(1f)).coerceIn(0f, 1f); return if (rtl) 1 - f else f }
        awaitEachGesture { val d = awaitFirstDown(); d.consume(); held = true; now(at(d.position.x)); try { while (true) { val e = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; e.consume(); if (!e.pressed) break; now(at(e.position.x)) } } finally { held = false; end() } }
    }) {
        val m = 8.dp.toPx(); val w = size.width - 2 * m; val y = size.height / 2; val f = v.coerceIn(0f, 1f); val x = m + w * (if (rtl) 1 - f else f); val line = 4.dp.toPx()
        drawLine(c.onSurface.copy(alpha = .18f), Offset(m, y), Offset(m + w, y), line, StrokeCap.Round); if (f > 0f) drawLine(c.primary, Offset(if (rtl) m + w else m, y), Offset(x, y), line, StrokeCap.Round); drawCircle(c.primary, knob.dp.toPx(), Offset(x, y))
    }
}
/** How loud: the slider, the wheel over it, a click on the speaker for silence. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Volume(v: Float, muted: Boolean, set: (Float) -> Unit, mute: () -> Unit, wide: Boolean) {
    Row(Modifier.onPointerEvent(PointerEventType.Scroll) { e -> val d = e.changes.first().scrollDelta.y; if (d != 0f) set((v - d * .04f).coerceIn(0f, 1f)) }, verticalAlignment = Alignment.CenterVertically) {
        Tool(if (muted || v == 0f) R.drawable.sym_volume_off else R.drawable.sym_volume_up, stringResource(if (muted) R.string.unmute else R.string.mute), onClick = mute)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { ThinSlider(if (muted) 0f else v, set, name = stringResource(R.string.volume_word), modifier = Modifier.width(if (wide) 110.dp else 76.dp)) }
    }
}
@Composable
private fun RadioTools(vm: PlayerViewModel, acts: WindowActs, player: PlayerUi, sideShown: Boolean, onSide: () -> Unit, wide: Boolean) {
    val app = LocalContext.current.applicationContext as RadioApp; val p = app.player; val rec by vm.recordingState.collectAsStateWithLifecycle(); val info by vm.streamInfo.collectAsStateWithLifecycle(); val st = player.station
    if (wide && st != null && !st.isOnDemand) info?.summary?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(end = 6.dp)) }
    if (st != null && !st.isOnDemand) Tool(if (rec != null) R.drawable.ic_stop else R.drawable.ic_record, stringResource(if (rec != null) R.string.stop_recording else R.string.record), tint = if (rec != null) MaterialTheme.colorScheme.error else null) { if (rec != null) vm.stopRecording() else vm.toggleRecording(st) }
    // (Read again whenever the player says something changed.)
    var level by remember(player) { mutableStateOf(p.volume to p.muted) }
    Volume(level.first, level.second, { p.volume = it; level = p.volume to p.muted }, { p.muted = !p.muted; level = p.volume to p.muted }, wide)
    Tool(R.drawable.ic_pip, stringResource(R.string.mini_window), onClick = acts.mini)
    if (st != null) Tool(R.drawable.sym_side_panel, stringResource(R.string.open_player), on = sideShown, switch = true, onClick = onSide)
}
@Composable
private fun TvNow(st: TvState, onOpen: () -> Unit) {
    val ch = st.channel ?: return; val p = rememberNowNext()[ch.id]?.first
    Row(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = stringResource(R.string.open_tv), onClick = onOpen).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        com.israeliradio.app.ui.ChannelLogo(ch, 54.dp); Column(Modifier.padding(horizontal = 12.dp)) { Text(ch.displayName(isHebrew()), style = MaterialTheme.typography.titleSmall.byContent(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); p?.let { Text(it.title, style = MaterialTheme.typography.bodySmall.byContent(), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
    }
}
@Composable
private fun TvKeys(st: TvState) { val tv = LocalContext.current.container.tv
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Tool(R.drawable.ic_skip_previous, stringResource(R.string.previous_channel), size = 42.dp) { tv.zap(-1) }; BigPlay(st.wantsToPlay && !st.gaveUp, st.buffering) { tv.togglePlay() }; Tool(R.drawable.ic_skip_next, stringResource(R.string.next_channel), size = 42.dp) { tv.zap(1) } } }
@Composable
private fun TvTools(acts: WindowActs, st: TvState, watching: Boolean, wide: Boolean) {
    val tv = LocalContext.current.container.tv; val level by tv.level.collectAsStateWithLifecycle()
    if (st.web == null) Tool(R.drawable.sym_headphones, stringResource(R.string.sound_only), on = st.soundOnly, switch = true) { tv.setSoundOnly(!st.soundOnly) }; Volume(level.first, level.second, { tv.volume = it }, { tv.muted = !tv.muted }, wide)
    Tool(R.drawable.ic_pip, stringResource(R.string.mini_window), onClick = acts.mini); if (watching) Tool(R.drawable.ic_fullscreen, stringResource(R.string.full_screen)) { acts.setFull(true) }; Tool(R.drawable.ic_stop, stringResource(R.string.stop_tv)) { tv.stop() }
}
