package com.israeliradio.app.web

import com.israeliradio.app.Diag
import com.israeliradio.app.win.Windows
import com.sun.jna.Callback
import com.sun.jna.CallbackReference
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.PointerByReference
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/*
 * Microsoft's WebView2: the browser that is part of Windows 11 and of nearly every Windows 10, as one picture inside OnAir's own
 * window. There is no Java library of Microsoft's for it, so the few calls that are needed are made here directly (by the order of
 * the functions in WebView2.h, which never changes for an interface that was published). WebView2Loader.dll lies beside the app.
 */

/** Calls function number [i] of a Windows object. */
internal fun Pointer.com(i: Int, vararg a: Any?): Int = Function.getFunction(getPointer(0).getPointer(i * 8L)).invokeInt(arrayOf(this, *a))
internal fun Pointer.free() { runCatching { com(2) } }
/** Another face of the same object; null: this Windows doesn't have it. (To be freed.) */
internal fun Pointer.face(id: String): Pointer? { val r = PointerByReference(); return if (com(0, guid(id), r) == 0) r.value else null }
/** An object that function [i] hands out. (To be freed.) */
internal fun Pointer.gives(i: Int, vararg a: Any?): Pointer? { val r = PointerByReference(); return if (com(i, *a, r) == 0) r.value else null }
internal fun Pointer.text(i: Int): String? { val r = PointerByReference(); if (com(i, r) != 0) return null; val p = r.value ?: return null; return p.getWideString(0).also { Ole32.INSTANCE.CoTaskMemFree(p) } }
internal fun Pointer.number(i: Int): Int { val m = Memory(8); m.clear(); return if (com(i, m) == 0) m.getInt(0) else 0 }
private val guids = ConcurrentHashMap<String, Memory>()
/** "76eceacb04624d94ac83423a6793775e" as Windows keeps it. */
internal fun guid(s: String): Memory = guids.getOrPut(s) { val b = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray(); Memory(16).apply { setInt(0, java.nio.ByteBuffer.wrap(b, 0, 4).int); setShort(4, java.nio.ByteBuffer.wrap(b, 4, 2).short); setShort(6, java.nio.ByteBuffer.wrap(b, 6, 2).short); write(8, b, 8, 8) } }

/** What Windows calls when something happened: a little object of our own with one function. It lives as long as Windows holds it. */
internal class Told(private val id: String, private val f: (Pointer?, Pointer?) -> Unit) {
    fun interface Ask : Callback { fun call(me: Pointer, id: Pointer, out: Pointer): Int }
    fun interface Count : Callback { fun call(me: Pointer): Int }
    fun interface Event : Callback { fun call(me: Pointer, a: Pointer?, b: Pointer?): Int }
    private val n = AtomicInteger(1)
    private val ask = Ask { me, i, out -> val b = i.getByteArray(0, 16); if (b.contentEquals(UNKNOWN) || b.contentEquals(guid(id).getByteArray(0, 16))) { n.incrementAndGet(); out.setPointer(0, me); 0 } else { out.setPointer(0, null); 0x80004002.toInt() } }
    private val more = Count { n.incrementAndGet() }
    private val less = Count { n.decrementAndGet().also { if (it == 0) alive.remove(this) } }
    private val event = Event { _, a, b -> try { f(a, b) } catch (e: Throwable) { Diag.log("tv", "web player: ${e.javaClass.simpleName}") }; 0 }
    private val table = Memory(32).apply { setPointer(0, CallbackReference.getFunctionPointer(ask)); setPointer(8, CallbackReference.getFunctionPointer(more)); setPointer(16, CallbackReference.getFunctionPointer(less)); setPointer(24, CallbackReference.getFunctionPointer(event)) }
    val me = Memory(8).apply { setPointer(0, table) }
    init { alive[this] = true }
    /** Ours isn't needed any more: from now on only Windows holds it. */
    fun handed() { less.call(me) }
    companion object { private val alive = ConcurrentHashMap<Told, Boolean>(); private val UNKNOWN = guid("0000000000000000c000000000000046").getByteArray(0, 16) }
}

