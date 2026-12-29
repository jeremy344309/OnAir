package com.israeliradio.app.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.israeliradio.app.Diag
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.data.Station
import com.israeliradio.app.desk.Flags
import com.israeliradio.app.map.Bunch
import com.israeliradio.app.map.Bunches
import com.israeliradio.app.map.Dot
import com.israeliradio.app.map.Ground
import com.israeliradio.app.map.Mercator
import com.israeliradio.app.map.Tile
import com.israeliradio.app.map.Tiles
import com.israeliradio.app.map.Words
import com.israeliradio.app.map.WorldShape
import com.israeliradio.app.win.Tool
import com.israeliradio.app.win.Windows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow

object MapMarker { fun checkAtStart(c: Context) {}; fun crashedLastTime(c: Context) = false; fun opened(c: Context) {}; fun closed(c: Context) {} }

/** For the tests: what the map shows, and a way to send it somewhere. */
object MapEyes { @Volatile var now = ""; @Volatile var look: ((Double, Double, Double) -> Unit)? = null }

/** Where the map looks: the middle (0..1 across the world, 0..1 down) and how near. */
private data class Look(val x: Double, val y: Double, val zoom: Double)
private class Hit(val x: Float, val y: Float, val r: Float, val rh: Float, val name: String, val press: () -> Unit)

