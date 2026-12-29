package com.israeliradio.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntSize
import com.israeliradio.app.Diag
import com.israeliradio.app.viz.Cover
import com.israeliradio.app.viz.Painter
import com.israeliradio.app.viz.Scene
import com.israeliradio.app.viz.Stage
import com.israeliradio.app.viz.VizSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import java.awt.EventQueue

/** A moving picture drawn by the graphics chip, as a part of the window like any other. */
@Composable
internal fun ChipPicture(style: VisualizerStyle, make: (Stage) -> Scene, source: () -> VizSource, moving: Boolean, cover: Cover, modifier: Modifier, pixels: Int, rate: Int, guarded: Boolean, onFail: () -> Unit) {
    val ctx = LocalContext.current; val fail by rememberUpdatedState(onFail); val life by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState(); val here = life.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    var size by remember { mutableStateOf(IntSize.Zero) }; var on by remember(style) { mutableStateOf<Painter.Canvas3D?>(null) }; var picture by remember(style) { mutableStateOf<org.jetbrains.skia.Image?>(null, neverEqualPolicy()) }; val follow = LocalVizSong.current
    var ready by remember(style) { mutableStateOf(!guarded) }
    if (guarded) { LaunchedEffect(style) { delay(220); withContext(Dispatchers.IO) { VizMarker.trying(ctx.applicationContext, style) }; ready = true; delay(10_000); VizMarker.fine(ctx.applicationContext, style) }; DisposableEffect(style) { onDispose { VizMarker.fine(ctx.applicationContext, style) } } }
    DisposableEffect(style, ready, size != IntSize.Zero) {
        val next = java.util.concurrent.atomic.AtomicReference<org.jetbrains.skia.Image?>(); val live = booleanArrayOf(true) // (only the newest waits for the screen's thread)
        // (A computer's window has room and strength for a sharper picture than a phone's.)
        val c = if (!ready || size == IntSize.Zero) null else Painter.Canvas3D(size.width, size.height, make, source(), pixels * 3 / 2, rate, { i -> val before = next.getAndSet(i); if (before != null) before.close() else EventQueue.invokeLater { val n = next.getAndSet(null); if (n != null) { if (live[0]) { val was = picture; picture = n; was?.close() } else n.close() } } }) { why -> EventQueue.invokeLater { Diag.log("viz", "$style doesn't work here: $why"); fail() } }
        if (c != null) { c.cover = cover; c.song = follow?.traits?.value ?: c.song; c.writing = follow?.writing; c.moving = moving && here; on = c; Painter.add(c) }
        onDispose { live[0] = false; picture?.close(); picture = null; on = null; if (c != null) Painter.remove(c) }
    }
    LaunchedEffect(on, follow?.traits, here) { val c = on ?: return@LaunchedEffect; if (!here) return@LaunchedEffect; var seen: Any? = null
        follow?.traits?.collect { c.song = it; val now = listOf(it.key, it.look, it.place, it.voice, it.singers, it.talk) + it.cast.map { p -> p.tool }; if (!c.moving && now != seen) { c.dirty = true; Painter.wake() }; seen = now } }
    LaunchedEffect(on, follow?.writing) { on?.let { it.writing = follow?.writing; it.dirty = true; Painter.wake() } }; LaunchedEffect(on, size) { on?.let { it.w = size.width; it.h = size.height; it.dirty = true; Painter.wake() } }
    val go = moving && here; SideEffect { on?.let { if (it.cover !== cover) { it.cover = cover; it.dirty = true; Painter.wake() }; if (it.moving != go) { it.moving = go; Painter.wake() } } }
    Box(modifier.fillMaxSize().background(Color(0xFF0C0A1C)).onSizeChanged { size = it }) {
        val shown = picture; if (shown == null) Image(painterResource(style.still), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Canvas(Modifier.fillMaxSize()) { val i = picture ?: return@Canvas; if (i.isClosed) return@Canvas; drawIntoCanvas { cv -> val g = cv.nativeCanvas; g.save(); g.translate(0f, this.size.height); g.scale(1f, -1f); g.drawImageRect(i, Rect.makeWH(i.width.toFloat(), i.height.toFloat()), Rect.makeWH(this.size.width, this.size.height), SamplingMode.LINEAR, null, true); g.restore() } }
    }
}
