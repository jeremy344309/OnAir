package com.israeliradio.app.viz

import org.lwjgl.egl.EGL
import org.lwjgl.egl.EGL10
import org.lwjgl.egl.EGL14
import org.lwjgl.egl.EGL15
import org.lwjgl.opengles.GLES
import org.lwjgl.opengles.GLES20
import org.lwjgl.opengles.GLES30
import org.lwjgl.system.Configuration
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import java.io.File

/** The computer's graphics chip through ANGLE: OpenGL ES on Direct3D, which every Windows has a driver for. One context, on the painter's thread. */
internal class Chip private constructor(private val display: Long, private val context: Long, private val idle: Long, /** what draws, for the report */ val name: String) {
    private var frame = 0; private var color = 0; private var depth = 0; private var plain = 0; private var picture = 0; private var w = 0; private var h = 0
    private val samples = minOf(4, GLES20.glGetInteger(GLES30.GL_MAX_SAMPLES))
    /** From here on it is drawn into memory of [w] × [h], with smoothed edges. */
    fun begin(w: Int, h: Int) {
        if (w != this.w || h != this.h) {
            drop(); this.w = w; this.h = h; frame = GLES20.glGenFramebuffers(); color = GLES20.glGenRenderbuffers(); depth = GLES20.glGenRenderbuffers(); plain = GLES20.glGenFramebuffers(); picture = GLES20.glGenRenderbuffers()
            GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, color); GLES30.glRenderbufferStorageMultisample(GLES20.GL_RENDERBUFFER, samples, GLES30.GL_RGBA8, w, h); GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, depth); GLES30.glRenderbufferStorageMultisample(GLES20.GL_RENDERBUFFER, samples, GLES30.GL_DEPTH_COMPONENT24, w, h); GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, picture); GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, GLES30.GL_RGBA8, w, h)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, frame); GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_RENDERBUFFER, color); GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT, GLES20.GL_RENDERBUFFER, depth); check(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE) { "no room to draw in" }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, plain); GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_RENDERBUFFER, picture)
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, frame)
    }
    /** What was drawn goes to [to] (4 bytes each: red, green, blue, 255), the bottom row first. */
    fun end(to: Long) {
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, frame); GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, plain); GLES30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GLES20.GL_COLOR_BUFFER_BIT, GLES20.GL_NEAREST); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, plain)
        GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 4); GLES20.nglReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, to); val e = GLES20.glGetError(); if (e != 0) throw IllegalStateException(if (e == LOST) "the chip was reset" else "error $e")
    }
    private fun drop() { if (frame != 0) { GLES20.glDeleteFramebuffers(frame); GLES20.glDeleteFramebuffers(plain); GLES20.glDeleteRenderbuffers(color); GLES20.glDeleteRenderbuffers(depth); GLES20.glDeleteRenderbuffers(picture); frame = 0; w = 0; h = 0 } }
    fun close() { runCatching { drop() }; EGL10.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT); EGL10.eglDestroySurface(display, idle); EGL10.eglDestroyContext(display, context); GLES.setCapabilities(null) }

    companion object {
        const val LOST = 0x0507; private var loaded = false
        @Synchronized private fun load() {
            if (loaded) return; val dir = File(System.getProperty("onair.native") ?: File(System.getProperty("compose.application.resources.dir") ?: ".", "native").path)
            Configuration.EGL_EXPLICIT_INIT.set(true); Configuration.OPENGLES_EXPLICIT_INIT.set(true); GLES.create(File(dir, "libGLESv2.dll").absolutePath); EGL.create(File(dir, "libEGL.dll").absolutePath); loaded = true
        }
        fun open(): Chip { load(); var why: Throwable? = null; for (kind in listOf(HARDWARE, SOFTWARE)) try { return start(kind) } catch (e: Throwable) { why = e }; throw why!! }
        private const val HARDWARE = 0x320A; private const val SOFTWARE = 0x320B
        private fun start(kind: Int): Chip = MemoryStack.stackPush().use { s ->
            // (Direct3D 11; the chip, or else Windows' own drawing program, which needs none.)
            val get = EGL10.eglGetProcAddress(s.ASCII("eglGetPlatformDisplayEXT")); check(get != 0L) { "no Direct3D" }
            val d = org.lwjgl.system.JNI.callPPP(0x3202, 0L, MemoryUtil.memAddress(s.ints(0x3203, 0x3208, 0x3209, kind, EGL10.EGL_NONE)), get); check(d != EGL10.EGL_NO_DISPLAY) { "no display" }
            val a = s.mallocInt(1); val b = s.mallocInt(1); check(EGL10.eglInitialize(d, a, b)) { "display: ${EGL10.eglGetError()}" }; EGL.createDisplayCapabilities(d, a[0], b[0])
            val c = s.mallocPointer(1); val n = s.mallocInt(1); check(EGL10.eglChooseConfig(d, s.ints(EGL10.EGL_SURFACE_TYPE, EGL10.EGL_PBUFFER_BIT, EGL14.EGL_RENDERABLE_TYPE, EGL15.EGL_OPENGL_ES3_BIT, EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_NONE), c, n) && n[0] > 0) { "no way to draw" }
            val x = EGL10.eglCreateContext(d, c[0], EGL10.EGL_NO_CONTEXT, s.ints(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL10.EGL_NONE)); check(x != EGL10.EGL_NO_CONTEXT) { "no context" }; val p = EGL10.eglCreatePbufferSurface(d, c[0], s.ints(EGL10.EGL_WIDTH, 4, EGL10.EGL_HEIGHT, 4, EGL10.EGL_NONE)); check(EGL10.eglMakeCurrent(d, p, p, x)) { "context unusable" }
            runCatching { val fp = GLES.getFunctionProvider()!!; val viaLib = fp.getFunctionAddress(s.ASCII("glGetString")); val viaEgl = EGL10.eglGetProcAddress(s.ASCII("glGetString")); val err = fp.getFunctionAddress(s.ASCII("glGetError")); com.israeliradio.app.Diag.log("viz", "try kind ${kind.toString(16)}: egl ${a[0]}.${b[0]} ctx ${EGL14.eglGetCurrentContext() == x} err ${org.lwjgl.system.JNI.callI(err).toString(16)} lib ${viaLib != 0L} same ${viaLib == viaEgl} v1 ${org.lwjgl.system.JNI.callP(0x1F02, viaLib) != 0L} v2 ${org.lwjgl.system.JNI.callP(0x1F02, viaEgl) != 0L} err ${org.lwjgl.system.JNI.callI(err).toString(16)}") }.onFailure { com.israeliradio.app.Diag.log("viz", "try: $it") }
            GLES.createCapabilities(); Chip(d, x, p, GLES20.glGetString(GLES20.GL_RENDERER).orEmpty().removePrefix("ANGLE (").take(120))
        }
    }
}