/**
 * The map of the world, drawn by the app itself: the coasts lie inside it, and land, roads and towns come from OpenFreeMap as you go nearer.
 * Drag to move, turn the wheel to go nearer or farther, double-click to go nearer.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun StationMap(stations: List<Station>, flags: List<MapFlag>, hebrew: Boolean, view: MutableState<String>, onPick: (String) -> Unit, onFlag: (String, List<String>) -> Unit, onEmpty: () -> Unit, onList: (List<String>) -> Unit) {
    val ctx = LocalContext.current; val c = ctx.container; val d = LocalDensity.current.density; val scope = rememberCoroutineScope()
    val dark = com.israeliradio.app.ui.theme.LocalOnAirStyle.current.dark; val scheme = MaterialTheme.colorScheme; val primary = scheme.primary.toArgb(); val onPrimary = scheme.onPrimary.toArgb(); val dotColor = scheme.tertiary.toArgb(); val ink = if (dark) 0xFFF1F3F7.toInt() else 0xFF1D2433.toInt(); val edge = if (dark) 0xFF11151C.toInt() else 0xFFFFFFFF.toInt()
    var size by remember { mutableStateOf(IntSize.Zero) }; var arrived by remember { mutableIntStateOf(0) }
    var look by remember { mutableStateOf(view.value.split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 3 }?.let { (a, b, z) -> Look(Mercator.x(a), Mercator.y(b), z) } ?: Look(Mercator.x(20.0), Mercator.y(28.0), 1.3)) }
    val tiles = remember(hebrew) { Tiles(c.http, File(ctx.cacheDir, "map-" + if (hebrew) "he" else "en"), c.userAgent, if (hebrew) "he" else "en") { java.awt.EventQueue.invokeLater { arrived++ } } }; DisposableEffect(tiles) { Diag.log("map", "opened"); onDispose { tiles.close(); Diag.log("map", "closed") } }
    val words = remember { Words() }; val paints = remember(dark) { MapPaints(dark) }; val hits = remember { ArrayList<Hit>() }
    val dots by produceState(emptyList<Dot>(), stations, hebrew) { value = withContext(Dispatchers.Default) { stations.filter { it.lat != null && it.lon != null }.sortedWith(compareByDescending<Station> { it.builtIn }.thenByDescending { it.votes + it.clicks * 5 }).mapIndexed { i, s -> Dot(s.id, Mercator.x(s.lon!!), Mercator.y(s.lat!!), s.displayName(hebrew).trim().take(40), i) } } }
    val step = floor(look.zoom + .15).toInt().coerceIn(0, Bunches.LAST); val made = remember(dots) { HashMap<Int, List<Bunch>>() }
    val bunches by produceState(emptyList<Bunch>(), dots, step) { value = made[step] ?: withContext(Dispatchers.Default) { Bunches.at(dots, step) }.also { made[step] = it } }
    val byId = remember(stations) { stations.associateBy { it.id } }; val logos = remember { LogoShelf(ctx) { arrived++ } }

    /** Never beyond the poles, nor so far away that the world doesn't fill the height. */
    fun held(l: Look): Look { val h = size.height / d.toDouble(); val least = if (h > 0) log2(h / 512).coerceAtLeast(0.0) else 0.0; val z = l.zoom.coerceIn(least, 17.0); val half = h / 2 / (512 * 2.0.pow(z)); return Look(l.x - floor(l.x), l.y.coerceIn(half.coerceAtMost(.5), (1 - half).coerceAtLeast(.5)), z) }
    fun scale(z: Double) = 512.0 * 2.0.pow(z) * d
    /** [z] with the place under the pointer staying where it is. */
    fun around(l: Look, z: Double, at: Offset): Look { val to = held(l.copy(zoom = z)).zoom; val a = scale(l.zoom); val b = scale(to); val dx = (at.x - size.width / 2).toDouble(); val dy = (at.y - size.height / 2).toDouble(); return held(Look(l.x + dx / a - dx / b, l.y + dy / a - dy / b, to)) }
    var goal by remember { mutableStateOf<Pair<Double, Offset>?>(null) }; var fly by remember { mutableStateOf<Look?>(null) }; var push by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(goal != null) { var last = 0L; while (true) { val (z, at) = goal ?: break; withFrameNanos { t -> val dt = if (last == 0L) .016 else ((t - last) / 1e9).coerceAtMost(.05); last = t; val to = held(look.copy(zoom = z)).zoom; val left = to - look.zoom; if (abs(left) < .003) { look = around(look, to, at); goal = null } else look = around(look, look.zoom + left * (1 - exp(-dt * 14)), at) } } }
    LaunchedEffect(fly) { val to = fly ?: return@LaunchedEffect; val from = look; val t0 = withFrameNanos { it }; while (fly === to) { val p = withFrameNanos { ((it - t0) / 450e6).coerceIn(0.0, 1.0) }; val e = 1 - (1 - p).pow(3); look = held(Look(from.x + (to.x - from.x) * e, from.y + (to.y - from.y) * e, from.zoom + (to.zoom - from.zoom) * e)); if (p >= 1) { fly = null; break } } }
    LaunchedEffect(push) { var v = push; if (v == Offset.Zero) return@LaunchedEffect; var last = withFrameNanos { it }; while (v.getDistance() > 12f && push != Offset.Zero) { withFrameNanos { t -> val dt = (t - last) / 1e9f; last = t; val s = scale(look.zoom); look = held(Look(look.x - v.x * dt / s, look.y - v.y * dt / s, look.zoom)); v *= exp(-dt * 5f) } }; push = Offset.Zero }
    LaunchedEffect(look) { delay(400); view.value = "${Mercator.lon(look.x)},${Mercator.lat(look.y)},${look.zoom}" }
    // (What didn't come is asked for again, also while nobody moves the map.)
    LaunchedEffect(Unit) { while (true) { delay(6_000); arrived++ } }
    LaunchedEffect(size) { if (size.height > 0) look = held(look) }; DisposableEffect(Unit) { MapEyes.look = { a, b, z -> look = held(Look(Mercator.x(a), Mercator.y(b), z)) }; onDispose { MapEyes.look = null } }
    val pick by rememberUpdatedState(onPick); val flag by rememberUpdatedState(onFlag); val list by rememberUpdatedState(onList); val empty by rememberUpdatedState(onEmpty)
    fun open(b: Bunch) { val l = look; if (b.dots.size == 1) { pick(b.dots[0].id); return }; val w = b.dots.maxOf { it.x } - b.dots.minOf { it.x }; val h = b.dots.maxOf { it.y } - b.dots.minOf { it.y }; if (maxOf(w, h) < 1e-6 || l.zoom >= Bunches.LAST) { list(b.dots.sortedBy { it.order }.map { it.id }); return }
        val fit = log2(minOf(size.width * .7 / d / 512 / w.coerceAtLeast(1e-9), size.height * .7 / d / 512 / h.coerceAtLeast(1e-9))); goal = null; fly = held(Look((b.dots.maxOf { it.x } + b.dots.minOf { it.x }) / 2, (b.dots.maxOf { it.y } + b.dots.minOf { it.y }) / 2, fit.coerceIn(l.zoom + 1.0, Bunches.LAST + .5))) }
    fun hit(p: Offset): Hit? = synchronized(hits) { hits.lastOrNull { abs(p.x - it.x) <= it.r && abs(p.y - it.y) <= it.rh } }
    var over by remember { mutableStateOf<Pair<String, Offset>?>(null) }; val about = stringResource(R.string.world_map)

    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it }.semantics { contentDescription = about }) {
        Canvas(Modifier.fillMaxSize().pointerHoverIcon(if (over != null) PointerIcon.Hand else PointerIcon.Default)
            .onPointerEvent(PointerEventType.Scroll) { e -> val ch = e.changes.first(); val by = ch.scrollDelta.y; if (by != 0f) { fly = null; push = Offset.Zero; goal = ((goal?.first ?: look.zoom) - by * .45).coerceIn(0.0, 17.0) to ch.position; ch.consume() } }
            .onPointerEvent(PointerEventType.Move) { e -> val p = e.changes.first(); over = if (p.pressed) null else hit(p.position)?.let { it.name to p.position } }.onPointerEvent(PointerEventType.Exit) { over = null }
            .pointerInput(Unit) { var before = 0L; var where = Offset.Zero
                awaitEachGesture {
                    val down = awaitFirstDown(); goal = null; fly = null; push = Offset.Zero; var gone = 0f; var v = Offset.Zero; var t = down.uptimeMillis
                    while (true) { val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break; val m = ch.position - ch.previousPosition; if (!ch.pressed) { if (ch.uptimeMillis - t > 60) v = Offset.Zero; break }
                        gone += m.getDistance(); if (gone > 4 * d) { val s = scale(look.zoom); look = held(Look(look.x - m.x / s, look.y - m.y / s, look.zoom)); val dt = (ch.uptimeMillis - t).coerceAtLeast(1) / 1000f; v = v * .6f + m / dt * .4f; t = ch.uptimeMillis; over = null }; ch.consume() }
                    if (gone > 4 * d) { if (v.getDistance() > 150 && !Windows.still()) push = v } else { val now = down.uptimeMillis; val h = hit(down.position); if (h != null) h.press() else if (now - before < 350 && (where - down.position).getDistance() < 12 * d) { goal = look.zoom + 1.0 to down.position; before = 0 } else { before = now; where = down.position; empty() } }
                }
            }) {
            arrived; val began = System.nanoTime(); val l = look; val s = scale(l.zoom); val w = this.size.width; val h = this.size.height; val left = l.x * s - w / 2; val top = l.y * s - h / 2
            drawIntoCanvas { cv -> val g = cv.nativeCanvas
                g.drawRect(Rect.makeWH(w, h), paints.sea); val near = look.zoom
                // The world inside the app; over it what has arrived for this place.
                val z = floor(near + .35).toInt().coerceIn(0, Tiles.DEEPEST); val n = 1 shl z; val one = s / n; val x0 = floor(left / one).toInt(); val x1 = floor((left + w) / one).toInt(); val y0 = floor(top / one).toInt().coerceAtLeast(0); val y1 = floor((top + h) / one).toInt().coerceAtMost(n - 1)
                val need = ArrayList<Triple<Int, Int, Int>>(); var whole = true; for (y in y0..y1) for (x in x0..x1) { val k = Triple(z, Math.floorMod(x, n), y); need += k; if (tiles.get(z, k.second, y) == null) whole = false }; tiles.want(need.sortedBy { abs(it.second - floor(l.x * n)) + abs(it.third - floor(l.y * n)) })
                if (!whole) for (k in floor(left / s).toInt()..floor((left + w) / s).toInt()) { g.save(); g.translate((k * s - left).toFloat(), (-top).toFloat()); val f = (s / WorldShape.SIZE).toFloat(); g.scale(f, f); g.drawPath(WorldShape.it.land, paints.land); g.drawPath(WorldShape.it.borders, paints.line(Ground.BORDER, 1.2f * d / f)); g.restore() }
                val names = ArrayList<com.israeliradio.app.map.Place>()
                for (y in y0..y1) for (x in x0..x1) {
                    var tz = z; var tx = Math.floorMod(x, n); var ty = y; var t = tiles.get(tz, tx, ty); while (t == null && tz > 0) { tz--; tx = tx shr 1; ty = ty shr 1; t = tiles.get(tz, tx, ty) }; if (t == null) continue; val up = z - tz
                    val px = (x * one - left).toFloat(); val py = (y * one - top).toFloat(); val o = one.toFloat(); g.save(); g.clipRect(Rect.makeXYWH(px, py, o + .6f, o + .6f)); val f = o * (1 shl up) / Tile.SIZE; val inX = Math.floorMod(x, n) - (tx shl up); val inY = y - (ty shl up); g.translate(px - inX * o, py - inY * o); g.scale(f, f)
                    g.drawRect(Rect.makeWH(Tile.SIZE, Tile.SIZE), paints.land); for (k in Ground.entries) { val path = t.shapes[k] ?: continue; if (k <= Ground.WATER || k == Ground.BUILDING) g.drawPath(path, paints.fill(k)) else { val wide = paints.width(k, near); if (wide > 0f) { val p = paints.line(k, wide * d / f); g.drawPath(path, p) } } }
                    g.restore(); names += t.places
                }
                // ---- names, flags and stations: nothing lies on anything else, the important first
                val taken = ArrayList<Rect>(); fun free(r: Rect) = taken.none { it.left < r.right && r.left < it.right && it.top < r.bottom && r.top < it.bottom }
        val now = ArrayList<Hit>()
                fun across(x: Double, f: (Float) -> Unit) { var k = floor(left / s - x).toInt(); while (true) { val at = ((k + x) * s - left).toFloat(); if (at > w + 60 * d) break; if (at > -60 * d) f(at); k++ } }
                val shown = bunches; class Spot(val b: Bunch, val x: Float, val y: Float); val spots = ArrayList<Spot>(); for (b in shown) { val y = (b.y * s - top).toFloat(); if (y < -40 * d || y > h + 40 * d) continue; across(b.x) { x -> spots += Spot(b, x, y) } }
                for (f in flags.sortedByDescending { it.count }) { val y = (Mercator.y(f.lat) * s - top).toFloat(); if (y < -40 * d || y > h + 60 * d) continue; val t = words.of("%,d".format(f.count), 12.5f * d, if (dark) -1 else 0xFF1D2433.toInt(), bold = true); val i = Flags.at(f.country); val fw = 25 * d; val pw = (if (i >= 0) fw + 6 * d else 0f) + t.width + 16 * d; val ph = 27 * d
                    across(Mercator.x(f.lon)) { x -> val r = Rect.makeXYWH(x - pw / 2, y - ph, pw, ph); if (free(r)) { taken += r; val rr = RRect.makeLTRB(r.left, r.top, r.right, r.bottom, 7 * d); g.drawRRect(rr, paints.pill); g.drawRRect(rr, paints.pillEdge(d)); var tx = r.left + 8 * d; if (i >= 0) { g.drawImageRect(Flags.sheet, Flags.box(i), Rect.makeXYWH(tx, y - ph / 2 - 9.4f * d, fw, 18.8f * d), SamplingMode.LINEAR, null, true); tx += fw + 6 * d }; t.draw(g, tx, y - ph / 2 - t.height / 2)
                        now += Hit(x, y - ph / 2, pw / 2, ph / 2, f.name) { flag(f.country, spots.filter { p -> p.x in r.left..r.right && p.y in r.top..r.bottom }.flatMap { p -> p.b.dots.map { it.id } }) } } } }
                val alone = ArrayList<Spot>()
                for (p in spots) { if (p.b.dots.size == 1) { alone += p; continue }; val k = p.b.dots.size; val r = (if (k < 10) 15f else if (k < 50) 19f else if (k < 200) 24f else 30f) * d; val box = Rect.makeLTRB(p.x - r, p.y - r, p.x + r, p.y + r); if (taken.any { it.left < p.x && p.x < it.right && it.top < p.y && p.y < it.bottom }) continue; taken += box
                    g.drawCircle(p.x, p.y, r, paints.solid(primary)); g.drawCircle(p.x, p.y, r, paints.ring(-1, 2 * d)); val t = words.of(if (k >= 10_000) "${k / 1000}k" else "$k", 12 * d, onPrimary, bold = true); t.draw(g, p.x - t.width / 2, p.y - t.height / 2); now += Hit(p.x, p.y, r, r, ctx.resources.getQuantityString(R.plurals.stations_fmt, k, k)) { open(p.b) } }
                alone.sortBy { it.b.dots[0].order }; val later = ArrayList<() -> Unit>()
                for (p in alone) { val dot = p.b.dots[0]; g.drawCircle(p.x, p.y, 6 * d, paints.solid(dotColor)); g.drawCircle(p.x, p.y, 6 * d, paints.ring(-1, 2 * d)); val r = 16 * d; val box = Rect.makeLTRB(p.x - r, p.y - r, p.x + r, p.y + r); val same = { val near2 = alone.filter { q -> abs(q.x - p.x) < 5 * d && abs(q.y - p.y) < 5 * d }; if (near2.size > 1) list(near2.map { it.b.dots[0].id }) else pick(dot.id) }
                    if (!free(box)) { now.add(0, Hit(p.x, p.y, 8 * d, 8 * d, dot.name, same)); continue }; taken += box; now += Hit(p.x, p.y, r, r, dot.name, same)
                    val logo = byId[dot.id]?.let { logos.of(it) }; g.drawCircle(p.x, p.y, r, paints.solid(if (logo != null) -1 else hue(dot.id, dark)))
                    if (logo != null) { g.save(); g.clipRRect(RRect.makeLTRB(p.x - r, p.y - r, p.x + r, p.y + r, r), true); val k = minOf(2 * r / logo.width, 2 * r / logo.height) * .86f; g.drawImageRect(logo, Rect.makeWH(logo.width.toFloat(), logo.height.toFloat()), Rect.makeXYWH(p.x - logo.width * k / 2, p.y - logo.height * k / 2, logo.width * k, logo.height * k), SamplingMode.LINEAR, null, true); g.restore() } else { val t = words.of(initials(dot.name), 12 * d, -1, bold = true); t.draw(g, p.x - t.width / 2, p.y - t.height / 2) }
                    g.drawCircle(p.x, p.y, r - d, paints.ring(-1, 2 * d)); if (near >= 4) later += { val t = words.of(dot.name, 11.5f * d, ink, edge, true, 110 * d); val b = Rect.makeXYWH(p.x - t.width / 2, p.y + r + 2 * d, t.width, t.height); if (free(b)) { taken += b; t.draw(g, b.left, b.top) } } }
                later.forEach { it() }
                val seen = HashSet<String>()
                for (p in names.sortedBy { it.rank }) { val y = (p.y * s - top).toFloat(); if (y < -20 || y > h + 20 || p.kind == "state" && near < 5 || p.kind == "town" && near < 7.5 || p.kind == "city" && near < 3.2 || p.kind in SMALL && near < 11.5 || p.kind == "sea" && near < 2) continue; val sz = (if (p.kind == "country") 13f + (near.toFloat() - 2).coerceIn(0f, 4f) else if (p.kind == "city") 12.5f else 11.5f) * d
                    across(p.x) { x -> if (seen.add("${p.name}${(x / (200 * d)).toInt()}")) { val t = words.of(p.name, sz, if (p.kind == "sea") paints.seaInk else paints.ink, paints.edge, p.kind == "country", 130 * d); val b = Rect.makeXYWH(x - t.width / 2, y - t.height / 2, t.width, t.height); if (free(b)) { taken += b; t.draw(g, b.left, b.top) } } } }
                synchronized(hits) { hits.clear(); hits += now }; MapEyes.now = "zoom ${"%.1f".format(near)}, ${dots.size} stations, ${now.size} signs, ${names.size} names, tiles ${if (whole) "all" else "missing"}, drawn in ${(System.nanoTime() - began) / 1_000_000} ms"
            }
        }
        over?.let { (t, at) -> Surface(Modifier.offset { IntOffset((at.x + 14 * d).toInt().coerceAtMost((size.width - 180 * d).toInt()), (at.y + 16 * d).toInt()) }, shape = RoundedCornerShape(8.dp), color = scheme.inverseSurface, shadowElevation = 4.dp) { Text(t, Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = scheme.inverseOnSurface, style = MaterialTheme.typography.labelMedium, maxLines = 1) } }
        Column(Modifier.align(Alignment.CenterEnd).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { val back = scheme.surfaceContainerHigh.copy(alpha = .95f); val mid = Offset(size.width / 2f, size.height / 2f)
            Tool(R.drawable.ic_add, stringResource(R.string.map_nearer), size = 42.dp, back = back) { goal = (goal?.first ?: look.zoom) + 1 to mid }; Tool(R.drawable.sym_remove, stringResource(R.string.map_farther), size = 42.dp, back = back) { goal = (goal?.first ?: look.zoom) - 1 to mid }; Tool(R.drawable.ic_public, stringResource(R.string.map_whole), size = 42.dp, back = back) { goal = null; fly = held(Look(look.x, .4, 0.0)) } }
        Text("© OpenStreetMap, OpenMapTiles, OpenFreeMap", Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(scheme.surface.copy(alpha = .6f)).clickable { Windows.open("https://www.openstreetmap.org/copyright") }.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
    }
}
private val SMALL = setOf("village", "suburb", "neighbourhood", "quarter", "hamlet", "island", "isolated_dwelling")
private fun hue(id: String, dark: Boolean): Int = Color.hsl(Math.floorMod(id.hashCode(), 360).toFloat(), .45f, if (dark) .38f else .48f).toArgb()

/** The colors of the ground, for a dark and a light look. */
private class MapPaints(private val dark: Boolean) {
    private fun of(c: Long) = Paint().apply { color = c.toInt(); isAntiAlias = true }
    val sea = of(if (dark) 0xFF1B3F66 else 0xFFA8D3EA); val land = of(if (dark) 0xFF232A35 else 0xFFF4F1EA); val pill = of(if (dark) 0xF510141C else 0xF5FFFFFF)
    val ink = if (dark) 0xFFDFE4EC.toInt() else 0xFF3A3F4B.toInt(); val edge = if (dark) 0xFF1A1F28.toInt() else -1; val seaInk = if (dark) 0xFF8FB6E0.toInt() else 0xFF2F6C92.toInt()
    private val fills = mapOf(Ground.ICE to (if (dark) 0xFF3A4454 else 0xFFFFFFFF), Ground.GRASS to (if (dark) 0xFF28352F else 0xFFE0EBD2), Ground.WOOD to (if (dark) 0xFF293A31 else 0xFFD2E6C4), Ground.PARK to (if (dark) 0xFF293A31 else 0xFFD5E8C8), Ground.TOWN to (if (dark) 0xFF2B3340 else 0xFFEBE7DD), Ground.WATER to (if (dark) 0xFF1B3F66 else 0xFFA8D3EA), Ground.BUILDING to (if (dark) 0xFF333C4A else 0xFFE2DCD0)).mapValues { of(it.value) }
    fun fill(k: Ground) = fills.getValue(k)
    private val lines = mapOf(Ground.RIVER to (if (dark) 0xFF2A5788 else 0xFF8FC3DF), Ground.SMALL_ROAD to (if (dark) 0xFF39424F else 0xFFFFFFFF), Ground.ROAD to (if (dark) 0xFF434C5B else 0xFFFFFFFF), Ground.BIG_ROAD to (if (dark) 0xFF566073 else 0xFFF6DDA9), Ground.HIGHWAY to (if (dark) 0xFF6E778B else 0xFFF0C878), Ground.RAIL to (if (dark) 0xFF3C4552 else 0xFFCBC4B8), Ground.STATE_BORDER to (if (dark) 0x668D97AD else 0x668A7F93), Ground.BORDER to (if (dark) 0xDD8D97AD else 0xDD8A7F93)).mapValues { of(it.value).apply { mode = PaintMode.STROKE; strokeCap = org.jetbrains.skia.PaintStrokeCap.ROUND; strokeJoin = org.jetbrains.skia.PaintStrokeJoin.ROUND } }
    fun line(k: Ground, w: Float) = lines.getValue(k).apply { strokeWidth = w }
    fun width(k: Ground, z: Double): Float = when (k) { Ground.BORDER -> 1.3f; Ground.STATE_BORDER -> if (z < 4) 0f else .9f; Ground.RIVER -> if (z < 8) .5f else 1.1f; Ground.RAIL -> if (z < 11) 0f else 1f
        Ground.HIGHWAY -> grow(z, 5.0, .8f, 2.2f); Ground.BIG_ROAD -> grow(z, 7.0, .7f, 1.9f); Ground.ROAD -> grow(z, 9.5, .7f, 1.7f); Ground.SMALL_ROAD -> grow(z, 12.5, .6f, 1.6f); else -> 1f }
    private fun grow(z: Double, from: Double, a: Float, by: Float) = if (z < from) 0f else (a * by.toDouble().pow((z - from) * .42)).toFloat()
    private val any = Paint().apply { isAntiAlias = true }; private val rim = Paint().apply { isAntiAlias = true; mode = PaintMode.STROKE }
    fun solid(c: Int) = any.apply { color = c }; fun ring(c: Int, w: Float) = rim.apply { color = c; strokeWidth = w }; fun pillEdge(d: Float) = rim.apply { color = if (dark) 0xFFDFE4EC.toInt() else 0xFF3A3F4B.toInt(); strokeWidth = 1.4f * d }
}

/** The stations' logos in the size of the map; each is asked for once. */
private class LogoShelf(private val ctx: Context, private val came: () -> Unit) {
    private val there = HashMap<String, Image?>(); private val scope = ctx.container.appScope; private val doors = kotlinx.coroutines.sync.Semaphore(6)
    fun of(s: Station): Image? { if (s.id in there) return there[s.id]; there[s.id] = null
        scope.launch(Dispatchers.IO) { doors.acquire(); try { val own = s.logoRes?.let { ctx.resources.getIdentifier(it, "drawable", ctx.packageName) } ?: 0; val data: Any? = ctx.container.logos.cachedFile(s) ?: own.takeIf { it != 0 } ?: s.logo; val b = data?.let { pictureBitmap(ctx, it, 96) }; if (b != null) { val i = b.image(); withContext(Dispatchers.Main) { there[s.id] = i; came() } } } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } finally { doors.release() } }
        return null }
}
