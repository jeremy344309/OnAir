package com.israeliradio.app.viz

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/** The simplest shapes, as corners with their direction (6 numbers each); everything else is put together from them. */
internal object Shapes {
    private val made = HashMap<String, FloatArray>()
    private fun keep(name: String, make: () -> FloatArray) = made.getOrPut(name, make)
    private fun grid(nu: Int, nv: Int, f: (Double, Double) -> Pair<V, V>): FloatArray {
        val o = FloatArray(nu * nv * 36); var k = 0
        val p = Array(nu + 1) { i -> Array(nv + 1) { j -> f(i / nu.toDouble(), j / nv.toDouble()) } }
        fun put(q: Pair<V, V>) { for (x in q.first) o[k++] = x.toFloat(); for (x in q.second) o[k++] = x.toFloat() }
        for (i in 0 until nu) for (j in 0 until nv) { put(p[i][j]); put(p[i + 1][j]); put(p[i + 1][j + 1]); put(p[i][j]); put(p[i + 1][j + 1]); put(p[i][j + 1]) }
        return o
    }
    private fun pw(x: Double, e: Double) = sign(x) * abs(x).pow(e)
    /** [e] 1: a ball; towards 0: a box with ever smaller round edges. */
    fun ball(nu: Int = 14, nv: Int = 9, e: Double = 1.0) = keep("b$nu $nv $e") { grid(nu, nv) { u, w -> val a = -u * TAU; val b = w * PI; val k = 2 - e
        v(pw(sin(b), e) * pw(cos(a), e), pw(cos(b), e), pw(sin(b), e) * pw(sin(a), e)) to unit(v(pw(sin(b), k) * pw(cos(a), k), pw(cos(b), k), pw(sin(b), k) * pw(sin(a), k))) } }
    /** From y = 0 (1 wide) to y = 1 ([k] wide), closed at both ends if [caps]. */
    fun tube(k: Double = 1.0, n: Int = 10, caps: Boolean = true) = keep("t$k $n $caps") {
        val side = grid(n, 1) { u, w -> val a = -u * TAU; val q = 1 + (k - 1) * w; v(cos(a) * q, w, sin(a) * q) to unit(v(cos(a), 1 - k, sin(a))) }
        fun cap(y: Double, r: Double): FloatArray { val o = FloatArray(n * 18); var i = 0; val d = if (y > 0) 1f else -1f; for (j in 0 until n) for (q in 0..2) { val a = (if (y > 0) -1 else 1) * (j + (if (q == 2) 1 else 0)) * TAU / n; val e = if (q == 0) 0.0 else r; o[i++] = (cos(a) * e).toFloat(); o[i++] = y.toFloat(); o[i++] = (sin(a) * e).toFloat(); o[i++] = 0f; o[i++] = d; o[i++] = 0f }; return o }
        if (!caps) side else side + cap(0.0, 1.0) + (if (k > .02) cap(1.0, k) else FloatArray(0))
    }
    /** A ring around z: 1 wide, [k] thick, [part] of it. */
    fun ring(k: Double, n: Int = 28, m: Int = 8, part: Double = 1.0) = keep("r$k $n $m $part") { grid(n, m) { u, w -> val a = u * TAU * part; val b = w * TAU; val q = 1 + k * cos(b); v(cos(a) * q, sin(a) * q, k * sin(b)) to v(cos(a) * cos(b), sin(a) * cos(b), sin(b)) } }
    val box: FloatArray by lazy {
        val o = ArrayList<Float>()
        for ((n, u, w) in listOf(
            Triple(v(1.0, 0.0, 0.0), v(0.0, 1.0, 0.0), v(0.0, 0.0, 1.0)), Triple(v(-1.0, 0.0, 0.0), v(0.0, 0.0, 1.0), v(0.0, 1.0, 0.0)), Triple(v(0.0, 1.0, 0.0), v(0.0, 0.0, 1.0), v(1.0, 0.0, 0.0)),
            Triple(v(0.0, -1.0, 0.0), v(1.0, 0.0, 0.0), v(0.0, 0.0, 1.0)), Triple(v(0.0, 0.0, 1.0), v(1.0, 0.0, 0.0), v(0.0, 1.0, 0.0)), Triple(v(0.0, 0.0, -1.0), v(0.0, 1.0, 0.0), v(1.0, 0.0, 0.0)),
        )) for ((a, b) in listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, -1.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0)) { for (x in n + (u * a + w * b)) o += x.toFloat(); for (x in n) o += x.toFloat() }
        o.toFloatArray()
    }
    /** Turned like on a lathe around y: pairs of (width, height) from the bottom up. */
    fun turned(profile: List<Pair<Double, Double>>, n: Int = 18): FloatArray {
        val p = profile.map { v(it.first, it.second, 0.0) }; val m = p.size - 1
        fun dir(i: Int): V { val d = unit(p[minOf(m, i + 1)] - p[maxOf(0, i - 1)]); return v(d[1], -d[0], 0.0) }
        val o = FloatArray(n * m * 36); var k = 0
        fun put(a: Double, i: Int) { val q = p[i]; val d = dir(i); val c = cos(a); val s = sin(a); for (x in doubleArrayOf(q[0] * c, q[1], q[0] * s, d[0] * c, d[1], d[0] * s)) o[k++] = x.toFloat() }
        for (i in 0 until m) for (j in 0 until n) { val a = -j * TAU / n; val b = -(j + 1) * TAU / n; put(a, i); put(b, i); put(b, i + 1); put(a, i); put(b, i + 1); put(a, i + 1) }
        return o
    }
    /** A smooth closed line through [c] (x, y, x, y …). */
    fun curve(vararg c: Double, steps: Int = 5): List<V> {
        val n = c.size / 2; val o = ArrayList<V>(); fun q(i: Int) = v(c[Math.floorMod(i, n) * 2], c[Math.floorMod(i, n) * 2 + 1], 0.0)
        for (i in 0 until n) for (s in 0 until steps) { val t = s / steps.toDouble(); val a = q(i - 1); val b = q(i); val d = q(i + 1); val e = q(i + 2)
            o += DoubleArray(3) { k -> .5 * (2 * b[k] + (d[k] - a[k]) * t + (2 * a[k] - 5 * b[k] + 4 * d[k] - e[k]) * t * t + (3 * b[k] - a[k] - 3 * d[k] + e[k]) * t * t * t) } }
        return o
    }
    /** A board of the outline [line], [thick] to both sides of z = 0, its edge rounded by [soft]. Every point of the outline must be visible from its middle. */
    fun board(line: List<V>, thick: Double, soft: Double = .3): FloatArray {
        val o = ArrayList<Float>(); val n = line.size; var mid = v(0.0, 0.0, 0.0); for (p in line) mid = mid + p * (1.0 / n)
        val turn = line.indices.sumOf { i -> val a = line[i]; val b = line[(i + 1) % n]; a[0] * b[1] - b[0] * a[1] } > 0; val l = if (turn) line else line.reversed()
        fun put(p: V, d: V) { for (x in p) o += x.toFloat(); for (x in d) o += x.toFloat() }
        fun out(i: Int): V { val d = unit(l[(i + 1) % n] - l[(i + n - 1) % n]); return v(d[1], -d[0], 0.0) }
        val r = thick * soft; fun edge(i: Int, z: Double, inwards: Double): V { val p = l[i] - out(i) * inwards; return v(p[0], p[1], z) }
        for (i in 0 until n) { val j = (i + 1) % n; val a = out(i); val b = out(j)
            val f = v(0.0, 0.0, 1.0); put(v(mid[0], mid[1], thick), f); put(edge(i, thick, r), f); put(edge(j, thick, r), f); val g = v(0.0, 0.0, -1.0); put(v(mid[0], mid[1], -thick), g); put(edge(j, -thick, r), g); put(edge(i, -thick, r), g)
            // Front edge, side, back edge.
            fun band(z0: Double, in0: Double, n0: (V) -> V, z1: Double, in1: Double, n1: (V) -> V) { val p = edge(i, z0, in0); val q = edge(j, z0, in0); val s = edge(j, z1, in1); val t = edge(i, z1, in1); put(p, n0(a)); put(s, n1(b)); put(q, n0(b)); put(p, n0(a)); put(t, n1(a)); put(s, n1(b)) }
            val up = { d: V -> unit(d + v(0.0, 0.0, 1.2)) }; val flat = { d: V -> d }; val down = { d: V -> unit(d + v(0.0, 0.0, -1.2)) }
            band(thick, r, up, thick - r, 0.0, flat); band(thick - r, 0.0, flat, -thick + r, 0.0, flat); band(-thick + r, 0.0, flat, -thick, r, down) }
        return o.toFloatArray()
    }
}

