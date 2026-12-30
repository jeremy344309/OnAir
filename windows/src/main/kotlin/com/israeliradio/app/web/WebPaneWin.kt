package com.israeliradio.app.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import com.israeliradio.app.Diag
import com.israeliradio.app.R
import com.israeliradio.app.win.Windows
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import java.awt.AWTEvent
import java.awt.EventQueue
import java.awt.Toolkit
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** One page in Microsoft's browser, inside OnAir's own window. Called on the screen's thread; the work is done on [WebThread]. */
class WinPane(private val ears: WebEvents) : WebPane {
    private var host: Pointer? = null; private var controller: Pointer? = null; private var view: Pointer? = null; private var view8: Pointer? = null; private var env: Pointer? = null
    @Volatile private var gone = false; private var sample: ByteArray? = null; private var muted = true; private var full = false
    private val later = ArrayList<() -> Unit>(); private val held = ArrayList<Pointer>()
    @Volatile internal var isClean = true
    override val mutes = true

    init {
        if (!Windows.here) throw WebPlayer.NoBrowser(R.string.web_no_webview)
        if (WebView2.version() == null) throw WebPlayer.NoBrowser(R.string.web_no_webview)
        Diag.webPages = true; WebStage.show(this)
    }

    private fun screen(f: () -> Unit) = EventQueue.invokeLater { if (!gone) f() }
    /** Once the page is there. */
    private fun soon(f: () -> Unit) = WebThread.post { if (!gone) { if (view != null) f() else later += f } }

    override fun load(url: String, script: String, sample: ByteArray?) {
        this.sample = sample
        WebThread.post {
            if (gone) return@post
            val h = Win.child(); host = h; WebStage.apply()
            WebView2.environment { e ->
                if (gone) return@environment
                if (e == null) { screen { ears.failed(R.string.web_no_webview) }; return@environment }
                env = e
                val made = Told("6c4819f3c9b742608127c9f5bde7f68c") { code, c ->
                    if (gone) { c?.com(24); return@Told }
                    if (Pointer.nativeValue(code) != 0L || c == null) { Diag.log("tv", "web player: no picture (${java.lang.Long.toHexString(Pointer.nativeValue(code))})"); WebView2.lost(); screen { ears.failed(R.string.web_no_webview) }; return@Told }
                    c.com(1); controller = c; begin(c, e, url, script)
                }
                val r = e.com(3, h, made.me); made.handed(); if (r != 0) { WebView2.lost(); screen { ears.failed(R.string.web_no_webview) } }
            }
        }
    }

    private fun on(o: Pointer, i: Int, id: String, f: (Pointer?, Pointer?) -> Unit) { val t = Told(id) { a, b -> if (!gone) f(a, b) }; o.com(i, t.me, Memory(8)); t.handed() }
    private fun Pointer.with(id: String, f: (Pointer) -> Unit) { val p = face(id) ?: return; try { f(p) } finally { p.free() } }

