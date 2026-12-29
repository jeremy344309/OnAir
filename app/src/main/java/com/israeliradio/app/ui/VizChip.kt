package com.israeliradio.app.ui

import android.graphics.SurfaceTexture
import android.view.TextureView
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.israeliradio.app.Diag
import com.israeliradio.app.viz.Cover
import com.israeliradio.app.viz.Painter
import com.israeliradio.app.viz.Scene
import com.israeliradio.app.viz.Stage
import com.israeliradio.app.viz.VizSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@Composable
internal fun ChipPicture(style: VisualizerStyle, make: (Stage) -> Scene, source: () -> VizSource, moving: Boolean, cover: Cover, modifier: Modifier, pixels: Int, rate: Int, guarded: Boolean, onFail: () -> Unit) {
    val ctx = LocalContext.current; val fail by rememberUpdatedState(onFail); val art by rememberUpdatedState(cover)
    var on by remember(style) { mutableStateOf<Painter.Canvas3D?>(null) }
    // Nothing is drawn while the app isn't on the screen, whatever still plays.
    val life by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState(); val here = life.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    LaunchedEffect(here, on) { if (here) on?.let { it.renew = true; it.dirty = true; Painter.wake() } }
    val follow = LocalVizSong.current; val writing by rememberUpdatedState(follow?.writing)
    LaunchedEffect(on, follow?.traits, here) {
        val c = on ?: return@LaunchedEffect; if (!here) return@LaunchedEffect; var seen: Any? = null
        // (One that rests is drawn again only for another song, not for every word played.)
        follow?.traits?.collect { c.song = it; val now = listOf(it.key, it.look, it.place, it.voice, it.singers, it.talk) + it.cast.map { p -> p.tool }; if (!c.moving && now != seen) { c.dirty = true; Painter.wake() }; seen = now }
    }
    LaunchedEffect(on, follow?.writing) { on?.let { it.writing = follow?.writing; it.dirty = true; Painter.wake() } }
    // (Whoever goes quickly through the pictures starts none of them on the way. Written down before it starts.)
    var ready by remember(style) { mutableStateOf(!guarded) }
    if (guarded) { LaunchedEffect(style) { delay(220); withContext(Dispatchers.IO) { VizMarker.trying(ctx.applicationContext, style) }; ready = true; delay(10_000); VizMarker.fine(ctx.applicationContext, style) }; DisposableEffect(style) { onDispose { VizMarker.fine(ctx.applicationContext, style) } } }
    val go = moving && here; val now by rememberUpdatedState(go)
    SideEffect { on?.let { if (it.cover !== cover) { it.cover = cover; it.dirty = true; Painter.wake() }; if (it.moving != go) { it.moving = go; Painter.wake() } } }
    // (Until its first picture is there: what it looks like.)
    var drawn by remember(style) { mutableStateOf(false) }
    Box(modifier.fillMaxSize()) { androidx.compose.runtime.key(style) {
        if (ready) AndroidView(
            factory = { c ->
                TextureView(c).apply {
                    isOpaque = true; importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        private var mine: Painter.Canvas3D? = null
                        override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) { mine = Painter.Canvas3D(t, w, h, make, source(), pixels, rate) { why -> post { Diag.log("viz", "$style doesn't work here: $why"); fail() } }.also { it.cover = art; it.song = follow?.traits?.value ?: it.song; it.writing = writing; it.moving = now; on = it; Painter.add(it) } }
                        override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) { mine?.let { it.w = w; it.h = h; it.renew = true; it.dirty = true; Painter.wake() } }
                        override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean { val m = mine ?: return true; mine = null; on = null; Painter.remove(m); return false }
                        override fun onSurfaceTextureUpdated(t: SurfaceTexture) { if (!drawn && mine?.begun == true) drawn = true }
                    }
                }
            },
            modifier = Modifier.fillMaxSize().background(Color(0xFF0C0A1C)),
        )
        if (!drawn) androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(style.still), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
    } }
}
