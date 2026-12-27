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
    internal val solids by lazy { Solids(g) }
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

    protected class Sky(val day: Double, val high: Double, val x: Double, val y: Double, val radius: Double, val shooting: Double = 2.0)
    protected fun sky(w: Int, h: Int, horizon: Double, time: Double, hit: Float, o: Sky) {
        val p = stage.program("sky", Shaders.SKY_V, Shaders.COMMON + Shaders.SKY_F); g.use(p); g.depth(false); g.mix(Gl.Mix.REPLACE); g.attributeOff(1); g.attribute(0, stage.whole, 4)
        set(p, "R", w.toDouble(), h.toDouble()); set(p, "T", time % 3600); set(p, "HIT", hit.toDouble()); set(p, "DAY", o.day); set(p, "HI", o.high); set(p, "HZ", horizon); set(p, "S", o.x, o.y, o.radius, o.shooting); g.triangles(3)
    }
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

/** A flight along a river. The left mountains are the left side of the sound, the right ones the right side: high sounds by the water, bass in the big ones behind. */
internal open class ValleyScene(stage: Stage) : Scene(stage) {
    override val wants get() = setOf(Hearing.Want.SIDES)
    private companion object {
        const val NX = 129; const val NZ = 110; const val STEP = .20
        val X = DoubleArray(NX) { val q = it / (NX - 1.0) * 2 - 1; sign(q) * (abs(q) * 1.9 + abs(q).pow(2.4) * 3.9) }
        val INDEX = ShortArray((NX - 1) * (NZ - 1) * 6).also { o -> var k = 0; for (j in 0 until NZ - 1) for (i in 0 until NX - 1) { val a = j * NX + i; for (x in intArrayOf(a, a + 1, a + NX, a + 1, a + NX + 1, a + NX)) o[k++] = x.toShort() } }
        fun hs(a: Double, b: Double): Double { val s = sin(a * 127.1 + b * 311.7) * 43758.5453; return s - floor(s) }
        fun sm(t: Double) = t * t * (3 - 2 * t)
        fun noise(x: Double, y: Double): Double { val i = floor(x); val j = floor(y); val a = sm(x - i); val b = sm(y - j); val j0 = j.wrap(4096.0); val j1 = (j0 + 1) % 4096; return (hs(i, j0) * (1 - a) + hs(i + 1, j0) * a) * (1 - b) + (hs(i, j1) * (1 - a) + hs(i + 1, j1) * a) * b }
        fun ridge(x0: Double, y0: Double): Double { var x = x0; var y = y0; var s = 0.0; var a = .56; var m = 1.0; repeat(4) { val r = 1 - abs(noise(x, y) * 2 - 1); s += a * r * r * m; m = min(1.0, r * 1.4); a *= .47; x = x * 2.07 + 5; y *= 2.07 }; return s }
        fun river(z: Double) = sin(z * .21) * .55 + sin(z * .087) * .7
    }
    private val land = FloatArray(NX * NZ * 4); private val normal = FloatArray(NX * NZ * 3); private var last: DoubleArray? = null; private var changed = true
    private var n = 0L; private var part = 0.0; protected var time = 0.0; private var lift = 1.0; private var beats = 0; private var shoot = 2.0
    private var vb = 0; private var nb = 0
    private val water by lazy { room(floatArrayOf(-9f, 0f, -1f, 0f, 9f, 0f, -1f, 0f, -9f, 0f, 26f, 0f, 9f, 0f, -1f, 0f, 9f, 0f, 26f, 0f, -9f, 0f, 26f, 0f)) }
    private val index by lazy { room(INDEX) }
    protected open val height = .80; protected open val pitch = .10; protected open val banking = 1.0
    protected class Seen(val day: Double, val night: Double, val turn: Double)