/**
 * Puts many simple shapes together to one, so that a whole tree or a whole guitar is drawn in one go.
 * Ten numbers a corner: place, direction, color and how much it shines by itself.
 */
internal class Bake {
    private var out = FloatArray(12_000); private var n = 0; private var base = M.id; private var seed = 1
    /** Everything in [block] stands on [m]. */
    fun on(m: DoubleArray, block: Bake.() -> Unit) { val old = base; base = M.mul(base, m); block(); base = old }
    fun at(x: Double, y: Double, z: Double, block: Bake.() -> Unit) = on(M.move(x, y, z), block)
    /** @param facet flat sides, each a little lighter or darker: leaves and rocks; @param foot how light it is at its lower end */
    fun add(shape: FloatArray, model: DoubleArray, c: V, em: Double = 0.0, facet: Double = 0.0, foot: Double = 1.0) {
        val m = M.mul(base, model); val count = shape.size / 6; if (out.size < n + count * 10) out = out.copyOf(maxOf(out.size * 2, n + count * 10))
        // (Directions of a stretched shape are turned by the cofactors.)
        val a = m[0]; val b = m[4]; val d = m[8]; val e = m[1]; val f = m[5]; val g = m[9]; val h = m[2]; val i = m[6]; val j = m[10]
        val n0 = doubleArrayOf(f * j - g * i, g * h - e * j, e * i - f * h); val n1 = doubleArrayOf(d * i - b * j, a * j - d * h, b * h - a * i); val n2 = doubleArrayOf(b * g - d * f, d * e - a * g, a * f - b * e)
        val turned = a * n0[0] + b * n0[1] + d * n0[2] < 0; var t = 0
        while (t < count) {
            val s = if (facet > 0) 1 + facet * (chance(seed++ * 7 + 3) - .5) * 2 else 1.0; val from = n
            for (w in 0..2) { val q = (t + (if (turned) 2 - w else w)) * 6; val x = shape[q].toDouble(); val y = shape[q + 1].toDouble(); val z = shape[q + 2].toDouble(); val u = shape[q + 3].toDouble(); val vv = shape[q + 4].toDouble(); val ww = shape[q + 5].toDouble()
                out[n] = (a * x + b * y + d * z + m[12]).toFloat(); out[n + 1] = (e * x + f * y + g * z + m[13]).toFloat(); out[n + 2] = (h * x + i * y + j * z + m[14]).toFloat()
                var nx = n0[0] * u + n0[1] * vv + n0[2] * ww; var ny = n1[0] * u + n1[1] * vv + n1[2] * ww; var nz = n2[0] * u + n2[1] * vv + n2[2] * ww; if (turned) { nx = -nx; ny = -ny; nz = -nz }; val l = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-12)
                out[n + 3] = (nx / l).toFloat(); out[n + 4] = (ny / l).toFloat(); out[n + 5] = (nz / l).toFloat(); val k = s * (if (foot < 1) foot + (1 - foot) * ((y + 1) / 2).coerceIn(0.0, 1.0) else 1.0)
                out[n + 6] = (c[0] * k).toFloat(); out[n + 7] = (c[1] * k).toFloat(); out[n + 8] = (c[2] * k).toFloat(); out[n + 9] = em.toFloat(); n += 10 }
            if (facet > 0) {
                fun p(w: Int): V = v(out[from + w * 10].toDouble(), out[from + w * 10 + 1].toDouble(), out[from + w * 10 + 2].toDouble())
                val k = cross(p(1) - p(0), p(2) - p(0)); if (len(k) > 1e-9) { val u = unit(k); val was = v(out[from + 3].toDouble(), out[from + 4].toDouble(), out[from + 5].toDouble()); val r = if (dot(u, was) < 0) u * -1.0 else u; for (w in 0..2) for (q in 0..2) out[from + w * 10 + 3 + q] = (r[q] * .75 + out[from + w * 10 + 3 + q] * .25).toFloat() } }
            t += 3
        }
    }
    fun ball(p: V, s: V, c: V, em: Double = 0.0, facet: Double = 0.0, foot: Double = 1.0, soft: Double = 1.0, turn: DoubleArray? = null, fine: Int = 12) = add(Shapes.ball(fine, fine * 2 / 3, soft), M.mul(M.move(p), if (turn == null) M.size(s[0], s[1], s[2]) else M.mul(turn, M.size(s[0], s[1], s[2]))), c, em, facet, foot)
    fun ball(x: Double, y: Double, z: Double, r: Double, c: V, em: Double = 0.0, facet: Double = 0.0, foot: Double = 1.0, fine: Int = 12) = ball(v(x, y, z), v(r, r, r), c, em, facet, foot, fine = fine)
    fun box(x: Double, y: Double, z: Double, sx: Double, sy: Double, sz: Double, c: V, em: Double = 0.0, turn: DoubleArray? = null) = add(Shapes.box, M.mul(M.move(x, y, z), if (turn == null) M.size(sx, sy, sz) else M.mul(turn, M.size(sx, sy, sz))), c, em)
    /** Stands on [y] instead of having its middle there. */
    fun block(x: Double, y: Double, z: Double, sx: Double, high: Double, sz: Double, c: V, em: Double = 0.0) = box(x, y + high / 2, z, sx, high / 2, sz, c, em)
    fun tube(a: V, b: V, ra: Double, rb: Double, c: V, em: Double = 0.0, n: Int = 10, caps: Boolean = true) = add(Shapes.tube((rb / ra * 50).let { Math.round(it) / 50.0 }, n, caps), along(a, b, ra), c, em)
    fun limb(a: V, b: V, ra: Double, rb: Double, c: V) { tube(a, b, ra, rb, c, caps = false); ball(a[0], a[1], a[2], ra, c, fine = 8); ball(b[0], b[1], b[2], rb, c, fine = 8) }
    /** A pointed or cut roof with four sides. */
    fun roof(x: Double, y: Double, z: Double, sx: Double, high: Double, sz: Double, c: V, cut: Double = .01, n: Int = 4, em: Double = 0.0) = add(Shapes.tube(cut, n), M.mul(M.move(x, y, z), M.mul(M.size(sx * (if (n == 4) 1.4142 else 1.0), high, sz * (if (n == 4) 1.4142 else 1.0)), M.ry(if (n == 4) PI / 4 else 0.0))), c, em, facet = if (n == 4) .04 else 0.0)
    /** A roof like a tent, its ridge along x. */
    fun gable(x: Double, y: Double, z: Double, sx: Double, high: Double, sz: Double, c: V) { val h = high / 2; val a = kotlin.math.atan2(high, sz); val l = sqrt(high * high + sz * sz) / 2 + .02; for (o in doubleArrayOf(-1.0, 1.0)) box(x, y + h, z + o * sz / 2, sx, .025, l, c, turn = M.rx(o * a)); for (o in doubleArrayOf(-1.0, 1.0)) add(Shapes.board(listOf(v(-sz, 0.0, 0.0), v(sz, 0.0, 0.0), v(0.0, high, 0.0)), .01, 0.0), M.mul(M.move(x + o * (sx - .06), y, z), M.ry(PI / 2)), c * .8) }
    fun ring(p: V, r: Double, k: Double, c: V, em: Double = 0.0, turn: DoubleArray? = null, n: Int = 24, part: Double = 1.0) = add(Shapes.ring(k, n, 7, part), M.mul(M.move(p), if (turn == null) M.size(r) else M.mul(turn, M.size(r))), c, em)
    fun turned(p: V, profile: List<Pair<Double, Double>>, c: V, em: Double = 0.0, n: Int = 18, turn: DoubleArray? = null) = add(Shapes.turned(profile, n), if (turn == null) M.move(p) else M.mul(M.move(p), turn), c, em)
    fun board(line: List<V>, thick: Double, c: V, model: DoubleArray = M.id, em: Double = 0.0, soft: Double = .3) = add(Shapes.board(line, thick, soft), model, c, em)
    /** A tube through many points. */
    fun hose(points: List<V>, r: Double, c: V, em: Double = 0.0, n: Int = 8, wide: (Double) -> Double = { 1.0 }) { val m = points.size - 1; for (i in 0 until m) { tube(points[i], points[i + 1], r * wide(i / m.toDouble()), r * wide((i + 1) / m.toDouble()), c, em, n, m == 1 || i == 0 || i == m - 1); if (i > 0 && r > .012) { val q = r * wide(i / m.toDouble()) * .99; ball(points[i], v(q, q, q), c, em, fine = 6) } } }
    fun done(): FloatArray = out.copyOf(n)
    companion object {
        /** From [a] to [b], [r] wide. */
        fun along(a: V, b: V, r: Double, rz: Double = r): DoubleArray { val d = b - a; val l = len(d); val y = unit(d); val x = unit(cross(if (abs(y[1]) > .95) v(1.0, 0.0, 0.0) else v(0.0, 1.0, 0.0), y)); val z = cross(x, y); return doubleArrayOf(x[0] * r, x[1] * r, x[2] * r, 0.0, y[0] * l, y[1] * l, y[2] * l, 0.0, z[0] * rz, z[1] * rz, z[2] * rz, 0.0, a[0], a[1], a[2], 1.0) }
    }
}