    private fun begin(c: Pointer, e: Pointer, url: String, script: String) {
        val v = c.gives(25) ?: run { screen { ears.failed(R.string.web_no_webview) }; return }; view = v
        v.gives(3)?.let { s -> // (No windows of its own, no menus, nothing of the browser around the page.)
            for (i in intArrayOf(6, 8, 10, 12, 14, 16, 18, 20)) s.com(i, 0)
            s.with("fdb5ab74af33485484f00a631deb5eba") { it.com(24, 0) }; s.with("cb56846c41684d53b04f03b6d6796ff2") { it.com(26, 0); it.com(28, 0) }; s.with("183e70521d0343a0ab9998e043b66b39") { it.com(30, 0) }; s.with("11cb3acd9bc843b883bff40753714f87") { it.com(32, 0) }; s.free() }
        c.with("c979903ed4ca422892eb47ee3fa96eab") { it.com(27, 0x000000FF) } // (black until there is a picture)
        view8 = v.face("e96327306e1e43abb7b87b2c9e62e094")?.also { held += it; it.com(84, if (muted) 1 else 0) }
        on(v, 7, "9adbe429f36d432b9ddcf8881fbd76e3") { _, a -> a ?: return@on; val to = a.text(3).orEmpty()
            if (to.startsWith("http://", true)) { a.com(8, 1); WebRules.tidy(to)?.takeIf(ears::mayGo)?.let { u -> WebThread.post { if (!gone) v.com(5, WString(u)) } } }
            else if (to != "about:blank" && !ears.mayGo(to)) a.com(8, 1) else screen { ears.begun() } }
        on(v, 17, "9adbe429f36d432b9ddcf8881fbd76e3") { _, a -> val to = a?.text(3).orEmpty().lowercase(); if (!(to.startsWith("https://") || to.startsWith("about:") || to.startsWith("blob:https://") || to.startsWith("data:"))) a?.com(8, 1) }
        on(v, 15, "d33a35bf1c494f9893ab006e0533fe1c") { _, a -> a ?: return@on; val fine = a.number(3) != 0; val why = a.number(4); var code = 0; a.with("fdf8b738ee1e4db2a3298d7d7b74d792") { code = it.number(6) }
            screen { if (code >= 400) ears.failed(R.string.web_page_error, code) else if (fine) ears.done() else when (why) { in 1..5 -> ears.failed(R.string.web_not_safe); 9, 14 -> Unit; else -> ears.failed(R.string.web_not_reached) } } }
        on(v, 44, "d4c185fec81c498997af2d3fa7ab5651") { _, a -> a?.com(6, 1) }
        // (Everything a page may ask for is refused; only playing without a press is what it is here for.)
        on(v, 23, "15e1c6a3c72a4df391d7d097fbec6bfd") { _, a -> a?.com(7, if (a.number(4) == 9) 1 else 2) }
        on(v, 25, "79e0aea4990b42d9aa1d0fcc2e5bc7f1") { _, a -> when (a?.number(3)) { 0 -> { WebView2.lost(); screen { ears.failed(R.string.web_crashed) } }; 1 -> screen { ears.failed(R.string.web_crashed) }; else -> Unit } }
        v.with("20d02d596df242dcbd06f98a694b1302") { on(it, 75, "efedc989c39641ca83f707f845a55724") { _, a -> a?.com(5, 1); a?.com(9, 1) } }
        v.with("7a62601728be49b2b8653ba2b3522d90") { on(it, 117, "74f712e0816543a9a13f0cce597e75df") { _, a -> a?.com(7, 1) } }
        // (No sign-in window and no choosing of screens over the app.)
        v.with("b16905646f5a49838e4831d1143fecdb") { on(it, 97, "58b4d6c218d4497eb39b9a96533fa278") { _, a -> a?.com(7, 1) } }
        v.with("00fbe33b8c07517caa230ddd4b5f6fa0") { on(it, 133, "e24ff05a1db559d989f33c864268db4a") { _, a -> a?.com(4, 1); a?.com(6, 1) } }
        on(v, 52, "e45d98b1afef45be8baf6c7728867f73") { _, _ -> val f = v.number(54) != 0; screen { full = f } }
        on(c, 19, "b29c7e28fa7941a88e4465811c76dcb2") { _, a -> a ?: return@on; val down = a.number(3).let { it == 0 || it == 2 }; val key = a.number(4); if (key == 27 || key == 122) { a.com(8, 1); if (down) screen { WebStage.key?.invoke(key) } } }
        // (A frame the website doesn't give is only of interest when the list names the player's frame.)
        if ("\"frame\":\"/" in script) v.with("9e8f0cf8e6704b5eb2bc73e061e3184c") { on(it, 61, "7de9898a24f540c3a2ded4f458e69828") { _, a -> a ?: return@on; val r = a.gives(4) ?: return@on; val code = r.number(4); r.free(); if (code >= 400) { val q = a.gives(3) ?: return@on; val u = q.text(3); q.free(); u?.let { x -> runCatching { java.net.URI(x).rawPath }.getOrNull() }?.let { p -> screen { ears.frameRefused(p, code) } } } } }
        if (sample != null || WebPlayer.testPages != null) answers(v, e)
        c.com(4, 1); placed?.let { put(it) }
        // Into every frame before its own scripts begin; then the page.
        val said = Told("b99369f39b1147b5bc6f8e7895fcea17") { _, _ -> if (!gone) { v.com(5, WString(url)); val l = later.toList(); later.clear(); l.forEach { it() } } }
        v.com(27, WString(script), said.me); said.handed()
    }

