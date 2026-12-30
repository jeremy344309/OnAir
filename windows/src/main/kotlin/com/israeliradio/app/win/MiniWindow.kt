package com.israeliradio.app.win

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.israeliradio.app.ui.overPicture
import com.israeliradio.app.R
import com.israeliradio.app.RadioApp
import com.israeliradio.app.ui.PlayerViewModel
import com.israeliradio.app.ui.SongArt
import com.israeliradio.app.ui.TvPicture
import com.israeliradio.app.ui.TvTrouble
import com.israeliradio.app.ui.byContent

/** A small window that stays on top of everything: the channel's picture, or what the radio plays. Drag it anywhere. */
@Composable
fun MiniWindow(a: RadioApp, vm: PlayerViewModel, icon: Painter, onBack: () -> Unit) {
    val tv = a.container.tv; val st by tv.state.collectAsState(); val p by vm.ui.collectAsState(); val now by vm.nowPlaying.collectAsState(); val picture = st.channel != null && !p.wantsToPlay
    val prefs = androidx.compose.runtime.remember { a.getSharedPreferences("window", 0) }; val state = rememberWindowState(size = if (picture) DpSize(480.dp, 270.dp) else DpSize(380.dp, 120.dp), position = if (prefs.contains("miniX") && onScreen(prefs.getInt("miniX", 0), prefs.getInt("miniY", 0))) WindowPosition(prefs.getInt("miniX", 0).dp, prefs.getInt("miniY", 0).dp) else WindowPosition(Alignment.BottomEnd))
    val own = remember { arrayOfNulls<java.awt.Window>(1) }
    LaunchedEffect(state.position) { kotlinx.coroutines.delay(600); val q = state.position; if (q.isSpecified) prefs.edit().putInt("miniX", q.x.value.toInt()).putInt("miniY", q.y.value.toInt()).apply() }; LaunchedEffect(picture) { state.size = if (picture) DpSize(480.dp, 270.dp) else DpSize(380.dp, 120.dp) }
    Window(onCloseRequest = onBack, state = state, title = "OnAir", icon = icon, undecorated = true, alwaysOnTop = true, resizable = true, onKeyEvent = { e -> if (e.type != KeyEventType.KeyDown) false else when (e.key) { Key.Spacebar -> { if (picture) tv.togglePlay() else vm.togglePlay(); true }; Key.M -> { if (e.isCtrlPressed) onBack() else if (picture) tv.muted = !tv.muted else a.player.muted = !a.player.muted; true }; Key.Escape -> { onBack(); true }; Key.DirectionRight -> { if (picture) tv.zap(1) else vm.next(); true }; Key.DirectionLeft -> { if (picture) tv.zap(-1) else vm.previous(); true }; else -> false } }) {
        androidx.compose.runtime.SideEffect { own[0] = window }
        Inside(a, vm, state) { val c = MaterialTheme.colorScheme; val over = remember { MutableInteractionSource() }; val here by over.collectIsHoveredAsState()
            WindowDraggableArea(Modifier.fillMaxSize()) { Surface(Modifier.fillMaxSize().hoverable(over), color = if (picture) Color.Black else c.surfaceContainer) {
                if (picture) Box { TvPicture(Modifier.fillMaxSize(), forceFit = true); TvTrouble(tv, st, Modifier.align(Alignment.Center), buttons = false)
                    // (A web page shown as it is takes the mouse: the buttons stay in sight then.)
                    if (here || !st.wantsToPlay || st.web?.original == true) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .55f), Color.Transparent, Color.Black.copy(alpha = .65f))))) {
                        Text(st.channel?.displayName(com.israeliradio.app.ui.isHebrew()).orEmpty(), Modifier.align(Alignment.TopStart).padding(6.dp).overPicture().padding(6.dp), color = Color.White, style = MaterialTheme.typography.titleSmall)
                        Row(Modifier.align(Alignment.TopEnd).padding(6.dp).overPicture()) { Tool(R.drawable.ic_fullscreen, stringResource(R.string.back_to_app), tint = Color.White, onClick = onBack); Tool(R.drawable.ic_close, stringResource(R.string.close), tint = Color.White) { tv.stop(); onBack() } }
                        Row(Modifier.align(Alignment.BottomCenter).padding(8.dp).overPicture(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Tool(R.drawable.ic_skip_previous, stringResource(R.string.previous_channel), tint = Color.White) { tv.zap(-1) }; Tool(if (st.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play, stringResource(if (st.wantsToPlay) R.string.pause else R.string.play), size = 44.dp, tint = Color.White) { tv.togglePlay() }; Tool(R.drawable.ic_skip_next, stringResource(R.string.next_channel), tint = Color.White) { tv.zap(1) } }
                    }
                } else Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    SongArt(now?.takeIf { it.stationId == p.station?.id }?.song, p.station, 88.dp, corner = 12.dp)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) { Text(p.title.orEmpty(), style = MaterialTheme.typography.titleSmall.byContent(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(p.error ?: p.subtitle.orEmpty(), style = MaterialTheme.typography.bodySmall.byContent(), color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) { Tool(R.drawable.ic_skip_previous, stringResource(R.string.previous), enabled = p.hasPrevious) { vm.previous() }; Tool(if (p.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play, stringResource(if (p.wantsToPlay) R.string.pause else R.string.play), size = 42.dp, tint = c.primary) { vm.togglePlay() }; Tool(R.drawable.ic_skip_next, stringResource(R.string.next), enabled = p.hasNext) { vm.next() }; Box(Modifier.weight(1f)); Tool(R.drawable.ic_fullscreen, stringResource(R.string.back_to_app), onClick = onBack) } }
                }
            } }
        }
    }
    com.israeliradio.app.web.WebStage.Leaves { own[0] }
}