/** How something moves by itself. [mode] 1: like a string held at both ends (x from -1 to 1), 2: like a flag held at x = -1, 3: like a tree in the wind. */
internal class Wave(val amp: Double, val k: Double, val phase: Double, val mode: Int)

/** Draws what [Bake] made, with its shadow; pictures and letters; rain, snow, leaves and sparks. */
internal class Kit(private val g: Gl) {
    class Mesh(val buffer: Int, val n: Int)
    private class Prog(private val g: Gl, vertex: String, fragment: String) { val p = g.program(vertex, fragment); /** something waves in it now */ var waved = false; private val at = HashMap<String, Int>(); operator fun get(n: String) = at.getOrPut(n) { g.place(p, n) } }
    private val lit by lazy { Prog(g, WAVES + LIT_V, LIT_F) }; private val sheet by lazy { Prog(g, WAVES + PIC_V, PIC_F) }; private val bit by lazy { Prog(g, BITS_V, BITS_F) }; private val ground by lazy { Prog(g, GROUND_V, GROUND_F) }; private val far by lazy { Prog(g, FAR_V, FAR_F) }
    private val meshes = HashMap<String, Mesh>(); var count = false
    /** The thing called [name], made once. */
    fun mesh(name: String, make: Bake.() -> Unit): Mesh = meshes.getOrPut(name) { val a = Bake().apply(make).done(); if (count) println("mesh $name ${a.size / 10}"); Mesh(g.buffer(a), a.size / 10) }

