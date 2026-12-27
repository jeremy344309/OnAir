package com.israeliradio.app.viz

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
import com.israeliradio.app.Diag

/**
 * Draws every moving picture that needs the graphics chip, on one thread with one context. A picture
 * is a [Canvas3D]; it is drawn only while it is wanted. Thirty seconds after the last one everything is freed.
 */
internal object Painter {
    /** A picture on the screen. Made and changed on any thread, drawn on the painter's. */
    class Canvas3D(val texture: SurfaceTexture, @Volatile var w: Int, @Volatile var h: Int, val make: (Stage) -> Scene, val source: VizSource, /** the most pixels, and pictures a second */ val pixels: Int, val rate: Int, val onFail: (String) -> Unit) {
        @Volatile var cover = Cover(null); @Volatile var moving = true
        /** The song that plays, and what is written in its pictures. */ @Volatile var song = SongTraits(); @Volatile var writing: Writing? = null; internal var pace = rate
        /** Draw once more although nothing moves: another cover or size. */ @Volatile var dirty = false
        /** Its first picture is there. */ @Volatile var begun = false
        /** The app was away: its surface may have another size by now. */ @Volatile var renew = false
        internal var surface: EGLSurface? = null; internal var scene: Scene? = null; internal var hearing: Hearing? = null; internal var last = 0L; internal var due = 0L; internal var drawn = 0
        /** 1: as large as allowed; smaller when the chip can't keep up. */
        internal var scale = maxOf(usual, .7); internal var slow = 0; internal var good = 0; internal var sizeW = 0; internal var sizeH = 0; internal var spent = 0L
        internal val wanted get() = moving || dirty || drawn == 0
        internal val average get() = if (drawn == 0) 0.0 else spent / drawn / 1e6
    }

    private var thread: HandlerThread? = null; private var handler: Handler? = null
    private val shown = ArrayList<Canvas3D>()
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY; private var context: EGLContext = EGL14.EGL_NO_CONTEXT; private var config: EGLConfig? = null; private var idle: EGLSurface = EGL14.EGL_NO_SURFACE; private var stage: Stage? = null
    private var ticking = false
    /** How large this device could draw the last one: the next one starts there and doesn't have to find out again. */
    @Volatile private var usual = 1.0
    /** How long one picture took lately, for the report. */
    @Volatile var lately = ""; private set

    @Synchronized private fun hands(): Handler = handler ?: HandlerThread("viz", android.os.Process.THREAD_PRIORITY_DISPLAY).let { t -> t.start(); thread = t; Handler(t.looper).also { handler = it } }

    fun add(c: Canvas3D) { hands().post { hands().removeCallbacks(rest); shown += c; tick() } }
    fun wake() { hands().post { tick() } }
    /** Nothing draws on it from now on; its surface is given back here, so nobody has to wait. */
    fun remove(c: Canvas3D) { c.moving = false; hands().post { try { drop(c) } finally { runCatching { c.texture.release() } } } }

    private fun drop(c: Canvas3D) { shown -= c; if (c.drawn > 0) { lately = "${c.scene?.javaClass?.simpleName} ${c.sizeW}×${c.sizeH}, ${"%.1f".format(java.util.Locale.ROOT, c.average)} ms a picture"; Diag.log("viz", lately) }; if (display != EGL14.EGL_NO_DISPLAY) { EGL14.eglMakeCurrent(display, idle, idle, context); c.scene?.close(); c.surface?.let { EGL14.eglDestroySurface(display, it) } }; c.surface = null; c.scene = null; if (shown.isEmpty()) hands().postDelayed(rest, 30_000) }
    private val rest = Runnable { if (shown.isEmpty()) free() }