    /** The app's own test film, and the tests' made-up pages: nothing of them goes online. */
    private fun answers(v: Pointer, e: Pointer) {
        val both = v.face("db75dfc7a8574632a3986969dde26c0a")?.let { f -> f.com(123, WString("*"), 0, -1).also { f.free() } }; if (both != 0) { Diag.log("tv", "web player: asks of frames can't be answered (${both?.let(Integer::toHexString)})"); v.com(57, WString("*"), 0) }
        on(v, 55, "ab00b74c15f1464680e8e76341d25d71") { _, a -> a ?: return@on; val q = a.gives(3) ?: return@on; val u = q.text(3).orEmpty(); q.free()
            val x = sample?.let { s -> if (u == WebPlayer.SAMPLE) WebPlayer.Companion.Answer(s) else WebPlayer.Companion.Answer(ByteArray(0), "text/plain") } ?: WebPlayer.testPages?.invoke(u) ?: WebPlayer.Companion.Answer(ByteArray(0))
            val m = Memory(x.body.size.coerceAtLeast(1).toLong()).apply { write(0, x.body, 0, x.body.size) }; val stream = Function.getFunction("shlwapi", "SHCreateMemStream").invokePointer(arrayOf<Any?>(m, x.body.size))
            val r = e.gives(4, stream, x.code, WString(if (x.code == 200) "OK" else "No"), WString("Content-Type: ${x.type}\r\nAccess-Control-Allow-Origin: *")); stream?.free(); if (r != null) { a.com(5, r); r.free() } }
    }

    override fun ask(js: String, then: (String?) -> Unit) = WebThread.post { val v = view; if (!gone && v != null) { val t = Told("49511172cc674bca9923137112f4c4cc") { code, r -> val s = if (Pointer.nativeValue(code) == 0L) r?.getWideString(0) else null; screen { then(s) } }; v.com(29, WString(js), t.me); t.handed() } else if (!gone) screen { then(null) } }
    override fun mute(on: Boolean) { WebThread.post { muted = on; if (!gone) view8?.com(84, if (on) 1 else 0) } }
    override fun clean(on: Boolean, byItself: Boolean) { isClean = on; WebStage.apply(); WebThread.post { host?.let { Win.press(it, !on) } }; soon { if (!on && !byItself) controller?.com(12, 0) }; if (on) WebStage.keysBack() }
    override fun leaveFull(): Boolean = full.also { if (it) { full = false; ask("document.exitFullscreen()") } }
    internal fun tell(): String { val h = host ?: return "none"; return Win.tell(h) + " inside " + inside + " zoom " + zoom }
    override fun close() {
        if (gone) return; gone = true; WebStage.over(this)
        WebThread.post { later.clear(); runCatching { controller?.com(24) }; held.forEach { it.free() }; view?.free(); controller?.free(); view8 = null; view = null; controller = null; host?.let(Win::destroy); host = null }
    }

    /** Where it stands: [window] null: nowhere; [box] its place, [page] the page's place in it, [seen] what of it isn't hidden by the page around it, [holes] what lies on it. */
    internal class Spot(val window: Pointer?, val box: IntArray, val page: IntArray, val holes: List<IntArray>, /** below 1: a page of ordinary width, drawn smaller */ val zoom: Double = 1.0)
    private var placed: Spot? = null; private var zoom = 1.0; private var inside: Pointer? = null
    /** (On the web thread.) */
    internal fun put(s: Spot) {
        val h = host ?: return; if (gone) return; placed = s
        if (s.window == null) { drawnIn = null }
        if (s.window == null) { if (inside != null) { Win.into(h, null); inside = null } else Win.hide(h); return }
        if (inside == null || Pointer.nativeValue(inside) != Pointer.nativeValue(s.window)) { Win.into(h, s.window); inside = s.window }
        val moved = drawnIn == null || Pointer.nativeValue(drawnIn) != Pointer.nativeValue(s.window)
        val b = s.box; Win.cut(h, b[2], b[3], s.holes); Win.place(h, b[0], b[1], b[2], b[3])
        controller?.let { c -> val r = Memory(16); for (i in 0..3) r.setInt(i * 4L, s.page[i]); if (zoom != s.zoom) { zoom = s.zoom; c.com(8, zoom) }; c.com(6, r); c.com(23); if (moved) { drawnIn = s.window; again = 2 } }
    }
    private var dead = false; private var drawnIn: Pointer? = null; private var again = 0
    /** (On the web thread, now and then.) It stands where it should; and in another window the browser is made to draw anew, which it sometimes forgets. */
    internal fun right() {
        val h = host ?: return; val s = placed ?: return; val c = controller ?: return; if (gone || s.window == null) return
        if (!Win.exists(h)) { if (!dead) { dead = true; Diag.log("tv", "web player: its window is gone"); screen { ears.lost() } }; return }
        if (!Win.standsIn(h, s.window)) { Diag.log("tv", "web player: put back in its window"); inside = null; put(s); return }
        if (again > 0) { again--; val r = Memory(16); for (i in 0..3) r.setInt(i * 4L, s.page[i]); r.setInt(12, s.page[3] + 1); c.com(6, r); r.setInt(12, s.page[3]); c.com(6, r); c.com(23) }
    }
}