    private var bound = 0; private var using: Prog? = null; private val f16 = FloatArray(16); private lateinit var light: Light
    private var lamp = v(0.0, 0.0, 0.0); private var lampAt = v(0.0, 0.0, 0.0); private var shine = -1.0
    private fun use(p: Prog) { if (using !== p) { g.use(p.p); using = p; bound = 0 } }
    private fun matrix(place: Int, m: DoubleArray) { for (i in 0 until 16) f16[i] = m[i].toFloat(); g.setMatrix(place, f16) }
    private fun set(place: Int, c: V) = g.set(place, c[0].toFloat(), c[1].toFloat(), c[2].toFloat())
    private fun set(place: Int, a: Double, b: Double, c: Double, d: Double) = g.set(place, a.toFloat(), b.toFloat(), c.toFloat(), d.toFloat())
    private fun wave(p: Prog, w: Wave?) { if (w != null) { set(p["W"], w.amp, w.k, w.phase.wrap(TAU), w.mode.toDouble()); p.waved = true } else if (p.waved) { set(p["W"], 0.0, 0.0, 0.0, 0.0); p.waved = false } }

    /** A new picture. [lampAt], [lamp]: one more light near by (a stage lamp, a street lamp) and its color. */
    fun begin(l: Light, lampAt: V = v(0.0, 0.0, 0.0), lamp: V = v(0.0, 0.0, 0.0)) {
        late.clear(); holding = true; light = l; using = null; this.lamp = lamp; this.lampAt = lampAt; shine = -1.0; for (p in listOf(lit, sheet)) { use(p); matrix(p["VP"], l.vp); g.set(p["BEND"], l.bendX.toFloat(), l.bendY.toFloat()); set(p["W"], 0.0, 0.0, 0.0, 0.0); p.waved = false; set(p["FOG"], l.fog); set(p["EYE"], l.eye); g.set(p["FD"], l.fogginess.toFloat()) }
        use(lit); set(lit["SUN"], unit(l.sun)); set(lit["SC"], l.sunColor); set(lit["SKY"], l.sky); set(lit["GND"], l.ground); lampOn(lampAt, lamp); g.depth(true); g.depthWrite(true); g.mix(Gl.Mix.REPLACE)
    }
    /** What the camera sees. */
    val vp get() = light.vp
    /** After something else has drawn. */
    fun again() { using = null; bound = 0; g.depth(true) }
    /** Stands at [p] and always looks at the camera. */
    fun facing(p: V): DoubleArray { val m = light.vp; val r = unit(v(m[0], m[4], m[8])); val u = unit(v(m[1], m[5], m[9])); val z = cross(r, u); return doubleArrayOf(r[0], r[1], r[2], 0.0, u[0], u[1], u[2], 0.0, z[0], z[1], z[2], 0.0, p[0], p[1], p[2], 1.0) }
    /** A soft light at [p]. */
    fun glow(p: V, r: Double, c: V, a: Double) = bits(1, p, v(.001, .001, .001), v(0.0, 0.0, 0.0), v(r * 1.3, r * 1.3, 0.0), c, a, Shape.DOT, true, burst = 0.0)
    fun lampOn(at: V, c: V) { use(lit); set(lit["LP"], at); set(lit["LC"], c) }
    /** Other programs draw after this. */
    fun end() { g.attributeOff(2); using = null; bound = 0; g.mix(Gl.Mix.REPLACE); g.depthWrite(true) }

    /** @param sp how shiny; @param em shines by itself */
    fun draw(m: Mesh, model: DoubleArray, tint: V = ONE, em: Double = 0.0, sp: Double = .25, wave: Wave? = null) {
        use(lit); if (bound != m.buffer) { g.attribute(0, m.buffer, 3, 40, 0); g.attribute(1, m.buffer, 3, 40, 12); g.attribute(2, m.buffer, 4, 40, 24); bound = m.buffer }
        matrix(lit["M"], model); set(lit["C"], tint[0], tint[1], tint[2], em); if (sp != shine) { g.set(lit["SP"], sp.toFloat()); shine = sp }; wave(lit, wave); g.triangles(m.n)
    }
    /** What one can see through is drawn after the sky, so there is something to see behind it. */
    private val late = ArrayList<() -> Unit>(); private var holding = false
    fun flush() { holding = false; for (x in late) x(); late.clear() }
    /** Through a thing one can see: glass, a skin of light. */
    fun glass(m: Mesh, model: DoubleArray, tint: V, a: Double, em: Double = .6) { if (holding) { late += { glass(m, model, tint, a, em) }; return }; use(lit); g.mix(Gl.Mix.OVER); g.depthWrite(false); g.set(lit["AL"], a.toFloat()); draw(m, model, tint, em); g.set(lit["AL"], 1f); g.depthWrite(true); g.mix(Gl.Mix.REPLACE) }