    private fun choose(samples: Int): EGLConfig? {
        val out = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_DEPTH_SIZE, if (samples < 0) 16 else 24, EGL14.EGL_SAMPLE_BUFFERS, if (samples > 1) 1 else 0, EGL14.EGL_SAMPLES, maxOf(0, samples), EGL14.EGL_NONE), 0, out, 0, 1, n, 0)
        return out[0].takeIf { n[0] > 0 }
    }
    private fun open() {
        if (stage != null) return
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY); val v = IntArray(2); check(EGL14.eglInitialize(display, v, 0, v, 1)) { "no display" }
        config = choose(4) ?: choose(2) ?: choose(0) ?: choose(-1) ?: error("no way to draw")
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0); check(context != EGL14.EGL_NO_CONTEXT) { "no context" }
        idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0); check(EGL14.eglMakeCurrent(display, idle, idle, context)) { "context unusable" }
        val range = IntArray(2); val fine = IntArray(1); android.opengl.GLES20.glGetShaderPrecisionFormat(android.opengl.GLES20.GL_FRAGMENT_SHADER, android.opengl.GLES20.GL_HIGH_FLOAT, range, 0, fine, 0); check(fine[0] >= 16) { "the chip counts too coarsely" }
        stage = Stage(AndroidGl())
    }
    private fun free() {
        stage = null; for (c in shown) { c.surface?.let { EGL14.eglDestroySurface(display, it) }; c.surface = null; c.scene = null; c.dirty = true }
        if (display != EGL14.EGL_NO_DISPLAY) { EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); if (idle != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, idle); if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context); EGL14.eglReleaseThread() }
        context = EGL14.EGL_NO_CONTEXT; idle = EGL14.EGL_NO_SURFACE; display = EGL14.EGL_NO_DISPLAY
    }

    private fun tick() { if (!ticking && shown.any { it.wanted }) { ticking = true; Choreographer.getInstance().postFrameCallback(frame) } }
    private val frame = Choreographer.FrameCallback { now ->
        ticking = false; if (now < pause) { tick(); return@FrameCallback }
        val began = System.nanoTime()
        for (c in (if (shown.size > 1) shown.sortedBy { it.last } else shown.toList())) if (c.wanted && now >= c.due && (shown.size == 1 || System.nanoTime() - began < 14_000_000L)) try { paint(c, now) } catch (e: Throwable) { Diag.log("viz", "stopped: ${e.message}"); shown -= c; c.surface?.let { s -> runCatching { EGL14.eglMakeCurrent(display, idle, idle, context); EGL14.eglDestroySurface(display, s) } }; c.surface = null; c.scene = null; if (context == EGL14.EGL_NO_CONTEXT || EGL14.eglGetError() == EGL14.EGL_CONTEXT_LOST) free(); c.onFail(e.message ?: e.javaClass.simpleName) }
        // On a weak chip several pictures at once could take all of it: then it rests as long as it drew, so that everything else gets its turn.
        val took = System.nanoTime() - began; pause = if (took > 14_000_000L) System.nanoTime() + minOf(took, 400_000_000L) else 0
        tick()
    }
    private var pause = 0L

    private fun paint(c: Canvas3D, now: Long) {
        open(); val stage = stage!!; c.dirty = false; if (c.renew) { c.renew = false; c.sizeW = 0 }
        val s = c.surface ?: EGL14.eglCreateWindowSurface(display, config, c.texture, intArrayOf(EGL14.EGL_NONE), 0).also { check(it != null && it != EGL14.EGL_NO_SURFACE) { "no surface" }; c.surface = it }
        // The picture inside is only as large as needed; the screen stretches it.
        val k = minOf(1.0, kotlin.math.sqrt(c.pixels.toDouble() / (c.w.toDouble() * c.h).coerceAtLeast(1.0))) * c.scale; val w = (c.w * k).toInt().coerceAtLeast(16); val h = (c.h * k).toInt().coerceAtLeast(16)
        if (w != c.sizeW || h != c.sizeH) { c.sizeW = w; c.sizeH = h; c.texture.setDefaultBufferSize(w, h); EGL14.eglMakeCurrent(display, idle, idle, context); EGL14.eglDestroySurface(display, s); c.surface = null; return paint(c, now) }
        if (!EGL14.eglMakeCurrent(display, s, s, context)) { if (EGL14.eglGetError() == EGL14.EGL_CONTEXT_LOST) { free(); return }; error("surface unusable") }
        val scene = c.scene ?: c.make(stage).also { c.scene = it }; val ear = c.hearing ?: Hearing(c.source, scene.wants).also { c.hearing = it }
        val began = System.nanoTime(); val dt = if (c.last == 0L || now - c.last > 500_000_000L) 1f / 60 else (now - c.last) / 1e9f; c.last = now; c.due = now + 1_000_000_000L / c.pace - 3_000_000L
        ear.song = c.song; stage.writing = c.writing; ear.settle = !c.moving; ear.next(dt); scene.draw(w, h, ear, c.cover)
        // (Waits until it is really drawn: only then is it known how hard the chip has to work.)
        android.opengl.GLES20.glFinish()
        c.begun = true; if (!EGL14.eglSwapBuffers(display, s)) { if (EGL14.eglGetError() == EGL14.EGL_CONTEXT_LOST) free(); return }
        c.drawn++; val took = System.nanoTime() - began; c.spent += took
        // Can't it keep up for a second: fewer pictures a second, then a smaller one. Ten good seconds: a little more again.
        val late = dt > 1.6f / c.pace || took > 900_000_000L / c.pace; if (late) { c.slow += if (took > 3_000_000_000L / c.pace) 12 else 1; c.good = 0 } else { c.good++; if (c.good > c.pace / 2) c.slow = 0 }
        if (c.slow > c.pace && c.pace > 30) { c.pace = 30; c.slow = 0; c.good = 0; Diag.log("viz", "${c.scene?.javaClass?.simpleName}: 30 pictures a second here") }
        else if (c.slow > c.pace && c.scale > .5) { c.scale = maxOf(.5, c.scale * .85); c.slow = 0; if (shown.size == 1) usual = c.scale }
        else if (c.good > c.pace * 10) { c.good = 0; if (c.scale < 1) { c.scale = minOf(1.0, c.scale * 1.12); if (shown.size == 1) usual = c.scale } else if (c.pace < c.rate && took < 9_000_000L) c.pace = c.rate }
    }
}