    /** One line across the valley, [n] steps from the start: heights, then how loud the sound was there. */
    private fun line(n: Long, l: FloatArray, r: FloatArray, quiet: Boolean): DoubleArray {
        val a = DoubleArray(NX * 2); val z = n * STEP; val bend = river(z); val last = Hearing.BANDS - 1
        for (i in 0 until NX) {
            val wx = X[i]; val d = abs(wx - bend); val q = ((d - .42) / 3.6).coerceIn(0.0, 1.0); val f = (1 - q.pow(.62)) * (Hearing.BANDS - 5) + 1; val k = floor(f).toInt(); val t = f - k; val b = if (wx < bend) l else r
            val v = if (quiet) .3 else (b[k] * (1 - t) + b[k + 1] * t) * .8 + .2 * b[min(last, k + 3)]; val bank = ((d - .40) / .55).coerceIn(0.0, 1.0); val base = .26 + .85 * q
            a[i] = bank * bank * (3 - 2 * bank) * ridge(wx * .62 + 40, z * .62) * (base + v.pow(1.5) * (1.15 + 2.6 * q)) * 1.12 - .05 * (1 - bank); a[NX + i] = v
        }
        return a
    }
    private fun put(q: DoubleArray) {
        System.arraycopy(land, NX * 4, land, 0, land.size - NX * 4); System.arraycopy(normal, NX * 3, normal, 0, normal.size - NX * 3)
        for (j in 0 until NZ - 1) { val z = (j * STEP - .6).toFloat(); for (i in 0 until NX) land[(j * NX + i) * 4 + 2] = z }
        val o0 = (NZ - 1) * NX; val z = ((NZ - 1) * STEP - .6).toFloat(); val before = last
        for (i in 0 until NX) {
            val o = o0 + i; land[o * 4] = X[i].toFloat(); land[o * 4 + 1] = q[i].toFloat(); land[o * 4 + 2] = z; land[o * 4 + 3] = q[NX + i].toFloat(); val l = max(0, i - 1); val r = min(NX - 1, i + 1)
            normal[o * 3] = (-(q[r] - q[l]) / (X[r] - X[l])).toFloat(); normal[o * 3 + 1] = 1f; normal[o * 3 + 2] = if (before != null) (-(q[i] - before[i]) / STEP).toFloat() else 0f
        }
        last = q; changed = true
    }

    override fun draw(w: Int, h: Int, s: Hearing, cover: Cover) { valley(w, h, s) }

    protected fun valley(w: Int, h: Int, s: Hearing): Seen {
        val dt = s.dt.toDouble()
        if (n == 0L) for (j in 0 until NZ) put(line(n++, s.left, s.right, true))
        time += dt; part += dt * (4.2 + 4.5 * s.low); while (part >= 1) { part--; put(line(n++, s.left, s.right, false)) }
        // The sound also lifts what is already there: the land breathes with the bass.
        lift += ((.80 + .42 * s.low + .10 * s.hit) - lift) * min(1.0, dt * 9); if (s.struck && shoot > 1.6 && ++beats % 8 == 0) shoot = 0.0; shoot += dt * 1.3
        val z0 = (n - NZ + part) * STEP + 1.6; val camx = river(z0) * .8; val bank = cos(z0 * .21) * .055 * banking; val camy = height + .12 * sin(time * .3); val asp = w / h.toDouble(); val f = 1.12 * (if (asp < 1) 1.0 else 1 / asp) * 1.15; val cr = cos(bank); val sr = sin(bank); val fx = f * (if (asp < 1) 1.0 else asp); val fy = fx * asp
        // Looking up the valley: x to the right, y up, z away.
        val zn = .12; val zf = 40.0; val a = (zf + zn) / (zf - zn); val b = -2 * zf * zn / (zf - zn); val m = doubleArrayOf(fx * cr, fy * sr, 0.0, 0.0, -fx * sr, fy * cr, 0.0, 0.0, 0.0, pitch * fy, a, 1.0, 0.0, 0.0, b, 0.0)
        for (q in 0 until 4) m[12 + q] += m[q] * -camx + m[4 + q] * -camy + m[8 + q] * -.35
        val horizon = pitch * fy * .5 * (h / min(w, h).toDouble()); val day = (time / 80 + .02) % 1; val night = 1 - abs(day * 2 - 1); val high = min(1.4, .25 + s.high * 2.2); val matrix = FloatArray(16) { m[it].toFloat() }
        val sun = Sky(day, high, .10 - camx * .12, .13 + .05 * night, .105 + .008 * s.hit, shoot)
        fun go(name: String, v: String, fr: String): Int { val p = stage.program(name, Shaders.COMMON + v, Shaders.COMMON + fr); g.use(p); g.setMatrix(stage.place(p, "M"), matrix); set(p, "T", time % 3600); set(p, "HIT", s.hit.toDouble()); set(p, "DAY", day); set(p, "ZO", z0 % 256); set(p, "S", sun.x, sun.y, sun.radius, sun.shooting); set(p, "LIFT", lift); set(p, "SCR", part * STEP); return p }
        fun ground(up: Double) { val p = go("land", Shaders.LAND_V, Shaders.LAND_F); g.attribute(0, vb, 4); g.attribute(1, nb, 3); set(p, "F", up); g.triangles(index, INDEX.size) }
        g.view(w, h); g.depthWrite(true); g.clear(); sky(w, h, horizon, time, s.hit, sun)
        if (vb == 0) { vb = room(land); nb = room(normal) } else if (changed) { g.update(vb, land); g.update(nb, normal) }; changed = false
        // First upside down, as it is seen in the water; then the water; then the land itself.
        g.depth(true); ground(-1.0); g.attributeOff(1); g.clear(color = false); g.mix(Gl.Mix.OVER); g.depthWrite(false); go("water", Shaders.WATER_V, Shaders.WATER_F); g.attribute(0, water, 4); g.triangles(6); g.depthWrite(true); g.mix(Gl.Mix.REPLACE); ground(1.0)
        return Seen(day, night, cos(z0 * .21))
    }
}
