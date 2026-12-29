package com.israeliradio.app.viz

import com.israeliradio.app.Diag
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport

/**
 * The phone's painter for a computer: draws every moving picture that needs the graphics chip, on one thread, into memory;
 * the window shows the result like any other picture. Only while it is wanted. Thirty seconds after the last one everything is freed.
 */
internal object Painter {
    class Canvas3D(@Volatile var w: Int, @Volatile var h: Int, val make: (Stage) -> Scene, val source: VizSource, val pixels: Int, val rate: Int, /** a new picture, upside down; it stays good until two more have come */ val onPicture: (Image) -> Unit, val onFail: (String) -> Unit) {
        @Volatile var cover = Cover(null); @Volatile var moving = true; @Volatile var song = SongTraits(); @Volatile var writing: Writing? = null; internal var pace = rate; @Volatile var dirty = false; @Volatile var begun = false
        internal var scene: Scene? = null; internal var hearing: Hearing? = null; internal var last = 0L; internal var due = 0L; internal var drawn = 0; internal var scale = maxOf(usual, .7); internal var slow = 0; internal var good = 0; internal var sizeW = 0; internal var sizeH = 0; internal var spent = 0L
        internal val old = ArrayDeque<Pair<Bitmap, Image>>()
        internal val wanted get() = moving || dirty || drawn == 0
        internal val average get() = if (drawn == 0) 0.0 else spent / drawn / 1e6
    }
    private val jobs = LinkedBlockingQueue<() -> Unit>(); private var thread: Thread? = null; private val shown = ArrayList<Canvas3D>(); private var chip: Chip? = null; private var stage: Stage? = null
    @Volatile private var usual = 1.0
    @Volatile var lately = ""; private set

    @Synchronized private fun post(job: () -> Unit) { jobs += job; if (thread?.isAlive != true) thread = Thread(::run, "viz").apply { isDaemon = true; start() } }
    fun add(c: Canvas3D) = post { shown += c }
    fun wake() = post { }
    fun remove(c: Canvas3D) { c.moving = false; post { shown -= c; if (c.drawn > 0) { lately = "${c.scene?.javaClass?.simpleName} ${c.sizeW}×${c.sizeH}, ${"%.1f".format(java.util.Locale.ROOT, c.average)} ms a picture"; Diag.log("viz", lately) }; c.scene = null; c.old.forEach { it.second.close(); it.first.close() }; c.old.clear() } }

    private fun run() {
        var idle = System.nanoTime()
        while (true) {
            val busy = shown.any { it.wanted }; val job = if (busy) jobs.poll() else jobs.poll(5, TimeUnit.SECONDS); if (job != null) { job(); continue }
            if (shown.isNotEmpty()) idle = System.nanoTime(); if (!busy) { if (chip != null && System.nanoTime() - idle > 30_000_000_000L) free(); continue }
            val now = System.nanoTime(); val next = shown.filter { it.wanted }.minByOrNull { it.due } ?: continue; if (next.due > now) { LockSupport.parkNanos(minOf(next.due - now, 8_000_000L)); continue }
            try { paint(next, now) } catch (e: Throwable) { Diag.log("viz", "stopped: ${e.message?.take(200) ?: e} ${e.stackTrace.take(5).joinToString { it.fileName + ":" + it.lineNumber }}"); val lost = e.message == "the chip was reset"; free(); if (!lost || next.slow++ > 20) { shown -= next; next.onFail(e.message ?: e.toString()) } }
            // (Leaves the chip and the processor to others for as long as it drew, when it draws slowly.)
            val took = System.nanoTime() - now; if (took > 25_000_000L) LockSupport.parkNanos(minOf(took / 2, 100_000_000L))
        }
    }
    private fun free() { stage = null; for (c in shown) { c.scene = null; c.dirty = true }; runCatching { chip?.close() }; chip = null }
    private fun open(): Stage = stage ?: Chip.open().let { chip = it; Diag.log("viz", "drawn by ${it.name}"); Stage(AngleGl()).also { s -> stage = s } }

    private fun paint(c: Canvas3D, now: Long) {
        val stage = open(); val chip = chip!!; c.dirty = false; val k = minOf(1.0, kotlin.math.sqrt(c.pixels.toDouble() / (c.w.toDouble() * c.h).coerceAtLeast(1.0))) * c.scale; val w = (c.w * k).toInt().coerceAtLeast(16); val h = (c.h * k).toInt().coerceAtLeast(16); c.sizeW = w; c.sizeH = h
        chip.begin(w, h); val scene = c.scene ?: c.make(stage).also { c.scene = it }; val ear = c.hearing ?: Hearing(c.source, scene.wants).also { c.hearing = it }
        val began = System.nanoTime(); val dt = if (c.last == 0L || now - c.last > 500_000_000L) 1f / 60 else (now - c.last) / 1e9f; c.last = now; c.due = maxOf(c.due, now - 20_000_000L) + 1_000_000_000L / c.pace
        ear.song = c.song; stage.writing = c.writing; ear.settle = !c.moving; ear.next(dt); scene.draw(w, h, ear, c.cover)
        val b = Bitmap(); b.allocPixels(ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.OPAQUE)); chip.end(b.peekPixels()!!.addr); b.setImmutable(); val i = Image.makeFromBitmap(b)
        c.begun = true; c.onPicture(i); c.old.addLast(b to i); while (c.old.size > 4) c.old.removeFirst().let { it.second.close(); it.first.close() }
        c.drawn++; val took = System.nanoTime() - began; c.spent += took
        val late = dt > 1.6f / c.pace || took > 900_000_000L / c.pace; if (late) { c.slow += if (took > 3_000_000_000L / c.pace) 12 else 1; c.good = 0 } else { c.good++; if (c.good > c.pace / 2) c.slow = 0 }
        if (c.slow > c.pace && c.pace > 30) { c.pace = 30; c.slow = 0; c.good = 0; Diag.log("viz", "${c.scene?.javaClass?.simpleName}: 30 pictures a second here") }
        else if (c.slow > c.pace && c.scale > .5) { c.scale = maxOf(.5, c.scale * .85); c.slow = 0; if (shown.size == 1) usual = c.scale }
        else if (c.good > c.pace * 10) { c.good = 0; if (c.scale < 1) { c.scale = minOf(1.0, c.scale * 1.12); if (shown.size == 1) usual = c.scale } else if (c.pace < c.rate && took < 9_000_000L) c.pace = c.rate }
    }
}