/** The thread the browser lives on: it does nothing but pass Windows' messages on and what is put into its queue. */
internal object WebThread {
    private val todo = ConcurrentLinkedQueue<() -> Unit>(); @Volatile private var id = 0; private val up = CountDownLatch(1)
    private val thread by lazy { Thread({ run() }, "web").apply { isDaemon = true; start() } }
    fun post(f: () -> Unit) { thread; todo += f; up.await(5, TimeUnit.SECONDS); wake() }
    private fun wake() { if (id != 0) Function.getFunction("user32", "PostThreadMessageW").invokeInt(arrayOf<Any?>(id, 0x8001, Pointer.NULL, Pointer.NULL)) }
    private fun run() {
        Ole32.INSTANCE.CoInitializeEx(null, 2); id = Kernel32.INSTANCE.GetCurrentThreadId()
        val m = WinUser.MSG(); val u = User32.INSTANCE; u.PeekMessage(m, null, 0, 0, 0)
        // (A reminder now and then: a message to the thread can be lost while Windows moves or resizes a window.)
        Function.getFunction("user32", "SetTimer").invokePointer(arrayOf<Any?>(Pointer.NULL, Pointer.NULL, 200, Pointer.NULL))
        up.countDown()
        while (true) {
            work(); val r = u.GetMessage(m, null, 0, 0); if (r == 0 || r == -1) break
            u.TranslateMessage(m); u.DispatchMessage(m)
        }
    }
    private fun work() { while (true) { val f = todo.poll() ?: return; try { f() } catch (e: Throwable) { Diag.log("tv", "web player: ${e.javaClass.simpleName}: ${e.message?.take(120)}") } } }
}

/** The browser itself. */
internal object WebView2 {
    private val loader: NativeLibrary? by lazy {
        if (!Windows.here) null else runCatching {
            val dir = System.getProperty("onair.native")?.let(::File) ?: File(System.getProperty("compose.application.resources.dir") ?: ".", "native")
            NativeLibrary.getInstance(File(dir, "WebView2Loader.dll").absolutePath)
        }.onFailure { Diag.log("tv", "web player's loader: ${it.javaClass.simpleName}") }.getOrNull()
    }
    /** "143.0.3650.66" of the browser on this computer; null: it has none. */
    fun version(): String? = loader?.let { l -> runCatching { val r = PointerByReference(); if (l.getFunction("GetAvailableCoreWebView2BrowserVersionString").invokeInt(arrayOf<Any?>(Pointer.NULL, r)) != 0) null else r.value?.let { p -> p.getWideString(0).also { Ole32.INSTANCE.CoTaskMemFree(p) } }?.ifEmpty { null } }.getOrNull() }

    /** Where the pages' cookies and files are kept: apart from everything else on this computer. */
    var folder: File = File(System.getenv("LOCALAPPDATA") ?: System.getProperty("java.io.tmpdir"), "${com.israeliradio.app.win.Own.NAME}/web")
    private var around: Pointer? = null; private val waiting = ArrayList<(Pointer?) -> Unit>(); private var starting = false

