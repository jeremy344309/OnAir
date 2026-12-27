package com.israeliradio.app.viz

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/** The cover (or logo) as a picture for the chip, and three of its colors. */
class Cover(/** from the top row down, [SIZE] × [SIZE] */ val argb: IntArray?, val a: Int = 0xC8407A, val b: Int = 0xFF9A4C, val c: Int = 0x23A6A6) { companion object { const val SIZE = 512 } }

/** Everything of one graphics context: programs are made once, for all pictures drawn in it. */
class Stage(val g: Gl) {
    private val made = HashMap<String, Int>(); private val places = HashMap<String, Int>()
    internal fun program(name: String, v: String, f: String) = made.getOrPut(name) { g.program(v, f) }
    internal fun place(program: Int, name: String) = places.getOrPut("$program $name") { g.place(program, name) }
    internal val kit by lazy { Kit(g) }
    internal val ribbon by lazy { Ribbon(g) }
    /** What is written in the pictures of the song that plays; the last few, for pictures side by side. */
    var writing: Writing? = null
    private val written = ArrayDeque<Pair<Writing, Words>>()
    internal fun words(@Suppress("UNUSED_PARAMETER") s: SongTraits): Words? {
        val w = writing ?: return null; written.firstOrNull { it.first === w }?.let { return it.second }
        val old = if (written.size >= 2) written.removeLast().second.texture else 0; return Words(g.texture(w.argb, Writing.SIZE, old), w.hasPlace, w.hasTitle, w.hasFlag, w.rtl).also { written.addFirst(w to it) }
    }
    internal val whole by lazy { g.buffer(floatArrayOf(-1f, -1f, 0f, 0f, 3f, -1f, 0f, 0f, -1f, 3f, 0f, 0f)) }
    /** The last few covers with their textures: the player and the list of pictures may show different ones side by side. */
    private val covers = ArrayDeque<Pair<Cover, Int>>()
    internal fun use(c: Cover) {
        val i = covers.indexOfFirst { (x, _) -> if (c.argb != null) x.argb === c.argb else x.argb == null && x.a == c.a && x.b == c.b && x.c == c.c }
        if (i >= 0) { val x = covers.removeAt(i); covers.addFirst(x); g.bind(x.second); return }
        val old = if (covers.size >= 3) covers.removeLast().second else 0; covers.addFirst(c to g.texture(c.argb ?: plain(c), Cover.SIZE, old))
    }
    /** Without a cover: its colors, softly mixed, so there is still something to look at. */
    private fun plain(c: Cover) = IntArray(Cover.SIZE * Cover.SIZE) { i -> val x = i % Cover.SIZE / 255.0; val y = i / Cover.SIZE / 255.0
        val m = mix(mix(hex(c.a), hex(c.c), .5 + .5 * sin(x * 6 + y * 3)), hex(c.b), (.5 + .5 * sin(y * 7 - x * 4)).pow(2.0)) * (.75 + .25 * sin(x * 25) * sin(y * 25)); 255 shl 24 or ((m[0] * 255).toInt() shl 16) or ((m[1] * 255).toInt() shl 8) or (m[2] * 255).toInt() }
}

/** One moving picture. It keeps its own way and time; [draw] is one picture of it. */
internal abstract class Scene(protected val stage: Stage) {
    protected val g get() = stage.g
    private val own = ArrayList<Int>()
    /** Room on the chip that belongs to this picture alone: given back with it. */
    protected fun room(data: FloatArray): Int = g.buffer(data).also { own += it }
    protected fun room(data: ShortArray): Int = g.indices(data).also { own += it }
    fun close() { if (own.isNotEmpty()) g.delete(own); own.clear() }
    open val wants: Set<Hearing.Want> get() = emptySet()
    abstract fun draw(w: Int, h: Int, s: Hearing, cover: Cover)
    protected fun set(p: Int, name: String, vararg v: Double) { val at = stage.place(p, name); when (v.size) { 1 -> g.set(at, v[0].toFloat()); 2 -> g.set(at, v[0].toFloat(), v[1].toFloat()); 3 -> g.set(at, v[0].toFloat(), v[1].toFloat(), v[2].toFloat()); else -> g.set(at, v[0].toFloat(), v[1].toFloat(), v[2].toFloat(), v[3].toFloat()) } }
}

