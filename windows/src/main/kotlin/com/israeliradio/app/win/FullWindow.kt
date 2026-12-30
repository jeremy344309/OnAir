package com.israeliradio.app.win

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import androidx.activity.compose.BackStack
import androidx.activity.compose.LocalBackStack
import com.israeliradio.app.RadioApp
import com.israeliradio.app.ui.FullScreenTv
import com.israeliradio.app.ui.PlayerViewModel
import com.israeliradio.app.ui.TvPicture
import com.israeliradio.app.ui.ChannelMenu
import com.israeliradio.app.ui.rememberNowNext
import kotlinx.coroutines.delay
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage

/** The channel on the whole screen the app is on: a window of its own without a frame, so nothing of Windows is left in sight. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FullWindow(a: RadioApp, vm: PlayerViewModel, icon: Painter, on: java.awt.Window, acts: WindowActs, onGuide: () -> Unit, keys: (KeyEvent) -> Boolean, plain: (KeyEvent, BackStack) -> Boolean) {
    val b = remember { on.graphicsConfiguration.bounds }; val state = rememberWindowState(position = WindowPosition(b.x.dp, b.y.dp), width = b.width.dp, height = b.height.dp); val stack = remember { BackStack() }; val own = remember { arrayOfNulls<java.awt.Window>(1) }
    Window(onCloseRequest = { acts.setFull(false) }, state = state, title = "OnAir", icon = icon, undecorated = true, resizable = false, onPreviewKeyEvent = { keys(it) }, onKeyEvent = { plain(it, stack) }) {
        androidx.compose.runtime.SideEffect { own[0] = window }
        LaunchedEffect(Unit) { window.bounds = b; window.toFront(); window.requestFocus() }
        CompositionLocalProvider(LocalBackStack provides stack) { Inside(a, vm, state) {
            val tv = a.container.tv; val st by tv.state.collectAsState(); val nowNext = rememberNowNext(); val channels by a.container.tvChannels.channels.collectAsState(); var options by remember { mutableStateOf(false) }
            LaunchedEffect(st.channel == null) { if (st.channel == null) { delay(500); if (tv.state.value.channel == null) acts.setFull(false) } }
            // The pointer goes away with the buttons.
            var still by remember { mutableStateOf(false) }; var moved by remember { mutableStateOf(0) }; LaunchedEffect(moved) { still = false; delay(4_500); still = true }
            Box(Modifier.fillMaxSize().background(Color.Black).focusable().onPointerEvent(PointerEventType.Move) { moved++ }.onPointerEvent(PointerEventType.Scroll) { e -> val d = e.changes.first().scrollDelta.y; if (d != 0f && !e.changes.first().isConsumed) tv.volume = (tv.volume - d * .04f).coerceIn(0f, 1f) }.pointerHoverIcon(if (still) NONE else PointerIcon.Default, overrideDescendants = still)) {
                val ch = st.channel; if (ch != null) { val list = remember(channels, tv.zapList) { val m = channels.associateBy { it.id }; tv.zapList.mapNotNull { m[it] }.ifEmpty { channels } }
                    FullScreenTv(st, nowNext[ch.id], list, nowNext, { TvPicture(it) }, onExit = { acts.setFull(false) }, onPlay = { x -> tv.play(x) }, onGuide = { acts.setFull(false); onGuide() }, onMini = { acts.setFull(false); acts.mini() }, onMore = { options = true })
                    if (options) ChannelMenu(ch, watching = st) { options = false } }
            }
        } }
    }
    com.israeliradio.app.web.WebStage.Leaves { own[0] }
}
private val NONE = PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "none"))
