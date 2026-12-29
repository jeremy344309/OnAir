package com.israeliradio.app.win

import com.israeliradio.app.Diag
import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Pixmap
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** The few calls of mpv's library (libmpv) that the TV needs. */
private interface LibMpv : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(h: Pointer): Int
    fun mpv_terminate_destroy(h: Pointer)
    fun mpv_set_option_string(h: Pointer, k: String, v: String): Int
    fun mpv_set_property_string(h: Pointer, k: String, v: String): Int
    fun mpv_get_property_string(h: Pointer, k: String): Pointer?
    fun mpv_command(h: Pointer, a: com.sun.jna.StringArray): Int
    fun mpv_free(p: Pointer)
    fun mpv_wait_event(h: Pointer, s: Double): Pointer
    fun mpv_wakeup(h: Pointer)
    fun mpv_error_string(e: Int): String?
    fun mpv_request_log_messages(h: Pointer, level: String): Int
    fun mpv_render_context_create(r: PointerByReference, h: Pointer, p: Pointer): Int
    fun mpv_render_context_set_update_callback(r: Pointer, c: Update?, x: Pointer?)
    fun mpv_render_context_update(r: Pointer): Long
    fun mpv_render_context_render(r: Pointer, p: Pointer): Int
    fun mpv_render_context_free(r: Pointer)
    interface Update : Callback { fun call(x: Pointer?) }
}

/** One picture of a channel, ready to be drawn. */
class Frame(val image: Image, val number: Long)

/** The TV's player: opens a link, shows its picture through [picture], says what happens through the callbacks (on its own threads). */
class Mpv(private val options: Map<String, String>) {
    @Volatile var onLoaded: () -> Unit = {}
    /** The end: null when the broadcast ended, else what was wrong. */
    @Volatile var onEnd: (String?) -> Unit = {}
    @Volatile var onRestart: () -> Unit = {}
    @Volatile var picture: (Frame?) -> Unit = {}
    /** How tall the picture is on the screen, in dots: nothing larger is worked out than can be seen. */
    @Volatile var seenHeight = 1080
    private val lib: LibMpv = library ?: throw IllegalStateException("the TV player's library can't be loaded: $missing")
    private val h: Pointer = lib.mpv_create() ?: throw IllegalStateException("no player")
    private var ctx: Pointer? = null; @Volatile private var over = false
    private val hands = Executors.newSingleThreadExecutor { r -> Thread(r, "tv-calls").apply { isDaemon = true } }
    private val due = Semaphore(0); private val update = object : LibMpv.Update { override fun call(x: Pointer?) { due.release() } }
    @Volatile var shown = 0L; private set
    @Volatile var renderMs = 0f; private set

    init {
        for ((k, v) in BASE + options) { val e = lib.mpv_set_option_string(h, k, v); if (e < 0) Diag.log("tv", "the player doesn't know $k") }
        val e = lib.mpv_initialize(h); check(e >= 0) { "the player doesn't start: ${lib.mpv_error_string(e)}" }; lib.mpv_request_log_messages(h, "error")
        val api = text("sw"); val p = params(1L to api); val r = PointerByReference(); val c = lib.mpv_render_context_create(r, h, p); check(c >= 0) { "no picture: ${lib.mpv_error_string(c)}" }; ctx = r.value
        lib.mpv_render_context_set_update_callback(r.value, update, null)
        Thread({ events() }, "tv-events").apply { isDaemon = true; start() }
    }
    private fun text(s: String) = Memory(s.length + 1L).apply { setString(0, s, "UTF-8") }
    /** (Pairs of a number and an address, ended by zeros, as the library wants them.) */
    private fun params(vararg a: Pair<Long, Pointer>): Memory { val m = Memory((a.size + 1) * 16L); m.clear(); a.forEachIndexed { i, (k, v) -> m.setInt(i * 16L, k.toInt()); m.setPointer(i * 16L + 8, v) }; return m }

    private fun events() {
        while (!over) {
            val e = lib.mpv_wait_event(h, 1.0); when (e.getInt(0)) {
                1 -> return
                2 -> { val d = e.getPointer(16); val who = d.getPointer(0)?.getString(0, "UTF-8").orEmpty(); val t = d.getPointer(16)?.getString(0, "UTF-8").orEmpty().trim(); lastError = "$who: ${Diag.clean(t)}".take(160) }
                7 -> { val d = e.getPointer(16); val why = d.getInt(0); if (why == 0) onEnd(null) else if (why == 4) onEnd(lib.mpv_error_string(d.getInt(4)) ?: "error") }
                8 -> { lastError = null; onLoaded() }
                17 -> later { sized(number("dwidth")?.toInt() ?: 0, number("dheight")?.toInt() ?: 0) }
                21 -> onRestart()
            }
        }
    }
    @Volatile var lastError: String? = null; private set