    // ---- ground and shadows
    /** What the ground is made of. Colors [a], [b] of the land; [kind] one of the numbers in GROUND_F. The way is along x, or along z with [away]. */
    class Land(var a: V, var b: V, var road: V, var line: V, var roadAt: Double, var roadWide: Double, var way: Double, var kind: DoubleArray, var wet: Double, var glow: V, var pulse: Double, var sea: Double = -999.0, var seaColor: V = v(.2, .4, .5), var away: Boolean = false, var paved: Double = 0.0)
    private val plane by lazy { val o = FloatArray(120 * 24 * 18); var k = 0; for (i in 0 until 120) for (j in 0 until 24) for ((a, b) in listOf(0 to 0, 0 to 1, 1 to 1, 0 to 0, 1 to 1, 1 to 0)) { val x = (i + a) / 60.0 - 1; val z = (j + b) / 12.0 - 1; o[k++] = (sign(x) * abs(x).pow(2.4)).toFloat(); o[k++] = 0f; o[k++] = (sign(z) * abs(z).pow(1.7)).toFloat() }; Mesh(g.buffer(o), o.size / 3) }
    private fun land(o: Land, dark: Double, flat: Boolean) {
        val p = ground; use(p); matrix(p["VP"], light.vp); g.set(p["BEND"], light.bendX.toFloat(), light.bendY.toFloat()); set(p["SUN"], unit(light.sun)); set(p["SC"], light.sunColor); set(p["SKY"], light.sky); set(p["FOG"], light.fog); set(p["EYE"], light.eye); g.set(p["FD"], light.fogginess.toFloat()); g.set(p["T"], (light.time % 3600).toFloat())
        g.setAll(p["U[0]"], hills); g.set(p["LEV"], level.toFloat()); set(p["A"], o.a); set(p["B"], o.b); set(p["RC"], o.road); set(p["LC"], o.line); set(p["RO"], o.roadAt, o.roadWide, o.sea, if (o.away) 1.0 else 0.0); g.set(p["WAY"], o.way.wrap(200.0).toFloat()); set(p["K1"], o.kind[0], o.kind[1], o.kind[2], o.kind[3]); set(p["K2"], o.kind[4], o.kind[5], o.kind[6], o.paved); g.set(p["WET"], o.wet.toFloat()); set(p["GL"], o.glow); g.set(p["PU"], o.pulse.toFloat()); set(p["SEA"], o.seaColor); set(p["LAMP"], lamp); set(p["LAT"], lampAt); g.set(p["DARK"], dark.toFloat()); g.set(p["FLAT"], if (flat) 1f else 0f)
    }
    private var under: Land? = null
    /** How high the land is, from x = -16 to 16. */
    val hills = FloatArray(24)
    /** Where the ground is. */
    var level = 0.0
    fun hill(x: Double): Double { val q = ((x + 16) * .71875).coerceIn(0.0, 22.99); val i = q.toInt(); val t = q - i; val e = t * t * (3 - 2 * t); return hills[i] * (1 - e) + hills[i + 1] * e }
    fun ground(o: Land, x: Double = 0.0, z: Double = 0.0, wide: Double = 60.0, deep: Double = 60.0) { land(o, 1.0, false); g.attributeOff(1); g.attributeOff(2); g.attribute(0, plane.buffer, 3); matrix(ground["M"], M.mul(M.move(x, level, z), M.size(wide, 1.0, deep))); g.triangles(plane.n); using = null; under = o; casting = false }
    private var casting = false
    /** Shadows fall on [o] from now on, though it isn't drawn. */
    fun under(o: Land) { under = o; casting = false }
    /** The shadow of [m] on the ground: the ground itself, only darker, so overlapping shadows don't get darker still. */
    fun shadow(m: Mesh, model: DoubleArray, dark: Double = .52) { val o = under ?: return; if (!casting || using !== ground) { land(o, dark, true); casting = true; g.attributeOff(1); g.attributeOff(2) }; if (bound != m.buffer) { g.attribute(0, m.buffer, 3, 40, 0); bound = m.buffer }; matrix(ground["M"], model); g.triangles(m.n) }

    // ---- hills, rocks or a skyline far away
    /** @param jag 0 soft hills, 1 sharp rocks; @param town 0 land, 1 houses with windows; @param flat table mountains */
    class Far(val z: Double, val high: Double, val color: V, val top: V, val seed: Double, val way: Double, val jag: Double, val town: Double, val flat: Double, val lift: Double, val lights: V, val snow: Double)
    private val strip by lazy { val n = 220; val o = FloatArray(n * 6 * 3); var k = 0; for (i in 0 until n) for ((a, b) in listOf(0 to 0, 1 to 0, 1 to 1, 0 to 0, 1 to 1, 0 to 1)) { o[k++] = ((i + a) / n.toFloat()) * 2 - 1; o[k++] = b.toFloat(); o[k++] = i.toFloat() }; Mesh(g.buffer(o), o.size / 3) }
    fun far(o: Far, bands: FloatArray, wide: Double, away: Double = 0.0) {
        val p = far; use(p); g.attributeOff(1); g.attributeOff(2); g.attribute(0, strip.buffer, 3); bound = -1; matrix(p["VP"], light.vp); set(p["FOG"], light.fog); set(p["EYE"], light.eye); g.set(p["FD"], light.fogginess.toFloat()); set(p["SC"], light.sunColor); set(p["C"], o.color); set(p["TO"], o.top); set(p["LI"], o.lights)
        g.set(p["LEV"], level.toFloat()); set(p["Q"], o.z, o.high, o.seed, o.way.wrap(4096.0)); set(p["S"], o.jag, o.town, o.flat, o.lift); set(p["U"], wide, o.snow, away, (light.time % 3600)); g.setAll(p["b[0]"], bands); g.triangles(strip.n); using = null
    }

    // ---- pictures and letters
    private val card by lazy { val o = FloatArray(16 * 4 * 6 * 6); var k = 0; for (i in 0 until 16) for (j in 0 until 4) for ((a, b) in listOf(0 to 0, 1 to 0, 1 to 1, 0 to 0, 1 to 1, 0 to 1)) { o[k++] = (i + a) / 8f - 1; o[k++] = (j + b) / 2f - 1; o[k++] = 0f; o[k++] = 0f; o[k++] = 0f; o[k++] = 1f }; Mesh(g.buffer(o), o.size / 6) }
    /** A piece ([x], [y], [w], [h] in parts of the whole, from the top left) of the picture [texture] on a sheet of 2 × 2. */
    fun picture(texture: Int, model: DoubleArray, x: Double, y: Double, w: Double, h: Double, tint: V = ONE, a: Double = 1.0, lit: Double = 1.0, wave: Wave? = null) {
        if (holding) { late += { picture(texture, model, x, y, w, h, tint, a, lit, wave) }; return }
        val p = sheet; use(p); g.bind(texture); g.attributeOff(2); if (bound != card.buffer) { g.attribute(0, card.buffer, 3, 24, 0); g.attribute(1, card.buffer, 3, 24, 12); bound = card.buffer }
        g.mix(Gl.Mix.OVER); g.depthWrite(false); matrix(p["M"], model); set(p["UV"], x, 1 - y - h, w, h); set(p["C"], tint[0], tint[1], tint[2], a); set(p["SC"], light.sunColor); set(p["SKY"], light.sky); g.set(p["LI"], lit.toFloat()); wave(p, wave); g.triangles(card.n); g.depthWrite(true); g.mix(Gl.Mix.REPLACE)
    }