/** Kaleidoscope, flowing light and star tunnel: one program that fills the whole picture. */
internal class ShaderScene(stage: Stage, private val name: String, private val source: String) : Scene(stage) {
    private var t = 7.0; private var z = 0.0; private var p = .999; private val b = FloatArray(8)
    override fun draw(w: Int, h: Int, s: Hearing, cover: Cover) {
        val dt = s.dt.toDouble(); t += dt * (.55 + .9 * s.mid); z = (z + dt * (.9 + 4.6 * s.low * s.low)) % 1920; if (s.struck) p = 0.0; p = min(.999, p + dt * 1.9)
        val o = stage.program(name, Shaders.FULL_V, Shaders.HEAD + "\n" + source); g.view(w, h); g.use(o); g.depth(false); g.mix(Gl.Mix.REPLACE); g.attributeOff(1); g.attribute(0, stage.whole, 4); stage.use(cover)
        for (i in 0 until 8) { var x = 0f; for (k in 0 until 6) x += s.bands[i * 6 + k]; b[i] = min(1f, x / 6 * 1.12f) }
        set(o, "R", w.toDouble(), h.toDouble()); set(o, "T", t); set(o, "Z", z); set(o, "P", p); set(o, "L", s.low.toDouble()); set(o, "M", s.mid.toDouble()); set(o, "E", s.high.toDouble()); g.setAll(stage.place(o, "b[0]"), b)
        for ((n, c) in listOf("A" to cover.a, "B" to cover.b, "D" to cover.c)) hex(c).let { q -> set(o, n, q[0].pow(1.25), q[1].pow(1.25), q[2].pow(1.25)) }
        g.triangles(3)
    }
}

/** The stereo scope: the last few pictures of the wave, each fainter than the next, as glowing lines. */
internal class ScopeScene(stage: Stage) : Scene(stage) {
    override val wants get() = setOf(Hearing.Want.WAVE)
    private val past = ArrayDeque<FloatArray>(); private var acc = 0f
    private companion object { const val POINTS = 700; const val TRAILS = 9 }
    private val buffer by lazy { room(FloatArray(POINTS * 6 * 4)) }; private val data = FloatArray(POINTS * 6 * 4)
    override fun draw(w: Int, h: Int, s: Hearing, cover: Cover) {
        val dp = min(w, h) / 238.0; val foot = 34 * dp; val cx = w / 2.0; val cy = (h - foot) / 2 + 2 * dp; val r = min(w / 2 - 22 * dp, (h - foot) / 2 - 6 * dp)
        g.view(w, h); g.depth(false); g.mix(Gl.Mix.REPLACE); g.attributeOff(1); g.attribute(0, stage.whole, 4)
        val back = stage.program("scope back", Shaders.FULL_V, "precision highp float;uniform vec2 R;void main(){vec2 p=vec2(gl_FragCoord.x,R.y-gl_FragCoord.y);float d=length(p-vec2(R.x*.5,R.y*.45))/(max(R.x,R.y)*.75);gl_FragColor=vec4(mix(vec3(.055,.165,.188),vec3(.020,.051,.071),min(1.,d)),1.);}")
        g.use(back); set(back, "R", w.toDouble(), h.toDouble()); g.triangles(3)
        // The trail fades by the clock, not by how many pictures the device manages.
        acc += s.dt; if (acc >= 1f / 45 || past.isEmpty()) { acc = 0f; val a = if (past.size >= TRAILS) past.removeLast() else FloatArray(POINTS * 2); for (i in 0 until POINTS) { val l = s.waveL[900 + i] * s.gain; val q = s.waveR[900 + i] * s.gain; a[i * 2] = (cx + (q - l) * r * .5).toFloat(); a[i * 2 + 1] = (cy - (l + q) * r * .5).toFloat() }; past.addFirst(a) }
        val line = stage.program("scope line", "attribute vec4 v;uniform vec2 R;varying float d;void main(){d=v.z;gl_Position=vec4(v.x/R.x*2.-1.,1.-v.y/R.y*2.,0.,1.);}", "precision mediump float;varying float d;uniform vec4 C;void main(){float a=1.-abs(d);gl_FragColor=vec4(C.rgb,C.a*a);}")
        g.use(line); set(line, "R", w.toDouble(), h.toDouble()); g.mix(Gl.Mix.ADD); val c = stage.place(line, "C")
        past.forEachIndexed { k, a -> val f = .7.pow(k.toDouble()).toFloat(); strip(a, (3.4 * dp).toFloat()); g.attribute(0, buffer, 4); g.set(c, .12f, .75f, .67f, .20f * f); g.triangles((POINTS - 1) * 6); strip(a, (1.1 * dp).toFloat().coerceAtLeast(1f)); g.set(c, .47f, 1f, .88f, .60f * f); g.triangles((POINTS - 1) * 6) }
        g.mix(Gl.Mix.REPLACE)
    }
    private fun strip(a: FloatArray, half: Float) {
        var k = 0; fun put(x: Float, y: Float, d: Float) { data[k++] = x; data[k++] = y; data[k++] = d; data[k++] = 0f }
        for (i in 0 until POINTS - 1) { val x0 = a[i * 2]; val y0 = a[i * 2 + 1]; val x1 = a[i * 2 + 2]; val y1 = a[i * 2 + 3]; val dx = x1 - x0; val dy = y1 - y0; val l = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-3f); val nx = -dy / l * half; val ny = dx / l * half
            put(x0 + nx, y0 + ny, 1f); put(x0 - nx, y0 - ny, -1f); put(x1 + nx, y1 + ny, 1f); put(x1 + nx, y1 + ny, 1f); put(x0 - nx, y0 - ny, -1f); put(x1 - nx, y1 - ny, -1f) }
        g.update(buffer, data)
    }
}
