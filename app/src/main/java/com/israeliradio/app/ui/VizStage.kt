package com.israeliradio.app.ui

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.viewinterop.AndroidView
import coil3.request.allowHardware
import coil3.toBitmap
import com.israeliradio.app.Diag
import com.israeliradio.app.R
import com.israeliradio.app.viz.BikeScene
import com.israeliradio.app.viz.Cover
import com.israeliradio.app.viz.FlatScene
import com.israeliradio.app.viz.Hearing
import com.israeliradio.app.viz.LoopSource
import com.israeliradio.app.viz.MeterScene
import com.israeliradio.app.viz.MotorcycleScene
import com.israeliradio.app.viz.Painter
import com.israeliradio.app.viz.PianoScene
import com.israeliradio.app.viz.PlaneScene
import com.israeliradio.app.viz.RunnerScene
import com.israeliradio.app.viz.SampleSound
import com.israeliradio.app.viz.Scene
import com.israeliradio.app.viz.ScopeScene
import com.israeliradio.app.viz.ShaderScene
import com.israeliradio.app.viz.Shaders
import com.israeliradio.app.viz.SoundPictureScene
import com.israeliradio.app.viz.Stage
import com.israeliradio.app.viz.ValleyScene
import com.israeliradio.app.viz.VizSource
import com.israeliradio.app.viz.VizWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Stands where the cover is (the bars stand under it; ring and wheel have the cover in them). */
val VisualizerStyle.isScene: Boolean get() = this !in setOf(VisualizerStyle.OFF, VisualizerStyle.BARS, VisualizerStyle.RING, VisualizerStyle.MUSIC_WHEEL)

/** Its name, and when to choose it. */
val VisualizerStyle.label: Int get() = when (this) {
    VisualizerStyle.OFF -> R.string.viz_off; VisualizerStyle.BARS -> R.string.viz_bars; VisualizerStyle.RING -> R.string.viz_ring; VisualizerStyle.MUSIC_WHEEL -> R.string.viz_music_wheel; VisualizerStyle.NEEDLES -> R.string.viz_needles; VisualizerStyle.PICTURE -> R.string.viz_picture
    VisualizerStyle.SCOPE -> R.string.viz_scope; VisualizerStyle.PIANO -> R.string.viz_piano; VisualizerStyle.KALEIDOSCOPE -> R.string.viz_kaleidoscope; VisualizerStyle.LIGHT -> R.string.viz_light; VisualizerStyle.MOUNTAINS -> R.string.viz_mountains; VisualizerStyle.BICYCLE -> R.string.viz_bicycle
    VisualizerStyle.RUNNER -> R.string.viz_runner; VisualizerStyle.PLANE -> R.string.viz_plane; VisualizerStyle.MOTORCYCLE -> R.string.viz_motorcycle; VisualizerStyle.TUNNEL -> R.string.viz_tunnel
}
val VisualizerStyle.whenTo: Int get() = when (this) {
    VisualizerStyle.OFF -> R.string.viz_off_when; VisualizerStyle.BARS -> R.string.viz_bars_when; VisualizerStyle.RING -> R.string.viz_ring_when; VisualizerStyle.MUSIC_WHEEL -> R.string.viz_music_wheel_when; VisualizerStyle.NEEDLES -> R.string.viz_needles_when; VisualizerStyle.PICTURE -> R.string.viz_picture_when
    VisualizerStyle.SCOPE -> R.string.viz_scope_when; VisualizerStyle.PIANO -> R.string.viz_piano_when; VisualizerStyle.KALEIDOSCOPE -> R.string.viz_kaleidoscope_when; VisualizerStyle.LIGHT -> R.string.viz_light_when; VisualizerStyle.MOUNTAINS -> R.string.viz_mountains_when; VisualizerStyle.BICYCLE -> R.string.viz_bicycle_when
    VisualizerStyle.RUNNER -> R.string.viz_runner_when; VisualizerStyle.PLANE -> R.string.viz_plane_when; VisualizerStyle.MOTORCYCLE -> R.string.viz_motorcycle_when; VisualizerStyle.TUNNEL -> R.string.viz_tunnel_when
}

/** Null: drawn like the rest of the screen, without the graphics chip's own programs. */
private fun sceneOf(style: VisualizerStyle): ((Stage) -> Scene)? = when (style) {
    VisualizerStyle.SCOPE -> { s -> ScopeScene(s) }; VisualizerStyle.KALEIDOSCOPE -> { s -> ShaderScene(s, "kaleidoscope", Shaders.KALEIDOSCOPE) }; VisualizerStyle.LIGHT -> { s -> ShaderScene(s, "light", Shaders.FLOW) }; VisualizerStyle.TUNNEL -> { s -> ShaderScene(s, "tunnel", Shaders.TUNNEL) }
    VisualizerStyle.MOUNTAINS -> { s -> ValleyScene(s) }; VisualizerStyle.BICYCLE -> { s -> BikeScene(s) }; VisualizerStyle.RUNNER -> { s -> RunnerScene(s) }; VisualizerStyle.PLANE -> { s -> PlaneScene(s) }; VisualizerStyle.MOTORCYCLE -> { s -> MotorcycleScene(s) }
    else -> null
}