/** The window everything here is in (the main one, the full screen, the small one). */
val LocalOwnWindow = staticCompositionLocalOf<java.awt.Window?> { null }

/** Where in the app's windows the page is shown, and what lies on it. On the screen's thread. */
object WebStage {
    private class Place(val window: java.awt.Window) { var x = 0; var y = 0; var w = 0; var h = 0; var clip = intArrayOf(0, 0, 0, 0); var there = false; var at: LayoutCoordinates? = null }
    private class Hole(val window: java.awt.Window, var r: IntArray)
    private val places = ArrayList<Place>(); private val holes = LinkedHashMap<Any, Hole>(); private var pane: WinPane? = null; private var due = false
    /** Esc and F11 while the keys are with the page. */
    var key: ((Int) -> Unit)? = null

    /** Now and then looked at anew: Windows and the page of the app don't tell every change, and a black picture must never stay. */
    private val look = javax.swing.Timer(700) { val p = pane; if (p != null) { for (a in places) a.at?.takeIf { it.isAttached }?.let { a.read(it) }; now(); WebThread.post { p.right() } } }
    private fun Place.read(c: LayoutCoordinates) { val p = c.positionInWindow(); x = p.x.roundToInt(); y = p.y.roundToInt(); w = c.size.width; h = c.size.height; clip = edges(c) }
    internal fun show(p: WinPane) { pane = p; listen; apply(); look.start() }
    internal fun over(p: WinPane) { if (pane === p) { pane = null; look.stop() } }
    /** Many changes of one moment are one. */
    fun apply() { if (due) return; due = true; EventQueue.invokeLater { due = false; now() } }

    private fun spot(p: WinPane): WinPane.Spot {
        val a = places.lastOrNull { it.there && it.w > 1 && it.h > 1 && it.window.isShowing }; val hwnd = a?.let { runCatching { Native.getWindowPointer(it.window) }.getOrNull() }
        if (a == null || hwnd == null) return WinPane.Spot(null, intArrayOf(0, 0, 0, 0), intArrayOf(0, 0, 0, 0), emptyList())
        val scale = a.window.graphicsConfiguration.defaultTransform.scaleY; val g = PictureGeometry(a.w, a.h, (240 * scale).roundToInt(), p.isClean)
        val x = a.x + g.left; val y = a.y + g.top; val c = a.clip; val out = ArrayList<IntArray>()
        // What the page around it hides (it was scrolled away), and what lies on it.
        if (c[0] > x) out += intArrayOf(0, 0, c[0] - x, g.height); if (c[2] < x + g.width) out += intArrayOf(c[2] - x, 0, g.width, g.height); if (c[1] > y) out += intArrayOf(0, 0, g.width, c[1] - y); if (c[3] < y + g.height) out += intArrayOf(0, c[3] - y, g.width, g.height)
        for (h in holes.values) if (h.window === a.window && h.r[2] > x && h.r[0] < x + g.width && h.r[3] > y && h.r[1] < y + g.height) out += intArrayOf(h.r[0] - x, h.r[1] - y, h.r[2] - x, h.r[3] - y, h.r[4])
        return WinPane.Spot(hwnd, intArrayOf(x, y, g.width, g.height), intArrayOf(0, g.pageTop - g.top, g.width, g.pageTop - g.top + g.pageHeight), out, (g.width / scale / PAGE_WIDTH).coerceIn(.2, 1.0))
    }
    private var last = ""
    private fun now() { val p = pane ?: return; val s = spot(p); val sign = "${System.identityHashCode(p)} ${Pointer.nativeValue(s.window)} ${s.box.toList()} ${s.page.toList()} ${s.holes.map { it.toList() }}"; if (sign == last) return; last = sign; WebThread.post { p.put(s) } }
    /**
     * Beside a window of its own that comes and goes (the small one, the full screen): called AFTER its Window(), so that the picture is
     * taken out before that window is closed. Windows ends everything that stands in a window together with it.
     */
    @Composable
    fun Leaves(window: () -> java.awt.Window?) = DisposableEffect(Unit) { onDispose { val w = window(); if (w != null && places.removeAll { it.window === w }) atOnce() } }
    /** For the tests: where it is thought to be, and where it really is. */
    fun tell(): String { val p = pane ?: return "no page"; return "places ${places.map { "${it.window.javaClass.simpleName}@${System.identityHashCode(it.window) % 1000} there=${it.there} showing=${it.window.isShowing} ${it.x},${it.y} ${it.w}x${it.h} clip ${it.clip.toList()}" }} holes ${holes.values.map { it.r.toList() }} last $last real ${p.tell()}" }
    /** (Before a window goes away: what stands in it would go with it.) */
    private fun atOnce() { val p = pane ?: return; val s = spot(p); last = ""; val done = CountDownLatch(1); WebThread.post { try { p.put(s) } finally { done.countDown() } }; done.await(2, TimeUnit.SECONDS) }