/** [Gl] on a computer. Only on the thread that has the chip. */
internal class AngleGl : Gl {
    private var room = MemoryUtil.memAllocFloat(64 * 1024)
    private fun direct(a: FloatArray): java.nio.FloatBuffer { if (room.capacity() < a.size) { MemoryUtil.memFree(room); room = MemoryUtil.memAllocFloat(a.size) }; room.clear(); room.put(a); room.flip(); return room }
    private fun shader(kind: Int, source: String): Int { val s = GLES20.glCreateShader(kind); GLES20.glShaderSource(s, source); GLES20.glCompileShader(s); if (GLES20.glGetShaderi(s, GLES20.GL_COMPILE_STATUS) == 0) { val why = GLES20.glGetShaderInfoLog(s); GLES20.glDeleteShader(s); throw IllegalStateException("shader: ${why.take(300)}") }; return s }
    override fun program(vertex: String, fragment: String): Int { val p = GLES20.glCreateProgram(); val v = shader(GLES20.GL_VERTEX_SHADER, vertex); val f = shader(GLES20.GL_FRAGMENT_SHADER, fragment); GLES20.glAttachShader(p, v); GLES20.glAttachShader(p, f); GLES20.glBindAttribLocation(p, 0, "v"); GLES20.glBindAttribLocation(p, 1, "n"); GLES20.glLinkProgram(p); GLES20.glDeleteShader(v); GLES20.glDeleteShader(f); if (GLES20.glGetProgrami(p, GLES20.GL_LINK_STATUS) == 0) throw IllegalStateException("program: ${GLES20.glGetProgramInfoLog(p).take(300)}"); return p }
    override fun use(program: Int) = GLES20.glUseProgram(program)
    override fun place(program: Int, name: String) = GLES20.glGetUniformLocation(program, name)
    override fun set(place: Int, x: Float) = GLES20.glUniform1f(place, x)
    override fun set(place: Int, x: Float, y: Float) = GLES20.glUniform2f(place, x, y)
    override fun set(place: Int, x: Float, y: Float, z: Float) = GLES20.glUniform3f(place, x, y, z)
    override fun set(place: Int, x: Float, y: Float, z: Float, w: Float) = GLES20.glUniform4f(place, x, y, z, w)
    override fun setAll(place: Int, values: FloatArray) = GLES20.glUniform1fv(place, values)
    override fun setMatrix(place: Int, m: FloatArray) = GLES20.glUniformMatrix4fv(place, false, m)
    override fun buffer(data: FloatArray): Int { val b = GLES20.glGenBuffers(); update(b, data); return b }
    override fun update(buffer: Int, data: FloatArray) { GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, direct(data), GLES20.GL_DYNAMIC_DRAW) }
    override fun delete(buffers: List<Int>) = GLES20.glDeleteBuffers(buffers.toIntArray())
    override fun indices(data: ShortArray): Int { val b = GLES20.glGenBuffers(); val d = MemoryUtil.memAllocShort(data.size); d.put(data); d.flip(); GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, b); GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, d, GLES20.GL_STATIC_DRAW); MemoryUtil.memFree(d); return b }
    override fun attribute(i: Int, buffer: Int, n: Int, stride: Int, offset: Int) { GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer); GLES20.glEnableVertexAttribArray(i); GLES20.glVertexAttribPointer(i, n, GLES20.GL_FLOAT, false, stride, offset.toLong()) }
    override fun attributeOff(i: Int) = GLES20.glDisableVertexAttribArray(i)
    override fun triangles(count: Int) = GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count)
    override fun triangles(indices: Int, count: Int) { GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, indices); GLES20.glDrawElements(GLES20.GL_TRIANGLES, count, GLES20.GL_UNSIGNED_SHORT, 0L) }
    override fun view(w: Int, h: Int) = GLES20.glViewport(0, 0, w, h)
    override fun clear(color: Boolean) { GLES20.glClearColor(0f, 0f, 0f, 1f); GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT or if (color) GLES20.GL_COLOR_BUFFER_BIT else 0) }
    override fun depth(on: Boolean) = if (on) GLES20.glEnable(GLES20.GL_DEPTH_TEST) else GLES20.glDisable(GLES20.GL_DEPTH_TEST)
    override fun depthWrite(on: Boolean) = GLES20.glDepthMask(on)
    override fun mix(how: Gl.Mix) { if (how == Gl.Mix.REPLACE) GLES20.glDisable(GLES20.GL_BLEND) else { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, if (how == Gl.Mix.OVER) GLES20.GL_ONE_MINUS_SRC_ALPHA else GLES20.GL_ONE) } }
    override fun texture(argb: IntArray, size: Int, old: Int): Int {
        // (The chip counts rows from the bottom up, and wants red first; colors already carry how clear they are, as on the phone.)
        val b = MemoryUtil.memAlloc(argb.size * 4); for (y in size - 1 downTo 0) for (x in 0 until size) { val c = argb[y * size + x]; val a = c ushr 24; b.put(((c shr 16 and 255) * a / 255).toByte()).put(((c shr 8 and 255) * a / 255).toByte()).put(((c and 255) * a / 255).toByte()).put(a.toByte()) }; b.flip()
        val t = if (old != 0) old else GLES20.glGenTextures(); bind(t); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, size, size, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, b); MemoryUtil.memFree(b); GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR); return t
    }
    override fun bind(texture: Int) { GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture) }
}