    /** Everything that asks the player something goes one after another, away from the screen's thread. */
    fun later(work: Mpv.() -> Unit) { if (!over) runCatching { hands.execute { if (!over) runCatching { work() }.onFailure { Diag.log("tv", "player: $it") } } } }
    fun command(vararg a: String): Int = lib.mpv_command(h, com.sun.jna.StringArray(a, "UTF-8"))
    fun set(k: String, v: String): Int = lib.mpv_set_property_string(h, k, v)
    operator fun get(k: String): String? { val p = lib.mpv_get_property_string(h, k) ?: return null; val s = p.getString(0, "UTF-8"); lib.mpv_free(p); return s }
    fun number(k: String): Double? = get(k)?.toDoubleOrNull()
    fun yes(k: String) = get(k) == "yes"

    // ------------------------------------------------------------ the picture
    /** Its size when it is shown right, and the size it is worked out in. */
    @Volatile private var w = 0; @Volatile private var ht = 0
    fun sized(width: Int, height: Int) { w = width; ht = height }
    private val painter = Thread({
        var room: Memory? = null; val size = Memory(8); val stride = Memory(8); val format = text("bgr0"); val wait = Memory(4).apply { setInt(0, 1) }; val old = ArrayDeque<Image>()
        while (!over) try {
            if (!due.tryAcquire(500, TimeUnit.MILLISECONDS)) continue; due.drainPermits(); val c = ctx ?: break
            if (lib.mpv_render_context_update(c) and 1L == 0L) continue
            // (Half the size when even that is more than the window shows.)
            val vw = w; val vh = ht; var k = 1; while (vh / (k + 1) >= seenHeight * 1.02 && k < 4) k++
            val x = if (vw > 0) (vw / k).coerceIn(16, 4096) else 64; val y = if (vh > 0) (vh / k).coerceIn(16, 2304) else 36; val row = (x * 4 + 63) / 64 * 64; val need = row.toLong() * y + 64
            if (room == null || room.size() < need) room = Memory(need); val at = room.share((64 - Pointer.nativeValue(room) % 64) % 64)
            size.setInt(0, x); size.setInt(4, y); stride.setLong(0, row.toLong()); val t = System.nanoTime()
            val p = params(17L to size, 18L to format, 19L to stride, 20L to at, 12L to wait); if (lib.mpv_render_context_render(c, p) < 0 || vw <= 0) continue
            val img = Image.makeFromPixmap(Pixmap.make(ImageInfo(x, y, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), Pointer.nativeValue(at), row)); renderMs = renderMs * .9f + (System.nanoTime() - t) / 1e7f
            shown++; picture(Frame(img, shown)); old.addLast(img)
            // (The last few may still be on their way to the screen.)
            while (old.size > 6) old.removeFirst().close()
        } catch (e: Throwable) { Diag.log("tv", "picture: $e"); Thread.sleep(100) }
        picture(null); ctx?.let { lib.mpv_render_context_free(it) }; ctx = null; gone.release()
    }, "tv-picture").apply { isDaemon = true; priority = 7 }
    private val gone = Semaphore(0)
    init { painter.start() }

    fun close() {
        if (over) return; onEnd = {}; onLoaded = {}; onRestart = {}
        Thread({ hands.shutdown(); runCatching { hands.awaitTermination(3, TimeUnit.SECONDS) }; over = true; due.release(); runCatching { gone.tryAcquire(3, TimeUnit.SECONDS) }; lib.mpv_wakeup(h); Thread.sleep(50); lib.mpv_terminate_destroy(h) }, "tv-close").apply { isDaemon = true; start() }
    }

    companion object {
        private var missing: String? = null
        private val library: LibMpv? by lazy {
            val dir = System.getProperty("onair.native") ?: File(System.getProperty("compose.application.resources.dir") ?: ".", "native").path
            for (n in listOf("libmpv-2.dll", "libmpv.so.2", "libmpv.so")) { val f = File(dir, n); if (f.exists()) try { return@lazy Native.load(f.absolutePath, LibMpv::class.java) } catch (e: Throwable) { missing = "${e.message}" } }
            runCatching { Native.load("mpv", LibMpv::class.java) }.onFailure { if (missing == null) missing = it.message }.getOrNull()
        }
        /** Everything a page of mpv's would show or do by itself is off: the app does it. */
        private val BASE = mapOf(
            "config" to "no", "terminal" to "no", "osc" to "no", "osd-level" to "0", "input-default-bindings" to "no", "input-vo-keyboard" to "no", "input-media-keys" to "no", "load-scripts" to "no", "ytdl" to "no", "idle" to "yes", "force-window" to "no",
            "vo" to "libmpv", "hwdec" to "auto-copy", "sws-fast" to "yes", "deinterlace" to "auto", "audio-client-name" to "OnAir", "audio-display" to "no", "sid" to "no", "sub-auto" to "no", "sub-create-cc-track" to "yes", "gapless-audio" to "no",
            "cache" to "yes", "demuxer-max-bytes" to "96MiB", "demuxer-max-back-bytes" to "4MiB", "demuxer-readahead-secs" to "30", "cache-pause-initial" to "yes", "cache-pause-wait" to "1.5", "network-timeout" to "15", "stream-lavf-o" to "reconnect=0", "demuxer-lavf-o" to "live_start_index=-3,http_persistent=1", "demuxer-lavf-probe-info" to "auto", "demuxer-lavf-analyzeduration" to "1.5",
        )
    }
}