    // ---- many small things at once
    enum class Shape { STREAK, DOT, LEAF, PAPER, STAR }
    private val many by lazy { val n = 420; val o = FloatArray(n * 6 * 6); var k = 0; for (i in 0 until n) for ((a, b) in listOf(-1 to -1, 1 to -1, 1 to 1, -1 to -1, 1 to 1, -1 to 1)) { o[k++] = a.toFloat(); o[k++] = b.toFloat(); o[k++] = i.toFloat(); o[k++] = chance(i * 3 + 1).toFloat(); o[k++] = chance(i * 3 + 2).toFloat(); o[k++] = chance(i * 3 + 3).toFloat() }; Mesh(g.buffer(o), n) }
    /** [n] of them in a room of the size [room] around [at], all moving with [speed]; or flying apart from [at]: [burst] seconds ago. */
    fun bits(n: Int, at: V, room: V, speed: V, size: V, c: V, a: Double, shape: Shape, add: Boolean, burst: Double = -1.0, mixed: Double = 0.0, /** how far they have come, when [speed] isn't always the same */ moved: V? = null) {
        if (n <= 0 || a <= .003) return; if (holding) { late += { bits(n, at, room, speed, size, c, a, shape, add, burst, mixed, moved) }; return }
        val p = bit; use(p); g.attributeOff(2); g.attribute(0, many.buffer, 3, 24, 0); g.attribute(1, many.buffer, 3, 24, 12); bound = -1; matrix(p["VP"], light.vp); g.set(p["BEND"], light.bendX.toFloat(), light.bendY.toFloat())
        val vp = light.vp; val r = unit(v(vp[0], vp[4], vp[8])); val u = unit(v(vp[1], vp[5], vp[9])); set(p["RI"], r); set(p["UP"], u); set(p["AT"], at); set(p["RO"], room); (moved ?: speed * light.time).let { set(p["MV"], v(it[0].wrap(room[0]), it[1].wrap(room[1]), it[2].wrap(room[2]))) }; set(p["DIR"], if (len(speed) > 0) unit(speed) else v(0.0, 1.0, 0.0))
        set(p["SZ"], size[0], size[1], shape.ordinal.toDouble(), burst); set(p["C"], c[0], c[1], c[2], a); g.set(p["MX"], mixed.toFloat()); g.set(p["T"], (light.time % 3600).toFloat()); g.mix(if (add) Gl.Mix.ADD else Gl.Mix.OVER); g.depthWrite(false); g.triangles(minOf(n, many.n) * 6); g.depthWrite(true); g.mix(Gl.Mix.REPLACE); using = null
    }