    /** (On the web thread.) */
    fun environment(then: (Pointer?) -> Unit) {
        around?.let { then(it); return }; val l = loader; if (l == null) { then(null); return }
        waiting += then; if (starting) return; starting = true
        // Played by the app's own buttons, so a page needn't be clicked first; pages in the background aren't slowed down (the window may be covered).
        Kernel32.INSTANCE.SetEnvironmentVariable("WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS", "--autoplay-policy=no-user-gesture-required --disable-features=msWebOOUI,msPdfOOUI,CalculateNativeWinOcclusion --disable-background-timer-throttling")
        fun done(p: Pointer?) { starting = false; around = p; val w = waiting.toList(); waiting.clear(); w.forEach { it(p) } }
        val h = Told("4e8a3389c9d84bd2b6b5124fee6cc14d") { code, env -> if (Pointer.nativeValue(code) != 0L || env == null) { Diag.log("tv", "web player: the browser doesn't start (${java.lang.Long.toHexString(Pointer.nativeValue(code))})"); done(null) } else { env.com(1); done(env) } }
        folder.mkdirs(); val r = l.getFunction("CreateCoreWebView2EnvironmentWithOptions").invokeInt(arrayOf<Any?>(Pointer.NULL, WString(folder.absolutePath), Pointer.NULL, h.me)); h.handed()
        if (r != 0) { Diag.log("tv", "web player: no browser (${Integer.toHexString(r)})"); done(null) }
    }
    private var spare: Pair<Pointer, Pointer>? = null
    /** The browser takes a moment to start (the very first time much longer): it is started when web channels are in sight, and rests when they aren't. */
    fun warm(on: Boolean) = WebThread.post { warmNow(on) }
    private var wanted = false; private var warming = false
    /** (On the web thread.) */
    internal fun warmNow(on: Boolean) {
        wanted = on
        if (!on) { cool(); return }
        if (spare != null || warming || version() == null) return; warming = true
        environment { e -> if (e == null) { warming = false; return@environment }; val h = Win.child()
            val made = Told("6c4819f3c9b742608127c9f5bde7f68c") { _, c -> warming = false
                if (c == null) Win.destroy(h) else { c.com(1); if (wanted && spare == null) { c.com(4, 0); spare = c to h } else { c.com(24); c.free(); Win.destroy(h) } } }
            val r = e.com(3, h, made.me); made.handed(); if (r != 0) { warming = false; Win.destroy(h) } }
    }
    private fun cool() { spare?.let { (c, h) -> runCatching { c.com(24) }; c.free(); Win.destroy(h) }; spare = null }
    /** The browser stopped as a whole: the next page starts a new one. */
    fun lost() { cool(); around?.free(); around = null }
}