/**
 * The graphics chip's driver can bring the whole app down, and nobody can catch that. So it is written
 * down which picture is being tried; when the app died meanwhile, that one isn't started again by itself.
 */
object VizMarker {
    private fun prefs(c: Context) = c.getSharedPreferences("viz", Context.MODE_PRIVATE)
    fun trying(c: Context, s: VisualizerStyle) { prefs(c).edit().putString("trying", s.name).putLong("since", System.currentTimeMillis()).commit() }
    fun fine(c: Context) { if (prefs(c).contains("trying")) prefs(c).edit().remove("trying").apply() }
    /** Doesn't work on this device: shown as such in the list. */
    fun broken(c: Context): Set<String> = prefs(c).getStringSet("broken", emptySet()).orEmpty()
    fun setBroken(c: Context, s: VisualizerStyle, on: Boolean = true) { prefs(c).edit().putStringSet("broken", if (on) broken(c) + s.name else broken(c) - s.name).apply() }
    /** Once, when the app starts. */
    fun checkAtStart(c: Context) {
        val p = prefs(c); val style = p.getString("trying", null) ?: return; val since = p.getLong("since", 0); p.edit().remove("trying").apply(); if (android.os.Build.VERSION.SDK_INT < 30) return
        val last = runCatching { c.getSystemService(android.app.ActivityManager::class.java).getHistoricalProcessExitReasons(c.packageName, 0, 1).firstOrNull() }.getOrNull() ?: return
        if (last.timestamp >= since && last.reason == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE) { Diag.log("viz", "the app crashed while $style was starting"); runCatching { setBroken(c, VisualizerStyle.valueOf(style)) } }
    }
}

/** Nothing moves: Android's "Remove animations" is on, or the battery saver. */
@Composable
fun rememberStill(): Boolean {
    val ctx = LocalContext.current
    val still by produceState(false) { val power = ctx.getSystemService(android.os.PowerManager::class.java); while (true) { value = android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f || power.isPowerSaveMode; delay(3_000) } }
    return still
}

/** The cover (else the logo) for the pictures that use it, with its colors. */
@Composable
fun rememberVizCover(key: String?, colors: ArtColors?, model: () -> Any?): Cover {
    val ctx = LocalContext.current
    fun of(pixels: IntArray?) = colors?.let { Cover(pixels, vivid(it.main), vivid(it.second), vivid(it.third)) } ?: Cover(pixels)
    val pixels by produceState<IntArray?>(null, key) {
        value = withContext(Dispatchers.IO) { runCatching {
            val data = model() ?: return@runCatching null; val n = Cover.SIZE
            val b = (coil3.SingletonImageLoader.get(ctx).execute(coil3.request.ImageRequest.Builder(ctx).data(data).size(n).allowHardware(false).build()) as? coil3.request.SuccessResult)?.image?.toBitmap() ?: return@runCatching null
            val s = minOf(b.width, b.height); val sq = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(sq); c.drawColor(android.graphics.Color.WHITE)
            c.drawBitmap(b, android.graphics.Rect((b.width - s) / 2, (b.height - s) / 2, (b.width + s) / 2, (b.height + s) / 2), android.graphics.Rect(0, 0, n, n), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)); IntArray(n * n).also { sq.getPixels(it, 0, n, 0, 0, n, n) }
        }.getOrNull() }
    }
    return remember(pixels, colors) { of(pixels) }
}
/** Bright and strong enough to shine on black. */
private fun vivid(c: Color): Int { val h = FloatArray(3); android.graphics.Color.colorToHSV(c.toArgb(), h); return android.graphics.Color.HSVToColor(floatArrayOf(h[0], if (h[1] < .12f) h[1] else h[1].coerceAtLeast(.5f), h[2].coerceAtLeast(.75f))) and 0xFFFFFF }

@Composable
private fun rememberWords(): VizWords {
    val c = LocalContext.current
    val l = listOf(R.string.viz_w_quiet, R.string.viz_w_good, R.string.viz_w_loud, R.string.viz_w_loudness, R.string.viz_w_left, R.string.viz_w_right, R.string.viz_w_too_loud, R.string.viz_w_cymbals, R.string.viz_w_voices, R.string.viz_w_bass).map { stringResource(it) }
    return remember(l) { VizWords(l[0], l[1], l[2], l[3], l[4], l[5], l[6], l[7], l[8], l[9], runCatching { androidx.core.content.res.ResourcesCompat.getFont(c, R.font.plex_hebrew_medium) }.getOrNull() ?: android.graphics.Typeface.DEFAULT_BOLD) }
}

/** Where a preview's sound comes from when nothing plays: a few made-up bars that are never heard. */
@Composable
fun rememberSample(): VizSource? { val s by produceState<VizSource?>(null) { value = withContext(Dispatchers.Default) { SampleSound.both.let { LoopSource(it.first, it.second, SampleSound.RATE) } } }; return s }