    private companion object {
        val ONE = v(1.0, 1.0, 1.0)
        const val WAVES = """precision highp float;uniform mat4 VP,M;uniform vec2 BEND;uniform vec4 W;
vec4 put(vec3 v){vec4 w=M*vec4(v,1.);if(W.w>2.5){float s=sin(W.z+w.x*.7+w.z*.9)*.6+sin(W.z*2.3+w.x*1.9)*.4;w.x+=W.x*s*v.y*v.y;w.y-=W.x*abs(s)*v.y*.15;}else if(W.w>1.5){float e=(v.x+1.)*.5;w.xyz+=normalize(M[2].xyz)*(sin(W.y*v.x+W.z)*W.x*e)+vec3(0.,sin(W.y*.7*v.x+W.z*.8)*W.x*.4*e,0.);}else if(W.w>.5){w.y+=W.x*sin(W.y*(v.x+1.)*1.5707963)*sin(W.z);}
float d=max(0.,-w.z);w.x+=BEND.x*d*d;w.y+=BEND.y*d*d;return w;}
"""
        const val LIT_V = """attribute vec3 v;attribute vec3 n;attribute vec4 c;varying vec3 P,N;varying vec4 K;void main(){vec4 w=put(v);P=w.xyz;N=(M*vec4(n,0.)).xyz;K=c;gl_Position=VP*w;}"""
        const val LIT_F = """precision highp float;varying vec3 P,N;varying vec4 K;uniform vec3 SUN,SC,SKY,GND,FOG,EYE,LP,LC;uniform vec4 C;uniform float FD,SP,AL;
void main(){vec3 n=normalize(N);vec3 e=EYE-P;float l=length(e);vec3 v=e/l;float d=dot(n,SUN);float wrap=clamp(d*.62+.38,0.,1.);vec3 li=mix(GND,SKY,n.y*.5+.5)+SC*wrap*wrap;
vec3 q=LP-P;float ql=length(q);float ld=clamp(dot(n,q/ql)*.7+.3,0.,1.)/(1.+ql*ql*.10);li+=LC*ld;
float sp=pow(max(0.,dot(reflect(-SUN,n),v)),28.)*SP;float sl=pow(max(0.,dot(reflect(-q/ql,n),v)),20.)*SP/(1.+ql*ql*.05);float rim=pow(1.-clamp(dot(n,v),0.,1.),3.);
vec3 a=K.rgb*C.rgb;float em=clamp(K.a+C.a,0.,1.5);vec3 c=mix(a*li+SC*sp+LC*sl+SKY*rim*.30,a*(.9+.5*em),min(1.,em));
float f=l*FD;gl_FragColor=vec4(mix(c,FOG,(1.-exp(-f*f))*(1.-.45*min(1.,em))),AL>0.?AL:1.);}"""
        const val PIC_V = """attribute vec3 v;attribute vec3 n;uniform vec4 UV;varying vec2 q;varying vec3 P;varying float S;void main(){vec4 w=put(v);P=w.xyz;q=UV.xy+(v.xy*.5+.5)*UV.zw;S=W.w>1.5&&W.w<2.5?.86+.14*cos(W.y*v.x+W.z):1.;gl_Position=VP*w;gl_Position.z-=.004*gl_Position.w;}"""
        const val PIC_F = """precision highp float;varying vec2 q;varying vec3 P;varying float S;uniform sampler2D X;uniform vec4 C;uniform vec3 FOG,EYE,SC,SKY;uniform float FD,LI;void main(){vec4 t=texture2D(X,q);if(t.a<.02)discard;vec3 c=t.rgb/max(t.a,.02)*C.rgb*S;c*=mix(vec3(1.),SKY*.8+SC*.7,LI);float f=length(P-EYE)*FD;c=mix(c,FOG,(1.-exp(-f*f))*(.4+.6*LI));gl_FragColor=vec4(c,t.a*C.a);}"""
        const val GROUND_V = """precision highp float;attribute vec3 v;uniform mat4 VP,M;uniform vec2 BEND;uniform vec3 SUN;uniform float FLAT,LEV;uniform float U[24];varying vec3 P;
float hill(float x){float q=clamp((x+16.)*.71875,0.,22.99);int i=int(floor(q));float t=q-floor(q);t=t*t*(3.-2.*t);return mix(U[i],U[i+1],t);}
void main(){vec4 w=M*vec4(v,1.);if(FLAT>.5){float h=max(0.,w.y-LEV-hill(w.x));w.xz-=SUN.xz/max(SUN.y,.22)*h;w.y=LEV;}w.y+=hill(w.x)*smoothstep(-14.,-6.,w.z);P=w.xyz;float d=max(0.,-w.z);w.x+=BEND.x*d*d;w.y+=BEND.y*d*d;gl_Position=VP*w;if(FLAT>.5)gl_Position.z-=.0012*gl_Position.w;}"""
        /** K1: grass, paving, sand, light grid; K2: glowing cracks, snow, toy tiles, pavement beside the road. */
        /** (The way starts again after 200: everything that repeats in it fits into that.) */
        const val GROUND_F = """precision highp float;varying vec3 P;uniform vec3 A,B,RC,LC,SUN,SC,SKY,FOG,EYE,GL,SEA,LAMP,LAT;uniform vec4 RO,K1,K2;uniform float WAY,WET,FD,T,PU,DARK;
float ss(float a,float b,float x){float t=clamp((x-a)/(b-a),0.,1.);return t*t*(3.-2.*t);}
float H(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float n2(vec2 p,float w){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);float a=mod(i.x,w),b=mod(i.x+1.,w);return mix(mix(H(vec2(a,i.y)),H(vec2(b,i.y)),f.x),mix(H(vec2(a,i.y+1.)),H(vec2(b,i.y+1.)),f.x),f.y);}
void main(){vec2 p=RO.w>.5?vec2(-P.z,P.x):P.xz;vec2 s=vec2(p.x+WAY,p.y);vec3 e=EYE-P;float l=length(e);float nr=ss(16.,3.,l);
float a=n2(s*.35,70.),b=n2(s*2.3,460.),c=n2(s*vec2(9.,13.),1800.),d=n2(s*vec2(34.,47.),6800.);vec3 g=mix(A,B,ss(.25,.75,a*.65+b*.35));
vec3 k=g*(.84+.22*c+(.30*d-.14)*nr);vec3 gr=k*(1.+.10*sin(s.x*1.6022+s.y*.8)*(1.-nr*.5));
vec2 q=s*vec2(1.5,1.9);q.x+=.5*mod(floor(q.y),2.);vec2 f=abs(fract(q)-.5);float jo=ss(.49,.44,max(f.x,f.y));vec3 pa=g*(.72+.34*H(vec2(mod(floor(q.x),300.),floor(q.y))))*(.62+.38*jo)*(.9+.2*c);
vec3 sa=g*(.90+.10*sin(s.x*4.9951+s.y*9.+b*7.))*(.92+.16*d*nr);
vec2 u=abs(fract(s*.8)-.5);float w=.018+.004*l;float li=max(ss(.5-w*2.2,.5,u.x),ss(.5-w*2.2,.5,u.y))/(1.+l*.05);vec3 ne=A*.5+GL*li*(.8+1.6*PU);
float cr=abs(n2(s*1.1+3.,220.)-.5)+abs(n2(s*2.7,540.)-.5)*.45;vec3 la=A*(.45+.55*c)+vec3(1.,.34,.07)*ss(.085,.0,cr)*(.75+1.3*PU);
vec3 sn=mix(vec3(.80,.87,.98),vec3(1.),b)*(.92+.10*d);
vec2 t=floor(s*.9);float h=mod(t.x+t.y,2.);vec3 to=mix(A,B,h)*(.93+.07*ss(.5,.42,max(abs(fract(s.x*.9)-.5),abs(fract(s.y*.9)-.5))));
vec3 o=gr*K1.x+pa*K1.y+sa*K1.z+ne*K1.w+la*K2.x+sn*K2.y+to*K2.z;float shine=0.;
float r=abs(p.y-RO.x),rw=RO.y;float ro=ss(rw+.05,rw-.02,r);float pv=ss(rw+.62,rw+.56,r)*(1.-ro)*K2.w;vec2 pq=s*vec2(2.2,3.);vec2 pf=abs(fract(pq)-.5);vec3 pc=mix(RC*1.9+.10,g,.25)*(.86+.2*H(vec2(mod(floor(pq.x),440.),floor(pq.y))))*(.72+.28*ss(.5,.45,max(pf.x,pf.y)));o=mix(o,pc,pv);
vec3 rc=RC*(.82+.24*c+(.5*d-.25)*nr*.8)*(1.-.12*ss(.10,.0,abs(r-rw*.48)-.10));rc=mix(rc,ne*.6,K1.w*.85);
float dash=ss(.02,.05,fract(s.x*.33)-.02)*ss(.55,.50,fract(s.x*.33));float ln=ss(.055,.035,abs(p.y-RO.x))*dash+ss(.05,.03,abs(r-rw+.14));rc=mix(rc,LC*(.85+.3*c),ln*.9);rc+=GL*ln*K1.w;o=mix(o,rc,ro);
float wt=WET*(ro+pv*.8+(1.-ro)*.35)*(.35+.65*ss(.35,.65,n2(s*vec2(.9,1.7)+9.,180.)));
float se=ss(RO.z+.5,RO.z-.3,p.y+.35*n2(vec2(s.x*.7,T*.3),140.));
if(se>0.){float a1=n2(vec2(s.x*2.2+T*.6,s.y*5.),440.),a2=n2(vec2(s.x*6.-T*.8,s.y*13.+T),1200.);vec3 wa=mix(SEA*.75,SEA*1.15+SKY*.15,a1);float gl=ss(.62,.9,a1*.45+a2*.6);wa+=SC*gl*.55+vec3(.9)*ss(.45,.95,se)*ss(1.,.75,se)*ss(.35,.7,a2)*.7;wa=mix(wa,FOG,.25);o=mix(o,wa,se);wt*=1.-se;}
vec3 v=e/l;float fr=pow(1.-clamp(v.y,0.,1.),3.);o=mix(o,mix(FOG,SKY,.35)*1.05+GL*.25*n2(vec2(s.x*3.,1.),600.),wt*fr*.75);
vec3 lt=SKY*.72+SC*max(0.,SUN.y)*.95*(DARK<1.?.18:1.);vec3 lq=LAT-P;lt+=LAMP*(1./(1.+dot(lq,lq)*.16));float em=clamp(K1.w*.8+K2.x*.55*ss(.09,.0,cr),0.,1.)*(1.-se);o=o*mix(lt,vec3(1.),em)*mix(1.,DARK*.5+.5,.5);
float fg=l*FD;gl_FragColor=vec4(mix(o,FOG,1.-exp(-fg*fg)),1.);}"""
        const val FAR_V = """precision highp float;attribute vec3 v;uniform mat4 VP;uniform vec4 Q,S,U;uniform float b[8],LEV;varying vec3 P;varying vec2 L;varying float E,B;
float h1(float n){return fract(sin(n*12.9898)*43758.5453);}float n1(float x){float i=floor(x),f=fract(x);f=f*f*(3.-2.*f);return mix(h1(i+Q.z),h1(i+1.+Q.z),f);}
float bn(float q){float s=0.;for(int i=0;i<8;i++)s+=b[i]*max(0.,1.-abs(q-float(i)));return s;}
float land(float x){float s=n1(x*.10)*.62+n1(x*.23+7.)*.28;float j=1.-abs(n1(x*.31+3.)*2.-1.);j=j*.6+(1.-abs(n1(x*.83)*2.-1.))*.28+n1(x*2.1)*.12;float m=smoothstep(.42,.56,n1(x*.13+5.))*.85+n1(x*.9)*.05;return mix(mix(s,j,S.x),m,S.z);}
void main(){float c=U.x/110.;float k=floor(Q.w/c);float x=((v.x+1.)*110.-(Q.w/c-k))*c-U.x;float wx=x+Q.w;float cell=floor((v.z+mod(k,2.))/2.)+floor(k/2.);cell=mod(cell,997.);float to=.25+.75*h1(cell+Q.z*3.);to*=step(.12,h1(cell*1.7+Q.z));
float h=mix(land(wx),to,S.y);float e=bn(abs(x)/U.x*9.);E=e;h=max(.03,h)*(1.+S.w*e*1.1);float y=v.y*h*Q.y-.6*(1.-v.y);P=vec3(x,y+LEV,Q.x);L=vec2(wx,h*Q.y);B=v.y;gl_Position=VP*vec4(P,1.);gl_Position.z=min(gl_Position.z,gl_Position.w*.9995);}"""
        const val FAR_F = """precision highp float;varying vec3 P;varying vec2 L;varying float E,B;uniform vec3 C,TO,LI,FOG,EYE,SC;uniform vec4 Q,S,U;uniform float FD;
float ss(float a,float b,float x){float t=clamp((x-a)/(b-a),0.,1.);return t*t*(3.-2.*t);}
float H(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}float n2(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(H(i),H(i+vec2(1,0)),f.x),mix(H(i+vec2(0,1)),H(i+vec2(1,1)),f.x),f.y);}
uniform float LEV;void main(){float y=max(0.,P.y-LEV);float up=y/max(.001,Q.y);float n=n2(vec2(L.x*2.1,y*3.))*.6+n2(vec2(L.x*6.,y*8.))*.4;vec3 c=mix(C,TO,ss(.15,.95,B*.55+up*.35+n*.22));
float side=n2(vec2(L.x*1.3-y*.8,y*.9));c*=mix(.72+.5*side,.88+.2*n,S.y*.7);c+=SC*.16*ss(.55,.9,side)*(1.-S.y);c+=TO*ss(L.y-.22,L.y,y)*.25;
float sn=ss(.42,.62,up+.25*n-.05)*U.y;c=mix(c,vec3(.93,.96,1.)*(.55+.6*side),sn);
if(S.y>.02){vec2 q=vec2(L.x*2.4,y*2.2);vec2 id=floor(q),f=fract(q);float w=ss(.18,.28,f.x)*ss(.82,.72,f.x)*ss(.2,.3,f.y)*ss(.8,.7,f.y);float on=step(.42,H(id+3.))*(.35+1.1*step(up,E*1.25+.1));c=mix(c,mix(LI,vec3(1.,.86,.6),H(id))*(.35+on),w*S.y*step(y,L.y-.12)*step(.3,on));}
float f=length(P-EYE)*FD;gl_FragColor=vec4(mix(c,FOG,clamp(1.-exp(-f*f),0.,.93)),1.);}"""
        const val BITS_V = """precision highp float;attribute vec3 v;attribute vec3 n;uniform mat4 VP;uniform vec2 BEND;uniform vec3 RI,UP,AT,RO,MV,DIR;uniform vec4 SZ;uniform float T;varying vec2 q;varying float F,I;
void main(){vec3 p;float sh=SZ.z;F=1.;I=n.x;if(SZ.w>=0.){float t=SZ.w;float a=n.x*6.2831853,b=n.y*2.-1.;float r=sqrt(max(0.,1.-b*b));vec3 d=vec3(cos(a)*r,b,sin(a)*r);float g=1.-exp(-t*2.6);p=AT+d*RO*(g*(.55+.45*n.z))-vec3(0.,.55*t*t,0.);F=max(0.,1.-t/1.6);if(t>0.)F*=.6+.4*sin(T*30.+n.z*40.);}
else{vec3 u=fract(n+MV/RO);if(sh>1.5&&sh<3.5)u.x=fract(u.x+.04*sin(T*1.3+n.z*30.));p=AT+(u-.5)*RO;vec3 e=min(u,1.-u);F=smoothstep(0.,.10,min(e.x,min(e.y,e.z)));}
vec2 c=v.xy;q=c;vec3 x=RI,y=UP;if(sh<.5){y=DIR;x=normalize(cross(y,cross(RI,UP)));}else if(sh>1.5&&sh<3.5){float a=T*(1.2+n.x*2.)+n.y*20.;float s=sin(a),k=cos(a);vec2 r=vec2(c.x*k-c.y*s,c.x*s+c.y*k);r.x*=.35+.65*abs(sin(T*2.+n.z*20.));c=r;}
vec3 w=p+x*c.x*SZ.x*(.6+.8*n.z)+y*c.y*SZ.y*(.6+.8*n.z);float d=max(0.,-w.z);w.x+=BEND.x*d*d;w.y+=BEND.y*d*d;gl_Position=VP*vec4(w,1.);if(SZ.w<0.)F*=smoothstep(.7,2.2,gl_Position.w);}"""
        const val BITS_F = """precision highp float;varying vec2 q;varying float F,I;uniform vec4 C;uniform vec4 SZ;uniform float MX;float ss(float a,float b,float x){float t=clamp((x-a)/(b-a),0.,1.);return t*t*(3.-2.*t);}
void main(){float r=length(q),a;float sh=SZ.z;if(sh<.5)a=(1.-q.x*q.x)*(1.-q.y*q.y);else if(sh<1.5){a=max(0.,1.-r);a*=a;}else if(sh<2.5){float w=.62*(1.-q.y*q.y);a=ss(w,w-.14,abs(q.x));}else if(sh<3.5)a=1.;else{a=max(0.,1.-r);a=a*a*.6+max(0.,1.-abs(q.x)*9.-abs(q.y))+max(0.,1.-abs(q.y)*9.-abs(q.x));}
vec3 h=clamp(abs(fract(I+vec3(0.,.667,.333))*6.-3.)-1.,0.,1.);vec3 c=mix(C.rgb,mix(vec3(1.),h,.72),MX);if(sh>1.5&&sh<2.5)c*=.8+.35*I;gl_FragColor=vec4(c,min(1.,a)*C.a*F);}"""
    }
}