/** The child window the page stands in, and what Windows can do with it. (On the web thread, but for [Holes].) */
internal object Win {
    private val u by lazy { NativeLibrary.getInstance("user32") }; private val g by lazy { NativeLibrary.getInstance("gdi32") }
    private fun f(n: String, vararg a: Any?) = u.getFunction(n).invokeInt(arrayOf(*a))
    private const val CLASS = "OnAirWeb"; private var known = false
    /** Outside every page, hidden, never seen: where the picture waits while no window shows it. */
    private val nowhere: Pointer by lazy { make(null) }
    private fun register() {
        if (known) return; known = true
        val c = WinUser.WNDCLASSEX(); c.lpszClassName = CLASS; c.hInstance = Kernel32.INSTANCE.GetModuleHandle(null)
        val name = Memory((CLASS.length + 1) * 2L).apply { setWideString(0, CLASS) }; val m = Memory(80); m.clear(); m.setInt(0, 80)
        m.setPointer(8, NativeLibrary.getInstance("user32").getGlobalVariableAddress("DefWindowProcW")); m.setPointer(24, Kernel32.INSTANCE.GetModuleHandle(null).pointer)
        m.setPointer(48, g.getFunction("GetStockObject").invokePointer(arrayOf<Any?>(4))); m.setPointer(64, name); keep = name
        u.getFunction("RegisterClassExW").invokeInt(arrayOf<Any?>(m))
    }
    private var keep: Any? = null
    private fun make(parent: Pointer?): Pointer { register(); val style = if (parent == null) 0x80000000.toInt() else 0x46000000 or 0x08000000 // (popup; or child, siblings and children cut out, not to be pressed)
        return u.getFunction("CreateWindowExW").invokePointer(arrayOf<Any?>(if (parent == null) 0x80 else 0, WString(CLASS), WString(""), style, 0, 0, 16, 16, parent ?: Pointer.NULL, Pointer.NULL, Kernel32.INSTANCE.GetModuleHandle(null).pointer, Pointer.NULL)) }
    fun child(): Pointer = make(nowhere)
    fun into(w: Pointer, parent: Pointer?) { if (parent == null) f("ShowWindow", w, 0); f("SetParent", w, parent ?: nowhere) }
    /** Over everything else in its window, at this place (dots, from the window's own corner). */
    fun place(w: Pointer, x: Int, y: Int, width: Int, height: Int) { f("SetWindowPos", w, Pointer.NULL, x, y, width, height, 0x0010 or 0x0040) }
    fun hide(w: Pointer) { f("ShowWindow", w, 0) }
    fun destroy(w: Pointer) { f("DestroyWindow", w) }
    /** Whether the mouse reaches the page. If not, it reaches the window below, as if the picture were painted on it. */
    fun press(w: Pointer, on: Boolean) { f("EnableWindow", w, if (on) 1 else 0) }
    /** What lies on the picture is left out of it, so that the app's own buttons are seen there. */
    fun cut(w: Pointer, width: Int, height: Int, holes: List<IntArray>) {
        if (holes.isEmpty()) { f("SetWindowRgn", w, Pointer.NULL, 1); return }
        fun rect(a: IntArray) = g.getFunction("CreateRectRgn").invokePointer(arrayOf<Any?>(a[0], a[1], a[2], a[3]))
        val all = rect(intArrayOf(0, 0, width, height))
        for (h in holes) { val round = minOf(h.getOrElse(4) { 0 } * 2, h[2] - h[0], h[3] - h[1]); val r = if (round < 4) rect(h) else g.getFunction("CreateRoundRectRgn").invokePointer(arrayOf<Any?>(h[0], h[1], h[2] + 1, h[3] + 1, round, round)); g.getFunction("CombineRgn").invokeInt(arrayOf<Any?>(all, all, r, 4)); g.getFunction("DeleteObject").invokeInt(arrayOf<Any?>(r)) }
        f("SetWindowRgn", w, all, 1)
    }
    fun exists(w: Pointer): Boolean = f("IsWindow", w) != 0
    fun standsIn(w: Pointer, p: Pointer): Boolean = f("IsWindowVisible", w) != 0 && Pointer.nativeValue(u.getFunction("GetParent").invokePointer(arrayOf<Any?>(w))) == Pointer.nativeValue(p)
    fun tell(w: Pointer): String { val m = Memory(16); f("GetWindowRect", w, m); val v = Memory(16); val reg = g.getFunction("CreateRectRgn").invokePointer(arrayOf<Any?>(0, 0, 0, 0)); val kind = f("GetWindowRgn", w, reg); g.getFunction("GetRgnBox").invokeInt(arrayOf<Any?>(reg, v)); g.getFunction("DeleteObject").invokeInt(arrayOf<Any?>(reg)); return "exists ${f("IsWindow", w)} visible ${f("IsWindowVisible", w)} parent ${u.getFunction("GetParent").invokePointer(arrayOf<Any?>(w))} rect ${(0..3).map { m.getInt(it * 4L) }} region $kind ${(0..3).map { v.getInt(it * 4L) }}" }
    fun focus(w: Pointer) { f("SetFocus", w) }
}

/** The version of this computer's browser for web channels; null: it has none. */
fun version2(): String? = WebView2.version()
/** Starts the browser before it is needed, or lets it rest. */
fun warmBrowser(on: Boolean) { if (Windows.here) WebView2.warm(on) }
/** Forgets what the web channels' pages stored on this computer: the browser is closed and its folder deleted. */
suspend fun clearWebData(c: android.content.Context): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    if (!Windows.here) return@withContext false
    WebThread.post { WebView2.warmNow(false); WebView2.lost() }
    // (Its processes need a moment to go.)
    for (i in 0 until 24) { kotlinx.coroutines.delay(500); if (!WebView2.folder.exists() || WebView2.folder.deleteRecursively()) return@withContext true }
    false
}