/**
 * One moving picture, filling its place.
 * @param moving false: it comes to rest
 * @param pixels the most it draws (the screen stretches it), and [rate] pictures a second
 * @param guarded written down until it has run a while (see [VizMarker])
 */
@Composable
fun VizPicture(style: VisualizerStyle, source: () -> VizSource, moving: Boolean, cover: Cover, modifier: Modifier = Modifier, pixels: Int = 400_000, rate: Int = 60, guarded: Boolean = false, onFail: () -> Unit = {}) {
    val make = remember(style) { sceneOf(style) }
    if (make == null) FlatPicture(style, source, moving, modifier) else ChipPicture(style, make, source, moving, cover, modifier, pixels, rate, guarded, onFail)
}

@Composable
private fun FlatPicture(style: VisualizerStyle, source: () -> VizSource, moving: Boolean, modifier: Modifier) {
    val words = rememberWords()
    val scene: FlatScene = remember(style, words) { when (style) { VisualizerStyle.PICTURE -> SoundPictureScene(words); VisualizerStyle.PIANO -> PianoScene(words); else -> MeterScene(words) } }
    val ear = remember(scene) { Hearing(source(), scene.wants) }; val frame = remember { mutableLongStateOf(0L) }; val go by rememberUpdatedState(moving)
    LaunchedEffect(scene, moving) { var last = 0L; var n = 0; while (go || n < 40) withFrameNanos { t -> ear.next(if (last == 0L) 1f / 60 else (t - last) / 1e9f); last = t; n++; frame.longValue = t } }
    Canvas(modifier.fillMaxSize().clipToBounds()) { frame.longValue; drawIntoCanvas { c -> c.nativeCanvas.let { n -> scene.draw(n, size.width, size.height, ear) } } }
}

@Composable
private fun ChipPicture(style: VisualizerStyle, make: (Stage) -> Scene, source: () -> VizSource, moving: Boolean, cover: Cover, modifier: Modifier, pixels: Int, rate: Int, guarded: Boolean, onFail: () -> Unit) {
    val ctx = LocalContext.current; val fail by rememberUpdatedState(onFail); val now by rememberUpdatedState(moving); val art by rememberUpdatedState(cover)
    var on by remember(style) { mutableStateOf<Painter.Canvas3D?>(null) }
    if (guarded) DisposableEffect(style) { VizMarker.trying(ctx.applicationContext, style); onDispose { VizMarker.fine(ctx.applicationContext) } }
    if (guarded) LaunchedEffect(style) { delay(10_000); VizMarker.fine(ctx.applicationContext) }
    SideEffect { on?.let { it.cover = cover; if (it.moving != moving) { it.moving = moving; Painter.wake() } } }
    androidx.compose.runtime.key(style) {
        AndroidView(
            factory = { c ->
                TextureView(c).apply {
                    isOpaque = true; importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        private var mine: Painter.Canvas3D? = null
                        override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) { mine = Painter.Canvas3D(t, w, h, make, source(), pixels, rate) { why -> post { Diag.log("viz", "$style doesn't work here: $why"); fail() } }.also { it.cover = art; it.moving = now; on = it; Painter.add(it) } }
                        override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) { mine?.let { it.w = w; it.h = h; Painter.wake() } }
                        override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean { mine?.let(Painter::remove); mine = null; on = null; return true }
                        override fun onSurfaceTextureUpdated(t: SurfaceTexture) = Unit
                    }
                }
            },
            modifier = modifier.fillMaxSize().background(Color(0xFF0C0A1C)),
        )
    }
}

/** Any style in any size, the bars and the round ones too: for the list of styles and for the whole screen. */
@Composable
fun VizAny(style: VisualizerStyle, engine: VisualizerEngine, source: () -> VizSource, playing: Boolean, still: Boolean, cover: Cover, modifier: Modifier = Modifier, pixels: Int = 400_000, rate: Int = 60, guarded: Boolean = false, onFail: () -> Unit = {}, art: @Composable (Dp) -> Unit) {
    val c = MaterialTheme.colorScheme
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val size = min(maxWidth, maxHeight)
        when (style) {
            VisualizerStyle.OFF -> art(size)
            VisualizerStyle.BARS -> VisualizerStrip(style, engine, playing && !still, c.primary, c.tertiary, Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp))
            VisualizerStyle.RING -> VisualizerRing(engine, playing && !still, c.primary, c.tertiary, size) { art(size * .67f) }
            VisualizerStyle.MUSIC_WHEEL -> MusicWheel(engine, playing && !still, c.primary, c.tertiary, size, keyTonic = null) { art(size * .66f) }
            else -> VizPicture(style, source, playing && !still, cover, Modifier.fillMaxSize(), pixels, rate, guarded, onFail)
        }
        if (still && style != VisualizerStyle.OFF && size > 160.dp) Text(stringResource(R.string.viz_still), style = MaterialTheme.typography.labelMedium, color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.align(Alignment.TopCenter).padding(10.dp).background(Color.Black.copy(alpha = .55f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 5.dp))
    }
}