    /** The picture's place in a page of the app. */
    @Composable
    fun place(): Modifier {
        val w = LocalOwnWindow.current ?: return Modifier; val a = remember(w) { Place(w) }
        DisposableEffect(a) {
            // (A window that comes back says nothing about places that are as they were.)
            val seen = object : java.awt.event.ComponentAdapter() { override fun componentShown(e: java.awt.event.ComponentEvent?) = apply(); override fun componentHidden(e: java.awt.event.ComponentEvent?) = apply() }
            w.addComponentListener(seen); places += a; apply(); onDispose { w.removeComponentListener(seen); places -= a; atOnce() }
        }
        return Modifier.onGloballyPositioned { c -> val p = c.positionInWindow(); a.x = p.x.roundToInt(); a.y = p.y.roundToInt(); a.w = c.size.width; a.h = c.size.height; a.clip = edges(c); a.there = true; a.at = c; apply() }
    }
    private fun edges(c: LayoutCoordinates): IntArray = c.boundsInWindow().let { intArrayOf(it.left.roundToInt(), it.top.roundToInt(), it.right.roundToInt(), it.bottom.roundToInt()) }

    /** Something that lies on the picture: there the picture is left out. */
    fun hole(m: Modifier, corner: androidx.compose.ui.unit.Dp): Modifier = m.composed {
        val w = LocalOwnWindow.current ?: return@composed Modifier; val me = remember { Any() }; val round = with(androidx.compose.ui.platform.LocalDensity.current) { corner.toPx().roundToInt() }
        DisposableEffect(me) { onDispose { holes -= me; apply() } }
        Modifier.onGloballyPositioned { c -> val r = edges(c) + round; val was = holes[me]; if (r[2] <= r[0] || r[3] <= r[1]) { if (was != null) { holes -= me; apply() } } else if (was == null || !was.r.contentEquals(r)) { holes[me] = Hole(w, r); apply() } }
    }

    // ------------------------------------------------------------ mouse and keys
    private fun canvas(w: java.awt.Container): java.awt.Component? { for (c in w.components) { if (c is java.awt.Canvas) return c; if (c is java.awt.Container) canvas(c)?.let { return it } }; return null }
    /** The mouse goes through the picture to the window below it; from there it is handed to the app's page as if nothing were between. */
    private val listen: Unit by lazy { Toolkit.getDefaultToolkit().addAWTEventListener({ e -> if (e is MouseEvent && e.source is androidx.compose.ui.awt.ComposeWindow && pane?.isClean == true) passOn(e) }, AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_MOTION_EVENT_MASK or AWTEvent.MOUSE_WHEEL_EVENT_MASK) }
    private fun passOn(e: MouseEvent) {
        val w = e.source as java.awt.Window; if (places.none { it.window === w }) return; val to = canvas(w) ?: return; val p = javax.swing.SwingUtilities.convertPoint(w, e.point, to); if (e.id != MouseEvent.MOUSE_DRAGGED && e.id != MouseEvent.MOUSE_RELEASED && e.id != MouseEvent.MOUSE_EXITED && !to.contains(p)) return
        e.consume()
        to.dispatchEvent(if (e is MouseWheelEvent) MouseWheelEvent(to, e.id, e.`when`, e.modifiersEx, p.x, p.y, e.xOnScreen, e.yOnScreen, e.clickCount, e.isPopupTrigger, e.scrollType, e.scrollAmount, e.wheelRotation, e.preciseWheelRotation) else MouseEvent(to, e.id, e.`when`, e.modifiersEx, p.x, p.y, e.xOnScreen, e.yOnScreen, e.clickCount, e.isPopupTrigger, e.button))
    }
    internal fun keysBack() = EventQueue.invokeLater { places.lastOrNull { it.there }?.window?.let { w -> w.toFront(); w.requestFocus(); (w.mostRecentFocusOwner ?: canvas(w))?.requestFocus() } }
}
